package com.xxxx.parcel

import android.Manifest
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.database.ContentObserver
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.core.net.toUri
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.xxxx.parcel.ui.AboutScreen
import com.xxxx.parcel.ui.AddCustomSmsScreen
import com.xxxx.parcel.ui.AddRuleScreen
import com.xxxx.parcel.ui.AddressGroupScreen
import com.xxxx.parcel.ui.FailSmsScreen
import com.xxxx.parcel.ui.HomeScreen
import com.xxxx.parcel.ui.MenuEditorScreen
import com.xxxx.parcel.ui.ReminderScreen
import com.xxxx.parcel.ui.RulesScreen
import com.xxxx.parcel.ui.SettingsScreen
import com.xxxx.parcel.ui.ShareAllScreen
import com.xxxx.parcel.ui.SuccessSmsScreen
import com.xxxx.parcel.ui.UseNotificationScreen
import com.xxxx.parcel.ui.theme.ParcelTheme
import com.xxxx.parcel.util.PermissionUtil
import com.xxxx.parcel.util.PermissionUtil.showMiuiPermissionExplanationDialog
import com.xxxx.parcel.util.ReminderUtil
import com.xxxx.parcel.util.SmsParser
import com.xxxx.parcel.util.SmsProcessor
import com.xxxx.parcel.util.SmsUtil
import com.xxxx.parcel.util.getAllSaveData
import com.xxxx.parcel.util.getCustomList
import com.xxxx.parcel.util.HomeMenuUtil
import com.xxxx.parcel.util.getMainSwitch
import com.xxxx.parcel.viewmodel.ParcelViewModel
import com.xxxx.parcel.widget.ParcelWidget
import com.xxxx.parcel.widget.ParcelWidgetLarge
import com.xxxx.parcel.widget.ParcelWidgetLargeMiui
import com.xxxx.parcel.widget.ParcelWidgetMiui
import java.net.URLDecoder
import android.content.BroadcastReceiver
import android.content.IntentFilter
import android.os.Build
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.xxxx.parcel.widget.ParcelWidgetXL
import com.xxxx.parcel.service.ListenerKeepAliveService
import com.xxxx.parcel.service.ParcelNotificationListenerService
import com.xxxx.parcel.ui.LogScreen
import com.xxxx.parcel.util.addLog
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
import androidx.core.content.edit
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.unit.sp


class MainActivity : ComponentActivity() {
    private val hasPermissionState = mutableStateOf(false)
    internal val isSeniorModeState = mutableStateOf(false)
    // 从桌面小部件「+」进入时直接打开添加取件码页
    internal val openAddCustomState = mutableStateOf(false)
    // 记录上次同步到 viewModel 的已取件 id，用于回到应用时同步桌面小部件的勾选
    private var completedIdsSnapshot: Set<String> = emptySet()
    private val notifySmsBannerState = mutableStateOf(false)
    private lateinit var smsContentObserver: ContentObserver
    private lateinit var appDetailsLauncher: androidx.activity.result.ActivityResultLauncher<Intent>
    private lateinit var permissionLauncher: androidx.activity.result.ActivityResultLauncher<Array<String>>
    private lateinit var viewModel: ParcelViewModel
    val context = this
    val smsParser = SmsParser()
    private var customSmsReceiver: BroadcastReceiver? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        hasPermissionState.value = PermissionUtil.hasSmsPermissions(this)

        viewModel = ParcelViewModel(smsParser, applicationContext)
        isSeniorModeState.value = getSeniorMode(applicationContext)


        // 注册权限请求 Launcher
        permissionLauncher = registerForActivityResult(
            ActivityResultContracts.RequestMultiplePermissions()
        ) { permissions ->
            val allGranted = permissions.values.all { it }
            if (allGranted) {
                hasPermissionState.value = true
                readAndParseSms()
                startSmsDeletionMonitoring()
            } else {
                if (shouldShowRequestPermissionRationale(Manifest.permission.READ_SMS)) {
                    readAndParseSms()
                    startSmsDeletionMonitoring()
                } else {
                    guideToSettings()
                }
            }
        }

        // 注册 ActivityResultLauncher
        appDetailsLauncher =
            registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
                init()

            }

        getAllSaveData(this, viewModel)
        completedIdsSnapshot = getCustomList(this, "completedIds")
        openAddCustomState.value = intent.getBooleanExtra(EXTRA_OPEN_ADD_CUSTOM, false)
        init()

        setContent {
            App(
                context,
                viewModel,
                hasPermissionState.value,
                guideToSettings = { guideToSettings() },
                readAndParseSms = { readAndParseSms() },
                updateAllWidget = { updateAllWidget() },
                isSeniorMode = isSeniorModeState.value,
                openAddCustom = openAddCustomState.value,
                miuiNotifySmsMissing = notifySmsBannerState.value,
                onGoNotifyPermission = { PermissionUtil.requestMiuiSmsPermission(this) }
            )
        }
    }


    private fun startSmsDeletionMonitoring() {
        try {
            smsContentObserver = object : ContentObserver(Handler(Looper.getMainLooper())) {
                override fun onChange(selfChange: Boolean) {
                    super.onChange(selfChange)
                    readAndParseSms()
                }
            }
            contentResolver.registerContentObserver(
                "content://sms".toUri(),
                true,
                smsContentObserver
            )
        } catch (e: SecurityException) {
            Log.e("MainActivity", "Failed to register SMS observer: ${e.message}")
        }
    }

    fun updateAllWidget() {
        // 刷新 AppWidget（不传递 appWidgetId 以更新所有实例）
        ParcelWidget.updateAppWidget(
            context,
            AppWidgetManager.getInstance(context),
            null,
            viewModel
        )
        ParcelWidgetLarge.updateAppWidget(
            context,
            AppWidgetManager.getInstance(context),
            null,
            viewModel
        )
        ParcelWidgetXL.updateAppWidget(
            context,
            AppWidgetManager.getInstance(context),
            null,
            viewModel
        )
        ParcelWidgetMiui.updateAppWidget(
            context,
            AppWidgetManager.getInstance(context),
            null,
            viewModel
        )
        ParcelWidgetLargeMiui.updateAppWidget(
            context,
            AppWidgetManager.getInstance(context),
            null,
            viewModel
        )
    }

    fun readAndParseSms() {
        lifecycleScope.launch {
            try {
                val context = applicationContext
                val daysFilter = viewModel.timeFilterIndex.value
                val (smsList, customSmsList) = SmsProcessor.loadMessages(context, daysFilter)

                viewModel.getAllMessageWithCustom(smsList, customSmsList)

                updateAllWidget()
                // 新到件/规则变化后，若未取件提醒正在显示则同步更新数量与内容
                ReminderUtil.refreshIfShown(context)
            } catch (e: SecurityException) {
                Log.e("MainActivity", "Failed to read SMS: ${e.message}")
            }
        }
    }


    private fun init() {
        hasPermissionState.value = PermissionUtil.hasSmsPermissions(this)
        if (PermissionUtil.isMIUI()) {
            //小米手机 MIUI widget启用
            val component = ComponentName(context, ParcelWidgetMiui::class.java)
            context.packageManager.setComponentEnabledSetting(
                component,
                PackageManager.COMPONENT_ENABLED_STATE_ENABLED,
                PackageManager.DONT_KILL_APP
            )
            val componentLarge = ComponentName(context, ParcelWidgetLargeMiui::class.java)
            context.packageManager.setComponentEnabledSetting(
                componentLarge,
                PackageManager.COMPONENT_ENABLED_STATE_ENABLED,
                PackageManager.DONT_KILL_APP
            )
        }
        // 检查并请求短信权限
        if (!PermissionUtil.hasSmsPermissions(this)) {
            if (PermissionUtil.isMIUI()) {
                //小米手机 显示引导弹窗后调用权限请求
                showMiuiPermissionExplanationDialog(context)
            }
            permissionLauncher.launch(
                arrayOf(
                    Manifest.permission.RECEIVE_SMS,
                    Manifest.permission.READ_SMS,
                )
            )
        } else {
            // 权限已授予，读取短信
            readAndParseSms()
            startSmsDeletionMonitoring()
        }
        // 注册接收“自定义短信已添加”的广播，统一触发 UI 刷新
        registerCustomSmsAddedReceiver()

        // 应用启动后尝试重新绑定通知监听服务，避免重启后不工作
        rebindNotificationListenerIfNeeded()

        scheduleNotificationListenerHealthCheck()
        // 按设置安排每日未取件提醒
        ReminderUtil.schedule(this)
    }

    private fun registerCustomSmsAddedReceiver() {
        val action = "com.xxxx.parcel.CUSTOM_SMS_ADDED"
        customSmsReceiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                if (intent.action == action) {
                    readAndParseSms()
                }
            }
        }
        val filter = IntentFilter(action)
        if (Build.VERSION.SDK_INT >= 33) {
            registerReceiver(customSmsReceiver, filter, RECEIVER_NOT_EXPORTED)
        }
    }

    private fun rebindNotificationListenerIfNeeded() {
        try {
            val hasAccess = hasNotificationAccess(this)
            val mainEnabled = getMainSwitch(this)
            if (hasAccess && mainEnabled) {
                // 应用在前台，是启动常驻保活前台服务的可靠时机
                ListenerKeepAliveService.start(this)
                // 监听未连接时才请求重绑，避免每次打开应用都重连造成通知遗漏
                ListenerKeepAliveService.requestRebindIfDisconnected(this, "应用启动检查")
                Log.d("MainActivity", "Requested keep-alive / rebind on app start")
            } else {
                Log.d("MainActivity", "Skip rebind: hasAccess=$hasAccess mainEnabled=$mainEnabled")
            }
        } catch (e: Exception) {
            Log.e("MainActivity", "Request rebind failed: ${e.message}")
            addLog(this, "重新绑定通知监听失败: ${e.message}")
        }
    }

    private fun scheduleNotificationListenerHealthCheck() {
        try {
            val healthWork = PeriodicWorkRequestBuilder<
                com.xxxx.parcel.worker.NotificationListenerHealthWorker
            >(15, java.util.concurrent.TimeUnit.MINUTES).build()
            WorkManager.getInstance(this).enqueueUniquePeriodicWork(
                com.xxxx.parcel.worker.NotificationListenerHealthWorker.WORK_NAME,
                ExistingPeriodicWorkPolicy.KEEP,
                healthWork
            )
        } catch (e: Exception) {
            Log.e("MainActivity", "Failed to schedule health check: ${e.message}")
        }
    }

    private fun hasNotificationAccess(context: Context): Boolean {
        val flat = Settings.Secure.getString(context.contentResolver, "enabled_notification_listeners")
        if (flat.isNullOrBlank()) return false
        val full = ComponentName(context, ParcelNotificationListenerService::class.java).flattenToString()
        val short = "${context.packageName}/.service.ParcelNotificationListenerService"
        return flat.split(":").any { it == full || it == short }
    }

    private fun guideToSettings() {
        val uri = Uri.fromParts("package", "com.xxxx.parcel", null)
        val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
            data = uri
        }
        appDetailsLauncher.launch(intent)
    }

    // 检测 HyperOS「通知类短信」权限是否疑似被拒，决定首页横幅显示状态
    private fun checkNotifySmsBanner() {
        if (!PermissionUtil.isMIUI() || !hasPermissionState.value) {
            notifySmsBannerState.value = false
            return
        }
        lifecycleScope.launch {
            val show = withContext(Dispatchers.IO) {
                !PermissionUtil.isNotifySmsPromptDismissed(context) &&
                        PermissionUtil.isNotificationSmsLikelyFiltered(context)
            }
            notifySmsBannerState.value = show
        }
    }

    override fun onResume() {
        super.onResume()
        // 回到前台是启动保活服务/重绑监听的可靠时机，并补扫一遍通知栏，覆盖冻结期间漏掉的通知
        rebindNotificationListenerIfNeeded()
        ParcelNotificationListenerService.rescanNotifications()
        // 从系统设置页返回时：短信权限被开启/关闭后同步状态（权限检查卡片可跳转去开启）
        val smsGranted = PermissionUtil.hasSmsPermissions(this)
        if (smsGranted != hasPermissionState.value) {
            hasPermissionState.value = smsGranted
            if (smsGranted) {
                readAndParseSms()
                startSmsDeletionMonitoring()
            }
        }
        // 从设置页返回时重新探测，权限恢复后横幅自动消失
        checkNotifySmsBanner()
        // 用户可能刚在系统设置里允许了「闹钟和提醒」，重新按精确闹钟安排提醒
        ReminderUtil.schedule(this)
        // 进入/回到应用即视为已看到提醒，收起未取件提醒通知/胶囊（不再需要「停止提醒」按钮）
        ReminderUtil.cancelNotification(this)
        // 桌面小部件勾选已取件后回到应用，同步已取件列表并刷新
        val completedIds = getCustomList(this, "completedIds")
        if (completedIds != completedIdsSnapshot) {
            completedIdsSnapshot = completedIds
            getAllSaveData(this, viewModel)
            readAndParseSms()
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        // 取消短信删除监控
        try {
            contentResolver.unregisterContentObserver(smsContentObserver)
        } catch (_: Exception) { }
        // 取消自定义短信广播接收
        customSmsReceiver?.let {
            try {
                unregisterReceiver(it)
            } catch (_: Exception) { }
        }
    }

    companion object {
        // 桌面小部件「+」入口：启动后直接打开添加取件码页
        const val EXTRA_OPEN_ADD_CUSTOM = "open_add_custom"
    }

}

private fun getSeniorMode(context: Context): Boolean {
    return try {
        val prefs = context.getSharedPreferences("parcel_prefs", Context.MODE_PRIVATE)
        prefs.getBoolean("senior_mode", false)
    } catch (_: Exception) {
        false
    }
}

private fun saveSeniorMode(context: Context, isSenior: Boolean) {
    try {
        val prefs = context.getSharedPreferences("parcel_prefs", Context.MODE_PRIVATE)
        prefs.edit { putBoolean("senior_mode", isSenior) }
        (context as? MainActivity)?.isSeniorModeState?.value = isSenior
    } catch (_: Exception) {
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun App(
        context: Context,
        viewModel: ParcelViewModel,
        hasPermission: Boolean,
        guideToSettings: () -> Unit,
        readAndParseSms: () -> Unit,
        updateAllWidget: () -> Unit,
        isSeniorMode: Boolean,
        openAddCustom: Boolean = false,
        miuiNotifySmsMissing: Boolean = false,
        onGoNotifyPermission: () -> Unit = {},
    ) {
        ParcelTheme(isSeniorMode = isSeniorMode) {
            // 启动时读取首页菜单配置（默认顺序或用户自定义）
            LaunchedEffect(Unit) { HomeMenuUtil.load(context) }
        val navController = rememberNavController()

        // 首次启动弹窗：询问是否开启长辈模式
        var showSeniorPrompt by remember {
            val prefs = context.getSharedPreferences("parcel_prefs", Context.MODE_PRIVATE)
            val shown = prefs.getBoolean("senior_prompt_shown", false)
            mutableStateOf(!shown)
        }

        if (showSeniorPrompt) {
            AlertDialog(
                onDismissRequest = {
                    showSeniorPrompt = false
                    val prefs = context.getSharedPreferences("parcel_prefs", Context.MODE_PRIVATE)
                    prefs.edit { putBoolean("senior_prompt_shown", true) }
                    saveSeniorMode(context, false)
                    updateAllWidget()
                },
                title = {
                    Text("开启长辈模式？", fontSize = 32.sp)
                },
                text = {
                    Text("字更大，长辈优先", fontSize = 26.sp)
                },
                confirmButton = {
                    TextButton(onClick = {
                        showSeniorPrompt = false
                        val prefs = context.getSharedPreferences("parcel_prefs", Context.MODE_PRIVATE)
                        prefs.edit { putBoolean("senior_prompt_shown", true) }
                        saveSeniorMode(context, true)
                        updateAllWidget()
                    }) {
                        Text("开启", fontSize = 26.sp)
                    }
                },
                dismissButton = {
                    TextButton(onClick = {
                        showSeniorPrompt = false
                        val prefs = context.getSharedPreferences("parcel_prefs", Context.MODE_PRIVATE)
                        prefs.edit { putBoolean("senior_prompt_shown", true) }
                        saveSeniorMode(context, false)
                        updateAllWidget()
                    }) {
                        Text("不用", fontSize = 26.sp)
                    }
                }
            )
        }

        Box(
            modifier = Modifier
                .fillMaxSize()
        ) {
            NavHost(
                navController = navController,
                startDestination = "home"
            ) {
                composable("home") {
                    // 从桌面小部件「+」进入时直接打开添加取件码页
                    LaunchedEffect(openAddCustom) {
                        if (openAddCustom) navController.navigate("add_custom_sms/ ")
                    }
                    HomeScreen(
                        context,
                        viewModel,
                        navController,
                        hasPermission,
                        onCallBack = { guideToSettings() },
                        updateAllWidget,
                        isSeniorMode = isSeniorMode,
                        miuiNotifySmsMissing = miuiNotifySmsMissing,
                        onGoNotifyPermission = onGoNotifyPermission
                    )
                }
                composable(
                    route = "add_custom_sms/{address}",
                    arguments = listOf(
                        navArgument("address") {
                            type = NavType.StringType
                            defaultValue = ""
                        }
                    )
                ) { backStackEntry ->
                    val address = backStackEntry.arguments?.getString("address") ?: ""
                    AddCustomSmsScreen(
                        context,
                        viewModel,
                        navController,
                        URLDecoder.decode(address, "UTF-8"),
                        onCallback = { readAndParseSms() }
                    )
                }
                composable(
                    route = "add_rule?message={message}",
                    arguments = listOf(
                        navArgument("message") {
                            type = NavType.StringType
                            defaultValue = ""
                        }
                    )
                ) { backStackEntry ->
                    val message = backStackEntry.arguments?.getString("message") ?: ""
                    AddRuleScreen(
                        context,
                        viewModel,
                        navController,
                        URLDecoder.decode(message, "UTF-8"),
                        onCallback = { readAndParseSms() })
                }
                composable("address_group") {
                    AddressGroupScreen(context, navController, onCallback = { readAndParseSms() })
                }
                composable("rules") {
                    RulesScreen(
                        context,
                        viewModel,
                        navController,
                        onCallback = { readAndParseSms() })
                }
                composable("settings") {
                    SettingsScreen(
                        context,
                        viewModel,
                        navController,
                        isSeniorMode,
                        onSeniorModeChanged = { new ->
                            saveSeniorMode(context, new)
                            updateAllWidget()
                        },
                        onCallback = { readAndParseSms() })
                }
                composable("menu_editor") {
                    MenuEditorScreen(context, navController, isSeniorMode)
                }
                composable("share_all") {
                    ShareAllScreen(context, viewModel, navController, isSeniorMode)
                }
                composable("fail_sms") {
                    FailSmsScreen(viewModel, navController, isSeniorMode, readAndParseSms)
                }
                composable("success_sms") {
                    SuccessSmsScreen(viewModel, navController, isSeniorMode, readAndParseSms)
                }
                composable("about") {
                    AboutScreen(navController)
                }
                composable("use_notification") {
                    UseNotificationScreen(navController)
                }
                composable("reminder") {
                    ReminderScreen(context, navController, isSeniorMode)
                }
                composable("logs") {
                    LogScreen(navController)
                }
            }
        }
    }
}
