package com.spendsense.offlinetracker.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface ExpenseTagDao {
    @Query("SELECT * FROM expense_tags ORDER BY isDefault DESC, sortOrder ASC, createdAt ASC")
    fun observeAll(): Flow<List<ExpenseTag>>

    @Query("SELECT * FROM expense_tags ORDER BY isDefault DESC, sortOrder ASC, createdAt ASC")
    suspend fun getAll(): List<ExpenseTag>

    @Query("SELECT * FROM expense_tags WHERE LOWER(TRIM(name)) = LOWER(TRIM(:name)) LIMIT 1")
    suspend fun findByNameIgnoreCase(name: String): ExpenseTag?

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(tag: ExpenseTag): Long

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertAllIgnore(tags: List<ExpenseTag>)

    @Query("DELETE FROM expense_tags WHERE id = :id AND isDefault = 0")
    suspend fun deleteCustomById(id: Long): Int

    @Query("SELECT COUNT(*) FROM expense_tags")
    suspend fun count(): Int
}
