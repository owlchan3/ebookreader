# 应用全局入口、导航路由、主题视觉、帮助与开源许可

本文档说明 EBookReader 的应用启动壳、11 个页面的路由拓扑与插件守卫、全局视觉配色、通用滚动条组件，以及内置的「使用帮助」与「开源许可」页面。

> 核心源码：[EBookReaderApp.kt](../../app/src/main/java/com/ebookreader/EBookReaderApp.kt)、[MainActivity.kt](../../app/src/main/java/com/ebookreader/MainActivity.kt)、[AppNavGraph.kt](../../app/src/main/java/com/ebookreader/ui/navigation/AppNavGraph.kt)、[NavRoutes.kt](../../app/src/main/java/com/ebookreader/ui/navigation/NavRoutes.kt)、[Theme.kt](../../app/src/main/java/com/ebookreader/ui/theme/Theme.kt)、[HelpScreen.kt](../../app/src/main/java/com/ebookreader/ui/help/HelpScreen.kt)、[LicensesScreen.kt](../../app/src/main/java/com/ebookreader/ui/licenses/LicensesScreen.kt)、[VerticalScrollbar.kt](../../app/src/main/java/com/ebookreader/ui/common/VerticalScrollbar.kt)。

---

## 一、应用启动与全局入口

### 1. `EBookReaderApp`（Application）
- 启动时依次初始化日志（`Timber.plant(Timber.DebugTree())`）与依赖装配容器 `Injector.init(this)`；
- 实现 Coil `ImageLoaderFactory`，内置 OkHttp 拦截器：凡请求 `*.pximg.net`（Pixiv 封面图服务器）自动附加 `Referer: https://www.pixiv.net/`，防止封面加载报 403。

### 2. `MainActivity`（单 Activity 架构，`launchMode = "singleTop"`）
- 启用 `enableEdgeToEdge()` 沉浸式边到边布局；
- 统一在 `onCreate()` 与 `onNewIntent()` 消费两类外部 Intent：
  1. **拆书通知回跳**：读取 `decompose_book_id` / `decompose_book_type` 存入 `pendingDecompose`，`MainScreen` 启动时直接导航至 `DecomposeScreen`；
  2. **系统「打开方式」导入**：捕获 `Intent.ACTION_VIEW` 的文件 `Uri` 推入 `MainActivity.importRequests: MutableStateFlow<Uri?>`，由 `BookshelfScreen` 消费触发批量导入流程。
- **动态底部导航栏**：监听 `ai_plugin_prefs` 的 `recommend_enabled` 变化；仅在顶层 Tab 页显示底栏，默认 3 项（书库 / 书架 / 设置），开启推荐插件后头部动态插入「推荐」第 1 项。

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

## 三、全局视觉主题（`Theme.kt`）

- 整体采用**纸质暖棕阅读风格**，`EBookReaderTheme` 默认跟随系统深浅色（`isSystemInDarkTheme()`），并同步调整状态栏底色与图标亮暗：
  - **浅色主题（`LightColors`）**：主色 `#5B4636`、主容器 `#E0D5C7`、背景暖米白 `#FFF8F0`、卡片白 `#FFFFFF`、正文深棕 `#2C1810`；
  - **深色主题（`DarkColors`）**：主色 `#B8A88A`、主容器 `#4A3728`、背景 `#1A1A1A`、卡片 `#2A2A2A`、正文暖灰 `#C8C0B0`。
- 提供 `readTagChipColors()` 辅助函数，统一为「已阅」「置顶」特殊标签生成适配深浅色的胶囊配色（被 `BookshelfScreen` 与 `BookDetailScreen` 复用）。

---

## 四、通用组件与内置说明页

1. **像素级自定义滚动条（`VerticalScrollbar.kt`）**：
   - 提供 `computeScrollFraction()` 与 `fractionToScrollPosition()` 两个纯计算函数和 `VerticalScrollbar` 组件（轨道 `16.dp`、滑块 `6×40.dp`、拖动时本地状态零延迟跟手）；
   - 被书库网格、阅读器目录抽屉、批注/划线弹窗与拆书结果页（及拆书目录弹窗）共同复用。
2. **使用帮助页（`HelpScreen.kt`）**：
   - 纯本地数据驱动列表，共 **10 个分类 / 26 条帮助**：书架与书籍(3)、阅读器(7)、语音朗读(3)、AI 智能助手(6)、AI 拆书(1)、智能推荐(3)、标签管理(1)、章节识别(1)、数据与统计(3)、开源许可(1)。
3. **开源许可页（`LicensesScreen.kt`）**：
   - 纯文本 `SelectionContainer`（支持长按复制），完整列举 **6 大类开源依赖与内置数据资源**（Readium 8 组件、AndroidX/Jetpack 6 项、Compose UI 8 项、Kotlin 生态 4 项、第三方库 12 项、内置模型与词典/分词资源 6 项）及 **4 份完整协议正文**（Apache 2.0、MIT、BSD 3-Clause、GPL-2.0 with Classpath Exception）。
