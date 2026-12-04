package com.spendsense.offlinetracker.sms

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.provider.Telephony
import com.spendsense.offlinetracker.SpendSenseApp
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
            val sender = sms.displayOriginatingAddress?.trim().orEmpty()
            val body = sms.displayMessageBody.orEmpty()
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
                if (activeSenders.isEmpty()) return@launch

                val txnDao = app.database.transactionDao()
                for ((sender, bodyBuilder) in groupedBodies) {
                    val body = bodyBuilder.toString()
                    val matched = SenderMatcher.findMatchingSender(sender, activeSenders) ?: continue
                    val hash = SenderMatcher.computeMessageHash(sender, body)
                    val recentCount = txnDao.countRecentDuplicate(
                        senderId = sender,
                        messageHash = hash,
                        sinceTimestamp = latestTimestamp - 60_000L
                    )
                    if (recentCount == 0) {
                        SmsExtractionWorker.enqueue(
                            context = context.applicationContext,
                            senderId = sender,
                            displayName = matched.displayName,
                            smsBody = body,
                            timestamp = latestTimestamp,
                            allowDemoFallback = false,
                            deduplicate = true
                        )
                    }
                }
            } finally {
                pendingResult.finish()
            }
        }
    }
}
