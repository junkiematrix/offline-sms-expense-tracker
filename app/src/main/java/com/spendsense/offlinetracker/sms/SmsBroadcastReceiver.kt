package com.spendsense.offlinetracker.sms

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.provider.Telephony
import com.spendsense.offlinetracker.SpendSenseApp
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
        val processor = IncomingMessageProcessor(
            senderDao = app.database.trackedSenderDao(),
            transactionDao = app.database.transactionDao(),
            activityLogDao = app.database.activityLogDao(),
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

        CoroutineScope(Dispatchers.IO).launch {
            try {
                for ((sender, bodyBuilder) in groupedBodies) {
                    processor.process(
                        senderId = sender,
                        body = bodyBuilder.toString(),
                        timestamp = latestTimestamp,
                        source = "SMS_RECEIVER"
                    )
                }
            } finally {
                pendingResult.finish()
            }
        }
    }
}
