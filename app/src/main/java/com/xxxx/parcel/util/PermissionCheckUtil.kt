package com.xxxx.parcel.util

import android.app.AppOpsManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Process
import android.os.PowerManager
import android.provider.Settings

// 首页「权限开启」检查卡片：各项后台保活/短信权限的检测与跳转。
// 自启动、后台运行、锁定任务等 OEM 私有开关无法可靠检测，点击「去开启」后记录为已处理
object PermissionCheckUtil {
    private fun prefs(context: Context) =
        context.getSharedPreferences("parcel_prefs", Context.MODE_PRIVATE)

    // 用户点了「不再显示」
    fun isDismissed(context: Context): Boolean =
        prefs(context).getBoolean("perm_check_dismissed", false)

    fun setDismissed(context: Context) {
        prefs(context).edit().putBoolean("perm_check_dismissed", true).apply()
    }

    // 不可检测项中已点击过「去开启」的项
    fun getHandled(context: Context): Set<String> =
        prefs(context).getStringSet("perm_check_handled", emptySet()) ?: emptySet()

    fun addHandled(context: Context, key: String) {
        prefs(context).edit().putStringSet("perm_check_handled", getHandled(context) + key).apply()
    }

    // 恢复显示卡片（设置页入口）
    fun reset(context: Context) {
        prefs(context).edit()
            .remove("perm_check_dismissed")
            .remove("perm_check_handled")
            .apply()
    }

    fun isIgnoringBatteryOptimizations(context: Context): Boolean = try {
        (context.getSystemService(Context.POWER_SERVICE) as PowerManager)
            .isIgnoringBatteryOptimizations(context.packageName)
    } catch (_: Exception) {
        false
    }

    // 小米自启动：AppOps OP_AUTO_START(10008)。整型重载为隐藏 API，需反射调用；非小米或失败视为未知
    fun isMiuiAutoStartAllowed(context: Context): Boolean {
        if (!PermissionUtil.isMIUI()) return false
        return try {
            val ops = context.getSystemService(Context.APP_OPS_SERVICE) as AppOpsManager
            val method = AppOpsManager::class.java.getMethod(
                "checkOpNoThrow",
                Int::class.javaPrimitiveType, Int::class.javaPrimitiveType, String::class.java
            )
            (method.invoke(ops, 10008, Process.myUid(), context.packageName) as? Int) ==
                AppOpsManager.MODE_ALLOWED
        } catch (_: Exception) {
            false
        }
    }

    private fun appDetailsIntent(context: Context): Intent =
        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}"))

    private fun componentIntent(pkg: String, cls: String): Intent =
        Intent().setComponent(ComponentName(pkg, cls))

    // 依次尝试各品牌私有页面，都打不开则退到应用详情页；日志记录实际打开的页面，便于核对各品牌路径
    private fun startFirstAvailable(context: Context, candidates: List<Intent>, logTag: String): Boolean {
        for (intent in candidates) {
            try {
                context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                val target = intent.component?.let { "${it.packageName}/${it.className}" } ?: intent.action
                addLog(context, "$logTag：已打开 $target")
                return true
            } catch (_: Exception) {
            }
        }
        return false
    }

    fun openAppDetails(context: Context) {
        try {
            context.startActivity(appDetailsIntent(context).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (_: Exception) {
        }
    }

    // 品牌分组：决定「后台运行」页面的候选顺序与提示文案
    enum class Rom { OPLUS, XIAOMI, HUAWEI, HONOR, VIVO, SAMSUNG, MEIZU, OTHER }

    fun rom(): Rom {
        val s = (Build.BRAND + " " + Build.MANUFACTURER).lowercase()
        return when {
            listOf("oppo", "oneplus", "realme").any { it in s } -> Rom.OPLUS
            listOf("xiaomi", "redmi", "poco").any { it in s } -> Rom.XIAOMI
            "huawei" in s -> Rom.HUAWEI
            "honor" in s -> Rom.HONOR
            listOf("vivo", "iqoo").any { it in s } -> Rom.VIVO
            "samsung" in s -> Rom.SAMSUNG
            "meizu" in s -> Rom.MEIZU
            else -> Rom.OTHER
        }
    }

    // 各品牌「自启动」位置差异大且私有页面常打不开，统一引导到系统设置里搜索
    fun autoStartDesc(): String = "设置 → 搜索「自启动」，打开 Parcel 取件码 的开关"

    fun backgroundDesc(rom: Rom = rom()): String = when (rom) {
        Rom.OPLUS -> "设置 → 应用 → 应用管理 → Parcel 取件码 → 耗电管理 → 允许后台运行、允许前台活动"
        Rom.XIAOMI -> "设置 → 应用设置 → 应用管理 → Parcel 取件码 → 省电策略 → 无限制"
        Rom.HUAWEI, Rom.HONOR -> "设置 → 应用 → 应用启动管理 → Parcel 取件码 → 勾选「后台活动」"
        Rom.VIVO -> "设置 → 电池 → 后台耗电管理 → 允许 Parcel 取件码「高后台耗电」"
        Rom.SAMSUNG -> "设置 → 电池 → 后台使用限制 → 把 Parcel 取件码加入「永不休眠的应用」"
        Rom.MEIZU -> "手机管家 → 权限管理 → Parcel 取件码 → 后台管理 → 允许后台运行"
        Rom.OTHER -> "设置 → 应用 → Parcel 取件码 → 电池 → 允许后台运行"
    }

    // 各品牌「后台运行 / 耗电管理」页，仅作为应用信息页打不开时的退路
    private fun backgroundCandidates(rom: Rom, pkg: String, label: String): List<Intent> = when (rom) {
        Rom.OPLUS -> listOf(
            componentIntent("com.oplus.safecenter", "com.oplus.safecenter.permission.bgstartapp.BgStartAppListActivity"),
            componentIntent("com.coloros.safecenter", "com.coloros.safecenter.permission.bgstartapp.BgStartAppListActivity"),
            componentIntent("com.oneplus.security", "com.oneplus.security.chainlaunch.view.ChainLaunchAppListActivity"),
        )
        Rom.XIAOMI -> listOf(
            // 省电策略页（无限制 / 智能限制 / 后台限制）
            componentIntent("com.miui.powerkeeper", "com.miui.powerkeeper.ui.HiddenAppsConfigActivity")
                .putExtra("package_name", pkg)
                .putExtra("package_label", label),
        )
        Rom.HUAWEI -> listOf(
            componentIntent("com.huawei.systemmanager", "com.huawei.systemmanager.appcontrol.activity.StartupAppControlActivity"),
            componentIntent("com.huawei.systemmanager", "com.huawei.systemmanager.optimize.process.ProtectActivity"),
        )
        Rom.HONOR -> listOf(
            componentIntent("com.hihonor.systemmanager", "com.hihonor.systemmanager.appcontrol.activity.StartupAppControlActivity"),
            componentIntent("com.hihonor.systemmanager", "com.hihonor.systemmanager.optimize.process.ProtectActivity"),
        )
        Rom.VIVO -> listOf(
            componentIntent("com.vivo.abe", "com.vivo.applicationbehallengine.ui.ExcessivePowerManagerActivity"),
            componentIntent("com.iqoo.secure", "com.iqoo.secure.ui.phoneoptimize.BgStartUpManager"),
        )
        else -> emptyList()
    }

    fun openAutoStartSettings(context: Context) {
        // 统一跳到系统设置首页，由用户搜索「自启动」
        val candidates = listOf(Intent(Settings.ACTION_SETTINGS)) + appDetailsIntent(context)
        startFirstAvailable(context, candidates, "打开自启动设置")
    }

    fun openBatterySettings(context: Context) {
        val direct = Intent(
            Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
            Uri.parse("package:${context.packageName}")
        )
        val list = Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
        if (!startFirstAvailable(context, listOf(direct, list), "打开电池优化设置")) openAppDetails(context)
    }

    // 直接按包名打开本应用的「应用信息」页（其中含耗电 / 后台入口），打不开再退到品牌私有页与所有应用列表
    fun openBackgroundSettings(context: Context) {
        val label = context.applicationInfo.loadLabel(context.packageManager).toString()
        val candidates = listOf(appDetailsIntent(context)) +
            backgroundCandidates(rom(), context.packageName, label) +
            Intent(Settings.ACTION_APPLICATION_SETTINGS)
        startFirstAvailable(context, candidates, "打开后台运行设置")
    }
}
