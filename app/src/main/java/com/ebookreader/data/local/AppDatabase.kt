package com.ebookreader.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.ebookreader.data.local.dao.AnnotationDao
import com.ebookreader.data.local.dao.BookDao
import com.ebookreader.data.local.dao.BookKeywordDao
import com.ebookreader.data.local.dao.BookmarkDao
import com.ebookreader.data.local.dao.ChatDao
import com.ebookreader.data.local.dao.TagDao
import com.ebookreader.data.local.dao.BookChunkDao
import com.ebookreader.data.local.dao.BookDecompositionDao
import com.ebookreader.data.local.dao.ChapterEntityDao
import com.ebookreader.data.local.dao.ChunkEmbeddingDao
import com.ebookreader.data.local.dao.DailyBookReadingDao
import com.ebookreader.data.local.dao.DailyReadingSessionDao
import com.ebookreader.data.local.dao.LorebookDao
import com.ebookreader.data.local.dao.PromptPresetDao
import com.ebookreader.data.local.dao.PromptProfileDao
import com.ebookreader.data.local.entity.AnnotationEntity
import com.ebookreader.data.local.entity.BookChunkEntity
import com.ebookreader.data.local.entity.BookDecompositionEntity
import com.ebookreader.data.local.entity.ChapterEntityLedgerEntity
import com.ebookreader.data.local.entity.ChunkEmbeddingEntity
import com.ebookreader.data.local.entity.BookEntity
import com.ebookreader.data.local.entity.BookKeywordEntity
import com.ebookreader.data.local.entity.BookRelationCrossRef
import com.ebookreader.data.local.entity.BookTagCrossRef
import com.ebookreader.data.local.entity.BookmarkEntity
import com.ebookreader.data.local.entity.ChapterEntity
import com.ebookreader.data.local.entity.ChatMessageEntity
import com.ebookreader.data.local.entity.ConversationEntity
import com.ebookreader.data.local.entity.DailyBookReadingEntity
import com.ebookreader.data.local.entity.DailyReadingSessionEntity
import com.ebookreader.data.local.entity.LorebookEntryEntity
import com.ebookreader.data.local.entity.PromptPresetEntity
import com.ebookreader.data.local.entity.PromptProfileEntity
import com.ebookreader.data.local.entity.TagEntity
import com.ebookreader.data.local.entity.TagGroupEntity

@Database(
    entities = [
        BookEntity::class,
        TagEntity::class,
        BookTagCrossRef::class,
        BookRelationCrossRef::class,
        TagGroupEntity::class,
        BookmarkEntity::class,
        AnnotationEntity::class,
        ChapterEntity::class,
        ConversationEntity::class,
        ChatMessageEntity::class,
        BookChunkEntity::class,
        ChunkEmbeddingEntity::class,
        DailyReadingSessionEntity::class,
        DailyBookReadingEntity::class,
        BookDecompositionEntity::class,
        ChapterEntityLedgerEntity::class,
        BookKeywordEntity::class,
        PromptPresetEntity::class,
        PromptProfileEntity::class,
        LorebookEntryEntity::class,
    ],
    version = 25,
    exportSchema = true,
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun bookDao(): BookDao
    abstract fun bookKeywordDao(): BookKeywordDao
    abstract fun tagDao(): TagDao
    abstract fun bookmarkDao(): BookmarkDao
    abstract fun annotationDao(): AnnotationDao
    abstract fun chatDao(): ChatDao
    abstract fun bookChunkDao(): BookChunkDao
    abstract fun chunkEmbeddingDao(): ChunkEmbeddingDao
    abstract fun bookDecompositionDao(): BookDecompositionDao
    abstract fun chapterEntityDao(): ChapterEntityDao
    abstract fun dailyReadingSessionDao(): DailyReadingSessionDao
    abstract fun dailyBookReadingDao(): DailyBookReadingDao
    abstract fun promptPresetDao(): PromptPresetDao
    abstract fun promptProfileDao(): PromptProfileDao
    abstract fun lorebookDao(): LorebookDao

    /** 压缩数据库文件，回收删除数据后未释放的空间，并截断 WAL 日志。需在后台线程调用。 */
    fun vacuum() {
        val db = openHelper.writableDatabase
        db.query("PRAGMA wal_checkpoint(TRUNCATE)").close()
        db.execSQL("VACUUM")
        db.query("PRAGMA wal_checkpoint(TRUNCATE)").close()
    }

    /** 执行 WAL 检查点，把已提交事务合并回主库文件，确保 .db 自包含（导出备份前调用）。 */
    fun checkpoint() {
        openHelper.writableDatabase.query("PRAGMA wal_checkpoint(FULL)").close()
    }

    companion object {
        @Volatile
        private var INSTANCE: AppDatabase? = null

        val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS conversations (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        bookId INTEGER NOT NULL,
                        title TEXT NOT NULL,
                        createdTimestamp INTEGER NOT NULL DEFAULT 0,
                        updatedTimestamp INTEGER NOT NULL DEFAULT 0,
                        FOREIGN KEY (bookId) REFERENCES books(id) ON DELETE CASCADE
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS index_conversations_bookId ON conversations(bookId)")

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS chat_messages (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        conversationId INTEGER NOT NULL,
                        role TEXT NOT NULL,
                        content TEXT NOT NULL,
                        timestamp INTEGER NOT NULL DEFAULT 0,
                        FOREIGN KEY (conversationId) REFERENCES conversations(id) ON DELETE CASCADE
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS index_chat_messages_conversationId ON chat_messages(conversationId)")
            }
        }

        val MIGRATION_6_7 = object : Migration(6, 7) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS book_chunks (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        bookId INTEGER NOT NULL,
                        chunkIndex INTEGER NOT NULL,
                        chapterTitle TEXT NOT NULL DEFAULT '',
                        content TEXT NOT NULL,
                        charOffset INTEGER NOT NULL,
                        fileModified INTEGER NOT NULL,
                        FOREIGN KEY (bookId) REFERENCES books(id) ON DELETE CASCADE
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS index_book_chunks_bookId ON book_chunks(bookId)")
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS index_book_chunks_bookId_chunkIndex ON book_chunks(bookId, chunkIndex)")
            }
        }

        val MIGRATION_7_8 = object : Migration(7, 8) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE book_chunks ADD COLUMN eventSummary TEXT NOT NULL DEFAULT ''")
            }
        }

        val MIGRATION_8_9 = object : Migration(8, 9) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS daily_reading_sessions (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        date TEXT NOT NULL,
                        seconds INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS index_daily_reading_sessions_date ON daily_reading_sessions(date)")
            }
        }

        val MIGRATION_9_10 = object : Migration(9, 10) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE books ADD COLUMN originalFilePath TEXT DEFAULT NULL")
            }
        }

        val MIGRATION_11_12 = object : Migration(11, 12) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("DROP TABLE IF EXISTS voice_profiles")
            }
        }

        val MIGRATION_12_13 = object : Migration(12, 13) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS daily_book_reading (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        date TEXT NOT NULL,
                        bookId INTEGER NOT NULL,
                        seconds INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS index_daily_book_reading_date_bookId ON daily_book_reading(date, bookId)")
            }
        }

        val MIGRATION_13_14 = object : Migration(13, 14) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE tag_groups ADD COLUMN query TEXT NOT NULL DEFAULT ''")
            }
        }

        val MIGRATION_14_15 = object : Migration(14, 15) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS book_decomposition (
                        bookId INTEGER PRIMARY KEY NOT NULL,
                        bookType TEXT NOT NULL,
                        tier TEXT NOT NULL,
                        outlineJson TEXT NOT NULL,
                        chapterSummariesJson TEXT NOT NULL,
                        bookSummary TEXT NOT NULL,
                        status TEXT NOT NULL,
                        updatedAt INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
            }
        }

        val MIGRATION_15_16 = object : Migration(15, 16) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE book_decomposition ADD COLUMN charactersJson TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE book_decomposition ADD COLUMN timelineJson TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE book_decomposition ADD COLUMN quotesJson TEXT NOT NULL DEFAULT ''")
            }
        }

        val MIGRATION_16_17 = object : Migration(16, 17) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE book_decomposition ADD COLUMN characterBiosJson TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE book_decomposition ADD COLUMN worldSettingJson TEXT NOT NULL DEFAULT ''")
            }
        }

        val MIGRATION_17_18 = object : Migration(17, 18) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE book_decomposition ADD COLUMN chapterOverviewJson TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE book_decomposition ADD COLUMN extendedReadingJson TEXT NOT NULL DEFAULT ''")
            }
        }

        val MIGRATION_18_19 = object : Migration(18, 19) {
            override fun migrate(db: SupportSQLiteDatabase) {
                // 上一次构建曾用带 DEFAULT 的 schema 建表，触发 Room 校验崩溃并可能残留半成品表；
                // 此处先删后建，确保按 Room 期望的精确 schema 重建（全新功能表，无历史数据可丢失）。
                db.execSQL("DROP TABLE IF EXISTS annotations")
                db.execSQL(
                    """
                    CREATE TABLE annotations (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        bookId INTEGER NOT NULL,
                        locatorJson TEXT NOT NULL,
                        selectedText TEXT NOT NULL,
                        pageIndex INTEGER NOT NULL,
                        style TEXT NOT NULL,
                        color INTEGER NOT NULL,
                        note TEXT NOT NULL,
                        createdTimestamp INTEGER NOT NULL,
                        FOREIGN KEY (bookId) REFERENCES books(id) ON DELETE CASCADE
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS index_annotations_bookId ON annotations(bookId)")
            }
        }

        val MIGRATION_19_20 = object : Migration(19, 20) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE books ADD COLUMN totalCharacters INTEGER NOT NULL DEFAULT 0")
            }
        }

        val MIGRATION_20_21 = object : Migration(20, 21) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS chunk_embeddings (
                        chunkId INTEGER NOT NULL,
                        bookId INTEGER NOT NULL,
                        dim INTEGER NOT NULL,
                        vector BLOB NOT NULL,
                        PRIMARY KEY (chunkId),
                        FOREIGN KEY (chunkId) REFERENCES book_chunks(id) ON DELETE CASCADE
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS index_chunk_embeddings_bookId ON chunk_embeddings(bookId)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_chunk_embeddings_chunkId ON chunk_embeddings(chunkId)")
            }
        }

        val MIGRATION_21_22 = object : Migration(21, 22) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS book_keywords (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        bookId INTEGER NOT NULL,
                        keyword TEXT NOT NULL,
                        weight REAL NOT NULL,
                        rank INTEGER NOT NULL,
                        generatedTimestamp INTEGER NOT NULL,
                        FOREIGN KEY (bookId) REFERENCES books(id) ON DELETE CASCADE
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS index_book_keywords_bookId ON book_keywords(bookId)")
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS index_book_keywords_bookId_keyword ON book_keywords(bookId, keyword)")
            }
        }

        val MIGRATION_22_23 = object : Migration(22, 23) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS prompt_presets (
                        id TEXT NOT NULL,
                        category TEXT NOT NULL,
                        modality TEXT NOT NULL,
                        name TEXT NOT NULL,
                        description TEXT NOT NULL,
                        systemPrompt TEXT NOT NULL,
                        userPrompt TEXT NOT NULL,
                        isBuiltIn INTEGER NOT NULL,
                        isEnabled INTEGER NOT NULL,
                        sortOrder INTEGER NOT NULL,
                        updatedAt INTEGER NOT NULL,
                        PRIMARY KEY (id)
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS index_prompt_presets_category ON prompt_presets(category)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_prompt_presets_modality ON prompt_presets(modality)")
            }
        }

        val MIGRATION_23_24 = object : Migration(23, 24) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS prompt_profiles (
                        id TEXT NOT NULL,
                        name TEXT NOT NULL,
                        description TEXT NOT NULL,
                        modality TEXT NOT NULL,
                        enabledBlockIdsJson TEXT NOT NULL,
                        isBuiltIn INTEGER NOT NULL,
                        isActive INTEGER NOT NULL,
                        sortOrder INTEGER NOT NULL,
                        updatedAt INTEGER NOT NULL,
                        PRIMARY KEY (id)
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS lorebook_entries (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        scopeType TEXT NOT NULL,
                        scopeId TEXT NOT NULL,
                        title TEXT NOT NULL,
                        keysText TEXT NOT NULL,
                        content TEXT NOT NULL,
                        triggerMode TEXT NOT NULL,
                        priority INTEGER NOT NULL,
                        isEnabled INTEGER NOT NULL,
                        source TEXT NOT NULL,
                        updatedAt INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS index_lorebook_entries_scopeType_scopeId ON lorebook_entries(scopeType, scopeId)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_lorebook_entries_triggerMode ON lorebook_entries(triggerMode)")
            }
        }

        val MIGRATION_24_25 = object : Migration(24, 25) {
            override fun migrate(db: SupportSQLiteDatabase) {
                // 1. 无损重建 book_decomposition：从单书唯一主键演进为自增 id 多报告并存 + 5 模态/定向视角/原句池/校验报告字段
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS book_decomposition_new (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        bookId INTEGER NOT NULL,
                        bookType TEXT NOT NULL,
                        modality TEXT NOT NULL,
                        tier TEXT NOT NULL,
                        reportTitle TEXT NOT NULL,
                        focusPrompt TEXT NOT NULL,
                        focusPresetId TEXT NOT NULL,
                        outlineJson TEXT NOT NULL,
                        chapterSummariesJson TEXT NOT NULL,
                        bookSummary TEXT NOT NULL,
                        charactersJson TEXT NOT NULL,
                        timelineJson TEXT NOT NULL,
                        quotesJson TEXT NOT NULL,
                        characterBiosJson TEXT NOT NULL,
                        worldSettingJson TEXT NOT NULL,
                        chapterOverviewJson TEXT NOT NULL,
                        extendedReadingJson TEXT NOT NULL,
                        quotePoolJson TEXT NOT NULL,
                        verificationJson TEXT NOT NULL,
                        status TEXT NOT NULL,
                        updatedAt INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    INSERT INTO book_decomposition_new (
                        bookId, bookType, modality, tier, reportTitle, focusPrompt, focusPresetId,
                        outlineJson, chapterSummariesJson, bookSummary,
                        charactersJson, timelineJson, quotesJson, characterBiosJson,
                        worldSettingJson, chapterOverviewJson, extendedReadingJson,
                        quotePoolJson, verificationJson, status, updatedAt
                    )
                    SELECT
                        bookId,
                        bookType,
                        CASE
                            WHEN bookType IN ('stem') THEN 'concept_stem'
                            WHEN bookType IN ('history', 'history_academic') THEN 'classical_history'
                            WHEN bookType IN ('humanities') THEN 'argument'
                            WHEN bookType IN ('collection', 'collection_fanfic', 'poetry', 'dictionary', 'reference') THEN 'discrete_ref'
                            ELSE 'narrative'
                        END,
                        tier,
                        CASE tier
                            WHEN 'compact' THEN '极速导读'
                            WHEN 'standard' THEN '标准分析'
                            ELSE '深度分析'
                        END,
                        '',
                        '',
                        outlineJson,
                        chapterSummariesJson,
                        bookSummary,
                        charactersJson,
                        timelineJson,
                        quotesJson,
                        characterBiosJson,
                        worldSettingJson,
                        chapterOverviewJson,
                        extendedReadingJson,
                        '[]',
                        '',
                        status,
                        updatedAt
                    FROM book_decomposition
                    """.trimIndent()
                )
                db.execSQL("DROP TABLE book_decomposition")
                db.execSQL("ALTER TABLE book_decomposition_new RENAME TO book_decomposition")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_book_decomposition_bookId ON book_decomposition(bookId)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_book_decomposition_bookId_status_updatedAt ON book_decomposition(bookId, status, updatedAt)")

                // 2. 新增 L2 结构化实体-章节倒排账本表 chapter_entities
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS chapter_entities (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        decompositionId INTEGER NOT NULL,
                        bookId INTEGER NOT NULL,
                        chapterIndex INTEGER NOT NULL,
                        chapterTitle TEXT NOT NULL,
                        entityName TEXT NOT NULL,
                        entityType TEXT NOT NULL,
                        roleOrAction TEXT NOT NULL,
                        quoteSnippet TEXT NOT NULL,
                        FOREIGN KEY (decompositionId) REFERENCES book_decomposition(id) ON DELETE CASCADE
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS index_chapter_entities_bookId ON chapter_entities(bookId)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_chapter_entities_decompositionId ON chapter_entities(decompositionId)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_chapter_entities_bookId_entityName ON chapter_entities(bookId, entityName)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_chapter_entities_decompositionId_chapterIndex ON chapter_entities(decompositionId, chapterIndex)")
            }
        }

        // 降级迁移：早期版本短暂引入过「术语库」表（v19），现已回退到 v18。
        // 已升级到 v19 的旧库在降级时删除该表，避免 Room 因缺少 19→18 迁移而崩溃。
        val MIGRATION_19_18 = object : Migration(19, 18) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("DROP TABLE IF EXISTS glossary_entries")
            }
        }

        fun getInstance(context: Context): AppDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    "ebook_reader.db",
                )
                    .addMigrations(MIGRATION_5_6, MIGRATION_6_7, MIGRATION_7_8, MIGRATION_8_9, MIGRATION_9_10, MIGRATION_11_12, MIGRATION_12_13, MIGRATION_13_14, MIGRATION_14_15, MIGRATION_15_16, MIGRATION_16_17, MIGRATION_17_18, MIGRATION_18_19, MIGRATION_19_20, MIGRATION_20_21, MIGRATION_21_22, MIGRATION_22_23, MIGRATION_23_24, MIGRATION_24_25, MIGRATION_19_18)
                    .fallbackToDestructiveMigrationFrom(1, 2, 3, 4)
                    .build().also { INSTANCE = it }
            }
        }

        /** 关闭并置空单例。用于「导入备份」在覆盖数据库文件前释放句柄；下次 getInstance 重新打开。 */
        fun closeInstance() {
            synchronized(this) {
                try {
                    INSTANCE?.close()
                } catch (_: Exception) {
                }
                INSTANCE = null
            }
        }
    }
}
