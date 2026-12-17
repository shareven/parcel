package com.xxxx.parcel.service

import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.util.Log
import com.xxxx.parcel.util.ReminderUtil
import com.xxxx.parcel.util.addLog
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

// 每日提醒的倒计时前台服务：系统闹钟提前 60 秒唤醒后启动，持有 wake lock 并每秒刷新胶囊上的系统时钟，
// 到达设定时刻按 System.currentTimeMillis() 掐点发正式提醒，把系统投递闹钟的延迟消化在这 60 秒里
class ReminderCountdownService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var wakeLock: PowerManager.WakeLock? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val target = intent?.getLongExtra(EXTRA_TARGET, 0L) ?: 0L
        val firedAt = intent?.getLongExtra(EXTRA_FIRED_AT, 0L) ?: 0L
        val remain = target - System.currentTimeMillis()
        // 保险：闹钟早得离谱（如系统时钟被调整）或早已过点时不等待，直接走原路径
        if (remain > ReminderUtil.LEAD_MS + ReminderUtil.MAX_EARLY_MS || remain < -60_000L) {
            stopSelf()
            return START_NOT_STICKY
        }
        val clock = ReminderUtil.formatClock(System.currentTimeMillis())
        // 先以普通通知发出胶囊再转前台：ColorOS 会把前台服务通知推迟 10 秒才显示，普通通知会立刻上岛
        ReminderUtil.postCountdown(this, clock, target)
        try {
            val notification = ReminderUtil.countdownNotification(this, clock, target)
            if (Build.VERSION.SDK_INT >= 34) {
                startForeground(
                    ReminderUtil.COUNTDOWN_NOTIFICATION_ID, notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_SHORT_SERVICE
                )
            } else {
                startForeground(ReminderUtil.COUNTDOWN_NOTIFICATION_ID, notification)
            }
        } catch (e: Exception) {
            // 前台服务拉不起来时仍靠 wake lock 掐点，只是进程可能被系统回收
            addLog(this, "倒计时前台服务启动失败: ${e.message}")
        }
        wakeLock = getSystemService(PowerManager::class.java)
            ?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "Parcel:ReminderCountdown")?.apply {
                setReferenceCounted(false)
                acquire(remain + 30_000L)
            }
        Log.i(
            TAG,
            "countdown start target=${ReminderUtil.formatClock(target, true)} " +
                "alarmLateMs=${firedAt - (target - ReminderUtil.LEAD_MS)} remainMs=$remain"
        )
        scope.launch { run(target, firedAt) }
        return START_NOT_STICKY
    }

    private suspend fun run(target: Long, firedAt: Long) {
        try {
            var lastClock = ""
            while (true) {
                val now = System.currentTimeMillis()
                val remain = target - now
                if (remain <= 0) break
                val clock = ReminderUtil.formatClock(now)
                if (clock != lastClock) {
                    lastClock = clock
                    ReminderUtil.postCountdown(this, clock, target)
                }
                // 对齐到下一个秒边界（多留几毫秒余量），最后一段最多睡到目标时刻
                delay(minOf(remain, 1000 - now % 1000 + 5))
            }
            val firedTime = System.currentTimeMillis()
            val offsetMs = firedTime - target
            val alarmLateSec = ((firedAt - (target - ReminderUtil.LEAD_MS)) / 1000).coerceAtLeast(0)
            Log.i(TAG, "countdown fired offsetMs=$offsetMs alarmLateSec=$alarmLateSec")
            // 先收起倒计时胶囊再发正式提醒，避免两条通知短暂并存被系统合并成一组
            stopForeground(STOP_FOREGROUND_REMOVE)
            ReminderUtil.cancelCountdown(this)
            if (ReminderUtil.isEnabled(this)) {
                val unpicked = ReminderUtil.loadUnpicked(this)
                if (unpicked.isNotEmpty()) {
                    ReminderUtil.postReminder(this, unpicked)
                    val costSec = String.format("%.2f", (System.currentTimeMillis() - firedTime) / 1000.0)
                    addLog(
                        this,
                        "未取件提醒：${unpicked.size} 个待取（闹钟晚唤醒 $alarmLateSec 秒，掐点误差 $offsetMs 毫秒，解析+发通知 $costSec 秒）"
                    )
                } else {
                    ReminderUtil.cancelNotification(this)
                }
            }
        } catch (e: Exception) {
            addLog(this, "提醒倒计时出错: ${e.message}")
        } finally {
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
        }
    }

    override fun onDestroy() {
        wakeLock?.let { if (it.isHeld) it.release() }
        wakeLock = null
        super.onDestroy()
    }

    companion object {
        private const val TAG = "ParcelReminder"
        const val EXTRA_TARGET = "target"
        const val EXTRA_FIRED_AT = "fired_at"
    }
}
