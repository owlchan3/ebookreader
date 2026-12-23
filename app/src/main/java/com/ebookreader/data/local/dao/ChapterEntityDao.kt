package com.ebookreader.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.ebookreader.data.local.entity.ChapterEntityLedgerEntity

@Dao
interface ChapterEntityDao {

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(entries: List<ChapterEntityLedgerEntity>)

    @Query("DELETE FROM chapter_entities WHERE decompositionId = :decompositionId")
    suspend fun deleteByDecompositionId(decompositionId: Long)

    @Query("DELETE FROM chapter_entities WHERE bookId = :bookId")
    suspend fun deleteByBookId(bookId: Long)

    @Query("SELECT * FROM chapter_entities WHERE decompositionId = :decompositionId ORDER BY chapterIndex ASC, id ASC")
    suspend fun getByDecompositionId(decompositionId: Long): List<ChapterEntityLedgerEntity>

    @Query(
        """
        SELECT * FROM chapter_entities
        WHERE bookId = :bookId AND entityName IN (:names)
        ORDER BY chapterIndex ASC, id ASC
        """
    )
    suspend fun getByBookIdAndEntities(bookId: Long, names: List<String>): List<ChapterEntityLedgerEntity>

    @Query(
        """
        SELECT * FROM chapter_entities
        WHERE decompositionId = :decompositionId AND entityName IN (:names)
        ORDER BY chapterIndex ASC, id ASC
        """
    )
    suspend fun getByDecompositionAndEntities(
        decompositionId: Long,
        names: List<String>,
    ): List<ChapterEntityLedgerEntity>

    @Query(
        """
        SELECT * FROM chapter_entities
        WHERE bookId = :bookId
          AND (entityName LIKE '%' || :term || '%' OR roleOrAction LIKE '%' || :term || '%')
        ORDER BY chapterIndex ASC, id ASC
        LIMIT :limit
        """
    )
    suspend fun searchByBookIdAndTerm(
        bookId: Long,
        term: String,
        limit: Int = 80,
    ): List<ChapterEntityLedgerEntity>

    @Query("SELECT DISTINCT entityName FROM chapter_entities WHERE decompositionId = :decompositionId ORDER BY entityName ASC")
    suspend fun getDistinctEntityNames(decompositionId: Long): List<String>

    @Query("SELECT COUNT(*) FROM chapter_entities WHERE decompositionId = :decompositionId")
    suspend fun getCountForDecomposition(decompositionId: Long): Int

    @Query(
        """
        SELECT COALESCE(
            SUM(LENGTH(chapterTitle)) +
            SUM(LENGTH(entityName)) +
            SUM(LENGTH(roleOrAction)) +
            SUM(LENGTH(quoteSnippet)),
            0
        ) FROM chapter_entities
        """
    )
    suspend fun getTotalLedgerBytes(): Long
}
