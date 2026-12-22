# Changelog

本项目采用语义化版本号（Semantic Versioning）与 Conventional Commits 规范记录变更。

## [Unreleased]

## [1.2.0] - 2026-12-22

### UI & Experience
- 全面升级《重返未来：1999》馆藏杂志视觉体系：抽离集中式 `DesignTokens.kt` 语义令牌与 Art Deco 细线图标（`ArcaneIcons`），重写柔和细棉纸/压纹纸质感背景。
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
