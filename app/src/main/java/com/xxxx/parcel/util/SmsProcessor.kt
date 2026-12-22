package com.xxxx.parcel.util

import android.content.Context
import com.xxxx.parcel.model.ParcelData
import com.xxxx.parcel.model.SmsData
import com.xxxx.parcel.model.SmsModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class ProcessResult(
    val successful: List<SmsData>,
    val parcels: List<ParcelData>,
    val failed: List<SmsModel>
)

object SmsProcessor {

    suspend fun loadMessages(context: Context, daysFilter: Int): Pair<List<SmsModel>, List<SmsModel>> = withContext(Dispatchers.IO) {
        val systemSms = SmsUtil.readSmsByTimeFilter(context, daysFilter)
        val customSms = getCustomSmsByTimeFilter(context, daysFilter)
        Pair(systemSms, customSms)
    }

    suspend fun loadAndProcess(
        context: Context,
        daysFilter: Int,
        parser: SmsParser,
        completedIds: List<String>
    ): ProcessResult = withContext(Dispatchers.IO) {
        val systemSms = SmsUtil.readSmsByTimeFilter(context, daysFilter)
        val customSms = getCustomSmsByTimeFilter(context, daysFilter)
        val mergedList = systemSms + customSms
        val addressMappings = getAddressMappings(context)

        process(mergedList, parser, completedIds, addressMappings, getHideDupCustomSms(context))
    }

    fun process(
        messages: List<SmsModel>,
        parser: SmsParser,
        completedIds: List<String>,
        addressMappings: Map<String, String> = emptyMap(),
        hideDupCustom: Boolean = false
    ): ProcessResult {
        val successful = mutableListOf<SmsData>()
        val parcelsMap = mutableMapOf<String, ParcelData>()
        val failed = mutableListOf<SmsModel>()

        val parsedMessages = messages.map { it to parser.parseSms(it.body) }
        // 开启合并时，同天同取件码的通知/手动条目已被系统短信覆盖，不再展示（短信那条有真实地址）
        val effectiveMessages = if (hideDupCustom) dropCustomCoveredBySms(parsedMessages) else parsedMessages

        effectiveMessages.forEach { (sms, result) ->
            if (result.success) {
                val combinedKey = "${sms.id}_${sms.timestamp}"
                val originalAddress = result.address
                // 获取分组用的地址（优先使用 tag）
                val groupAddress = addressMappings[originalAddress] ?: originalAddress
                
                val smsData = SmsData(originalAddress, result.code, sms, combinedKey, false, result.lockerNumber, result.compartmentNumber)
                successful.add(smsData)

                // Grouping logic - use groupAddress for grouping
                val existingParcel = parcelsMap[groupAddress]
                val newItem = SmsData(originalAddress, result.code, sms, combinedKey, false, result.lockerNumber, result.compartmentNumber)

                if (existingParcel != null) {
                    val existsSameDaySameAddrCode = existingParcel.smsDataList.any { existing ->
                        existing.address == newItem.address &&
                                existing.code == newItem.code &&
                                isSameDay(existing.sms.timestamp, newItem.sms.timestamp)
                    }
                    if (!existsSameDaySameAddrCode) {
                        existingParcel.smsDataList.add(newItem)
                    }
                } else {
                    parcelsMap[groupAddress] = ParcelData(
                        groupAddress,
                        mutableListOf(newItem)
                    )
                }
            } else {
                failed.add(sms)
            }
        }

        // Sorting
        successful.sortByDescending { it.sms.timestamp }
        failed.sortByDescending { it.timestamp }

        val initialParcels = parcelsMap.values.toList()

        // 先按字符串排序，然后有柜号的排前面，按柜号升序排列
        initialParcels.forEach { parcel ->
            parcel.smsDataList.sortWith(
                compareBy(
                    { it.lockerNumber.isEmpty() },
                    { it.lockerNumber.toIntOrNull() ?: Int.MAX_VALUE },
                    { it.code }
                )
            )
        }

        // Calculate num and isCompleted
        val finalParcels = recalculateParcels(initialParcels, completedIds)

        return ProcessResult(successful, finalParcels, failed)
    }

    // 自定义条目（通知监听或手动添加）的取件码全部包含在同天某条系统短信里时丢弃该条目，只保留短信
    private fun dropCustomCoveredBySms(parsed: List<Pair<SmsModel, SmsParser.ParseResult>>): List<Pair<SmsModel, SmsParser.ParseResult>> {
        val systemCodes = parsed
            .filter { !isCustomSms(it.first) && it.second.success }
            .map { (sms, r) -> sms to codeSet(r.code) }
        if (systemCodes.isEmpty()) return parsed
        return parsed.filter { (sms, r) ->
            if (!isCustomSms(sms) || !r.success) {
                true
            } else {
                val codes = codeSet(r.code)
                codes.isEmpty() || systemCodes.none { (sysSms, sysCodes) ->
                    isSameDay(sysSms.timestamp, sms.timestamp) && codes.all { it in sysCodes }
                }
            }
        }
    }

    private fun codeSet(code: String): Set<String> =
        code.split(", ").map { it.trim() }.filter { it.isNotEmpty() }.toSet()

    fun recalculateParcels(parcels: List<ParcelData>, completedIds: List<String>): List<ParcelData> {
        val completedIdsSet = HashSet(completedIds)

        return parcels.map { parcel ->
            // Deep copy of SmsDataList with updated status
            val newSmsDataList = parcel.smsDataList.map { smsData ->
                val combinedKey = "${smsData.sms.id}_${smsData.sms.timestamp}"
                val simpleKey = smsData.sms.id

                val isCompleted = completedIdsSet.contains(combinedKey) || completedIdsSet.contains(simpleKey)

                smsData.copy(isCompleted = isCompleted)
            }.toMutableList()

            val newNum = newSmsDataList.sumOf { smsData ->
                if (!smsData.isCompleted) smsData.code.split(", ").size else 0
            }

            parcel.copy(smsDataList = newSmsDataList, num = newNum)
        }.sortedWith(
            compareByDescending<ParcelData> { it.num > 0 }
                .thenBy { it.address }
        )
    }
}
