package com.spendsense.offlinetracker.worker

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.Data
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.spendsense.offlinetracker.SpendSenseApp
import com.spendsense.offlinetracker.ai.SlmExtractionOutcome
import com.spendsense.offlinetracker.ai.TransactionJsonParser
import com.spendsense.offlinetracker.data.local.TransactionCategory
import com.spendsense.offlinetracker.data.local.TransactionRecord
import com.spendsense.offlinetracker.domain.SenderMatcher
import com.spendsense.offlinetracker.notifications.NotificationHelper

class SmsExtractionWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val senderId = inputData.getString(KEY_SENDER_ID).orEmpty()
        val displayName = inputData.getString(KEY_DISPLAY_NAME).orEmpty().ifBlank { senderId }
        val rawBody = inputData.getString(KEY_SMS_BODY).orEmpty()
        val timestamp = inputData.getLong(KEY_TIMESTAMP, System.currentTimeMillis())
        val allowDemoFallback = inputData.getBoolean(KEY_ALLOW_DEMO_FALLBACK, false)
        val deduplicate = inputData.getBoolean(KEY_DEDUPLICATE, true)

        if (senderId.isBlank() || rawBody.isBlank()) {
            return Result.failure()
        }

        val app = applicationContext as SpendSenseApp
        val dao = app.database.transactionDao()
        val messageHash = SenderMatcher.computeMessageHash(senderId, rawBody)

        if (deduplicate) {
            val recent = dao.countRecentDuplicate(
                senderId = senderId,
                messageHash = messageHash,
                sinceTimestamp = timestamp - DEDUP_WINDOW_MS
            )
            if (recent > 0) {
                return Result.success()
            }
        }

        val useGpu = app.preferences.state.value.useGpuBackend
        val outcome = app.slmManager.extractTransaction(
            smsSender = senderId,
            smsBody = rawBody,
            useGpu = useGpu,
            releaseAfterInference = true
        )

        val recordToSave: TransactionRecord? = when (outcome) {
            is SlmExtractionOutcome.Transaction -> {
                TransactionRecord(
                    senderId = senderId,
                    rawMessage = rawBody,
                    messageHash = messageHash,
                    amount = outcome.data.amount,
                    currency = outcome.data.currency,
                    recipient = outcome.data.recipient,
                    category = TransactionCategory.PENDING,
                    timestamp = timestamp
                )
            }
            is SlmExtractionOutcome.NotTransaction -> {
                // Silently discard OTPs, promos, and balance inquiries
                null
            }
            is SlmExtractionOutcome.NeedsReview -> {
                TransactionRecord(
                    senderId = senderId,
                    rawMessage = rawBody,
                    messageHash = messageHash,
                    amount = 0.0,
                    currency = "INR",
                    recipient = displayName,
                    category = TransactionCategory.NEEDS_REVIEW,
                    timestamp = timestamp
                )
            }
            is SlmExtractionOutcome.ModelMissing -> {
                if (allowDemoFallback) {
                    val demo = TransactionJsonParser.deterministicDemoFallback(rawBody)
                    if (demo != null) {
                        TransactionRecord(
                            senderId = senderId,
                            rawMessage = rawBody,
                            messageHash = messageHash,
                            amount = demo.amount,
                            currency = demo.currency,
                            recipient = demo.recipient,
                            category = TransactionCategory.PENDING,
                            timestamp = timestamp
                        )
                    } else {
                        null
                    }
                } else {
                    TransactionRecord(
                        senderId = senderId,
                        rawMessage = rawBody,
                        messageHash = messageHash,
                        amount = 0.0,
                        currency = "INR",
                        recipient = displayName,
                        category = TransactionCategory.NEEDS_REVIEW,
                        timestamp = timestamp
                    )
                }
            }
        }

        if (recordToSave != null) {
            val insertedId = dao.insert(recordToSave)
            val saved = recordToSave.copy(id = insertedId)
            NotificationHelper.showTransactionReadyNotification(
                context = applicationContext,
                record = saved,
                senderDisplayName = displayName
            )
            return Result.success(
                Data.Builder()
                    .putLong(KEY_RESULT_TRANSACTION_ID, insertedId)
                    .build()
            )
        }

        return Result.success()
    }

    companion object {
        const val KEY_SENDER_ID = "sender_id"
        const val KEY_DISPLAY_NAME = "display_name"
        const val KEY_SMS_BODY = "sms_body"
        const val KEY_TIMESTAMP = "timestamp"
        const val KEY_ALLOW_DEMO_FALLBACK = "allow_demo_fallback"
        const val KEY_DEDUPLICATE = "deduplicate"
        const val KEY_RESULT_TRANSACTION_ID = "result_transaction_id"
        private const val DEDUP_WINDOW_MS = 60_000L

        fun enqueue(
            context: Context,
            senderId: String,
            displayName: String,
            smsBody: String,
            timestamp: Long,
            allowDemoFallback: Boolean = false,
            deduplicate: Boolean = true
        ): String {
            val messageHash = SenderMatcher.computeMessageHash(senderId, smsBody)
            val uniqueName = if (deduplicate) "sms_extract_$messageHash" else "sms_test_${System.nanoTime()}"

            val input = Data.Builder()
                .putString(KEY_SENDER_ID, senderId)
                .putString(KEY_DISPLAY_NAME, displayName)
                .putString(KEY_SMS_BODY, smsBody)
                .putLong(KEY_TIMESTAMP, timestamp)
                .putBoolean(KEY_ALLOW_DEMO_FALLBACK, allowDemoFallback)
                .putBoolean(KEY_DEDUPLICATE, deduplicate)
                .build()

            val request = OneTimeWorkRequestBuilder<SmsExtractionWorker>()
                .setInputData(input)
                .build()

            WorkManager.getInstance(context).enqueueUniqueWork(
                uniqueName,
                ExistingWorkPolicy.KEEP,
                request
            )
            return uniqueName
        }
    }
}
