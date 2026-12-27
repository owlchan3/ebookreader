# UI 细节打磨与全链路加载性能优化演进与交接清单

> **文档定位**：沉淀 2026-12-23 全链路 UI 与加载性能审计成果、已完成阶段（Phase 1–5 与真机反馈修复）的基线与设计约束，以及下一步 **Phase 6** 与推荐算法重构的精确源码清单与验收门禁。
> **当前分支**：`feat/ui-motion-and-perf-p1-p2`（基于 `feat/decompose-mindmap-export` · Room v25）
> **关联文档**：[./ui-redesign-plan.md](./ui-redesign-plan.md) · [./chat-ref-and-recommend-plan.md](./chat-ref-and-recommend-plan.md) · [../readium-patches.md](../readium-patches.md) · [../lessons-learned.md](../lessons-learned.md)

---

## 一、已落地成果与不可破坏约定（Phase 1–3）

### 1. Phase 1（Commit `32b9c7f` + `22c76a5`）：抬头排版与切换动效
- **用户拍板约定**：
  - 保留「我的书架 | Archive」等短中文抬头的英文副标，依靠组件级单次测量自动隐藏兜底（**永不出现半截省略号**）；长中文/动态书名/多按钮顶栏与抽屉（共 6 处 `EditorialTopBar` + 10 处 `AppBottomSheet`）已直接删除 `archiveCode`。
  - 中英文统一按文字 `FirstBaseline` 视觉底部对齐（`BilingualHeaderRow` 位于 `ui/common/EditorialComponents.kt`，复用于 `EditorialTopBar`、`AppBottomSheetSurfaceContent`、`ReaderTocDrawerContent`）。
  - 主页底栏 4 个 Tab（推荐 / 书库 / 书架 / 设置）切换采用较慢柔和的方向动效（`420ms` 滑入 `±it/6` + `60ms` 延迟淡入 + `0.985→1f` 微缩放，`360ms` 滑出 `±it/8`），`MainActivity` 底栏显隐已接 `AnimatedVisibility`。
  - 已补齐书库三态顶栏/搜索展开收起、命名书架条、计数栏、空态/网格、详情页「标签↔关键词」「相关↔推荐」（含 `+` 按钮水平收展防胶囊跳位 + 方向滑动 + `SizeTransform`）、拆书视图模式、思维导图节点浮卡、Prompt 中心三段 Tab、AI 对话历史侧边栏、阅读器批注/划线内容区切换，并修复了 TTS 胶囊停止时退场动画失效的 Bug。

### 2. Phase 2（Commit `32b9c7f`）：高 ROI 非 Readium 性能速效包
- **数据库与页面计算**：
  - `TagDao.getTagsForBookSync` 改为单条 SQL；`BookDetailViewModel.buildSingleBookRecommendations()` 复用 `tagRepository.getAllBookTags()`（6,200 次级联 SQL → 2 次）；
  - `BookDetailScreen` 抽离 `FloatingDetailTopBar` 与 `scrollOffsetProvider` lambda 隔离滚动状态读取，模糊头图降采样 `160×220`；
  - `WordCloud.kt` 使用 `remember(sorted, widthPx, heightPx, wordGap, density)` 缓存阿基米德螺线排布；
  - `RecommendViewModel.refresh()` 迁至 `Dispatchers.Default`，单次查询复用 `books` / `allKeywords` / `cooccurrenceIndex`；`StatsScreen.kt` 聚合计算补齐 `remember`。
- **书架与冷启动**：
  - `BookCover.kt` 移除有真实封面时永久滞留底部的 `PaperGeneratedCoverContent` 子组合（改为仅加载中显示轻色块），Coil 接入 `384×540` 精准降采样（详情大图预览 `1080×1520`），`BookSpineHighlightOverlay` 改用 `drawWithCache`；
  - `PaperTexture.kt` 新增 `prewarmAsync()` 并在 `EBookReaderApp.onCreate` 后台预热，渐变改 `drawWithCache`；
  - `Injector.kt` 非首屏单例全面改 `by lazy`，提供全局复用 `sharedOkHttpClient()` 与进程级 `ioScope()`；`EBookReaderApp` 配置 Coil `20%` 内存缓存 + `50MB` 磁盘缓存；
  - `BookshelfViewModel.books` 排序下放 `Dispatchers.Default`；`BookshelfScreen` 网格补齐 `contentType`。
- **阅读器冷启与返回**：
  - `MainActivity` 在首帧空闲（`IdleHandler`）预热 Chromium WebView；
  - `ReaderViewModel.saveProgress()` 去除主线程 `runBlocking(Dispatchers.IO)`，改为串行排队 `pendingSaveJob` 异步落库，并由 `BookDetailViewModel.reloadBook()` 通过 `ReaderViewModel.awaitPendingSave()` 消除返回竞态。

### 3. Phase 3（Commit `22c76a5`）：Readium 开书首屏 5–8x 加速补丁
- 详见 [../readium-patches.md](../readium-patches.md) **模块 F**：
  - `ReflowableWebRenditionFactory.createRenditionState()` 新增 `positionCounts: List<Int>? = null`（逐项 `coerceAtLeast(1)`），未传时在 `Dispatchers.Default` 计算；`ReaderViewModel` 复用缓存或首次每章占位 `1`，彻底消除开书主线程分配数万 `Locator` 及并发竞态；
  - `ReflowableWebRendition.kt` `beyondViewportPageCount` 从 `3` 降为 `1`（同时实例化的 WebView 7 → 3）；
  - `WebViewServer.kt` 懒建 `normalizedEntryIndex` 将资源路径查找从 O(N) 降为 O(1)。
- **当前验证基线**：Phase 1–5、诗集开书/翻页补丁（模块 G）、晋江源简介修复、推荐乱序与 `RefreshCycle` 图标、AI 对话参考书籍方案 B 清理均已落地并通过 `:app:testDebugUnitTest`、`:app:lintDebug`、`:app:assembleRelease`。

### 4. Phase 4 & Phase 5 已落地摘要（2026-12-27）
- **Phase 4（UI 体验收口与复古馆藏视觉统一）**：书库 3 场景空态、6 处危险操作 `AppConfirmDialog`、热区扩大与微触觉、AI 悬浮球 `Animatable` + `spring` 贴边、新建 `AppInputComponents.kt`（`AppTextField` 替换全应用 47 处原生 `OutlinedTextField`、`AppFilterPill`、`PaperSkeletonBox`）、`WordCloud` 古铜梯度与残余 `MaterialTheme.colorScheme` 清理。
- **Phase 5（RAG 去重 + ONNX 缓存 + 离线词典磁盘偏移索引）**：EPUB `Jsoup.parse` 3 遍降 1 遍、开书后台索引延迟 3s + AI 浮层优先唤醒、`EmbeddingModel` 流式缓存到 `cacheDir/ml/` 按路径加载、新增纯 Kotlin `DiskLineDictionaryIndex`（含 `DiskLineDictionaryIndexTest` 与英文词形还原回退）。
- **真机反馈直修**：Readium 模块 G（单页诗集 0ms 撤罩 + 跨章防滑动锁死）、晋江源 JSON 简介清洗（含 `Xiu2BookSourceSanitizerTest`）、推荐乱序与 `ArcaneIcons.RefreshCycle`、AI 对话参考书籍按方案 B 清理收口为单书上下文。

---

## 二、新对话直接开工清单（Phase 4 → Phase 6）

> **分支建议**：可直接基于 `feat/ui-motion-and-perf-p1-p2` 继续，或每阶段独立切分支（如 `feat/ui-polish-p4`、`perf/rag-dict-p5`、`perf/r8-baseline-p6`），单阶段单提交，方便独立回退。

---

### Phase 4｜UI 体验收口与复古馆藏视觉统一（低风险）

#### 1. 高频体验痛点修复
- **书库空态分场景文案**：`ui/bookshelf/BookshelfScreen.kt:604-608`
  - 当前空态写死 `"点击右上角 + 导入你的第一本书"`；改为区分 3 种场景：全库为空（引导点 `+` 导入）、搜索无结果（提示清空关键词或切换标签模式）、当前命名书架为空（提示往该书架归类书籍）。
- **危险操作防误触保护（补 `AppConfirmDialog` 二次确认）**：
  - `ui/reader/ReaderSheets.kt`：删除书签、删除批注、删除划线；
  - `ui/chat/ChatScreen.kt`：删除历史对话；
  - `ui/detail/BookDetailComponents.kt`：移除相关书籍；
  - `ui/settings/PromptPresetScreen.kt`：删除自定义 Preset / 世界书词条。
- **过小触控热区扩大 + 微触觉补齐**：
  - `PromptPresetScreen.kt` 积木排序 `▲`/`▼`（当前热区仅 ~24×18.dp 易误触外层卡片）扩大至 `36.dp` 并加 `HapticFeedbackType.TextHandleMove`；
  - 关联书籍右上角移除按钮、对话参考书移除叉、设置芯片删除叉扩大热区；
  - `SettingsSwitchRow`、`DecomposeScreen` 视图模式切换、`MindmapCanvasView` 节点点击补齐微触觉反馈。
- **AI 悬浮球拖拽贴边弹簧回弹**：
  - `ui/reader/ReaderAiFloatingOverlay.kt:166-205`：迷你胶囊松手后用 `Animatable` / 弹簧动画平滑吸附到屏幕左/右边缘，替代瞬间跳变。

#### 2. 视觉语言彻底收口（扫尾“去 AI 味”）
- **封装统一 `AppTextField`**（放于 `ui/common/AppModalComponents.kt` 或新文件 `ui/common/AppInputComponents.kt`）：纸感 `surfacePrimary` 底色 + `0.8.dp` 细边框 + `10.dp` 圆角 + 古铜焦点态，逐步替换全应用 30+ 处粗硬原生 `OutlinedTextField`。
- **统一筛选与运算符胶囊**：
  - `DecomposeScreen.kt`（视图模式/多报告切换）、`DecomposeSetupPanel.kt`、`PromptPresetScreen.kt` 告别原生粗框 `FilterChip`，统一使用纸感胶囊样式；
  - `BookshelfScreen.kt` 标签搜索栏的 `AND`/`OR`/`NO` `SuggestionChip` 改用 `DesignTokens` 中的 `tokenAndBg`/`tokenOrBg`/`tokenNoBg` 色板与上方 `TokenEditor` 统一。
- **清理残余 `MaterialTheme.colorScheme` 与默认厚阴影 `Card`**：
  - `TagManagementScreen.kt`（`ShelfCard` 改 `0.6.dp` 细边框 + `AppRadius.card`）、`RecommendScreen.kt`、`DecomposeScreen.kt`（`SectionCard` 与 `0.5.dp` 分割线）、`HelpScreen.kt`（分组标题改用 `SettingsGroupHeader` 风格）；
  - `WordCloud.kt:95` 按权重分层施加古铜强调色梯度，区分高频核心词与低频次要词。
- **暖纸轻脉冲骨架占位**：
  - 封装轻量 `PaperSkeletonBox`（柔和透明度脉冲），替换 `RecommendScreen`、`StatsScreen` 与 `BookDetailScreen` 异步区块的裸 `CircularProgressIndicator`。

---

### Phase 5｜RAG 全书解析减负 & 离线词典百倍提速（低~中风险）

#### 1. 消除开书重复 `Jsoup.parse` 全书 3 遍 + 延迟后台向量化
- **源码定位**：
  - `data/repository/ChatRepositoryImpl.kt:849-876, 1041-1060`：`extractEpub()` 执行完 `readSpineTexts()` 后无条件又跑 `extractEpubAllHtml(file)` 重解全书一遍，紧接着 `extractChapters()` 又解第 3 遍 → 改为仅当主路正文为空/过短时才走 `fallback`，并复用已提取正文，3 遍降为 1 遍。
  - `ui/reader/ReaderViewModel.kt:343-352`：开书立刻触发 `ensureIndexed` + `ensureEmbedded`（抢占首屏 CPU/IO 与 SQLite 写锁）→ 改为先 `delay(3000)` 等待首屏与阅读稳定后再在低优先级后台执行（若用户主动点开 AI 对话则立即取消延迟优先执行）。
  - `data/ml/EmbeddingModel.kt:54-77`：改为将 `assets/ml/bge-small-zh.onnx` 一次性释放至内部缓存文件后用文件路径 `env.createSession(modelFile.absolutePath, opts)` 加载（消除 `readBytes()` 24MB JVM `ByteArray` 双份峰值内存），并在 `OrtSession.SessionOptions` 中配置合理 `intraOpNumThreads`（如 `2..4` 核）与 `OptLevel.ALL_OPT`。

#### 2. 离线词典从 ~100MB 全量内存 `HashMap` 升级为磁盘偏移索引（1.5~4s → <5ms）
- **源码定位**：
  - `data/local/MoedictParser.kt:48-65`（`44.7 MB` `moedict.jsonl`）与 `data/local/EcdictParser.kt:46-58`（`5.78 MB` `ecdict.jsonl`）。
  - **现状**：首次查词全量逐行读入 Java `HashMap<String, String>` 永久常驻 ~100MB 堆内存，首次查询阻塞 1.5~4s，且缺少互斥锁防并发重复构建。
  - **方案**：
    1. 将 `assets/dictionaries/moedict.jsonl` 与 `ecdict.jsonl` 首次按需解压/复制到 `filesDir/dictionaries/`（或按文件名+大小校验复用），同时构建紧凑二进制/文本「词条 → `(offset: Long, length: Int)`」偏移索引文件；
    2. 后续每次冷启仅加载轻量偏移索引或二分查找磁盘索引，单次查词通过 `RandomAccessFile.seek(offset)` 只读该行（`<5ms`，常驻堆内存从 ~100MB 降至几乎 `0MB`）；
    3. 补写纯 Kotlin JVM 单测验证中文繁简词条、英文大小写/词形还原查词与索引版本自愈。
  - **注意**：检查 `BackupManager` 无需备份 `filesDir/dictionaries/` 派生索引缓存（可随时从 APK assets 重建）。

---

### Phase 6｜Release R8 压缩优化 + App Baseline Profile（中风险，独立回归）

- **源码定位**：`app/build.gradle.kts:66-71`（当前 `isMinifyEnabled = false`，无 `app/proguard-rules.pro` 与 App 级 `baseline-prof.txt`）。
- **实施方案**：
  1. 在 `app/build.gradle.kts` 的 `release` buildType 开启 `isMinifyEnabled = true`、`isShrinkResources = true`，关联 `proguard-android-optimize.txt` 与新建的 `app/proguard-rules.pro`；
  2. 编写完整保活规则，重点覆盖：
     - `kotlinx.serialization`（`@Serializable` 类与 `Companion`/`serializer()`）；
     - Room `@Entity` / `@Dao` / `AppDatabase` 生成类；
     - `@Parcelize` 类；
     - `org.readium.**`（含反射/WebView `@JavascriptInterface` 桥接方法，**极其关键：不可混淆 JS Bridge**）；
     - `ai.onnxruntime.**`（JNI 原生方法）；
     - `com.github.houbb.opencc4j.**`、`org.apache.poi.**`、`com.shockwave.pdfium.**`、`com.github.barteksc.pdfviewer.**`、`okhttp3.**`；
  3. 引入 `androidx.profileinstaller` 并提供核心冷启/书架/阅读器 `app/src/main/baseline-prof.txt`；
  4. **强制全功能真机烟测门禁**：开书（EPUB/TXT/MOBI/PDF）、左右翻页+上下滚动长按选词、繁简转换、离线词典查词、AI 对话与 RAG 检索、AI 拆书导出、ZIP 备份恢复全部无 `ClassNotFoundException` / `NoSuchMethodError` / JS Bridge 失效方可合并。

---

## 三、新对话推荐开场词（直接复制使用）

> 请先阅读 `docs/plans/ui-and-perf-roadmap.md` 与 `docs/lessons-learned.md`，我们在分支 `feat/ui-motion-and-perf-p1-p2` 上已完成 Phase 1–3。现在请按计划推进 **Phase 4（UI 体验收口与视觉统一）**（或改为 **Phase 5：RAG 解析去重 + ONNX + 离线词典磁盘偏移索引**），完成后跑通 `:app:testDebugUnitTest`、`:app:lintDebug` 和 `:app:assembleRelease`。
