package com.xxxx.parcel.receiver

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.xxxx.parcel.util.ReminderUtil
import com.xxxx.parcel.util.addLog
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.util.Calendar

// 每日未取件提醒：到达设定时间时检查未取快递并发送通知
class ReminderReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        // 先安排下一次，保证每日提醒不中断
        ReminderUtil.schedule(context)
        val firedAt = System.currentTimeMillis()
        // 系统实际触发比设定时间晚了多少秒：用于区分「系统晚触发」和「解析/发通知慢」
        val scheduledAt = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, ReminderUtil.getRemindHour(context))
            set(Calendar.MINUTE, ReminderUtil.getRemindMinute(context))
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis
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
