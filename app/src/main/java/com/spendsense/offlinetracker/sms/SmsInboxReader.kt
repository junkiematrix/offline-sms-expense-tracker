package com.spendsense.offlinetracker.sms

import android.content.Context
import android.net.Uri
import android.provider.Telephony
import com.spendsense.offlinetracker.data.local.TrackedSender
import com.spendsense.offlinetracker.domain.SenderMatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class InboxSenderPreview(
    val address: String,
    val latestBody: String,
    val latestTimestamp: Long
)

data class SmsInboxMessage(
    val address: String,
    val body: String,
    val timestamp: Long
)

class SmsInboxReader(private val context: Context) {

    suspend fun loadUniqueSenders(limit: Int = 200): List<InboxSenderPreview> =
        withContext(Dispatchers.IO) {
            val uri: Uri = Telephony.Sms.Inbox.CONTENT_URI
            val projection = arrayOf(
                Telephony.Sms.ADDRESS,
                Telephony.Sms.BODY,
                Telephony.Sms.DATE
            )
            val result = linkedMapOf<String, InboxSenderPreview>()

            runCatching {
                context.contentResolver.query(
                    uri,
                    projection,
                    null,
                    null,
                    "${Telephony.Sms.DATE} DESC"
                )?.use { cursor ->
                    val addrIdx = cursor.getColumnIndex(Telephony.Sms.ADDRESS)
                    val bodyIdx = cursor.getColumnIndex(Telephony.Sms.BODY)
                    val dateIdx = cursor.getColumnIndex(Telephony.Sms.DATE)

                    while (cursor.moveToNext() && result.size < limit) {
                        val address = if (addrIdx >= 0) cursor.getString(addrIdx)?.trim() else null
                        val body = if (bodyIdx >= 0) cursor.getString(bodyIdx)?.trim() else ""
                        val date = if (dateIdx >= 0) cursor.getLong(dateIdx) else 0L

                        if (!address.isNullOrBlank() && !result.containsKey(address.lowercase())) {
                            result[address.lowercase()] = InboxSenderPreview(
                                address = address,
                                latestBody = body.orEmpty(),
                                latestTimestamp = date
                            )
                        }
                    }
                }
            }
            result.values.toList()
        }

    /**
     * Loads all SMS from content://sms/inbox matching [sender] received at or after
     * [sinceTimestamp] (with a small 5s tolerance to account for notification vs SMS provider skew).
     */
    suspend fun loadMessagesFromSenderSince(
        sender: TrackedSender,
        sinceTimestamp: Long
    ): List<SmsInboxMessage> = withContext(Dispatchers.IO) {
        val uri: Uri = Telephony.Sms.Inbox.CONTENT_URI
        val projection = arrayOf(
            Telephony.Sms.ADDRESS,
            Telephony.Sms.BODY,
            Telephony.Sms.DATE
        )
        val effectiveSince = (sinceTimestamp - 5_000L).coerceAtLeast(0L)
        val result = mutableListOf<SmsInboxMessage>()

        runCatching {
            context.contentResolver.query(
                uri,
                projection,
                "${Telephony.Sms.DATE} >= ?",
                arrayOf(effectiveSince.toString()),
                "${Telephony.Sms.DATE} ASC"
            )?.use { cursor ->
                val addrIdx = cursor.getColumnIndex(Telephony.Sms.ADDRESS)
                val bodyIdx = cursor.getColumnIndex(Telephony.Sms.BODY)
                val dateIdx = cursor.getColumnIndex(Telephony.Sms.DATE)

                while (cursor.moveToNext()) {
                    val address = if (addrIdx >= 0) cursor.getString(addrIdx)?.trim().orEmpty() else ""
                    val body = if (bodyIdx >= 0) cursor.getString(bodyIdx).orEmpty() else ""
                    val date = if (dateIdx >= 0) cursor.getLong(dateIdx) else 0L

                    if (address.isNotBlank() &&
                        body.isNotBlank() &&
                        SenderMatcher.matches(address, sender)
                    ) {
                        result.add(SmsInboxMessage(address = address, body = body, timestamp = date))
                    }
                }
            }
        }
        result
    }
}
