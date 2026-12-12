package com.spendsense.offlinetracker.data.repository

import android.content.Context
import com.spendsense.offlinetracker.data.local.ActivityLogDao
import com.spendsense.offlinetracker.data.local.ActivityLogEntry
import com.spendsense.offlinetracker.data.local.ExpenseTag
import com.spendsense.offlinetracker.data.local.ExpenseTagDao
import com.spendsense.offlinetracker.data.local.MatchMode
import com.spendsense.offlinetracker.data.local.TagColors
import com.spendsense.offlinetracker.data.local.TrackedSender
import com.spendsense.offlinetracker.data.local.TrackedSenderDao
import com.spendsense.offlinetracker.data.local.TransactionCategory
import com.spendsense.offlinetracker.data.local.TransactionDao
import com.spendsense.offlinetracker.data.local.TransactionRecord
import com.spendsense.offlinetracker.data.sync.CloudBackupRepository
import com.spendsense.offlinetracker.data.sync.SyncResult
import com.spendsense.offlinetracker.notifications.NotificationHelper
import kotlinx.coroutines.flow.Flow

sealed interface TagAddResult {
    data class Added(val tag: ExpenseTag) : TagAddResult
    data class Error(val message: String) : TagAddResult
}

class ExpenseRepository(
    private val context: Context,
    private val senderDao: TrackedSenderDao,
    private val transactionDao: TransactionDao,
    private val activityLogDao: ActivityLogDao,
    private val tagDao: ExpenseTagDao,
    private val cloudBackupRepository: CloudBackupRepository
) {
    fun observeTrackedSenders(): Flow<List<TrackedSender>> = senderDao.observeAll()

    fun observeTags(): Flow<List<ExpenseTag>> = tagDao.observeAll()

    suspend fun ensureDefaultTags() {
        val hadNoTags = tagDao.count() == 0
        if (tagDao.findByNameIgnoreCase(TransactionCategory.TAG_ME) == null) {
            runCatching {
                tagDao.insert(
                    ExpenseTag(
                        name = TransactionCategory.TAG_ME,
                        colorHex = TagColors.ME_COLOR,
                        isDefault = true,
                        sortOrder = 0,
                        createdAt = 0L
                    )
                )
            }
        }
        // Home is a removable preset: only seed on initial empty tag table
        if (hadNoTags && tagDao.findByNameIgnoreCase(TransactionCategory.TAG_HOME) == null) {
            runCatching {
                tagDao.insert(
                    ExpenseTag(
                        name = TransactionCategory.TAG_HOME,
                        colorHex = TagColors.HOME_COLOR,
                        isDefault = false,
                        sortOrder = 1,
                        createdAt = 0L
                    )
                )
            }
        }
    }

    suspend fun addTag(rawName: String, colorHex: Long): TagAddResult {
        val cleanName = rawName.trim().replace(Regex("\\s+"), " ")
        if (cleanName.isEmpty()) {
            return TagAddResult.Error("Enter a tag name")
        }
        if (cleanName.length > 24) {
            return TagAddResult.Error("Tag name must be 24 characters or fewer")
        }
        val reserved = setOf("all", "ignore", "ignored", "pending", "review", "other")
        if (cleanName.lowercase() in reserved) {
            return TagAddResult.Error("'$cleanName' is a reserved system label")
        }
        if (tagDao.findByNameIgnoreCase(cleanName) != null) {
            return TagAddResult.Error("Tag '$cleanName' already exists")
        }
        val order = tagDao.count()
        val entity = ExpenseTag(
            name = cleanName,
            colorHex = colorHex,
            isDefault = false,
            sortOrder = order
        )
        val id = tagDao.insert(entity)
        return TagAddResult.Added(entity.copy(id = id))
    }

    suspend fun deleteTag(tag: ExpenseTag): Boolean {
        if (tag.isDefault) return false
        return tagDao.deleteCustomById(tag.id) > 0
    }

    fun observeConfirmedTransactions(): Flow<List<TransactionRecord>> =
        transactionDao.observeConfirmed()

    fun observePendingTransactions(): Flow<List<TransactionRecord>> =
        transactionDao.observePendingAndReview()

    fun observeActivityLogs(): Flow<List<ActivityLogEntry>> =
        activityLogDao.observeRecent()

    suspend fun clearActivityLogs() {
        activityLogDao.clearAll()
    }

    suspend fun logActivity(entry: ActivityLogEntry): Long = activityLogDao.insert(entry)

    suspend fun getActivityLogsBySenderSince(
        senderId: String,
        sinceTimestamp: Long
    ): List<ActivityLogEntry> = activityLogDao.getBySenderSince(senderId, sinceTimestamp)

    suspend fun findTransactionByHash(messageHash: String): TransactionRecord? =
        transactionDao.findByMessageHash(messageHash)

    suspend fun insertTransactionRecord(record: TransactionRecord): TransactionRecord {
        val insertedId = transactionDao.insert(record)
        return record.copy(id = insertedId)
    }

    fun observeTransactionById(id: Long): Flow<TransactionRecord?> =
        transactionDao.observeById(id)

    suspend fun getTransactionById(id: Long): TransactionRecord? =
        transactionDao.getById(id)

    suspend fun addSender(
        pattern: String,
        displayName: String,
        matchMode: MatchMode
    ): Boolean {
        val cleanPattern = pattern.trim()
        if (cleanPattern.isEmpty()) return false
        val existing = senderDao.findByPattern(cleanPattern)
        if (existing != null) return false
        senderDao.insert(
            TrackedSender(
                senderPattern = cleanPattern,
                displayName = displayName.trim().ifBlank { cleanPattern },
                matchMode = matchMode,
                isActive = true
            )
        )
        return true
    }

    suspend fun ensureSenderActive(
        pattern: String,
        displayName: String = pattern,
        matchMode: MatchMode = MatchMode.CONTAINS
    ): TrackedSender? {
        val cleanPattern = pattern.trim()
        if (cleanPattern.isEmpty()) return null
        val existing = senderDao.findByPattern(cleanPattern)
        if (existing != null) {
            if (!existing.isActive) {
                val reactivated = existing.copy(isActive = true)
                senderDao.update(reactivated)
                return reactivated
            }
            return existing
        }
        val toInsert = TrackedSender(
            senderPattern = cleanPattern,
            displayName = displayName.trim().ifBlank { cleanPattern },
            matchMode = matchMode,
            isActive = true
        )
        val id = senderDao.insert(toInsert)
        return toInsert.copy(id = id)
    }

    suspend fun addSendersBatch(patterns: List<String>) {
        val entities = patterns.mapNotNull { raw ->
            val p = raw.trim()
            if (p.isEmpty()) null
            else TrackedSender(
                senderPattern = p,
                displayName = p,
                matchMode = MatchMode.CONTAINS,
                isActive = true
            )
        }
        if (entities.isNotEmpty()) {
            senderDao.insertAll(entities)
        }
    }

    suspend fun toggleSenderActive(sender: TrackedSender) {
        senderDao.update(sender.copy(isActive = !sender.isActive))
    }

    suspend fun deleteSender(id: Long) {
        senderDao.deleteById(id)
    }

    suspend fun confirmTransaction(
        record: TransactionRecord,
        newAmount: Double,
        newRecipient: String,
        tagName: String
    ) {
        val cleanTag = tagName.trim().ifBlank { TransactionCategory.TAG_ME }
        val category = TransactionCategory.forTagName(cleanTag)
        val updated = record.copy(
            amount = newAmount,
            recipient = newRecipient.trim().ifBlank { record.recipient },
            category = category,
            tagName = cleanTag,
            isSyncedToCloud = false
        )
        transactionDao.update(updated)
        NotificationHelper.cancelNotification(context, record.id)
        cloudBackupRepository.syncSingleTransaction(updated)
    }

    suspend fun retagTransaction(record: TransactionRecord, newTagName: String) {
        val cleanTag = newTagName.trim().ifBlank { return }
        val updated = record.copy(
            category = TransactionCategory.forTagName(cleanTag),
            tagName = cleanTag,
            isSyncedToCloud = false
        )
        transactionDao.update(updated)
        cloudBackupRepository.syncSingleTransaction(updated)
    }

    suspend fun ignoreTransaction(record: TransactionRecord) {
        transactionDao.update(record.copy(category = TransactionCategory.IGNORED))
        NotificationHelper.cancelNotification(context, record.id)
    }

    suspend fun deleteTransaction(id: Long) {
        transactionDao.deleteById(id)
        NotificationHelper.cancelNotification(context, id)
    }

    suspend fun syncCloudBackup(): SyncResult = cloudBackupRepository.syncPendingTransactions()
}
