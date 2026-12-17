package com.xxxx.parcel.util

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import com.xxxx.parcel.widget.ParcelWidget
import com.xxxx.parcel.widget.ParcelWidgetLarge
import com.xxxx.parcel.widget.ParcelWidgetLargeMiui
import com.xxxx.parcel.widget.ParcelWidgetMiui
import com.xxxx.parcel.widget.ParcelWidgetXL

// 一键把桌面小部件（取件卡片）添加到桌面：系统弹出确认框，需桌面支持（Android 8+）
object WidgetPinUtil {
    fun isSupported(context: Context): Boolean = try {
        (context.getSystemService(Context.APPWIDGET_SERVICE) as AppWidgetManager)
            .isRequestPinAppWidgetSupported
    } catch (_: Exception) {
        false
    }

    // 当前设备可添加的小部件：小米用 MIUI 专用 provider，其余用标准 provider。标签只区分小/中/大，不写格数
    fun providers(): List<Pair<String, Class<out AppWidgetProvider>>> =
        if (PermissionUtil.isMIUI()) listOf(
            "小卡片" to ParcelWidgetMiui::class.java,
            "中卡片" to ParcelWidgetLargeMiui::class.java,
        )
        else listOf(
            "小卡片" to ParcelWidget::class.java,
            "中卡片" to ParcelWidgetLarge::class.java,
            "大卡片" to ParcelWidgetXL::class.java,
        )

    // 桌面上已添加的该尺寸小部件个数：添加前记一次，添加后延时再查一次，个数增加即添加成功
    fun widgetCount(context: Context, provider: Class<out AppWidgetProvider>): Int = try {
        (context.getSystemService(Context.APPWIDGET_SERVICE) as AppWidgetManager)
            .getAppWidgetIds(ComponentName(context, provider)).size
    } catch (_: Exception) {
        0
    }

    // 请求系统弹出「添加到桌面」确认框；返回是否已发起（桌面不支持或失败返回 false）
    fun requestPin(context: Context, provider: Class<out AppWidgetProvider>): Boolean {
        return try {
            val manager = context.getSystemService(Context.APPWIDGET_SERVICE) as AppWidgetManager
            if (!manager.isRequestPinAppWidgetSupported) return false
            manager.requestPinAppWidget(ComponentName(context, provider), null, null)
            true
        } catch (_: Exception) {
            false
        }
    }
}
