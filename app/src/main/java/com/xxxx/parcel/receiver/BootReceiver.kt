package com.xxxx.parcel.receiver

import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.appwidget.AppWidgetManager
import androidx.core.app.NotificationManagerCompat
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import com.xxxx.parcel.service.ListenerKeepAliveService
import com.xxxx.parcel.service.ParcelNotificationListenerService
import com.xxxx.parcel.util.ReminderUtil
import com.xxxx.parcel.util.getMainSwitch
import com.xxxx.parcel.widget.ParcelWidget
import com.xxxx.parcel.widget.ParcelWidgetLarge
import com.xxxx.parcel.widget.ParcelWidgetXL
import com.xxxx.parcel.worker.NotificationListenerHealthWorker
import java.util.concurrent.TimeUnit

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action
        if (action == Intent.ACTION_BOOT_COMPLETED ||
            action == Intent.ACTION_USER_UNLOCKED ||
            action == Intent.ACTION_MY_PACKAGE_REPLACED) {
            // 重启/升级后恢复每日未取件提醒
            ReminderUtil.schedule(context)
            val enabled = NotificationManagerCompat.getEnabledListenerPackages(context).contains(context.packageName)
            if (!enabled) return
            // 开机/升级完成是系统豁免的前台服务启动时机，立即拉起保活服务保持进程存活
            if (getMainSwitch(context)) {
                ListenerKeepAliveService.start(context)
            }
            val pm = context.packageManager
            val cn = ComponentName(context, ParcelNotificationListenerService::class.java)
            pm.setComponentEnabledSetting(
                cn,
                PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
                PackageManager.DONT_KILL_APP,
            )
            pm.setComponentEnabledSetting(
                cn,
                PackageManager.COMPONENT_ENABLED_STATE_ENABLED,
                PackageManager.DONT_KILL_APP,
            )

            try {
                ParcelWidget.updateAppWidget(
                    context,
                    AppWidgetManager.getInstance(context),
                    null,
                    null
                )
                ParcelWidget.updateAllByProvider(context, ParcelWidgetLarge::class.java, null)
                ParcelWidget.updateAllByProvider(context, ParcelWidgetXL::class.java, null)
            } catch (_: Throwable) {}

            try {
                val healthWork = PeriodicWorkRequestBuilder<NotificationListenerHealthWorker>(
                    15, TimeUnit.MINUTES
                ).build()
                WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                    NotificationListenerHealthWorker.WORK_NAME,
                    ExistingPeriodicWorkPolicy.KEEP,
                    healthWork
                )
            } catch (_: Throwable) {}
        }
    }
}
