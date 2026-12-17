package com.xxxx.parcel.ui

import android.annotation.SuppressLint
import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.navigation.NavController
import androidx.navigation.compose.currentBackStackEntryAsState
import com.xxxx.parcel.MainActivity
import com.xxxx.parcel.ui.components.HomeTopBar
import com.xxxx.parcel.ui.components.ParcelList
import com.xxxx.parcel.ui.components.PermissionCheckCard
import com.xxxx.parcel.ui.components.TimeFilterSheet
import com.xxxx.parcel.ui.components.timeFilterOptions
import com.xxxx.parcel.util.HomeMenuUtil
import com.xxxx.parcel.util.getCodeTimeMode
import com.xxxx.parcel.util.getHorizontalLayout
import com.xxxx.parcel.util.getPreferLockerAddress
import com.xxxx.parcel.util.getShowCompartment
import com.xxxx.parcel.util.getShowCompletedMode
import com.xxxx.parcel.util.getTimeSort
import com.xxxx.parcel.util.saveIndex
import com.xxxx.parcel.viewmodel.ParcelViewModel

@SuppressLint("StateFlowValueCalledInComposition")
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    context: Context,
    viewModel: ParcelViewModel,
    navController: NavController,
    hasPermission: Boolean,
    onCallBack: () -> Unit,
    updateAllWidget: () -> Unit,
    isSeniorMode: Boolean,
    // 小米「通知类短信」权限疑似被拒（由 MainActivity 探测），用于权限检查卡片
    miuiNotifySmsMissing: Boolean = false,
    onGoNotifyPermission: () -> Unit = {},
) {
    var showBottomSheet by remember { mutableStateOf(false) }
    var showCompletedMode by remember { mutableStateOf(getShowCompletedMode(context)) }
    var codeTimeMode by remember { mutableStateOf(getCodeTimeMode(context)) }
    var showCompartment by remember { mutableStateOf(getShowCompartment(context)) }
    var isHorizontalLayout by remember { mutableStateOf(getHorizontalLayout(context)) }
    var isTimeSort by remember { mutableStateOf(getTimeSort(context)) }
    var preferLockerAddress by remember { mutableStateOf(getPreferLockerAddress(context)) }

    val selectedTimeFilterIndex by viewModel.timeFilterIndex.collectAsState()
    val failedData by viewModel.failedMessages.collectAsState()
    val successData by viewModel.successSmsData.collectAsState()
    val parcelsData by viewModel.parcelsData.collectAsState()
    // 总待取件数：各取件点未取件码数之和，与小部件/提醒一致
    val pendingCount = parcelsData.sumOf { it.num }

    // 从设置页返回时重新读取显示设置
    val backStackEntry by navController.currentBackStackEntryAsState()
    LaunchedEffect(backStackEntry) {
        if (backStackEntry?.destination?.route == "home") {
            showCompletedMode = getShowCompletedMode(context)
            codeTimeMode = getCodeTimeMode(context)
            showCompartment = getShowCompartment(context)
            isHorizontalLayout = getHorizontalLayout(context)
            isTimeSort = getTimeSort(context)
            preferLockerAddress = getPreferLockerAddress(context)
        }
    }

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        topBar = {
            HomeTopBar(
                context = context,
                navController = navController,
                isSeniorMode = isSeniorMode,
                currentFilterLabel = timeFilterOptions[selectedTimeFilterIndex],
                pendingCount = pendingCount,
                successCount = successData.size,
                failedCount = failedData.size,
                onFilterClick = { showBottomSheet = true },
                onSuccessCountClick = { navController.navigate("success_sms") },
                onFailedCountClick = { navController.navigate("fail_sms") },
                menuItems = HomeMenuUtil.displayItems(),
            )
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                // 「权限开启」检查卡片（TopAppBar 之下、列表之上）：全部开启或点「不再显示」后隐藏
                PermissionCheckCard(
                    context = context,
                    isSeniorMode = isSeniorMode,
                    miuiNotifySmsMissing = miuiNotifySmsMissing,
                    onGoMiuiNotifySms = onGoNotifyPermission
                )
                if (hasPermission) ParcelList(
                    context = context,
                    viewModel = viewModel,
                    navController = navController,
                    updateAllWidget = updateAllWidget,
                    showCompletedMode = showCompletedMode,
                    codeTimeMode = codeTimeMode,
                    showCompartment = showCompartment,
                    isHorizontalLayout = isHorizontalLayout,
                    preferLockerAddress = preferLockerAddress,
                    isSeniorMode = isSeniorMode,
                    isTimeSort = isTimeSort
                ) else
                    Column(
                        modifier = Modifier.fillMaxSize(),
                        verticalArrangement = Arrangement.Center,
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Button(onClick = { onCallBack() }) {
                            Text("获取短信权限")
                        }
                    }
            }
        }
        if (showBottomSheet) TimeFilterSheet(
            isSeniorMode = isSeniorMode,
            onOptionSelected = { index ->
                saveIndex(context, index)
                viewModel.setTimeFilterIndex(index)
                // 重新根据过滤时间读取短信
                (context as MainActivity).readAndParseSms()
            },
            onDismiss = { showBottomSheet = false }
        )
    }

}
