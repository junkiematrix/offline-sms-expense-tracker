package com.spendsense.offlinetracker.sms

import android.content.Context
import android.net.Uri
import android.provider.Telephony
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class InboxSenderPreview(
    val address: String,
    val latestBody: String,
    val latestTimestamp: Long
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
}
