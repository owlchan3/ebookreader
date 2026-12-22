# 应用全局入口、导航路由、主题视觉、帮助与开源许可

本文档说明 EBookReader 的应用启动壳、11 个页面的路由拓扑与插件守卫、全局视觉配色、通用滚动条组件，以及内置的「使用帮助」与「开源许可」页面。

> 核心源码：[EBookReaderApp.kt](../../app/src/main/java/com/ebookreader/EBookReaderApp.kt)、[MainActivity.kt](../../app/src/main/java/com/ebookreader/MainActivity.kt)、[AppNavGraph.kt](../../app/src/main/java/com/ebookreader/ui/navigation/AppNavGraph.kt)、[NavRoutes.kt](../../app/src/main/java/com/ebookreader/ui/navigation/NavRoutes.kt)、[DesignTokens.kt](../../app/src/main/java/com/ebookreader/ui/theme/DesignTokens.kt)、[Theme.kt](../../app/src/main/java/com/ebookreader/ui/theme/Theme.kt)、[ArcaneIcons.kt](../../app/src/main/java/com/ebookreader/ui/common/ArcaneIcons.kt)、[EditorialComponents.kt](../../app/src/main/java/com/ebookreader/ui/common/EditorialComponents.kt)、[CoreComponentsPreview.kt](../../app/src/main/java/com/ebookreader/ui/theme/CoreComponentsPreview.kt)、[HelpScreen.kt](../../app/src/main/java/com/ebookreader/ui/help/HelpScreen.kt)、[LicensesScreen.kt](../../app/src/main/java/com/ebookreader/ui/licenses/LicensesScreen.kt)、[VerticalScrollbar.kt](../../app/src/main/java/com/ebookreader/ui/common/VerticalScrollbar.kt)。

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
- **复古馆藏底部导航栏（`EditorialBottomBar`）**：监听 `ai_plugin_prefs` 的 `recommend_enabled` 变化；仅在顶层 Tab 页显示底栏，去除 M3 默认圆角药丸选中背景，改用古铜细顶边线 + 顶部实心小菱形指示标 + `ArcaneIcons` 细线几何图标。默认 3 项（书库 / 书架 / 设置），开启推荐插件后头部动态插入「推荐」第 1 项。

---

## 二、全应用 11 条导航路由表（`AppNavGraph`）

| 路由 | 页面 | 参数 | 访问守卫 / 备注 |
|---|---|---|---|
| `bookshelf` | `BookshelfScreen`（默认首页） | 无 | 底栏 Tab「书库」 |
| `tags` | `TagManagementScreen` | 无 | 底栏 Tab「书架」（命名书架管理） |
| `settings` | `SettingsScreen` | 无 | 底栏 Tab「设置」 |
| `recommend` | `RecommendScreen` | 无 | 开启推荐插件时出现在底栏首位 |
| `book_detail/{bookId}` | `BookDetailScreen` | `bookId: Long` | 书库/推荐/相关书籍卡片进入 |
| `reader/{bookId}` | `ReaderScreen` | `bookId: Long` | 书籍详情页或书库直接阅读 |
| `chat/{bookId}` | `ChatScreen` | `bookId: Long` | **守卫**：`apiKeyManager.isEnabled() == false` 时自动 `popBackStack()` |
| `decompose/{bookId}/{bookType}` | `DecomposeScreen` | `bookId: Long`, `bookType: String` | **守卫**：`apiKeyManager.isEnabled() == false` 时自动 `popBackStack()` |
| `stats` | `StatsScreen` | 无 | 从「设置 → 数据管理 → 书籍统计」进入 |
| `licenses` | `LicensesScreen` | 无 | 从「设置 → 关于 → 开源许可」进入 |
| `help` | `HelpScreen` | 无 | 从「设置 → 关于 → 使用帮助」进入 |

---

## 三、全局视觉主题与设计令牌（`DesignTokens.kt` & `Theme.kt`）

- 集中式设计令牌位于 `DesignTokens.kt`，业务组件统一通过 `EBookTheme.colors` / `EBookTheme.radius` / `EBookTheme.spacing` / `EBookTheme.typography` 访问：
  - **色彩语义层（`LightColorTokens` / `DarkColorTokens`）**：三级背景容器（`background`、`surfacePrimary`、`surfaceElevated`）、三级文本对比度（`textPrimary` 90% / `textSecondary` 60% / `textTertiary` 38%）、品牌强调色（浅色 `#5B4636` / 深色 `#B8A88A`）、状态色（`success` / `danger`）、分割线（`divider`）以及特殊标签与布尔检索运算符胶囊色；
  - **圆角规范（`AppRadius`）**：书籍封面真书微圆角 `5.dp`、卡片 `10.dp`、悬浮菜单 `14.dp`、抽屉与气泡 `18.dp`；
  - **留白节奏（`AppSpacing`）**：收敛为 `4 / 8 / 12 / 16 / 24 / 32.dp` 六档梯度；
  - **字体层级（`AppTypography`）**：书名与分区标题启用衬线体（`FontFamily.Serif`），进度百分比与统计数字统一启用等宽数字（`fontFeatureSettings = "tnum"`）。
- `EBookReaderTheme` 默认跟随系统深浅色（`isSystemInDarkTheme()`），同步注入 `LocalAppColors` 与 Material 3 `ColorScheme` / `Typography` / `Shapes`，并调整状态栏底色与图标亮暗；`readTagChipColors()` 自动读取当前 `EBookTheme.colors` 为「已阅」「置顶」特殊标签提供胶囊配色。
- `CoreComponentsPreview.kt` 提供 `@LightDarkPreview` 双模式预览画板，覆盖调色盘总览、书架卡片与布尔检索栏、书籍详情头部、阅读器选词菜单及对话/设置/统计核心组件。

---

## 四、通用组件与内置说明页

1. **像素级自定义滚动条（`VerticalScrollbar.kt`）**：
   - 提供 `computeScrollFraction()` 与 `fractionToScrollPosition()` 两个纯计算函数和 `VerticalScrollbar` 组件（轨道 `16.dp`、滑块 `6×40.dp`、拖动时本地状态零延迟跟手）；
   - 被书库网格、阅读器目录抽屉、批注/划线弹窗与拆书结果页（及拆书目录弹窗）共同复用。
2. **使用帮助页（`HelpScreen.kt`）**：
   - 纯本地数据驱动列表，共 **10 个分类 / 26 条帮助**：书架与书籍(3)、阅读器(7)、语音朗读(3)、AI 智能助手(6)、AI 拆书(1)、智能推荐(3)、标签管理(1)、章节识别(1)、数据与统计(3)、开源许可(1)。
3. **开源许可页（`LicensesScreen.kt`）**：
   - 纯文本 `SelectionContainer`（支持长按复制），完整列举 **6 大类开源依赖与内置数据资源**（Readium 8 组件、AndroidX/Jetpack 6 项、Compose UI 8 项、Kotlin 生态 4 项、第三方库 12 项、内置模型与词典/分词资源 6 项）及 **4 份完整协议正文**（Apache 2.0、MIT、BSD 3-Clause、GPL-2.0 with Classpath Exception）。
