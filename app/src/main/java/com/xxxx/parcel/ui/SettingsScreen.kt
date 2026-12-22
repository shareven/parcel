package com.xxxx.parcel.ui

import android.appwidget.AppWidgetProvider
import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import com.xxxx.parcel.util.CODE_TIME_ABSOLUTE
import com.xxxx.parcel.util.CODE_TIME_HIDDEN
import com.xxxx.parcel.util.CODE_TIME_STAY
import com.xxxx.parcel.util.HomeMenuUtil
import com.xxxx.parcel.util.PermissionCheckUtil
import com.xxxx.parcel.util.SHOW_COMPLETED_ALWAYS
import com.xxxx.parcel.util.SHOW_COMPLETED_HIDE
import com.xxxx.parcel.util.SHOW_COMPLETED_HIDE_10MIN
import com.xxxx.parcel.util.SHOW_COMPLETED_HIDE_1H
import com.xxxx.parcel.util.WidgetPinUtil
import com.xxxx.parcel.util.getCodeTimeMode
import com.xxxx.parcel.util.getHorizontalLayout
import com.xxxx.parcel.util.getPreferLockerAddress
import com.xxxx.parcel.util.getShowCompartment
import com.xxxx.parcel.util.getHideDupCustomSms
import com.xxxx.parcel.util.getShowCompletedMode
import com.xxxx.parcel.util.getTimeSort
import com.xxxx.parcel.util.hasNewFeatureDot
import com.xxxx.parcel.util.markNewFeatureSeen
import com.xxxx.parcel.util.newFeatureKeys
import com.xxxx.parcel.util.openCainiaoIdentityEntry
import com.xxxx.parcel.util.openDouyinOrderList
import com.xxxx.parcel.util.openJdIdentityEntry
import com.xxxx.parcel.util.openJdOrderList
import com.xxxx.parcel.util.openPddIdentityEntry
import com.xxxx.parcel.util.openPddOrderList
import com.xxxx.parcel.util.openTaobaoIdentityEntry
import com.xxxx.parcel.util.openTaobaoOrderList
import com.xxxx.parcel.util.openXianyuOrderList
import com.xxxx.parcel.util.saveCodeTimeMode
import com.xxxx.parcel.util.saveHideDupCustomSms
import com.xxxx.parcel.util.saveHorizontalLayout
import com.xxxx.parcel.util.savePreferLockerAddress
import com.xxxx.parcel.util.saveShowCompletedMode
import com.xxxx.parcel.util.saveShowCompartment
import com.xxxx.parcel.util.saveTimeSort
import com.xxxx.parcel.viewmodel.ParcelViewModel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    context: Context,
    viewModel: ParcelViewModel,
    navController: NavController,
    isSeniorMode: Boolean,
    onSeniorModeChanged: (Boolean) -> Unit,
    onCallback: () -> Unit
) {
    var isTimeSort by remember { mutableStateOf(getTimeSort(context)) }
    var preferLockerAddress by remember { mutableStateOf(getPreferLockerAddress(context)) }
    var isHorizontalLayout by remember { mutableStateOf(getHorizontalLayout(context)) }
    var showCompletedMode by remember { mutableStateOf(getShowCompletedMode(context)) }
    var showCompletedDialog by remember { mutableStateOf(false) }
    var showPinDialog by remember { mutableStateOf(false) }
    var showCompartment by remember { mutableStateOf(getShowCompartment(context)) }
    var hideDupCustom by remember { mutableStateOf(getHideDupCustomSms(context)) }
    var codeTimeMode by remember { mutableStateOf(getCodeTimeMode(context)) }
    var showCodeTimeDialog by remember { mutableStateOf(false) }
    // 设置页分栏：点击 Tab 或左右滑动切换（0=显示 1=功能入口）
    val pagerState = rememberPagerState { 2 }
    val scope = rememberCoroutineScope()
    // 添加桌面卡片检测：记录添加前该尺寸在桌面上的个数，添加后延时轮询个数是否增加
    var pinCheck by remember { mutableStateOf<Pair<Class<out AppWidgetProvider>, Int>?>(null) }
    var showPinFailDialog by remember { mutableStateOf(false) }
    // 新功能红点：记录尚未点过的条目；点过一次即从集合移除并持久化，红点立即消失
    var unseenFeatures by remember {
        mutableStateOf(newFeatureKeys().filter { hasNewFeatureDot(context, it) }.toSet())
    }
    // 点击带红点的条目：先记录已读让红点立即消失，再执行原操作
    val dismissNewFeature: (String, () -> Unit) -> Unit = { key, action ->
        unseenFeatures = unseenFeatures - key
        markNewFeatureSeen(context, key)
        action()
    }
    LaunchedEffect(pinCheck) {
        val (provider, before) = pinCheck ?: return@LaunchedEffect
        var success = false
        // 系统确认框由用户操作，最多等 2 秒，每半秒查一次小部件个数
        for (i in 0 until 4) {
            delay(500)
            if (WidgetPinUtil.widgetCount(context, provider) > before) {
                success = true
                break
            }
        }
        if (success) {
            Toast.makeText(context, "卡片已添加到桌面", Toast.LENGTH_SHORT).show()
        } else {
            showPinFailDialog = true
        }
        pinCheck = null
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        "设置",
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
        // 分栏展示：显示 / 功能入口，点击 Tab 或左右滑动切换
        val tabs = listOf("显示", "功能")
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            PrimaryTabRow(selectedTabIndex = pagerState.currentPage) {
                tabs.forEachIndexed { index, title ->
                    Tab(
                        selected = pagerState.currentPage == index,
                        onClick = { scope.launch { pagerState.animateScrollToPage(index) } },
                        text = {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    text = title,
                                    style = if (isSeniorMode) MaterialTheme.typography.titleLarge
                                    else MaterialTheme.typography.bodyLarge
                                )
                                // 该分栏内有未点过的新功能时，Tab 标题旁也显示红点，避免用户停留在其他分栏看不到
                                if (unseenFeatures.any { it in newFeatureKeys(index) }) {
                                    Spacer(modifier = Modifier.width(4.dp))
                                    NewFeatureDot(if (isSeniorMode) 8.dp else 6.dp)
                                }
                            }
                        }
                    )
                }
            }
            HorizontalPager(
                state = pagerState,
                modifier = Modifier.fillMaxSize(),
                // 相邻页保留组合，滑动时内容立即可见
                beyondViewportPageCount = 1
            ) { page ->
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .padding(top = 12.dp, bottom = 24.dp)
                ) {
                    when (page) {
                        0 -> SettingsCard {
                            SettingToggleRow(
                                "长辈模式", "放大界面字体，方便长辈查看",
                                isSeniorMode, isSeniorMode
                            ) { new -> onSeniorModeChanged(new) }
                            // 列表显示：排序 / 已取件 / 时间
                            SettingToggleRow(
                                "取件码按时间倒序", "关闭时按默认顺序，开启后最新收到的排在前面",
                                isTimeSort, isSeniorMode
                            ) { new ->
                                isTimeSort = new
                                saveTimeSort(context, new)
                            }
                            SettingEntryRow(
                                "已取件的取件码", "标记已取后是否保留在列表中，或到时间自动隐藏",
                                when (showCompletedMode) {
                                    SHOW_COMPLETED_HIDE -> "不显示"
                                    SHOW_COMPLETED_HIDE_10MIN -> "10 分钟后自动隐藏"
                                    SHOW_COMPLETED_HIDE_1H -> "1 小时后自动隐藏"
                                    else -> "始终显示"
                                }, isSeniorMode, EntryTrailing.DROPDOWN,
                                showDot = "show_completed" in unseenFeatures
                            ) { dismissNewFeature("show_completed") { showCompletedDialog = true } }
                            SettingEntryRow(
                                "取件码时间显示", "在取件码旁显示接收时间、滞留时长或不显示",
                                when (codeTimeMode) {
                                    CODE_TIME_STAY -> "滞留时长"
                                    CODE_TIME_HIDDEN -> "不显示"
                                    else -> "时间"
                                }, isSeniorMode, EntryTrailing.DROPDOWN,
                                showDot = "code_time" in unseenFeatures
                            ) { dismissNewFeature("code_time") { showCodeTimeDialog = true } }
                            // 通知监听保存的条目与短信同天同取件码时只显示短信，避免列表出现两份
                            SettingToggleRow(
                                "重复取件码只显示短信", "同一天同一取件码但地址不同时，手动添加或通知保存的那条不再显示，只显示短信那条",
                                hideDupCustom, isSeniorMode,
                                showDot = "hide_dup_custom" in unseenFeatures
                            ) { new ->
                                dismissNewFeature("hide_dup_custom") {
                                    hideDupCustom = new
                                    saveHideDupCustomSms(context, new)
                                    onCallback()
                                }
                            }
                            // 地址显示：柜号 / 排列 / 格口
                            SettingToggleRow(
                                "地址优先显示柜号", "开启后地址栏优先显示快递柜编号，如「1号柜」",
                                preferLockerAddress, isSeniorMode
                            ) { new ->
                                preferLockerAddress = new
                                savePreferLockerAddress(context, new)
                                viewModel.setPreferLockerAddress(new)
                                onCallback()
                            }
                            SettingToggleRow(
                                "地址横向排列", "开启后地址同一行显示，关闭则分行显示",
                                isHorizontalLayout, isSeniorMode
                            ) { new ->
                                isHorizontalLayout = new
                                saveHorizontalLayout(context, new)
                            }
                            SettingToggleRow(
                                "显示格口号", "开启后显示快递柜格口，如「12号格」",
                                showCompartment, isSeniorMode
                            ) { new ->
                                showCompartment = new
                                saveShowCompartment(context, new)
                            }
                            // 桌面卡片本质是把取件码显示到桌面，归在显示栏
                            SettingEntryRow(
                                "添加桌面卡片", "选择尺寸后一键添加到桌面，并自动检测是否添加成功",
                                null, isSeniorMode, EntryTrailing.NONE,
                                showDot = "widget_pin" in unseenFeatures
                            ) {
                                dismissNewFeature("widget_pin") { showPinDialog = true }
                            }
                            // 首页右上角菜单的显示条目与顺序属于首页显示定制，放在「显示」栏
                            SettingEntryRow(
                                "首页菜单编辑", "选择首页右上角菜单显示的条目，长按拖动调整顺序",
                                "${HomeMenuUtil.current.size} 项", isSeniorMode,
                                showDot = "menu_editor" in unseenFeatures
                            ) {
                                dismissNewFeature("menu_editor") { navController.navigate("menu_editor") }
                            }
                        }
    
                        // 功能入口全量目录，按性质分卡片；其中可放进首页菜单的条目，由用户在「显示 → 首页菜单编辑」里勾选与排序
                        else -> Column {
                            // 取件时要用的操作
                            SettingsCard {
                                SettingEntryRow(
                                    "添加取件码", "手动录入取件码或取件短信",
                                    null, isSeniorMode,
                                    showDot = "add_sms" in unseenFeatures
                                ) {
                                    dismissNewFeature("add_sms") { navController.navigate("add_custom_sms/ ") }
                                }
                                // 所有未取件的取件码汇总成一段文字，对方通过微信通知监听自动保存
                                SettingEntryRow(
                                    "分享所有待取包裹", "汇总所有未取件的取件码，复制或微信分享给家人",
                                    null, isSeniorMode,
                                    showDot = "share_all" in unseenFeatures
                                ) {
                                    dismissNewFeature("share_all") { navController.navigate("share_all") }
                                }
                            }
                            // 自动识别的开关、权限与每日提醒
                            SettingsCard {
                                SettingEntryRow(
                                    "第三方 APP 通知监听", "开启后自动识别短信和快递 APP 的通知",
                                    null, isSeniorMode,
                                    showDot = "notification_listen" in unseenFeatures
                                ) {
                                    dismissNewFeature("notification_listen") { navController.navigate("use_notification") }
                                }
                                // 每日提醒已拆成独立页面，也可加入首页右上角菜单
                                SettingEntryRow(
                                    "每日提醒", "到达设定时间如有未取快递，在状态栏提醒一次",
                                    null, isSeniorMode,
                                    showDot = "reminder" in unseenFeatures
                                ) {
                                    dismissNewFeature("reminder") { navController.navigate("reminder") }
                                }
                                SettingEntryRow(
                                    "权限检查卡片", "重新显示首页顶部的「权限开启」检查卡片",
                                    null, isSeniorMode, EntryTrailing.NONE
                                ) {
                                    PermissionCheckUtil.reset(context)
                                }
                            }
                            // 解析规则与排查
                            SettingsCard {
                                SettingEntryRow("地址归类", "把多个地址归入同一标签，方便查看", null, isSeniorMode) {
                                    navController.navigate("address_group")
                                }
                                SettingEntryRow("规则列表", "查看和管理自定义解析规则", null, isSeniorMode) {
                                    navController.navigate("rules")
                                }
                                SettingEntryRow("运行日志", "查看解析与通知监听记录", null, isSeniorMode) {
                                    navController.navigate("logs")
                                }
                            }
                            // 各平台身份码：一键直达淘宝 / 拼多多 / 京东 / 菜鸟的身份码页面
                            SettingsCard {
                                SettingEntryRow("淘宝身份码", "打开淘宝身份码页面", null, isSeniorMode) {
                                    openTaobaoIdentityEntry(context)
                                }
                                SettingEntryRow("拼多多身份码", "打开拼多多身份码页面", null, isSeniorMode) {
                                    openPddIdentityEntry(context)
                                }
                                SettingEntryRow(
                                    "京东身份码", "打开京东身份码页面", null, isSeniorMode,
                                    showDot = "jd_identity" in unseenFeatures
                                ) {
                                    dismissNewFeature("jd_identity") { openJdIdentityEntry(context) }
                                }
                                SettingEntryRow(
                                    "菜鸟身份码", "打开菜鸟裹裹身份码页面", null, isSeniorMode,
                                    showDot = "cainiao_identity" in unseenFeatures
                                ) {
                                    dismissNewFeature("cainiao_identity") { openCainiaoIdentityEntry(context) }
                                }
                            }
                            // 电商平台订单页：一键直达各平台 App 的订单列表，方便核对取件信息
                            SettingsCard {
                                SettingEntryRow("淘宝订单页", "打开淘宝「我的订单」", null, isSeniorMode) {
                                    openTaobaoOrderList(context)
                                }
                                SettingEntryRow("京东订单页", "打开京东「我的订单」", null, isSeniorMode) {
                                    openJdOrderList(context)
                                }
                                SettingEntryRow("拼多多订单页", "打开拼多多「我的订单」", null, isSeniorMode) {
                                    openPddOrderList(context)
                                }
                                SettingEntryRow("抖音订单页", "打开抖音「全部订单」", null, isSeniorMode) {
                                    openDouyinOrderList(context)
                                }
                                SettingEntryRow("闲鱼订单页", "打开闲鱼「我买到的」", null, isSeniorMode) {
                                    openXianyuOrderList(context)
                                }
                            }
                            SettingsCard {
                                SettingEntryRow("关于与分享", "版本信息与分享应用", null, isSeniorMode) {
                                    navController.navigate("about")
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showCodeTimeDialog) {
        val options = listOf(
            Triple(CODE_TIME_ABSOLUTE, "显示时间", "短信接收时间，如 2026-12-17 14:30"),
            Triple(CODE_TIME_STAY, "显示滞留时长", "如 3小时前、1天5小时前、7天3小时前"),
            Triple(CODE_TIME_HIDDEN, "不显示", "取件码旁不显示任何时间")
        )
        AlertDialog(
            onDismissRequest = { showCodeTimeDialog = false },
            title = { Text("取件码时间显示") },
            text = {
                Column {
                    options.forEach { (mode, label, desc) ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    codeTimeMode = mode
                                    saveCodeTimeMode(context, mode)
                                    showCodeTimeDialog = false
                                }
                                .padding(vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(selected = codeTimeMode == mode, onClick = null)
                            Spacer(modifier = Modifier.width(8.dp))
                            Column {
                                Text(
                                    text = label,
                                    style = if (isSeniorMode) MaterialTheme.typography.titleLarge
                                    else MaterialTheme.typography.bodyLarge
                                )
                                Text(
                                    text = desc,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(onClick = { showCodeTimeDialog = false }) { Text("取消") }
            }
        )
    }

    if (showCompletedDialog) {
        val options = listOf(
            Triple(SHOW_COMPLETED_ALWAYS, "始终显示", "已取件的取件码保留在列表中，显示为灰色"),
            Triple(SHOW_COMPLETED_HIDE, "不显示", "标记已取后立即隐藏"),
            Triple(SHOW_COMPLETED_HIDE_10MIN, "10 分钟后自动隐藏", "标记已取 10 分钟后自动隐藏"),
            Triple(SHOW_COMPLETED_HIDE_1H, "1 小时后自动隐藏", "标记已取 1 小时后自动隐藏")
        )
        AlertDialog(
            onDismissRequest = { showCompletedDialog = false },
            title = { Text("已取件的取件码") },
            text = {
                Column {
                    options.forEach { (mode, label, desc) ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    showCompletedMode = mode
                                    saveShowCompletedMode(context, mode)
                                    showCompletedDialog = false
                                }
                                .padding(vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(selected = showCompletedMode == mode, onClick = null)
                            Spacer(modifier = Modifier.width(8.dp))
                            Column {
                                Text(
                                    text = label,
                                    style = if (isSeniorMode) MaterialTheme.typography.titleLarge
                                    else MaterialTheme.typography.bodyLarge
                                )
                                Text(
                                    text = desc,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(onClick = { showCompletedDialog = false }) { Text("取消") }
            }
        )
    }

    if (showPinDialog) {
        AlertDialog(
            onDismissRequest = { showPinDialog = false },
            title = { Text("添加桌面卡片") },
            text = {
                if (!WidgetPinUtil.isSupported(context)) {
                    Text("当前桌面不支持一键添加，请手动添加：长按桌面空白处，打开「全部卡片」，拉到最底部，在「插件」或「安卓小组件」里找到「Parcel 取件码」。")
                } else {
                    Column {
                        Text(
                            text = "选择要添加的卡片尺寸，系统会弹出确认框：",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(bottom = 4.dp)
                        )
                        WidgetPinUtil.providers().forEach { (label, provider) ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        // 先记下桌面已有的该尺寸个数，发起添加后再延时检测个数是否增加
                                        val before = WidgetPinUtil.widgetCount(context, provider)
                                        if (WidgetPinUtil.requestPin(context, provider)) {
                                            pinCheck = provider to before
                                        } else {
                                            showPinFailDialog = true
                                        }
                                        showPinDialog = false
                                    }
                                    .padding(vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = label,
                                    style = if (isSeniorMode) MaterialTheme.typography.titleLarge
                                    else MaterialTheme.typography.bodyLarge
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(onClick = { showPinDialog = false }) { Text("取消") }
            }
        )
    }

    // 添加后未检测到新卡片：提示手动添加步骤
    if (showPinFailDialog) {
        AlertDialog(
            onDismissRequest = { showPinFailDialog = false },
            title = { Text("未能确认卡片已添加") },
            text = {
                Text("没有检测到新添加的卡片，请手动添加：长按桌面空白处，打开「全部卡片」，拉到最底部，在「插件」或「安卓小组件」里找到「Parcel 取件码」添加到桌面")
            },
            confirmButton = {
                TextButton(onClick = { showPinFailDialog = false }) { Text("知道了") }
            }
        )
    }
}

// 设置分组卡片：同一模块的条目放在同一张卡片里，样式与其他页面的卡片一致；每日提醒页也复用
@Composable
internal fun SettingsCard(content: @Composable ColumnScope.() -> Unit) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp)
    ) {
        Column(modifier = Modifier.padding(vertical = 4.dp), content = content)
    }
}

// 设置条目尾部样式：跳转新页面用向右箭头，弹窗选择用下拉箭头，立即执行的动作不带图标
internal enum class EntryTrailing { FORWARD, DROPDOWN, NONE }

// 新功能红点：标题右侧的小红圆点，用户点过一次即消失
@Composable
private fun NewFeatureDot(size: Dp) {
    Box(
        modifier = Modifier
            .size(size)
            .background(Color(0xFFF44336), CircleShape)
    )
}

@Composable
internal fun SettingToggleRow(
    title: String,
    supporting: String,
    checked: Boolean,
    isSeniorMode: Boolean,
    showDot: Boolean = false,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = title,
                    style = if (isSeniorMode) MaterialTheme.typography.titleLarge
                    else MaterialTheme.typography.bodyLarge
                )
                if (showDot) {
                    Spacer(modifier = Modifier.width(6.dp))
                    NewFeatureDot(if (isSeniorMode) 8.dp else 6.dp)
                }
            }
            Text(
                text = supporting,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Spacer(modifier = Modifier.width(12.dp))
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

@Composable
internal fun SettingEntryRow(
    title: String,
    supporting: String,
    valueText: String?,
    isSeniorMode: Boolean,
    trailing: EntryTrailing = EntryTrailing.FORWARD,
    showDot: Boolean = false,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onClick() }
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = title,
                    style = if (isSeniorMode) MaterialTheme.typography.titleLarge
                    else MaterialTheme.typography.bodyLarge
                )
                if (showDot) {
                    Spacer(modifier = Modifier.width(6.dp))
                    NewFeatureDot(if (isSeniorMode) 8.dp else 6.dp)
                }
            }
            Text(
                text = supporting,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        // 左侧说明文字与右侧当前值之间留出间距，避免文字贴在一起
        if (valueText != null) {
            Spacer(modifier = Modifier.width(16.dp))
            Text(
                text = valueText,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.primary
            )
            Spacer(modifier = Modifier.width(4.dp))
        }
        when (trailing) {
            EntryTrailing.FORWARD -> Icon(
                imageVector = Icons.AutoMirrored.Filled.ArrowForward,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant
            )
            EntryTrailing.DROPDOWN -> Icon(
                imageVector = Icons.Filled.ArrowDropDown,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant
            )
            EntryTrailing.NONE -> {}
        }
    }
}
