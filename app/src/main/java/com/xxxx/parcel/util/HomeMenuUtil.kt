package com.xxxx.parcel.util

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

// 首页右上角菜单的可选条目。name 持久化到偏好中，改名只改 label 即可，不影响用户已保存的配置
enum class HomeMenuId(val label: String) {
    ADD_SMS("添加取件码"),
    TAOBAO("淘宝身份码"),
    PDD("拼多多身份码"),
    JD("京东身份码"),
    CAINIAO("菜鸟身份码"),
    NOTIFICATION("第三方 APP 通知监听"),
    REMINDER("每日提醒"),
    SETTINGS("设置"),
    ABOUT("关于与分享"),
    ADDRESS_GROUP("地址归类"),
    RULES("规则列表"),
    LOGS("运行日志"),
    PERMISSION_CARD("权限检查卡片"),
    MENU_EDITOR("首页菜单编辑"),
    SHARE_ALL("分享所有待取包裹"),
    TAOBAO_ORDERS("淘宝订单页"),
    JD_ORDERS("京东订单页"),
    PDD_ORDERS("拼多多订单页"),
    DOUYIN_ORDERS("抖音订单页"),
    XIANYU_ORDERS("闲鱼订单页"),
}

// 首页菜单配置：用户在「首页菜单编辑」页选择显示哪些条目及顺序
object HomeMenuUtil {
    // 首页默认菜单顺序
    val DEFAULT: List<HomeMenuId> = listOf(
        HomeMenuId.ADD_SMS,
        HomeMenuId.SHARE_ALL,
        HomeMenuId.TAOBAO,
        HomeMenuId.PDD,
        HomeMenuId.NOTIFICATION,
        HomeMenuId.REMINDER,
        HomeMenuId.SETTINGS,
        HomeMenuId.ABOUT
    )
    private const val KEY = "home_menu"

    // 全局可观察状态：编辑页保存后首页菜单立即刷新
    var current: List<HomeMenuId> by mutableStateOf(emptyList())
        private set

    // 首页进入时调用；从未保存过则使用默认顺序，保存过则严格按用户配置（允许为空）
    fun load(context: Context) {
        val saved = runCatching {
            context.getSharedPreferences("parcel_prefs", Context.MODE_PRIVATE)
                .getString(KEY, null)
        }.getOrNull()
        current = if (saved == null) {
            DEFAULT
        } else {
            // 旧版本可能保存过不含「设置」的配置，读取时也要补上
            withSettings(
                saved.split(',')
                    .mapNotNull { s -> HomeMenuId.values().firstOrNull { it.name == s.trim() } }
            )
        }
    }

    fun save(context: Context, list: List<HomeMenuId>) {
        val safe = withSettings(list)
        runCatching {
            context.getSharedPreferences("parcel_prefs", Context.MODE_PRIVATE).edit()
                .putString(KEY, safe.joinToString(",") { it.name }).apply()
        }
        current = safe
    }

    // 「设置」必须保留在菜单中，否则用户隐藏后再也进不了编辑页，只能重置应用
    private fun withSettings(list: List<HomeMenuId>): List<HomeMenuId> =
        if (HomeMenuId.SETTINGS in list) list else list + HomeMenuId.SETTINGS

    // 首页实际显示的菜单：启动时尚未读取则按默认顺序显示
    fun displayItems(): List<HomeMenuId> = current.ifEmpty { DEFAULT }
}
