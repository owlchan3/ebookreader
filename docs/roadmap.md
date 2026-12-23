# 路线图与工程演进计划（Roadmap）

本清单汇总了 EBookReader 的已完成基建、近期修复成果，以及后续 **AI 能力演进**、**UI 去 AI 感改版** 与 **架构减负** 的分阶段可执行计划。

> **当前本地分支存档点说明**：
> - `main`：已合并 `chore/ai-workflow-setup`、`feat/bugfixes-and-manual-chapter` 与 `feat/ui-design-tokens`，并发布 `v1.2.0`。
> - `backup/pre-workflow-20261221`（`1c60e5e`）：改版前原始安全基线，保留作为整阶段一键回退点。

---

## 一、工程底座与首批交付（已完成）

- [x] 建立回退基线分支、协作规范与外层目录自动桥接（`AGENTS.md`、`docs/*`、`.agents/skills/*`、`.gitattributes`）
- [x] 补齐 100% 功能覆盖的 9 篇源码级功能说明书（[features/README.md](./features/README.md)）与踩坑回归经验库（[lessons-learned.md](./lessons-learned.md)）
- [x] 接入 JUnit JVM 单元测试（当前 37 条全绿）、Android Lint 0 Error 门禁、Room v22 Schema 快照与 GitHub Actions CI
- [x] 修复 11 项 Lint 隐患（含 Android 8–14 导入 MOBI 闪退、系统打开方式失效、`ChatRepositoryImpl` 隐藏空字节）与 8 项已知业务 Bug（含 RAG 重排偏移、拆书上限、标签改名同步书架、`BuildConfig.DEBUG` 日志收口等）
- [x] 新增流式阅读「选词新建标题（拆章/章首改标题）」与「EPUB 原地合并章节」及组合回归单测
- [ ] 评估开启 Release R8 代码压缩与完善 `proguard-rules.pro`（需重点保留 ONNX Runtime、Readium、Jsoup、Room 反射符号）
- [ ] 清理历史遗留编译警告（`MobiHtml.kt` 冗余 `?:`、`BookDetailScreen.kt` 废弃 `LocalLifecycleOwner` 导入、`SettingsViewModel.kt` 冗余 `?:`）

---

## 二、AI 能力演进计划（详见 [plans/ai-evolution-plan.md](./plans/ai-evolution-plan.md)）

- [x] **P0 · Prompt 编排栈、方案包与书籍世界书**：收拢 4 处硬编码提示词，落地 5 套方案包、10 块高密度可开关积木（含全局立场）、三级书籍世界书（蓝/绿灯 + 从拆书导入，Room v24）、DeepSeek 前缀缓存对齐及默认关闭后台事件摘要
- [ ] **P1-a · 本地检索、长线追踪与缓存底座**：`ChatRepositoryImpl` 升级 BM25 + 向量 RRF 真混合检索与 `bge-small-zh` 查询前缀；新增 L0 实体出场扫描 + 跨度分桶长线追踪路由、史料古今词桥接、多轮对话静动分离（对齐 DeepSeek 前缀缓存）及轻量可选「防剧透开关」
- [ ] **P1-b · 阅读器内置可隐藏 AI 悬浮窗**：`ReaderScreen` 内边缘吸附胶囊 + 半屏可拖拽陪读浮层（不申请系统悬浮窗权限）、选词快捷动作直达、点击引用跳原文、AI 回答一键存为批注
- [ ] **P2-a · 5 模态拆书重构与降本提速**：按长线叙事/论证/教材/离散条目/史料 5 种结构模态分流；落地 L1 语义抽样极速档、L2 动态打包 Map + 原句打捞 + 实体-章节倒排账本、卷级树状与缓存对齐 Reduce、定向问题与单书多报告存储
- [ ] **P2-b · 拆书多形态可视化（思维导图）**：落地竖屏友好的 JSON 可折叠彩色大纲树 + 双指缩放全景思维导图 Canvas + 导出 Markdown / OPML（XMind 兼容）/ 高清 PNG
- [ ] **P3 · App 级书籍管理 Agent**：基于 L0/L1 全库轻建档打造全局藏书管家（跨书 RAG 问答、阅读统计查询、带「变更预览确认卡」的批量打标/建书架/关联书籍，双协议兼容与步数熔断护栏）

---

## 三、UI「去 AI 味」与手动微调改版计划（详见 [plans/ui-redesign-plan.md](./plans/ui-redesign-plan.md)）

- [x] **阶段 1 · 抽离集中式美术调色盘 `DesignTokens.kt`**：统一色彩语义、书封/面板圆角、6 档留白梯度与书卷排版字阶，清理各页面硬编码 `Color(...)` 并配置 `@Preview` 实时预览
- [x] **阶段 2 · 书库与详情页门面焕新**：无封面书自动生成「莫兰迪/宣纸色卡 + 衬线书名」素雅书封、封面微书脊投影与细进度条、详情页模糊封面氛围头图与去套娃分段布局
- [x] **阶段 3 · 收拢弹窗地狱与统一阅读浮层**：高频原生 `AlertDialog` 升级为统一 `ModalBottomSheet`，统一阅读器顶底栏/选词菜单/TTS 胶囊/AI 悬浮窗的微磨砂纸感语言
- [x] **阶段 4 · 设置页减负、统计排版与微动效**：设置页按分组清爽重构、统计数字等宽对齐、关键交互补齐柔和过渡与微触觉反馈
- [ ] **阶段 5（增量）· AI 新增页面风格与动效对齐**：将 `PromptPresetScreen` 及后续 P1–P3 新增页面/浮层统一对齐复古馆藏视觉与液态动效（`LiquidFillChip` / `AnimatedFlowItem` / 微触觉反馈），先功能落地、后续集中打磨

---

## 四、架构减负与阅读器功能拓展（按需穿插推进）

- [ ] **巨石文件渐进拆分（绞杀者模式）**：
  - 从 `ReaderViewModel.kt`（~3,200 行）剥离 `ReadingSessionTracker` → `ReaderTtsController` → `ReaderAnnotationController`
  - 从 `BookImporter.kt`（~1,560 行）剥离纯 JVM 可测的 `TxtCleaner` 与 `ChapterDetector`
  - [x] 结合 UI 改版第 4 阶段按功能分组拆分 `SettingsScreen.kt`
- [ ] **标注导出（高价值、低风险）**：支持将单本书的书签、划线与批注导出为 Markdown / 纯文本并系统分享
- [ ] **排版进阶定制（需核对 Readium 补丁）**：支持行距、段距、页边距微调与导入自定义字体
- [ ] **CBZ 漫画格式完整闭环**与 **Room 迁移自动化测试（Robolectric）**
