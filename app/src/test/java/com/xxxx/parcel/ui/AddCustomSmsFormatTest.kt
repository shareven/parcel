package com.xxxx.parcel.ui

import com.xxxx.parcel.util.SmsParser
import com.xxxx.parcel.util.parseLockerEntries
import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.regex.Pattern

/**
 * 验证添加取件短信页「识别内容」文案列出的格式都能被识别。
 * 判定管线与 AddCustomSmsScreen.parseInput 保持一致：
 * 柜号清单 → 短信完整解析(原样保存) → 取件码+地址结构(生成) → 纯取件码(生成) → 其余按短信原样保存
 */
class AddCustomSmsFormatTest {

    private val pickupCodePattern =
        Pattern.compile("[A-Za-z0-9 \\t\\-*—]{2,}(?:[，,、]\\s*[A-Za-z0-9 \\t\\-*—]{2,})*")

    private fun detect(text: String): String {
        val trimmed = text.trim()
        val entries = parseLockerEntries(trimmed)
        if (entries.isNotEmpty()) {
            return "MULTI:" + entries.joinToString(",") { "${it.first}@${it.second}" }
        }
        val parsed = SmsParser().parseSms(trimmed)
        if (parsed.success) return "SMS_RAW:${parsed.code}|${parsed.address}"
        val structured = parseStructuredContent(trimmed)
        if (structured != null) return "STRUCTURED:${structured.first}|${structured.second}"
        if (pickupCodePattern.matcher(trimmed).matches()) return "PLAIN_CODE:$trimmed"
        return "UNPARSEABLE"
    }

    // 格式1：纯取件码
    @Test
    fun plainCode() {
        assertEquals("PLAIN_CODE:AB-12", detect("AB-12"))
    }

    // 格式2：取件码/取货码/提货码 + 取件码 + 地址（单行或换行，可带冒号）
    @Test
    fun keywordCodeAddress() {
        assertEquals("STRUCTURED:A-683|东山快递", detect("取件码 A-683 东山快递"))
        assertEquals("STRUCTURED:A-683|东山快递", detect("取件码：A-683 东山快递"))
        assertEquals("STRUCTURED:A-683|东山快递", detect("取件码 A-683\n东山快递"))
        assertEquals("STRUCTURED:A-683|东山快递", detect("取货码 A-683 东山快递"))
        assertEquals("STRUCTURED:A-683|东山快递", detect("提货码 A-683 东山快递"))
    }

    // 格式3：柜号在前 + 关键词取件码
    @Test
    fun lockerFirstWithKeyword() {
        assertEquals("SMS_RAW:324324|1号柜", detect("1号柜，取件码：324324"))
    }

    // 格式4：无关键词的取件码+地址（码在前 / 码在后，地址含柜/驿站/路等）
    @Test
    fun noKeywordCodeAddress() {
        assertEquals("STRUCTURED:3424-234|2号快递柜", detect("3424-234 到2号快递柜"))
        // 码在后时被柜号清单识别为单条（取件码 to 柜号），生成的保存内容与结构化完全一致
        assertEquals("MULTI:3424-234@2号快递柜", detect("2号快递柜 3424-234"))
    }

    // 格式5：多条柜号取件码清单（换行与否均可）
    @Test
    fun multiLockerEntries() {
        assertEquals("MULTI:756412@6号柜,144450@1号柜", detect("6号柜756412，1号柜144450"))
        assertEquals("MULTI:756412@6号柜,144450@1号柜", detect("6号柜756412\n1号柜144450"))
    }

    // 取件码与柜号分行（"取件码 265355⏎7号柜"）：下一行柜号的数字不能并入取件码
    @Test
    fun codeAndLockerOnSeparateLines() {
        assertEquals("SMS_RAW:265355|7号柜", detect("取件码 265355\n7号柜"))
        assertEquals("SMS_RAW:265355|7号柜", detect("取件码 265355\n\n7号柜"))
    }

    // 真实短信：完整解析 → 按短信原文保存
    @Test
    fun realSms() {
        assertEquals("SMS_RAW:1234|1号柜", detect("【丰巢】您有一个包裹已到 1号柜，取件码 1234，请及时领取"))
    }

    // 解析不了的短信：仍可按短信原样保存（进失败列表，后续可加规则）
    @Test
    fun unparseableSms() {
        assertEquals("UNPARSEABLE", detect("【菜鸟驿站】您有一件包裹已到站，请及时领取"))
    }
}
