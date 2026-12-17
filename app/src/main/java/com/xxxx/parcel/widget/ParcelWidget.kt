package com.xxxx.parcel.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.content.Intent
import android.os.Build
import android.util.Log
import android.util.TypedValue
import android.view.View
import android.widget.RemoteViews
import com.xxxx.parcel.util.SmsProcessor
import com.xxxx.parcel.util.getCustomList
import com.xxxx.parcel.util.SmsParser
import com.xxxx.parcel.util.getIndex
import com.xxxx.parcel.util.getPreferLockerAddress
import com.xxxx.parcel.util.formatPickupCode
import com.xxxx.parcel.MainActivity
import com.xxxx.parcel.R
import com.xxxx.parcel.util.getAllSaveData
import com.xxxx.parcel.util.loadCustomRulesToParser
import com.xxxx.parcel.util.ReminderUtil
import com.xxxx.parcel.util.addLog
import com.xxxx.parcel.util.recordCompletedAt
import com.xxxx.parcel.util.saveCustomList
import com.xxxx.parcel.model.ParcelData
import com.xxxx.parcel.model.SmsData
import com.xxxx.parcel.viewmodel.ParcelViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.GlobalScope
import kotlinx.coroutines.launch

/** 小部件一行：一个取件码（同一条短信含多个码时拆成多行），地址为所属取件点 */
private class WidgetRow(val address: String, val code: String, val sms: SmsData)

class ParcelWidget : AppWidgetProvider() {
    override fun onReceive(context: Context, intent: Intent) {

        if (intent.action == ACTION_MARK_DONE) {
            val smsId = intent.getStringExtra(EXTRA_SMS_ID)
            val timestamp = intent.getLongExtra(EXTRA_TIMESTAMP, -1L)
            if (!smsId.isNullOrEmpty() && timestamp >= 0L) {
                markDoneFromWidget(context, smsId, timestamp)
            }
            return
        }

        if ("miui.appwidget.action.APPWIDGET_UPDATE".equals(intent.getAction()) ||
            "com.xxxx.parcel.CUSTOM_SMS_ADDED".equals(intent.getAction())) {

                // 获取 ParcelViewModel 实例
            val viewModel = ParcelViewModel(context = context.applicationContext)
            getAllSaveData(context, viewModel)
            updateAppWidget(
                context,
                AppWidgetManager.getInstance(context),
                null,
                viewModel
            )

        } else {

            super.onReceive(context, intent);

        }

    }

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray
    ) {
        // 获取 ParcelViewModel 实例
        val viewModel = ParcelViewModel(context = context.applicationContext)
        getAllSaveData(context, viewModel)

        // 为每个小部件执行更新
        for (appWidgetId in appWidgetIds) {
            updateAppWidget(context, appWidgetManager, appWidgetId, viewModel)
        }
    }

    override fun onEnabled(context: Context?) {
        super.onEnabled(context)
        // 当第一个小部件被添加时调用
        // 获取 ParcelViewModel 实例
        if(context!=null) {
            val viewModel = ParcelViewModel(context = context.applicationContext)
            getAllSaveData(context, viewModel)
            updateAppWidget(
                context,
                AppWidgetManager.getInstance(context),
                null,
                viewModel
            )
        }
    }

    override fun onDisabled(context: Context?) {
        super.onDisabled(context)
        // 当最后一个小部件被移除时调用
    }

    companion object {
        // 行尾勾选圈点击：标记该短信的取件码为已取件
        private const val ACTION_MARK_DONE = "com.xxxx.parcel.WIDGET_MARK_DONE"
        private const val EXTRA_SMS_ID = "smsId"
        private const val EXTRA_TIMESTAMP = "timestamp"

        // 布局中预置的最大行数，超出部分按小部件实际高度隐藏
        private const val MAX_ROWS = 10

        /**
         * 桌面小部件勾选「已取件」：写入 completedIds（与应用内标记一致），
         * 刷新全部小部件；全部取完则收起未取件提醒（含状态栏实时动态胶囊）
         */
        internal fun markDoneFromWidget(context: Context, smsId: String, timestamp: Long) {
            val completedIds = getCustomList(context, "completedIds")
            val key = "${smsId}_$timestamp"
            completedIds.add(key)
            saveCustomList(context, "completedIds", completedIds)
            // 记录完成时刻，供「N 分钟后自动隐藏」判断
            recordCompletedAt(context, listOf(key))

            val viewModel = ParcelViewModel(context = context.applicationContext)
            getAllSaveData(context, viewModel)
            val manager = AppWidgetManager.getInstance(context)
            ParcelWidget.updateAppWidget(context, manager, null, viewModel)
            ParcelWidgetLarge.updateAppWidget(context, manager, null, viewModel)
            ParcelWidgetXL.updateAppWidget(context, manager, null, viewModel)
            ParcelWidgetMiui.updateAppWidget(context, manager, null, viewModel)
            ParcelWidgetLargeMiui.updateAppWidget(context, manager, null, viewModel)

            // 小部件勾选后同步未取件提醒：全部取完则收起，否则更新数量
            ReminderUtil.refreshAsync(context)
        }

        internal fun updateAppWidget(
            context: Context,
            appWidgetManager: AppWidgetManager,
            appWidgetId: Int?,
            viewModel: ParcelViewModel?
        ) {
            // 如果没有提供 appWidgetId，则更新所有实例
            if (appWidgetId == null) {
                val manager = AppWidgetManager.getInstance(context)
                val ids = manager.getAppWidgetIds(
                    android.content.ComponentName(context, ParcelWidget::class.java)
                )
                for (id in ids) {
                    updateSingleAppWidget(context, manager, id, viewModel)
                }
            } else {
                updateSingleAppWidget(context, appWidgetManager, appWidgetId, viewModel)
            }
        }

        fun updateAllByProvider(
            context: Context,
            providerClass: Class<out AppWidgetProvider>,
            viewModel: ParcelViewModel?
        ) {
            val manager = AppWidgetManager.getInstance(context)
            val ids = manager.getAppWidgetIds(
                android.content.ComponentName(context, providerClass)
            )
            for (id in ids) {
                updateSingleAppWidget(context, manager, id, viewModel)
            }
        }

        fun updateSingleAppWidget(
            context: Context,
            appWidgetManager: AppWidgetManager,
            appWidgetId: Int,
            viewModel: ParcelViewModel?
        ) {
            val parcels = viewModel?.parcelsData?.value
            if (parcels != null && parcels.isNotEmpty()) {
                populateWidgetData(context, appWidgetManager, appWidgetId, parcels)
            } else {
                val parser = SmsParser()
                loadCustomRulesToParser(context, parser)
                val completedIds = getCustomList(context, "completedIds").toList()
                val daysFilter = getIndex(context)

                GlobalScope.launch(Dispatchers.Main) {
                    try {
                        val result = SmsProcessor.loadAndProcess(context, daysFilter, parser, completedIds)
                        populateWidgetData(context, appWidgetManager, appWidgetId, result.parcels)
                    } catch (e: Exception) {
                        Log.e("ParcelWidget", "Error loading SMS: ${e.message}")
                        addLog(context, "桌面小组件加载失败: ${e.message}")
                    }
                }
            }
        }

        private fun populateWidgetData(
            context: Context,
            appWidgetManager: AppWidgetManager,
            appWidgetId: Int,
            parcels: List<ParcelData>
        ) {
            val isSeniorMode = context.getSharedPreferences("parcel_prefs", Context.MODE_PRIVATE)
                .getBoolean("senior_mode", false)
            val textScale = if (isSeniorMode) 2.0f else 1.0f
            val preferLocker = getPreferLockerAddress(context)

            // 展开为「每行一个取件码」的纵向列表，已取件的不显示
            val rows = ArrayList<WidgetRow>()
            for (parcel in parcels) {
                if (parcel.num <= 0) continue
                for (sms in parcel.smsDataList) {
                    if (sms.isCompleted) continue
                    for (single in sms.code.split(",")) {
                        val code = single.trim()
                        if (code.isNotEmpty()) rows.add(WidgetRow(parcel.address, code, sms))
                    }
                }
            }
            val total = rows.size
            // 各取件点的待取数量（用于地址后的括号）
            val countByAddress = rows.groupingBy { it.address }.eachCount()
            // 只有一个取件点时顶部中间显示地点名；多个取件点时留空、改为分组标题显示「地点（N）」
            val showAddress = countByAddress.size > 1
            val title = if (showAddress) "" else (rows.firstOrNull()?.address ?: "")

            // 2×2（含 MIUI 2×2）用精简布局；4×2 / XL / MIUI 大号用带勾选圈的布局
            val provider = appWidgetManager.getAppWidgetInfo(appWidgetId)?.provider?.className
            val isSmall = provider != ParcelWidgetLarge::class.java.name &&
                provider != ParcelWidgetXL::class.java.name &&
                provider != ParcelWidgetLargeMiui::class.java.name
            val layoutRes = if (isSmall) R.layout.widget_layout else R.layout.widget_layout_large
            // 2×2 在长辈模式下空间有限，不显示勾选圈；其余情况都显示
            val showCheck = !isSmall || !isSeniorMode

            // 按小部件当前高度决定最多显示几行，避免底部被裁切
            val maxRows = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val heightDp = appWidgetManager.getAppWidgetOptions(appWidgetId)
                    .getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 0)
                if (heightDp > 0) {
                    ((heightDp - 30f) / (24f * textScale)).toInt().coerceIn(3, MAX_ROWS)
                } else MAX_ROWS
            } else MAX_ROWS

            fun id(name: String) = context.resources.getIdentifier(name, "id", context.packageName)
            val pendingFlags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE

            // 构建 RemoteViews 对象
            val views = RemoteViews(context.packageName, layoutRes).apply {
                // 顶部：左「＋」添加入口，中间地点名，右「N 待取件」（两端分开，避免误触）
                setTextViewText(R.id.widget_title, title)
                setViewVisibility(R.id.widget_count, if (total == 0) View.GONE else View.VISIBLE)
                setTextViewText(R.id.widget_count, total.toString())
                setTextViewText(R.id.widget_count_label, if (total == 0) "暂无待取件" else "待取件")
                setTextViewTextSize(R.id.widget_title, TypedValue.COMPLEX_UNIT_SP, 13f * textScale)
                setTextViewTextSize(R.id.widget_count, TypedValue.COMPLEX_UNIT_SP, 16f * textScale)
                setTextViewTextSize(R.id.widget_count_label, TypedValue.COMPLEX_UNIT_SP, 13f * textScale)
                setTextViewTextSize(R.id.widget_add, TypedValue.COMPLEX_UNIT_SP, 20f * textScale)

                // 点击主体：打开应用
                val openAppIntent = Intent(context, MainActivity::class.java).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
                }
                setOnClickPendingIntent(
                    R.id.widget_container,
                    PendingIntent.getActivity(context, 0, openAppIntent, pendingFlags)
                )
                // 点击「+」：直接进入添加取件码页
                val addIntent = Intent(context, MainActivity::class.java).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
                    putExtra(MainActivity.EXTRA_OPEN_ADD_CUSTOM, true)
                }
                setOnClickPendingIntent(
                    R.id.widget_add,
                    PendingIntent.getActivity(context, 1, addIntent, pendingFlags)
                )

                for (i in 1..MAX_ROWS) {
                    val rowId = id("widget_row$i")
                    if (rowId == 0) break
                    val row = rows.getOrNull(i - 1)
                    if (row == null || i > maxRows) {
                        setViewVisibility(rowId, View.GONE)
                        continue
                    }
                    setViewVisibility(rowId, View.VISIBLE)

                    val codeText = formatPickupCode(row.code) +
                        if (!preferLocker && row.sms.lockerNumber.isNotEmpty()) " • ${row.sms.lockerNumber}号柜" else ""
                    val codeId = id("widget_code$i")
                    setTextViewText(codeId, codeText)
                    setTextViewTextSize(codeId, TypedValue.COMPLEX_UNIT_SP, 16f * textScale)

                    // 多个取件点时，地址只在该组第一行上方显示一次，格式「地点（N）」
                    val addrId = id("widget_addr$i")
                    if (addrId != 0) {
                        val firstOfGroup = i == 1 || rows[i - 2].address != row.address
                        setTextViewText(addrId, "${row.address}（${countByAddress[row.address]}）")
                        setViewVisibility(addrId, if (showAddress && firstOfGroup) View.VISIBLE else View.GONE)
                        setTextViewTextSize(addrId, TypedValue.COMPLEX_UNIT_SP, 11f * textScale)
                    }

                    // 同一条短信含多个取件码时只在第一行显示勾选，与应用内「按短信标记」一致
                    val firstOfSms = i == 1 || rows[i - 2].sms !== row.sms
                    val checkId = id("widget_check$i")
                    if (checkId != 0) {
                        setViewVisibility(checkId, if (showCheck && firstOfSms) View.VISIBLE else View.GONE)
                        val doneIntent = Intent(context, ParcelWidget::class.java)
                            .setAction(ACTION_MARK_DONE)
                            .putExtra(EXTRA_SMS_ID, row.sms.sms.id)
                            .putExtra(EXTRA_TIMESTAMP, row.sms.sms.timestamp)
                        setOnClickPendingIntent(
                            checkId,
                            PendingIntent.getBroadcast(context, appWidgetId * 100 + i, doneIntent, pendingFlags)
                        )
                    }
                }
            }

            // 更新 App Widget
            appWidgetManager.updateAppWidget(appWidgetId, views)
        }
    }
}
