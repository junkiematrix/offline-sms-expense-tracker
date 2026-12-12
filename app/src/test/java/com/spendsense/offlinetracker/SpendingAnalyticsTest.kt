package com.spendsense.offlinetracker

import com.spendsense.offlinetracker.data.local.ExpenseTag
import com.spendsense.offlinetracker.data.local.TagColors
import com.spendsense.offlinetracker.data.local.TransactionCategory
import com.spendsense.offlinetracker.data.local.TransactionRecord
import com.spendsense.offlinetracker.domain.SpendingAnalytics
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SpendingAnalyticsTest {

    @Test
    fun `summarize excludes IGNORED PENDING and NEEDS_REVIEW from totals and ledger`() {
        val now = 1_700_000_000_000L
        val records = listOf(
            TransactionRecord(
                id = 1,
                senderId = "AD-FEDBNK",
                rawMessage = "Swiggy ₹662",
                messageHash = "h1",
                amount = 662.0,
                recipient = "Swiggy",
                category = TransactionCategory.ME,
                timestamp = now - 10_000L
            ),
            TransactionRecord(
                id = 2,
                senderId = "VM-HDFCBK",
                rawMessage = "Groceries ₹1338",
                messageHash = "h2",
                amount = 1338.0,
                recipient = "BigBasket",
                category = TransactionCategory.HOME,
                timestamp = now - 5_000L
            ),
            TransactionRecord(
                id = 3,
                senderId = "AD-FEDBNK",
                rawMessage = "Ignored ₹5000",
                messageHash = "h3",
                amount = 5000.0,
                recipient = "TestIgnore",
                category = TransactionCategory.IGNORED,
                timestamp = now - 2_000L
            ),
            TransactionRecord(
                id = 4,
                senderId = "AD-FEDBNK",
                rawMessage = "Pending ₹900",
                messageHash = "h4",
                amount = 900.0,
                recipient = "Uber",
                category = TransactionCategory.PENDING,
                timestamp = now - 1_000L
            ),
            TransactionRecord(
                id = 5,
                senderId = "AD-FEDBNK",
                rawMessage = "Review ₹200",
                messageHash = "h5",
                amount = 200.0,
                recipient = "Unknown",
                category = TransactionCategory.NEEDS_REVIEW,
                timestamp = now - 500L
            )
        )

        val summary = SpendingAnalytics.summarize(
            allRecords = records,
            startMillis = now - 60_000L,
            endMillis = now
        )

        assertEquals(2000.0, summary.totalSpend, 0.001)
        assertEquals(1338.0, summary.homeTotal, 0.001)
        assertEquals(662.0, summary.meTotal, 0.001)
        assertEquals(66.9f, summary.homePercent, 0.2f)
        assertEquals(33.1f, summary.mePercent, 0.2f)
        assertEquals(2, summary.transactionCount)
        assertFalse(summary.filteredTransactions.any { it.category == TransactionCategory.IGNORED })
        assertFalse(summary.topMerchants.any { it.merchantName == "TestIgnore" })
    }

    @Test
    fun `merchant scope and search filter work accurately`() {
        val now = 1_700_000_000_000L
        val records = listOf(
            TransactionRecord(1, "AD-FEDBNK", "Swiggy", "a", 662.0, "INR", "Swiggy", TransactionCategory.ME, now),
            TransactionRecord(2, "VM-HDFCBK", "Rent", "b", 12000.0, "INR", "Landlord", TransactionCategory.HOME, now)
        )

        val meOnly = SpendingAnalytics.summarize(
            allRecords = records,
            startMillis = now - 1_000L,
            endMillis = now + 1_000L,
            selectedTagFilter = TransactionCategory.TAG_ME,
            searchQuery = "swiggy"
        )

        assertEquals(1, meOnly.topMerchants.size)
        assertEquals("Swiggy", meOnly.topMerchants.first().merchantName)
        assertEquals(1, meOnly.filteredTransactions.size)
        assertEquals(662.0, meOnly.filteredTransactions.first().amount, 0.001)
    }

    @Test
    fun `custom tags Mom and Dad calculate shares and filter cleanly`() {
        val now = 1_700_000_000_000L
        val configuredTags = listOf(
            ExpenseTag(id = 1, name = "Home", colorHex = TagColors.HOME_COLOR, isDefault = true, sortOrder = 0),
            ExpenseTag(id = 2, name = "Me", colorHex = TagColors.ME_COLOR, isDefault = true, sortOrder = 1),
            ExpenseTag(id = 3, name = "Mom", colorHex = TagColors.PRESETS[2], isDefault = false, sortOrder = 2),
            ExpenseTag(id = 4, name = "Dad", colorHex = TagColors.PRESETS[3], isDefault = false, sortOrder = 3)
        )
        val records = listOf(
            TransactionRecord(
                id = 1, senderId = "HDFC", rawMessage = "Pharmacy", messageHash = "h1",
                amount = 1000.0, recipient = "Apollo", category = TransactionCategory.CUSTOM,
                timestamp = now - 5_000L, tagName = "Mom"
            ),
            TransactionRecord(
                id = 2, senderId = "HDFC", rawMessage = "Fuel", messageHash = "h2",
                amount = 2000.0, recipient = "Shell", category = TransactionCategory.CUSTOM,
                timestamp = now - 4_000L, tagName = "Dad"
            ),
            TransactionRecord(
                id = 3, senderId = "FED", rawMessage = "Milk", messageHash = "h3",
                amount = 500.0, recipient = "BigBasket", category = TransactionCategory.HOME,
                timestamp = now - 3_000L, tagName = "Home"
            ),
            TransactionRecord(
                id = 4, senderId = "FED", rawMessage = "Coffee", messageHash = "h4",
                amount = 500.0, recipient = "Blue Tokai", category = TransactionCategory.ME,
                timestamp = now - 2_000L, tagName = "Me"
            )
        )

        val summary = SpendingAnalytics.summarize(
            allRecords = records,
            startMillis = now - 60_000L,
            endMillis = now,
            configuredTags = configuredTags
        )

        assertEquals(4000.0, summary.totalSpend, 0.001)
        assertEquals(4, summary.tagTotals.size)
        assertEquals(1000.0, summary.amountForTag("Mom"), 0.001)
        assertEquals(2000.0, summary.amountForTag("Dad"), 0.001)
        assertEquals(25.0f, summary.percentForTag("Mom"), 0.1f)
        assertEquals(50.0f, summary.percentForTag("Dad"), 0.1f)

        val momFiltered = SpendingAnalytics.summarize(
            allRecords = records,
            startMillis = now - 60_000L,
            endMillis = now,
            configuredTags = configuredTags,
            selectedTagFilter = "Mom"
        )
        assertEquals(1, momFiltered.filteredTransactions.size)
        assertEquals("Apollo", momFiltered.filteredTransactions.single().recipient)
        assertTrue(momFiltered.topMerchants.single().merchantName == "Apollo")
    }
}
