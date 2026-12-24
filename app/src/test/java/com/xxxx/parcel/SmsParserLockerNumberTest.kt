package com.xxxx.parcel

import com.xxxx.parcel.util.SmsParser
import org.junit.Assert.assertEquals
import org.junit.Test

class SmsParserLockerNumberTest {

    private fun lockerOf(sms: String): String = SmsParser().parseSms(sms).lockerNumber

    @Test
    fun chineseNumeralLocker() {
        assertEquals("4", lockerOf("您的快递已存放至丰巢四号柜，取件码1234"))
    }

    @Test
    fun chineseCompoundNumeralLocker() {
        assertEquals("23", lockerOf("快递已放入二十三号柜格口12，取件码 88-66"))
        assertEquals("15", lockerOf("十五号柜取件码1111"))
    }

    @Test
    fun chineseHundredLocker() {
        assertEquals("105", lockerOf("一百零五号柜取件码1111"))
    }

    @Test
    fun arabicNumeralLockerUnchanged() {
        assertEquals("7", lockerOf("快递已放入7号柜23-32格口，取件码7777"))
    }

    // 取件码与"7号柜"分行时，柜号数字不能被拼进取件码末尾；同一行的逗号分隔多码仍完整保留
    @Test
    fun lockerNumberNotAppendedToCode() {
        val result = SmsParser().parseSms("取件码 265355\n7号柜")
        assertEquals("265355", result.code)
        assertEquals("7号柜", result.address)
        assertEquals("7", result.lockerNumber)

        assertEquals("1234, 5678", SmsParser().parseSms("【丰巢】您有两个包裹已到 1号柜，取件码 1234, 5678，请及时领取").code)
        assertEquals("1234, 5678", SmsParser().parseSms("【丰巢】您有两个包裹已到 1号柜，取件码 1234,\n5678，请及时领取").code)
    }

    // 取件码后带逗号/空格再接柜号（同行或换行、一位或两位柜号）：柜号都不是取件码
    @Test
    fun lockerNumberAfterSeparatorNotCode() {
        assertEquals("210-844", SmsParser().parseSms("取件码 210-844,\n3号柜").code)
        assertEquals("210-844", SmsParser().parseSms("取件码 210-844，\n3号柜").code)
        assertEquals("210-844", SmsParser().parseSms("取件码 210-844,\n12号柜").code)
        assertEquals("210-844", SmsParser().parseSms("取件码 210-844, 12号柜").code)
        assertEquals("210-844", SmsParser().parseSms("取件码 210-844 12号柜").code)
        assertEquals("265355", SmsParser().parseSms("取件码 265355\n7号柜").code)
    }

    @Test
    fun lockerAddressNormalizedWhenPreferred() {
        val parser = SmsParser().apply { preferLockerAddress = true }
        val result = parser.parseSms("您的快递已存放至丰巢四号柜，取件码1234")
        assertEquals("4号柜", result.address)
        val result2 = parser.parseSms("快递已放入二十三号柜格口12，取件码8866")
        assertEquals("23号柜", result2.address)
    }
}
