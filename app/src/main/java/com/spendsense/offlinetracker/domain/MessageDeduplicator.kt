package com.spendsense.offlinetracker.domain

import java.util.concurrent.ConcurrentHashMap

/**
 * Process-wide in-flight and recent message deduplicator.
 * Prevents duplicate WorkManager jobs when the same bank alert arrives nearly
 * simultaneously via SMS_RECEIVED, RCS NotificationListener, and Inbox Sync
 * before the first worker finishes writing to Room.
 */
object MessageDeduplicator {
    private const val DEFAULT_WINDOW_MS = 120_000L
    private val seenHashes = ConcurrentHashMap<String, Long>()

    @Synchronized
    fun tryAcquire(
        messageHash: String,
        nowMillis: Long = System.currentTimeMillis(),
        windowMs: Long = DEFAULT_WINDOW_MS
    ): Boolean {
        val cutoff = nowMillis - windowMs
        seenHashes.entries.removeIf { it.value < cutoff }

        val previous = seenHashes[messageHash]
        if (previous != null && previous >= cutoff) {
            return false
        }
        seenHashes[messageHash] = nowMillis
        return true
    }

    @Synchronized
    fun clearForTesting() {
        seenHashes.clear()
    }
}
