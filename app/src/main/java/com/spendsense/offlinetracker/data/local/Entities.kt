package com.spendsense.offlinetracker.data.local

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

enum class MatchMode {
    CONTAINS,
    EXACT
}

enum class TransactionCategory {
    PENDING,
    NEEDS_REVIEW,
    HOME,
    ME,
    IGNORED
}

enum class ActivityOutcome {
    QUEUED_FOR_AI,
    PROCESSED_TRANSACTION,
    DISCARDED_NON_TRANSACTION,
    NEEDS_REVIEW,
    IGNORED_NO_TRACKED_SENDERS,
    IGNORED_SENDER_MISMATCH,
    IGNORED_DUPLICATE,
    ERROR
}

@Entity(
    tableName = "tracked_senders",
    indices = [Index(value = ["senderPattern"], unique = true)]
)
data class TrackedSender(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val senderPattern: String,
    val displayName: String,
    val matchMode: MatchMode = MatchMode.CONTAINS,
    val isActive: Boolean = true,
    val createdAt: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "transaction_records",
    indices = [
        Index(value = ["category", "timestamp"]),
        Index(value = ["senderId", "messageHash"])
    ]
)
data class TransactionRecord(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val senderId: String,
    val rawMessage: String,
    val messageHash: String,
    val amount: Double,
    val currency: String = "INR",
    val recipient: String,
    val category: TransactionCategory = TransactionCategory.PENDING,
    val timestamp: Long = System.currentTimeMillis(),
    val isSyncedToCloud: Boolean = false
)

@Entity(
    tableName = "activity_logs",
    indices = [Index(value = ["timestamp"])]
)
data class ActivityLogEntry(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val timestamp: Long = System.currentTimeMillis(),
    val source: String,
    val senderId: String,
    val matchedSenderName: String? = null,
    val messagePreview: String,
    val outcome: ActivityOutcome,
    val details: String
)
