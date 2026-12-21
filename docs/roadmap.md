# 路线图与工程演进计划（Roadmap）

本清单将 README 中的「已知限制」与架构体检结果转化为可排期、低风险、可回退的迭代任务。

## 工程底座（当前推进中）
- [x] 建立回退基线分支与安全规范（`AGENTS.md`、`docs/*`、`.agents/skills/*`、`.gitattributes`）
- [x] 修复 `ChatRepositoryImpl.kt` 隐藏 NUL 字节缺陷
- [x] 接入 JVM 单元测试、Room Schema 导出与 GitHub Actions CI
- [ ] 收紧 Release 质量：`Timber.DebugTree()` 改为仅在 `BuildConfig.DEBUG` 种植；评估开启 R8 代码压缩与 `proguard-rules.pro`
- [ ] 清理历史编译警告（`MobiHtml.kt` 冗余 `?:`、`BookDetailScreen.kt` 废弃 `LocalLifecycleOwner` 导入、`SettingsViewModel.kt` 冗余 `?:`）

## 架构减负（绞杀者模式，按需渐进拆分）
- [ ] 从 `ReaderViewModel.kt`（3,200+ 行）优先剥离：`ReadingSessionTracker` → `ReaderTtsController` → `ReaderAnnotationController`
- [ ] 从 `BookImporter.kt`（1,440+ 行）剥离纯 JVM 可测的 `TxtCleaner` 与 `ChapterDetector`
- [ ] 按设置分组拆分 `SettingsScreen.kt`（1,670+ 行）

## 产品功能候选（源自 README「已知限制」）
- [ ] **标注导出（高价值、低风险）**：支持将单本书的书签、划线与批注导出为 Markdown / 纯文本并系统分享
- [ ] **排版进阶定制（高价值、需核对 Readium 补丁）**：支持行距、段距、页边距与导入自定义字体
- [ ] **CBZ 漫画格式完整闭环**：核对导入、封面、阅读器渲染链路（当前 Manifest 已预留 CBZ 打开方式）
- [ ] **自动化迁移测试（Instrumentation / Robolectric）**：对 Room v22+ 未来版本增加自动升级测试
