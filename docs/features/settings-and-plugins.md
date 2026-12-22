# 设置中心、拓展功能与全应用偏好键清单

本文档完整梳理设置中心（方案 A：**四分组首页 + 4 个专属二级子页**，已消除全部原生 `AlertDialog`）与全应用所有 `SharedPreferences` 持久化配置键，确保改配置、做备份或排错时有据可查。

> 模块化源码：[SettingsScreen.kt](../../app/src/main/java/com/ebookreader/ui/settings/SettingsScreen.kt)（~280 行首页）、[SettingsComponents.kt](../../app/src/main/java/com/ebookreader/ui/settings/SettingsComponents.kt)、[SettingsSheets.kt](../../app/src/main/java/com/ebookreader/ui/settings/SettingsSheets.kt)、[SettingsAiScreen.kt](../../app/src/main/java/com/ebookreader/ui/settings/SettingsAiScreen.kt)、[SettingsTtsScreen.kt](../../app/src/main/java/com/ebookreader/ui/settings/SettingsTtsScreen.kt)、[SettingsRecommendScreen.kt](../../app/src/main/java/com/ebookreader/ui/settings/SettingsRecommendScreen.kt)、[SettingsStorageScreen.kt](../../app/src/main/java/com/ebookreader/ui/settings/SettingsStorageScreen.kt)、[SettingsViewModel.kt](../../app/src/main/java/com/ebookreader/ui/settings/SettingsViewModel.kt)（由 4 个二级子页通过父路由 back-stack entry 共享）。

---

## 一、设置首页 4 大分组与二级子页

### 1. 阅读与书库（`01`）
- **书库显示阅读进度**：行内 `Switch` 开关（无弹窗），通过 `SharedPreferences` 监听实时刷新书库卡片；
- **标签管理**：点击打开 `SettingsTagsSheet`（`AppBottomSheet`），保护内置「已阅」「置顶」标签不可删除，普通标签支持新建、重命名与确认删除；
- **章节识别规则**：点击打开 `SettingsChapterPatternsSheet`，通过 `Regex(pattern)` 试编译做实时语法校验，支持启用/停用与删除。

### 2. 拓展功能（`02`，原「插件仓库」）
移除外层「已安装插件」折叠套娃，三个拓展直接平级展示；采用「左侧导航区（带古铜色 `配置 ›` 提示）`|` 右侧独立 `Switch`」双热区设计：

1. **AI 智能助手**（`settings/ai` → [SettingsAiScreen.kt](../../app/src/main/java/com/ebookreader/ui/settings/SettingsAiScreen.kt)）
   - 总开关（`ai_plugin_enabled`）、API 地址、API Key（掩码显示）、主模型（6 个预设 + 手动输入 + 在线拉取 `/models`）；
   - **AI 分析独立配置**（原「AI 拆书」）：逐章（Map）阶段可单独指定低价模型、API 地址与 API Key，留空均沿用主设置。
2. **语音朗读 (TTS)**（`settings/tts` → [SettingsTtsScreen.kt](../../app/src/main/java/com/ebookreader/ui/settings/SettingsTtsScreen.kt)）
   - 总开关（`tts_enabled`）、**行内语速滑块**（`0.5x ~ 2.0x`）；
   - 合成方案切换：「系统语音引擎（`system`）」/「OpenAI 兼容（`openai`）」；系统模式合并 `PackageManager` 与 `TextToSpeech.engines`，云端模式支持拉取模型与音色并合并内置音色目录。
3. **智能推荐**（`settings/recommend` → [SettingsRecommendScreen.kt](../../app/src/main/java/com/ebookreader/ui/settings/SettingsRecommendScreen.kt)）
   - 总开关（`recommend_enabled`，控制底栏「推荐」Tab）；
   - 偏好题材权重与英文对照标签、Google Books 密钥、自定义补充搜索地址（含连通性测试）、Pixiv 小说凭证（含测试登录）、清空不感兴趣记录。

### 3. 数据与归档（`03`）
1. **阅读统计** → 跳转 `StatsScreen`（`01`–`05` 馆藏卡片、渐显面积曲线图、等宽数字 `tnum`）；
2. **存储与检索索引**（`settings/storage` → [SettingsStorageScreen.kt](../../app/src/main/java/com/ebookreader/ui/settings/SettingsStorageScreen.kt)）→ 合并原存储详情、清理重复文件、单书删除索引与清空全部索引，顶部提供总占用与分段占比条；
3. **导出全库备份 / 导入备份恢复** → SAF 创建 ZIP 备份或全量恢复并延迟重启生效，结果使用 `AppConfirmDialog` 提示。

### 4. 关于（`04`）
- **使用帮助**（`HelpScreen`）、**开源许可**（`LicensesScreen`）、**EBookReader 版本信息**（`BuildConfig.VERSION_NAME`）。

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
3. **已修复：标签管理区深浅色适配**：设置页内置标签 Chip 已改为复用 `Theme.kt` 的 `readTagChipColors()`，自动适配浅色与深色主题。
