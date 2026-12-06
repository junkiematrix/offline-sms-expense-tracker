package com.spendsense.offlinetracker.sms

import com.spendsense.offlinetracker.data.local.ActivityLogDao
import com.spendsense.offlinetracker.data.local.ActivityLogEntry
import com.spendsense.offlinetracker.data.local.ActivityOutcome
import com.spendsense.offlinetracker.data.local.TrackedSenderDao
import com.spendsense.offlinetracker.data.local.TransactionDao
import com.spendsense.offlinetracker.domain.MessageDeduplicator
import com.spendsense.offlinetracker.domain.SenderMatcher

enum class IntakeDecision {
    QUEUED,
    IGNORED_NO_TRACKED_SENDERS,
    IGNORED_SENDER_MISMATCH,
    IGNORED_DUPLICATE,
    EMPTY_INPUT
}

data class IntakeResult(
    val decision: IntakeDecision,
    val matchedDisplayName: String? = null
)

/**
 * Shared intake pipeline used by SmsBroadcastReceiver, SmsInboxSyncManager,
 * and EmailAndMessageNotificationListener so every incoming message is
 * deterministically matched, deduplicated, logged to the Daily Activity Log,
 * and dispatched to WorkManager.
 */
class IncomingMessageProcessor(
    private val senderDao: TrackedSenderDao,
    private val transactionDao: TransactionDao,
    private val activityLogDao: ActivityLogDao,
    private val onEnqueueExtraction: (
        senderId: String,
        displayName: String,
        body: String,
        timestamp: Long,
        source: String
    ) -> Unit
) {
    suspend fun process(
        senderId: String,
        body: String,
        timestamp: Long,
        source: String,
        secondarySenderHint: String? = null,
        matchBodyFallback: Boolean = false
    ): IntakeResult {
        val cleanSender = senderId.trim()
        val cleanBody = body.trim()
        if (cleanSender.isEmpty() || cleanBody.isEmpty()) {
            return IntakeResult(IntakeDecision.EMPTY_INPUT)
        }

        val preview = cleanBody.replace(Regex("\\s+"), " ").take(160)
        val activeSenders = senderDao.getActiveSenders()

        if (activeSenders.isEmpty()) {
            activityLogDao.insert(
                ActivityLogEntry(
                    timestamp = timestamp,
                    source = source,
                    senderId = cleanSender,
                    messagePreview = preview,
                    outcome = ActivityOutcome.IGNORED_NO_TRACKED_SENDERS,
                    details = "Ignored ($source): No active tracked senders configured."
                )
            )
            return IntakeResult(IntakeDecision.IGNORED_NO_TRACKED_SENDERS)
        }

        val lowerBody = cleanBody.lowercase()
        val matched = SenderMatcher.findMatchingSender(cleanSender, activeSenders)
            ?: secondarySenderHint?.takeIf { it.isNotBlank() }?.let {
                SenderMatcher.findMatchingSender(it, activeSenders)
            }
            ?: if (matchBodyFallback) {
                activeSenders.firstOrNull { sender ->
                    val pattern = SenderMatcher.normalize(sender.senderPattern)
                    pattern.length >= 3 && lowerBody.contains(pattern)
                }
            } else null

        if (matched == null) {
            activityLogDao.insert(
                ActivityLogEntry(
                    timestamp = timestamp,
                    source = source,
                    senderId = cleanSender,
                    messagePreview = preview,
                    outcome = ActivityOutcome.IGNORED_SENDER_MISMATCH,
                    details = "Ignored ($source): Sender '$cleanSender' did not match any active tracked sender criteria."
                )
            )
            return IntakeResult(IntakeDecision.IGNORED_SENDER_MISMATCH)
        }

        val hash = SenderMatcher.computeMessageHash(cleanSender, cleanBody)
        val dbDuplicate = transactionDao.countByMessageHash(hash) > 0 ||
            transactionDao.countRecentDuplicate(
                senderId = cleanSender,
                messageHash = hash,
                sinceTimestamp = timestamp - DEDUP_WINDOW_MS
            ) > 0
        val inFlightDuplicate = dbDuplicate || !MessageDeduplicator.tryAcquire(hash, windowMs = DEDUP_WINDOW_MS)

        if (inFlightDuplicate) {
            activityLogDao.insert(
                ActivityLogEntry(
                    timestamp = timestamp,
                    source = source,
                    senderId = cleanSender,
                    matchedSenderName = matched.displayName,
                    messagePreview = preview,
                    outcome = ActivityOutcome.IGNORED_DUPLICATE,
                    details = "Ignored ($source): Duplicate message already queued or processed."
                )
            )
            return IntakeResult(IntakeDecision.IGNORED_DUPLICATE, matched.displayName)
        }

        activityLogDao.insert(
            ActivityLogEntry(
                timestamp = timestamp,
                source = source,
                senderId = cleanSender,
                matchedSenderName = matched.displayName,
                messagePreview = preview,
                outcome = ActivityOutcome.QUEUED_FOR_AI,
                details = "Matched '${matched.displayName}' (${matched.senderPattern}) -> Queued for offline extraction."
            )
        )

        onEnqueueExtraction(cleanSender, matched.displayName, cleanBody, timestamp, source)
        return IntakeResult(IntakeDecision.QUEUED, matched.displayName)
    }

    companion object {
        private const val DEDUP_WINDOW_MS = 120_000L
    }
}
