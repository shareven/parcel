package com.xxxx.parcel.ui

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.outlined.Close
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.navigation.NavController
import com.xxxx.parcel.util.ReminderUtil
import kotlinx.coroutines.delay
import java.util.Calendar

// 每日提醒设置页：从设置页「功能」栏进入，也可加入首页右上角菜单
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReminderScreen(
    context: Context,
    navController: NavController,
    isSeniorMode: Boolean
) {
    var remindEnabled by remember { mutableStateOf(ReminderUtil.isEnabled(context)) }
    var remindTimes by remember { mutableStateOf(ReminderUtil.getRemindTimes(context)) }
    // 正在编辑的时间点下标，-1 表示新增
    var editingIndex by remember { mutableStateOf(-1) }
    var promotedAllowed by remember { mutableStateOf(ReminderUtil.canPostPromoted(context)) }
    var exactAllowed by remember { mutableStateOf(ReminderUtil.canScheduleExact(context)) }
    var showTimePicker by remember { mutableStateOf(false) }
    var precise by remember { mutableStateOf(ReminderUtil.isPrecise(context)) }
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
                ReminderUtil.saveReminderEnabled(context, true)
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
                            ReminderUtil.saveReminderEnabled(context, true)
                            showLiveGuideDialog = Build.VERSION.SDK_INT >= 36
                        }
                    } else {
                        remindEnabled = false
                        ReminderUtil.saveReminderEnabled(context, false)
                    }
                }
                if (remindEnabled) {
                    remindTimes.forEachIndexed { index, time ->
                        ReminderTimeRow(
                            index, time, isSeniorMode, canDelete = remindTimes.size > 1,
                            onEdit = {
                                editingIndex = index
                                showTimePicker = true
                            },
                            onDelete = {
                                val remaining = remindTimes.filterIndexed { i, _ -> i != index }
                                remindTimes = remaining
                                ReminderUtil.saveRemindTimes(context, remaining)
                            }
                        )
                    }
                    if (remindTimes.size < ReminderUtil.MAX_REMIND_TIMES) {
                        SettingEntryRow(
                            "添加时间点", "每天最多 ${ReminderUtil.MAX_REMIND_TIMES} 个提醒时间，到点各有未取快递才提醒",
                            null, isSeniorMode
                        ) {
                            editingIndex = -1
                            showTimePicker = true
                        }
                    }
                    // 精确时钟开关（默认关）：开启后提醒前 60 秒出现倒计时胶囊，按设备系统时钟（到毫秒）掐点发送
                    var clockText by remember { mutableStateOf(ReminderUtil.formatClock(System.currentTimeMillis(), true)) }
                    LaunchedEffect(precise) {
                        while (precise) {
                            clockText = ReminderUtil.formatClock(System.currentTimeMillis(), true)
                            delay(50)
                        }
                    }
                    SettingToggleRow(
                        "精确时钟",
                        if (precise) "提醒前 60 秒出现倒计时胶囊，按系统时钟掐点发送（$clockText）"
                        else "由系统闹钟直接触发，部分手机可能晚几十秒；开启后提前 60 秒倒计时掐点发送",
                        precise, isSeniorMode
                    ) { enabled ->
                        precise = enabled
                        ReminderUtil.savePrecise(context, enabled)
                    }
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
        // 按编辑的时间点重建选择器，否则会记住上一次打开时的初始值
        key(editingIndex) {
            val editing = remindTimes.getOrNull(editingIndex)
            val now = Calendar.getInstance()
            val tpState = rememberTimePickerState(
                initialHour = editing?.first ?: now.get(Calendar.HOUR_OF_DAY),
                initialMinute = editing?.second ?: now.get(Calendar.MINUTE),
                is24Hour = true
            )
            AlertDialog(
                onDismissRequest = { showTimePicker = false },
                title = { Text(if (editing != null) "提醒时间" else "添加时间点") },
                text = { TimePicker(state = tpState) },
                confirmButton = {
                    TextButton(onClick = {
                        // 改成已有的时间等于去重；保存时会排序并去重
                        val updated = if (editing != null) {
                            remindTimes - editing + (tpState.hour to tpState.minute)
                        } else {
                            remindTimes + (tpState.hour to tpState.minute)
                        }
                        remindTimes = updated.distinct().sortedBy { it.first * 60 + it.second }
                        ReminderUtil.saveRemindTimes(context, updated)
                        showTimePicker = false
                    }) { Text("确定") }
                },
                dismissButton = {
                    TextButton(onClick = { showTimePicker = false }) { Text("取消") }
                }
            )
        }
    }
}

// 单个提醒时间行：点整行修改，右侧叉号删除（至少保留一个时间）
@Composable
private fun ReminderTimeRow(
    index: Int, time: Pair<Int, Int>, isSeniorMode: Boolean, canDelete: Boolean,
    onEdit: () -> Unit, onDelete: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onEdit)
            .padding(horizontal = 16.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                if (index == 0) "提醒时间" else "提醒时间 ${index + 1}",
                style = if (isSeniorMode) MaterialTheme.typography.bodyLarge else MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                "每天这个时间检查未取快递并提醒一次",
                style = if (isSeniorMode) MaterialTheme.typography.bodyMedium else MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Spacer(Modifier.width(12.dp))
        Text(
            String.format("%02d:%02d", time.first, time.second),
            style = if (isSeniorMode) MaterialTheme.typography.bodyLarge else MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.primary
        )
        Icon(Icons.Filled.ArrowDropDown, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        if (canDelete) {
            IconButton(onClick = onDelete) {
                Icon(Icons.Outlined.Close, contentDescription = "删除这个提醒时间")
            }
        }
    }
}
