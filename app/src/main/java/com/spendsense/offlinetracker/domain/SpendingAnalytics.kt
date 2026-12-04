package com.spendsense.offlinetracker.domain

import com.spendsense.offlinetracker.data.local.TransactionCategory
import com.spendsense.offlinetracker.data.local.TransactionRecord
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

enum class TimeframeFilter(val label: String) {
    THIS_WEEK("This Week"),
    THIS_MONTH("This Month"),
    LAST_MONTH("Last Month"),
    CUSTOM("Custom")
}

enum class MerchantScopeFilter(val label: String) {
    ALL("All"),
    HOME("Home"),
    ME("Me")
}

data class DailySpendBucket(
    val dayKey: String,
    val dayLabel: String,
    val homeAmount: Double,
    val meAmount: Double
) {
    val total: Double get() = homeAmount + meAmount
}

data class MerchantSpend(
    val merchantName: String,
    val homeAmount: Double,
    val meAmount: Double,
    val transactionCount: Int
) {
    val totalAmount: Double get() = homeAmount + meAmount
}

data class SpendingSummary(
    val totalSpend: Double,
    val homeTotal: Double,
    val meTotal: Double,
    val homePercent: Float,
    val mePercent: Float,
    val transactionCount: Int,
    val dailySeries: List<DailySpendBucket>,
    val topMerchants: List<MerchantSpend>,
    val filteredTransactions: List<TransactionRecord>
)

object SpendingAnalytics {

    fun computeDateRange(
        filter: TimeframeFilter,
        customStartMillis: Long? = null,
        customEndMillis: Long? = null,
        nowMillis: Long = System.currentTimeMillis()
    ): Pair<Long, Long> {
        val cal = Calendar.getInstance().apply { timeInMillis = nowMillis }
        return when (filter) {
            TimeframeFilter.THIS_WEEK -> {
                val end = endOfDay(cal.clone() as Calendar)
                cal.firstDayOfWeek = Calendar.MONDAY
                cal.set(Calendar.DAY_OF_WEEK, Calendar.MONDAY)
                val start = startOfDay(cal)
                if (start > end) {
                    cal.add(Calendar.DAY_OF_YEAR, -7)
                    startOfDay(cal) to end
                } else {
                    start to end
                }
            }
            TimeframeFilter.THIS_MONTH -> {
                val end = endOfDay(cal.clone() as Calendar)
                cal.set(Calendar.DAY_OF_MONTH, 1)
                startOfDay(cal) to end
            }
            TimeframeFilter.LAST_MONTH -> {
                cal.add(Calendar.MONTH, -1)
                cal.set(Calendar.DAY_OF_MONTH, 1)
                val start = startOfDay(cal.clone() as Calendar)
                cal.set(Calendar.DAY_OF_MONTH, cal.getActualMaximum(Calendar.DAY_OF_MONTH))
                val end = endOfDay(cal)
                start to end
            }
            TimeframeFilter.CUSTOM -> {
                val fallbackStart = run {
                    val c = Calendar.getInstance().apply { timeInMillis = nowMillis }
                    c.add(Calendar.DAY_OF_YEAR, -29)
                    startOfDay(c)
                }
                val start = customStartMillis?.let {
                    startOfDay(Calendar.getInstance().apply { timeInMillis = it })
                } ?: fallbackStart
                val end = customEndMillis?.let {
                    endOfDay(Calendar.getInstance().apply { timeInMillis = it })
                } ?: endOfDay(Calendar.getInstance().apply { timeInMillis = nowMillis })
                minOf(start, end) to maxOf(start, end)
            }
        }
    }

    fun summarize(
        allRecords: List<TransactionRecord>,
        startMillis: Long,
        endMillis: Long,
        merchantScope: MerchantScopeFilter = MerchantScopeFilter.ALL,
        searchQuery: String = ""
    ): SpendingSummary {
        // Strictly exclude IGNORED, PENDING, and NEEDS_REVIEW from all totals & reports
        val inRangeConfirmed = allRecords.filter { record ->
            (record.category == TransactionCategory.HOME || record.category == TransactionCategory.ME) &&
                record.timestamp in startMillis..endMillis
        }

        val homeTotal = inRangeConfirmed
            .filter { it.category == TransactionCategory.HOME }
            .sumOf { it.amount }

        val meTotal = inRangeConfirmed
            .filter { it.category == TransactionCategory.ME }
            .sumOf { it.amount }

        val totalSpend = homeTotal + meTotal
        val homePercent = if (totalSpend > 0.0) ((homeTotal / totalSpend) * 100.0).toFloat() else 0f
        val mePercent = if (totalSpend > 0.0) ((meTotal / totalSpend) * 100.0).toFloat() else 0f

        val keyFmt = SimpleDateFormat("yyyy-MM-dd", Locale.US)
        val labelFmt = SimpleDateFormat("d MMM", Locale.getDefault())

        val dailyBuckets = inRangeConfirmed
            .groupBy { keyFmt.format(Date(it.timestamp)) }
            .toSortedMap()
            .map { (dayKey, items) ->
                val sampleTs = items.first().timestamp
                DailySpendBucket(
                    dayKey = dayKey,
                    dayLabel = labelFmt.format(Date(sampleTs)),
                    homeAmount = items.filter { it.category == TransactionCategory.HOME }.sumOf { it.amount },
                    meAmount = items.filter { it.category == TransactionCategory.ME }.sumOf { it.amount }
                )
            }
            .takeLast(14)

        val scopedForMerchants = when (merchantScope) {
            MerchantScopeFilter.ALL -> inRangeConfirmed
            MerchantScopeFilter.HOME -> inRangeConfirmed.filter { it.category == TransactionCategory.HOME }
            MerchantScopeFilter.ME -> inRangeConfirmed.filter { it.category == TransactionCategory.ME }
        }

        val topMerchants = scopedForMerchants
            .groupBy { it.recipient.trim().ifBlank { "Unknown" } }
            .map { (name, items) ->
                MerchantSpend(
                    merchantName = name,
                    homeAmount = items.filter { it.category == TransactionCategory.HOME }.sumOf { it.amount },
                    meAmount = items.filter { it.category == TransactionCategory.ME }.sumOf { it.amount },
                    transactionCount = items.size
                )
            }
            .sortedByDescending { it.totalAmount }
            .take(8)

        val query = searchQuery.trim().lowercase()
        val ledgerRecords = if (query.isEmpty()) {
            inRangeConfirmed
        } else {
            inRangeConfirmed.filter {
                it.recipient.lowercase().contains(query) ||
                    it.senderId.lowercase().contains(query) ||
                    it.rawMessage.lowercase().contains(query) ||
                    it.amount.toString().contains(query)
            }
        }

        return SpendingSummary(
            totalSpend = totalSpend,
            homeTotal = homeTotal,
            meTotal = meTotal,
            homePercent = homePercent,
            mePercent = mePercent,
            transactionCount = inRangeConfirmed.size,
            dailySeries = dailyBuckets,
            topMerchants = topMerchants,
            filteredTransactions = ledgerRecords.sortedByDescending { it.timestamp }
        )
    }

    private fun startOfDay(cal: Calendar): Long {
        cal.set(Calendar.HOUR_OF_DAY, 0)
        cal.set(Calendar.MINUTE, 0)
        cal.set(Calendar.SECOND, 0)
        cal.set(Calendar.MILLISECOND, 0)
        return cal.timeInMillis
    }

    private fun endOfDay(cal: Calendar): Long {
        cal.set(Calendar.HOUR_OF_DAY, 23)
        cal.set(Calendar.MINUTE, 59)
        cal.set(Calendar.SECOND, 59)
        cal.set(Calendar.MILLISECOND, 999)
        return cal.timeInMillis
    }
}
