package com.spendsense.offlinetracker.sms

import android.app.Notification
import android.content.ComponentName
import android.content.Context
import android.provider.Settings
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import com.spendsense.offlinetracker.SpendSenseApp
import com.spendsense.offlinetracker.data.local.ActivityLogEntry
import com.spendsense.offlinetracker.data.local.ActivityOutcome
import com.spendsense.offlinetracker.domain.SenderMatcher
import com.spendsense.offlinetracker.worker.SmsExtractionWorker
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * Optional opt-in NotificationListenerService so users who grant Notification Access
 * can also capture financial alerts arriving via Email (Gmail, Outlook, Yahoo, etc.)
 * or RCS messaging notifications.
 */
class EmailAndMessageNotificationListener : NotificationListenerService() {

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        if (sbn == null) return
        val pkg = sbn.packageName ?: return
        if (pkg == packageName) return

        val sourceLabel = when {
            pkg in EMAIL_PACKAGES -> "EMAIL_NOTIF"
            pkg in MESSAGING_PACKAGES -> "RCS_NOTIF"
            else -> return
        }

        val extras = sbn.notification?.extras ?: return
        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()?.trim().orEmpty()
        val bigText = extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString()?.trim().orEmpty()
        val text = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString()?.trim().orEmpty()
        val subText = extras.getCharSequence(Notification.EXTRA_SUB_TEXT)?.toString()?.trim().orEmpty()

        val body = listOf(title, bigText.ifBlank { text }).filter { it.isNotBlank() }.joinToString(" — ")
        if (body.isBlank() || title.isBlank()) return

        val lowerBody = body.lowercase()
        val looksFinancial = FINANCIAL_HINTS.any { lowerBody.contains(it) }

        val app = applicationContext as SpendSenseApp
        CoroutineScope(Dispatchers.IO).launch {
            val activeSenders = app.database.trackedSenderDao().getActiveSenders()
            val matched = SenderMatcher.findMatchingSender(title, activeSenders)
                ?: SenderMatcher.findMatchingSender(subText, activeSenders)
                ?: activeSenders.firstOrNull { sender ->
                    val pattern = SenderMatcher.normalize(sender.senderPattern)
                    pattern.length >= 3 && lowerBody.contains(pattern)
                }

            // Skip unrelated personal emails/chats that neither match a tracked sender nor look financial
            if (matched == null && !looksFinancial) return@launch

            val senderLabel = title.ifBlank { pkg }
            val preview = body.replace(Regex("\\s+"), " ").take(160)
            val ts = sbn.postTime.takeIf { it > 0L } ?: System.currentTimeMillis()
            val logDao = app.database.activityLogDao()

            if (activeSenders.isEmpty()) {
                logDao.insert(
                    ActivityLogEntry(
                        timestamp = ts,
                        source = sourceLabel,
                        senderId = senderLabel,
                        messagePreview = preview,
                        outcome = ActivityOutcome.IGNORED_NO_TRACKED_SENDERS,
                        details = "Ignored ($sourceLabel): No active tracked senders configured."
                    )
                )
                return@launch
            }

            if (matched == null) {
                logDao.insert(
                    ActivityLogEntry(
                        timestamp = ts,
                        source = sourceLabel,
                        senderId = senderLabel,
                        messagePreview = preview,
                        outcome = ActivityOutcome.IGNORED_SENDER_MISMATCH,
                        details = "Ignored ($sourceLabel): Sender '$senderLabel' did not match any active tracked sender."
                    )
                )
                return@launch
            }

            val hash = SenderMatcher.computeMessageHash(senderLabel, body)
            if (app.database.transactionDao().countByMessageHash(hash) > 0) {
                logDao.insert(
                    ActivityLogEntry(
                        timestamp = ts,
                        source = sourceLabel,
                        senderId = senderLabel,
                        matchedSenderName = matched.displayName,
                        messagePreview = preview,
                        outcome = ActivityOutcome.IGNORED_DUPLICATE,
                        details = "Ignored ($sourceLabel): Already processed."
                    )
                )
                return@launch
            }

            logDao.insert(
                ActivityLogEntry(
                    timestamp = ts,
                    source = sourceLabel,
                    senderId = senderLabel,
                    matchedSenderName = matched.displayName,
                    messagePreview = preview,
                    outcome = ActivityOutcome.QUEUED_FOR_AI,
                    details = "Matched '${matched.displayName}' from $sourceLabel -> Queued for offline extraction."
                )
            )

            SmsExtractionWorker.enqueue(
                context = applicationContext,
                senderId = senderLabel,
                displayName = matched.displayName,
                smsBody = body,
                timestamp = ts,
                allowDemoFallback = false,
                deduplicate = true,
                source = sourceLabel
            )
        }
    }

    companion object {
        private val EMAIL_PACKAGES = setOf(
            "com.google.android.gm",
            "com.microsoft.office.outlook",
            "com.yahoo.mobile.client.android.mail",
            "ch.protonmail.android",
            "com.samsung.android.email.provider",
            "com.fsck.k9",
            "net.thunderbird.android",
            "com.readdle.spark"
        )

        private val MESSAGING_PACKAGES = setOf(
            "com.google.android.apps.messaging",
            "com.samsung.android.messaging"
        )

        private val FINANCIAL_HINTS = listOf(
            "₹", "inr", "rs.", "rs ", "usd", "$", "€", "eur",
            "debited", "credited", "spent", "txn", "transaction",
            "payment", "purchase", "credit card", "debit card", "upi", "bank"
        )

        fun isEnabled(context: Context): Boolean {
            val cn = ComponentName(context, EmailAndMessageNotificationListener::class.java)
            val flat = Settings.Secure.getString(context.contentResolver, "enabled_notification_listeners")
                ?: return false
            return flat.split(':').any { it.equals(cn.flattenToString(), ignoreCase = true) }
        }
    }
}
