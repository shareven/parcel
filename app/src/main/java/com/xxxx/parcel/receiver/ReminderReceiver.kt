package com.xxxx.parcel.receiver

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.content.ContextCompat
import com.xxxx.parcel.service.ReminderCountdownService
import com.xxxx.parcel.util.ReminderUtil
import com.xxxx.parcel.util.addLog
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

// 每日未取件提醒：开启精确时钟时系统闹钟在设定时间前 60 秒唤醒，由倒计时服务按系统时钟掐点发提醒；
// 关闭时闹钟直接排在设定时间，直接检查并提醒。系统不允许拉起前台服务、或闹钟来得太晚/太早时同样走直接提醒
class ReminderReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val firedAt = System.currentTimeMillis()
        // 先安排下一次（可能是今天稍后的另一个时间点），保证每日提醒不中断
        ReminderUtil.schedule(context, immediate = false)
        // 闹钟携带本次的目标时间；旧版排的闹钟没有该参数时，取离现在最近的提醒时间
        val scheduledAt = intent.getLongExtra(ReminderUtil.EXTRA_TARGET, 0L).takeIf { it > 0L }
            ?: ReminderUtil.nearestTarget(context, firedAt)
        val remain = scheduledAt - firedAt
        if (remain >= ReminderUtil.MIN_COUNTDOWN_MS && remain <= ReminderUtil.LEAD_MS + ReminderUtil.MAX_EARLY_MS) {
            try {
                ContextCompat.startForegroundService(
                    context,
                    Intent(context, ReminderCountdownService::class.java)
                        .putExtra(ReminderCountdownService.EXTRA_TARGET, scheduledAt)
                        .putExtra(ReminderCountdownService.EXTRA_FIRED_AT, firedAt)
                )
                return
            } catch (e: Exception) {
                addLog(context, "倒计时服务无法启动，直接提醒: ${e.message}")
            }
        }
        // 系统实际触发比设定时间晚了多少秒：用于区分「系统晚触发」和「解析/发通知慢」
        val lateSec = ((firedAt - scheduledAt) / 1000).toInt()
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val unpicked = ReminderUtil.loadUnpicked(context)
                if (unpicked.isNotEmpty()) {
                    ReminderUtil.postReminder(context, unpicked)
                    val costSec = String.format("%.1f", (System.currentTimeMillis() - firedAt) / 1000.0)
                    val lateText = if (lateSec in 0..3600) "系统晚触发 $lateSec 秒，" else ""
                    addLog(context, "未取件提醒：${unpicked.size} 个待取（${lateText}解析+发通知 $costSec 秒）")
                } else {
                    ReminderUtil.cancelNotification(context)
                }
            } catch (e: Exception) {
                addLog(context, "未取件提醒出错: ${e.message}")
            } finally {
                pending.finish()
            }
        }
    }
}
