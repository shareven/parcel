package com.xxxx.parcel.ui.components

import android.annotation.SuppressLint
import android.content.Context
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material3.Card
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import com.xxxx.parcel.model.ParcelData
import com.xxxx.parcel.model.SmsData
import com.xxxx.parcel.util.CODE_TIME_HIDDEN
import com.xxxx.parcel.util.CODE_TIME_STAY
import com.xxxx.parcel.util.SHOW_COMPLETED_ALWAYS
import com.xxxx.parcel.util.SHOW_COMPLETED_HIDE
import com.xxxx.parcel.util.addCompletedIds
import com.xxxx.parcel.util.completedKey
import com.xxxx.parcel.util.formatPickupCode
import com.xxxx.parcel.util.formatStayDuration
import com.xxxx.parcel.util.isCompletedHidden
import com.xxxx.parcel.util.isCustomSms
import com.xxxx.parcel.util.removeCompletedId
import com.xxxx.parcel.ui.theme.CustomCodeDark
import com.xxxx.parcel.ui.theme.CustomCodeDoneDark
import com.xxxx.parcel.ui.theme.CustomCodeDoneLight
import com.xxxx.parcel.ui.theme.CustomCodeLight
import com.xxxx.parcel.viewmodel.ParcelViewModel
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@SuppressLint("MutableCollectionMutableState")
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun AddressCard(
    context: Context,
    viewModel: ParcelViewModel,
    navController: NavController,
    updateAllWidget: () -> Unit,
    showCompletedMode: Int,
    codeTimeMode: Int,
    showCompartment: Boolean = true,
    completedAt: Map<String, Long> = emptyMap(),
    nowMillis: Long = 0L,
    parcelData: ParcelData,
    expandedStates: androidx.compose.runtime.MutableState<MutableMap<String, Boolean>>,
    isExpanded: Boolean,
    preferLockerAddress: Boolean,
    isSeniorMode: Boolean,
    isTimeSort: Boolean = false,
    codeNotes: Map<String, String> = emptyMap(),
    onLongPressCode: (SmsData) -> Unit = {},
) {
    // 已取件码是否按模式隐藏（不显示 / 到期自动隐藏）
    fun isHidden(smsData: SmsData): Boolean =
        smsData.isCompleted && isCompletedHidden(showCompletedMode, completedAt[completedKey(smsData.sms)], nowMillis)
    // 全部已取（始终显示模式），或全部已取且均已到期隐藏（自动隐藏模式）时，卡片折叠
    val allDone = parcelData.smsDataList.all { it.isCompleted }
    val collapseAll = allDone && (showCompletedMode == SHOW_COMPLETED_ALWAYS || parcelData.smsDataList.all { isHidden(it) })
    // 自定义短信的取件码用独立颜色显示，区别于系统短信取件码；已取件时用偏紫的灰色，区别于系统短信的纯灰色
    val isDarkTheme = isSystemInDarkTheme()
    val customCodeColor = if (isDarkTheme) CustomCodeDark else CustomCodeLight
    val customCodeDoneColor = if (isDarkTheme) CustomCodeDoneDark else CustomCodeDoneLight
    // 时间排序：取件码按短信时间倒序；默认排序：有柜号的靠前、柜号升序、再按取件码
    val displaySmsDataList = if (isTimeSort) {
        parcelData.smsDataList.sortedByDescending { it.sms.timestamp }
    } else {
        parcelData.smsDataList
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .wrapContentHeight()
            .padding(horizontal = 0.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 8.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.weight(1f)
            ) {
                IconButton(
                    modifier = Modifier.size(if (isSeniorMode) 48.dp else 32.dp),
                    onClick = {
                        navController.navigate("add_custom_sms/${parcelData.address}")
                    }
                ) {
                    Icon(
                        imageVector = Icons.Filled.Add,
                        contentDescription = "添加自定义取件码",
                        tint = MaterialTheme.colorScheme.primary
                    )
                }

                Spacer(modifier = Modifier.width(8.dp))

                Text(
                    text = "${parcelData.address}（${parcelData.num}）",
                    style = MaterialTheme.typography.bodyLarge,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .weight(1f)
                        .clickable {
                            expandedStates.value = expandedStates.value.toMutableMap().apply {
                                put(parcelData.address, !isExpanded)
                            }
                        }
                )
            }

            IconButton(
                modifier = Modifier.size(if (isSeniorMode) 48.dp else 36.dp),
                onClick = {
                    if (parcelData.num > 0) {
                        val smsList = parcelData.smsDataList
                            .filterNot { it.isCompleted }
                            .map { it.sms }
                        addCompletedIds(context, viewModel, smsList)
                        updateAllWidget()
                    }
                },
                enabled = parcelData.num > 0
            ) {
                Icon(
                    imageVector = Icons.Outlined.CheckCircle,
                    contentDescription = "标记取件",
                    tint = if (parcelData.num > 0) MaterialTheme.colorScheme.primary
                    else MaterialTheme.colorScheme.outline
                )
            }
        }

        androidx.compose.animation.AnimatedVisibility(
            visible = if (showCompletedMode == SHOW_COMPLETED_HIDE) !collapseAll
                      else (isExpanded || !collapseAll),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column {
                Spacer(modifier = Modifier.height(8.dp))
                Card(
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        displaySmsDataList.forEach { smsData ->
                            if (!(smsData.isCompleted && ((!isExpanded) || isHidden(smsData)))) {

                                Box(modifier = Modifier.padding(vertical = 6.dp)) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = formatPickupCode(smsData.code),
                                            textDecoration = if (smsData.isCompleted) TextDecoration.LineThrough else TextDecoration.None,
                                            color = when {
                                                smsData.isCompleted ->
                                                    if (isCustomSms(smsData.sms)) customCodeDoneColor else MaterialTheme.colorScheme.onSecondary
                                                isCustomSms(smsData.sms) -> customCodeColor
                                                else -> MaterialTheme.colorScheme.primary
                                            },
                                            style = if (isSeniorMode) MaterialTheme.typography.headlineMedium.copy(
                                                fontWeight = FontWeight.Bold
                                            ) else MaterialTheme.typography.titleLarge.copy(
                                                fontWeight = FontWeight.Bold
                                            ),
                                            modifier = Modifier
                                                .weight(1f)
                                                .combinedClickable(
                                                    onClick = {
                                                        if (smsData.isCompleted) {
                                                            removeCompletedId(
                                                                context,
                                                                viewModel,
                                                                smsData.sms
                                                            )
                                                        } else {
                                                            addCompletedIds(
                                                                context,
                                                                viewModel,
                                                                listOf(smsData.sms)
                                                            )
                                                        }
                                                        updateAllWidget()
                                                    },
                                                    onLongClick = { onLongPressCode(smsData) }
                                                )
                                                .padding(0.dp)
                                        )
                                        Column(
                                            horizontalAlignment = Alignment.CenterHorizontally
                                        ) {
                                            if (!preferLockerAddress && smsData.lockerNumber.isNotEmpty()) {
                                                Text(
                                                    text = if (showCompartment && smsData.compartmentNumber.isNotEmpty())
                                                        "${smsData.lockerNumber}号柜 ${smsData.compartmentNumber}格口"
                                                    else "${smsData.lockerNumber}号柜",
                                                    style = if (isSeniorMode) MaterialTheme.typography.bodyLarge.copy(
                                                        fontWeight = FontWeight.Bold
                                                    ) else MaterialTheme.typography.bodySmall.copy(
                                                        fontWeight = FontWeight.Bold
                                                    ),
                                                    color = if (smsData.isCompleted) MaterialTheme.colorScheme.onSecondary else MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                            } else if (showCompartment && smsData.compartmentNumber.isNotEmpty()) {
                                                Text(
                                                    text = "${smsData.compartmentNumber}格口",
                                                    style = if (isSeniorMode) MaterialTheme.typography.bodyLarge.copy(
                                                        fontWeight = FontWeight.Bold
                                                    ) else MaterialTheme.typography.bodySmall.copy(
                                                        fontWeight = FontWeight.Bold
                                                    ),
                                                    color = if (smsData.isCompleted) MaterialTheme.colorScheme.onSecondary else MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                            }
                                            val codeNote = codeNotes[smsData.id] ?: ""
                                            if (codeNote.isNotEmpty()) {
                                                Text(
                                                    text = codeNote,
                                                    style = if (isSeniorMode) MaterialTheme.typography.bodyMedium else MaterialTheme.typography.bodySmall,
                                                    color = MaterialTheme.colorScheme.tertiary,
                                                    textAlign = TextAlign.Center,
                                                    maxLines = 2,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                            }
                                            if (codeTimeMode != CODE_TIME_HIDDEN) {
                                                // 滞留时长随时间变化，每分钟刷新一次
                                                var now by remember { mutableStateOf(System.currentTimeMillis()) }
                                                LaunchedEffect(codeTimeMode) {
                                                    while (codeTimeMode == CODE_TIME_STAY) {
                                                        delay(60_000L)
                                                        now = System.currentTimeMillis()
                                                    }
                                                }
                                                val timeText = if (codeTimeMode == CODE_TIME_STAY) {
                                                    formatStayDuration(now - smsData.sms.timestamp)
                                                } else {
                                                    val sdf = remember(isSeniorMode) {
                                                        SimpleDateFormat(
                                                            if (isSeniorMode) "MM-dd" else "yyyy-MM-dd HH:mm",
                                                            Locale.getDefault()
                                                        )
                                                    }
                                                    sdf.format(Date(smsData.sms.timestamp))
                                                }
                                                Text(
                                                    text = timeText,
                                                    style = if (isSeniorMode) MaterialTheme.typography.bodyLarge else MaterialTheme.typography.bodySmall,
                                                    color = MaterialTheme.colorScheme.onSecondary
                                                )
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
        Spacer(modifier = Modifier.height(8.dp))
    }
}
