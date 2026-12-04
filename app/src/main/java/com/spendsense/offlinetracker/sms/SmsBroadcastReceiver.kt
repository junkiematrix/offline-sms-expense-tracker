package com.spendsense.offlinetracker.sms

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.provider.Telephony
import com.spendsense.offlinetracker.SpendSenseApp
import com.spendsense.offlinetracker.data.local.ActivityLogEntry
import com.spendsense.offlinetracker.data.local.ActivityOutcome
import com.spendsense.offlinetracker.domain.SenderMatcher
import com.spendsense.offlinetracker.worker.SmsExtractionWorker
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class SmsBroadcastReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Telephony.Sms.Intents.SMS_RECEIVED_ACTION) return

        val messages = Telephony.Sms.Intents.getMessagesFromIntent(intent)
        if (messages.isNullOrEmpty()) return

        // Concatenate multi-part SMS chunks from the same originating sender
        val groupedBodies = linkedMapOf<String, StringBuilder>()
        var latestTimestamp = System.currentTimeMillis()
        for (sms in messages) {
            val sender = (sms.displayOriginatingAddress ?: sms.originatingAddress)?.trim().orEmpty()
            val body = (sms.displayMessageBody ?: sms.messageBody).orEmpty()
            if (sender.isNotBlank() && body.isNotBlank()) {
                groupedBodies.getOrPut(sender) { StringBuilder() }.append(body)
                if (sms.timestampMillis > 0L) {
                    latestTimestamp = sms.timestampMillis
                }
            }
        }
        if (groupedBodies.isEmpty()) return

        val pendingResult = goAsync()
        val app = context.applicationContext as SpendSenseApp
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val activeSenders = app.database.trackedSenderDao().getActiveSenders()
                val txnDao = app.database.transactionDao()
                val logDao = app.database.activityLogDao()

                for ((sender, bodyBuilder) in groupedBodies) {
                    val body = bodyBuilder.toString()
                    val preview = body.trim().replace(Regex("\\s+"), " ").take(160)

                    if (activeSenders.isEmpty()) {
                        logDao.insert(
                            ActivityLogEntry(
                                timestamp = latestTimestamp,
                                source = "SMS_RECEIVER",
                                senderId = sender,
                                messagePreview = preview,
                                outcome = ActivityOutcome.IGNORED_NO_TRACKED_SENDERS,
                                details = "Ignored: No active tracked senders configured."
                            )
                        )
                        continue
                    }

                    val matched = SenderMatcher.findMatchingSender(sender, activeSenders)
                    if (matched == null) {
                        logDao.insert(
                            ActivityLogEntry(
                                timestamp = latestTimestamp,
                                source = "SMS_RECEIVER",
                                senderId = sender,
                                messagePreview = preview,
                                outcome = ActivityOutcome.IGNORED_SENDER_MISMATCH,
                                details = "Ignored: Sender '$sender' did not match any active tracked sender criteria."
                            )
                        )
                        continue
                    }

                    val hash = SenderMatcher.computeMessageHash(sender, body)
                    val recentCount = txnDao.countRecentDuplicate(
                        senderId = sender,
                        messageHash = hash,
                        sinceTimestamp = latestTimestamp - 60_000L
                    )
                    if (recentCount > 0) {
                        logDao.insert(
                            ActivityLogEntry(
                                timestamp = latestTimestamp,
                                source = "SMS_RECEIVER",
                                senderId = sender,
                                matchedSenderName = matched.displayName,
                                messagePreview = preview,
                                outcome = ActivityOutcome.IGNORED_DUPLICATE,
                                details = "Ignored: Duplicate message within 60s window."
                            )
                        )
                        continue
                    }

                    logDao.insert(
                        ActivityLogEntry(
                            timestamp = latestTimestamp,
                            source = "SMS_RECEIVER",
                            senderId = sender,
                            matchedSenderName = matched.displayName,
                            messagePreview = preview,
                            outcome = ActivityOutcome.QUEUED_FOR_AI,
                            details = "Matched sender '${matched.displayName}' (${matched.senderPattern}) -> Queued for offline extraction."
                        )
                    )

                    SmsExtractionWorker.enqueue(
                        context = context.applicationContext,
                        senderId = sender,
                        displayName = matched.displayName,
                        smsBody = body,
                        timestamp = latestTimestamp,
                        allowDemoFallback = false,
                        deduplicate = true,
                        source = "SMS_RECEIVER"
                    )
                }
            } finally {
                pendingResult.finish()
            }
        }
    }
}
