package com.ebookreader.domain.repository

import com.ebookreader.data.local.entity.BookDecompositionEntity
import com.ebookreader.domain.model.LoreTriggerMode
import com.ebookreader.domain.model.LorebookEntry
import kotlinx.coroutines.flow.Flow

interface LorebookRepository {
    fun observeAll(): Flow<List<LorebookEntry>>
    suspend fun getAllOnce(): List<LorebookEntry>
    suspend fun getApplicableEntries(bookId: Long, bookTags: Set<String>): List<LorebookEntry>
    suspend fun saveEntry(entry: LorebookEntry): Long
    suspend fun setEnabled(id: Long, enabled: Boolean)
    suspend fun setTriggerMode(id: Long, mode: LoreTriggerMode)
    suspend fun deleteEntry(id: Long)
    suspend fun importFromDecomposition(bookId: Long, entity: BookDecompositionEntity): Int
}
