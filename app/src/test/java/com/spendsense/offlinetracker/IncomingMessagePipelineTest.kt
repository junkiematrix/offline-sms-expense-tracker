package com.spendsense.offlinetracker

import com.spendsense.offlinetracker.ai.TransactionJsonParser
import com.spendsense.offlinetracker.data.local.ActivityLogDao
import com.spendsense.offlinetracker.data.local.ActivityLogEntry
import com.spendsense.offlinetracker.data.local.ActivityOutcome
import com.spendsense.offlinetracker.data.local.MatchMode
import com.spendsense.offlinetracker.data.local.TrackedSender
import com.spendsense.offlinetracker.data.local.TrackedSenderDao
import com.spendsense.offlinetracker.data.local.TransactionCategory
import com.spendsense.offlinetracker.data.local.TransactionDao
import com.spendsense.offlinetracker.data.local.TransactionRecord
import com.spendsense.offlinetracker.domain.MessageDeduplicator
import com.spendsense.offlinetracker.domain.SenderMatcher
import com.spendsense.offlinetracker.domain.SpendingAnalytics
import com.spendsense.offlinetracker.notifications.NotificationHelper
import com.spendsense.offlinetracker.sms.IncomingMessageProcessor
import com.spendsense.offlinetracker.sms.IntakeDecision
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class IncomingMessagePipelineTest {

    private lateinit var senderDao: InMemoryTrackedSenderDao
    private lateinit var transactionDao: InMemoryTransactionDao
    private lateinit var activityLogDao: InMemoryActivityLogDao
    private val enqueuedJobs = mutableListOf<EnqueuedJob>()
    private val pushedNotifications = mutableListOf<String>()

    private data class EnqueuedJob(
        val senderId: String,
        val displayName: String,
        val body: String,
        val timestamp: Long,
        val source: String
    )

    @Before
    fun setup() {
        MessageDeduplicator.clearForTesting()
        senderDao = InMemoryTrackedSenderDao()
        transactionDao = InMemoryTransactionDao()
        activityLogDao = InMemoryActivityLogDao()
        enqueuedJobs.clear()
        pushedNotifications.clear()
    }

    private fun createProcessor(): IncomingMessageProcessor =
        IncomingMessageProcessor(
            senderDao = senderDao,
            transactionDao = transactionDao,
            activityLogDao = activityLogDao,
            onEnqueueExtraction = { senderId, displayName, body, ts, source ->
                enqueuedJobs.add(EnqueuedJob(senderId, displayName, body, ts, source))
            }
        )

    @Test
    fun `matched incoming SMS immediately triggers extraction and notification push payload`() = runBlocking {
        senderDao.insert(
            TrackedSender(
                senderPattern = "8111854510",
                displayName = "Federal Bank",
                matchMode = MatchMode.CONTAINS,
                isActive = true
            )
        )

        val sms =
            "Your txn of 501.00 at Amazon India on your Scapia Federal RuPay credit card earned you 5% rewards! Not you? Call 18002961199. - Federal Bank"
        val now = System.currentTimeMillis()
        val processor = createProcessor()

        val result = processor.process(
            senderId = "+918111854510",
            body = sms,
            timestamp = now,
            source = "SMS_RECEIVER"
        )

        assertEquals(IntakeDecision.QUEUED, result.decision)
        assertEquals(1, enqueuedJobs.size)
        assertEquals(ActivityOutcome.QUEUED_FOR_AI, activityLogDao.entries.last().outcome)

        // Simulate worker running immediately after enqueue
        val job = enqueuedJobs.single()
        val extracted = TransactionJsonParser.extractTransactionFallback(job.body)
        assertNotNull(extracted)

        val record = TransactionRecord(
            senderId = job.senderId,
            rawMessage = job.body,
            messageHash = SenderMatcher.computeMessageHash(job.senderId, job.body),
            amount = extracted!!.amount,
            currency = extracted.currency,
            recipient = extracted.recipient,
            category = TransactionCategory.PENDING,
            timestamp = job.timestamp
        )
        val savedId = transactionDao.insert(record)
        assertTrue(savedId > 0L)

        val formatted = NotificationHelper.formatCurrency(record.amount, record.currency)
        val notifBody = "$formatted at ${record.recipient} from ${job.displayName}. Tap to confirm."
        pushedNotifications.add(notifBody)
        activityLogDao.insert(
            ActivityLogEntry(
                timestamp = now,
                source = job.source,
                senderId = job.senderId,
                matchedSenderName = job.displayName,
                messagePreview = job.body.take(160),
                outcome = ActivityOutcome.PROCESSED_TRANSACTION,
                details = "Decoded $formatted at ${record.recipient} -> Notification sent."
            )
        )

        assertEquals(1, pushedNotifications.size)
        assertTrue(pushedNotifications.single().contains("501.00"))
        assertTrue(pushedNotifications.single().contains("Amazon India"))

        // Confirm as ME and verify SpendingAnalytics picks it up
        transactionDao.update(record.copy(id = savedId, category = TransactionCategory.ME))
        val summary = SpendingAnalytics.summarize(
            allRecords = transactionDao.allRecords(),
            startMillis = now - 60_000L,
            endMillis = now + 60_000L
        )
        assertEquals(501.00, summary.totalSpend, 0.001)
        assertEquals(501.00, summary.meTotal, 0.001)
        assertEquals(1, summary.transactionCount)
    }

    @Test
    fun `unmatched sender is logged as IGNORED_SENDER_MISMATCH and never triggers worker`() = runBlocking {
        senderDao.insert(
            TrackedSender(
                senderPattern = "FEDBNK",
                displayName = "Federal Bank",
                matchMode = MatchMode.CONTAINS,
                isActive = true
            )
        )

        val processor = createProcessor()
        val result = processor.process(
            senderId = "VM-LGCARE-S",
            body = "Dear Customer, your LG service request is complete.",
            timestamp = System.currentTimeMillis(),
            source = "INBOX_SYNC"
        )

        assertEquals(IntakeDecision.IGNORED_SENDER_MISMATCH, result.decision)
        assertEquals(0, enqueuedJobs.size)
        assertEquals(ActivityOutcome.IGNORED_SENDER_MISMATCH, activityLogDao.entries.single().outcome)
    }

    @Test
    fun `no tracked senders logs IGNORED_NO_TRACKED_SENDERS`() = runBlocking {
        val processor = createProcessor()
        val result = processor.process(
            senderId = "AD-FEDBNK",
            body = "Your txn of ₹662.00 at Swiggy...",
            timestamp = System.currentTimeMillis(),
            source = "SMS_RECEIVER"
        )

        assertEquals(IntakeDecision.IGNORED_NO_TRACKED_SENDERS, result.decision)
        assertEquals(0, enqueuedJobs.size)
        assertEquals(ActivityOutcome.IGNORED_NO_TRACKED_SENDERS, activityLogDao.entries.single().outcome)
    }

    @Test
    fun `duplicate incoming SMS within 60s window is deduplicated and logged`() = runBlocking {
        senderDao.insert(TrackedSender(senderPattern = "FEDBNK", displayName = "Federal Bank"))
        val now = System.currentTimeMillis()
        val sms = "Your txn of ₹662.00 at Swiggy on your Scapia Federal Visa credit card"
        transactionDao.insert(
            TransactionRecord(
                senderId = "AD-FEDBNK",
                rawMessage = sms,
                messageHash = SenderMatcher.computeMessageHash("AD-FEDBNK", sms),
                amount = 662.0,
                recipient = "Swiggy",
                category = TransactionCategory.PENDING,
                timestamp = now - 5_000L
            )
        )

        val processor = createProcessor()
        val result = processor.process(
            senderId = "AD-FEDBNK",
            body = sms,
            timestamp = now,
            source = "SMS_RECEIVER"
        )

        assertEquals(IntakeDecision.IGNORED_DUPLICATE, result.decision)
        assertEquals(0, enqueuedJobs.size)
        assertEquals(ActivityOutcome.IGNORED_DUPLICATE, activityLogDao.entries.single().outcome)
    }

    @Test
    fun `email notification with secondary hint matches bank sender via body fallback`() = runBlocking {
        senderDao.insert(TrackedSender(senderPattern = "Federal Bank", displayName = "Federal Bank"))
        val processor = createProcessor()

        val result = processor.process(
            senderId = "Transaction Alert",
            body = "Transaction Alert — Your txn of 501.00 at Amazon India on your Scapia Federal Bank card",
            timestamp = System.currentTimeMillis(),
            source = "EMAIL_NOTIF",
            secondarySenderHint = "alerts@federalbank.co.in",
            matchBodyFallback = true
        )

        assertEquals(IntakeDecision.QUEUED, result.decision)
        assertEquals(1, enqueuedJobs.size)
        assertEquals("EMAIL_NOTIF", enqueuedJobs.single().source)
    }

    @Test
    fun `in-flight SMS blocks simultaneous RCS notification for exact same 722 Swiggy txn`() = runBlocking {
        senderDao.insert(TrackedSender(senderPattern = "TX-FEDSCP-S", displayName = "TX-FEDSCP-S"))
        val now = System.currentTimeMillis()
        val body =
            "Your txn of ₹722.00 at Swiggy on your Scapia Federal RuPay credit card earned you 5% rewards! Not you? Call 18002961199. - Federal Bank"
        val processor = createProcessor()

        // 1. SMS_RECEIVER arrives first (before worker inserts into TransactionDao)
        val smsRes = processor.process(
            senderId = "TX-FEDSCP-S",
            body = body,
            timestamp = now,
            source = "SMS_RECEIVER"
        )
        assertEquals(IntakeDecision.QUEUED, smsRes.decision)

        // 2. RCS_NOTIF arrives 10s later while SMS worker is still in-flight
        val rcsRes = processor.process(
            senderId = "TX-FEDSCP-S",
            body = "TX-FEDSCP-S — $body",
            timestamp = now + 10_000L,
            source = "RCS_NOTIF"
        )
        assertEquals(IntakeDecision.IGNORED_DUPLICATE, rcsRes.decision)
        assertEquals(1, enqueuedJobs.size)
        assertEquals(ActivityOutcome.IGNORED_DUPLICATE, activityLogDao.entries.last().outcome)
    }
}

private class InMemoryTrackedSenderDao : TrackedSenderDao {
    private val items = mutableListOf<TrackedSender>()
    private val flow = MutableStateFlow<List<TrackedSender>>(emptyList())
    private var nextId = 1L

    override fun observeAll(): Flow<List<TrackedSender>> = flow
    override suspend fun getActiveSenders(): List<TrackedSender> = items.filter { it.isActive }
    override suspend fun findByPattern(pattern: String): TrackedSender? =
        items.firstOrNull { it.senderPattern.equals(pattern, ignoreCase = true) }

    override suspend fun insert(sender: TrackedSender): Long {
        val withId = if (sender.id == 0L) sender.copy(id = nextId++) else sender
        items.add(withId)
        flow.value = items.toList()
        return withId.id
    }

    override suspend fun insertAll(senders: List<TrackedSender>): List<Long> =
        senders.map { insert(it) }

    override suspend fun update(sender: TrackedSender) {
        val idx = items.indexOfFirst { it.id == sender.id }
        if (idx >= 0) items[idx] = sender
        flow.value = items.toList()
    }

    override suspend fun deleteById(id: Long) {
        items.removeAll { it.id == id }
        flow.value = items.toList()
    }
}

private class InMemoryTransactionDao : TransactionDao {
    private val items = mutableListOf<TransactionRecord>()
    private val flow = MutableStateFlow<List<TransactionRecord>>(emptyList())
    private var nextId = 1L

    fun allRecords(): List<TransactionRecord> = items.toList()

    override fun observeConfirmed(): Flow<List<TransactionRecord>> =
        flow.map { list -> list.filter { it.category == TransactionCategory.HOME || it.category == TransactionCategory.ME } }

    override fun observePendingAndReview(): Flow<List<TransactionRecord>> =
        flow.map { list -> list.filter { it.category == TransactionCategory.PENDING || it.category == TransactionCategory.NEEDS_REVIEW } }

    override fun observeById(id: Long): Flow<TransactionRecord?> =
        flow.map { list -> list.firstOrNull { it.id == id } }

    override suspend fun getById(id: Long): TransactionRecord? = items.firstOrNull { it.id == id }

    override suspend fun insert(record: TransactionRecord): Long {
        val withId = if (record.id == 0L) record.copy(id = nextId++) else record
        items.add(withId)
        flow.value = items.toList()
        return withId.id
    }

    override suspend fun update(record: TransactionRecord) {
        val idx = items.indexOfFirst { it.id == record.id }
        if (idx >= 0) items[idx] = record
        flow.value = items.toList()
    }

    override suspend fun deleteById(id: Long) {
        items.removeAll { it.id == id }
        flow.value = items.toList()
    }

    override suspend fun countRecentDuplicate(senderId: String, messageHash: String, sinceTimestamp: Long): Int =
        items.count { it.senderId == senderId && it.messageHash == messageHash && it.timestamp >= sinceTimestamp }

    override suspend fun countByMessageHash(messageHash: String): Int =
        items.count { it.messageHash == messageHash }

    override suspend fun findByMessageHash(messageHash: String): TransactionRecord? =
        items.firstOrNull { it.messageHash == messageHash }

    override suspend fun countRecentSimilarTransaction(
        amount: Double,
        recipient: String,
        sinceTimestamp: Long
    ): Int = items.count {
        kotlin.math.abs(it.amount - amount) < 0.01 &&
            it.recipient.trim().equals(recipient.trim(), ignoreCase = true) &&
            it.timestamp >= sinceTimestamp
    }

    override suspend fun getUnsyncedConfirmed(): List<TransactionRecord> =
        items.filter { (it.category == TransactionCategory.HOME || it.category == TransactionCategory.ME) && !it.isSyncedToCloud }

    override suspend fun markSynced(ids: List<Long>) {
        ids.forEach { id ->
            val idx = items.indexOfFirst { it.id == id }
            if (idx >= 0) items[idx] = items[idx].copy(isSyncedToCloud = true)
        }
        flow.value = items.toList()
    }
}

private class InMemoryActivityLogDao : ActivityLogDao {
    val entries = mutableListOf<ActivityLogEntry>()
    private val flow = MutableStateFlow<List<ActivityLogEntry>>(emptyList())
    private var nextId = 1L

    override fun observeRecent(limit: Int): Flow<List<ActivityLogEntry>> = flow

    override suspend fun getBySenderSince(senderId: String, sinceTimestamp: Long): List<ActivityLogEntry> =
        entries.filter { it.senderId.equals(senderId, ignoreCase = true) && it.timestamp >= sinceTimestamp }
            .sortedBy { it.timestamp }

    override suspend fun insert(entry: ActivityLogEntry): Long {
        val withId = if (entry.id == 0L) entry.copy(id = nextId++) else entry
        entries.add(withId)
        flow.value = entries.reversed()
        return withId.id
    }

    override suspend fun clearAll() {
        entries.clear()
        flow.value = emptyList()
    }
}
