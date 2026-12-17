package com.xxxx.parcel.service

import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.app.Notification
import android.app.Service
import android.content.ComponentName
import android.os.Bundle
import android.content.Context
import android.content.Intent
import android.util.Log
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.NotificationCompat
import android.app.NotificationChannel
import android.graphics.drawable.Icon
import android.app.NotificationManager
import android.os.Build
import com.xxxx.parcel.model.SmsModel
import com.xxxx.parcel.util.addCustomSms
import com.xxxx.parcel.util.SmsParser
import com.xxxx.parcel.util.getCustomList
import com.xxxx.parcel.util.getPreferLockerAddress
import com.xxxx.parcel.util.loadCustomRulesToParser
import com.xxxx.parcel.util.isMainSwitchEnabled
import com.xxxx.parcel.util.isAppSwitchEnabled
import com.xxxx.parcel.util.getTitleForPackage
import com.xxxx.parcel.util.getTitlesForPackage
import com.xxxx.parcel.util.ThirdPartyDefaults
import com.xxxx.parcel.util.addLog
import com.xxxx.parcel.util.SmsUtil
import com.xxxx.parcel.util.getSystemSmsPackages
import com.xxxx.parcel.util.getSystemSmsNotifySwitch
import com.xxxx.parcel.util.getSystemSmsPackages
import com.xxxx.parcel.util.getSystemSmsNotifySwitch
import com.xxxx.parcel.util.parseLockerEntries

class ParcelNotificationListenerService : NotificationListenerService() {

    companion object {
        private val lock = Any()
        @Volatile
        private var lastContent: String? = null
        @Volatile
        private var lastTs: Long = 0L
        private val executor = java.util.concurrent.Executors.newSingleThreadExecutor()
    }

    private val pddPackage = ThirdPartyDefaults.PDD_PACKAGE
    private val douyinPackage = ThirdPartyDefaults.DOUYIN_PACKAGE
    private val xhsPackage = ThirdPartyDefaults.XHS_PACKAGE
    private val wechatPackage = ThirdPartyDefaults.WECHAT_PACKAGE

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        super.onStartCommand(intent, flags, startId)
        return START_STICKY
    }

    override fun onListenerDisconnected() {
        super.onListenerDisconnected()
        val enabled = NotificationManagerCompat.getEnabledListenerPackages(applicationContext)
            .contains(applicationContext.packageName)
        if (enabled) {
            val componentName = ComponentName(this, ParcelNotificationListenerService::class.java)
            requestRebind(componentName)
        }
    }

    override fun onListenerConnected() {
        super.onListenerConnected()
        try {
            val channelId = "parcel_notify_channel"
            if (Build.VERSION.SDK_INT >= 26) {
                val mgr = getSystemService(NotificationManager::class.java)
                if (mgr?.getNotificationChannel(channelId) == null) {
                    val ch = NotificationChannel(
                        channelId,
                        "监听状态",
                        NotificationManager.IMPORTANCE_MIN
                    )
                    ch.setShowBadge(false)
                    ch.enableLights(false)
                    ch.enableVibration(false)
                    mgr?.createNotificationChannel(ch)
                }
            }
            val notif = NotificationCompat.Builder(this, channelId)
                .setOngoing(true)
                .setSmallIcon(com.xxxx.parcel.R.drawable.ic_notification_logo)
                .setLargeIcon(Icon.createWithResource(this, com.xxxx.parcel.R.drawable.ic_notification_logo))
                .setContentTitle("取件通知监听")
                .setContentText("监听已开启")
                .setPriority(NotificationCompat.PRIORITY_MIN)
                .build()
            startForeground(1001, notif)
        } catch (_: Exception) {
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
                pddPackage -> {
                    if (isAppSwitchEnabled(context, pddPackage) && title == getTitleForPackage(
                            context,
                            pddPackage,
                            defaultTitle = ThirdPartyDefaults.defaultTitleFor(pddPackage)
                        )
                    ) {
                        addLog(context, "PDD通知: ${text}")
                        addNotificationAsCustomSmsIfNotInInboxDelayed(context, text)
                    }
                }

                douyinPackage -> {
                    if (isAppSwitchEnabled(context, douyinPackage) && title == getTitleForPackage(
                            context,
                            douyinPackage,
                            defaultTitle = ThirdPartyDefaults.defaultTitleFor(douyinPackage)
                        )
                    ) {
                        addLog(context, "抖音通知: ${text}")
                        addNotificationAsCustomSmsIfNotInInboxDelayed(context, text)
                    }
                }

                xhsPackage -> {
                    if (isAppSwitchEnabled(context, xhsPackage) && title == getTitleForPackage(
                            context,
                            xhsPackage,
                            defaultTitle = ThirdPartyDefaults.defaultTitleFor(xhsPackage)
                        )
                    ) {
                        addLog(context, "小红书通知: ${text}")
                        addNotificationAsCustomSmsIfNotInInboxDelayed(context, text)
                    }
                }

                wechatPackage -> {
                    val wechatTitle = extras.getString(Notification.EXTRA_TITLE) ?: ""
                    val wechatConvTitle = extras.getString(Notification.EXTRA_CONVERSATION_TITLE) ?: ""
                    val wechatSubText = extras.getString(Notification.EXTRA_SUB_TEXT) ?: ""
                    val wechatTicker = sbn.notification.tickerText?.toString() ?: ""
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
                        
                        if (matched) {
                            if (text.isNotBlank()) {
                                // 优先识别"柜号+取件码"特殊格式（如 "6号柜756412，6号柜534065"），逐条保存为自定义短信
                                val lockerEntries = parseLockerEntries(text)
                                if (lockerEntries.isNotEmpty()) {
                                    addLockerEntriesAsCustomSms(context, text, lockerEntries)
                                } else if (shouldSaveBasedOnParse(context, text)) {
                                    addNotificationAsCustomSmsIfNotInInboxDelayed(context, text)
                                }
                            } else {
                                addLog(context, "微信通知内容为空，无法提取正文")
                            }
                        }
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
            val now = System.currentTimeMillis()
            entries.forEachIndexed { index, (code, address) ->
                // 多条时追加序号保证 id 唯一（完成标记与删除均按 id 识别）
                val id = if (entries.size == 1) now.toString() else "${now}_$index"
                addCustomSms(
                    context,
                    SmsModel(
                        id = id,
                        body = "【自定义取件短信】取件码$code，包裹已到$address",
                        timestamp = now
                    )
                )
            }
            addLog(context, "通知保存(柜号取件码${entries.size}条): $rawContent")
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
            val exists = try {
                SmsUtil.inboxContainsBodyRecent(context, content, 12 * 60 * 60 * 1000L)
            } catch (_: Exception) {
                false
            }
            if (!exists) {
                addNotificationAsCustomSms(context, content)
                addLog(context, "通知保存: ${content}")
            } else {
                addLog(context, "通知文本已在短信箱，跳过保存: ${content}")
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
        try {
            // STOP_FOREGROUND_REMOVE 与原 stopForeground(true) 语义完全一致
            stopForeground(Service.STOP_FOREGROUND_REMOVE)
        } catch (_: Exception) {
        }
        super.onDestroy()
    }
}
