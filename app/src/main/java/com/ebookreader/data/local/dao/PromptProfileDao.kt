package com.ebookreader.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.ebookreader.data.local.entity.PromptProfileEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface PromptProfileDao {
    @Query("SELECT * FROM prompt_profiles ORDER BY sortOrder ASC, updatedAt DESC")
    fun observeAll(): Flow<List<PromptProfileEntity>>

    @Query("SELECT * FROM prompt_profiles ORDER BY sortOrder ASC, updatedAt DESC")
    suspend fun getAllOnce(): List<PromptProfileEntity>

    @Query("SELECT * FROM prompt_profiles WHERE isActive = 1 LIMIT 1")
    suspend fun getActive(): PromptProfileEntity?

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertIgnoreAll(entities: List<PromptProfileEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: PromptProfileEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(entities: List<PromptProfileEntity>)

    @Query("UPDATE prompt_profiles SET isActive = 0")
    suspend fun clearActive()

    @Query("UPDATE prompt_profiles SET isActive = 1, updatedAt = :updatedAt WHERE id = :id")
    suspend fun setActive(id: String, updatedAt: Long)

    @Query("DELETE FROM prompt_profiles WHERE id = :id")
    suspend fun deleteById(id: String)
}
