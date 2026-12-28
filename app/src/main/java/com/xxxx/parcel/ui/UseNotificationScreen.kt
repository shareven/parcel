package com.xxxx.parcel.ui

import android.content.Intent
import android.provider.Settings
import android.provider.Telephony
import android.content.ComponentName
import android.content.Context
import android.os.Build
import android.os.PowerManager
import android.service.quicksettings.TileService
import com.xxxx.parcel.service.ListenerKeepAliveService
import com.xxxx.parcel.service.NotificationAccessTileService
import com.xxxx.parcel.service.ParcelNotificationListenerService
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Divider
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Button
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.draw.alpha
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.ui.text.input.ImeAction
import androidx.core.net.toUri
import androidx.navigation.NavController
import androidx.compose.material3.Switch
import com.xxxx.parcel.util.getMainSwitch
import com.xxxx.parcel.util.setMainSwitch
import com.xxxx.parcel.util.getAppSwitch
import com.xxxx.parcel.util.setAppSwitch
import com.xxxx.parcel.util.getListenTitleFilters
import com.xxxx.parcel.util.getFallbackAddress
import com.xxxx.parcel.util.setFallbackAddress
import com.xxxx.parcel.util.getCustomListenPackages
import com.xxxx.parcel.util.addCustomListenPackage
import com.xxxx.parcel.util.removeCustomListenPackage
import com.xxxx.parcel.util.getLaunchableApps
import com.xxxx.parcel.util.getAppLabel
import com.xxxx.parcel.util.getAppTitles
import com.xxxx.parcel.util.setAppTitles
import com.xxxx.parcel.util.ThirdPartyDefaults
import com.xxxx.parcel.util.getSystemSmsNotifySwitch
import com.xxxx.parcel.util.setSystemSmsNotifySwitch
import com.xxxx.parcel.util.getSystemSmsPackages
import com.xxxx.parcel.util.setSystemSmsPackages
import android.net.Uri
import androidx.compose.ui.Alignment


@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun UseNotificationScreen(navController: NavController) {
    val context = LocalContext.current

    val pddPackage = ThirdPartyDefaults.PDD_PACKAGE
    val douyinPackage = ThirdPartyDefaults.DOUYIN_PACKAGE
    val xhsPackage = ThirdPartyDefaults.XHS_PACKAGE
    val wechatPackage = ThirdPartyDefaults.WECHAT_PACKAGE

    var wechatTitles by remember { mutableStateOf(getAppTitles(context, wechatPackage, count = 5, defaultFirst = ThirdPartyDefaults.WECHAT_DEFAULT_FIRST)) }

    var mainEnabled by remember { mutableStateOf(getMainSwitch(context)) }
    var hasPermission by remember { mutableStateOf(isNotificationAccessGranted(context)) }
    var batteryUnrestricted by remember { mutableStateOf(isBatteryOptimizationIgnored(context)) }

    var pddEnabled by remember { mutableStateOf(getAppSwitch(context, pddPackage)) }
    var douyinEnabled by remember { mutableStateOf(getAppSwitch(context, douyinPackage)) }
    var xhsEnabled by remember { mutableStateOf(getAppSwitch(context, xhsPackage)) }
    var wechatEnabled by remember { mutableStateOf(getAppSwitch(context, wechatPackage)) }
    var systemSmsNotifyEnabled by remember { mutableStateOf(true) }
    var systemSmsPkgs by remember { mutableStateOf(getSystemSmsPackages(context).toSet()) }
    var smsCandidates by remember { mutableStateOf(listOf<Pair<String, String>>()) }
    var showSmsPicker by remember { mutableStateOf(false) }
    var selectedSmsPkg by remember { mutableStateOf(getSystemSmsPackages(context).firstOrNull()) }

    // 用户自定义添加的监听应用，以及「监听更多 APP」选择弹窗
    var customPackages by remember { mutableStateOf(getCustomListenPackages(context)) }
    var showAppPicker by remember { mutableStateOf(false) }
    var installedApps by remember { mutableStateOf<List<Pair<String, String>>?>(null) }

    LaunchedEffect(showAppPicker) {
        if (showAppPicker) installedApps = getLaunchableApps(context)
    }

    if (showAppPicker) {
        AppPickerDialog(
            installedApps = installedApps ?: emptyList(),
            loading = installedApps == null,
            addedPackages = (
                customPackages + listOf(
                    pddPackage, douyinPackage, xhsPackage, wechatPackage,
                    ThirdPartyDefaults.TAOBAO_PACKAGE
                )
            ).toSet(),
            onPick = { pkg ->
                addCustomListenPackage(context, pkg)
                // 添加即开启监听；监听标题默认为空（不过滤）
                setAppSwitch(context, pkg, true)
                customPackages = customPackages + pkg
                showAppPicker = false
            },
            onDismiss = { showAppPicker = false }
        )
    }

    LaunchedEffect(Unit) {
        hasPermission = isNotificationAccessGranted(context)
        batteryUnrestricted = isBatteryOptimizationIgnored(context)
        try {
            val sp = context.getSharedPreferences("MyPrefs", Context.MODE_PRIVATE)
            if (!sp.contains("listen_system_sms_notify")) {
                setSystemSmsNotifySwitch(context, true)
                systemSmsNotifyEnabled = true
            } else {
                systemSmsNotifyEnabled = getSystemSmsNotifySwitch(context)
            }
            val pm = context.packageManager
            val intent = Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:0000"))
            val infos = pm.queryIntentActivities(intent, 0)
            smsCandidates = infos.map { ri ->
                val pkg = ri.activityInfo.packageName
                val label = pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()
                pkg to label
            }.distinctBy { it.first }
            if (smsCandidates.isEmpty()) {
                val defaultPkg = Telephony.Sms.getDefaultSmsPackage(context)
                if (defaultPkg != null) {
                    val label = runCatching { pm.getApplicationLabel(pm.getApplicationInfo(defaultPkg, 0)).toString() }.getOrElse { defaultPkg }
                    smsCandidates = listOf(defaultPkg to label)
                }
            }
            systemSmsPkgs = getSystemSmsPackages(context).toSet()
            selectedSmsPkg = systemSmsPkgs.firstOrNull()
        } catch (_: Exception) {}
    }

    // 页面恢复时重新检测（从系统设置返回后）
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            if (event == androidx.lifecycle.Lifecycle.Event.ON_RESUME) {
                hasPermission = isNotificationAccessGranted(context)
                batteryUnrestricted = isBatteryOptimizationIgnored(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    // 广播接收器已在 MainActivity 全局注册，这里不再重复注册

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("第三方app通知监听") },
                navigationIcon = {
                    IconButton(
                        onClick = { navController.navigateUp() },
                    ) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
                    }
                }
            )

        },
        
    ) { innerPadding ->
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .padding(horizontal = 16.dp)
                    .verticalScroll(rememberScrollState())
                    .imePadding()
            ) {
                // 主开关与权限引导（简洁原始风格）
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "自动从第三方通知获得取件码消息",
                        style = MaterialTheme.typography.bodyLarge,
                        modifier = Modifier.weight(1f)
                    )
                    Switch(
                        checked = mainEnabled,
                        onCheckedChange = { checked ->
                            mainEnabled = checked
                            setMainSwitch(context, checked)
                            // 切换页面主开关后，立即刷新通知使用权状态与磁贴展示
                            try {
                                // 刷新快速设置磁贴的显示状态
                                TileService.requestListeningState(
                                    context,
                                    ComponentName(context, NotificationAccessTileService::class.java)
                                )
                            } catch (_: Exception) {}

                            if (checked && !hasPermission) {
                                openNotificationAccessSettings(context)
                            } else if (checked && hasPermission) {
                                // 已授权且开启主开关时（应用在前台），启动保活服务并在监听未连接时请求重绑
                                ListenerKeepAliveService.start(context)
                                ListenerKeepAliveService.requestRebindIfDisconnected(context, "开启主开关")
                            }

                            // 重新读取一次授权状态以刷新页面提示
                            hasPermission = isNotificationAccessGranted(context)
                            batteryUnrestricted = isBatteryOptimizationIgnored(context)
                        }
                    )
                }
                // 醒目提示：进程被杀时漏掉的通知，回到 App 会自动补扫通知栏，前提是通知还在
                Spacer(modifier = Modifier.height(10.dp))
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.errorContainer,
                        contentColor = MaterialTheme.colorScheme.onErrorContainer
                    )
                ) {
                    Row(modifier = Modifier.padding(12.dp)) {
                        Icon(
                            imageVector = Icons.Filled.Warning,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onErrorContainer
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Column {
                            Text(
                                text = "偶尔没监听到？可能是进程被系统杀了",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = "不要清除通知栏的内容，先手动进入 APP，它会自动读取通知栏并识别保存取件信息",
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                    }
                }
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = "如果还遇到系统杀进程，可以在通知栏添加名为 取件码 的开关，下拉通知便会重启。还可以任务栏锁定app，添加自启动，耗电管理不限制后台；还不行就在收到通知后，手动启动一下app，会自动读取保存取件码通知；还不行就卸载重装app",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (!hasPermission && mainEnabled) {
                    Spacer(modifier = Modifier.height(8.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "尚未授予通知访问权限，点击前往设置授权",
                            color = Color(0xFFB00020),
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.weight(1f)
                        )
                        TextButton(onClick = {
                            openNotificationAccessSettings(context)
                        }) {
                            Text("去授权", color = Color(0XFF6200EE))
                        }
                    }
                }

                if (mainEnabled && !batteryUnrestricted) {
                    Spacer(modifier = Modifier.height(8.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "建议将耗电管理设置为不限制",
                            color = Color(0xFFB00020),
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.weight(1f)
                        )
                        TextButton(onClick = {
                            openIgnoreBatteryOptimizationSettings(context)
                        }) {
                            Text("去设置", color = Color(0XFF6200EE))
                        }
                    }
                }

                Spacer(modifier = Modifier.height(24.dp))

                // 列表：拼多多、小红书、微信（恢复最初样式）
                val controlsEnabled = mainEnabled && hasPermission
                val sectionAlpha = if (mainEnabled) 1f else 0.5f

                Text(text = "监听应用", style = MaterialTheme.typography.titleMedium)
                Spacer(modifier = Modifier.height(8.dp))
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .alpha(sectionAlpha)
                ) {
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Column(modifier = Modifier.padding(12.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(text = "网络短信通知", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                                Switch(
                                    checked = systemSmsNotifyEnabled,
                                    onCheckedChange = { checked ->
                                        if (controlsEnabled) {
                                            systemSmsNotifyEnabled = checked
                                            setSystemSmsNotifySwitch(context, checked)
                                        }
                                    },
                                    enabled = controlsEnabled
                                )
                            }
                            Spacer(modifier = Modifier.height(6.dp))
                            Text(
                                text = "当有短信读取不到时，自动保存所选短信App的通知内容到自定义短信",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Spacer(modifier = Modifier.height(8.dp))
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                val selectedLabel = smsCandidates.firstOrNull { it.first == selectedSmsPkg }?.second
                                Text(
                                    text = if (selectedSmsPkg == null) "未选择短信应用" else "已监听：" + (selectedLabel ?: selectedSmsPkg!!),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = if (selectedSmsPkg == null) Color(0xFFB00020) else MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                TextButton(onClick = { showSmsPicker = true }, enabled = controlsEnabled) { Text("点击选择短信App") }
                            }
                            if (showSmsPicker) {
                                Spacer(modifier = Modifier.height(8.dp))
                                Column(modifier = Modifier.fillMaxWidth()) {
                                    if (smsCandidates.isEmpty()) {
                                        Text(text = "未检测到短信应用")
                                    } else {
                                        smsCandidates.forEach { (pkg, label) ->
                                            Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                                Text(text = label, modifier = Modifier.weight(1f))
                                                RadioButton(
                                                    selected = selectedSmsPkg == pkg,
                                                    onClick = {
                                                        selectedSmsPkg = pkg
                                                        val updated = setOf(pkg)
                                                        systemSmsPkgs = updated
                                                        setSystemSmsPackages(context, updated)
                                                        showSmsPicker = false
                                                    },
                                                    enabled = controlsEnabled
                                                )
                                            }
                                            Spacer(modifier = Modifier.height(6.dp))
                                        }
                                    }
                                }
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(12.dp))

                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        elevation = CardDefaults.cardElevation(defaultElevation = 3.dp),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Column(modifier = Modifier.padding(12.dp)) {
                            AppListenItemMulti(
                                appName = "微信",
                                packageName = wechatPackage,
                                titles = wechatTitles,
                                checked = wechatEnabled,
                                onCheckedChange = { checked ->
                                    if (controlsEnabled) {
                                        wechatEnabled = checked
                                        setAppSwitch(context, wechatPackage, checked)
                                    }
                                },
                                onTitleChangeAt = { index, new ->
                                    val updated = wechatTitles.toMutableList()
                                    if (index in updated.indices) {
                                        updated[index] = new
                                        wechatTitles = updated
                                        setAppTitles(context, wechatPackage, updated)
                                    }
                                },
                                onAddTitle = {
                                    val updated = wechatTitles.toMutableList()
                                    updated.add("")
                                    wechatTitles = updated
                                    setAppTitles(context, wechatPackage, updated)
                                },
                                onRemoveTitleAt = { index ->
                                    val updated = wechatTitles.toMutableList()
                                    if (updated.size > 1 && index in updated.indices) {
                                        updated.removeAt(index)
                                        wechatTitles = updated
                                        setAppTitles(context, wechatPackage, updated)
                                    }
                                },
                                enabled = controlsEnabled
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(12.dp))

                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Column(modifier = Modifier.padding(12.dp)) {
                            AppListenItem(
                                appName = "拼多多",
                                packageName = pddPackage,
                                checked = pddEnabled,
                                onCheckedChange = { checked ->
                                    if (controlsEnabled) {
                                        pddEnabled = checked
                                        setAppSwitch(context, pddPackage, checked)
                                    }
                                },
                                enabled = controlsEnabled
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(12.dp))

                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Column(modifier = Modifier.padding(12.dp)) {
                            AppListenItem(
                                appName = "抖音",
                                packageName = douyinPackage,
                                checked = douyinEnabled,
                                onCheckedChange = { checked ->
                                    if (controlsEnabled) {
                                        douyinEnabled = checked
                                        setAppSwitch(context, douyinPackage, checked)
                                    }
                                },
                                enabled = controlsEnabled
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(12.dp))

                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Column(modifier = Modifier.padding(12.dp)) {
                            AppListenItem(
                                appName = "小红书",
                                packageName = xhsPackage,
                                checked = xhsEnabled,
                                onCheckedChange = { checked ->
                                    if (controlsEnabled) {
                                        xhsEnabled = checked
                                        setAppSwitch(context, xhsPackage, checked)
                                    }
                                },
                                enabled = controlsEnabled
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(12.dp))

                    SimpleThirdPartyCard(
                        appName = "淘宝",
                        packageName = ThirdPartyDefaults.TAOBAO_PACKAGE,
                        enabled = controlsEnabled
                    )

                    // 用户自定义添加的应用：默认开启，监听标题为空（不过滤），可删除
                    customPackages.forEach { pkg ->
                        Spacer(modifier = Modifier.height(12.dp))
                        SimpleThirdPartyCard(
                            appName = getAppLabel(context, pkg),
                            packageName = pkg,
                            enabled = controlsEnabled,
                            onRemove = {
                                customPackages = customPackages - pkg
                                removeCustomListenPackage(context, pkg)
                            }
                        )
                    }

                    Spacer(modifier = Modifier.height(12.dp))

                    OutlinedButton(
                        onClick = {
                            installedApps = null
                            showAppPicker = true
                        },
                        enabled = controlsEnabled,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Filled.Add, contentDescription = null)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("监听更多 APP")
                    }

                    Spacer(modifier = Modifier.height(8.dp))

                    // 运行日志入口：标题未匹配、解析失败等原因都记录在这里
                    Button(
                        onClick = { navController.navigate("logs") },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.AutoMirrored.Filled.List, contentDescription = null)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("运行日志")
                    }

                    Spacer(modifier = Modifier.height(16.dp))
                }

        }
    }
}

// 第三方应用监听卡片（淘宝及自定义添加的应用），开关随包名保存，监听标题列表与备用地址由 AppListenItem 自行读写
@Composable
private fun SimpleThirdPartyCard(appName: String, packageName: String, enabled: Boolean, onRemove: (() -> Unit)? = null) {
    val context = LocalContext.current
    var checked by remember(packageName) { mutableStateOf(getAppSwitch(context, packageName)) }
    Card(
        modifier = Modifier.fillMaxWidth(),
        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
        shape = RoundedCornerShape(12.dp)
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            AppListenItem(
                appName = appName,
                packageName = packageName,
                checked = checked,
                onCheckedChange = { value ->
                    if (enabled) {
                        checked = value
                        setAppSwitch(context, packageName, value)
                    }
                },
                enabled = enabled,
                onRemove = onRemove
            )
        }
    }
}

// 「监听更多 APP」应用选择弹窗：列出带桌面图标的应用（应用名 + 包名），支持按名称或包名搜索
@Composable
private fun AppPickerDialog(
    installedApps: List<Pair<String, String>>,
    loading: Boolean,
    addedPackages: Set<String>,
    onPick: (String) -> Unit,
    onDismiss: () -> Unit
) {
    var query by remember { mutableStateOf("") }
    val filtered = remember(installedApps, query) {
        val q = query.trim()
        if (q.isEmpty()) installedApps
        else installedApps.filter { (pkg, label) ->
            label.contains(q, ignoreCase = true) || pkg.contains(q, ignoreCase = true)
        }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("选择要监听的 APP") },
        text = {
            Column {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    label = { Text("搜索应用名称或包名") }
                )
                Spacer(modifier = Modifier.height(8.dp))
                LazyColumn(modifier = Modifier.fillMaxWidth().heightIn(max = 360.dp)) {
                    when {
                        loading -> item { Text("正在读取应用列表…") }
                        filtered.isEmpty() -> item { Text(if (query.isBlank()) "未读取到应用列表" else "没有匹配的应用") }
                        else -> filtered.forEach { (pkg, label) ->
                            item(key = pkg) {
                                val added = pkg in addedPackages
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .then(if (added) Modifier else Modifier.clickable { onPick(pkg) })
                                        .padding(vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(text = label, style = MaterialTheme.typography.bodyLarge)
                                        Text(
                                            text = pkg,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    if (added) {
                                        Text(
                                            text = "已添加",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("关闭") }
        }
    )
}

@Composable
fun AppListenItem(
    appName: String,
    packageName: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    enabled: Boolean,
    onRemove: (() -> Unit)? = null,
) {
    val context = LocalContext.current
    val focusManager = LocalFocusManager.current
    // 监听标题列表：通知标题包含任一项即匹配。没有任何标题时显示一个空输入框，留空即不过滤
    var titles by remember(packageName) {
        mutableStateOf(getListenTitleFilters(context, packageName).ifEmpty { listOf("") })
    }
    fun saveTitles(updated: List<String>) {
        titles = updated
        setAppTitles(context, packageName, updated)
    }
    // 删除后列表前移，输入框按位置复用，先清焦点避免继续输入到错位的框里
    fun removeTitleAt(index: Int) {
        focusManager.clearFocus()
        saveTitles(titles.filterIndexed { i, _ -> i != index })
    }
    // 备用地址：未设置时显示平台名（自定义应用为桌面应用名），用户清空则不兜底
    var fallbackAddress by remember(packageName) {
        mutableStateOf(getFallbackAddress(context, packageName))
    }
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(text = appName, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
            Switch(checked = checked, onCheckedChange = onCheckedChange, enabled = enabled)
            if (onRemove != null) {
                IconButton(onClick = onRemove, enabled = enabled) {
                    Icon(Icons.Filled.Delete, contentDescription = "移除监听")
                }
            }
        }
        Spacer(modifier = Modifier.height(8.dp))
        titles.forEachIndexed { index, value ->
            OutlinedTextField(
                value = value,
                onValueChange = { new ->
                    val updated = titles.toMutableList()
                    updated[index] = new
                    saveTitles(updated)
                },
                enabled = enabled,
                modifier = Modifier.fillMaxWidth(),
                label = { Text(if (titles.size == 1) "监听标题" else "监听标题 ${index + 1}") },
                singleLine = true,
                placeholder = { Text("通知标题包含该文字即匹配，留空则不过滤") },
                trailingIcon = {
                    // 只剩一项时不显示删除，清空内容即不过滤
                    if (titles.size > 1) {
                        IconButton(
                            onClick = { removeTitleAt(index) },
                            enabled = enabled
                        ) {
                            Icon(Icons.Filled.Delete, contentDescription = "删除监听标题")
                        }
                    }
                }
            )
            if (index != titles.lastIndex) {
                Spacer(modifier = Modifier.height(8.dp))
            }
        }
        Spacer(modifier = Modifier.height(4.dp))
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            TextButton(onClick = { saveTitles(titles + "") }, enabled = enabled) {
                Icon(Icons.Filled.Add, contentDescription = null)
                Spacer(modifier = Modifier.width(4.dp))
                Text("添加监听标题")
            }
        }
        Spacer(modifier = Modifier.height(4.dp))
        OutlinedTextField(
            value = fallbackAddress,
            onValueChange = {
                fallbackAddress = it
                setFallbackAddress(context, packageName, it)
            },
            enabled = enabled,
            modifier = Modifier.fillMaxWidth(),
            label = { Text("备用地址") },
            singleLine = true
        )
        Text(
            text = "通知内容里识别到取件码但没有识别到地址时，填入这个地址",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 4.dp)
        )
    }
}

@Composable
fun AppListenItemMulti(
    appName: String,
    packageName: String,
    titles: List<String>,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    onTitleChangeAt: (Int, String) -> Unit,
    onAddTitle: () -> Unit,
    onRemoveTitleAt: (Int) -> Unit,
    enabled: Boolean,
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(text = appName, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
            Switch(checked = checked, onCheckedChange = onCheckedChange, enabled = enabled)
        }
        Spacer(modifier = Modifier.height(8.dp))
        titles.forEachIndexed { index, value ->
            OutlinedTextField(
                value = value,
                onValueChange = { onTitleChangeAt(index, it) },
                enabled = enabled,
                modifier = Modifier.fillMaxWidth(),
                label = { Text("会话名 ${index + 1}") },
                singleLine = true,
                placeholder = { Text("会话名，如好友名或群名称") },
                trailingIcon = {
                    IconButton(
                        onClick = { onRemoveTitleAt(index) },
                        enabled = enabled && titles.size > 1
                    ) {
                        Icon(Icons.Filled.Delete, contentDescription = "删除会话名")
                    }
                }
            )
            if (index != titles.lastIndex) {
                Spacer(modifier = Modifier.height(8.dp))
            }
        }
        Spacer(modifier = Modifier.height(8.dp))
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            TextButton(onClick = onAddTitle, enabled = enabled) {
                Icon(Icons.Filled.Add, contentDescription = "添加")
                Spacer(modifier = Modifier.width(4.dp))
                Text("添加会话名")
            }
        }
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = "添加好友名或群名称，只保存解析成功的消息，如无法保存，请先创建自定义规则",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}


fun isNotificationAccessGranted(context: Context): Boolean {
    val flat = Settings.Secure.getString(context.contentResolver, "enabled_notification_listeners")
    if (flat.isNullOrBlank()) return false
    val full = ComponentName(context, ParcelNotificationListenerService::class.java).flattenToString()
    val short = "${context.packageName}/.service.ParcelNotificationListenerService"
    return flat.split(":").any { it == full || it == short }
}

fun openNotificationAccessSettings(context: Context) {
    val cn = ComponentName(context, ParcelNotificationListenerService::class.java)
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
        val intent = Intent(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS).apply {
            putExtra(Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME, cn.flattenToString())
        }
        context.startActivity(intent)
    } else {
        context.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
    }
}

fun isBatteryOptimizationIgnored(context: Context): Boolean {
    val pm = context.getSystemService(Context.POWER_SERVICE) as PowerManager
    return pm.isIgnoringBatteryOptimizations(context.packageName)
}

fun openIgnoreBatteryOptimizationSettings(context: Context) {
    val intent = Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
    context.startActivity(intent)
}
