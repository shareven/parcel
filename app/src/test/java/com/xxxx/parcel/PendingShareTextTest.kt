package com.xxxx.parcel

import com.xxxx.parcel.model.ParcelData
import com.xxxx.parcel.model.SmsData
import com.xxxx.parcel.model.SmsModel
import com.xxxx.parcel.util.SmsParser
import com.xxxx.parcel.util.buildPendingShareText
import com.xxxx.parcel.util.parseLockerEntries
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 验证「分享所有待取包裹」的闭环：生成的文本能被通知监听使用的 parseLockerEntries 完整识别（取件码与地址一一对应），
 * 且每条按监听的保存格式生成自定义短信后，对方设备无需地址规则也能解析出相同的取件码与地址。
 */
class PendingShareTextTest {

    private var seq = 0

    private fun sms(
        address: String,
        code: String,
        lockerNumber: String,
        isCompleted: Boolean = false
    ): SmsData {
        seq++
        return SmsData(address, code, SmsModel("$seq", "", 0L), "$seq", isCompleted, lockerNumber, "")
    }

    // 对方设备上每条保存后的解析结果须与分享内容一致（地址任意，不依赖地址规则）
    private fun assertReceiverParses(text: String, expected: List<Pair<String, String>>) {
        val entries = parseLockerEntries(text)
        assertEquals(expected, entries)
        val parser = SmsParser()
        entries.forEach { (code, address) ->
            val saved = parser.parseSms("【自定义取件短信】取件码$code，包裹已到$address")
            assertTrue(saved.success)
            assertEquals(code, saved.code)
            assertEquals(address, saved.address)
        }
    }

    // 仅汇总未取件的取件码；一条短信含多个取件码时拆成多条；已取件的不包含
    @Test
    fun onlyPendingAndSplitMultiCodes() {
        val parcels = listOf(
            ParcelData("6号柜", mutableListOf(
                sms("6号柜", "756412", "6"),
                sms("6号柜", "534065, 414694", "6"),
                sms("6号柜", "999999", "6", isCompleted = true),
            )),
            ParcelData("1号柜", mutableListOf(sms("1号柜", "144450", "1"))),
        )
        val share = buildPendingShareText(parcels)
        assertEquals(
            "取件码756412，包裹已到6号柜\n取件码534065，包裹已到6号柜\n取件码414694，包裹已到6号柜\n取件码144450，包裹已到1号柜",
            share.text
        )
        assertEquals(4, share.includedCount)
        assertEquals(0, share.excludedCount)
        assertReceiverParses(
            share.text,
            listOf("756412" to "6号柜", "534065" to "6号柜", "414694" to "6号柜", "144450" to "1号柜")
        )
    }

    // 无柜号地址（驿站等）直接用取件码的地址（ParcelData.address 可能是归类后的名称，不影响），与柜号地址一样可被识别、保存并在对方设备解析
    @Test
    fun includesNonLockerAddresses() {
        val parcels = listOf(
            ParcelData("家", mutableListOf(sms("菜鸟驿站", "1234", ""))),
            ParcelData("东山快递", mutableListOf(sms("东山快递", "A-683", ""))),
            ParcelData("6号柜", mutableListOf(sms("6号柜", "756412", "6"))),
        )
        val share = buildPendingShareText(parcels)
        assertEquals("取件码1234，包裹已到菜鸟驿站\n取件码A-683，包裹已到东山快递\n取件码756412，包裹已到6号柜", share.text)
        assertEquals(3, share.includedCount)
        assertEquals(0, share.excludedCount)
        assertReceiverParses(
            share.text,
            listOf("1234" to "菜鸟驿站", "A-683" to "东山快递", "756412" to "6号柜")
        )
    }

    // 取件码含不支持字符或地址为空的条目不包含在内，其余仍可整段识别
    @Test
    fun excludesUnparseableEntries() {
        val parcels = listOf(
            ParcelData("菜鸟驿站", mutableListOf(
                sms("菜鸟驿站", "A#1", ""),
                sms("菜鸟驿站", "", ""),
                sms("菜鸟驿站", "1234", ""),
            )),
        )
        val share = buildPendingShareText(parcels)
        assertEquals("取件码1234，包裹已到菜鸟驿站", share.text)
        assertEquals(1, share.includedCount)
        assertEquals(2, share.excludedCount)
        assertEquals(listOf("1234" to "菜鸟驿站"), parseLockerEntries(share.text))
    }

    // 真实短信里的「取件码X，包裹已到Y」带其他内容时不按清单处理，保持原有的整条解析
    @Test
    fun realSmsNotTreatedAsEntries() {
        assertTrue(parseLockerEntries("【丰巢】您有一个包裹已到 1号柜，取件码 1234，请及时领取").isEmpty())
        assertFalse(SmsParser().parseSms("取件码1234，包裹已到菜鸟驿站，请及时领取").success)
    }

    // 没有待取包裹时文本为空，页面据此显示空状态
    @Test
    fun emptyWhenAllCompleted() {
        val parcels = listOf(
            ParcelData("6号柜", mutableListOf(sms("6号柜", "756412", "6", isCompleted = true)))
        )
        val share = buildPendingShareText(parcels)
        assertEquals("", share.text)
        assertEquals(0, share.includedCount)
        assertEquals(0, share.excludedCount)
    }
}
