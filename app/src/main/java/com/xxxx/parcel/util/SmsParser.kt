package com.xxxx.parcel.util

import android.util.Log
import java.util.regex.Matcher
import java.util.regex.Pattern

// 去掉取件码首尾的分隔符：如"取件码-051504"识别出的"-051504"，码的首位不会是横杠；码中间的分隔符（如 3-4-7788）保留
fun normalizeCode(raw: String): String =
    raw.split(',').joinToString(", ") { it.trim().trim('-', '—', '*', '_', ' ', '\u3000').trim() }

class SmsParser {
    // 是否优先匹配快递柜地址
    var preferLockerAddress: Boolean = true

    // 使用正则表达式来匹配地址和取件码（1个或多个取件码）优先匹配快递柜，柜号兼容中文数字（如"四号柜"）
    val lockerPattern: Pattern =
        Pattern.compile("""(?i)([0-9]+|[零〇一二两三四五六七八九十百]+)号(?:柜|快递柜|丰巢柜|蜂巢柜|熊猫柜|兔喜快递柜)""")
    // 格口号：优先匹配"格口"字样前的字符，如 "7号柜23-32格口"、"格口23-32"
    private val compartmentPattern: Pattern =
        Pattern.compile("""([A-Za-z0-9\-*—_]+)\s*格口""")
    // 变体："格口"字样在前，如 "格口：23-32"、"格口 23-32"
    private val compartmentPrefixPattern: Pattern =
        Pattern.compile("""格口\s*[:：]?\s*([A-Za-z0-9\-*—_]+)""")
    // 兜底：柜号后直接紧跟的字符，如 "7号柜23-32"；兼容 "5号柜领取A11" 这类带连接词写法
    private val compartmentAfterLockerPattern: Pattern =
        Pattern.compile("""(?:[0-9]+|[零〇一二两三四五六七八九十百]+)号(?:柜|快递柜|丰巢柜|蜂巢柜|熊猫柜|兔喜快递柜)\s*(?:领取|取件)?\s*([A-Za-z0-9\-*—_]+)""")
    // 紧跟数字后的计量单位词 → 是时长/费用等，不是格口，如 "7号柜36小时免费"
    private val unitAfterNumberPattern: Pattern =
        Pattern.compile("""^(小时|天|日|分钟|秒|元|件|个|月|年|折)""")
    private val addressPattern: Pattern =
        Pattern.compile("""(?i)(地址|收货地址|送货地址|位于|放至|已到达|到达|已到|送达|到|已放入|已存放至|已存放|放入)[\s\S]*?([\w\s-]+?(?:门牌|驿站|快递点|门面|柜|,|，|。|$|[“”"'」』]))""")
    // 取件码候选串之后若紧跟"号柜"，说明末尾那段数字是柜号而非取件码（如"取件码 210-844,\n12号柜"、"取件码 210-844 3号柜"），
    // 正则回溯放弃该段数字；回溯后若紧邻数字说明把数字截成了两半（如"210-844, 1|2号柜"），同样不接受
    private val NOT_LOCKER_NUMBER = """(?!\s*号(?:柜|快递柜|丰巢柜|蜂巢柜|熊猫柜|兔喜快递柜)|[0-9])"""
    // 取件码字符集内的空白仅限同一行的空格/制表符（不含换行），否则"取件码 265355\n7号柜"会把下一行柜号的数字并入取件码
    private val codePattern: Pattern = Pattern.compile(
        """(?i)(请用|取件码为|提货号为|取货码为|提货码为|取件码"|提货号"|取货码"|提货码"|凭"|取件码“|提货号“|取货码“|提货码“|凭“|取件码（|提货号（|取货码（|提货码（|凭（|取件码『|提货号『|取货码『|提货码『|凭『|取件码【|提货号【|取货码【|提货码【|凭【|取件码\(|提货号\(|取货码\(|提货码\(|凭\(|取件码\[|提货号\[|取货码\[|提货码\[|凭\[|取件码|提货号|取货码|提货码|凭|签收码|操作码|提货编码|快件编号|快件编码|快件码|提货编号|取件编码|取件编号|收货编码|签收编码|取件編號|提貨號碼|運單碼|快遞碼|快件碼|包裹碼|貨品碼)\s*[：:]?\s*[A-Za-z0-9 \t\-*—]{2,}$NOT_LOCKER_NUMBER(?:[，,、]\s*[A-Za-z0-9 \t\-*—]{2,}$NOT_LOCKER_NUMBER)*"""
    )
    // 取件码关键词后直接跟"柜号+取件码"（如"取件码6号柜713959"）：group2=取件码，柜号数字不是取件码
    private val lockerPrefixedCodePattern: Pattern = Pattern.compile(
        """(?i)(?:取件码|提货号|取货码|提货码|凭|签收码)\s*[：:]?\s*""" + LOCKER_PREFIXED_CODE_CORE
    )

    // 本应用生成的自定义取件短信固定格式「取件码X，包裹已到Y」，须位于文本末尾；group1=取件码，group2=地址
    private val customSmsPattern = Pattern.compile(
        """【自定义取件短信】取件码\s*[：:]?\s*([A-Za-z0-9\s\-*—_]+?)\s*，包裹已到\s*([^，,；;]+?)\s*$"""
    )

    // 动态规则存储
    private val customAddressPatterns = mutableListOf<String>()
    private val customCodePatterns = mutableListOf<Pattern>()
    private val customCodeKeywords = mutableListOf<String>()
    private val ignoreKeywords = mutableListOf<String>()


    data class ParseResult(val address: String, val code: String, val lockerNumber: String, val success: Boolean, val compartmentNumber: String = "")

    fun parseSms(sms: String): ParseResult {
        var foundAddress = ""
        var foundCode = ""

        // 检查是否包含忽略关键词
        for (ignoreKeyword in ignoreKeywords) {
            if (ignoreKeyword.isNotBlank() && sms.contains(ignoreKeyword, ignoreCase = true)) {
                return ParseResult("", "", "", false)
            }
        }

        // 使用字符串匹配查找地址
        for (pattern in customAddressPatterns) {
            if (sms.contains(pattern, ignoreCase = true)) {
                foundAddress = pattern
                break
            }
        }
        for (pattern in customCodePatterns) {
            val matcher = pattern.matcher(sms)
            if (matcher.find()) {
                foundCode = matcher.group(1)?.toString() ?: ""
                break
            }
        }
        for (keyword in customCodeKeywords) {
            val keywordMatcher = Pattern.compile(
                """(?i)${Pattern.quote(keyword)}\s*[：:]?\s*[A-Za-z0-9 \t\-*—]{2,}$NOT_LOCKER_NUMBER(?:[，,、]\s*[A-Za-z0-9 \t\-*—]{2,}$NOT_LOCKER_NUMBER)*"""
            ).matcher(sms)
            if (keywordMatcher.find()) {
                val match = keywordMatcher.group(0)
                val codes = match?.split(Regex("[，,、]"))
                foundCode = codes?.joinToString(", ") { it.trim() }?.replace(Regex("[^A-Za-z0-9-*—, ]"), "")?.trim() ?: ""
                break
            }
        }

        // 如果自定义规则没有找到，优先匹配柜号地址，其次默认规则
        if (foundAddress.isEmpty()) {
            if (preferLockerAddress) {
                val lockerMatcher: Matcher = lockerPattern.matcher(sms)
                foundAddress = if (lockerMatcher.find()) {
                    // 地址里的柜号同步归一化，避免"四号柜"和"4号柜"两种显示
                    val rawNum = lockerMatcher.group(1) ?: ""
                    (lockerMatcher.group() ?: "").replaceFirst(rawNum, normalizeLockerNumber(rawNum))
                } else ""
            }

            if (foundAddress.isEmpty()) {
                val addressMatcher: Matcher = addressPattern.matcher(sms)
                var longestAddress = ""
                while (addressMatcher.find()) {
                    val currentAddress = addressMatcher.group(2)?.toString() ?: ""
                    if (currentAddress.length > longestAddress.length) {
                        longestAddress = currentAddress
                    }
                }
                foundAddress = longestAddress
            }
        }

        // 始终提取柜号数字（中文数字柜号如"四号柜"归一化为阿拉伯数字，保证排序和展示统一）
        val lockerMatcher: Matcher = lockerPattern.matcher(sms)
        val lockerNumber = if (lockerMatcher.find()) normalizeLockerNumber(lockerMatcher.group(1) ?: "") else ""

        // 始终提取格口号：优先匹配"格口"字样（前后两种写法），其次匹配柜号后紧跟的字符
        // 取件码关键词后直接跟"柜号+取件码"（如"取件码6号柜713959"）：取件码是柜号后的部分，而非柜号数字或格口
        var lockerPrefixedCode = false
        if (foundCode.isEmpty()) {
            val lockerPrefixedMatcher = lockerPrefixedCodePattern.matcher(sms)
            if (lockerPrefixedMatcher.find()) {
                foundCode = lockerPrefixedMatcher.group(2) ?: ""
                lockerPrefixedCode = true
            }
        }

        val compartmentNumber = if (lockerPrefixedCode) "" else run {
            val m1 = compartmentPattern.matcher(sms)
            if (m1.find()) return@run m1.group(1) ?: ""
            val m1b = compartmentPrefixPattern.matcher(sms)
            if (m1b.find()) return@run m1b.group(1) ?: ""
            // 兜底：柜号后紧跟的字符；校验其后非单位词，排除 "7号柜36小时免费" 误识别
            val m2 = compartmentAfterLockerPattern.matcher(sms)
            if (m2.find()) {
                val candidate = m2.group(1) ?: ""
                val after = sms.substring(m2.end())
                if (candidate.isNotEmpty() && !unitAfterNumberPattern.matcher(after).find()) candidate else ""
            } else ""
        }

        if (foundCode.isEmpty()) {
            val codeMatcher: Matcher = codePattern.matcher(sms)

            while (codeMatcher.find()) {
                val match = codeMatcher.group(0)
                // 进一步将匹配到的内容按分隔符拆分成单个取件码
                val codes = match?.split(Regex("[，,、]"))
                foundCode = codes?.joinToString(", ") { it.trim() }?:""
                foundCode = foundCode.replace(Regex("[^A-Za-z0-9-*—, ]"), "").trim()
            }

        }
        // 兜底：本应用生成的自定义取件短信固定格式「取件码X，包裹已到Y」（添加页与通知监听生成），地址任意，无需地址规则即可解析，
        // 保证分享到其他设备后驿站等无柜号地址仍能识别；仅在常规解析未得到地址时生效，格口号已单独提取时从地址中去掉
        if (foundAddress.isEmpty()) {
            val customMatcher = customSmsPattern.matcher(sms)
            if (customMatcher.find()) {
                foundCode = customMatcher.group(1)?.trim() ?: ""
                foundAddress = customMatcher.group(2)?.trim() ?: ""
                if (compartmentNumber.isNotEmpty()) foundAddress = foundAddress.removeSuffix("${compartmentNumber}格口").trim()
            }
        }

        foundCode = normalizeCode(foundCode)
        foundAddress = foundAddress.replace(Regex("[,，。“”\"'」』]"), "")  // 移除所有标点和符号（含引号类终止符）
        foundAddress = foundAddress.replace("取件", "")  // 移除"取件"
        return ParseResult(
            foundAddress,
            foundCode,
            lockerNumber,
            foundAddress.isNotEmpty() && foundCode.isNotEmpty(),
            compartmentNumber
        )
    }

    // 中文数字柜号转阿拉伯数字："四"→"4"、"十五"→"15"、"二十三"→"23"、"一百零五"→"105"；解析失败返回原串
    fun normalizeLockerNumber(raw: String): String {
        if (raw.isEmpty() || raw.all { it in '0'..'9' }) return raw
        val digits = mapOf(
            '零' to 0, '〇' to 0,
            '一' to 1, '二' to 2, '两' to 2, '三' to 3, '四' to 4,
            '五' to 5, '六' to 6, '七' to 7, '八' to 8, '九' to 9
        )
        var total = 0   // 十/百位已累计部分
        var current = 0 // 当前个位数字
        for (c in raw) {
            when {
                digits.containsKey(c) -> current = digits[c]!!
                c == '十' -> { total += (if (current == 0) 1 else current) * 10; current = 0 }
                c == '百' -> { total += (if (current == 0) 1 else current) * 100; current = 0 }
                else -> return raw // 非法字符，原样返回
            }
        }
        return (total + current).toString()
    }

    // 添加自定义解析规则

    fun addCustomAddressPattern(pattern: String) {
        customAddressPatterns.add(pattern)
    }

    fun addCustomCodePattern(pattern: String) {
        customCodePatterns.add(Pattern.compile(pattern))
    }

    fun addCustomCodeKeyword(keyword: String) {
        if (keyword.isNotBlank()) {
            customCodeKeywords.add(keyword)
        }
    }

    fun clearAllCustomPatterns() {
        customAddressPatterns.clear()
        customCodePatterns.clear()
        customCodeKeywords.clear()
        ignoreKeywords.clear()
    }

    fun addIgnoreKeyword(keyword: String) {
        if (keyword.isNotBlank() && !ignoreKeywords.contains(keyword)) {
            ignoreKeywords.add(keyword)
        }
    }

    fun removeIgnoreKeyword(keyword: String) {
        ignoreKeywords.remove(keyword)
    }

    fun getIgnoreKeywords(): List<String> = ignoreKeywords.toList()

    fun clearIgnoreKeywords() {
        ignoreKeywords.clear()
    }
}