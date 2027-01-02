# Changelog

本项目采用语义化版本号（Semantic Versioning）与 Conventional Commits 规范记录变更。

## [Unreleased]

## [1.3.0] - 2027-01-02

### Added
- **Prompt 编排栈与书籍世界书（Room v24）**：收拢多处硬编码提示词，支持 5 套方案包、10 块可开关编排积木、三级书籍世界书（蓝/绿灯 + 从分析结果导入）与 DeepSeek 前缀缓存对齐。
- **全书 RAG 混合检索与阅读器内置 AI 悬浮窗**：升级 BM25 + 向量 RRF 真混合检索与 `bge-small-zh` 查询前缀，新增 L0 实体出场追踪、史料古今词桥接、防剧透开关；阅读页内置可折叠贴边 AI 浮层，支持划词快捷问答、点击引用直达原文与回答一键转批注。
- **全书 AI 分析引擎重构（Room v25）**：按书籍体裁自适应生成结构导图、人物/概念关系图谱、阅读指南、实体索引与有声对话播客；支持章节级断点续跑、自适应并发调度、前台通知进度与 Markdown/高清图片导出。
- **推荐系统与词云全面重构**：词云升级亚线性 TF × 分块分布度 × 比例 MMR 重排；推荐引擎升级行为画像、多书源异步超时熔断、曝光衰减平滑恢复与端侧向量兴趣簇。
- **存储精细化管理与一键清理**：新增 `BookStorageCleaner`，启动自动清扫过期临时缓存；删书与换封面时同步清理物理文件、附属副本并执行 `WAL checkpoint + VACUUM` 压缩数据库；存储详情新增词典、缓存与向量占用明细。

### Improved & Performance
- **阅读器开书加速与开关书动效**：缓存逐章页码计数避免首屏阻塞，削减预载 WebView 数量与 O(1) 容器资源查找；新增 1.6x 柔焦封面展开/收合开关书动效，开书期间延后挂载重型 WebView 消除首屏卡顿。
- **按需建块与检索性能优化**：取消开书时无条件全量分块与向量化，改为使用 AI 问答/浮层/分析时按需构建，避免纯阅读导致数据库膨胀；落地 RAG 解析去重、ONNX 文件化加载与离线词典磁盘偏移索引（`<5ms`）。
- **EPUB 繁简转换与 CSS 清洗（v3）**：同步转换正文、目录、语言标签与字体声明，并在阅读偏好联动 `zh-CN`/`zh-TW` 字形语言；补齐外联/内联 `body` 背景图防塌陷清洗。

### Fixed
- **阅读器跳章返回与翻页稳定性（Readium 补丁模块 G / H / I）**：修复诗集等单页短章开书 1.5s 占位卡顿与连滑锁死；新增分页点按跨章保护（`PageTapGuard`）；修复从 AI 分析跳章返回原位置后点击失效、滑动误跨章等问题。
- 修复混排 EPUB 孤儿正文漏索引导致词云不准的问题（关键词算法升级至 v3 自动重算）。
- 修复全应用 `VerticalScrollbar` 拖动闭包过期跳变、晋江简介原始 JSON 展示等界面与数据源问题。

## [1.2.0] - 2026-12-22

### UI & Experience
- 全面升级复古馆藏杂志视觉体系：抽离集中式 `DesignTokens.kt` 语义令牌与 Art Deco 细线图标（`ArcaneIcons`），重写柔和细棉纸/压纹纸质感背景。
- 书库与详情页焕新：无封面书籍自动生成素雅纸感书封（6 套双主题莫兰迪/宣纸色板），优化书架呼吸感网格与极细底边进度条，书籍详情页升级氛围渐变头图与分段胶囊切换。
- 统一底部抽屉（`AppBottomSheet`）与微磨砂阅读器浮层，按四分组 + 二级子页重构设置页（更名「拓展功能」「AI 分析」并清零原生 `AlertDialog`），拆分 `ReaderScreen` 与 `SettingsScreen`。
- 新增统计页等宽排版与全场景微动效：底栏路径绘成与液滴流向切换、书签/标签 2D 平滑飞移与液面升降、流式 EPUB 点按/跨章翻页及 PDF 平滑滑动动画、微触觉反馈。

### Added
- 新增「选词新建标题 / 手动拆分与重命名章节」功能：在流式阅读选词浮层新增「新建标题」按钮（2×3 带文字标签菜单）；章中选词拆分新章，章首选词自动扩充/更新当前章节标题；支持所有流式 EPUB，自动更新 OPF、EPUB3 `nav.xhtml` 与 EPUB2 `toc.ncx`。
- 改造「合并章节」为 EPUB 原地原子合并：不再从源 `.txt` 重建，彻底避免合并章节抹掉手动新建的章节，同时支持原生 EPUB 与 MOBI/AZW3 书籍。
- 补齐 `docs/features/` 9 篇全功能源码详解文档与 `docs/lessons-learned.md` 踩坑回归经验库。

### Fixed
- 修复 `DeepSeekClient.rerankChunks` 0/1 下标错位导致重排整体偏移与丢弃 0 号段的 Bug。
- 修复 `DecomposeEngine` 深度模块 `maxTokens = 12000` 在 8192 上限接口可能触发 HTTP 400 的风险（统一改为 8192 + 8 轮自动续写）。
- 修复重命名标签时未同步更新命名书架 `tag_groups.query` 表达式导致书架失配的问题。
- 修复 `BookDetailViewModel.saveCoverToGallery` 在 Android 8–9（API < 29）写入 `RELATIVE_PATH` 报错的兼容问题。
- 修复 `SettingsScreen` 内置标签 Chip 硬编码深色底色在浅色主题下突兀的问题，统一复用 `readTagChipColors()`。
- 修复 `BookImporter` 首次导入 TXT 未应用已启用自定义章节正则、以及超 30 章白名单误杀用户自定义正则的问题。
- 修复 `BookshelfViewModel.parseTagQueryFull` 使用伴生对象共享可变字段的线程安全隐患；`Timber.DebugTree()` 改为仅在 Debug 构建启用。
- 修复 `MobiBytes.asciiAt` 调用 API 35 专有 `ByteBuffer.get(offset, dst)` 导致 Android 8–14 设备导入 MOBI/AZW3 闪退（`NoSuchMethodError`）的隐患，改用兼容 API 1+ 的 `duplicate().position().get()`。
- 修复 `AndroidManifest.xml` 中 6 处 `pathPattern` 过滤器缺少 `android:host="*"` 导致匹配失效的问题，以及 `menu_text_selection.xml` 使用 `app:showAsAction` 的命名空间错误。
- 强化 MOBI/AZW3/KF8 导入器的边界检查、递归深度上限与内存上限（防止畸形文件触发 OOM/StackOverflow 闪退），并在 `finally` 中确保清理临时文件。
- 补全 `AndroidManifest.xml` 中 DOCX、DOC、CBZ 与 `content://` 协议下 AZW/AZW3 的系统「打开方式」Intent Filter。
- 修复 `ChatRepositoryImpl.kt` 中两个原始 NUL 字节导致的文本工具识别异常（替换为 `'\u0000'`）。

### Engineering / Workflow
- 新增 `AGENTS.md`、`.agents/skills/`（5 个项目专属技能，加上外层工作区自动桥接）与 `docs/` 工程台账（架构、Readium 补丁、数据库、环境与日常 AI 协作 SOP、踩坑经验库、路线图）。
- 新增 `docs/plans/ai-evolution-plan.md`（AI 能力 P0–P3 演进蓝图）与 `docs/plans/ui-redesign-plan.md`（UI 去 AI 感与 `DesignTokens` 微调改版蓝图）。
- 接入 JUnit JVM 单元测试（37 条核心回归用例）与 Android Lint 0 Error 门禁，开启 Room `exportSchema = true`，约定本机真机验收默认交付正式签名包（`assembleRelease`）。
- 新增 `.gitattributes` 与 GitHub Actions CI（单测、Lint、Debug 构建）。

## [1.1.0] - 2026-09-05
- 新增 MOBI / AZW3 导入、mobi7 章节拆分与内联目录映射。
- 书架支持多词 AND 文本搜索、格式匹配与「按格式」排序。
- 新增系统「打开方式」导入入口。
- 后续提交（`9d2c3ed` ~ `1c60e5e`）新增端侧语义检索（ONNX `bge-small-zh`）、关键词词云、共现推荐、`.doc` 支持、繁简转换换行修复、进度显示开关与 AI 输出触及上限自动续写。

## [1.0.3] - 2026-09-02
- 修复长按行首/行尾选词边界与手柄拖入页边距异常。
- 新增离线词典查询（萌典中文 + ECDICT 英汉）。

## [1.0.2] - 2026-09-02
- 新增流式阅读自定义选词菜单（复制/分享/划线/批注），翻页与滚动模式均支持选词。

## [1.0.1] - 2026-08-31
- 书籍统计改为「总字数 / 已读字数」。

## [1.0.0] - 2026-08-31
- 初始版本发布。
