package com.xxxx.parcel.util


import android.content.ContentResolver
import android.content.Context
import android.net.Uri
import android.util.Log
import android.widget.Toast
import androidx.core.net.toUri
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

// 识别"N号柜+取件码"清单，单条或多条均可，如 "6号柜756412，6号柜534065\n6号柜414694，1号柜144450"。
// 返回 取件码 to 柜号地址（中文数字柜号已归一化）列表；不符合该格式返回空列表
fun parseLockerEntries(text: String): List<Pair<String, String>> {
    val matches = lockerEntryRegex.findAll(text).toList()
    if (matches.isEmpty()) return emptyList()
    val remainder = lockerEntryRegex.replace(text, "")
    if (!onlyDelimitersRegex.matches(remainder)) return emptyList()
    val normalizer = SmsParser()
    return matches.map { m ->
        m.groupValues[3] to normalizer.normalizeLockerNumber(m.groupValues[1]) + m.groupValues[2]
    }
}
