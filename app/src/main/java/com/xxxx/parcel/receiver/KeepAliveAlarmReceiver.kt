package com.xxxx.parcel.receiver

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.xxxx.parcel.service.ListenerKeepAliveService
import com.xxxx.parcel.util.getMainSwitch

// 5 分钟兜底闹钟：进程被杀后系统偶尔不自动拉起（日志里出现过 5 分钟空窗），闹钟到点把保活服务拉起来
class KeepAliveAlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        // 主开关关闭时不再续期闹钟，重新开启时由 start() 再安排
        if (!getMainSwitch(context)) return
        ListenerKeepAliveService.start(context)
    }
}
