package com.spendsense.offlinetracker.worker

import android.content.Context
import androidx.core.app.NotificationCompat
import androidx.work.CoroutineWorker
import androidx.work.Data
import androidx.work.ExistingWorkPolicy
import androidx.work.ForegroundInfo
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.spendsense.offlinetracker.SpendSenseApp
import com.spendsense.offlinetracker.ai.SlmExtractionOutcome
import com.spendsense.offlinetracker.ai.TransactionJsonParser
import com.spendsense.offlinetracker.data.local.ActivityLogEntry
import com.spendsense.offlinetracker.data.local.ActivityOutcome
import com.spendsense.offlinetracker.data.local.TransactionCategory
import com.spendsense.offlinetracker.data.local.TransactionRecord
import com.spendsense.offlinetracker.domain.SenderMatcher
import com.spendsense.offlinetracker.notifications.NotificationHelper

class SmsExtractionWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun getForegroundInfo(): ForegroundInfo {
        NotificationHelper.ensureChannels(applicationContext)
        val notification = NotificationCompat.Builder(
            applicationContext,
            NotificationHelper.CHANNEL_TRANSACTIONS
        )
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle("Analyzing message offline")
            .setContentText("Extracting transaction details on-device...")
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setOngoing(true)
            .build()
        return ForegroundInfo(FOREGROUND_NOTIFICATION_ID, notification)
    }

    override suspend fun doWork(): Result {
        val senderId = inputData.getString(KEY_SENDER_ID).orEmpty()
        val displayName = inputData.getString(KEY_DISPLAY_NAME).orEmpty().ifBlank { senderId }
        val rawBody = inputData.getString(KEY_SMS_BODY).orEmpty()
        val timestamp = inputData.getLong(KEY_TIMESTAMP, System.currentTimeMillis())
        val allowDemoFallback = inputData.getBoolean(KEY_ALLOW_DEMO_FALLBACK, false)
        val deduplicate = inputData.getBoolean(KEY_DEDUPLICATE, true)
        val source = inputData.getString(KEY_SOURCE).orEmpty().ifBlank { "SMS_RECEIVER" }

        if (senderId.isBlank() || rawBody.isBlank()) {
            return Result.failure()
        }

        val app = applicationContext as SpendSenseApp
        val dao = app.database.transactionDao()
        val logDao = app.database.activityLogDao()
        val messageHash = SenderMatcher.computeMessageHash(senderId, rawBody)
        val preview = rawBody.trim().replace(Regex("\\s+"), " ").take(160)

        if (deduplicate) {
            val recent = dao.countRecentDuplicate(
                senderId = senderId,
                messageHash = messageHash,
                sinceTimestamp = timestamp - DEDUP_WINDOW_MS
            )
            if (recent > 0) {
                logDao.insert(
                    ActivityLogEntry(
                        timestamp = System.currentTimeMillis(),
                        source = source,
                        senderId = senderId,
                        matchedSenderName = displayName,
                        messagePreview = preview,
                        outcome = ActivityOutcome.IGNORED_DUPLICATE,
                        details = "Skipped duplicate transaction inside worker."
                    )
                )
                return Result.success()
            }
        }

        val useGpu = app.preferences.state.value.useGpuBackend
        val outcome = app.slmManager.extractTransaction(
            smsSender = senderId,
            smsBody = rawBody,
            useGpu = useGpu,
            releaseAfterInference = false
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
                logDao.insert(
                    ActivityLogEntry(
                        timestamp = System.currentTimeMillis(),
                        source = source,
                        senderId = senderId,
                        matchedSenderName = displayName,
                        messagePreview = preview,
                        outcome = ActivityOutcome.DISCARDED_NON_TRANSACTION,
                        details = "Processed by AI: Classified as OTP/Promo/Non-transaction -> Silently discarded."
                    )
                )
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
                        logDao.insert(
                            ActivityLogEntry(
                                timestamp = System.currentTimeMillis(),
                                source = source,
                                senderId = senderId,
                                matchedSenderName = displayName,
                                messagePreview = preview,
                                outcome = ActivityOutcome.DISCARDED_NON_TRANSACTION,
                                details = "Demo parser classified message as non-transaction."
                            )
                        )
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
            if (deduplicate) {
                val exactExists = dao.countByMessageHash(messageHash) > 0
                val similarExists = recordToSave.amount > 0.0 && dao.countRecentSimilarTransaction(
                    amount = recordToSave.amount,
                    recipient = recordToSave.recipient,
                    sinceTimestamp = timestamp - DEDUP_WINDOW_MS
                ) > 0
                if (exactExists || similarExists) {
                    val formatted = NotificationHelper.formatCurrency(recordToSave.amount, recordToSave.currency)
                    logDao.insert(
                        ActivityLogEntry(
                            timestamp = System.currentTimeMillis(),
                            source = source,
                            senderId = senderId,
                            matchedSenderName = displayName,
                            messagePreview = preview,
                            outcome = ActivityOutcome.IGNORED_DUPLICATE,
                            details = "Ignored duplicate transaction ($formatted at ${recordToSave.recipient}) already recorded."
                        )
                    )
                    return Result.success()
                }
            }

            val insertedId = dao.insert(recordToSave)
            val saved = recordToSave.copy(id = insertedId)
            NotificationHelper.showTransactionReadyNotification(
                context = applicationContext,
                record = saved,
                senderDisplayName = displayName
            )

            val logOutcome = if (saved.category == TransactionCategory.NEEDS_REVIEW) {
                ActivityOutcome.NEEDS_REVIEW
            } else {
                ActivityOutcome.PROCESSED_TRANSACTION
            }
            val logDetails = if (saved.category == TransactionCategory.NEEDS_REVIEW) {
                val why = if (outcome is SlmExtractionOutcome.ModelMissing) {
                    "No .litertlm model downloaded yet"
                } else if (outcome is SlmExtractionOutcome.NeedsReview) {
                    outcome.reason
                } else {
                    "Requires manual review"
                }
                "Saved for Manual Review ($why) -> Notification sent."
            } else {
                val formatted = NotificationHelper.formatCurrency(saved.amount, saved.currency)
                val suffix = (outcome as? SlmExtractionOutcome.Transaction)?.note?.let { " ($it)" }.orEmpty()
                "Decoded $formatted at ${saved.recipient}$suffix -> Notification sent (Awaiting Home/Me/Ignore)."
            }
            logDao.insert(
                ActivityLogEntry(
                    timestamp = System.currentTimeMillis(),
                    source = source,
                    senderId = senderId,
                    matchedSenderName = displayName,
                    messagePreview = preview,
                    outcome = logOutcome,
                    details = logDetails
                )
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
        const val KEY_SOURCE = "source"
        const val KEY_RESULT_TRANSACTION_ID = "result_transaction_id"
        private const val DEDUP_WINDOW_MS = 120_000L
        private const val FOREGROUND_NOTIFICATION_ID = 9001

        fun enqueue(
            context: Context,
            senderId: String,
            displayName: String,
            smsBody: String,
            timestamp: Long,
            allowDemoFallback: Boolean = false,
            deduplicate: Boolean = true,
            source: String = "SMS_RECEIVER"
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
                .putString(KEY_SOURCE, source)
                .build()

            val request = OneTimeWorkRequestBuilder<SmsExtractionWorker>()
                .setInputData(input)
                .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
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
