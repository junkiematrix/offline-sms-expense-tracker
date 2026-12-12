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
    CUSTOM,
    IGNORED;

    fun isConfirmed(): Boolean = this == HOME || this == ME || this == CUSTOM

    companion object {
        const val TAG_HOME = "Home"
        const val TAG_ME = "Me"

        fun forTagName(tagName: String): TransactionCategory = when {
            tagName.trim().equals(TAG_HOME, ignoreCase = true) -> HOME
            tagName.trim().equals(TAG_ME, ignoreCase = true) -> ME
            else -> CUSTOM
        }
    }
}

object TagColors {
    const val HOME_COLOR = 0xFF006A57L
    const val ME_COLOR = 0xFF4C57A9L

    val PRESETS: List<Long> = listOf(
        0xFF006A57L, // Emerald
        0xFF4C57A9L, // Indigo
        0xFF8D4E00L, // Warm Amber
        0xFF006874L, // Deep Teal
        0xFF9C4146L, // Rose Terracotta
        0xFF6750A4L, // Royal Violet
        0xFF3F6900L, // Forest Olive
        0xFF005AC1L  // Cobalt Blue
    )

    fun fallbackColorFor(tagName: String): Long {
        val trimmed = tagName.trim()
        if (trimmed.equals(TransactionCategory.TAG_HOME, ignoreCase = true)) return HOME_COLOR
        if (trimmed.equals(TransactionCategory.TAG_ME, ignoreCase = true)) return ME_COLOR
        val idx = ((trimmed.lowercase().hashCode() and 0x7fffffff) % PRESETS.size)
        return PRESETS[idx]
    }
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
    val isSyncedToCloud: Boolean = false,
    val tagName: String = ""
) {
    fun resolvedTagName(): String {
        val explicit = tagName.trim()
        if (explicit.isNotEmpty()) return explicit
        return when (category) {
            TransactionCategory.HOME -> TransactionCategory.TAG_HOME
            TransactionCategory.ME -> TransactionCategory.TAG_ME
            TransactionCategory.IGNORED -> "Ignored"
            TransactionCategory.PENDING -> "Pending"
            TransactionCategory.NEEDS_REVIEW -> "Review"
            TransactionCategory.CUSTOM -> "Custom"
        }
    }
}

@Entity(
    tableName = "expense_tags",
    indices = [Index(value = ["name"], unique = true)]
)
data class ExpenseTag(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val name: String,
    val colorHex: Long,
    val isDefault: Boolean = false,
    val sortOrder: Int = 0,
    val createdAt: Long = System.currentTimeMillis()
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
