package com.spendsense.offlinetracker.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface ActivityLogDao {
    @Query("SELECT * FROM activity_logs ORDER BY timestamp DESC LIMIT :limit")
    fun observeRecent(limit: Int = 300): Flow<List<ActivityLogEntry>>

    @Query(
        "SELECT * FROM activity_logs " +
            "WHERE LOWER(senderId) = LOWER(:senderId) AND timestamp >= :sinceTimestamp " +
            "ORDER BY timestamp ASC"
    )
    suspend fun getBySenderSince(senderId: String, sinceTimestamp: Long): List<ActivityLogEntry>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(entry: ActivityLogEntry): Long

    @Query("DELETE FROM activity_logs")
    suspend fun clearAll()
}
