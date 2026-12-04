package com.spendsense.offlinetracker.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface TrackedSenderDao {
    @Query("SELECT * FROM tracked_senders ORDER BY createdAt DESC")
    fun observeAll(): Flow<List<TrackedSender>>

    @Query("SELECT * FROM tracked_senders WHERE isActive = 1")
    suspend fun getActiveSenders(): List<TrackedSender>

    @Query("SELECT * FROM tracked_senders WHERE LOWER(senderPattern) = LOWER(:pattern) LIMIT 1")
    suspend fun findByPattern(pattern: String): TrackedSender?

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(sender: TrackedSender): Long

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertAll(senders: List<TrackedSender>): List<Long>

    @Update
    suspend fun update(sender: TrackedSender)

    @Query("DELETE FROM tracked_senders WHERE id = :id")
    suspend fun deleteById(id: Long)
}
