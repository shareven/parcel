package com.xxxx.parcel.receiver

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/**
 * 空组件：没有 intent-filter，永远不会被调用。
 * 只用来切换启用状态以触发 PACKAGE_CHANGED，让系统重新绑定通知监听
 * （见 ParcelNotificationListenerService.triggerSystemRebind）。
 */
class RebindTriggerReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) = Unit
}
