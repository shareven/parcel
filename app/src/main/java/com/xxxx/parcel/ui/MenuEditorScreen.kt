package com.xxxx.parcel.ui

import android.content.Context
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material3.Card
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.navigation.NavController
import com.xxxx.parcel.util.HomeMenuId
import com.xxxx.parcel.util.HomeMenuUtil
import kotlin.math.roundToInt

// 首页菜单编辑：勾选要显示在首页右上角菜单的条目，长按 ≡ 上下拖动调整顺序，改动即时保存
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MenuEditorScreen(
    context: Context,
    navController: NavController,
    isSeniorMode: Boolean
) {
    var enabled by remember { mutableStateOf(HomeMenuUtil.current) }

    // 保存并同步到首页菜单
    fun persist(list: List<HomeMenuId>) {
        enabled = list
        HomeMenuUtil.save(context, list)
    }

    // 显示中的条目按顺序排在前面，未显示的排在后面
    val ordered = enabled + HomeMenuId.values().filter { it !in enabled }

    // 拖动排序状态：正在拖的条目与其纵向偏移；行高固定以便计算换位
    var draggingItem by remember { mutableStateOf<HomeMenuId?>(null) }
    var dragOffset by remember { mutableFloatStateOf(0f) }
    val rowHeight = if (isSeniorMode) 72.dp else 56.dp
    val rowHeightPx = with(LocalDensity.current) { rowHeight.toPx() }
    val haptics = LocalHapticFeedback.current

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        "首页菜单编辑",
                        style = if (isSeniorMode) MaterialTheme.typography.headlineSmall
                        else MaterialTheme.typography.titleLarge
                    )
                },
                navigationIcon = {
                    IconButton(onClick = { navController.navigateUp() }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
                    }
                },
                actions = {
                    TextButton(onClick = { persist(HomeMenuUtil.DEFAULT) }) { Text("恢复默认") }
                }
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(bottom = 24.dp)
        ) {
            Text(
                text = "勾选的条目会显示在首页右上角的菜单中，长按右侧 ≡ 上下拖动可调整顺序，改动立即生效。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
            )
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
            ) {
                Column(modifier = Modifier.padding(vertical = 4.dp)) {
                    ordered.forEach { item ->
                        // 以条目为 key：换位后拖动手柄的 gesture 跟随条目本身，不会因位置变化而中断
                        key(item) {
                            // 未勾选的条目 indexOf 为 -1，不显示拖动手柄
                            val shownIndex = enabled.indexOf(item)
                            val isDragging = draggingItem == item
                            // 「设置」固定显示且不可取消，否则隐藏后再也进不了这个编辑页
                            val locked = item == HomeMenuId.SETTINGS
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(rowHeight)
                                    .zIndex(if (isDragging) 1f else 0f)
                                    .graphicsLayer { translationY = if (isDragging) dragOffset else 0f }
                                    .padding(start = 16.dp, end = 4.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Checkbox(
                                    checked = shownIndex >= 0,
                                    enabled = !locked,
                                    onCheckedChange = { on ->
                                        persist(if (on) enabled + item else enabled - item)
                                    }
                                )
                                Text(
                                    text = item.label,
                                    style = if (isSeniorMode) MaterialTheme.typography.titleLarge
                                    else MaterialTheme.typography.bodyLarge,
                                    modifier = Modifier.weight(1f)
                                )
                                if (shownIndex >= 0) {
                                    IconButton(
                                        modifier = Modifier.pointerInput(item) {
                                            detectDragGesturesAfterLongPress(
                                                onDragStart = {
                                                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                                    draggingItem = item
                                                    dragOffset = 0f
                                                },
                                                onDrag = { change, dragAmount ->
                                                    change.consume()
                                                    dragOffset += dragAmount.y
                                                    val from = enabled.indexOf(item)
                                                    // 越过半行即换位
                                                    val to = (from + (dragOffset / rowHeightPx).roundToInt())
                                                        .coerceIn(0, enabled.lastIndex)
                                                    if (to != from) {
                                                        persist(
                                                            enabled.toMutableList()
                                                                .apply { add(to, removeAt(from)) }
                                                        )
                                                        // 行的布局位置已随换位移动，扣掉相应偏移让条目保持在手指下
                                                        dragOffset -= (to - from) * rowHeightPx
                                                    }
                                                },
                                                onDragEnd = {
                                                    draggingItem = null
                                                    dragOffset = 0f
                                                },
                                                onDragCancel = {
                                                    draggingItem = null
                                                    dragOffset = 0f
                                                }
                                            )
                                        },
                                        onClick = {}
                                    ) {
                                        Icon(Icons.Filled.Menu, contentDescription = "拖动排序")
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
