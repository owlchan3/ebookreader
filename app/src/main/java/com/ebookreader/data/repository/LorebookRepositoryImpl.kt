package com.ebookreader.data.repository

import com.ebookreader.data.local.dao.LorebookDao
import com.ebookreader.data.local.entity.BookDecompositionEntity
import com.ebookreader.data.mapper.toDomain
import com.ebookreader.data.mapper.toEntity
import com.ebookreader.domain.model.LoreScopeType
import com.ebookreader.domain.model.LoreTriggerMode
import com.ebookreader.domain.model.LorebookEntry
import com.ebookreader.domain.prompt.DecomposeLoreImporter
import com.ebookreader.domain.repository.LorebookRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

class LorebookRepositoryImpl(
    private val dao: LorebookDao,
) : LorebookRepository {

    override fun observeAll(): Flow<List<LorebookEntry>> =
        dao.observeAll().map { list -> list.map { it.toDomain() } }

    override suspend fun getAllOnce(): List<LorebookEntry> =
        dao.getAllOnce().map { it.toDomain() }

    override suspend fun getApplicableEntries(
        bookId: Long,
        bookTags: Set<String>,
    ): List<LorebookEntry> {
        val raw = dao.getForBookContext(bookId.toString()).map { it.toDomain() }
        val normalizedTags = bookTags.map { it.trim().lowercase() }.filter { it.isNotEmpty() }.toSet()
        return raw.filter { entry ->
            when (entry.scopeType) {
                LoreScopeType.GLOBAL -> true
                LoreScopeType.BOOK -> entry.scopeId == bookId.toString()
                LoreScopeType.TAG_SERIES -> {
                    val scope = entry.scopeId.trim().lowercase()
                    scope.isNotEmpty() && scope in normalizedTags
                }
            }
        }
    }

    override suspend fun saveEntry(entry: LorebookEntry): Long {
        val sanitized = entry.copy(
            title = entry.title.trim(),
            scopeId = entry.scopeId.trim(),
            content = entry.content.trim(),
            updatedAt = System.currentTimeMillis(),
        )
        return dao.upsert(sanitized.toEntity())
    }

    override suspend fun setEnabled(id: Long, enabled: Boolean) {
        val current = dao.getById(id) ?: return
        dao.upsert(current.copy(isEnabled = enabled, updatedAt = System.currentTimeMillis()))
    }

    override suspend fun setTriggerMode(id: Long, mode: LoreTriggerMode) {
        val current = dao.getById(id) ?: return
        dao.upsert(current.copy(triggerMode = mode.key, updatedAt = System.currentTimeMillis()))
    }

    override suspend fun deleteEntry(id: Long) {
        dao.deleteById(id)
    }

    override suspend fun importFromDecomposition(
        bookId: Long,
        entity: BookDecompositionEntity,
    ): Int {
        val existingTitles = dao.getForBookContext(bookId.toString())
            .filter { it.scopeType == LoreScopeType.BOOK.key && it.scopeId == bookId.toString() }
            .map { it.title }
            .toSet()
        val extracted = DecomposeLoreImporter.extractFromDecomposition(bookId, entity, existingTitles)
        if (extracted.isNotEmpty()) {
            dao.insertAll(extracted.map { it.toEntity() })
        }
        return extracted.size
    }
}
