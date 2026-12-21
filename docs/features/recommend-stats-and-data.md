# 智能推荐、阅读统计与数据备份/存储管理

本文档说明可选「智能推荐」插件的打分与多源检索流程、阅读时长与字数统计口径，以及数据清理和整库备份恢复机制。

---

## 一、智能推荐系统（可选插件）

默认关闭，在设置页开启 `recommend_enabled` 后，底部导航栏会出现「推荐」Tab，书籍详情页也会展示「推荐书籍」。
核心代码：[RecommendViewModel.kt](../../app/src/main/java/com/ebookreader/ui/recommend/RecommendViewModel.kt)、[RecommendationScorer.kt](../../app/src/main/java/com/ebookreader/ui/recommend/RecommendationScorer.kt)、[BookRecommendClient.kt](../../app/src/main/java/com/ebookreader/data/network/BookRecommendClient.kt)。

### 1. 用户阅读画像（`buildProfile()`）
- 扫描所有**阅读时长 > 0** 且已提取关键词的书籍：
  - 按 `totalReadingTime × keyword.weight` 累加每个关键词的偏好分（排除已在用户手动偏好题材 `preferredGenres` 里的词，避免重复计权）；
  - 按 `totalReadingTime` 累加热门作者分；
- 取 Top 15 关键词做一次**书库共现扩展**，最终取 Top 10 关键词 + Top 6 热门作者 + 用户手动配置的偏好题材（支持正权重加分、负权重排除），组成 `RecommendationScorer.Profile`。

### 2. 书库共现嵌入（路线 B，无需额外大模型）
- `buildCooccurrenceIndex()` 建立 `关键词 → 含该词的书籍 ID 集合` 倒排索引；
- `expandByCooccurrence()` 对权重 `>= maxWeight × 0.5` 且出现在 `> 1` 本书中的核心词，寻找书集 Jaccard 相似度 `>= 0.25` 的近邻词，最多取 Top 5，按 `原权重 × Jaccard × 0.4` 注入扩展词权重。
- 作用：即便两本书没有完全相同的词，只要它们的主题词经常在书库里一起出现，也能互相推荐。

### 3. 主推荐页的双路召回
1. **基于本机书库（共 5 个槽位）**：
   - 从有关键词的书中加权随机抽 5 本种子书（近 3 天抽过的书权重减半为 `0.5`，其余 `1.0`）；
   - 种子词做共现扩展后，对书库其他书按 `Σ(扩展池权重 × 候选词权重 × ln(1 + df))` 打分（`ln(1 + df)` 压低只在 1 本书出现的专名、抬升跨书通用主题词）；命中热门作者 `+0.6`；种子书自身打 `0.2` 折；
   - 取最多 4 本关键词推荐，不足 5 本的部分用未读随机书（排除「已阅」标签及已读完的书）补齐。
2. **联网多源检索（最终精选 8 本）**：
   - **支持 7 个来源**：Google Books（`gb:`）、Open Library（`ol:`，中文词先经 `GenreTranslations` 57 条映射译为英文）、豆瓣读书（`db:`）、Pixiv 小说（`pixiv:`，需用户填刷新凭据）、以及通过 `Xiu2BookSourceClient`（加载 `assets/official_sources.json`）接入的起点（`qd:`）、晋江（`jj:`）、菠萝包（`sf:`）。
   - **各书源客户端与资产状态补充**：
     - [PixivClient.kt](../../app/src/main/java/com/ebookreader/data/network/PixivClient.kt)：通过 OAuth2 `refresh_token` 换取并缓存 `access_token`（提前 60s 过期），请求头附带 `X-Client-Time` 与 `X-Client-Hash`（MD5），支持按标签搜、按书名搜、官方推荐与登录测试；
     - [Xiu2BookSourceClient.kt](../../app/src/main/java/com/ebookreader/data/network/Xiu2BookSourceClient.kt)：轻量 Legado 书源规则子集引擎（支持 GET/POST、HTML CSS 链与 JSON 路径，仅搜索与跳外链，不抓正文）；当前全部调用点均加载 `assets/official_sources.json`（起点/晋江/菠萝包 3 源），`assets/xiu2_shuyuan.json`（10 个第三方站）与 [WebNovelClient.kt](../../app/src/main/java/com/ebookreader/data/network/WebNovelClient.kt)（仅用于设置页 URL 测试）当前均**未接入**推荐召回链路。
   - **质量门控与综合评分**：
     - 硬门控 `qualityGatePass()`：仅 Pixiv 强制要求收藏数 `>= 100`（`popularity >= log10(101)`）；
     - 总分 = `scoreCandidate()` + `1.0 × qualityScore()`：
       - 语言加权：简体 `+1.0`、繁体 `+0.5`、非中文 `-0.4`；
       - 偏好题材加减权 + 画像词得分 + 搜索词命中 `+1.0` + `popularity × 0.15`；
       - 来源质量基线（Google `0.60`、豆瓣/Pixiv/起点/晋江/菠萝包 `0.55`、Open Library `0.50`、其他 `0.25`）+ Google/豆瓣评分可信度加成 + 有简介 `+0.05`。
   - **多样性配额与去重**：按来源限额（`db:8, gb:8, ol:8, pixiv:2, qd:3, jj:3, sf:3`）取前 30，再优先避开 24 小时内展示过的 `"title|author"` 选出 8 本。

### 4. 单本书推荐（书籍详情页）
在 `BookDetailViewModel.buildSingleBookRecommendations()` 中，使用统一的**五路加权相关性**（满分 1.0）：
- **标签相似度** `0.35` + **同作者** `0.20` + **书名题材** `0.10` + **简介关键词** `0.20` + **正文关键词** `0.15`；
- 书名互相包含（同人/续作强信号）直接给 `0.40` 保底分；
- 联网阶段对作者搜索严格校验 `sameAuthor`，对书名命中的“确认本”会再拉详情/标签做二次关联搜索；最终返回最多 10 本（有联网结果时保底 3 本、软上限 6 本）。

### 5. 「不感兴趣」过滤
- 在主推荐页点「不感兴趣」，会将 `dismissKey`（如 `book:12`、`db:12345`）存入 `ApiKeyManager` 的 `dismissed_recommendations` 列表并在后续刷新中过滤；可在设置页一键清空。
- *注意点*：书籍详情页的单本书推荐当前未接入 `dismissed_recommendations` 过滤。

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
