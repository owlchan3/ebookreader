# 应用全局入口、导航路由、主题视觉、帮助与开源许可

本文档说明 EBookReader 的应用启动壳、11 个页面的路由拓扑与插件守卫、全局视觉配色、通用滚动条组件，以及内置的「使用帮助」与「开源许可」页面。

> 核心源码：[EBookReaderApp.kt](../../app/src/main/java/com/ebookreader/EBookReaderApp.kt)、[MainActivity.kt](../../app/src/main/java/com/ebookreader/MainActivity.kt)、[AppNavGraph.kt](../../app/src/main/java/com/ebookreader/ui/navigation/AppNavGraph.kt)、[NavRoutes.kt](../../app/src/main/java/com/ebookreader/ui/navigation/NavRoutes.kt)、[DesignTokens.kt](../../app/src/main/java/com/ebookreader/ui/theme/DesignTokens.kt)、[Theme.kt](../../app/src/main/java/com/ebookreader/ui/theme/Theme.kt)、[ArcaneIcons.kt](../../app/src/main/java/com/ebookreader/ui/common/ArcaneIcons.kt)、[AnimatedArcaneIcons.kt](../../app/src/main/java/com/ebookreader/ui/common/AnimatedArcaneIcons.kt)、[EditorialComponents.kt](../../app/src/main/java/com/ebookreader/ui/common/EditorialComponents.kt)、[PaperTexture.kt](../../app/src/main/java/com/ebookreader/ui/common/PaperTexture.kt)、[AppModalComponents.kt](../../app/src/main/java/com/ebookreader/ui/common/AppModalComponents.kt)、[LiquidMotionComponents.kt](../../app/src/main/java/com/ebookreader/ui/common/LiquidMotionComponents.kt)、[BookCover.kt](../../app/src/main/java/com/ebookreader/ui/common/BookCover.kt)、[CoreComponentsPreview.kt](../../app/src/main/java/com/ebookreader/ui/theme/CoreComponentsPreview.kt)、[HelpScreen.kt](../../app/src/main/java/com/ebookreader/ui/help/HelpScreen.kt)、[LicensesScreen.kt](../../app/src/main/java/com/ebookreader/ui/licenses/LicensesScreen.kt)、[VerticalScrollbar.kt](../../app/src/main/java/com/ebookreader/ui/common/VerticalScrollbar.kt)。

---

## 一、应用启动与全局入口

### 1. `EBookReaderApp`（Application）
- 启动时依次初始化日志（`Timber.plant(Timber.DebugTree())`）与依赖装配容器 `Injector.init(this)`；
- 实现 Coil `ImageLoaderFactory`，内置 OkHttp 拦截器：凡请求 `*.pximg.net`（Pixiv 封面图服务器）自动附加 `Referer: https://www.pixiv.net/`，防止封面加载报 403。

### 2. `MainActivity`（单 Activity 架构，`launchMode = "singleTop"`）
- **沉浸状态栏与消除双层留白**：`enableEdgeToEdge()` 开启边到边布局；外层 `MainScreen` `Scaffold` 对 `AppNavGraph` 同时应用 `Modifier.padding(padding).consumeWindowInsets(padding)`，子页面统一使用 `50.dp` 紧凑型杂志刊头 `EditorialTopBar`（书籍详情页采用悬浮叠加顶栏），避免双层状态栏 Inset 叠加造成顶部空带。
- 统一在 `onCreate()` 与 `onNewIntent()` 消费两类外部 Intent：
  1. **拆书通知回跳**：读取 `decompose_book_id` / `decompose_book_type` 存入 `pendingDecompose`，`MainScreen` 启动时直接导航至 `DecomposeScreen`；
  2. **系统「打开方式」导入**：捕获 `Intent.ACTION_VIEW` 的文件 `Uri` 推入 `MainActivity.importRequests: MutableStateFlow<Uri?>`，由 `BookshelfScreen` 消费触发批量导入流程。
- **复古馆藏底部导航栏（`EditorialBottomBar`）**：监听 `ai_plugin_prefs` 的 `recommend_enabled` 变化；仅在顶层 Tab 页显示底栏，去除 M3 默认圆角药丸选中背景，改用古铜细顶边线 + 顶部实心小菱形旋入缩放指示标 + `AnimatedArcaneNavIcon`（`PathMeasure` `440ms` 一笔绘成动效与古铜微光笔锋，`Offscreen` 离屏合成防止未选中交叉发亮）。默认 3 项（书库 / 书架 / 设置），开启推荐插件后头部动态插入「推荐」第 1 项。

---

## 二、全应用 15 条导航路由与转场（`AppNavGraph`）

| 路由 | 页面 | 参数 | 访问守卫 / 转场备注 |
|---|---|---|---|
| `bookshelf` | `BookshelfScreen`（默认首页） | 无 | 底栏 Tab「书库」；根 Tab 间柔和淡入淡出（`180/140ms`） |
| `tags` | `TagManagementScreen` | 无 | 底栏 Tab「书架」（命名书架管理） |
| `settings` | `SettingsScreen` | 无 | 底栏 Tab「设置」 |
| `recommend` | `RecommendScreen` | 无 | 开启推荐插件时出现在底栏首位 |
| `settings/ai` | `SettingsAiScreen` | 无 | 共享父级 `SettingsViewModel`；水平推拉（`240ms`） |
| `settings/tts` | `SettingsTtsScreen` | 无 | 共享父级 `SettingsViewModel`；水平推拉（`240ms`） |
| `settings/recommend` | `SettingsRecommendScreen` | 无 | 共享父级 `SettingsViewModel`；水平推拉（`240ms`） |
| `settings/storage` | `SettingsStorageScreen` | 无 | 共享父级 `SettingsViewModel`；水平推拉（`240ms`） |
| `book_detail/{bookId}` | `BookDetailScreen` | `bookId: Long` | 抽书展开感（淡入 + `0.94→1` 缩放 + 微上滑 `260ms`） |
| `reader/{bookId}` | `ReaderScreen` | `bookId: Long` | 翻页入场（右推 `1/5` 宽 + `0.96→1` 缩放 + 淡入 `280ms`） |
| `chat/{bookId}` | `ChatScreen` | `bookId: Long` | **守卫**：`apiKeyManager.isEnabled() == false` 时自动 `popBackStack()` |
| `decompose/{bookId}/{bookType}` | `DecomposeScreen`（界面名「AI 分析」） | `bookId: Long`, `bookType: String` | **守卫**：`apiKeyManager.isEnabled() == false` 时自动 `popBackStack()` |
| `stats` | `StatsScreen` | 无 | 从「设置 → 数据与归档 → 阅读统计」进入 |
| `licenses` | `LicensesScreen` | 无 | 从「设置 → 关于 → 开源许可」进入 |
| `help` | `HelpScreen` | 无 | 从「设置 → 关于 → 使用帮助」进入 |

---

## 三、全局视觉主题、纸感材质与动效体系

- **设计令牌（`DesignTokens.kt` & `Theme.kt`）**：业务组件统一通过 `EBookTheme.colors` / `EBookTheme.radius` / `EBookTheme.spacing` / `EBookTheme.typography` 访问：
  - **1999 馆藏配色（`LightColorTokens` / `DarkColorTokens`）**：浅色圣洛夫羊皮暖纸 `#F6F0E4` + 古铜鎏金强调 `#7A5833`；深色英伦黑胡桃暗夜 `#151412` + 香槟古铜 `#D2B282`；三级对比度文本与 6 套莫兰迪/宣纸无封面书封色板。
  - **圆角与留白**：书封 `5.dp`、卡片 `10.dp`、浮层 `14.dp`、抽屉 `18.dp`；留白收敛为 `4 / 8 / 12 / 16 / 24 / 32.dp`。
  - **字体与刊头（`EditorialTopBar`）**：衬线体主标题 + 细竖线 `|` + 花体英文副标，统计与进度数字启用 `tnum` 等宽特性；`ArcaneDivider` 为两侧渐隐古铜细线夹空心菱形 ◇。
- **程序化细棉纸肌理（`PaperTexture.kt`）**：原生 `1:1`（`192×192`）三角分布哑光纸齿 + 柔和起伏；主界面叠加极淡横向压纹（Laid Paper，`alpha ≤ 9`），阅读内页仅叠加无压纹细纸齿（`alpha ≤ 5`，无 `pointerInput`）。
- **统一浮层组件（`AppModalComponents.kt`）**：封装 `AppBottomSheet`（支持 `lockGestures = true` 保护内部滚动条）、`AppConfirmDialog`、`AppDropdownMenu` / `AppDropdownMenuItem`，替换全应用生硬原生弹窗与下拉菜单。
- **特色交互动效（`LiquidMotionComponents.kt` / `AnimatedArcaneIcons.kt`）**：
  - `AnimatedArcaneNavIcon`：`PathMeasure` 一笔绘成 + `Offscreen` 离屏防重叠加亮；
  - `LiquidFillChip`：双层波纹液面上升/下降（用于书库命名书架与书籍详情标签）；
  - `LiquidDropletSegmentedPill`：`820ms` 倾倒 + 9 颗错峰拉长液滴飞流切换（配合 `320ms Crossfade`）；
  - `AnimatedFlowItem`：`FlowRow` 2D FLIP 平滑飞移，书籍详情标签实现「先归位 → `220ms` 后再播放液面升降」；
  - 书封按压微沉回弹（`0.965f`）、书库切换重叠项 `animateItem` 位移 + 非重叠新书方向错峰滑入 + 双重 `scrollToItem(0)` 确保稳回顶部、详情头图 `0.4x` 视差与平滑折叠顶栏、TTS 胶囊伸缩形变与声波呼吸脉动。
- `EBookReaderTheme` 默认跟随系统深浅色（`isSystemInDarkTheme()`）；`CoreComponentsPreview.kt` 提供 `@LightDarkPreview` 双模式预览画板。

---

## 四、通用组件与内置说明页

1. **像素级自定义滚动条（`VerticalScrollbar.kt`）**：
   - 提供 `computeScrollFraction()` 与 `fractionToScrollPosition()` 两个纯计算函数和 `VerticalScrollbar` 组件（轨道 `16.dp`、滑块 `6×40.dp`、拖动时本地状态零延迟跟手）；
   - 被书库网格、阅读器目录抽屉、批注/划线弹窗与拆书结果页（及拆书目录弹窗）共同复用。
2. **使用帮助页（`HelpScreen.kt`）**：
   - 纯本地数据驱动列表，共 **10 个分类 / 26 条帮助**：书架与书籍(3)、阅读器(7)、语音朗读(3)、AI 智能助手(6)、AI 拆书(1)、智能推荐(3)、标签管理(1)、章节识别(1)、数据与统计(3)、开源许可(1)。
3. **开源许可页（`LicensesScreen.kt`）**：
   - 纯文本 `SelectionContainer`（支持长按复制），完整列举 **6 大类开源依赖与内置数据资源**（Readium 8 组件、AndroidX/Jetpack 6 项、Compose UI 8 项、Kotlin 生态 4 项、第三方库 12 项、内置模型与词典/分词资源 6 项）及 **4 份完整协议正文**（Apache 2.0、MIT、BSD 3-Clause、GPL-2.0 with Classpath Exception）。
