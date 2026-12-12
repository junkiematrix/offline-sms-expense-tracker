package com.spendsense.offlinetracker.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface TransactionDao {
    @Query(
        "SELECT * FROM transaction_records " +
            "WHERE category IN ('HOME', 'ME', 'CUSTOM') " +
            "ORDER BY timestamp DESC"
    )
    fun observeConfirmed(): Flow<List<TransactionRecord>>

    @Query(
        "SELECT * FROM transaction_records " +
            "WHERE category IN ('PENDING', 'NEEDS_REVIEW') " +
            "ORDER BY timestamp DESC"
    )
    fun observePendingAndReview(): Flow<List<TransactionRecord>>

    @Query("SELECT * FROM transaction_records WHERE id = :id LIMIT 1")
    fun observeById(id: Long): Flow<TransactionRecord?>

    @Query("SELECT * FROM transaction_records WHERE id = :id LIMIT 1")
    suspend fun getById(id: Long): TransactionRecord?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(record: TransactionRecord): Long

    @Update
    suspend fun update(record: TransactionRecord)

    @Query("DELETE FROM transaction_records WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query(
        "SELECT COUNT(*) FROM transaction_records " +
            "WHERE senderId = :senderId AND messageHash = :messageHash AND timestamp >= :sinceTimestamp"
    )
    suspend fun countRecentDuplicate(
        senderId: String,
        messageHash: String,
        sinceTimestamp: Long
    ): Int

    @Query("SELECT COUNT(*) FROM transaction_records WHERE messageHash = :messageHash")
    suspend fun countByMessageHash(messageHash: String): Int

    @Query("SELECT * FROM transaction_records WHERE messageHash = :messageHash LIMIT 1")
    suspend fun findByMessageHash(messageHash: String): TransactionRecord?

    @Query(
        "SELECT COUNT(*) FROM transaction_records " +
            "WHERE ABS(amount - :amount) < 0.01 " +
            "AND LOWER(TRIM(recipient)) = LOWER(TRIM(:recipient)) " +
            "AND timestamp >= :sinceTimestamp"
    )
    suspend fun countRecentSimilarTransaction(
        amount: Double,
        recipient: String,
        sinceTimestamp: Long
    ): Int

    @Query(
        "SELECT * FROM transaction_records " +
            "WHERE category IN ('HOME', 'ME', 'CUSTOM') AND isSyncedToCloud = 0"
    )
    suspend fun getUnsyncedConfirmed(): List<TransactionRecord>

    @Query("UPDATE transaction_records SET isSyncedToCloud = 1 WHERE id IN (:ids)")
    suspend fun markSynced(ids: List<Long>)
}
