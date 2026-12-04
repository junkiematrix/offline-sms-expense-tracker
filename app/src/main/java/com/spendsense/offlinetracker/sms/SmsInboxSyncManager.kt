package com.spendsense.offlinetracker.sms

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.provider.Telephony
import androidx.core.content.ContextCompat
import com.spendsense.offlinetracker.data.local.ActivityLogDao
import com.spendsense.offlinetracker.data.local.TrackedSenderDao
import com.spendsense.offlinetracker.data.local.TransactionDao
import com.spendsense.offlinetracker.data.preferences.AppPreferences
import com.spendsense.offlinetracker.worker.SmsExtractionWorker
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Catch-up inbox scanner that detects recent SMS in content://sms/inbox
 * that may have been missed while the app was terminated or OEM-restricted.
 */
class SmsInboxSyncManager(
    private val context: Context,
    private val preferences: AppPreferences,
    private val senderDao: TrackedSenderDao,
    private val transactionDao: TransactionDao,
    private val activityLogDao: ActivityLogDao
) {
    private val mutex = Mutex()

    suspend fun syncRecentInbox(lookbackHoursOnFirstRun: Long = 12L): Int = mutex.withLock {
        withContext(Dispatchers.IO) {
            val readGranted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.READ_SMS
            ) == PackageManager.PERMISSION_GRANTED
            if (!readGranted) return@withContext 0

            val now = System.currentTimeMillis()
            val lastSync = preferences.getLastInboxSyncAt()
            val since = if (lastSync > 0L) {
                lastSync
            } else {
                now - lookbackHoursOnFirstRun * 3_600_000L
            }

            var enqueuedCount = 0
            var newestTimestamp = since
            val processor = IncomingMessageProcessor(
                senderDao = senderDao,
                transactionDao = transactionDao,
                activityLogDao = activityLogDao,
                onEnqueueExtraction = { senderId, displayName, body, ts, source ->
                    SmsExtractionWorker.enqueue(
                        context = context.applicationContext,
                        senderId = senderId,
                        displayName = displayName,
                        smsBody = body,
                        timestamp = ts,
                        allowDemoFallback = false,
                        deduplicate = true,
                        source = source
                    )
                }
            )

            runCatching {
                val projection = arrayOf(
                    Telephony.Sms.ADDRESS,
                    Telephony.Sms.BODY,
                    Telephony.Sms.DATE
                )
                context.contentResolver.query(
                    Telephony.Sms.Inbox.CONTENT_URI,
                    projection,
                    "${Telephony.Sms.DATE} > ?",
                    arrayOf(since.toString()),
                    "${Telephony.Sms.DATE} ASC"
                )?.use { cursor ->
                    val addrIdx = cursor.getColumnIndex(Telephony.Sms.ADDRESS)
                    val bodyIdx = cursor.getColumnIndex(Telephony.Sms.BODY)
                    val dateIdx = cursor.getColumnIndex(Telephony.Sms.DATE)

                    while (cursor.moveToNext()) {
                        val sender = if (addrIdx >= 0) cursor.getString(addrIdx)?.trim().orEmpty() else ""
                        val body = if (bodyIdx >= 0) cursor.getString(bodyIdx).orEmpty() else ""
                        val date = if (dateIdx >= 0) cursor.getLong(dateIdx) else now
                        if (date > newestTimestamp) newestTimestamp = date

                        val res = processor.process(
                            senderId = sender,
                            body = body,
                            timestamp = date,
                            source = "INBOX_SYNC"
                        )
                        if (res.decision == IntakeDecision.QUEUED) {
                            enqueuedCount++
                        }
                    }
                }
            }

            preferences.setLastInboxSyncAt(maxOf(newestTimestamp, now))
            enqueuedCount
        }
    }
}
