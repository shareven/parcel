package com.xxxx.parcel.ui

import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.outlined.LocationOn
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import com.xxxx.parcel.model.SmsModel
import com.xxxx.parcel.util.addCustomSms
import com.xxxx.parcel.util.SmsParser
import com.xxxx.parcel.util.normalizeCode
import com.xxxx.parcel.util.lockerPrefixedCodeRegex
import com.xxxx.parcel.util.parseLockerEntries
import com.xxxx.parcel.viewmodel.ParcelViewModel
import java.util.regex.Pattern

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AddCustomSmsScreen(
    context: Context,
    viewModel: ParcelViewModel,
    navController: NavController,
    address: String,
    onCallback: () -> Unit
) {
    // 输入的短信内容：改动时实时解析填充下方取件信息
    var sms by remember { mutableStateOf("") }
    // 识别结果：取件码与取件地址，可直接手动修正
    var pickupCode by remember { mutableStateOf("") }
    var addressSet by remember { mutableStateOf(address) }
    var isPickupCodeValid by remember { mutableStateOf(true) }
    var validationMessage by remember { mutableStateOf("") }
    // 多条取件码清单（"柜号+取件码" 或 "取件码X，包裹已到Y"，取件码 to 地址），非空时逐条生成短信
    var lockerEntries by remember { mutableStateOf<List<Pair<String, String>>>(emptyList()) }
    // 输入模式：true=按短信处理（保存原文，解析不了也可保存进失败列表），false=按特殊格式处理（生成自定义短信）
    // 打开页面时按剪贴板内容自动判定，可通过底部按钮手动切换
    var isSmsMode by remember { mutableStateOf(false) }

    // 取件码校验正则表达式（字符集与 SmsParser.codePattern 保持一致）
    val pickupCodePattern = Pattern.compile("[A-Za-z0-9 \\t\\-*—]{2,}(?:[，,、]\\s*[A-Za-z0-9 \\t\\-*—]{2,})*")

    // 校验取件码函数
    fun validatePickupCode(code: String): Boolean {
        return if (code.isEmpty()) {
            validationMessage = "取件码不能为空"
            false
        } else if (code.length < 2) {
            validationMessage = "最小长度为2"
            false
        } else if (!pickupCodePattern.matcher(code).matches()) {
            validationMessage = "取件码格式不正确，应包含字母、数字、空格、横线或星号，长度至少2位"

            false
        } else {
            validationMessage = ""
            true
        }
    }

    // 实时解析输入内容，填充取件码与取件地址（自定义规则同样生效）
    fun parseInput(text: String) {
        val trimmed = text.trim()
        // 优先识别多条取件码清单（"柜号+取件码" 如 "6号柜756412，6号柜534065\n6号柜414694，1号柜144450"，或每行一条 "取件码X，包裹已到Y"）
        val entries = parseLockerEntries(trimmed)
        lockerEntries = entries
        if (entries.isNotEmpty()) {
            isSmsMode = false
            return
        }

        val parsed = viewModel.parseSms(trimmed)
        // 能完整解析的短信：保存短信原文（和原来一致），识别结果仅用于确认与修正
        if (parsed.success) {
            isSmsMode = true
            pickupCode = parsed.code
            isPickupCodeValid = parsed.code.isEmpty() || validatePickupCode(parsed.code)
            addressSet = parsed.address
            return
        }
        // 特殊格式（"取件码+地址"）：按识别结果生成自定义短信格式保存
        val structured = parseStructuredContent(trimmed)
        if (structured != null) {
            isSmsMode = false
            pickupCode = structured.first
            isPickupCodeValid = structured.first.isEmpty() || validatePickupCode(structured.first)
            addressSet = structured.second
            return
        }
        // 纯取件码内容（如"AB-12"）：填入取件码，补全地址后生成
        if (pickupCodePattern.matcher(trimmed).matches()) {
            isSmsMode = false
            pickupCode = trimmed
            isPickupCodeValid = validatePickupCode(trimmed)
            return
        }
        // 解析不了的短信：允许原样保存（进入失败列表，后续可从失败列表加规则）
        isSmsMode = trimmed.length >= 2
        // 仍展示部分识别结果，便于确认或手动修正
        pickupCode = parsed.code
        isPickupCodeValid = parsed.code.isEmpty() || validatePickupCode(parsed.code)
        if (parsed.address.isNotEmpty()) addressSet = parsed.address
    }

    // 自动粘贴剪贴板内容并实时解析
    LaunchedEffect(Unit) {
        val clipboardManager =
            context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        val clipData = clipboardManager.primaryClip
        if (clipData != null && clipData.itemCount > 0) {
            val clipText = clipData.getItemAt(0).text?.toString() ?: ""
            if (clipText.isNotBlank()) {
                sms = clipText
                parseInput(clipText)
            }
        }
    }

    // 取件信息：从当前地址实时识别柜号与格口，随地址修改即时更新
    val infoResult = viewModel.parseSms(addressSet)
    val pickupInfo = buildString {
        if (infoResult.lockerNumber.isNotEmpty()) append("${infoResult.lockerNumber}号柜")
        if (infoResult.compartmentNumber.isNotEmpty()) {
            if (isNotEmpty()) append(" · ")
            append("${infoResult.compartmentNumber}号格")
        }
    }.ifEmpty { "未识别到柜号" }

    // 将保存的短信内容：短信模式原样保存（含解析不了的短信）；特殊格式按识别结果生成，与首页解析格式一致
    val generatedSmsList = when {
        isSmsMode -> if (sms.isNotEmpty()) listOf("【自定义取件短信】$sms") else emptyList()
        lockerEntries.isNotEmpty() -> lockerEntries.map { (code, address) ->
            "【自定义取件短信】取件码${code}，包裹已到${address}"
        }
        pickupCode.isNotEmpty() && addressSet.isNotEmpty() ->
            listOf("【自定义取件短信】取件码${pickupCode}，包裹已到${addressSet}")
        else -> emptyList()
    }

    // 保存/取消后回首页：弹出首页之上的所有页面并复用已有首页实例，避免返回键又回到本页
    fun goHome() {
        navController.navigate("home") {
            popUpTo("home")
            launchSingleTop = true
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("新增取件短信") },
                navigationIcon = {
                    IconButton(
                        onClick = { navController.navigateUp() },
                    ) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
                    }
                }
            )
        },
        bottomBar = {
            // 底部固定「取消 / 保存」，不使用带阴影的容器
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically
            ) {
                // 手动切换输入模式（和原来一致）：短信=保存原文，取件码=按识别结果生成
                TextButton(
                    onClick = {
                        isSmsMode = !isSmsMode
                        lockerEntries = emptyList()
                    }
                ) {
                    Text(if (isSmsMode) "输入取件码" else "输入短信")
                }
                Spacer(modifier = Modifier.weight(1f))
                OutlinedButton(onClick = { goHome() }) {
                    Text("取消")
                }
                Spacer(modifier = Modifier.width(12.dp))
                Button(
                    enabled = generatedSmsList.isNotEmpty(),
                    onClick = {
                        val currentTime = System.currentTimeMillis()
                        generatedSmsList.forEachIndexed { index, content ->
                            // 多条时追加序号保证 id 唯一（完成标记与删除均按 id 识别）
                            val id = if (generatedSmsList.size == 1) currentTime.toString() else "${currentTime}_$index"
                            addCustomSms(
                                context,
                                SmsModel(id = id, body = content, timestamp = currentTime)
                            )
                        }
                        onCallback()
                        goHome()
                    }
                ) {
                    Text("保存")
                }
            }
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.Top
        ) {
            // 我输入了什么：待识别的内容
            Text(
                text = "识别内容",
                style = MaterialTheme.typography.titleSmall
            )
            OutlinedTextField(
                value = sms,
                onValueChange = {
                    sms = it
                    parseInput(it)
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 4.dp),
                placeholder = { Text("粘贴或输入短信 / 取件码") },
                minLines = 3,
                maxLines = 8
            )
            if (isSmsMode) {
                Text(
                    text = "已识别为短信，保存时保留原文（解析不了的短信也可原样保存）；修改识别结果则按修改后的内容生成",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 4.dp)
                )
            } else {
                // 恢复原来的可识别格式说明
                Text(
                    text = "自动识别复制内容是取件码还是短信。可识别的复制格式：\n" +
                        "· 纯取件码：AB-12\n" +
                        "· 取件码/取货码/提货码 A-683 东山快递（单行或换行，可带冒号）\n" +
                        "· 1号柜，取件码：324324\n" +
                        "· 3424-234 到2号快递柜 / 2号快递柜 3424-234（地址含柜/驿站/路等）\n" +
                        "· 6号柜756412，1号柜144450（多条自动拆分为多条短信，换行与否均可）",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 4.dp)
                )
            }

            Spacer(modifier = Modifier.height(16.dp))

            // 识别出了什么：取件信息 / 取件码 / 取件地址 同屏展示，可手动修正
            Text(
                text = "识别结果",
                style = MaterialTheme.typography.titleSmall
            )
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 4.dp)
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                ) {
                    if (lockerEntries.isNotEmpty()) {
                        // 多条取件码清单（"柜号+取件码" 或 "取件码X，包裹已到Y"）：逐条列出，保存时生成多条自定义短信
                        Text(
                            text = "已识别 ${lockerEntries.size} 条取件码（将生成 ${lockerEntries.size} 条短信）：",
                            style = MaterialTheme.typography.bodyMedium
                        )
                        lockerEntries.forEachIndexed { index, (code, address) ->
                            Text(
                                text = "${index + 1}. $address  取件码 $code",
                                style = MaterialTheme.typography.bodyMedium,
                                modifier = Modifier.padding(top = 4.dp)
                            )
                        }
                    } else {
                        // 取件信息：柜号 / 格口（从当前地址实时识别）
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.LocationOn,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "取件信息",
                                style = MaterialTheme.typography.bodyMedium
                            )
                            Spacer(modifier = Modifier.weight(1f))
                            Text(
                                text = pickupInfo,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }

                        OutlinedTextField(
                            value = pickupCode,
                            onValueChange = {
                                // 手动修正识别结果：改为按修正后的内容生成短信
                                isSmsMode = false
                                pickupCode = it
                                isPickupCodeValid = it.isEmpty() || validatePickupCode(it)
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 12.dp),
                            label = { Text("取件码") },
                            placeholder = { Text("请输入取件码") },
                            isError = !isPickupCodeValid,
                            supportingText = {
                                if (!isPickupCodeValid && validationMessage.isNotEmpty()) {
                                    Text(
                                        text = validationMessage,
                                        color = MaterialTheme.colorScheme.error
                                    )
                                }
                            }
                        )

                        OutlinedTextField(
                            value = addressSet,
                            onValueChange = {
                                // 手动修正识别结果：改为按修正后的内容生成短信
                                isSmsMode = false
                                addressSet = it
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 8.dp),
                            label = { Text("取件地址") },
                            placeholder = { Text("请输入取件地址") }
                        )
                    }
                }
            }

            // 将保存的内容预览
            if (generatedSmsList.isNotEmpty()) {
                Spacer(modifier = Modifier.height(16.dp))
                Text(
                    text = when {
                        isSmsMode -> "将保存短信原文："
                        generatedSmsList.size > 1 -> "将保存为（共${generatedSmsList.size}条）："
                        else -> "将保存为："
                    },
                    style = MaterialTheme.typography.titleSmall
                )
                SelectionContainer {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 4.dp)
                    ) {
                        generatedSmsList.forEach { content ->
                            Text(
                                text = content,
                                color = Color(0xFF25AF22),
                                style = MaterialTheme.typography.bodyMedium,
                                modifier = Modifier.padding(vertical = 2.dp)
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(16.dp))
        }
    }
}

// 取件码引导关键词（识别复制内容用）
private val codeKeywordsRegex = """(?:取件码|取货码|提货码|取货号|提货号|签收码)"""

// 地址信号词：无关键词格式识别时校验地址合理性（"路"排除"铁路"误报）
private val addressSignal = Regex("""柜|驿站|快递|超市|便利店|门面|楼|室|(?<!铁)路|街|道|区|站|店|场|苑|府|厦|村|栋|单元|广场|中心""")

// 地址内出现取件码关键词说明码是关键词引导的，不应走无关键词识别
// 注意：末尾不能有多余的"|"，否则产生空串分支导致 containsMatchIn 恒为 true
private val addressHasCodeKeyword = Regex("""取件码|取货码|提货码|取货号|提货号|签收码""")

// 识别复制内容中的 取件码+地址：带关键词（正向/倒序）与无关键词（码在前/码在后），返回 取件码 to 地址
internal fun parseStructuredContent(text: String): Pair<String, String>? {
    val trimmed = text.trim()
    // 尝试一：关键词在前，如 "取件码 H-683 东山极兔快递"（单行或换行分隔，可带冒号）
    val forward = Regex("""(?s)^\s*$codeKeywordsRegex\s*[:：]?\s*(.+)$""").find(trimmed)
    if (forward != null) {
        val rest = forward.groupValues[1]
        // 关键词后直接跟"柜号+取件码"（如"取件码 6号柜713959"）：取件码取柜号后的部分，柜号并入地址
        lockerPrefixedCodeRegex.find(rest)?.let { m ->
            val addressPart = cleanupAddress(rest.substring(m.range.last + 1))
            val address = if (addressPart.isNotEmpty()) "${m.groupValues[1]} $addressPart" else m.groupValues[1]
            return normalizeCode(m.groupValues[2]) to address
        }
        // 取件码字符集：ASCII字母、数字、空格、- — _ *（注意不能用 isLetterOrDigit，中文也是字母）；首个之外的字符处切分
        val idx = rest.indexOfFirst { c ->
            !(c in 'a'..'z' || c in 'A'..'Z' || c in '0'..'9' || c == ' ' || c == '-' || c == '—' || c == '_' || c == '*')
        }
        if (idx > 0) {
            val code = normalizeCode(rest.take(idx).trim())
            val address = cleanupAddress(rest.substring(idx))
            if (code.length >= 2 && address.isNotEmpty() &&
                !addressHasCodeKeyword.containsMatchIn(address)
            ) return code to address
        }
    }
    // 尝试二：地址在前，如 "1号柜，取件码：324324"；取件码须在末尾（仅允许可选备注尾巴），避免误抢真实短信
    val reverse = Regex("""(?s)^(.+?)\s*[,，]?\s*$codeKeywordsRegex\s*[:：]?\s*([A-Za-z0-9\-*—_]{2,})\s*(?:[,，]\s*备注[：:].*)?$""").find(trimmed)
    if (reverse != null) {
        val code = normalizeCode(reverse.groupValues[2])
        val address = cleanupAddress(reverse.groupValues[1])
        // 地址含取件码引导词说明码是关键词引导的（如"...凭取件码 8877"结尾的短信），不是倒序格式
        if (address.isNotEmpty() && !addressHasCodeKeyword.containsMatchIn(address)) {
            return code to address
        }
    }
    // 尝试三/四：无关键词格式，如 "3424-234 到2号快递柜"、"2号快递柜 3424-234"、"H-683\n东山极兔快递 | 苏果…"
    // 防误抢：总长受限 + 地址须像地址（含信号词与中文、不含取件码关键词）
    if (trimmed.length <= 40) {
        val codeFirst = Regex("""(?s)^([A-Za-z0-9\-*—_]{2,})(?:\s*(?:到|至|在)\s*|\s*[,，、]\s*|\s+)(.+)$""").find(trimmed)
        if (codeFirst != null) {
            val address = cleanupAddress(codeFirst.groupValues[2])
            if (looksLikeAddress(address)) return normalizeCode(codeFirst.groupValues[1]) to address
        }
        val codeLast = Regex("""(?s)^(.+?)\s*[,，、]?\s*([A-Za-z0-9\-*—_]{2,})$""").find(trimmed)
        if (codeLast != null) {
            val address = cleanupAddress(codeLast.groupValues[1])
            if (looksLikeAddress(address)) return normalizeCode(codeLast.groupValues[2]) to address
        }
    }
    return null
}

// 地址清理：去分隔符与"包裹已到/地址/位置"前缀标签，丢弃"，备注：xxx"尾巴，"站点名 | 详细地址"取后段
private fun cleanupAddress(raw: String): String {
    var address = raw.trim().trim(':', '：', ',', '，').trim().removePrefix("包裹已到")
    address = address.removePrefix("地址").removePrefix("位置").trim(':', '：', ' ').trim()
    address = address.replace(Regex("[,，]备注[：:].*$"), "").trim()
    if (address.contains('|') || address.contains('｜')) {
        val tail = address.substringAfterLast('|').substringAfterLast('｜').trim()
        if (tail.isNotEmpty()) address = tail
    }
    return address
}

// 无关键词格式的地址校验：非空、含中文、含地址信号词、不含取件码引导词
private fun looksLikeAddress(address: String): Boolean {
    return address.isNotEmpty() &&
            address.any { it in '\u4e00'..'\u9fff' } &&
            addressSignal.containsMatchIn(address) &&
            !addressHasCodeKeyword.containsMatchIn(address)
}
