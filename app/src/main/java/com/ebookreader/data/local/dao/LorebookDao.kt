package com.ebookreader.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.ebookreader.data.local.entity.LorebookEntryEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface LorebookDao {
    @Query("SELECT * FROM lorebook_entries ORDER BY priority DESC, updatedAt DESC")
    fun observeAll(): Flow<List<LorebookEntryEntity>>

    @Query("SELECT * FROM lorebook_entries ORDER BY priority DESC, updatedAt DESC")
    suspend fun getAllOnce(): List<LorebookEntryEntity>

    @Query(
        "SELECT * FROM lorebook_entries " +
            "WHERE scopeType = 'global' OR (scopeType = 'book' AND scopeId = :bookIdStr) " +
            "OR scopeType = 'tag_series' " +
            "ORDER BY priority DESC, id ASC"
    )
    suspend fun getForBookContext(bookIdStr: String): List<LorebookEntryEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: LorebookEntryEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(entities: List<LorebookEntryEntity>)

    @Query("SELECT * FROM lorebook_entries WHERE id = :id LIMIT 1")
    suspend fun getById(id: Long): LorebookEntryEntity?

    @Query("DELETE FROM lorebook_entries WHERE id = :id")
    suspend fun deleteById(id: Long)
}
