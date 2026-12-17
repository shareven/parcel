package com.xxxx.parcel.util

import android.Manifest
import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.content.pm.PackageManager
import android.graphics.drawable.Icon
import android.os.Build
import android.os.Bundle
import androidx.core.app.NotificationCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.xxxx.parcel.MainActivity
import com.xxxx.parcel.model.SmsData
import com.xxxx.parcel.receiver.ReminderReceiver
import org.json.JSONObject

// 未取件提醒：每天在设定时间检查未取快递并发送通知
// （Android 16+ 提升为实时动态胶囊，ColorOS 16 流体云；小米超级岛设备附带岛通知参数）
object ReminderUtil {
    const val CHANNEL_ID = "parcel_pickup_reminder"
    // 流体云岛上的图标在 miui.focus.pics 中的键，与岛参数里的 picInfo.pic 对应
    private const val ISLAND_PIC_LOGO = "miui.focus.pic_logo"
    const val NOTIFICATION_ID = 2001
    private const val REQUEST_CODE = 2001

    fun isEnabled(context: Context): Boolean =
        context.getSharedPreferences("parcel_prefs", Context.MODE_PRIVATE)
            .getBoolean("remind_enabled", false)

    fun getRemindHour(context: Context): Int =
        context.getSharedPreferences("parcel_prefs", Context.MODE_PRIVATE)
            .getInt("remind_hour", 18)

    fun getRemindMinute(context: Context): Int =
        context.getSharedPreferences("parcel_prefs", Context.MODE_PRIVATE)
            .getInt("remind_minute", 0)

    fun saveReminder(context: Context, enabled: Boolean, hour: Int, minute: Int) {
        context.getSharedPreferences("parcel_prefs", Context.MODE_PRIVATE).edit()
            .putBoolean("remind_enabled", enabled)
            .putInt("remind_hour", hour)
            .putInt("remind_minute", minute)
            .apply()
        schedule(context)
    }

    // 下一次触发时间：今天该时间点，已过则明天
    fun nextTriggerTime(hour: Int, minute: Int): Long {
        val cal = java.util.Calendar.getInstance().apply {
            set(java.util.Calendar.HOUR_OF_DAY, hour)
            set(java.util.Calendar.MINUTE, minute)
            set(java.util.Calendar.SECOND, 0)
            set(java.util.Calendar.MILLISECOND, 0)
        }
        if (cal.timeInMillis <= System.currentTimeMillis()) {
            cal.add(java.util.Calendar.DAY_OF_YEAR, 1)
        }
        return cal.timeInMillis
    }

    // 能否精确触发：Android 12+ 需系统「闹钟和提醒」权限（应用不能代开，只能引导用户去设置页）
    fun canScheduleExact(context: Context): Boolean {
        val am = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        return Build.VERSION.SDK_INT < 31 || am.canScheduleExactAlarms()
    }

    // 跳转到系统「闹钟和提醒」设置页；没有该页面时退到应用详情页
    fun openExactAlarmSettings(context: Context) {
        val pkg = context.packageName
        val candidates = listOf(
            Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM).putExtra(Settings.EXTRA_APP_PACKAGE, pkg),
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$pkg"))
        )
        for (intent in candidates) {
            try {
                context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                return
            } catch (_: ActivityNotFoundException) {
            }
        }
    }

    // 按设置安排/取消每日提醒：允许时用精确闹钟准点触发，否则退化为非精确（可能延迟几分钟）
    fun schedule(context: Context) {
        val am = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val pi = alarmPendingIntent(context)
        if (!isEnabled(context)) {
            am.cancel(pi)
            return
        }
        val trigger = nextTriggerTime(getRemindHour(context), getRemindMinute(context))
        if (canScheduleExact(context)) {
            try {
                am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, trigger, pi)
                return
            } catch (_: SecurityException) {
            }
        }
        am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, trigger, pi)
    }

    private fun alarmPendingIntent(context: Context): PendingIntent =
        PendingIntent.getBroadcast(
            context,
            REQUEST_CODE,
            Intent(context, ReminderReceiver::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

    // 当前时间筛选与自定义规则下的未取件列表。
    // 与首页/小部件保持一致：按地址分组后的去重结果，且已排除已取件
    suspend fun loadUnpicked(context: Context): List<SmsData> {
        val parser = SmsParser()
        loadCustomRulesToParser(context, parser)
        val completedIds = getCustomList(context, "completedIds").toList()
        val mappings = getAddressMappings(context)
        val (smsList, customList) = SmsProcessor.loadMessages(context, getIndex(context))
        val result = SmsProcessor.process(smsList + customList, parser, completedIds, mappings)
        return result.parcels.flatMap { it.smsDataList }.filter { !it.isCompleted }
    }

    // 待取件数：一条短信含多个取件码时按码数计，与首页地址后的（N）一致
    fun pendingCount(unpicked: List<SmsData>): Int =
        unpicked.sumOf { it.code.split(", ").size }

    // 提醒通知当前是否正在显示（用户点「停止提醒」后不再刷新）
    fun isReminderShown(context: Context): Boolean = try {
        context.getSystemService(NotificationManager::class.java)
            ?.activeNotifications?.any { it.id == NOTIFICATION_ID } == true
    } catch (_: Exception) {
        false
    }

    // 到件、标记已取件等数据变化后：若提醒正在显示，按最新数据更新数量与内容，全部取完则收起
    suspend fun refreshIfShown(context: Context) {
        if (!isReminderShown(context)) return
        val unpicked = loadUnpicked(context)
        if (unpicked.isEmpty()) cancelNotification(context) else postReminder(context, unpicked)
    }

    fun refreshAsync(context: Context) {
        CoroutineScope(Dispatchers.IO).launch {
            try {
                refreshIfShown(context)
            } catch (_: Exception) {
            }
        }
    }

    fun canPostNotifications(context: Context): Boolean {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS)
            != PackageManager.PERMISSION_GRANTED
        ) return false
        return NotificationManagerCompat.from(context).areNotificationsEnabled()
    }

    // 发送未取件提醒通知。
    // Android 16+：请求提升为实时动态（Live Updates）——状态栏胶囊常驻，ColorOS 16 上映射为流体云；
    // 旧系统：退化为普通高优先级通知。小米超级岛设备附带 miui.focus.param（best-effort）。
    fun postReminder(context: Context, unpicked: List<SmsData>) {
        if (unpicked.isEmpty() || !canPostNotifications(context)) return
        val nm = context.getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= 26 && nm?.getNotificationChannel(CHANNEL_ID) == null) {
            nm?.createNotificationChannel(
                NotificationChannel(CHANNEL_ID, "未取件提醒", NotificationManager.IMPORTANCE_HIGH)
            )
        }
        val count = pendingCount(unpicked)
        val title = if (count == 1) "有 1 个包裹待取" else "有 $count 个包裹待取"
        val lines = buildLines(unpicked)
        val fullText = lines.take(5).joinToString("\n")
        val openIntent = PendingIntent.getActivity(
            context,
            0,
            Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val islandExtra = Bundle().apply {
            putString("miui.focus.param", buildIslandParam(count, lines))
            // 岛图标：不传时系统会拿通知小图标顶上（铃铛在小尺寸下像闹钟），这里显式传应用 logo
            putBundle(
                "miui.focus.pics", Bundle().apply {
                    putParcelable(
                        ISLAND_PIC_LOGO,
                        Icon.createWithResource(context, com.xxxx.parcel.R.drawable.ic_notification_logo)
                    )
                }
            )
        }
        // 小图标用应用 logo：流体云胶囊/超级岛取的就是小图标，厂商系统会原样显示彩色 logo；
        // 原生系统状态栏只取透明度，会显示为 logo 的单色剪影
        val icon = com.xxxx.parcel.R.drawable.ic_notification_logo
        val notification = if (Build.VERSION.SDK_INT >= 36) {
            // 实时动态要求：标准/BigTextStyle、ongoing、有 contentTitle、无自定义视图
            Notification.Builder(context, CHANNEL_ID)
                .setSmallIcon(icon)
                // 强调色设为紫色：胶囊/流体云背景与文字颜色由系统控制，渐变不可自定义，此为 best-effort
                .setColor(0xFF6750A4.toInt())
                .setContentTitle(title)
                // 通知栏显示应用 logo：不设 largeIcon 时系统会拿单色小图标顶上
                .setLargeIcon(Icon.createWithResource(context, icon))
                .setContentText(lines.first())
                .setStyle(Notification.BigTextStyle().bigText(fullText))
                .setContentIntent(openIntent)
                .setOngoing(true)
                .setCategory(Notification.CATEGORY_REMINDER)
                .setShowWhen(false)
                .setShortCriticalText("${count}件待取")
                // Notification.EXTRA_REQUEST_PROMOTED_ONGOING 的值（本机 SDK 未导出常量，直接写字面量）
                .addExtras(Bundle().apply { putBoolean("android.requestPromotedOngoing", true) })
                .addExtras(islandExtra)
                .build()
        } else {
            // Android 15 及以下统一走自定义视图：标准通知的大图标固定在右侧，
            // 这里把彩色 logo 放到左侧；小图标按官方规范用单色铃铛剪影（Android 12+ 系统会用 setColor 上色）
            val content = android.widget.RemoteViews(context.packageName, com.xxxx.parcel.R.layout.notification_reminder).apply {
                setTextViewText(com.xxxx.parcel.R.id.notif_title, title)
                setTextViewText(com.xxxx.parcel.R.id.notif_text, fullText)
            }
            NotificationCompat.Builder(context, CHANNEL_ID)
                .setSmallIcon(com.xxxx.parcel.R.drawable.ic_notification)
                .setColor(0xFF6750A4.toInt())
                .setContentTitle(title)
                .setContentText(lines.first())
                .setContent(content)
                .setStyle(NotificationCompat.DecoratedCustomViewStyle())
                .setContentIntent(openIntent)
                .setAutoCancel(true)
                .setCategory(NotificationCompat.CATEGORY_REMINDER)
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .addExtras(islandExtra)
                .build()
        }
        try {
            NotificationManagerCompat.from(context).notify(NOTIFICATION_ID, notification)
        } catch (_: SecurityException) {
        }
    }

    // 通知正文：同一地址只显示一行「地址：码1  码2」。
    // 柜号去重：所有码在同一个柜子时只在行首写一次「N号柜」；地址本身是「N号柜」时行内不再写柜号；
    // 多个柜子时每个码前带自己的「N号柜」（与地址柜号相同的省略）
    private fun buildLines(unpicked: List<SmsData>): List<String> =
        unpicked.groupBy { it.address }.map { (address, list) ->
            val items = list.map { it.lockerNumber.trim() to formatPickupCode(it.code) }
            val addressLocker = Regex("(\\d+)号柜$").find(address)?.groupValues?.get(1)
            val lockers = items.map { it.first }.filter { it.isNotEmpty() }.distinct()
            val singleLocker = lockers.singleOrNull()?.takeIf { it != addressLocker }
            val body = if (singleLocker != null && items.all { it.first == singleLocker }) {
                "${singleLocker}号柜 " + items.joinToString("  ") { it.second }
            } else {
                items.joinToString("  ") { (locker, code) ->
                    if (locker.isEmpty() || locker == addressLocker) code else "${locker}号柜 $code"
                }
            }
            "$address：$body"
        }

    // 小米超级岛扩展参数（best-effort）：按澎湃OS 3 官方 param_v2.param_island 结构。
    // 大岛 A 区 = logo + 文本（frontTitle/title/content），B 区 = logo；小岛 = logo。
    // picInfo.type 1 的图片来自 miui.focus.pics 中同名的 Icon，不传则系统回落到小图标
    private fun buildIslandParam(count: Int, lines: List<String>): String {
        val first = lines.firstOrNull()?.take(20) ?: ""
        val logo = JSONObject().put("type", 1).put("pic", ISLAND_PIC_LOGO)
        val island = JSONObject()
            .put("islandProperty", 1)
            .put(
                "bigIslandArea",
                JSONObject()
                    .put(
                        "imageTextInfoLeft",
                        JSONObject()
                            .put("type", 1)
                            .put("picInfo", logo)
                            .put(
                                "textInfo",
                                JSONObject()
                                    .put("frontTitle", "待取件")
                                    .put("title", if (count == 1) "1件" else "${count}件")
                                    .put("content", first)
                                    .put("useHighLight", false)
                            )
                    )
                    .put("picInfo", JSONObject(logo.toString()))
            )
            .put("smallIslandArea", JSONObject().put("picInfo", JSONObject(logo.toString())))
        return JSONObject()
            .put(
                "param_v2", JSONObject()
                    .put("business", "parcel_pickup_reminder")
                    .put("param_island", island)
            )
            .toString()
    }

    fun cancelNotification(context: Context) {
        NotificationManagerCompat.from(context).cancel(NOTIFICATION_ID)
    }

    // 实时动态（状态栏胶囊 / ColorOS 流体云）是否已允许：Android 16+ 且用户未在系统设置里关闭。
    // 该开关属于用户级系统设置，应用不能代开，只能检测并引导用户前往设置页
    fun canPostPromoted(context: Context): Boolean {
        val nm = context.getSystemService(NotificationManager::class.java) ?: return false
        return Build.VERSION.SDK_INT >= 36 && nm.canPostPromotedNotifications()
    }

    // 跳转到系统的实时动态开关所在页面。
    // OPPO / 小米：应用自己的通知管理页里就有「流体云」「焦点通知」开关，优先直接打开；
    // 其他品牌：先开系统「实时动态」设置页，没有则退到应用通知设置，再退到应用详情页
    fun openPromotionSettings(context: Context) {
        val pkg = context.packageName
        val appNotification = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
            .putExtra(Settings.EXTRA_APP_PACKAGE, pkg)
        val promotion = Intent(Settings.ACTION_APP_NOTIFICATION_PROMOTION_SETTINGS)
            .putExtra(Settings.EXTRA_APP_PACKAGE, pkg)
        val appDetails = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$pkg"))
        val candidates = when (PermissionCheckUtil.rom()) {
            PermissionCheckUtil.Rom.OPLUS, PermissionCheckUtil.Rom.XIAOMI ->
                listOf(appNotification, promotion, appDetails)
            else -> listOf(promotion, appNotification, appDetails)
        }
        for (intent in candidates) {
            try {
                context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                return
            } catch (_: Exception) {
            }
        }
    }

    // 各品牌「实时动态」功能的叫法与设置路径。
    // 胶囊 / 流体云等开关由厂商系统单独控制，应用不能代开，只能按品牌引导用户去对应页面手动开启
    fun liveNotifyName(rom: PermissionCheckUtil.Rom = PermissionCheckUtil.rom()): String = when (rom) {
        PermissionCheckUtil.Rom.OPLUS -> "ColorOS 流体云"
        PermissionCheckUtil.Rom.XIAOMI -> "小米焦点通知（超级岛）"
        PermissionCheckUtil.Rom.SAMSUNG -> "三星实时窗"
        PermissionCheckUtil.Rom.HUAWEI -> "华为实况窗"
        PermissionCheckUtil.Rom.HONOR -> "荣耀灵动胶囊"
        PermissionCheckUtil.Rom.VIVO -> "vivo 原子岛"
        else -> "Android 16 实时动态"
    }

    fun liveNotifyTitle(rom: PermissionCheckUtil.Rom = PermissionCheckUtil.rom()): String = when (rom) {
        PermissionCheckUtil.Rom.OPLUS -> "开启流体云"
        PermissionCheckUtil.Rom.XIAOMI -> "开启焦点通知"
        PermissionCheckUtil.Rom.SAMSUNG -> "开启实时窗"
        PermissionCheckUtil.Rom.HUAWEI -> "开启实况窗"
        PermissionCheckUtil.Rom.HONOR -> "开启灵动胶囊"
        PermissionCheckUtil.Rom.VIVO -> "开启原子岛"
        else -> "开启实时动态"
    }

    fun liveNotifyDesc(rom: PermissionCheckUtil.Rom = PermissionCheckUtil.rom()): String = when (rom) {
        PermissionCheckUtil.Rom.OPLUS ->
            "设置 → 通知与控制中心 → 流体云 → 应用提醒栏 → Parcel 取件码 → 开启，提醒方式选「状态栏」；Parcel 取件码的应用通知管理页里也有「流体云」开关，点右侧直接打开"
        PermissionCheckUtil.Rom.XIAOMI ->
            "桌面长按「Parcel 取件码」图标 → 应用信息 → 通知管理 → 开启「焦点通知」，点右侧直接打开该页；没有该项说明小米尚未向本应用开放"
        PermissionCheckUtil.Rom.SAMSUNG ->
            "设置 → 锁定屏幕和息屏提醒 → 实时窗（Now Bar）→ 实时通知 → 查看全部 → 开启 Parcel 取件码"
        PermissionCheckUtil.Rom.HUAWEI ->
            "设置 → 通知和状态栏 → 实况窗 → 开启 Parcel 取件码；旧版本在 通知和状态栏 → 状态栏 → 显示实况窗"
        PermissionCheckUtil.Rom.HONOR ->
            "设置 → 通知和状态栏 → 灵动胶囊 → 开启对应服务；第三方应用由 YOYO 建议提供，列表里没有 Parcel 取件码说明暂未开放"
        PermissionCheckUtil.Rom.VIVO ->
            "设置 → 通知与状态栏 → 原子岛 → 开启 Parcel 取件码；没有该项说明该机型暂不支持"
        else ->
            "系统设置 → 应用 → Parcel 取件码 → 通知 → 开启「实时动态」"
    }
}
