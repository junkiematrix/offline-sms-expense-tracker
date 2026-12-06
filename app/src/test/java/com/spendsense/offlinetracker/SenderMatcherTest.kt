package com.spendsense.offlinetracker

import com.spendsense.offlinetracker.data.local.MatchMode
import com.spendsense.offlinetracker.data.local.TrackedSender
import com.spendsense.offlinetracker.domain.SenderMatcher
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SenderMatcherTest {

    @Test
    fun `contains mode matches regardless of carrier prefix or case`() {
        val tracked = TrackedSender(
            id = 1L,
            senderPattern = "FEDBNK",
            displayName = "Federal Bank",
            matchMode = MatchMode.CONTAINS,
            isActive = true
        )

        assertTrue(SenderMatcher.matches("AD-FEDBNK", tracked))
        assertTrue(SenderMatcher.matches("vm-fedbnk-s", tracked))
        assertFalse(SenderMatcher.matches("AD-HDFCBK", tracked))
    }

    @Test
    fun `exact mode matches case-insensitively only on full sender`() {
        val tracked = TrackedSender(
            id = 2L,
            senderPattern = "AX-SCAPIA",
            displayName = "Scapia",
            matchMode = MatchMode.EXACT,
            isActive = true
        )

        assertTrue(SenderMatcher.matches("ax-scapia", tracked))
        assertFalse(SenderMatcher.matches("AX-SCAPIA-1", tracked))
    }

    @Test
    fun `inactive sender is never matched`() {
        val tracked = TrackedSender(
            id = 3L,
            senderPattern = "HDFCBK",
            displayName = "HDFC Bank",
            matchMode = MatchMode.CONTAINS,
            isActive = false
        )

        assertNull(SenderMatcher.findMatchingSender("VM-HDFCBK", listOf(tracked)))
    }

    @Test
    fun `findMatchingSender prefers active exact match over partial`() {
        val partial = TrackedSender(1L, "FEDBNK", "Federal Partial", MatchMode.CONTAINS, true)
        val exact = TrackedSender(2L, "AD-FEDBNK", "Federal Exact", MatchMode.EXACT, true)

        val matched = SenderMatcher.findMatchingSender("AD-FEDBNK", listOf(partial, exact))
        assertNotNull(matched)
        assertEquals(2L, matched?.id)
    }

    @Test
    fun `message hash deduplicates identical sms across whitespace variations`() {
        val h1 = SenderMatcher.computeMessageHash("AD-FEDBNK", "Your txn of ₹662.00  at Swiggy")
        val h2 = SenderMatcher.computeMessageHash("ad-fedbnk", "Your txn of ₹662.00 at Swiggy ")
        val h3 = SenderMatcher.computeMessageHash("AD-FEDBNK", "Your txn of ₹700.00 at Swiggy")

        assertEquals(h1, h2)
        assertNotEquals(h1, h3)
    }

    @Test
    fun `message hash strips notification sender prefix so SMS and RCS match`() {
        val smsHash = SenderMatcher.computeMessageHash(
            "TX-FEDSCP-S",
            "Your txn of ₹722.00 at Swiggy on your Scapia Federal RuPay credit card earned you 5% rewards!"
        )
        val rcsNotifHash = SenderMatcher.computeMessageHash(
            "TX-FEDSCP-S",
            "TX-FEDSCP-S — Your txn of ₹722.00 at Swiggy on your Scapia Federal RuPay credit card earned you 5% rewards!"
        )

        assertEquals(smsHash, rcsNotifHash)
    }
}
