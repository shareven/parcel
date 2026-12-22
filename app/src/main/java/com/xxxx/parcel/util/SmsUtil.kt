package com.xxxx.parcel.util


import android.content.ContentResolver
import android.content.Context
import android.net.Uri
import android.util.Log
import android.widget.Toast
import androidx.core.net.toUri
import com.xxxx.parcel.model.ParcelData
import com.xxxx.parcel.model.SmsModel
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.Calendar

class SmsUtil {
    companion object {
        fun readAllSms(context: Context): List<SmsModel> {
            return readSmsByTimeFilter(context, 0)
        }

        fun readSmsByTimeFilter(context: Context, daysFilter: Int): List<SmsModel> {
            val smsList = mutableListOf<SmsModel>()
            val contentResolver: ContentResolver = context.contentResolver
            val uri: Uri = "content://sms/inbox".toUri()

            var selection: String? = null
            var selectionArgs: Array<String>? = null

            if (daysFilter > 0) {
                // 计算从00:00:00开始的时间范围
                val calendar = java.util.Calendar.getInstance()
                calendar.set(java.util.Calendar.HOUR_OF_DAY, 0)
                calendar.set(java.util.Calendar.MINUTE, 0)
                calendar.set(java.util.Calendar.SECOND, 0)
                calendar.set(java.util.Calendar.MILLISECOND, 0)

                // 减去天数
                calendar.add(java.util.Calendar.DAY_OF_YEAR, -(daysFilter - 1))
                val startTime = calendar.timeInMillis
                selection = "date >= ?"
                selectionArgs = arrayOf(startTime.toString())
            }

            try {
                val cursor = contentResolver.query(
                    uri,
                    arrayOf("_id", "body", "date"),
                    selection,
                    selectionArgs,
                    "date DESC"
                )
                if (cursor != null) {
                    if (cursor.moveToFirst()) {
                        do {
                            val id = cursor.getLong(cursor.getColumnIndexOrThrow("_id"))
                            val messageBody = cursor.getString(cursor.getColumnIndexOrThrow("body"))
                            val timestamp = cursor.getLong(cursor.getColumnIndexOrThrow("date"))

                            smsList.add(SmsModel(id.toString(), messageBody, timestamp))
                        } while (cursor.moveToNext())
                    }
                    cursor.close()
                }
            } catch (e: Exception) {
                Log.e("SmsUtil", "读取短信失败: ${e.message}")
                addLog(context, "读取短信失败: ${e.message}")
                Toast.makeText(context, "读取短信失败: ${e.message}", Toast.LENGTH_LONG).show()
            }

            return smsList
        }

        fun inboxContainsBodyRecent(context: Context, body: String, windowMs: Long = 60 * 60 * 1000L): Boolean {
            return try {
                val resolver = context.contentResolver
                val uri: Uri = "content://sms/inbox".toUri()
                val now = System.currentTimeMillis()
                val selection = "date >= ? AND body = ?"
                val args = arrayOf((now - windowMs).toString(), body)
                resolver.query(uri, arrayOf("_id"), selection, args, null)?.use { c ->
                    c.moveToFirst()
                } ?: false
            } catch (e: Exception) {
                addLog(context, "检查最近短信失败: ${e.message}")
                false
            }
        }

        // 短信箱当天是否已有同一取件码的短信；通知监听保存前用它跳过，避免与短信重复
        fun inboxHasSameDayCode(context: Context, code: String): Boolean {
            val codes = code.split(", ").map { it.trim() }.filter { it.isNotEmpty() }
            if (codes.isEmpty()) return false
            return try {
                val parser = SmsParser()
                loadCustomRulesToParser(context, parser)
                readSmsByTimeFilter(context, 1).any { sms ->
                    val r = parser.parseSms(sms.body)
                    r.success && codes.all { it in r.code.split(", ") }
                }
            } catch (_: Exception) {
                false
            }
        }
    }
}

fun dateToString(timestamp: Long): String {
    // 时间戳转可读格式
    return SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault())
        .format(Date(timestamp))

}

// 判断是否为自定义短信
fun isCustomSms(sms: SmsModel): Boolean {
    return sms.body.startsWith("【自定义取件短信】")
}


fun isSameDay(ts1: Long, ts2: Long): Boolean {
    val c1 = Calendar.getInstance()
    c1.timeInMillis = ts1
    val c2 = Calendar.getInstance()
    c2.timeInMillis = ts2
    return c1.get(Calendar.YEAR) == c2.get(Calendar.YEAR) &&
            c1.get(Calendar.DAY_OF_YEAR) == c2.get(Calendar.DAY_OF_YEAR)
}

fun formatPickupCode(code: String): String {
    return code.split(",").map { singleCode ->
        val trimmed = singleCode.trim()
        val digitsOnly = trimmed.filter { it.isDigit() }
        if (digitsOnly.length >= 8 && digitsOnly.length == trimmed.length) {
            digitsOnly.chunked(4).joinToString(" ")
        } else {
            trimmed
        }
    }.joinToString(", ")
}

// 滞留时长：3小时前 / 1天5小时前 / 7天3小时前；不足 1 小时显示分钟
fun formatStayDuration(diffMillis: Long): String {
    val minutes = (diffMillis / 60_000L).coerceAtLeast(0)
    val days = (minutes / 60 / 24).toInt()
    val hours = ((minutes / 60) % 24).toInt()
    return when {
        minutes < 1 -> "刚刚"
        minutes < 60 -> "${minutes}分钟前"
        days == 0 -> "${hours}小时前"
        hours == 0 -> "${days}天前"
        else -> "${days}天${hours}小时前"
    }
}

// 柜号+取件码条目：柜名与 SmsParser.lockerPattern 一致，柜号兼容中文数字与"第"前缀，
// 可带"取件码"等引导词与冒号；条目之间换行、逗号、顿号、空格分隔均可。取件码至少 4 位，避免把格口号误当取件码
private val lockerEntryRegex = Regex(
    """(?:第)?([0-9零〇一二两三四五六七八九十百]+)(号(?:柜|快递柜|丰巢柜|蜂巢柜|熊猫柜|兔喜快递柜))\s*(?:取件码|取货码|提货码|取货号|提货号|签收码)?\s*[:：]?\s*([A-Za-z0-9\-*—_]{4,})"""
)

// 条目之外只允许分隔符与取件码引导词，防止把含柜号的真实短信误判为多条清单
private val onlyDelimitersRegex = Regex("""^(?:[\s,，、;；.。:：|｜]|取件码|取货码|提货码|取货号|提货号|签收码)*$""")

// "柜号+取件码"核心片段：group1=柜号 token，group2=取件码；SmsParser 拼接取件码关键词前缀后复用
const val LOCKER_PREFIXED_CODE_CORE =
    """(?:第)?([0-9零〇一二两三四五六七八九十百]+号(?:柜|快递柜|丰巢柜|蜂巢柜|熊猫柜|兔喜快递柜))\s*(?:取件码|取货码|提货码|取货号|提货号|签收码)?\s*[:：]?\s*([A-Za-z0-9\-*—_]{2,})"""

// 取件码关键词之后紧贴"柜号+取件码"（如"取件码 6号柜713959"）时，用于拆出真实取件码与柜号
val lockerPrefixedCodeRegex: Regex = Regex(LOCKER_PREFIXED_CODE_CORE)

// "取件码+地址"条目：整行须为「取件码X，包裹已到Y」（与本应用自定义取件短信正文一致），Y 为不含逗号的任意地址，驿站等无柜号地址也可表达
private val structuredEntryRegex = Regex("""^取件码\s*[:：]?\s*([A-Za-z0-9\s\-*—_]+?)\s*，包裹已到\s*([^，,；;]+?)\s*$""")

// 识别取件码清单，单条或多条均可，返回 取件码 to 地址 列表（中文数字柜号已归一化）；不符合清单格式返回空列表。
// 两种格式："N号柜+取件码"（如 "6号柜756412，6号柜534065\n6号柜414694，1号柜144450"，条目之间换行、逗号、顿号、空格分隔均可），
// 或每行一条「取件码X，包裹已到Y」（地址任意）。所有非空行都须符合后一种格式，防止把含该句式的真实短信误判为多条清单
fun parseLockerEntries(text: String): List<Pair<String, String>> {
    val matches = lockerEntryRegex.findAll(text).toList()
    if (matches.isNotEmpty()) {
        val remainder = lockerEntryRegex.replace(text, "")
        if (onlyDelimitersRegex.matches(remainder)) {
            val normalizer = SmsParser()
            return matches.map { m ->
                m.groupValues[3] to normalizer.normalizeLockerNumber(m.groupValues[1]) + m.groupValues[2]
            }
        }
    }
    val lines = text.lines().map { it.trim() }.filter { it.isNotEmpty() }
    val found = lines.mapNotNull { structuredEntryRegex.find(it) }
    return if (found.size == lines.size) found.map { it.groupValues[1].trim() to it.groupValues[2].trim() } else emptyList()
}

// 分享清单中单个取件码需与 SmsParser.codePattern 的取件码格式一致（至少 2 位，仅字母数字、空格及 - * — _），否则对方保存后无法解析
private val shareEntryCodeRegex = Regex("""^[A-Za-z0-9\s\-*—_]{2,}$""")

// 所有待取包裹的分享内容：text 为可被 parseLockerEntries 识别的清单，excludedCount 为取件码格式不支持而未包含的取件码数
data class PendingShareText(val text: String, val includedCount: Int, val excludedCount: Int)

// 汇总所有未取件的取件码为每行一条「取件码X，包裹已到Y」（与本应用自定义取件短信正文一致），与 parseLockerEntries 的识别格式一致，
// 微信分享后对方的通知监听可逐条自动保存。柜号地址统一用「N号柜」；无柜号地址（驿站等）直接用取件码的原始地址（SmsData.address 不含地址归类）
fun buildPendingShareText(parcels: List<ParcelData>): PendingShareText {
    val entries = mutableListOf<String>()
    var excluded = 0
    parcels.forEach { parcel ->
        parcel.smsDataList.filterNot { it.isCompleted }.forEach { smsData ->
            val address = if (smsData.lockerNumber.isNotEmpty()) "${smsData.lockerNumber}号柜"
            else smsData.address.replace(Regex("[，,；;]"), "").trim()
            // 一条短信可能含多个取件码，按解析时的 ", " 分隔拆开逐条输出
            smsData.code.split(", ").forEach { code ->
                val trimmed = code.trim()
                if (address.isNotEmpty() && shareEntryCodeRegex.matches(trimmed)) {
                    entries.add("取件码$trimmed，包裹已到$address")
                } else {
                    excluded++
                }
            }
        }
    }
    return PendingShareText(entries.joinToString("\n"), entries.size, excluded)
}
