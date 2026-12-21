# 设置中心、插件配置与全应用偏好键清单

本文档完整梳理 [SettingsScreen.kt](../../app/src/main/java/com/ebookreader/ui/settings/SettingsScreen.kt)（1,730 行）与 [SettingsViewModel.kt](../../app/src/main/java/com/ebookreader/ui/settings/SettingsViewModel.kt)（550 行）的 6 大分组，以及全应用所有 `SharedPreferences` 持久化配置键，确保改配置、做备份或排错时有据可查。

---

## 一、设置页 6 大功能分组

### 1. 插件仓库（折叠卡片「已安装插件」，默认收起）
内置 3 个可选插件，均支持一键开关，开启后在下方展开专属配置项：

1. **AI 智能助手（v1.0）**（`ai_plugin_enabled`）
   - **API Key**（掩码显示前 4 + 后 4 位）与 **API 地址**（默认 `https://api.deepseek.com/v1`，请求拼接 `/chat/completions`）；
   - **AI 模型**：含 6 个预设（`deepseek-chat` / `deepseek-reasoner` / `claude-sonnet-5` / `claude-opus-5` / `gpt-4o` / `gpt-4o-mini`）、手动输入，以及「从 API 获取模型列表」（调用 `GET {baseUrl}/models` 拉取去重排序）；
   - **AI 拆书配置**：仅编辑逐章（Map）阶段独立配置——`逐章模型（低价）`、`逐章 API 地址`、`逐章 API Key`（空值均沿用主设置），全书总结固定沿用主设置。
2. **语音朗读 TTS（v3.0）**（`tts_enabled`）
   - **朗读语速**：滑块 `0.5x ~ 2.0x`（步进 `0.1x`，默认 `1.0x`）；
   - **合成方案**：二选一「系统语音引擎（`system`）」/「云端 OpenAI 兼容（`openai`）」；
   - **系统引擎模式**：枚举可用 TTS 引擎（同时合并 `PackageManager.queryIntentServices("android.intent.action.TTS_SERVICE", MATCH_ALL)` 与 `TextToSpeech.engines`，兼容 MagicOS 过滤），首项固定为「系统默认」；
   - **云端合成模式**：配置 API 地址、API Key、模型与音色；自动或手动并行拉取 `/models`（正则优先筛选含 `tts/audio/cosyvoice/voice/speech/fish/melotts/sovits/bert-vits/gpt-sovits`）与 `/audio/voice/list`，并与内置音色目录合并（小米 MiMo 9 个内置音色；OpenAI/CosyVoice 通用 14 个内置音色）。*注：设置页不含试听按钮，仅阅读页触发合成。*
3. **智能推荐（v1.0）**（`recommend_enabled`，开启后 `MainActivity` 动态在底栏插入「推荐」Tab）
   - **偏好题材**：增删题材并编辑权重（支持负数表示排除）与英文标签（新增时自动查 `GenreTranslations` 57 条映射表回填英文标签）；
   - **Google Books 密钥**：可选填（留空使用匿名额度）；
   - **自定义补充搜索地址**：增删 URL 并支持「测试地址是否生效」（调用 `WebNovelClient.testUrl()`）；*注：见下方「已知未接线提示」*；
   - **Pixiv 小说**：编辑 `refresh_token`、`client_id`、`client_secret`（带 pixivpy 默认值），内置「测试登录」按钮调用 `PixivClient.testLogin()`；
   - **清空不感兴趣记录**：一键重置主推荐页屏蔽列表。

### 2. 章节识别（自定义正则表达式）
- 添加规则时通过 `Regex(pattern)` 试编译做**实时语法校验**，非法则标红禁提交；
- 已添加规则以 Chip 列表展示：点击切换启用/停用（停用态透明度 0.35），点尾部图标删除。

### 3. 阅读设置
- **书库显示阅读进度**：二选一「始终显示」（默认）/「始终不显示」，通过 `SharedPreferences` 监听实时刷新书库卡片。

### 4. 标签管理（折叠卡片「管理所有标签」，默认收起）
- 列出全部标签及「+ 新建标签」入口；
- **系统内置标签保护**：「已阅」「置顶」无删除按钮，点击仅弹说明弹窗，`SettingsViewModel.deleteTag()` 亦拦截删除；
- 普通标签点击可重命名、点尾部图标确认删除。

### 5. 数据管理（7 项）
1. **书籍统计** → 跳转 `StatsScreen`；
2. **存储详情** → 异步统计书籍文件（含按扩展名明细）、封面、检索索引、拆书结果、聊天记录与 SQLite 三件套大小；
3. **清理存储** → 删除 `filesDir/books` 下未被数据库 `filePath` 引用且非 `.genv` 的孤儿文件；
4. **删除某本书的索引** → 按分块数降序列出，单本删除并 `VACUUM` 回收空间；
5. **清空全部索引** → 二次确认后清空全部 `book_chunks` 并 `VACUUM`；
6. **导出备份** → SAF 创建 `EBookReader_backup_yyyyMMdd_HHmm.zip`；
7. **导入备份** → 校验 `manifest.json` 全量恢复并在 1800ms 后重启应用。

### 6. 关于（3 项）
- **版本信息**（`BuildConfig.VERSION_NAME`）、**开源许可**（跳转 `LicensesScreen`）、**使用帮助**（跳转 `HelpScreen`）。

---

## 二、全应用 SharedPreferences 配置键全量表

全项目实际使用 **5 个** `SharedPreferences` 文件（均纳入 `BackupManager` 整库备份；注：`build.gradle.kts` 虽引入了 `datastore-preferences`，当前业务代码实际均使用 `SharedPreferences`）：

| Prefs 文件名 | 所属模块 | 关键 Key | 默认值与用途 |
|---|---|---|---|
| **`ai_plugin_prefs`** | [ApiKeyManager.kt](../../app/src/main/java/com/ebookreader/data/network/ApiKeyManager.kt) | `ai_plugin_enabled`、`api_key`、`ai_model`、`ai_base_url` | AI 插件总开关、密钥、主模型（`deepseek-chat`）、地址 |
| | | `decompose_map_model`、`decompose_api_key`、`decompose_base_url`（另残留未接线 `decompose_tier`、`decompose_reduce_model`） | AI 拆书逐章独立配置 |
| | | `chat_input_${bookId}` | 按书保存对话输入框草稿 |
| | | `chapter_patterns`、`hidden_chapters_${bookId}` | 自定义章节正则 JSON、按书合并/隐藏的章节标题 |
| | | `tts_enabled`、`tts_speed`、`tts_engine`、`tts_provider`、`tts_openai_{url,key,model,voice}` | 语音朗读开关、语速、系统引擎与云端合成配置 |
| | | `bookshelf_show_progress`、`bookmark_label_percent_migrated` | 书库进度开关、旧书签百分比标题一次性迁移标记 |
| | | `recommend_enabled`、`preferred_genres`、`google_books_api_key`、`pixiv_{refresh_token,client_id,client_secret}`、`dismissed_recommendations`、`recently_shown_recommendations`、`recent_seed_books`、`custom_search_urls` | 推荐插件开关、偏好题材、各书源凭据、去重/冷却/屏蔽缓存 |
| | | `pagecount_${bookId}_${fontSize}_${screenW}`、`poscount_${bookId}` | 阅读器两层页码持久化缓存 |
| **`reader_prefs`** | `ReaderViewModel.kt` | `reader_font_size`（`1.0f`）、`reader_theme`（`"default"`）、`reader_brightness`（`1.0f`）、`reader_scroll`（`false`）、`reader_conversion_${bookId}`（`"none"`） | 全局阅读字号/主题/亮度/翻页模式，以及按书繁简转换模式 |
| **`importer_prefs`** | `BookImporter.kt` | `trailing_strip_v2_${absolutePath}` | `SANITIZE_VERSION = 2` EPUB 尾部残留已清理标记 |
| **`chunk_index_meta`** | `ChatRepositoryImpl.kt` | `chunk_index_version`（目标 `7`）、`embedding_model_version`（目标 `2`） | 全局分块与向量算法版本失效守卫 |
| **`stats_prefs`** | `StatsViewModel.kt` | `char_backfill_done` | 首次进入统计页补算老书字数的一次性标记 |

---

## 三、源码审计发现的注意点

1. **「自定义补充搜索地址」尚未接入推荐引擎**：设置页可以编辑 `custom_search_urls` 并通过 `WebNovelClient.testUrl()` 测试连通性，但 `WebNovelClient.search()` 当前在全仓库**零调用**，并未接入 `RecommendViewModel` 或 `BookDetailViewModel` 的联网推荐召回。
2. **两处拆书配置项未接线**：`decompose_tier` 与 `decompose_reduce_model` 仅保留在 `ApiKeyManager` / `SettingsViewModel` 中，UI 与 `DecomposeEngine` 均未读写。
3. **标签管理区深浅色小瑕疵**：设置页标签管理卡片中内置标签 Chip 的底色硬编码为深色值（`0xFF363029`），未复用 `Theme.kt` 的 `readTagChipColors()`。
