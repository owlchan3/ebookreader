# UI「去 AI 味」与可视化微调改版规划

> **文档定位**：本文件总结了 EBookReader 当前界面的视觉诊断、「人机协作 + 手动微调」工作流，以及分 4 阶段低风险去 AI 味的实施路线。
> **关联现状文档**：[../features/app-shell-navigation-and-ui.md](../features/app-shell-navigation-and-ui.md) · [../features/reader-annotations-tts-dict.md](../features/reader-annotations-tts-dict.md) · [../readium-patches.md](../readium-patches.md)

---

## 一、当前界面“AI 感”的 5 大核心病灶

通过对 `Theme.kt`、`BookshelfScreen.kt`、`BookDetailScreen.kt`、`ReaderScreen.kt` 与 `SettingsScreen.kt` 的走查，早期由大模型直接生成的界面主要存在以下典型痕迹：

1. **原生 Material 3 样板堆砌**：高频交互大量依赖系统默认样式的 `AlertDialog`（仅设置页与阅读器就有十余处结构雷同的原生弹窗），缺乏阅读器应有的温润、安静与克制感。
2. **“卡片套卡片”与视觉噪音**：同一屏幕内同时叠加 `Card` 阴影、粗边框分割线、`OutlinedTextField` 线框与高对比度 `FilterChip`，缺少统一的留白梯度（Spacing Scale）与视觉主次。
3. **缺少书卷排版气质**：书名、章节名、功能按钮全部混用同一套默认无衬线字重；无封面书籍仅显示单调的默认 `MenuBook` 图标占位，拉低了整个书架的精致度。
4. **色彩零散硬编码**：虽然 `Theme.kt` 定义了纸感暖棕主色，但业务组件内部仍散落大量硬编码 `Color(0xFF...)` 与 `Color.Gray.copy(...)`，导致浅色/深色模式下局部对比度失调。
5. **后台表单式交互**：操作反馈偏“管理后台”（点击 → 弹窗填表 → 确定），缺少顺滑的底部抽屉（`ModalBottomSheet`）、细腻的过渡动画与恰到好处的微触觉反馈（`HapticFeedback`）。

---

## 二、维护者友好的「手动微调 + AI 辅助」协作工作流

针对维护者具备美术基础、希望亲自把控配色与细节手感的诉求，采用**「你管审美调色盘与视觉拍板，AI 管布局代码与组件封装」**的三步机制：

### 1. 集中式美术调色盘：`ui/theme/DesignTokens.kt`
- 将散落在各页面的视觉参数抽离到**唯一一个百行左右、全中文注释**的设计令牌文件中：
  - **色彩语义层**：页面底色、一级卡片底色、二级浮层底色、主文本（90%）、次要文本（60%）、弱辅助文本（38%）、品牌强调色、危险警示色、分割线微透明色（同时定义浅色/深色两套映射）；
  - **圆角规范（`AppRadius`）**：书籍封面采用克制锐利的真书微圆角（如 `4.dp–6.dp`），底部抽屉与浮层面板采用温润圆角（如 `16.dp–20.dp`）；
  - **留白节奏（`AppSpacing`）**：严格收敛到 `4 / 8 / 12 / 16 / 24 / 32.dp` 六档梯度；
  - **字体层级（`AppTypography`）**：区分**书卷展示型标题（支持衬线体/高辨识度字重）**与**清爽功能型 UI 小字**，统计数字统一启用等宽数字特性（`fontFeatureSettings = "tnum"`）。
- **手动微调体验**：想调暖色度、圆角大小或字号比例时，只需打开 `DesignTokens.kt` 修改对应色值或数字，全 App 自动同步生效，无需触碰任何业务逻辑代码。

### 2. 独立 `@Preview` 所见即所得预览
- 为核心视觉单元（书架书籍卡片、素雅自动生成封面、书籍详情头图、阅读器浮层菜单、统一底部抽屉）编写不依赖数据库的纯 UI `@Preview` 函数。
- 在 Android Studio 或 Compose Preview 面板中修改 `DesignTokens.kt` 后，几秒内即可在预览画布同时对比**浅色模式 vs 深色模式**效果，省去每次打整包传手机的等待。

### 3. 先看图拍板、再写业务代码（杜绝 AI 盲画）
- 涉及页面级排版改版时，支持两种零门槛输入方式：
  1. **手机截图红笔圈注 / 手绘草图**：直接在现有界面截图上标出想删减的边框、想调整的布局或发一张心仪的参考图；
  2. **Mobbin + Google Stitch 可视化打样**：先通过 **Mobbin** 检索 Apple Books、微信读书、Readwise Reader 等成熟阅读产品的真实界面范式，再用 **Google Stitch** 生成 2–3 套不同气质的视觉方案，选定最顺眼的一套后再落地为 Compose 代码。

---

## 三、低风险分阶段实施路径（4 步走）

每一阶段均严格限制在 UI/Theme 层，不触碰底层数据库、导入解析与 Readium 核心补丁（注意：修改阅读器背景/主题联动时需遵守 [../readium-patches.md](../readium-patches.md) 中的 WebView 透明背景契约）：

### 第 1 阶段：建立 `DesignTokens.kt` 与全局清扫硬编码（纯底座，零业务改动）
- [x] 新建 `app/src/main/java/com/ebookreader/ui/theme/DesignTokens.kt` 并接入 `Theme.kt`；
- [x] 清理 `SettingsScreen`、`BookshelfScreen`、`BookDetailScreen`、`ChatScreen` 中的零散硬编码 `Color(...)`，统一收敛到语义化 Token；
- [x] 为核心基础组件建立首批 `@Preview` 预览画板（`CoreComponentsPreview.kt`，支持浅色/深色双模式对比）。

### 第 2 阶段：书库与书籍详情页“门面质感”焕新（视觉提升最显著）
- [x] **无封面书籍自动生成「素雅纸感书封」**：根据书名哈希映射低饱和度莫兰迪/宣纸配色 + 细内框装帧线 + 衬线体书名与作者排版，彻底告别简陋图标占位（`ui/common/BookCover.kt` + `DesignTokens.kt` 6 套双主题色板）；
- [x] **书架网格呼吸感升级**：去除卡片白框套娃，给实体封面增加极柔和的书脊微高光与自然投影，用封面底边 `2.5.dp` 极细阅读进度条替代突兀数字堆砌，并将命名书架筛选栏升级为对齐网格的无框胶囊；
- [x] **书籍详情页重构**：拆出 `BookDetailComponents.kt`，顶部采用全宽封面氛围模糊/同色系渐变头图 + 立体书封 + 并排「继续阅读 / AI 拆书」主次行动栏；下方简介（可折叠）、标签/词云（分段胶囊切换器）、相关/推荐书籍改为无套娃呼吸感分段布局。

### 第 3 阶段：终结“弹窗地狱”与统一阅读器浮层语言
- [x] 封装统一的 `AppBottomSheet` 与轻量确认框组件，将高频的生硬 `AlertDialog`（如目录操作、标签选择、拆书配置、导出选项）逐步升级为圆角底部抽屉；
- [x] 统一阅读器内顶栏、底栏、选词菜单（`CustomSelectionOverlay`）、TTS 胶囊及未来 AI 悬浮窗的**微磨砂纸感材质、字号与图标粗细**，把阅读时的干扰降到最低。

### 第 4 阶段：阅读统计、设置中心减负与微交互打磨
- [x] 按分组折叠与无框列表重构 `SettingsScreen.kt`（同步配合巨石文件拆分），消除“密集工程表单感”；
- [x] 优化 `StatsScreen` 图表配色与等宽数字排版；
- [x] 在翻页抽屉、标签点选、选词新建标题等关键节点补齐克制柔和的动画过渡与微触觉反馈。

### 后续新增页面视觉与动效一致性待办
- [ ] **AI 扩展页面风格与动效对齐（含 `PromptPresetScreen` 及后续悬浮窗/世界书页面）**：当前 P0 预设中心仅完成基础功能占位，后续统一升级为复古馆藏无框布局与全套液态微动效（复用 `LiquidFillChip`、`AnimatedFlowItem`、纸感分段切换与微触觉反馈），避免退回普通筛选胶囊与工程表单观感。
