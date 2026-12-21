# EBookReader 架构说明

## 1. 整体分层

EBookReader 是纯客户端、本地优先（Local-First）的 Android Jetpack Compose 应用，采用轻量化 MVVM + Repository 分层，通过手动单例 [Injector.kt](file:///D:/EBookReader/ebook-reader/app/src/main/java/com/ebookreader/di/Injector.kt) 组装依赖。

```text
UI Layer (Jetpack Compose + ViewModels)
   ├── Bookshelf / Tags / BookDetail / Stats / Help / Licenses / Settings
   ├── Reader (Reflowable EPUB + Fixed Layout + PDF + TTS + Selection + Dict)
   ├── Chat (全书 RAG 问答) & Decompose (AI 后台拆书)
   └── Recommend (可选插件：本机画像 + 联网书源推荐)
        │
        ▼
Domain Layer (domain/model/*, domain/repository/*)
        │
        ▼
Data Layer
   ├── data/local/       Room AppDatabase (v22, 16 表) + 离线词典解析 (Moedict / ECDICT)
   ├── data/importer/    BookImporter + 自研 mobi/* (PalmDB/HUFF/KF8 → EPUB)
   ├── data/ml/          ONNX Runtime (bge-small-zh) + jieba/THUOCL 关键词提取
   ├── data/network/     ApiKeyManager + DeepSeekClient (OpenAI 兼容) + CloudTts + 推荐书源
   └── data/backup/      BackupManager (全库 ZIP 导出/覆盖恢复)
        │
        ▼
Vendored Engine
   └── readium-kit/      Readium Kotlin Toolkit 3.3.0 (includeBuild 复合构建，含 9 个定制补丁文件)
```

## 2. 入口、导航与全局通信

- **Application**：[EBookReaderApp.kt](file:///D:/EBookReader/ebook-reader/app/src/main/java/com/ebookreader/EBookReaderApp.kt) 初始化 `Timber`、`Injector.init(this)`，并提供自定义 Coil `ImageLoader`（针对 `*.pximg.net` 自动注入 Pixiv `Referer` 头）。
- **Activity**：[MainActivity.kt](file:///D:/EBookReader/ebook-reader/app/src/main/java/com/ebookreader/MainActivity.kt) 承载 `MainScreen()`，处理两类外部 Intent：
  - 拆书通知栏回跳：`pendingDecompose`（`Pair<Long, String>?`）；
  - 系统「打开方式」导入：`importRequests`（`MutableStateFlow<Uri?>`），由 `BookshelfScreen` 消费。
- **动态底栏**：`MainScreen()` 监听 `SharedPreferences("ai_plugin_prefs")` 的 `recommend_enabled` 键动态决定是否显示「推荐」Tab。
- **路由表**：见 [NavRoutes.kt](file:///D:/EBookReader/ebook-reader/app/src/main/java/com/ebookreader/ui/navigation/NavRoutes.kt) 与 [AppNavGraph.kt](file:///D:/EBookReader/ebook-reader/app/src/main/java/com/ebookreader/ui/navigation/AppNavGraph.kt)，其中 `Chat` 与 `Decompose` 路由带 AI 插件开关守卫。

## 3. 核心依赖装配（`Injector`）

`Injector.init(context)` 按顺序构建全局单例：
1. `AppDatabase` → 6 个 Repository（`Book`、`Tag`、`Bookmark`、`Annotation`、`Chat`、`Keyword`）
2. `ApiKeyManager`（底层为 `SharedPreferences("ai_plugin_prefs")`）→ `DeepSeekClient`、`CloudTtsClient`
3. `KeywordExtractor`（依赖 `ChatRepository` 与 `BookChunkDao`）
4. `DictionaryService`（读取 `assets/dictionaries/` 下的 `moedict.jsonl` 与 `ecdict.jsonl`）

> 注意：`BackupManager.importBackup()` 完成后会调用 `restartApp()` 杀进程重启，借此一次性重置 `Injector`、`AppDatabase` 与所有 ViewModel 内存态。

## 4. 后台服务与任务

- [TtsPlaybackService.kt](file:///D:/EBookReader/ebook-reader/app/src/main/java/com/ebookreader/ui/reader/TtsPlaybackService.kt)：前台朗读服务，熄屏/后台保活与通知栏控制。
- [DecomposeService.kt](file:///D:/EBookReader/ebook-reader/app/src/main/java/com/ebookreader/ui/decompose/DecomposeService.kt)：AI 拆书前台服务，支持批次落盘、断点续拆与单章重试。
- [KeywordAutoGenerator.kt](file:///D:/EBookReader/ebook-reader/app/src/main/java/com/ebookreader/background/KeywordAutoGenerator.kt)：导入后异步提取书籍关键词。

## 5. 资产与外部依赖说明

| 路径 | 是否入库 | 用途 |
|---|---|---|
| `app/src/main/assets/ml/bge-small-zh.onnx` & `vocab.txt` | 已入库（亦提供 `tools/download_embedding_model.ps1`） | 端侧语义向量检索（缺失时自动回退 BM25） |
| `app/src/main/assets/ml/jieba_*`, `thuocl.txt`, `*_stopwords.txt` | 已入库 | 中文分词、新词发现与词云关键词提取 |
| `app/src/main/assets/official_sources.json`, `xiu2_shuyuan.json` | 已入库 | 联网推荐书源配置 |
| `app/src/main/assets/dictionaries/{ecdict,moedict}.jsonl` | **已忽略（约 49MB）** | 离线词典数据；详见 `docs/dev-setup.md` |

## 6. 巨石文件清单与渐进重构边界

以下文件超过 1,000 行，属于高风险热点，遵循**绞杀者模式（只抽不堆、先补单测再搬移、重构与新需求分提交）**：

1. `ui/reader/ReaderViewModel.kt`（3,200+ 行）→ 建议按 `ReaderTtsController`、`ReaderAnnotationController`、`ReaderPaginationCache`、`ReaderSearchController`、`ReadingSessionTracker` 逐步拆出。
2. `ui/settings/SettingsScreen.kt`（1,670+ 行）→ 按设置面板分组拆成独立 Section Composable。
3. `ui/reader/ReaderScreen.kt`（1,610+ 行）→ 按顶底栏、弹窗面板、选词浮层、TTS 胶囊拆分。
4. `data/importer/BookImporter.kt`（1,440+ 行）→ 逐步拆出纯 JVM 可测的 `TxtCleaner`、`ChapterDetector`、`EpubRepairer`、`DocxDocExtractor`。
5. `data/repository/ChatRepositoryImpl.kt`（1,200+ 行）→ 拆出 `BookChunker` 与 `HybridRetriever`。
6. `ui/chat/ChatViewModel.kt`（1,060+ 行）→ 拆出流式响应状态机与参考书检索编排。
