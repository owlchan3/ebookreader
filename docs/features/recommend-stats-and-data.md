# 智能推荐、阅读统计与数据备份/存储管理

本文档说明可选「智能推荐」插件的打分与多源检索流程、阅读时长与字数统计口径，以及数据清理和整库备份恢复机制。

---

## 一、智能推荐系统（可选插件）

默认关闭，在设置页开启 `recommend_enabled` 后，底部导航栏会出现「推荐」Tab，书籍详情页也会展示「推荐书籍」。
核心代码：[RecommendViewModel.kt](../../app/src/main/java/com/ebookreader/ui/recommend/RecommendViewModel.kt)、[UserPreferenceProfileBuilder.kt](../../app/src/main/java/com/ebookreader/ui/recommend/UserPreferenceProfileBuilder.kt)、[RecommendationScorer.kt](../../app/src/main/java/com/ebookreader/ui/recommend/RecommendationScorer.kt)、[RecommendationRanker.kt](../../app/src/main/java/com/ebookreader/ui/recommend/RecommendationRanker.kt)、[SemanticInterestClusterer.kt](../../app/src/main/java/com/ebookreader/ui/recommend/SemanticInterestClusterer.kt)、[BookVectorStore.kt](../../app/src/main/java/com/ebookreader/ui/recommend/BookVectorStore.kt)、[OnlineSourceHub.kt](../../app/src/main/java/com/ebookreader/data/network/OnlineSourceHub.kt)、[BookRecommendClient.kt](../../app/src/main/java/com/ebookreader/data/network/BookRecommendClient.kt)。

### 1. 关键词与词云基础（Stage R0：`KeywordScoring`）
- 关键词打分改为 **亚线性 TF（`f^0.65`）× IDF × 词性权重 × 全书分块分布度（`0.45 ~ 1.0`）**，压低单章扎堆龙套词；
- 修复 MMR 去重尺度为比例衰减 `score × (1 - λ × maxSim)`，权重经幂次平滑映射到 `[0.15, 1.0]`，兼顾头部区分度与中腰部题材词梯队。

### 2. 用户阅读画像（Stage R1：`UserPreferenceProfileBuilder`）
- 按 **对数时长 × 进度/完读系数 × 置顶加成（×1.4）× Hill「慢-快-慢」时间衰减** 计算单书喜爱度 `affinity`（收敛上限 `14.0`）：
  - 外部「已阅」书籍按 `totalCharacters / 450`（缺省按 `totalPages × 600`）换算等效时长；
  - 2 分钟内误点打开自动降噪；
  - Hill 衰减 `0.35 + 0.65 / (1 + (days / 60)^2.5)` 保证近 2–3 周平台期、30–90 天加速区分、150 天+ 保留 `0.35` 老书底薪；
  - 严格剥离系统标签（「已阅」「置顶」），避免污染题材相似度与搜索词。
- **钟形词频权重 `collectionWeight(df, totalBooks)`**：极小书库（`<= 3`）平坦保护 `1.0`；`df == 1` 孤立专名降至 `0.15`；中频题材词峰值最高；`df / totalBooks > 0.35` 跨书泛词强衰减且禁止参与共现扩展。

### 3. 主推荐页的多路召回、校准与端侧语义精排（Stage R1–R3）
1. **两段渐进式单批生成（总计 ~24–28 本）**：
   - **Phase 1（< 150ms 秒出本地）**：只读已有磁盘向量缓存（零 ONNX 阻塞，缺失向量后台补算），按 `affinity^0.75` 抽种子，融合 `自定义标签 (0.35) + 正文关键词加权余弦 (0.30) + 同作者 (0.20) + 书名/简介题材 (0.15)` 与多兴趣簇语义相似度；未读/在读 `×1.25`，已阅/读完 `×0.35`（保留老书重温机会），MMR 取 8 本匹配 + 2 本未读探索（共最多 10 本）；
   - **Phase 2（单批 2.8s 超时熔断并行拉取联网 18 本）**：
     - **Query 生成**：从手动正权重偏好题材 + 高喜爱度自定义标签 + 钟形核心关键词三路加权生成 3 个聚焦查询词，自动排除系统标签与高负反馈词；
     - **Tier 1 官方/公开 API**：豆瓣读书（放宽弱元数据 `requireMatch` 误杀）、微信读书公开搜索（`wr:`）、Bangumi 书籍（`bgm:`）、Apple Books（`ab:`）、Google Books（中文词加 `langRestrict=zh`）、Open Library（仅英文映射触发）、Gutendex 公版经典（`pg:`，仅英文映射触发）、Pixiv 小说；
     - **Tier 2 中文网文官方站**（`assets/official_sources.json`，并行独立配额 + 单源 2.8s 超时熔断 + 连续失败 2 次冷却 30 分钟）：起点（`qd:`）、晋江（`jj:`）、菠萝包（`sf:`）、纵横（`zh:`）、刺猬猫（`cwm:`）、红袖（`hx:`）、塔读（`td:`）；
     - **Tier 3 扩展兜底源**：`assets/xiu2_shuyuan.json` 轻量抽样 2 站 + 用户自定义 `WebNovelClient`（低质量基线 `0.30`）；
     - **跨源去重合并 + 校准 + 曝光降权恢复 + MMR**：按归一化书名+作者合并取最优元数据；源内 Min-Max + 排名百分位校准；对本地与联网书统一施加**曝光降权逐渐恢复**（刚被推荐权重降至 `0.12`，按 `0.12 + 0.88 × h² / (h² + 24²)` 在 24–72 小时内平滑恢复至 `0.91+`）；MMR 精选 18 本与本地交错混排输出 20–28 本。
3. **端侧书籍画像向量（Stage R3：`BookVectorStore` + `SemanticInterestClusterer`）**：
   - 复用进程级单一 `EmbeddingModel` 与 `embedMutex`（避免双份 ONNX 内存占用与并发竞态）；
   - 以轻量二进制文件 `filesDir/recommend/book_vectors.bin` 缓存 512 维对称向量（零 Room 迁移，含 `contentHash64` 变更检测与删书 GC）；
   - 对高喜爱度 Top 25 书籍做 1–3 簇球面加权 K-Means，保留多口味读者（如科幻 + 历史）的多个兴趣中心；模型不可用时无缝回退至 R1/R2 评分。

### 4. 单本书推荐（书籍详情页）
在 `BookDetailViewModel.buildSingleBookRecommendations()` 中，使用统一的五路加权相关性（自动剥离「已阅/置顶」系统标签，共享钟形 `collectionWeight`），并接入 `dismissed_recommendations` 过滤及新增的微信读书/Bangumi/Apple Books/并行网文源。

### 5. 「不感兴趣」负反馈学习
- 在主推荐页点「不感兴趣」，除将 `dismissKey` 存入 `dismissed_recommendations` 外，还会将关联作者（步长 `-0.45`、封顶 `-1.5`）与题材/标签（步长 `-0.25`、封顶 `-1.0`）写入 `ai_plugin_prefs` 负反馈惩罚表（30 天半衰期衰减，且尊重显式正权重偏好题材）；
- 在设置页点击「清空不感兴趣记录」会同步清空 `dismissed_recommendations` 与两张负反馈权重表。

---

## 二、阅读统计（时长与字数口径）

核心代码：[ReaderViewModel.kt](../../app/src/main/java/com/ebookreader/ui/reader/ReaderViewModel.kt)（结算）、[StatsViewModel.kt](../../app/src/main/java/com/ebookreader/ui/stats/StatsViewModel.kt)（展示）。

### 1. 阅读时长何时结算？
- 进入阅读页（`loadBook()`）或从聊天页返回阅读页（`onScreenResume()`）时，重置 `readingStartTime`（确保切去聊天不会算作阅读时长）；
- 离开阅读页、切后台或 `onCleared()` 调用 `saveProgress()` 时，算出本次阅读秒数 `elapsed`，同时落库三处：
  1. `books.totalReadingTime`（单本书累计时长）；
  2. `daily_reading_sessions`（按日期 `"yyyy-MM-dd"` 聚合的每日总时长）；
  3. `daily_book_reading`（按「日期 + 书 ID」聚合的单日单书时长）。

### 2. 统计页各项指标口径
- **累计阅读时长**：取 `daily_reading_sessions` 全表求和——**删书不会丢掉历史累计阅读时长**；
- **近 7 天折线图 & 单日 Top 3**：取近 7 天 `daily_reading_sessions`；点击某一天时查 `daily_book_reading` 列出当天读最久的 3 本书；
- **总字数与已读字数**：
  - 首次进入统计页时会对 `totalCharacters == 0` 的历史老书执行一次 `backfillMissingCharacterCounts()` 补算（PDF 按 `totalPages × 600` 估算，其余调用 `chatRepository.countCharacters()`）；
  - 含「已阅」标签的书直接按 `totalCharacters` 算 100% 已读，其余按 `totalCharacters × currentPage / totalPages` 折算。

---

## 三、存储管理、孤儿清理与整库备份恢复

核心代码：[SettingsViewModel.kt](../../app/src/main/java/com/ebookreader/ui/settings/SettingsViewModel.kt)、[BackupManager.kt](../../app/src/main/java/com/ebookreader/data/backup/BackupManager.kt)。

### 1. 存储统计与清理
- **存储详情**：分别统计 `filesDir/books`（含按扩展名明细）、`filesDir/covers`、`book_chunks` 索引、`book_decompositions` 拆书、`chat_messages` 对话，以及 SQLite `ebook_reader.db`（含 `-wal`/`-shm`）总占用。
- **清理存储（`cleanupStorage()`）**：扫描 `filesDir/books`，删除未被数据库任何 `Book.filePath` 引用（且非 `.genv` 标记）的残留孤儿文件。
- **清理检索索引**：删除单本或全部 `book_chunks` 后，调用 `AppDatabase.vacuum()` 真正把 SQLite 文件体积收缩还给系统。

### 2. 整库 ZIP 备份与恢复（换机方案）
- **导出备份**：
  1. 先执行 `AppDatabase.checkpoint()`（`PRAGMA wal_checkpoint(FULL)`），确保 WAL 日志全部写回主库文件；
  2. 将 `manifest.json`（`format = "ebookreader-backup"`, `version = 1`）、数据库三件套、`books/`、`covers/` 及 `shared_prefs/*.xml` 打包进单个 ZIP。
- **导入恢复（全量覆盖式）**：
  1. 先校验 `manifest.json` 合法性（校验不通过不会动本地任何数据），且所有解压路径经 `isSafePath()` 防止 Zip-Slip 路径穿越；
  2. 调用 `AppDatabase.closeInstance()` 关闭数据库连接，清空本地数据库、`books/`、`covers/` 与 `shared_prefs/*.xml`；
  3. 解压恢复全部文件后，延迟 `1800ms` 自动调用 `BackupManager.restartApp()` 杀进程重启，彻底重置内存里的 `Injector` 与数据库单例。
