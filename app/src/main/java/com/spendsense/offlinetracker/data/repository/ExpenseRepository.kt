package com.spendsense.offlinetracker.data.repository

import android.content.Context
import com.spendsense.offlinetracker.data.local.ActivityLogDao
import com.spendsense.offlinetracker.data.local.ActivityLogEntry
import com.spendsense.offlinetracker.data.local.MatchMode
import com.spendsense.offlinetracker.data.local.TrackedSender
import com.spendsense.offlinetracker.data.local.TrackedSenderDao
import com.spendsense.offlinetracker.data.local.TransactionCategory
import com.spendsense.offlinetracker.data.local.TransactionDao
import com.spendsense.offlinetracker.data.local.TransactionRecord
import com.spendsense.offlinetracker.data.sync.CloudBackupRepository
import com.spendsense.offlinetracker.data.sync.SyncResult
import com.spendsense.offlinetracker.notifications.NotificationHelper
import kotlinx.coroutines.flow.Flow

class ExpenseRepository(
    private val context: Context,
    private val senderDao: TrackedSenderDao,
    private val transactionDao: TransactionDao,
    private val activityLogDao: ActivityLogDao,
    private val cloudBackupRepository: CloudBackupRepository
) {
    fun observeTrackedSenders(): Flow<List<TrackedSender>> = senderDao.observeAll()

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
        category: TransactionCategory
    ) {
        val updated = record.copy(
            amount = newAmount,
            recipient = newRecipient.trim().ifBlank { record.recipient },
            category = category
        )
        transactionDao.update(updated)
        NotificationHelper.cancelNotification(context, record.id)

        if (category == TransactionCategory.HOME || category == TransactionCategory.ME) {
            cloudBackupRepository.syncSingleTransaction(updated)
        }
    }

    suspend fun switchCategory(record: TransactionRecord) {
        val toggled = when (record.category) {
            TransactionCategory.HOME -> TransactionCategory.ME
            TransactionCategory.ME -> TransactionCategory.HOME
            else -> return
        }
        val updated = record.copy(category = toggled, isSyncedToCloud = false)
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
