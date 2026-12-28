package com.xxxx.parcel.service

import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.app.Notification
import android.app.Service
import android.os.Bundle
import android.content.Context
import android.content.Intent
import android.content.ComponentName
import android.content.pm.PackageManager
import android.content.ServiceConnection
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.util.Log
import androidx.core.app.NotificationManagerCompat
import android.os.Build
import com.xxxx.parcel.model.SmsModel
import com.xxxx.parcel.util.addCustomSms
import com.xxxx.parcel.util.SmsParser
import com.xxxx.parcel.util.getPreferLockerAddress
import com.xxxx.parcel.util.loadCustomRulesToParser
import com.xxxx.parcel.util.isMainSwitchEnabled
import com.xxxx.parcel.util.isAppSwitchEnabled
import com.xxxx.parcel.util.getListenTitleFilters
import com.xxxx.parcel.util.getFallbackAddress
import com.xxxx.parcel.util.getCustomListenPackages
import com.xxxx.parcel.util.getHideDupCustomSms
import com.xxxx.parcel.util.getAppLabel
import com.xxxx.parcel.util.getTitlesForPackage
import com.xxxx.parcel.util.ThirdPartyDefaults
import com.xxxx.parcel.util.addLog
import com.xxxx.parcel.util.formatDuration
import com.xxxx.parcel.util.getListenerLastConnectedAt
import com.xxxx.parcel.util.setListenerLastConnectedAt
import com.xxxx.parcel.util.SmsUtil
import com.xxxx.parcel.util.getSystemSmsPackages
import com.xxxx.parcel.util.getSystemSmsNotifySwitch
import com.xxxx.parcel.util.hasCustomSameDayBody
import com.xxxx.parcel.util.parseLockerEntries
import com.xxxx.parcel.ui.parseStructuredContent
import com.xxxx.parcel.receiver.RebindTriggerReceiver
import java.util.concurrent.atomic.AtomicLong

class ParcelNotificationListenerService : NotificationListenerService() {

    companion object {
        private val lock = Any()
        @Volatile
        private var lastContent: String? = null
        @Volatile
        private var lastTs: Long = 0L
        private val executor = java.util.concurrent.Executors.newSingleThreadExecutor()

        // 当前是否已连接到系统通知监听，供保活服务与健康检查判断是否需要重连
        @Volatile
        var isConnected: Boolean = false
            private set

        // 正在重放通知栏里的历史通知，此时部分日志不重复记录
        @Volatile
        private var isReplaying: Boolean = false

        // 部分系统一次绑定会回调两次 onListenerConnected，2 秒内只记一条日志
        @Volatile
        private var lastConnectedLogAt: Long = 0L

        // 当前服务实例，供应用回到前台时触发通知栏补扫
        @Volatile
        private var instance: ParcelNotificationListenerService? = null

        // 回到前台补扫的节流：onResume 可能短时间连续触发
        @Volatile
        private var lastRescanAt: Long = 0L
        private const val RESCAN_THROTTLE_MS = 60_000L

        // 距最近一次重绑请求超过这个时间才记“重连耗时”，避免把无关的重连算到旧请求上
        private const val RECONNECT_COST_WINDOW_MS = 10 * 60_000L

        // 补处理窗口：最少 30 分钟；若上次连接在更早之前，则补到上次连接为止，最多 12 小时
        private const val REPLAY_MIN_WINDOW_MS = 30 * 60_000L
        private const val REPLAY_MAX_WINDOW_MS = 12 * 60 * 60_000L

        private val PICKUP_KEYWORDS =
            listOf("取件", "驿站", "快递", "丰巢", "菜鸟", "包裹", "柜", "取", "码")

        // 进程被系统杀掉后，部分系统（如 ColorOS 关闭自启动时）不会再重新绑定监听：AMS 里监听的 ServiceRecord
        // 挂着但没有进程，通知服务却认为仍已绑定，requestRebind 直接返回“already bound”。此时自己 bindService
        // 把监听服务在本进程拉起来，系统会把 binder 重新发布给那条挂着的连接，从而触发 onListenerConnected。
        // 如果通知服务那边连挂着的连接都没了（例如刚覆盖安装过），自绑定救不回来，再由 triggerSystemRebind 让系统重新绑定
        @Volatile
        private var selfBinding: ServiceConnection? = null
        @Volatile
        private var selfBindingContext: Context? = null
        private val selfBindingHandler = Handler(Looper.getMainLooper())
        private const val SELF_BINDING_MAX_MS = 10_000L
        private const val SYSTEM_REBIND_DELAY_MS = 1_500L
        private const val SYSTEM_REBIND_THROTTLE_MS = 10 * 60_000L
        private val lastSystemRebindAt = AtomicLong(0L)

        fun kickStartBinding(context: Context) {
            if (isConnected || selfBinding != null) return
            val appContext = context.applicationContext
            // 自绑定后 1.5 秒还没连上，说明通知服务没有挂在监听的 ServiceRecord 上，改让系统重新走绑定流程
            selfBindingHandler.postDelayed({
                if (!isConnected) triggerSystemRebind(appContext)
            }, SYSTEM_REBIND_DELAY_MS)
            val conn = object : ServiceConnection {
                override fun onServiceConnected(name: ComponentName, service: IBinder) {}
                override fun onServiceDisconnected(name: ComponentName) {}
            }
            val bound = try {
                appContext.bindService(
                    Intent(appContext, ParcelNotificationListenerService::class.java),
                    conn,
                    Context.BIND_AUTO_CREATE
                )
            } catch (_: Throwable) {
                false
            }
            if (!bound) return
            selfBinding = conn
            selfBindingContext = appContext
            selfBindingHandler.postDelayed({ releaseSelfBinding() }, SELF_BINDING_MAX_MS)
        }

        private fun releaseSelfBinding() {
            val conn = selfBinding ?: return
            val ctx = selfBindingContext
            selfBinding = null
            selfBindingContext = null
            if (ctx != null) {
                try {
                    ctx.unbindService(conn)
                } catch (_: Throwable) {
                }
            }
        }

        // 监听器没有主动解绑过时 requestRebind 是空操作（AOSP setComponentState 直接 return），系统也不会自行重绑。
        // 切换自身一个空组件的启用状态会广播 PACKAGE_CHANGED，通知服务收到后 rebindServices 重新绑定所有已授权的监听器，
        // 等效于用户在通知栏把「取件码」磁贴关一下再开
        private fun triggerSystemRebind(context: Context) {
            if (isConnected) return
            val now = System.currentTimeMillis()
            val last = lastSystemRebindAt.get()
            if (now - last < SYSTEM_REBIND_THROTTLE_MS) return
            if (!lastSystemRebindAt.compareAndSet(last, now)) return
            try {
                val pm = context.packageManager
                val comp = ComponentName(context, RebindTriggerReceiver::class.java)
                val enabled =
                    pm.getComponentEnabledSetting(comp) == PackageManager.COMPONENT_ENABLED_STATE_ENABLED
                pm.setComponentEnabledSetting(
                    comp,
                    if (enabled) PackageManager.COMPONENT_ENABLED_STATE_DISABLED
                    else PackageManager.COMPONENT_ENABLED_STATE_ENABLED,
                    PackageManager.DONT_KILL_APP
                )
                addLog(context, "通知监听未连接，已让系统重新绑定")
            } catch (e: Throwable) {
                addLog(context, "让系统重新绑定失败: ${e.message}")
            }
        }

        // 应用回到前台时无条件扫一遍通知栏：进程被冻结时绑定还在、但通知回调可能没送达，这种情况重连补处理覆盖不到
        fun rescanNotifications() {
            val service = instance ?: return
            if (!isConnected) return
            val now = System.currentTimeMillis()
            if (now - lastRescanAt < RESCAN_THROTTLE_MS) return
            lastRescanAt = now
            service.replayRecentNotifications()
        }
    }

    private val pddPackage = ThirdPartyDefaults.PDD_PACKAGE
    private val douyinPackage = ThirdPartyDefaults.DOUYIN_PACKAGE
    private val xhsPackage = ThirdPartyDefaults.XHS_PACKAGE
    private val wechatPackage = ThirdPartyDefaults.WECHAT_PACKAGE
    private val taobaoPackage = ThirdPartyDefaults.TAOBAO_PACKAGE

    override fun onCreate() {
        super.onCreate()
        instance = this
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        super.onStartCommand(intent, flags, startId)
        return START_STICKY
    }

    override fun onListenerDisconnected() {
        super.onListenerDisconnected()
        isConnected = false
        val context = applicationContext
        val now = System.currentTimeMillis()
        val lastConnected = getListenerLastConnectedAt(context)
        val duration = if (lastConnected > 0 && now >= lastConnected) {
            "（本次连接持续 ${formatDuration(now - lastConnected)}）"
        } else ""
        val enabled = NotificationManagerCompat.getEnabledListenerPackages(context)
            .contains(context.packageName)
        // 断开往往伴随进程被系统回收，日志同步落盘，避免异步写入丢失
        addLog(
            context,
            if (enabled) "通知监听已断开$duration，请求重新绑定" else "通知监听已断开$duration（通知使用权已关闭）",
            sync = true
        )
        if (enabled) {
            ListenerKeepAliveService.requestRebindNow(context)
        }
    }

    override fun onListenerConnected() {
        super.onListenerConnected()
        isConnected = true
        releaseSelfBinding()
        val context = applicationContext
        val now = System.currentTimeMillis()
        if (now - lastConnectedLogAt > 2_000L) {
            lastConnectedLogAt = now
            val requestedAt = ListenerKeepAliveService.lastRebindAtMillis()
            val cost = if (requestedAt > 0 && now - requestedAt in 1_000..RECONNECT_COST_WINDOW_MS) {
                "（重连耗时 ${formatDuration(now - requestedAt)}）"
            } else ""
            addLog(context, "通知监听已连接$cost")
        }
        // 拉起保活前台服务，降低进程被系统回收导致监听断开的概率（后台启动被拒时由其他时机兜底）
        if (isMainSwitchEnabled(context)) {
            ListenerKeepAliveService.start(context)
        }
        replayRecentNotifications()
        setListenerLastConnectedAt(context, now)
    }

    // 重连后补处理断开期间仍在通知栏的通知：窗口从上次连接算起（最少 30 分钟、最多 12 小时），已保存过的内容会跳过
    private fun replayRecentNotifications() {
        try {
            isReplaying = true
            val now = System.currentTimeMillis()
            val lastConnected = getListenerLastConnectedAt(applicationContext)
            val cutoff = if (lastConnected > 0) {
                maxOf(now - REPLAY_MAX_WINDOW_MS, minOf(now - REPLAY_MIN_WINDOW_MS, lastConnected))
            } else {
                now - REPLAY_MIN_WINDOW_MS
            }
            activeNotifications
                ?.filter { it.postTime >= cutoff }
                ?.forEach { onNotificationPosted(it) }
        } catch (_: Throwable) {
        } finally {
            isReplaying = false
        }
    }

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        val context = applicationContext
        try {
            val pkg = sbn.packageName ?: return
            if (!isMainSwitchEnabled(context)) {
                if (pkg == wechatPackage) addLog(context, "微信通知未处理: 总开关未开启")
                return
            }
            val extras = sbn.notification.extras
            val title = extras.getString(Notification.EXTRA_TITLE) ?: ""
            val conversationTitle = extras.getString(Notification.EXTRA_CONVERSATION_TITLE) ?: ""
            val subText = extras.getString(Notification.EXTRA_SUB_TEXT) ?: ""
            // 更稳健地提取通知正文，避免因为空文本而提前返回
            val text = extractNotificationText(extras)
            when (pkg) {
                pddPackage, douyinPackage, xhsPackage, taobaoPackage,
                in getCustomListenPackages(context) -> handleThirdPartyAppNotification(
                    context, pkg, title, text,
                    listOf(
                        subText,
                        sbn.notification.tickerText?.toString() ?: "",
                        extras.getString(Notification.EXTRA_SUMMARY_TEXT) ?: ""
                    )
                )

                wechatPackage -> {
                    // 微信通知标题通常为会话名；
                    if (isAppSwitchEnabled(context, wechatPackage)) {
                        val titles = getTitlesForPackage(
                            context,
                            wechatPackage,
                            count = 5,
                            defaultFirst = ThirdPartyDefaults.WECHAT_DEFAULT_FIRST
                        )
                        val normalizedSaved = titles.filter { it.isNotBlank() }.map { it.trim() }
                        val candidates = listOf(
                            title,
                            conversationTitle,
                            subText,
                            sbn.notification.tickerText?.toString() ?: ""
                        )
                            .map { it.trim() }
                            .filter { it.isNotEmpty() }

                        val matched = normalizedSaved.isNotEmpty() && candidates.any { cand -> normalizedSaved.any { it == cand } }

                        handleParsedThirdParty(context, pkg, "微信", matched, text, title.ifBlank { conversationTitle }, emptyList())
                    }
                }

                else -> {
                    if (sbn.isOngoing) {
                        return
                    }
                    if (pkg == applicationContext.packageName) return
                    val systemPkgs = getSystemSmsPackages(context)
                    val systemEnabled = getSystemSmsNotifySwitch(context)
                    if (systemEnabled && systemPkgs.contains(pkg)) {
                        if (text.isNotBlank()) {
                            addLog(context, "短信通知: ${text}")
                            addNotificationAsCustomSmsIfNotInInboxDelayed(context, text)
                        }
                    }
                }
            }
        } catch (e: Exception) {
            Log.e("ParcelNotifyService", "通知处理出错: ${e.message}")
            addLog(context, "通知处理出错: ${e.message}")
        }
    }

    // 电商类及用户自定义添加的应用：通知标题包含任一监听标题即匹配（如抖音"包裹已…""你的包裹已…""您的包裹已…"），
    // 监听标题列表为空表示不过滤；按识别规则处理，识别成功才保存
    private fun handleThirdPartyAppNotification(
        context: Context,
        pkg: String,
        title: String,
        text: String,
        extraFields: List<String>
    ) {
        if (!isAppSwitchEnabled(context, pkg)) return
        val listenTitles = getListenTitleFilters(context, pkg)
        val matched = listenTitles.isEmpty() || listenTitles.any { title.contains(it) }
        handleParsedThirdParty(context, pkg, appDisplayName(pkg), matched, text, title, extraFields)
    }

    // 日志用应用名：内置应用取固定名称，自定义应用取桌面显示名，取不到用包名
    private fun appDisplayName(pkg: String): String {
        val builtIn = ThirdPartyDefaults.displayNameFor(pkg)
        if (builtIn != pkg) return builtIn
        return getAppLabel(applicationContext, pkg)
    }

    // 微信及电商类通知：标题/会话名匹配后按"新增取件码"页同一套规则识别，识别成功才自动保存，
    // 避免营销推送被误存；未匹配或解析失败时记录日志，便于排查"收到通知却没保存"的原因
    private fun handleParsedThirdParty(
        context: Context,
        packageName: String,
        displayName: String,
        matched: Boolean,
        text: String,
        title: String,
        extraFields: List<String>
    ) {
        if (!matched) {
            // 正文能解析出取件码却因标题不匹配被丢弃时记录，提示用户检查监听标题/会话名配置
            if (text.isNotBlank() && shouldSaveBasedOnParse(context, text)) {
                addLog(context, "${displayName}通知含取件码但标题未匹配，未保存: 标题=${title.ifBlank { "(空)" }}")
            }
            return
        }
        if (text.isBlank()) {
            addLog(context, "${displayName}通知内容为空，无法提取正文")
            return
        }
        // 识别顺序与"新增取件码"页一致：
        // 1) 多条"柜号+取件码"清单（如 "6号柜756412，6号柜534065"），逐条保存为自定义短信
        val lockerEntries = parseLockerEntries(text)
        if (lockerEntries.isNotEmpty()) {
            addLockerEntriesAsCustomSms(context, text, lockerEntries)
            return
        }
        // 2) 普通取件短信：解析出取件码和地址则原样保存
        if (shouldSaveBasedOnParse(context, text)) {
            addNotificationAsCustomSmsIfNotInInboxDelayed(context, text)
            return
        }
        // 3) 识别出取件码但没有地址（如淘宝"包裹待签收【取件码-051504】…"）：
        //    地址优先取正文中"取件码+地址"格式的地址（如 "取件码 H-683 东山极兔快递"），
        //    正文里没有可用地址时依次取通知其他字段里的驿站特征词、该应用的备用地址
        val parsed = parseWithRules(context, text)
        if (parsed != null && parsed.code.isNotBlank()) {
            val fromText = parseStructuredContent(text)?.second?.takeIf { it.isNotBlank() }
            val address = when {
                fromText != null && looksLikeAddress(fromText) -> fromText
                else -> resolveFallbackAddress(context, packageName, extraFields)
            }
            if (address.isNotBlank()) {
                addLockerEntriesAsCustomSms(context, text, listOf(parsed.code to address))
                return
            }
        }
        // 重放历史通知时不重复记录解析失败；明显与取件无关的内容（普通聊天、营销文案）也不记，避免刷日志
        if (!isReplaying && mayRelateToPickup(text)) {
            addLog(context, "${displayName}通知解析失败，未保存: $text")
        }
    }

    // 地址兜底链：微信聊天消息不启用；通知其他字段（副文本/摘要/ticker）含驿站特征词则直接用；
    // 否则用该应用的备用地址（未设置时默认平台名，用户清空则不兜底）
    private fun resolveFallbackAddress(context: Context, packageName: String, extraFields: List<String>): String {
        if (packageName == wechatPackage) return ""
        extraFields.firstOrNull { looksLikeAddress(it) }?.let { return it.trim() }
        return getFallbackAddress(context, packageName).trim()
    }

    // 像取件地址的文本：含中文、含地址特征词、不含"取件码"等关键词
    private val addressSignalRegex =
        Regex("驿站|快递|柜|丰巢|菜鸟|兔喜|超市|代收|便民|店|站|中心|物业|门卫|楼|室|栋|单元|村|路|街|道|区|县|镇|坊|苑|府|花园|公寓")
    private val addressCodeKeywordRegex = Regex("取件码|取货码|快递单号|运单号|手机号|号码保护|点击|详情")

    private fun looksLikeAddress(text: String): Boolean =
        text.isNotBlank() &&
            text.any { it in '\u4e00'..'\u9fff' } &&
            addressSignalRegex.containsMatchIn(text) &&
            !addressCodeKeywordRegex.containsMatchIn(text)

    // 内容含数字或取件相关词才可能和取件码有关；取件码必含数字，关键词用于排查“有取件字样却没识别出码”的情况
    private fun mayRelateToPickup(text: String): Boolean =
        text.any { it.isDigit() } || PICKUP_KEYWORDS.any { text.contains(it) }

    private fun addNotificationAsCustomSms(context: Context, content: String) {
        val now = System.currentTimeMillis()
        val sms = SmsModel(
            id = now.toString(),
            body = "【自定义取件短信】" + content,
            timestamp = now
        )
        addCustomSms(context, sms)
        notifyCustomSmsAdded(context)
    }

    // 特殊格式（多条"柜号+取件码"）：去重后逐条保存为自定义短信，
    // 正文与手动添加格式一致（取件码X，包裹已到Y），保证首页可正常解析展示
    private fun addLockerEntriesAsCustomSms(context: Context, rawContent: String, entries: List<Pair<String, String>>) {
        if (isDuplicateNotification(context, rawContent)) return
        executor.execute {
            // 当天已保存过的条目跳过，避免重复通知或重放时重复保存；
            // 开启合并时短信箱已有同天同取件码的短信也跳过（短信有真实地址，首页只显示短信那条）
            val hideDup = getHideDupCustomSms(context)
            val newEntries = entries.filter { (code, address) ->
                if (hasCustomSameDayBody(context, "取件码$code，包裹已到$address")) return@filter false
                if (hideDup && SmsUtil.inboxHasSameDayCode(context, code)) {
                    addLog(context, "短信箱已有同取件码短信，跳过通知保存: $code")
                    return@filter false
                }
                true
            }
            if (newEntries.isEmpty()) {
                addLog(context, "柜号取件码通知已保存过，跳过: $rawContent")
                return@execute
            }
            val now = System.currentTimeMillis()
            newEntries.forEachIndexed { index, (code, address) ->
                // 多条时追加序号保证 id 唯一（完成标记与删除均按 id 识别）
                val id = if (newEntries.size == 1) now.toString() else "${now}_$index"
                addCustomSms(
                    context,
                    SmsModel(
                        id = id,
                        body = "【自定义取件短信】取件码$code，包裹已到$address",
                        timestamp = now
                    )
                )
            }
            addLog(context, "通知保存(识别出${newEntries.size}条): $rawContent")
            notifyCustomSmsAdded(context)
        }
    }

    // 2秒内相同内容视为重复通知，记录并返回是否重复
    private fun isDuplicateNotification(context: Context, content: String): Boolean = synchronized(lock) {
        val now = System.currentTimeMillis()
        val prev = lastContent
        if (prev != null && prev == content && (now - lastTs) < 2000L) {
            addLog(context, "微信通知重复，已忽略(2秒内重复): $content")
            true
        } else {
            lastContent = content
            lastTs = now
            false
        }
    }

    // 广播通知 UI 与桌面小组件：已添加自定义短信
    private fun notifyCustomSmsAdded(context: Context) {
        try {
            val intent = Intent("com.xxxx.parcel.CUSTOM_SMS_ADDED")
            intent.setPackage(context.packageName)
            context.sendBroadcast(intent)
        } catch (e: Exception) {
            Log.e("ParcelNotifyService", "广播失败: ${e.message}")
            addLog(context, "通知广播失败: ${e.message}")
        }
    }

    private fun addNotificationAsCustomSmsIfNotInInboxDelayed(context: Context, content: String) {
        if (isDuplicateNotification(context, content)) return
        executor.execute {
            try {
                Thread.sleep(1000L)
            } catch (_: Exception) {
            }
            // 短信箱已有（网络短信同时发了短信）或当天已保存过相同内容（重放）则跳过
            val exists = try {
                SmsUtil.inboxContainsBodyRecent(context, content, 12 * 60 * 60 * 1000L) ||
                    hasCustomSameDayBody(context, content)
            } catch (_: Exception) {
                false
            }
            if (!exists) {
                addNotificationAsCustomSms(context, content)
                addLog(context, "通知保存: ${content}")
            } else {
                addLog(context, "通知内容已保存过，跳过: ${content}")
            }
        }
    }

    // 仅保存解析成功的内容（加载自定义规则）
    private fun shouldSaveBasedOnParse(context: Context, content: String): Boolean {
        if (content.isBlank()) return false
        return try {
            val parser = SmsParser()
            loadCustomRulesToParser(context, parser)
            val result = parser.parseSms(content)
            result.success
        } catch (e: Exception) {
            Log.e("ParcelNotifyService", "解析出错: ${e.message}")
            addLog(context, "通知解析出错: ${e.message}")
            false
        }
    }

    // 用同一套规则（含自定义规则）解析，返回完整结果供地址兜底判断；出错返回 null
    private fun parseWithRules(context: Context, content: String): SmsParser.ParseResult? {
        return try {
            val parser = SmsParser()
            loadCustomRulesToParser(context, parser)
            parser.parseSms(content)
        } catch (e: Exception) {
            Log.e("ParcelNotifyService", "解析出错: ${e.message}")
            addLog(context, "通知解析出错: ${e.message}")
            null
        }
    }


    // 更稳健地从通知 extras 中提取文本，兼容 MessagingStyle 与 textLines
    private fun extractNotificationText(extras: Bundle): String {
        val main = (extras.getCharSequence(Notification.EXTRA_BIG_TEXT)
            ?: extras.getCharSequence(Notification.EXTRA_TEXT)
            ?: extras.getCharSequence("android.text"))
            ?.toString()
        if (!main.isNullOrBlank()) return main

        // 尝试 textLines（有些应用把多行文本放这里）
        val lines = extras.getCharSequenceArray(Notification.EXTRA_TEXT_LINES)
            ?: extras.getCharSequenceArray("android.textLines")
        val fromLines = lines?.mapNotNull { it?.toString() }?.lastOrNull { it.isNotBlank() }
        if (!fromLines.isNullOrBlank()) return fromLines

        // 尝试 MessagingStyle 的 android.messages（Bundle 中 text 字段）
        // API 33+ 使用带类型的重载，旧版本沿用无类型重载，行为一致
        val messages = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            extras.getParcelableArray("android.messages", Bundle::class.java)
        } else {
            @Suppress("DEPRECATION")
            extras.getParcelableArray("android.messages")
        }
        val lastMsgText =
            messages?.lastOrNull()?.let { it as? Bundle }?.getCharSequence("text")?.toString()
        if (!lastMsgText.isNullOrBlank()) return lastMsgText

        return ""
    }

    override fun onDestroy() {
        isConnected = false
        if (instance === this) instance = null
        super.onDestroy()
    }
}
