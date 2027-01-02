# 踩坑与回归经验库（Lessons Learned）

本文件持续记录 EBookReader 在开发与真机测试中踩过的真实坑点、根因分析以及对应的**预防规则与自动化回归测试**。
AI 在设计新功能、写单元测试或做代码审查前，应优先对照本清单，避免在不同模块重复犯同类错误。

---

## 一、两条通用防踩坑总则（从真实反馈提炼）

### 总则 1：凡改动共享持久化资源，必做「跨功能交互矩阵」+「多步串联单测」
> **教训来源**：新增「选词新建标题」直接修改 `.epub`，而旧版「合并章节」却从源 `.txt` 全量重建 `.epub`——单独测两个功能都通过，一组合使用「合并章节」就把「新建章节」全抹掉了。

- **强制动作**：每当新增或修改任何会写 `.epub`、Room 表或 `SharedPreferences` 的功能时，**必须先列出所有同样读写该资源的其他功能**（例如针对 `.epub`：`新建标题` ↔ `合并章节` ↔ `刷新章节` ↔ `繁简转换 .t2s2/.s2t2` ↔ `页数缓存` ↔ `RAG 分块`），逐一核对是否会互相覆盖，并至少写一条**多步顺序组合单测**（如 `splitThenMergeAnotherChapter_preservesManuallySplitChapter`）。

### 总则 2：拦截边界场景前，先反问「用户是不是想做合理的相邻操作？」
> **教训来源**：用户在本章开头选中「第一章 xxxxx」点「新建标题」，其实想**扩充/重命名当前章节标题**；程序却因为“前面没正文”机械报错「选中文字已在本章开头，无需拆分」。

- **强制动作**：在给边界条件写 `throw IllegalArgumentException(...)` 之前，先站在真实读者视角问一句：**“用户为什么会在这里点这个按钮？能不能把报错转化成顺滑的预期行为？”**（如章首点「新建标题」→ 自动改为更新当前章节标题）。

---

## 二、历史真实故障与对应回归测试台账

| # | 真实故障 / 真机反馈 | 根因 | 预防规则 | 回归测试 / 门禁 |
|---|---|---|---|---|
| 1 | Android 8–14 导入 MOBI 闪退（`NoSuchMethodError`） | `MobiBytes.asciiAt` 调用了 API 35 专有 `ByteBuffer.get(offset, dst)` | 所有新功能合并前必须在本地与 CI 跑 `:app:lintDebug`（`NewApi` 检查） | Android Lint `NewApi` + `MobiParserTest` |
| 2 | `.docx/.doc/.azw/.azw3` 系统「打开方式」静默失效 | `AndroidManifest.xml` 中 `pathPattern` 缺少 `android:host="*"` | 改 Manifest 后必跑 `:app:lintDebug`（`AppLinkUrlError`） | Android Lint `AppLinkUrlError` |
| 3 | `ChatRepositoryImpl.kt` 被工具误判为二进制无法读取 | 源码字符常量中直接写入了原始 `0x00` 字节 | 控制字符一律写 `\u0000` Unicode 转义 | `AGENTS.md` 红线 #7 |
| 4 | 重排结果整体错位 1 位、丢弃第 0 段 | `rerankChunks` 给模型 0-based 编号，解析却按 1-based 减 1 | LLM 编号协议提取纯函数单测验证 | `DeepSeekClientRerankTest` |
| 5 | 重复词消歧在真机失效 & 中文目录 EPUB 拆章不跳页 | Readium 选区 `Locator` 不填 `progression`；`Url(...)` 拒收未编码中文路径 | 消费 Readium API 必须核对 `readium-kit/` 实际实现；非 ASCII 路径用 `Url.fromDecodedPath` | `EpubChapterSplitterTest`（中文目录用例） |
| 6 | 跨 `<p>` / `<br/>` 选词拆章报「未定位到文字」 | WebView 跨块选区会插入 `\n`，而纯文本拼接无空格 | 选区文本匹配保留「精确 → 空白折叠 → 无空白紧凑」三级回退 | `EpubChapterSplitterTest`（跨行用例） |
| 7 | 合并章节导致之前手动新建的章节消失 | 旧版合并章节走 `reconvertTxt` 从 `.txt` 全量重建覆盖了 `.epub` | 同资源操作统一就地原子修改（`EpubChapterSplitter.mergeChapterWithPrevious`）+ 写多步串联单测 | `EpubChapterSplitterTest.splitThenMergeAnotherChapter_preservesManuallySplitChapter` |
| 8 | 试图在章首扩充标题（`第一章` → `第一章 xxx`）被报错拦截 | 未区分“章中拆分”与“章首重命名标题”的用户意图 | 章首无前置正文时自动走 `renamedOnly` 更新当前章节标题 | `EpubChapterSplitterTest.splitChapterAtSelection_atChapterStart_renamesCurrentChapterTitleInsteadOfSplitting` |
| 9 | 全部页面顶部出现双层状态栏大留白 | 外层 `MainScreen` `Scaffold` 已消费 padding，子页面 `Scaffold` 默认又叠加状态栏 Inset | 外层对 `AppNavGraph` 加 `.consumeWindowInsets(padding)`，子页面统一设 `contentWindowInsets = WindowInsets(0, 0, 0, 0)` 并使用 `50.dp` `EditorialTopBar` | 真机核验各页面顶部贴合度 |
| 10 | 书库切换书架时偶发不回顶部，且无重叠书籍时缺乏切换动效 | `scrollToItem(0)` 在异步 Room 返回新 `books` 前执行，随后 Compose key 锚定将共享书籍拉回原视口；`animateItem` 仅作用于重叠项 | 切换瞬间与新 `books` 返回后双重执行 `scrollToItem(0)`；重叠书保留 `animateItem` 位移，非重叠新书按切换方向叠加错峰滑入+淡入+微缩 | 真机核验「全部 ↔ 命名书架」及有/无重叠书组合 |
| 11 | 自绘多线段底栏图标未选中时线条交叉处明显发亮 | 半透明 `textTertiary` 多笔 `drawPath` 直接画到同一 Canvas 触发 PorterDuff SrcOver 透明度叠加 | 对 `Canvas` 使用 `CompositingStrategy.Offscreen` 离屏合成层，内部全用不透明色绘制后再统一施加外部 `alpha` | 真机核验底栏未选中态均匀度 |
| 12 | 高 DPI 屏幕程序化纸张纹理显得粗粝发灰、像划痕或污斑 | `1.75x` 放大平铺导致起块，且随机 `drawLine` 纤维与 `drawCircle` 斑点视觉人工感过重 | 使用原生 `1:1`（`192×192`）三角分布哑光纸齿 + 柔和周期起伏；主界面仅叠极淡横向压纹（`alpha ≤ 9`），阅读页无压纹（`alpha ≤ 5` 且不挂 `pointerInput`） | 真机核验浅/深色与阅读内页 |
| 13 | `FlowRow` 内标签点击重排瞬间跳位，打断液面升降动画 | `FlowRow` 默认无项位移过渡，选中态变化立即重排导致原位液面动画被视觉截断 | 封装 `AnimatedFlowItem`（基于 `positionInParent()` 的 2D FLIP 飞移，`280ms`）+ `LiquidFillChip(fillDelayMillis = 220L)` 实现「先飞移归位 → 再液面升降」（边界未动则零延迟） | 真机核验书籍详情标签增删 |
| 14 | 底部抽屉内拖动 `VerticalScrollbar` 时误触发下滑关闭抽屉 | `ModalBottomSheet` 的下滑关闭手势与内部可拖动滚动条竞争 | 封装 `AppBottomSheet(lockGestures = true)`：锁定 `sheetGesturesEnabled = false` / `shouldDismissOnBackPress = false`，并在刊头显式提供关闭按钮 | 核验阅读器书签/批注及 AI 分析目录抽屉 |
| 15 | `EntityMappersTest` 在 JVM 单测抛 `RuntimeException`（`org.json.JSONArray` 未 mock） | `EntityMappers` 直接调用了 Android stub 里的 `org.json.JSONArray` | 纯数据映射与编解码优先使用纯 Kotlin 实现（无 Android/org.json 依赖），保障 JVM 单测秒级直跑 | `EntityMappersTest` + `PromptPresetRepositoryTest` |
| 16 | 同分支多次迭代改表易触发真机覆盖安装 Room 校验崩溃 | 真机已安装过版本号 `N` 的测试包时，原地修改 `MIGRATION_{N-1}_{N}` 或表结构会导致 schema hash 不匹配 | 只要版本号 `N` 已产出过真机包，后续任何表结构变化必须递增至 `N+1`、保留旧迁移不动并导出新 `<N+1>.json` | `app/schemas/.../23.json`、`24.json`、`25.json` 逐行核对 + `RoomMigration24To25SchemaTest` |
| 17 | 全应用 `VerticalScrollbar` 拖动时瞬间跳底或不等高列表滑块乱跳 | `.pointerInput(Unit)` 捕获了首帧过期闭包（`travelRange = 0f` 与旧 `onScrollFraction`）；且按首项高度推算总高在不等高卡片列表（如 AI 分析完整报告）中剧烈跳变 | 手势块内用 `rememberUpdatedState` 并实时读取 `boxHeight` 状态；不等高列表统一使用 `computeLazyListScrollFraction` / `scrollLazyListToFraction`（首尾精确锚定 `0`/`1`，`canScroll = canScrollForward \|\| canScrollBackward`），且滑条外层 `Box` 仅包裹列表本身 | `VerticalScrollbarMathTest` + 真机核验书库/阅读器目录/批注/AI 分析 |
| 18 | 思维导图 `Canvas` 平移放大时遮挡顶部按钮栏，且高 DPI 真机缩放上限仍显字小 | Jetpack Compose `Canvas` 默认不裁剪越界绘制；且逻辑单位直接当 `px` 绘制未乘 `LocalDensity.current.density`，3x DPI 手机上 `2.5x` 仅约 `10sp` | 任何可平移/缩放 `Canvas` 及其容器必须加 `.clipToBounds()`；逻辑坐标按 `density` 映射为真实 `dp/sp` 尺寸（`12%–500%`），放大/缩小按钮以视口中心为锚点 | `MindmapLayoutEngineTest` + 真机核验双指缩放、双击放大与顶部边界裁剪 |
| 19 | 书籍详情页推荐偶发卡顿数秒 | `TagDao.getTagsForBookSync` 在 `getAllTagsSync().filter` 内逐条查库，调用方又按书循环触发 $O(B \times T)$ 数千次 SQL 查询 | 严禁在循环或 `filter` lambda 内调用 DAO 查询；单书查询改为单条 SQL `IN`/`JOIN`，跨书批量场景统一复用 `getAllBookTags()` | `TagDao.getTagsForBookSync` SQL 改造 + `BookDetailViewModel` 批量复用 |
| 20 | 长篇千章 EPUB 打开首屏卡顿 1.5–4s，且首次开书与后台统计并发竞态 | `ReflowableWebRenditionFactory.createRenditionState` 在主线程同步调用 `positionsByReadingOrder()` 分配数万 `Locator`，且 `beyondViewportPageCount = 3` 瞬间实例化 7 个 WebView；另 `positionNumbers` 项为 `0` 会触发 `Position(0)!!` 空指针 | `createRenditionState` 支持传入 `positionCounts`（逐项 `coerceAtLeast(1)`，缺省时切至 `Dispatchers.Default`），`beyondViewportPageCount` 降为 `1`，`WebViewServer` 改为哈希索引并同步登记 `docs/readium-patches.md` 模块 F | `:app:testDebugUnitTest` + `:app:assembleRelease` + 真机双模式翻页核验 |
| 21 | 阅读器退出进度改为异步后，返回详情页存在读取旧页码的微竞态 | `ReaderViewModel.saveProgress()` 去除主线程 `runBlocking` 后改为异步 IO 落库，而 `BookDetailViewModel.reloadBook()` 为一次性 `getBookById()` 查询 | 异步落库改用进程级 `Injector.ioScope()` 串行排队 `pendingSaveJob` 并暴露 `awaitPendingSave()`，供详情页 `reloadBook()` 协程挂起等待（零主线程阻塞 + 零竞态） | 真机核验阅读翻页后立即返回详情页进度实时刷新 |
| 22 | 诗集等「一章一页」短章打开卡白屏 1.5–2s，且连续滑动经常无法翻页 | `ReflowableResource` 无条件死等 `maxScrollX > 0` 满 2000ms（单页章恒为 0）；`RenditionScrollState` / `ReflowablePagingLayoutInfo` 在相邻章 `scrollController == null` 时直接吞掉滑动 delta 并返回空吸附点 | 仅在目标进度非章首（`> 0.001` 或锚点）时短轮询（上限 600ms），章首与单页章 0ms 撤罩；`scrollController == null` 时放行交由外层 `Pager` 翻章并按 `0` 兜底吸附偏移，保持 `beyondViewportPageCount = 2` | `docs/readium-patches.md` 模块 G + 真机诗集连滑核验 |
| 23 | 晋江源推荐简介渲染成整段 `{"novelid":...}` 原始 JSON | `official_sources.json` 晋江 `descRule` 为 `""`，而 `Xiu2BookSourceClient.resolveJsonPath()` 在空规则下直接返回整个 `JSONObject` 并 `.toString()` | JSON 规则引擎空路径一律返回 `null`，标量提取拒绝 `JSONObject`/`JSONArray` 并经 `sanitizeDescription` 拦截原始 JSON 文本 | `Xiu2BookSourceSanitizerTest` |
| 24 | 智能推荐刷新被国内不可达书源拖死 15–20 秒 | `BookRecommendClient` / `Xiu2BookSourceClient` / `PixivClient` / `WebNovelClient` 使用同步阻塞 `call.execute()`（超时 12–20s），`withTimeoutOrNull` 无法中断底层 Socket 导致 `coroutineScope` 死等 | 推荐联网统一走可取消异步 `CancellableHttp`（`call.enqueue` + `invokeOnCancellation { call.cancel() }` + 2.4s 硬超时）并接入全源 `SourceCircuitBreaker`（连续失败 2 次冷却 30 分钟） | `BookRecommendClientParserTest.circuitBreaker_coolsDownAfterConsecutiveFailuresAndRecoversOnClear` |
| 25 | 智能推荐首屏卡顿 3–6 秒且连续刷新反复推同一本书 | `RecommendViewModel` 对全库循环调用 `keywordExtractor.extractTitleKeywords()` 触发 35 万词 jieba 冷加载；同步在主路径跑 ONNX 编码；本地书未记曝光、MMR 探索槽只按来源排序把刚曝光低分书捞回 | 推荐轻量元信息切词用零词典 `extractLightweightMetaTokens`；向量只读磁盘缓存、缺失放后台补算；本地与联网统一记录曝光历史并按 S 型曲线 24–72h 逐渐恢复，探索槽先按健康分数阈值过滤 | `RecommendationScorerTest` + `RecommendationRankerTest.rerankWithMmr_fillsLarge20To30BatchAndRotatesAfterExposurePenalty` |
| 26 | 词云 MMR 去重失效且腰部题材词权重全挤在 0.05 | `KeywordExtractor.mmr` 用原始数千量级 TF-IDF 减去固定 `0.6` 形同虚设；线性 TF + `s / max` 导致单一主角名霸榜 | `KeywordScoring` 改为亚线性 TF（`f^0.65`）× 全书分块分布度 × 比例缩放 MMR `score × (1 - λ × maxSim)` + 幂次平滑映射到 `[0.15, 1.0]` | `KeywordScoringTest` |
| 27 | 修改阅读页转场后，进出阅读页依然有明显的横向滑出感 | 仅修改了 `Screen.Reader` 的转场，但来源页 `Bookshelf`（`rootTabExit/Enter`）和 `BookDetail` 仍继承了 `NavHost` 默认的 `slideOutHorizontally` / `slideInHorizontally` | 凡需定制单页独立动效，必须同步检查并覆盖所有来源页指向该目标路由的 `exitTransition` 与 `popEnterTransition` | 真机核验书架/详情页 ↔ 阅读页进出无多余滑移 |
| 28 | 阅读页上方叠加手势覆层后长按选词彻底失效 | Jetpack Compose 命中测试下，兄弟 `Box` 挂 `.pointerInput` 会直接截断下层兄弟的事件分发（`PointerEventPass.Initial` 仅在父子节点间共享），导致底层 `RelaxedWebView` 收不到任何 `MotionEvent` | 凡需与 `WebView`/`AndroidView` 共存手势监听，必须将 `pointerInput` 挂在**包裹目标组件的父容器**上且 `DOWN` 不消费；手势闭包内读取的动态参数一律用 `rememberUpdatedState` | 真机核验阅读页长按选词与手柄拖拽 |
| 29 | 对 `ReflowableWebRendition` 外套 Compose `GraphicsLayer.record` 导致上下留白区变黑 | Android HWUI 下硬件加速 `WebView`（`LAYER_TYPE_HARDWARE` / `WebViewFunctor`）嵌套在额外 Compose 硬件 `GraphicsLayer` 重合成时，易将非 WebView 的 `70.dp` 边距区裁黑且离屏抓帧不稳定 | 严禁对包含硬件 `WebView` 的 `ReflowableWebRendition` 常驻包裹 Compose `GraphicsLayer.record`；拟真卷页等全屏离屏方案在 WebView 架构下性价比与稳定性低，不强行叠层 | 保持 `ReflowableWebRendition` 原始渲染树纯净 |
| 30 | 开关书封面放大动效中途像「卡住停在半路」，或出现亮白闪屏与突脸感 | 动画走到中途触发 `ReaderScreen` 挂载 5 个 WebView 抢占主线程 150ms+；为遮挡卡顿引入 100% 亮纸幕或 `~5x` 铺满全屏又引发白闪与突脸 | 开关书坚持**轻量化单段曲线**（`1.0x ↔ 1.60x` 温和等比缩放 + 固定布局尺寸纯 GPU `graphicsLayer` 零重排 + `0 ↔ 8dp` `Unbounded` 柔焦 + 详情/阅读页温和交叉淡化）；在 `phase == OPENING` 期间延后挂载重型 `ReflowableWebRendition`（后台 IO 并行加载），动画落地后再挂载正文；详情页与转场覆层共用同一 Coil 解码尺寸（`540×760` + `crossfade=0`）防闪白 | 真机核验详情页开/合书全过程无白闪、无突脸、无半路停顿 |

## AI 分析与阅读器联动回归（2027-01-02）

### 从分析跳回原阅读处后，点按失效、滑动跨章

**复现**　在长章中间页退出，打开分析，跳到相隔至少五章的目录项，点「返回原阅读处」。返回后第一次点按无反应，滑动会跳到下一章开头，伴随卡顿。只从书架打开书再翻页容易漏掉这个问题。

**为什么上一次只改点击仍会复现**　章内翻页由 WebView 处理，外层 Pager 负责换章。当当前章的控制器缺失时，点击会等待后放弃，滑动却把全部位移交给外层。旧视图延迟释放可能清掉新控制器，定位接口和文档尺寸的通知顺序也可能让待处理的定位一直等到超时。这两处时序风险都要覆盖。第 22 条中的滑动兜底仅适用于相邻章尚未准备好、已经进入跨章吸附的情形。

- **保留原位置**。从分析进入时直接打开目标章，先保存进书前的定位信息，避免先加载原章和邻章、再马上销毁。不要用跳转后的当前位置覆盖返回点。
- **校验异步回调的归属**。释放前核对 WebView 实例，等待布局或查询锚点后再核对控制器和定位请求。即使两次跳转目标相同，旧请求也不能取消新请求。
- **点按和滑动共用就绪条件**。当前章没落位时，滚动范围为零不能证明已经到章末。章内已经消耗完滑动距离时，不再逐帧调整邻章。单页诗集仍需能正常连续翻章。

**验证**　用 `PageTapGuardTest` 和 `ReturnNavigationTest` 检查短章、末页动画、旧回调、同位置重复跳转和章节重建。真机上分别测试同章锚点、相邻章、远距离跳章，返回后核对首行文字，再分别点击与滑动，确认各前进一页。补测真实章末、单页诗集、滚动模式、长按选词和字号重排。单测无法验证 WebView 实际绘制与卡顿，详见 [Readium 补丁台账](./readium-patches.md)。

### 全书分析的速度、进度与断点

- **先核对原文覆盖**。EPUB 的目录和正文文件可能分离。按阅读顺序提取正文，用目录补标题，核对无标题正文、同名章节和超长章节分片。
- **并发与内容质量分开验证**。仅把独立章节批次并行处理，遇到限流退避，按原文顺序汇总。对照测试固定书籍、模型、分析档位和输入范围，同时记录耗时、重试次数、缺章与引文命中情况。并发上限不能直接换算成提速倍数。
- **进度以完成的工作为准**。页面和通知观察同一任务，通知启动被系统拒绝时保留进程内任务。验证前后台切换、通知权限被拒和点击通知返回分析页。
- **断点绑定内容和参数**。章节内容或分析参数变化时重新计算。更新报告时避免用 Room 的 `REPLACE` 触发子表级联删除。用 `AnalysisIntegrityTest`、`AnalysisConcurrencyTest` 和 `EpubSpineChapterExtractorTest` 回归。
