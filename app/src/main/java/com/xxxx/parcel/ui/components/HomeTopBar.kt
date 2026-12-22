package com.xxxx.parcel.ui.components

import android.content.Context
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonColors
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import com.xxxx.parcel.util.HomeMenuId
import com.xxxx.parcel.util.PermissionCheckUtil
import com.xxxx.parcel.util.openCainiaoIdentityEntry
import com.xxxx.parcel.util.openDouyinOrderList
import com.xxxx.parcel.util.openJdIdentityEntry
import com.xxxx.parcel.util.openJdOrderList
import com.xxxx.parcel.util.openPddIdentityEntry
import com.xxxx.parcel.util.openPddOrderList
import com.xxxx.parcel.util.openTaobaoIdentityEntry
import com.xxxx.parcel.util.openTaobaoOrderList
import com.xxxx.parcel.util.openXianyuOrderList

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeTopBar(
    context: Context,
    navController: NavController,
    isSeniorMode: Boolean,
    currentFilterLabel: String,
    pendingCount: Int,
    successCount: Int,
    failedCount: Int,
    onFilterClick: () -> Unit,
    onSuccessCountClick: () -> Unit,
    onFailedCountClick: () -> Unit,
    menuItems: List<HomeMenuId>,
) {
    TopAppBar(
        title = { },
        navigationIcon = {
            TextButton(
                onClick = onFilterClick,

            ) {
                // 时间筛选与总待取件数放一起；长辈模式空间有限，不显示数量
                Text(
                    text = if (!isSeniorMode && pendingCount > 0) "$currentFilterLabel · ${pendingCount}件待取" else currentFilterLabel,
                    style = if (isSeniorMode) MaterialTheme.typography.headlineSmall else MaterialTheme.typography.bodyLarge
                )
            }
        },
        actions = {

            Button(
                contentPadding = PaddingValues(2.dp),
                colors = ButtonColors(
                    containerColor = Color(0xFF25AF22),
                    contentColor = Color.White,
                    disabledContentColor = Color.DarkGray,
                    disabledContainerColor = Color.LightGray
                ),
                onClick = onSuccessCountClick,
            ) {
                Text(
                    text = successCount.toString(),
                    fontWeight = FontWeight.Bold,
                    style = if (isSeniorMode) MaterialTheme.typography.headlineSmall else MaterialTheme.typography.bodyLarge
                )
            }
            Spacer(Modifier.width(16.dp))
            Button(
                contentPadding = PaddingValues(2.dp),
                colors = ButtonColors(
                    containerColor = Color(0xFFAB1A65),
                    contentColor = Color.White,
                    disabledContentColor = Color.DarkGray,
                    disabledContainerColor = Color.LightGray
                ),
                onClick = onFailedCountClick,
            ) {
                Text(
                    text = failedCount.toString(),
                    color = Color.White,
                    style = if (isSeniorMode) MaterialTheme.typography.headlineSmall else MaterialTheme.typography.bodyLarge
                )
            }

            Spacer(Modifier.width(8.dp))
            // 顶栏菜单：条目与顺序由用户在「设置 → 首页菜单编辑」中配置，默认含设置 / 添加取件码 / 通知监听 / 身份码 / 关于
            var showMenu by remember { mutableStateOf(false) }
            Box {
                IconButton(onClick = { showMenu = true }) {
                    Icon(
                        imageVector = Icons.Filled.MoreVert,
                        contentDescription = "菜单",
                        modifier = Modifier.size(if (isSeniorMode) 48.dp else 24.dp)
                    )
                }
                DropdownMenu(
                    modifier = if (isSeniorMode) Modifier.fillMaxWidth() else Modifier,
                    expanded = showMenu,
                    onDismissRequest = { showMenu = false }) {
                    menuItems.forEach { item ->
                        DropdownMenuItem(
                            text = {
                                Text(
                                    item.label,
                                    style = if (isSeniorMode) MaterialTheme.typography.headlineSmall else MaterialTheme.typography.bodyLarge
                                )
                            },
                            onClick = {
                                showMenu = false
                                when (item) {
                                    HomeMenuId.ADD_SMS -> navController.navigate("add_custom_sms/ ")
                                    HomeMenuId.TAOBAO -> openTaobaoIdentityEntry(context)
                                    HomeMenuId.PDD -> openPddIdentityEntry(context)
                                    HomeMenuId.JD -> openJdIdentityEntry(context)
                                    HomeMenuId.CAINIAO -> openCainiaoIdentityEntry(context)
                                    HomeMenuId.NOTIFICATION -> navController.navigate("use_notification")
                                    HomeMenuId.REMINDER -> navController.navigate("reminder")
                                    HomeMenuId.SETTINGS -> navController.navigate("settings")
                                    HomeMenuId.ABOUT -> navController.navigate("about")
                                    HomeMenuId.ADDRESS_GROUP -> navController.navigate("address_group")
                                    HomeMenuId.RULES -> navController.navigate("rules")
                                    HomeMenuId.LOGS -> navController.navigate("logs")
                                    HomeMenuId.PERMISSION_CARD -> PermissionCheckUtil.reset(context)
                                    HomeMenuId.MENU_EDITOR -> navController.navigate("menu_editor")
                                    HomeMenuId.SHARE_ALL -> navController.navigate("share_all")
                                    HomeMenuId.TAOBAO_ORDERS -> openTaobaoOrderList(context)
                                    HomeMenuId.JD_ORDERS -> openJdOrderList(context)
                                    HomeMenuId.PDD_ORDERS -> openPddOrderList(context)
                                    HomeMenuId.DOUYIN_ORDERS -> openDouyinOrderList(context)
                                    HomeMenuId.XIANYU_ORDERS -> openXianyuOrderList(context)
                                }
                            }
                        )
                    }
                }
            }

        }
    )
}
