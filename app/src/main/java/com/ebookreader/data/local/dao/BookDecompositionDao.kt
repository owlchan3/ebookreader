package com.ebookreader.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Update
import androidx.room.Query
import com.ebookreader.data.local.entity.BookDecompositionEntity

@Dao
interface BookDecompositionDao {

    /**
     * 获取该书的主拆书档案（向后兼容旧单报告调用方）：
     * 优先返回最新完成的「全书通用报告」（focusPrompt 为空），其次任意已完成报告，再次进行中报告。
     */
    @Query(
        """
        SELECT * FROM book_decomposition
        WHERE bookId = :bookId
        ORDER BY
            CASE
                WHEN status = 'done' AND focusPrompt = '' THEN 0
                WHEN status = 'done' THEN 1
                ELSE 2
            END ASC,
            updatedAt DESC
        LIMIT 1
        """
    )
    suspend fun getByBookId(bookId: Long): BookDecompositionEntity?

    @Query("SELECT * FROM book_decomposition WHERE id = :id LIMIT 1")
    suspend fun getById(id: Long): BookDecompositionEntity?

    /** 获取该书全部拆书报告（含不同档位与定向视角），按更新时间倒序。 */
    @Query("SELECT * FROM book_decomposition WHERE bookId = :bookId ORDER BY updatedAt DESC")
    suspend fun getAllByBookId(bookId: Long): List<BookDecompositionEntity>

    /** 获取该书最近一份尚未完成（断点续传用）的拆书记录。 */
    @Query("SELECT * FROM book_decomposition WHERE bookId = :bookId AND status = 'generating' ORDER BY updatedAt DESC LIMIT 1")
    suspend fun getLatestGenerating(bookId: Long): BookDecompositionEntity?

    @Insert
    suspend fun insert(entity: BookDecompositionEntity): Long

    // REPLACE 会级联删除 chapter_entities。更新已删除的报告也不应重新创建它。
    @Update
    suspend fun update(entity: BookDecompositionEntity): Int

    @Query("DELETE FROM book_decomposition WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("DELETE FROM book_decomposition WHERE bookId = :bookId")
    suspend fun deleteByBookId(bookId: Long)

    /** 已拆完（status=done）的书籍 id 列表（去重），用于参考书导入与世界书导入。 */
    @Query("SELECT DISTINCT bookId FROM book_decomposition WHERE status = 'done'")
    suspend fun getDoneBookIds(): List<Long>

    /** 拆书结果总字节数（用于存储详情）。 */
    @Query(
        """
        SELECT COALESCE(
            SUM(LENGTH(bookSummary)) +
            SUM(LENGTH(outlineJson)) +
            SUM(LENGTH(chapterSummariesJson)) +
            SUM(LENGTH(charactersJson)) +
            SUM(LENGTH(timelineJson)) +
            SUM(LENGTH(quotesJson)) +
            SUM(LENGTH(characterBiosJson)) +
            SUM(LENGTH(worldSettingJson)) +
            SUM(LENGTH(chapterOverviewJson)) +
            SUM(LENGTH(extendedReadingJson)) +
            SUM(LENGTH(quotePoolJson)) +
            SUM(LENGTH(verificationJson)),
            0
        ) FROM book_decomposition
        """
    )
    suspend fun getTotalDecompositionBytes(): Long
}
