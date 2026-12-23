package com.ebookreader.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.ebookreader.data.local.entity.PromptPresetEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface PromptPresetDao {
    @Query("SELECT * FROM prompt_presets ORDER BY category ASC, sortOrder ASC, updatedAt DESC")
    fun observeAll(): Flow<List<PromptPresetEntity>>

    @Query("SELECT * FROM prompt_presets ORDER BY category ASC, sortOrder ASC, updatedAt DESC")
    suspend fun getAllOnce(): List<PromptPresetEntity>

    @Query("SELECT * FROM prompt_presets WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): PromptPresetEntity?

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertIgnoreAll(entities: List<PromptPresetEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: PromptPresetEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(entities: List<PromptPresetEntity>)

    @Query("DELETE FROM prompt_presets WHERE id = :id")
    suspend fun deleteById(id: String)
}
