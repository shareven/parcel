package com.xxxx.parcel.util

import android.content.Context
import android.content.SharedPreferences
import android.util.Log
import com.xxxx.parcel.model.SmsModel
import com.xxxx.parcel.viewmodel.ParcelViewModel
import com.xxxx.parcel.util.SmsParser
import com.xxxx.parcel.util.isSameDay
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.decodeFromString

fun loadCustomRulesToParser(context: Context, parser: SmsParser) {
    getCustomList(context, "address").forEach { if (it.isNotBlank()) parser.addCustomAddressPattern(it) }
    getCustomList(context, "code").forEach { if (it.isNotBlank()) parser.addCustomCodePattern(it) }
    getCustomList(context, "codeKeyword").forEach { if (it.isNotBlank()) parser.addCustomCodeKeyword(it) }
    getCustomList(context, "ignoreKeywords").forEach { if (it.isNotBlank()) parser.addIgnoreKeyword(it) }
    parser.preferLockerAddress = getPreferLockerAddress(context)
}


// 保存时间index
fun saveIndex(context: Context, index: Int) {
    val sharedPreferences: SharedPreferences =
        context.getSharedPreferences("MyPrefs", Context.MODE_PRIVATE)
    val editor = sharedPreferences.edit()
    editor.putInt("timeFilterIndex", index)
    editor.apply()
}

// 从 SharedPreferences 读取时间index
fun getIndex(context: Context): Int {
    val sharedPreferences: SharedPreferences =
        context.getSharedPreferences("MyPrefs", Context.MODE_PRIVATE)
    return sharedPreferences.getInt("timeFilterIndex", 3)
}

// 保存字符串列表到 SharedPreferences
fun saveCustomList(context: Context, key: String, stringSet: Set<String>) {
    val sharedPreferences: SharedPreferences =
        context.getSharedPreferences("MyPrefs", Context.MODE_PRIVATE)
    val editor = sharedPreferences.edit()
    editor.putStringSet(key, stringSet)
    editor.apply()
}

// 从 SharedPreferences 读取字符串列表
fun getCustomList(context: Context, key: String): MutableSet<String> {
    val sharedPreferences: SharedPreferences =
        context.getSharedPreferences("MyPrefs", Context.MODE_PRIVATE)
    return sharedPreferences.getStringSet(key, mutableSetOf())?.toMutableSet() ?: mutableSetOf()
}

// 添加单个字符串到存储的字符串列表
fun addCustomList(context: Context, key: String, newString: String) {
    // 读取已有的字符串集合
    val existingSet = getCustomList(context, key)
    // 添加新的字符串
    existingSet.add(newString)
    // 保存更新后的集合
    saveCustomList(context, key, existingSet)
}

fun removeCompletedId(context: Context, viewModel: ParcelViewModel, sms: SmsModel) {
    val key = "${sms.id}_${sms.timestamp}"
    val completedIds = getCustomList(context, "completedIds")
    completedIds.remove(key)
    completedIds.remove(sms.id)
    saveCustomList(context, "completedIds", completedIds)
    removeCompletedAt(context, key, sms.id)
    viewModel.removeCompletedId(key)
    viewModel.removeCompletedId(sms.id)
    // 取消勾选后待取件数变化，若未取件提醒正在显示则同步更新
    ReminderUtil.refreshAsync(context)
}

fun addCompletedIds(context: Context, viewModel: ParcelViewModel, smsList: List<SmsModel>) {
    val completedIds = getCustomList(context, "completedIds")
    val newKeys = smsList.map { "${it.id}_${it.timestamp}" }
    completedIds.addAll(newKeys)
    saveCustomList(context, "completedIds", completedIds)
    // 记录完成时刻，供「N 分钟后自动隐藏」判断
    recordCompletedAt(context, newKeys)
    viewModel.addCompletedIds(newKeys)
    // 标记已取件后同步未取件提醒：全部取完则收起（含状态栏实时动态胶囊），否则更新数量
    ReminderUtil.refreshAsync(context)
}

fun getAllSaveData(context: Context, viewModel: ParcelViewModel) {
        val listAddr = getCustomList(context, "address").toMutableList()
        val listCode = getCustomList(context, "code").toMutableList()
        val listCodeKeyword = getCustomList(context, "codeKeyword").toMutableList()
        val completedIds = getCustomList(context, "completedIds").toMutableList()
        val ignoreKeywords = getCustomList(context, "ignoreKeywords").toMutableList()
        val timeFilterIndex = getIndex(context)
        val preferLockerAddress = getPreferLockerAddress(context)

        listAddr.forEach {
            viewModel.addCustomAddressPattern(it)
        }
        listCode.forEach {
            viewModel.addCustomCodePattern(it)
        }
        listCodeKeyword.forEach {
            viewModel.addCustomCodeKeyword(it)
        }
    ignoreKeywords.forEach {
        viewModel.addIgnoreKeyword(it)
    }
    viewModel.setTimeFilterIndex(timeFilterIndex)
    viewModel.setAllCompletedIds(completedIds)
    viewModel.setPreferLockerAddress(preferLockerAddress)
}

fun getPreferLockerAddress(context: Context): Boolean {
    return try {
        val prefs = context.getSharedPreferences("parcel_prefs", Context.MODE_PRIVATE)
        prefs.getBoolean("prefer_locker_address", true)
    } catch (_: Exception) {
        true
    }
}

fun savePreferLockerAddress(context: Context, prefer: Boolean) {
    try {
        val prefs = context.getSharedPreferences("parcel_prefs", Context.MODE_PRIVATE)
        prefs.edit().putBoolean("prefer_locker_address", prefer).apply()
    } catch (_: Exception) {
    }
}

// ===== 首页显示设置（parcel_prefs） =====
// 已取件取件码的显示：0 始终显示 / 1 不显示 / 2 10 分钟后自动隐藏 / 3 1 小时后自动隐藏
const val SHOW_COMPLETED_ALWAYS = 0
const val SHOW_COMPLETED_HIDE = 1
const val SHOW_COMPLETED_HIDE_10MIN = 2
const val SHOW_COMPLETED_HIDE_1H = 3

fun saveShowCompletedMode(context: Context, mode: Int) {
    try {
        val prefs = context.getSharedPreferences("parcel_prefs", Context.MODE_PRIVATE)
        prefs.edit()
            .putInt("show_completed_mode", mode)
            // 兼容旧版布尔开关
            .putBoolean("show_completed_codes", mode == SHOW_COMPLETED_ALWAYS)
            .apply()
    } catch (_: Exception) {
    }
}

// 兼容旧版布尔开关 show_completed_codes：未写过四态值时按旧值推导
fun getShowCompletedMode(context: Context): Int {
    return try {
        val prefs = context.getSharedPreferences("parcel_prefs", Context.MODE_PRIVATE)
        if (prefs.contains("show_completed_mode")) prefs.getInt("show_completed_mode", SHOW_COMPLETED_ALWAYS)
        else if (prefs.getBoolean("show_completed_codes", true)) SHOW_COMPLETED_ALWAYS
        else SHOW_COMPLETED_HIDE
    } catch (_: Exception) {
        SHOW_COMPLETED_ALWAYS
    }
}

// 已取件记录的完成时刻：key（同 completedIds）→ 毫秒，用于「N 分钟后自动隐藏」
private const val COMPLETED_AT_KEY = "completedAt"

// 已取件列表的 key：与 addCompletedIds 中一致
fun completedKey(sms: SmsModel): String = "${sms.id}_${sms.timestamp}"

fun getCompletedAtMap(context: Context): Map<String, Long> =
    getCustomList(context, COMPLETED_AT_KEY).mapNotNull { entry ->
        val key = entry.substringBefore('=')
        val time = entry.substringAfter('=', "").toLongOrNull()
        if (key.isEmpty() || time == null) null else key to time
    }.toMap()

fun recordCompletedAt(context: Context, keys: List<String>) {
    try {
        val set = getCustomList(context, COMPLETED_AT_KEY)
        val now = System.currentTimeMillis()
        // 已有记录（之前标记过）不覆盖，保持首次完成时刻
        keys.forEach { key -> if (set.none { it.startsWith("$key=") }) set.add("$key=$now") }
        saveCustomList(context, COMPLETED_AT_KEY, set)
    } catch (_: Exception) {
    }
}

fun removeCompletedAt(context: Context, vararg keys: String) {
    try {
        val set = getCustomList(context, COMPLETED_AT_KEY)
        keys.forEach { key -> set.removeAll { it.startsWith("$key=") } }
        saveCustomList(context, COMPLETED_AT_KEY, set)
    } catch (_: Exception) {
    }
}

// 已取件的取件码按当前模式是否应隐藏；无完成时刻的旧记录视为已过期
fun isCompletedHidden(mode: Int, completedAtMillis: Long?, nowMillis: Long): Boolean = when (mode) {
    SHOW_COMPLETED_HIDE -> true
    SHOW_COMPLETED_HIDE_10MIN, SHOW_COMPLETED_HIDE_1H -> {
        val window = if (mode == SHOW_COMPLETED_HIDE_10MIN) 10 * 60_000L else 60 * 60_000L
        completedAtMillis == null || nowMillis - completedAtMillis >= window
    }
    else -> false
}

// ===== 取件码旁的时间显示：0 绝对时间 / 1 滞留时长（3小时前）/ 2 不显示 =====
const val CODE_TIME_ABSOLUTE = 0
const val CODE_TIME_STAY = 1
const val CODE_TIME_HIDDEN = 2

fun saveCodeTimeMode(context: Context, mode: Int) {
    try {
        val prefs = context.getSharedPreferences("parcel_prefs", Context.MODE_PRIVATE)
        prefs.edit().putInt("code_time_mode", mode).apply()
    } catch (_: Exception) {
    }
}

// 兼容旧版的布尔开关 show_code_time；未设置过时默认显示滞留时长
fun getCodeTimeMode(context: Context): Int {
    return try {
        val prefs = context.getSharedPreferences("parcel_prefs", Context.MODE_PRIVATE)
        if (prefs.contains("code_time_mode")) prefs.getInt("code_time_mode", CODE_TIME_STAY)
        else if (prefs.contains("show_code_time") && !prefs.getBoolean("show_code_time", true)) CODE_TIME_HIDDEN
        else CODE_TIME_STAY
    } catch (_: Exception) {
        CODE_TIME_STAY
    }
}

fun saveShowCompartment(context: Context, show: Boolean) {
    try {
        val prefs = context.getSharedPreferences("parcel_prefs", Context.MODE_PRIVATE)
        prefs.edit().putBoolean("show_compartment", show).apply()
    } catch (_: Exception) {
    }
}

fun getShowCompartment(context: Context): Boolean {
    return try {
        val prefs = context.getSharedPreferences("parcel_prefs", Context.MODE_PRIVATE)
        prefs.getBoolean("show_compartment", true)
    } catch (_: Exception) {
        true
    }
}

fun saveTimeSort(context: Context, timeSort: Boolean) {
    try {
        val prefs = context.getSharedPreferences("parcel_prefs", Context.MODE_PRIVATE)
        prefs.edit().putBoolean("time_sort", timeSort).apply()
    } catch (_: Exception) {
    }
}

fun getTimeSort(context: Context): Boolean {
    return try {
        val prefs = context.getSharedPreferences("parcel_prefs", Context.MODE_PRIVATE)
        prefs.getBoolean("time_sort", false)
    } catch (_: Exception) {
        false
    }
}

fun saveHorizontalLayout(context: Context, horizontal: Boolean) {
    try {
        val prefs = context.getSharedPreferences("parcel_prefs", Context.MODE_PRIVATE)
        prefs.edit().putBoolean("horizontal_layout", horizontal).apply()
    } catch (_: Exception) {
    }
}

fun getHorizontalLayout(context: Context): Boolean {
    return try {
        val prefs = context.getSharedPreferences("parcel_prefs", Context.MODE_PRIVATE)
        prefs.getBoolean("horizontal_layout", false)
    } catch (_: Exception) {
        false
    }
}

// ===== 新功能红点 =====
// 设置页条目「上新」登记：条目 key → 所在分栏（0 显示 / 1 功能）与标记为新的 versionCode。
// 发版时把要提示的功能加进来，用户点过一次即记录已读、红点消失；同一功能之后又有大更新，
// 把 sinceVersion 改成新版本号即可再次提示。旧条目可定期删除，避免新装用户看到一堆红点。
private data class NewFeature(val tab: Int, val sinceVersion: Int)

private val NEW_FEATURES: Map<String, NewFeature> = mapOf(
    // 显示
    "show_completed" to NewFeature(tab = 0, sinceVersion = 73), // 已取件的取件码
    "code_time" to NewFeature(tab = 0, sinceVersion = 73),       // 取件码时间显示
    "widget_pin" to NewFeature(tab = 0, sinceVersion = 73),      // 添加桌面卡片
    "menu_editor" to NewFeature(tab = 0, sinceVersion = 73),     // 首页菜单编辑
    // 功能
    "add_sms" to NewFeature(tab = 1, sinceVersion = 73),         // 添加取件码
    "reminder" to NewFeature(tab = 1, sinceVersion = 73),        // 每日提醒
    "share_all" to NewFeature(tab = 1, sinceVersion = 73),       // 分享所有待取包裹
)

// 当前登记为新功能的条目 key；指定 tab 时只返回该分栏内的，供 Tab 标题汇总显示红点
fun newFeatureKeys(tab: Int? = null): Set<String> =
    NEW_FEATURES.filterValues { tab == null || it.tab == tab }.keys

// 条目是否需要显示新功能红点：已登记且用户未在该版本点过
fun hasNewFeatureDot(context: Context, key: String): Boolean {
    val feature = NEW_FEATURES[key] ?: return false
    val seen = runCatching {
        context.getSharedPreferences("parcel_prefs", Context.MODE_PRIVATE)
            .getInt("new_feature_seen_$key", 0)
    }.getOrDefault(0)
    return seen < feature.sinceVersion
}

// 用户点过条目后记录已读，红点消失
fun markNewFeatureSeen(context: Context, key: String) {
    val feature = NEW_FEATURES[key] ?: return
    runCatching {
        context.getSharedPreferences("parcel_prefs", Context.MODE_PRIVATE).edit()
            .putInt("new_feature_seen_$key", feature.sinceVersion).apply()
    }
}

fun clearCustomPattern(
    context: Context,
    key: String,
    pattern: String,
    viewModel: ParcelViewModel
) {

    val listPatterns = getCustomList(context, key)
    listPatterns.remove(pattern)
    saveCustomList(context, key, listPatterns)

    viewModel.clearAllCustomPatterns()
    getAllSaveData(context,viewModel)
}

fun clearAllCustomPatterns(context: Context, viewModel: ParcelViewModel) {
    saveCustomList(context, "address", mutableSetOf())
    saveCustomList(context, "code", mutableSetOf())
    saveCustomList(context, "codeKeyword", mutableSetOf())
    viewModel.clearAllCustomPatterns()
}

// 保存自定义短信
fun addCustomSms(context: Context, sms: SmsModel) {
    val customSmsList = getCustomSmsList(context).toMutableList()
    customSmsList.add(sms)
    saveCustomSmsList(context, customSmsList)
}

// 获取自定义短信列表
fun getCustomSmsList(context: Context): List<SmsModel> {
    return getCustomSmsByTimeFilter(context, 0)
}

// 获取自定义短信列表（带时间过滤）
fun getCustomSmsByTimeFilter(context: Context, daysFilter: Int): List<SmsModel> {
    val sharedPreferences: SharedPreferences =
        context.getSharedPreferences("MyPrefs", Context.MODE_PRIVATE)
    val jsonString = sharedPreferences.getString("custom_sms_list", "[]") ?: "[]"
    
    val allCustomSms = try {
        Json.decodeFromString<List<SmsModel>>(jsonString)
    } catch (e: Exception) {
        addLog(context, "解析自定义短信列表失败: ${e.message}")
        emptyList()
    }
    
    // 如果没有时间过滤，返回所有自定义短信
    if (daysFilter <= 0) {
        return allCustomSms
    }
    
    // 计算从00:00:00开始的时间范围
    val calendar = java.util.Calendar.getInstance()
    calendar.set(java.util.Calendar.HOUR_OF_DAY, 0)
    calendar.set(java.util.Calendar.MINUTE, 0)
    calendar.set(java.util.Calendar.SECOND, 0)
    calendar.set(java.util.Calendar.MILLISECOND, 0)
    
    // 减去天数
    calendar.add(java.util.Calendar.DAY_OF_YEAR, -(daysFilter - 1))
    val startTime = calendar.timeInMillis
    
    // 过滤自定义短信，只返回在时间范围内的
    return allCustomSms.filter { sms ->
        sms.timestamp >= startTime
    }
}

// 删除自定义短信
fun removeCustomSms(context: Context, smsId: String) {
    val customSmsList = getCustomSmsList(context).toMutableList()
    customSmsList.removeAll { it.id == smsId }
    saveCustomSmsList(context, customSmsList)
}

// 保存自定义短信列表
private fun saveCustomSmsList(context: Context, smsList: List<SmsModel>) {
    val sharedPreferences: SharedPreferences =
        context.getSharedPreferences("MyPrefs", Context.MODE_PRIVATE)
    val editor = sharedPreferences.edit()
    val jsonString = Json.encodeToString(smsList)
    editor.putString("custom_sms_list", jsonString)
    editor.apply()
}

// ===== 通知监听与应用标题/开关的本地存储封装 =====
fun getMainSwitch(context: Context): Boolean {
    val sp = context.getSharedPreferences("MyPrefs", Context.MODE_PRIVATE)
    return sp.getBoolean("notification_listener_enabled", false)
}

fun setMainSwitch(context: Context, value: Boolean) {
    val sp = context.getSharedPreferences("MyPrefs", Context.MODE_PRIVATE)
    sp.edit().putBoolean("notification_listener_enabled", value).apply()
}

fun getAppSwitch(context: Context, packageName: String): Boolean {
    val sp = context.getSharedPreferences("MyPrefs", Context.MODE_PRIVATE)
    return sp.getBoolean("listen_package_${packageName}", false)
}

fun setAppSwitch(context: Context, packageName: String, value: Boolean) {
    val sp = context.getSharedPreferences("MyPrefs", Context.MODE_PRIVATE)
    sp.edit().putBoolean("listen_package_${packageName}", value).apply()
}

fun getAppTitle(context: Context, packageName: String): String {
    val sp = context.getSharedPreferences("MyPrefs", Context.MODE_PRIVATE)
    return sp.getString("listen_title_${packageName}", "") ?: ""
}

fun setAppTitle(context: Context, packageName: String, title: String) {
    val sp = context.getSharedPreferences("MyPrefs", Context.MODE_PRIVATE)
    sp.edit().putString("listen_title_${packageName}", title).apply()
}

// 读取会话标题列表（优先使用新版 JSON Key，若存在则专用，不回退旧键）
fun getAppTitles(
    context: Context,
    packageName: String,
    count: Int = 5,
    defaultFirst: String = ""
): List<String> {
    val sp = context.getSharedPreferences("MyPrefs", Context.MODE_PRIVATE)
    val jsonKey = "listen_titles_${packageName}"
    // 若 JSON Key 存在，严格仅用该键（即使为空也不回退旧键）
    if (sp.contains(jsonKey)) {
        val jsonStr = sp.getString(jsonKey, null)
        if (!jsonStr.isNullOrBlank()) {
            try {
                val arr = org.json.JSONArray(jsonStr)
                val list = mutableListOf<String>()
                for (i in 0 until arr.length()) {
                    list.add(arr.optString(i))
                }
                val cleaned = list.filter { it.isNotBlank() }
                return if (cleaned.isNotEmpty()) cleaned else if (defaultFirst.isNotBlank()) listOf(defaultFirst) else emptyList()
            } catch (_: Exception) {
                // JSON 解析失败时返回空或默认
                return if (defaultFirst.isNotBlank()) listOf(defaultFirst) else emptyList()
            }
        }
        // JSON 字符串为空，返回空或默认
        return if (defaultFirst.isNotBlank()) listOf(defaultFirst) else emptyList()
    }

    // 旧版本兼容：按多标题旧键读取
    val titles = MutableList(count) { index ->
        val key = "listen_title_${packageName}_${index + 1}"
        sp.getString(key, "") ?: ""
    }

    // 若全部为空，尝试单标题旧键
    if (titles.all { it.isBlank() }) {
        val single = sp.getString("listen_title_${packageName}", "") ?: ""
        if (single.isNotBlank()) titles[0] = single
    }

    if (titles[0].isBlank() && defaultFirst.isNotBlank()) titles[0] = defaultFirst
    return titles.filter { it.isNotBlank() }.ifEmpty { if (defaultFirst.isNotBlank()) listOf(defaultFirst) else emptyList() }
}

fun setAppTitleAt(context: Context, packageName: String, index: Int, title: String) {
    val sp = context.getSharedPreferences("MyPrefs", Context.MODE_PRIVATE)
    sp.edit().putString("listen_title_${packageName}_${index}", title).apply()
}

fun setAppTitles(context: Context, packageName: String, titles: List<String>) {
    val sp = context.getSharedPreferences("MyPrefs", Context.MODE_PRIVATE)
    val cleaned = titles.map { it.trim() }.filter { it.isNotBlank() }
    val jsonArr = org.json.JSONArray()
    cleaned.forEach { jsonArr.put(it) }
    sp.edit().putString("listen_titles_${packageName}", jsonArr.toString()).apply()
}

// 提供给通知服务使用的别名函数，保持命名一致
fun isMainSwitchEnabled(context: Context): Boolean = getMainSwitch(context)

fun isAppSwitchEnabled(context: Context, packageName: String): Boolean = getAppSwitch(context, packageName)

fun getTitleForPackage(context: Context, packageName: String, defaultTitle: String = ""): String {
    val titles = getAppTitles(context, packageName, defaultFirst = defaultTitle)
    return titles.firstOrNull()?.takeIf { it.isNotBlank() } ?: defaultTitle
}

fun getTitlesForPackage(context: Context, packageName: String, count: Int = 5, defaultFirst: String? = null): List<String> {
    val sp = context.getSharedPreferences("MyPrefs", Context.MODE_PRIVATE)
    val jsonKey = "listen_titles_${packageName}"
    if (sp.contains(jsonKey)) {
        val jsonStr = sp.getString(jsonKey, null)
        if (!jsonStr.isNullOrBlank()) {
            return try {
                val arr = org.json.JSONArray(jsonStr)
                val list = mutableListOf<String>()
                for (i in 0 until arr.length()) list.add(arr.optString(i))
                list.filter { it.isNotBlank() }
            } catch (_: Exception) {
                emptyList()
            }
        }
        return emptyList()
    }
    // 旧键读取
    val titles = MutableList(count) { index ->
        val key = "listen_title_${packageName}_${index + 1}"
        sp.getString(key, "") ?: ""
    }
    if (titles.all { it.isBlank() }) {
        val single = sp.getString("listen_title_${packageName}", "") ?: ""
        if (single.isNotBlank()) titles[0] = single
    }
    val cleaned = titles.filter { it.isNotBlank() }
    return if (cleaned.isNotEmpty()) cleaned else if (defaultFirst != null && defaultFirst.isNotBlank()) listOf(defaultFirst) else emptyList()
}

object ThirdPartyDefaults {
    const val PDD_PACKAGE = "com.xunmeng.pinduoduo"
    const val DOUYIN_PACKAGE = "com.ss.android.ugc.aweme"
    const val XHS_PACKAGE = "com.xingin.xhs"
    const val WECHAT_PACKAGE = "com.tencent.mm"

    fun defaultTitleFor(packageName: String): String = when (packageName) {
        PDD_PACKAGE -> "商品待取件提醒"
        DOUYIN_PACKAGE -> "包裹已放至自提柜/代收点"
        XHS_PACKAGE -> "订单待取件"
        else -> ""
    }

    const val WECHAT_DEFAULT_FIRST = "老婆"
}

@kotlinx.serialization.Serializable
data class LogEntry(val timestamp: Long, val text: String, val version: String = "")

fun addLog(context: Context, text: String) {
    val sp = context.getSharedPreferences("MyPrefs", Context.MODE_PRIVATE)
    val arrStr = sp.getString("logs_json", null)
    val list = try {
        if (arrStr.isNullOrBlank()) mutableListOf<LogEntry>() else Json.decodeFromString<List<LogEntry>>(arrStr).toMutableList()
    } catch (_: Exception) { mutableListOf() }
    val ver = getAppVersionName(context)
    list.add(LogEntry(System.currentTimeMillis(), text, ver))
    if (list.size > 500) {
        list.subList(0, list.size - 500).clear()
    }
    sp.edit().putString("logs_json", Json.encodeToString(list)).apply()
}

fun getAppVersionName(context: Context): String {
    return try {
        val pm = context.packageManager
        val pInfo = pm.getPackageInfo(context.packageName, 0)
        pInfo.versionName ?: ""
    } catch (_: Exception) { "" }
}

fun getLogs(context: Context, dayMillis: Long? = null): List<LogEntry> {
    val sp = context.getSharedPreferences("MyPrefs", Context.MODE_PRIVATE)
    val arrStr = sp.getString("logs_json", null) ?: return emptyList()
    val list = try { Json.decodeFromString<List<LogEntry>>(arrStr) } catch (_: Exception) { emptyList() }
    if (dayMillis == null) return list.sortedByDescending { it.timestamp }
    val cal = java.util.Calendar.getInstance().apply {
        timeInMillis = dayMillis
        set(java.util.Calendar.HOUR_OF_DAY, 0)
        set(java.util.Calendar.MINUTE, 0)
        set(java.util.Calendar.SECOND, 0)
        set(java.util.Calendar.MILLISECOND, 0)
    }
    val start = cal.timeInMillis
    cal.add(java.util.Calendar.DAY_OF_YEAR, 1)
    val end = cal.timeInMillis
    return list.filter { it.timestamp in start until end }.sortedByDescending { it.timestamp }
}

fun clearAllLogs(context: Context) {
    val sp = context.getSharedPreferences("MyPrefs", Context.MODE_PRIVATE)
    sp.edit().remove("logs_json").apply()
}

fun hasCustomSameDayCode(context: Context, content: String): Boolean {
    val parser = SmsParser()
    loadCustomRulesToParser(context, parser)
    val r = parser.parseSms(content)
    if (!r.success) return false
    val recent = getCustomSmsByTimeFilter(context, 1)
    return recent.any { sms ->
        val body = sms.body.removePrefix("【自定义取件短信】")
        val rr = parser.parseSms(body)
        rr.success && rr.address == r.address && rr.code == r.code && isSameDay(sms.timestamp, System.currentTimeMillis())
    }
}

fun hasCustomSameDayBody(context: Context, content: String): Boolean {
    val recent = getCustomSmsByTimeFilter(context, 1)
    return recent.any { sms ->
        val body = sms.body.removePrefix("【自定义取件短信】")
        body == content && isSameDay(sms.timestamp, System.currentTimeMillis())
    }
}

fun getSystemSmsNotifySwitch(context: Context): Boolean {
    val sp = context.getSharedPreferences("MyPrefs", Context.MODE_PRIVATE)
    return sp.getBoolean("listen_system_sms_notify", true)
}

fun setSystemSmsNotifySwitch(context: Context, value: Boolean) {
    val sp = context.getSharedPreferences("MyPrefs", Context.MODE_PRIVATE)
    sp.edit().putBoolean("listen_system_sms_notify", value).apply()
}

fun getSystemSmsPackages(context: Context): MutableSet<String> {
    val sp = context.getSharedPreferences("MyPrefs", Context.MODE_PRIVATE)
    return sp.getStringSet("system_sms_pkgs", mutableSetOf())?.toMutableSet() ?: mutableSetOf()
}

fun setSystemSmsPackages(context: Context, pkgs: Set<String>) {
    val sp = context.getSharedPreferences("MyPrefs", Context.MODE_PRIVATE)
    sp.edit().putStringSet("system_sms_pkgs", pkgs.toSet()).apply()
}

fun addSystemSmsPackage(context: Context, pkg: String) {
    val set = getSystemSmsPackages(context)
    set.add(pkg)
    setSystemSmsPackages(context, set)
}

fun removeSystemSmsPackage(context: Context, pkg: String) {
    val set = getSystemSmsPackages(context)
    set.remove(pkg)
    setSystemSmsPackages(context, set)
}

// ===== 取件码备注 =====
@kotlinx.serialization.Serializable
data class CodeNote(val id: String, val note: String)

fun getCodeNotes(context: Context): Map<String, String> {
    val sp = context.getSharedPreferences("MyPrefs", Context.MODE_PRIVATE)
    val jsonStr = sp.getString("code_notes_json", null) ?: return emptyMap()
    return try {
        Json.decodeFromString<List<CodeNote>>(jsonStr).associate { it.id to it.note }
    } catch (e: Exception) {
        emptyMap()
    }
}

fun saveCodeNote(context: Context, id: String, note: String) {
    val sp = context.getSharedPreferences("MyPrefs", Context.MODE_PRIVATE)
    val currentJson = sp.getString("code_notes_json", null) ?: "[]"
    val currentList = try {
        Json.decodeFromString<List<CodeNote>>(currentJson).toMutableList()
    } catch (e: Exception) {
        mutableListOf()
    }

    currentList.removeAll { it.id == id }
    // 备注为空视为删除
    if (note.isNotBlank()) {
        currentList.add(CodeNote(id, note.trim().take(9)))
    }

    sp.edit().putString("code_notes_json", Json.encodeToString(currentList)).apply()
}

// ===== 地址归类映射 =====
@kotlinx.serialization.Serializable
data class AddressMapping(val originalAddress: String, val tag: String)

fun getAddressMappings(context: Context): Map<String, String> {
    val sp = context.getSharedPreferences("MyPrefs", Context.MODE_PRIVATE)
    val jsonStr = sp.getString("address_mappings_json", null) ?: return emptyMap()
    return try {
        Json.decodeFromString<List<AddressMapping>>(jsonStr).associate { it.originalAddress to it.tag }
    } catch (e: Exception) {
        emptyMap()
    }
}

fun saveAddressMapping(context: Context, originalAddress: String, tag: String) {
    val sp = context.getSharedPreferences("MyPrefs", Context.MODE_PRIVATE)
    val currentJson = sp.getString("address_mappings_json", null) ?: "[]"
    val currentList = try {
        Json.decodeFromString<List<AddressMapping>>(currentJson).toMutableList()
    } catch (e: Exception) {
        mutableListOf()
    }
    
    // 移除旧的映射（如果有）
    currentList.removeAll { it.originalAddress == originalAddress }
    // 添加新的映射
    currentList.add(AddressMapping(originalAddress, tag))
    
    sp.edit().putString("address_mappings_json", Json.encodeToString(currentList)).apply()
}

fun removeAddressMapping(context: Context, originalAddress: String) {
    val sp = context.getSharedPreferences("MyPrefs", Context.MODE_PRIVATE)
    val currentJson = sp.getString("address_mappings_json", null) ?: return
    val currentList = try {
        Json.decodeFromString<List<AddressMapping>>(currentJson).toMutableList()
    } catch (e: Exception) {
        return
    }
    
    currentList.removeAll { it.originalAddress == originalAddress }
    sp.edit().putString("address_mappings_json", Json.encodeToString(currentList)).apply()
}

fun clearAddressMappings(context: Context) {
    val sp = context.getSharedPreferences("MyPrefs", Context.MODE_PRIVATE)
    sp.edit().remove("address_mappings_json").apply()
}

fun getAllTags(context: Context): List<String> {
    val mappings = getAddressMappings(context)
    return mappings.values.toSet().toList()
}
