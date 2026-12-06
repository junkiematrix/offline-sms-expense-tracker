package com.spendsense.offlinetracker.domain

import com.spendsense.offlinetracker.data.local.MatchMode
import com.spendsense.offlinetracker.data.local.TrackedSender
import java.security.MessageDigest

object SenderMatcher {

    fun normalize(value: String): String = value.trim().lowercase()

    fun matches(incomingSender: String, trackedSender: TrackedSender): Boolean {
        if (!trackedSender.isActive) return false
        val incoming = normalize(incomingSender)
        val pattern = normalize(trackedSender.senderPattern)
        if (incoming.isEmpty() || pattern.isEmpty()) return false

        return when (trackedSender.matchMode) {
            MatchMode.EXACT -> incoming == pattern
            MatchMode.CONTAINS -> {
                incoming.contains(pattern) ||
                    (incoming.length >= 3 && pattern.contains(incoming))
            }
        }
    }

    fun findMatchingSender(
        incomingSender: String,
        trackedSenders: List<TrackedSender>
    ): TrackedSender? {
        val exactMatch = trackedSenders.firstOrNull {
            it.isActive && it.matchMode == MatchMode.EXACT && matches(incomingSender, it)
        }
        return exactMatch ?: trackedSenders.firstOrNull { matches(incomingSender, it) }
    }

    fun computeMessageHash(senderId: String, rawBody: String): String {
        val cleanSender = normalize(senderId)
        var body = rawBody.trim()
        if (cleanSender.isNotEmpty()) {
            // Strip notification title prefixes such as "TX-FEDSCP-S — " or "TX-FEDSCP-S: "
            val prefixRegex = Regex(
                "^${Regex.escape(cleanSender)}\\s*[—\\-:|]+\\s*",
                RegexOption.IGNORE_CASE
            )
            body = body.replace(prefixRegex, "")
        }
        val normalizedBody = body.trim().replace(Regex("\\s+"), " ").lowercase()
        val normalizedInput = "$cleanSender|$normalizedBody"
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(normalizedInput.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }
}
