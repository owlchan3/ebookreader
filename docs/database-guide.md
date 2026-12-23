# Room 数据库与备份恢复指南

## 1. 数据库概览

- 实现文件：[AppDatabase.kt](../app/src/main/java/com/ebookreader/data/local/AppDatabase.kt)
- 数据库文件名：`ebook_reader.db`
- 当前版本：**v25**（`exportSchema = true`，Schema JSON 导出至 `app/schemas/com.ebookreader.data.local.AppDatabase/`）
- 历史迁移策略：v1–v4 允许破坏式重建（`fallbackToDestructiveMigrationFrom(1, 2, 3, 4)`）；**v5 起全部通过显式 `Migration` 无损升级**（共 20 条迁移，含历史回退用的 `MIGRATION_19_18`；注：历史上跳过了 `MIGRATION_10_11`，v10→v11 不存在）。

## 2. 实体表清单（20 张表 / 15 个 DAO）

| 分组 | 实体类 | 表名 | 对应 DAO | 关键外键 / 索引 |
|---|---|---|---|---|
| 书籍与目录 | `BookEntity` | `books` | `BookDao` | 主键自增；含 `filePath`、`originalFilePath`、`currentLocator`、`totalCharacters` |
| | `ChapterEntity` | `chapters` | `BookDao` | 关联 `books` |
| | `BookRelationCrossRef` | `book_relation_cross_ref` | `BookDao` | 相关书籍（作者自动关联 / 手动添加 / 屏蔽标记） |
| 标签与书架 | `TagEntity` | `tags` | `TagDao` | 内置特殊标签名：「已阅」「置顶」 |
| | `BookTagCrossRef` | `book_tag_cross_ref` | `TagDao` | 书-标签多对多关联 |
| | `TagGroupEntity` | `tag_groups` | `TagDao` | 命名书架，含 `query` 布尔检索表达式 |
| 标注与书签 | `BookmarkEntity` | `bookmarks` | `BookmarkDao` | 关联 `books` |
| | `AnnotationEntity` | `annotations` | `AnnotationDao` | 外键 `bookId → books(id) ON DELETE CASCADE`，`index_annotations_bookId` |
| AI 对话与 RAG | `ConversationEntity` | `conversations` | `ChatDao` | 外键 `bookId → books(id) ON DELETE CASCADE` |
| | `ChatMessageEntity` | `chat_messages` | `ChatDao` | 外键 `conversationId → conversations(id) ON DELETE CASCADE` |
| | `BookChunkEntity` | `book_chunks` | `BookChunkDao` | 唯一索引 `(bookId, chunkIndex)`，含 `eventSummary` |
| | `ChunkEmbeddingEntity` | `chunk_embeddings` | `ChunkEmbeddingDao` | 外键 `chunkId → book_chunks(id) ON DELETE CASCADE`，`vector BLOB` |
| AI 拆书 | `BookDecompositionEntity` | `book_decomposition` | `BookDecompositionDao` | 自增 `id` 主键支持同书多报告（按档位/定向视角并存），索引 `(bookId)`、`(bookId, status, updatedAt)`，含 5 模态/原句池/零成本事实校验 JSON |
| | `ChapterEntityLedgerEntity` | `chapter_entities` | `ChapterEntityDao` | L2 结构化实体-章节倒排账本；外键 `decompositionId → book_decomposition(id) ON DELETE CASCADE`，索引 `bookId`、`decompositionId`、`(bookId, entityName)`、`(decompositionId, chapterIndex)` |
| 关键词 | `BookKeywordEntity` | `book_keywords` | `BookKeywordDao` | 唯一索引 `(bookId, keyword)`，外键级联删除 |
| 阅读统计 | `DailyReadingSessionEntity` | `daily_reading_sessions` | `DailyReadingSessionDao` | 唯一索引 `date` |
| | `DailyBookReadingEntity` | `daily_book_reading` | `DailyBookReadingDao` | 唯一索引 `(date, bookId)` |
| Prompt 预设 | `PromptPresetEntity` | `prompt_presets` | `PromptPresetDao` | 索引 `category`、`modality`，支持编排积木、全局立场与管道模板 |
| | `PromptProfileEntity` | `prompt_profiles` | `PromptProfileDao` | 方案包（Profile）切换与积木启用集合 |
| 书籍世界书 | `LorebookEntryEntity` | `lorebook_entries` | `LorebookDao` | 索引 `(scopeType, scopeId)`、`triggerMode`，蓝灯常驻 / 绿灯触发 |

## 3. 备份与恢复契约（`BackupManager`）

实现文件：[BackupManager.kt](../app/src/main/java/com/ebookreader/data/backup/BackupManager.kt)

- **导出（`exportBackup`）**：
  1. 先执行 `AppDatabase.getInstance(context).checkpoint()`（`PRAGMA wal_checkpoint(FULL)`），把 WAL 合并进主库文件；
  2. 写入单 ZIP：`manifest.json`（`format = "ebookreader-backup"`, `version = 1`）、`ebook_reader.db`（及可选 `-wal`/`-shm`）、`books/**`、`covers/**`、`shared_prefs/*.xml`。
- **恢复（`importBackup`）**：
  1. 先校验 `manifest.json` 的 `format` 字段，校验失败不破坏现有数据；
  2. 调用 `AppDatabase.closeInstance()` 关闭并置空 Room 单例；
  3. 清空现有 DB 三件套、`filesDir/books`、`filesDir/covers`、`dataDir/shared_prefs/*.xml`；
  4. 逐项做 Zip-Slip 路径安全检查（`isSafePath`）后解压覆盖；
  5. 由调用方执行 `BackupManager.restartApp(context)` 重启进程，重建所有 `Injector` 与数据库单例。

> **扩展提醒**：如果未来新增用户数据目录（例如 `filesDir/exports`、`filesDir/fonts`）或独立数据库文件，**必须同步评估是否纳入 `BackupManager`**，避免用户换机备份丢失数据。

## 4. 修改数据库表的强制清单

1. 核对涉及的 Entity、DAO、Mapper（[EntityMappers.kt](../app/src/main/java/com/ebookreader/data/mapper/EntityMappers.kt)）和 Domain Model。
2. 将 `AppDatabase` 的 `version` 加 1，并编写 `MIGRATION_N_N1` 加入 `.addMigrations(...)`。
3. 注意 SQLite/Room 精确校验规则：非空列 `ALTER TABLE` 必须带 `DEFAULT`，且列类型、`NOT NULL`、外键、索引名称必须与 `@Entity` 注解完全一致（历史上 v18→v19 曾因默认约束差异触发 Room 校验崩溃）。
4. 运行 `:app:kspDebugKotlin` 自动生成新的 `app/schemas/.../<version>.json`，并把生成的 JSON 文件连同代码一并提交。
5. 核对 `BackupManager` 与单测是否需要更新。
