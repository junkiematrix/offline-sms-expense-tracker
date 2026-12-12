package com.spendsense.offlinetracker.domain

import com.spendsense.offlinetracker.data.local.ExpenseTag
import com.spendsense.offlinetracker.data.local.TagColors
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

data class TagSpend(
    val tagName: String,
    val colorHex: Long,
    val amount: Double,
    val percent: Float,
    val transactionCount: Int,
    val isDefault: Boolean = false
)

data class DailySpendBucket(
    val dayKey: String,
    val dayLabel: String,
    val tagAmounts: Map<String, Double>
) {
    val total: Double get() = tagAmounts.values.sum()

    fun amountFor(tagName: String): Double =
        tagAmounts.entries.firstOrNull { it.key.equals(tagName, ignoreCase = true) }?.value ?: 0.0
}

data class MerchantSpend(
    val merchantName: String,
    val tagAmounts: Map<String, Double>,
    val transactionCount: Int
) {
    val totalAmount: Double get() = tagAmounts.values.sum()
    val primaryTagName: String? get() = tagAmounts.maxByOrNull { it.value }?.key
}

data class SpendingSummary(
    val totalSpend: Double,
    val tagTotals: List<TagSpend>,
    val transactionCount: Int,
    val dailySeries: List<DailySpendBucket>,
    val topMerchants: List<MerchantSpend>,
    val filteredTransactions: List<TransactionRecord>
) {
    fun amountForTag(tagName: String): Double =
        tagTotals.firstOrNull { it.tagName.equals(tagName, ignoreCase = true) }?.amount ?: 0.0

    fun percentForTag(tagName: String): Float =
        tagTotals.firstOrNull { it.tagName.equals(tagName, ignoreCase = true) }?.percent ?: 0f

    val homeTotal: Double get() = amountForTag(TransactionCategory.TAG_HOME)
    val meTotal: Double get() = amountForTag(TransactionCategory.TAG_ME)
    val homePercent: Float get() = percentForTag(TransactionCategory.TAG_HOME)
    val mePercent: Float get() = percentForTag(TransactionCategory.TAG_ME)
}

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
        configuredTags: List<ExpenseTag> = emptyList(),
        selectedTagFilter: String? = null,
        searchQuery: String = ""
    ): SpendingSummary {
        // Strictly exclude IGNORED, PENDING, and NEEDS_REVIEW from all totals & reports
        val inRangeConfirmed = allRecords.filter { record ->
            record.category.isConfirmed() && record.timestamp in startMillis..endMillis
        }

        val totalSpend = inRangeConfirmed.sumOf { it.amount }

        // Build lookup from canonical lowercase tag name to metadata
        val configuredMap = LinkedHashMap<String, ExpenseTag>()
        configuredTags.forEach { tag ->
            configuredMap[tag.name.trim().lowercase()] = tag
        }

        // Group confirmed records by resolved tag name (case-insensitive)
        val groupedByTag = LinkedHashMap<String, MutableList<TransactionRecord>>()
        configuredTags.forEach { tag ->
            groupedByTag[tag.name.trim()] = mutableListOf()
        }

        inRangeConfirmed.forEach { record ->
            val resolved = record.resolvedTagName()
            val configuredMatch = configuredMap[resolved.lowercase()]?.name
            val canonicalKey = configuredMatch
                ?: groupedByTag.keys.firstOrNull { it.equals(resolved, ignoreCase = true) }
                ?: resolved
            groupedByTag.getOrPut(canonicalKey) { mutableListOf() }.add(record)
        }

        val tagTotals = groupedByTag.entries.map { (name, items) ->
            val sum = items.sumOf { it.amount }
            val configured = configuredMap[name.lowercase()]
            val pct = if (totalSpend > 0.0) ((sum / totalSpend) * 100.0).toFloat() else 0f
            TagSpend(
                tagName = name,
                colorHex = configured?.colorHex ?: TagColors.fallbackColorFor(name),
                amount = sum,
                percent = pct,
                transactionCount = items.size,
                isDefault = configured?.isDefault
                    ?: (name.equals(TransactionCategory.TAG_HOME, ignoreCase = true) ||
                        name.equals(TransactionCategory.TAG_ME, ignoreCase = true))
            )
        }.sortedWith(
            compareByDescending<TagSpend> { it.amount > 0.0 }
                .thenByDescending { it.amount }
                .thenByDescending { it.isDefault }
                .thenBy { it.tagName.lowercase() }
        )

        val keyFmt = SimpleDateFormat("yyyy-MM-dd", Locale.US)
        val labelFmt = SimpleDateFormat("d MMM", Locale.getDefault())

        val activeTagFilter = selectedTagFilter?.trim()?.takeIf { it.isNotEmpty() }
        val scopedRecords = if (activeTagFilter == null) {
            inRangeConfirmed
        } else {
            inRangeConfirmed.filter { it.resolvedTagName().equals(activeTagFilter, ignoreCase = true) }
        }

        val dailyBuckets = scopedRecords
            .groupBy { keyFmt.format(Date(it.timestamp)) }
            .toSortedMap()
            .map { (dayKey, items) ->
                val sampleTs = items.first().timestamp
                val perTag = LinkedHashMap<String, Double>()
                items.forEach { record ->
                    val resolved = record.resolvedTagName()
                    val canonical = configuredMap[resolved.lowercase()]?.name ?: resolved
                    perTag[canonical] = (perTag[canonical] ?: 0.0) + record.amount
                }
                DailySpendBucket(
                    dayKey = dayKey,
                    dayLabel = labelFmt.format(Date(sampleTs)),
                    tagAmounts = perTag
                )
            }
            .takeLast(14)

        val topMerchants = scopedRecords
            .groupBy { it.recipient.trim().ifBlank { "Unknown" } }
            .map { (name, items) ->
                val perTag = LinkedHashMap<String, Double>()
                items.forEach { record ->
                    val resolved = record.resolvedTagName()
                    val canonical = configuredMap[resolved.lowercase()]?.name ?: resolved
                    perTag[canonical] = (perTag[canonical] ?: 0.0) + record.amount
                }
                MerchantSpend(
                    merchantName = name,
                    tagAmounts = perTag,
                    transactionCount = items.size
                )
            }
            .sortedByDescending { it.totalAmount }
            .take(8)

        val query = searchQuery.trim().lowercase()
        val ledgerRecords = if (query.isEmpty()) {
            scopedRecords
        } else {
            scopedRecords.filter {
                it.recipient.lowercase().contains(query) ||
                    it.senderId.lowercase().contains(query) ||
                    it.rawMessage.lowercase().contains(query) ||
                    it.resolvedTagName().lowercase().contains(query) ||
                    it.amount.toString().contains(query)
            }
        }

        return SpendingSummary(
            totalSpend = totalSpend,
            tagTotals = tagTotals,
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
