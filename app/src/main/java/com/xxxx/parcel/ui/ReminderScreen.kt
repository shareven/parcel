package com.xxxx.parcel.ui

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.navigation.NavController
import com.xxxx.parcel.util.ReminderUtil

// 每日提醒设置页：从设置页「功能」栏进入，也可加入首页右上角菜单
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReminderScreen(
    context: Context,
    navController: NavController,
    isSeniorMode: Boolean
) {
    var remindEnabled by remember { mutableStateOf(ReminderUtil.isEnabled(context)) }
    var remindHour by remember { mutableStateOf(ReminderUtil.getRemindHour(context)) }
    var remindMinute by remember { mutableStateOf(ReminderUtil.getRemindMinute(context)) }
    var promotedAllowed by remember { mutableStateOf(ReminderUtil.canPostPromoted(context)) }
    var exactAllowed by remember { mutableStateOf(ReminderUtil.canScheduleExact(context)) }
    var showTimePicker by remember { mutableStateOf(false) }
    var pendingEnableReminder by remember { mutableStateOf(false) }
    // 开启每日提醒后弹出实时动态（胶囊）引导
    var showLiveGuideDialog by remember { mutableStateOf(false) }
    // 从系统设置页返回时重新检测实时动态开关与精确闹钟权限
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                promotedAllowed = ReminderUtil.canPostPromoted(context)
                exactAllowed = ReminderUtil.canScheduleExact(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (pendingEnableReminder) {
            pendingEnableReminder = false
            if (granted) {
                remindEnabled = true
                ReminderUtil.saveReminder(context, true, remindHour, remindMinute)
                showLiveGuideDialog = Build.VERSION.SDK_INT >= 36
            }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        "每日提醒",
                        style = if (isSeniorMode) MaterialTheme.typography.headlineSmall
                        else MaterialTheme.typography.titleLarge
                    )
                },
                navigationIcon = {
                    IconButton(onClick = { navController.navigateUp() }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
                    }
                }
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(top = 12.dp, bottom = 24.dp)
        ) {
            SettingsCard {
                SettingToggleRow(
                    "每日提醒",
                    "到达设定时间如有未取快递，状态栏显示胶囊提醒（${ReminderUtil.liveNotifyName()}），全部取完自动收起；旧系统为普通通知",
                    remindEnabled, isSeniorMode
                ) { enabled ->
                    if (enabled) {
                        if (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(
                                context, Manifest.permission.POST_NOTIFICATIONS
                            ) != PackageManager.PERMISSION_GRANTED
                        ) {
                            pendingEnableReminder = true
                            permissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                        } else {
                            remindEnabled = true
                            ReminderUtil.saveReminder(context, true, remindHour, remindMinute)
                            showLiveGuideDialog = Build.VERSION.SDK_INT >= 36
                        }
                    } else {
                        remindEnabled = false
                        ReminderUtil.saveReminder(context, false, remindHour, remindMinute)
                    }
                }
                if (remindEnabled) {
                    SettingEntryRow(
                        "提醒时间", "每天这个时间检查未取快递并提醒一次",
                        String.format("%02d:%02d", remindHour, remindMinute), isSeniorMode,
                        EntryTrailing.DROPDOWN
                    ) { showTimePicker = true }
                    // 实时动态开关由系统持有，应用不能代开：按品牌显示名称与路径，引导用户去系统设置里开启
                    if (Build.VERSION.SDK_INT >= 36) {
                        SettingEntryRow(
                            ReminderUtil.liveNotifyTitle(), ReminderUtil.liveNotifyDesc(),
                            if (promotedAllowed) "去设置" else "去开启", isSeniorMode
                        ) { ReminderUtil.openPromotionSettings(context) }
                    }
                    // 未授予「闹钟和提醒」时系统按非精确闹钟投递（窗口可达 1 小时），在此直接提示授权
                    if (Build.VERSION.SDK_INT >= 31 && !exactAllowed) {
                        SettingEntryRow(
                            "准时提醒", "未允许「闹钟和提醒」，提醒可能延迟最多一小时",
                            "去开启", isSeniorMode
                        ) { ReminderUtil.openExactAlarmSettings(context) }
                    }
                }
            }
        }
    }

    // 开启每日提醒后的引导：通知权限已具备，但胶囊 / 流体云等实时动态要在系统设置里按品牌单独开启
    if (showLiveGuideDialog) {
        AlertDialog(
            onDismissRequest = { showLiveGuideDialog = false },
            title = { Text("每日提醒已开启") },
            text = {
                Text("要在状态栏显示胶囊提醒，还需在系统设置里允许本应用的实时动态：\n${ReminderUtil.liveNotifyDesc()}")
            },
            confirmButton = {
                TextButton(onClick = {
                    showLiveGuideDialog = false
                    ReminderUtil.openPromotionSettings(context)
                }) { Text("去开启") }
            },
            dismissButton = {
                TextButton(onClick = { showLiveGuideDialog = false }) { Text("稍后") }
            }
        )
    }

    if (showTimePicker) {
        val tpState = rememberTimePickerState(
            initialHour = remindHour,
            initialMinute = remindMinute,
            is24Hour = true
        )
        AlertDialog(
            onDismissRequest = { showTimePicker = false },
            title = { Text("提醒时间") },
            text = { TimePicker(state = tpState) },
            confirmButton = {
                TextButton(onClick = {
                    remindHour = tpState.hour
                    remindMinute = tpState.minute
                    ReminderUtil.saveReminder(context, remindEnabled, remindHour, remindMinute)
                    showTimePicker = false
                }) { Text("确定") }
            },
            dismissButton = {
                TextButton(onClick = { showTimePicker = false }) { Text("取消") }
            }
        )
    }
}
