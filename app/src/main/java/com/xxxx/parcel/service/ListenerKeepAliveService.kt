package com.xxxx.parcel.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.ActivityManager
import android.app.AlarmManager
import android.app.ApplicationExitInfo
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.drawable.Icon
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Process
import android.os.SystemClock
import android.service.notification.NotificationListenerService
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.xxxx.parcel.receiver.KeepAliveAlarmReceiver
import com.xxxx.parcel.util.addLog
import com.xxxx.parcel.util.formatDuration
import com.xxxx.parcel.util.getLastCheckOkAt
import com.xxxx.parcel.util.getListenerLastConnectedAt
import com.xxxx.parcel.util.getMainSwitch
import com.xxxx.parcel.util.getPrefLong
import com.xxxx.parcel.util.setLastCheckOkAt
import com.xxxx.parcel.util.putPrefLong
import java.util.concurrent.atomic.AtomicLong

// 常驻前台保活服务：只负责保持进程存活，并定期检查/恢复通知监听连接。
// 不能用 dataSync 类型：Android 15+ 对 dataSync 前台服务有 6 小时后台超时，超时后不 stopSelf 会被系统杀死。
class ListenerKeepAliveService : Service() {

    private val handler = Handler(Looper.getMainLooper())

    private val screenOnReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent?) {
            if (intent?.action == Intent.ACTION_SCREEN_ON) {
                requestRebindIfDisconnected(applicationContext, "亮屏检查")
            }
        }
    }

    private val checkRunnable = object : Runnable {
        override fun run() {
            requestRebindIfDisconnected(applicationContext, "保活检查")
            handler.postDelayed(this, CHECK_INTERVAL_MS)
        }
    }

    override fun onCreate() {
        super.onCreate()
        // 服务随进程创建：记录进程启动，便于识别“进程被回收后重新拉起”导致的监听重连
        addLog(applicationContext, "保活服务启动（进程 ${Process.myPid()}）")
        logLastProcessExit(applicationContext)
        createChannel()
        // ACTION_SCREEN_ON 为受保护系统广播，只能动态注册
        try {
            registerReceiver(screenOnReceiver, IntentFilter(Intent.ACTION_SCREEN_ON))
        } catch (_: Throwable) {
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        try {
            startForeground(NOTIFICATION_ID, buildNotification())
        } catch (_: Throwable) {
        }
        // intent 为 null 表示是 START_STICKY 在进程被杀后的自动重启，而不是代码主动启动
        if (intent == null) {
            addLog(
                applicationContext,
                "保活服务被系统重新拉起：进程曾被系统回收",
                sync = true
            )
        }
        handler.removeCallbacks(checkRunnable)
        // 首次检查延迟，给系统绑定通知监听留出时间
        handler.postDelayed(checkRunnable, FIRST_CHECK_DELAY_MS)
        return START_STICKY
    }

    override fun onDestroy() {
        handler.removeCallbacks(checkRunnable)
        try {
            unregisterReceiver(screenOnReceiver)
        } catch (_: Throwable) {
        }
        // 系统停止服务时进程通常也会结束，同步落盘
        addLog(applicationContext, "保活服务被停止", sync = true)
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun buildNotification(): Notification =
        NotificationCompat.Builder(this, CHANNEL_ID)
            .setOngoing(true)
            .setSmallIcon(com.xxxx.parcel.R.drawable.ic_notification_logo)
            .setLargeIcon(Icon.createWithResource(this, com.xxxx.parcel.R.drawable.ic_notification_logo))
            .setContentTitle("取件通知监听")
            .setContentText("监听已开启")
            .setPriority(NotificationCompat.PRIORITY_MIN)
            .build()

    private fun createChannel() {
        if (Build.VERSION.SDK_INT >= 26) {
            val mgr = getSystemService(NotificationManager::class.java)
            if (mgr?.getNotificationChannel(CHANNEL_ID) == null) {
                val ch = NotificationChannel(
                    CHANNEL_ID,
                    "监听状态",
                    NotificationManager.IMPORTANCE_MIN
                )
                ch.setShowBadge(false)
                ch.enableLights(false)
                ch.enableVibration(false)
                mgr?.createNotificationChannel(ch)
            }
        }
    }

    companion object {
        private const val CHANNEL_ID = "parcel_notify_channel"
        // 与旧版通知监听服务的常驻通知一致，升级后直接替换原通知
        private const val NOTIFICATION_ID = 1001
        private const val FIRST_CHECK_DELAY_MS = 30_000L
        private const val CHECK_INTERVAL_MS = 15 * 60_000L
        private const val REBIND_THROTTLE_MS = 10 * 60_000L
        // 兜底闹钟间隔
        private const val ALARM_INTERVAL_MS = 5 * 60_000L
        // 请求重绑后的复查时间点（相对请求时刻）：系统延迟或丢弃请求时能尽快补发
        private val FAST_RETRY_AT_MS = longArrayOf(15_000L, 30_000L, 60_000L, 120_000L, 240_000L)

        private val lastRebindAt = AtomicLong(0L)
        private val fastRetryHandler = Handler(Looper.getMainLooper())
        @Volatile
        private var appContext: Context? = null
        @Volatile
        private var fastRetryStartAt: Long = 0L

        // 从应用在前台或系统豁免的场景（开机、升级完成）调用；后台调用可能被系统拒绝，静默失败由其他时机兜底
        fun start(context: Context) {
            appContext = context.applicationContext
            scheduleAlarm(context)
            try {
                ContextCompat.startForegroundService(
                    context,
                    Intent(context, ListenerKeepAliveService::class.java)
                )
            } catch (_: Throwable) {
            }
        }

        // 最近一次请求重绑的时间，供监听连上时计算重连耗时
        fun lastRebindAtMillis(): Long = lastRebindAt.get()

        // 监听刚断开时立即请求重绑（不受节流限制），并启动快速复查
        fun requestRebindNow(context: Context) {
            appContext = context.applicationContext
            lastRebindAt.set(System.currentTimeMillis())
            scheduleFastRetry()
            doRequestRebind(context)
        }

        // 监听未连接时请求系统重新绑定，10 分钟内不重复请求，避免刷日志；
        // 日志带上距上次连接/上次检查正常的时间，用于估算断开时长
        fun requestRebindIfDisconnected(context: Context, reason: String) {
            if (ParcelNotificationListenerService.isConnected) {
                // 连接正常：静默记录本次检查时间，作为下次断开时的时间下界
                setLastCheckOkAt(context, System.currentTimeMillis())
                return
            }
            if (!getMainSwitch(context)) return
            if (!isListenerEnabled(context)) return
            val now = System.currentTimeMillis()
            val last = lastRebindAt.get()
            if (now - last < REBIND_THROTTLE_MS) {
                // 节流期内不再请求系统，但僵尸绑定只能靠自救解除，每次检查都拉起一次监听服务
                ParcelNotificationListenerService.kickStartBinding(context)
                return
            }
            if (!lastRebindAt.compareAndSet(last, now)) return
            val detail = listOfNotNull(
                getListenerLastConnectedAt(context).takeIf { it > 0 }
                    ?.let { "上次连接 ${formatDuration(now - it)}前" },
                getLastCheckOkAt(context).takeIf { it > 0 }
                    ?.let { "上次检查正常 ${formatDuration(now - it)}前" }
            ).joinToString("，")
            addLog(
                context,
                "${reason}: 通知监听未连接，请求重新绑定" + if (detail.isEmpty()) "" else "（$detail）"
            )
            scheduleFastRetry()
            doRequestRebind(context)
        }

        // 读取系统记录的最近一次进程退出原因（Android 11+），进程被杀后重新启动时记一条日志，用于定位是谁杀的进程。
        // description 字段常带厂商后台管理的说明（如 ColorOS 的清理标记），reason 见 exitReasonName
        private fun logLastProcessExit(context: Context) {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return
            try {
                val am = context.getSystemService(ActivityManager::class.java) ?: return
                val info = am.getHistoricalProcessExitReasons(context.packageName, 0, 1).firstOrNull() ?: return
                if (info.pid == Process.myPid()) return
                val loggedAt = getPrefLong(context, "listener_last_exit_logged_at")
                if (info.timestamp <= loggedAt) return
                putPrefLong(context, "listener_last_exit_logged_at", info.timestamp)
                val desc = info.description?.takeIf { it.isNotBlank() }?.let { "，描述=$it" } ?: ""
                addLog(
                    context,
                    "上次进程退出：${exitReasonName(info.reason)}$desc（${formatDuration(System.currentTimeMillis() - info.timestamp)}前，pid ${info.pid}，退出时状态=${info.importance}）",
                    sync = true
                )
            } catch (_: Throwable) {
            }
        }

        private fun exitReasonName(reason: Int): String = when (reason) {
            ApplicationExitInfo.REASON_EXIT_SELF -> "自行退出"
            ApplicationExitInfo.REASON_SIGNALED -> "被信号杀死（通常是系统或厂商后台清理）"
            ApplicationExitInfo.REASON_LOW_MEMORY -> "内存不足被回收"
            ApplicationExitInfo.REASON_CRASH,
            ApplicationExitInfo.REASON_CRASH_NATIVE -> "应用崩溃"
            ApplicationExitInfo.REASON_ANR -> "应用无响应(ANR)"
            ApplicationExitInfo.REASON_EXCESSIVE_RESOURCE_USAGE -> "资源占用过高被结束"
            ApplicationExitInfo.REASON_USER_REQUESTED -> "用户主动结束（划掉任务或强行停止）"
            ApplicationExitInfo.REASON_USER_STOPPED -> "用户停止"
            ApplicationExitInfo.REASON_DEPENDENCY_DIED -> "依赖的进程退出"
            ApplicationExitInfo.REASON_OTHER -> "其他"
            else -> "未知($reason)"
        }

        // 5 分钟闹钟兜底：不精确闹钟，待机时也能触发；每次调用都续期
        private fun scheduleAlarm(context: Context) {
            try {
                val am = context.getSystemService(AlarmManager::class.java) ?: return
                val pi = PendingIntent.getBroadcast(
                    context,
                    0,
                    Intent(context, KeepAliveAlarmReceiver::class.java),
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
                am.setAndAllowWhileIdle(
                    AlarmManager.ELAPSED_REALTIME_WAKEUP,
                    SystemClock.elapsedRealtime() + ALARM_INTERVAL_MS,
                    pi
                )
            } catch (_: Throwable) {
            }
        }

        private fun isListenerEnabled(context: Context): Boolean =
            NotificationManagerCompat.getEnabledListenerPackages(context).contains(context.packageName)

        private fun doRequestRebind(context: Context) {
            try {
                NotificationListenerService.requestRebind(
                    ComponentName(context, ParcelNotificationListenerService::class.java)
                )
            } catch (_: Throwable) {
            }
            // 系统在进程被杀后可能不再重绑且 requestRebind 无效，自己把监听服务拉起来兜底
            ParcelNotificationListenerService.kickStartBinding(context)
        }

        private fun scheduleFastRetry() {
            fastRetryStartAt = System.currentTimeMillis()
            fastRetryHandler.removeCallbacks(fastRetryRunnable)
            fastRetryHandler.postDelayed(fastRetryRunnable, FAST_RETRY_AT_MS.first())
        }

        private val fastRetryRunnable = object : Runnable {
            override fun run() {
                val context = appContext ?: return
                val startedAt = fastRetryStartAt
                if (startedAt == 0L) return
                val elapsed = System.currentTimeMillis() - startedAt
                val next = FAST_RETRY_AT_MS.firstOrNull { it > elapsed + 1_000L } ?: return
                if (ParcelNotificationListenerService.isConnected) return
                if (getMainSwitch(context) && isListenerEnabled(context)) {
                    addLog(context, "快速复查: 请求重绑 ${formatDuration(elapsed)}后仍未连接，再次请求")
                    doRequestRebind(context)
                }
                fastRetryHandler.postDelayed(this, next - elapsed)
            }
        }
    }
}
