package com.xxxx.parcel.ui.components

import android.Manifest
import android.content.Context
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.xxxx.parcel.util.PermissionCheckUtil
import com.xxxx.parcel.util.PermissionUtil
import com.xxxx.parcel.util.ReminderUtil

// 一项权限检查：done 为已开启；detectable 表示能否由系统 API 检测
// （不可检测的项需用户点「已完成」后才隐藏，仅点「去开启」不会改变状态）
private class PermItem(
    val key: String,
    val title: String,
    val desc: String,
    val detectable: Boolean,
    val done: Boolean,
    val action: () -> Unit
)

// 首页列表上方的「权限开启」检查卡片：样式与下方取件点卡片一致（标题行 + 圆角卡片），
// 全部开启或点「不再显示」后隐藏
@Composable
fun PermissionCheckCard(
    context: Context,
    isSeniorMode: Boolean,
    miuiNotifySmsMissing: Boolean,
    onGoMiuiNotifySms: () -> Unit,
) {
    var handled by remember { mutableStateOf(PermissionCheckUtil.getHandled(context)) }
    var dismissed by remember { mutableStateOf(PermissionCheckUtil.isDismissed(context)) }
    var refreshKey by remember { mutableStateOf(0) }
    var showLockGuide by remember { mutableStateOf(false) }

    // 从系统设置页返回时重新检测可检测项（电池优化、短信权限、小米自启动）
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) refreshKey++
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val smsLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (!granted) PermissionCheckUtil.openAppDetails(context)
    }

    val items = remember(refreshKey, handled, miuiNotifySmsMissing, smsLauncher, onGoMiuiNotifySms) {
        val isMiui = PermissionUtil.isMIUI()
        listOfNotNull(
            PermItem(
                "autostart", "允许自启动",
                PermissionCheckUtil.autoStartDesc(),
                detectable = isMiui,
                done = PermissionCheckUtil.isMiuiAutoStartAllowed(context) || "autostart" in handled
            ) { PermissionCheckUtil.openAutoStartSettings(context) },
            PermItem(
                "battery", "关闭电池优化",
                "加入电池优化白名单，避免提醒被系统拦截",
                detectable = true,
                done = PermissionCheckUtil.isIgnoringBatteryOptimizations(context)
            ) { PermissionCheckUtil.openBatterySettings(context) },
            // 开启了每日提醒且 Android 12+：精确闹钟需「闹钟和提醒」权限，否则提醒可能延迟几分钟
            if (Build.VERSION.SDK_INT >= 31 && ReminderUtil.isEnabled(context)) PermItem(
                "exact_alarm", "准时提醒（闹钟和提醒）",
                "允许闹钟和提醒，提醒才能在设定时间准点触发",
                detectable = true,
                done = ReminderUtil.canScheduleExact(context)
            ) { ReminderUtil.openExactAlarmSettings(context) } else null,
            PermItem(
                "background", "允许后台运行",
                PermissionCheckUtil.backgroundDesc(),
                detectable = false,
                done = "background" in handled
            ) { PermissionCheckUtil.openBackgroundSettings(context) },
            PermItem(
                "sms", "短信读取权限",
                "读取取件短信（短信 → 始终允许）",
                detectable = true,
                done = PermissionUtil.hasSmsPermissions(context)
            ) { smsLauncher.launch(Manifest.permission.READ_SMS) },
            if (isMiui) PermItem(
                "miui_notify_sms", "通知类短信权限",
                "其他权限 → 通知类短信 → 始终允许",
                detectable = true,
                done = !miuiNotifySmsMissing
            ) { onGoMiuiNotifySms() } else null,
            PermItem(
                "lock", "锁定后台任务",
                "最近任务中下拉或长按本应用卡片，点击锁定，防止被清理",
                detectable = false,
                done = "lock" in handled
            ) { showLockGuide = true },
        )
    }
    val pending = items.filter { !it.done }
    if (dismissed || pending.isEmpty()) return

    fun markHandled(key: String) {
        handled = handled + key
        PermissionCheckUtil.addHandled(context, key)
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = if (isSeniorMode) 12.dp else 16.dp)
    ) {
        // 标题行：与取件点卡片的「地址（N）」一致
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 8.dp)
        ) {
            Text(
                text = "权限开启（${pending.size}）",
                style = MaterialTheme.typography.bodyLarge,
                modifier = Modifier.weight(1f)
            )
        }
        Card(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(16.dp)) {
                pending.forEach { item ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .padding(end = 4.dp)
                        ) {
                            Text(text = item.title, style = MaterialTheme.typography.bodyLarge)
                            Text(
                                text = item.desc,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        TextButton(
                            contentPadding = PaddingValues(horizontal = 8.dp),
                            onClick = { item.action() }
                        ) {
                            Text(text = "去开启", color = MaterialTheme.colorScheme.primary)
                        }
                        // 不可由系统检测的项：用户确认开启后手动标记完成
                        if (!item.detectable) {
                            TextButton(
                                contentPadding = PaddingValues(horizontal = 8.dp),
                                onClick = { markHandled(item.key) }
                            ) {
                                Text(text = "已完成", color = MaterialTheme.colorScheme.primary)
                            }
                        }
                    }
                }
                // 底部「不再显示」：与卡片底部留出间距
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 4.dp, bottom = 4.dp),
                    horizontalArrangement = Arrangement.End
                ) {
                    TextButton(
                        contentPadding = PaddingValues(horizontal = 8.dp),
                        onClick = {
                            dismissed = true
                            PermissionCheckUtil.setDismissed(context)
                        }
                    ) {
                        Text(
                            text = "不再显示",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }

    if (showLockGuide) {
        AlertDialog(
            onDismissRequest = { showLockGuide = false },
            title = { Text("锁定后台任务") },
            text = {
                Text(
                    text = "1. 打开最近任务（多任务）界面\n2. 找到「Parcel 取件码」卡片，向下拉或长按\n3. 点击锁定图标，避免被一键清理"
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    showLockGuide = false
                    markHandled("lock")
                }) { Text("已锁定") }
            },
            dismissButton = {
                TextButton(onClick = { showLockGuide = false }) { Text("取消") }
            }
        )
    }
}
