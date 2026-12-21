# EBookReader 功能设计文档总索引（全功能 100% 覆盖）

本目录按功能模块完整拆解了 EBookReader **全部 11 个页面与所有底层子系统**的真实实现、提示词模板、核心算法参数、配置键与源码注意点，既便于项目维护者理解“每个功能是怎么工作的”，也供后续 AI 协作按需精准查阅。

---

## 一、9 篇专题功能文档导航

| # | 功能专题 | 文档 | 核心内容速览 |
|---:|---|---|---|
| 1 | **AI 问答、拆书与简介（含全套提示词）** | [ai-chat-and-decompose.md](./ai-chat-and-decompose.md) | `DeepSeekClient` SSE/思考过程/8 轮自动续写；全书问答 3 条路由、多会话与导出格式；AI 拆书分类 + Map-Reduce + 断点续传 + 页内搜索与目录；**全部真实提示词原文** |
| 2 | **Embedding、RAG 与词云算法** | [embedding-and-rag.md](./embedding-and-rag.md) | ONNX `bge-small-zh` 分词与 Mean Pooling；1200/200 分块与失效策略；向量 vs BM25 检索与回忆/时间加权；jieba + 布隆过滤 + PMI/信息熵关键词提取 |
| 3 | **多格式导入兼容与「刷新目录」** | [import-formats-and-toc.md](./import-formats-and-toc.md) | EPUB 8 项修复、TXT 编码/清洗/8 条内置正则、DOCX/DOC、MOBI7/KF8 防崩解析、PDF/CBZ；**点击「刷新章节」与长按「合并章节」的完整重组机制**与版本自动重建 |
| 4 | **书库、标签、命名书架与书籍关联** | [tags-and-bookshelves.md](./tags-and-bookshelves.md) | 书库 3 列网格/进度开关/批量多选；内置「已阅/置顶」标签；标签布尔搜索（`AND/OR/NO/()` → CNF）；命名书架联动与改名/删除边界；三态相关书籍关联 |
| 5 | **书籍详情、封面、词云与文件替换** | [book-detail-and-wordcloud.md](./book-detail-and-wordcloud.md) | 封面放大/保存相册/缩放替换；元数据编辑与 AI 简介；阿基米德螺线词云布局与点击查权重；更新文件保留策略；删书数据库级联与物理文件边界 |
| 6 | **阅读器、标注、TTS 与离线词典** | [reader-annotations-tts-dict.md](./reader-annotations-tts-dict.md) | 流式/固定/PDF 三路渲染；`120.dp` 热区、3s 自动隐藏、亮度遮罩、三套主题色值；书内全文搜索；页码缓存与改字号定位；自定义选词浮层；系统+云端流式 TTS；纯离线双词典 |
| 7 | **智能推荐、阅读统计与数据备份** | [recommend-stats-and-data.md](./recommend-stats-and-data.md) | 用户画像与共现嵌入（路线 B）；7 源联网推荐（含 Pixiv/起点/晋江/菠萝包客户端明细）与五路单本相关性；阅读时长三表结算；存储清理与整库 ZIP 备份重启 |
| 8 | **设置中心与全应用偏好键清单** | [settings-and-plugins.md](./settings-and-plugins.md) | 设置页 6 大分组全项详解（AI / TTS / 推荐三大插件、自定义正则校验、标签、数据管理 7 项）；**全应用 5 个 SharedPreferences 文件与全部配置键清单** |
| 9 | **应用入口、导航、主题、帮助与许可** | [app-shell-navigation-and-ui.md](./app-shell-navigation-and-ui.md) | `EBookReaderApp`（Pixiv Referer 拦截）、`MainActivity`（外部 Intent 与动态底栏）、全应用 11 条路由与插件守卫、纸质暖棕双色板、帮助页、开源许可页、通用滚动条 |

---

## 二、全应用 11 个页面覆盖核对矩阵

| 页面 / 路由 | 源码入口 | 所属功能文档 |
|---|---|---|
| 书库首页（`bookshelf`） | `ui/bookshelf/BookshelfScreen.kt` | [tags-and-bookshelves.md](./tags-and-bookshelves.md) · [import-formats-and-toc.md](./import-formats-and-toc.md) |
| 命名书架管理（`tags`） | `ui/tags/TagManagementScreen.kt` | [tags-and-bookshelves.md](./tags-and-bookshelves.md) |
| 书籍详情（`book_detail/{bookId}`） | `ui/detail/BookDetailScreen.kt` | [book-detail-and-wordcloud.md](./book-detail-and-wordcloud.md) |
| 阅读器（`reader/{bookId}`） | `ui/reader/ReaderScreen.kt` | [reader-annotations-tts-dict.md](./reader-annotations-tts-dict.md) · [import-formats-and-toc.md](./import-formats-and-toc.md) |
| 全书问答（`chat/{bookId}`） | `ui/chat/ChatScreen.kt` | [ai-chat-and-decompose.md](./ai-chat-and-decompose.md) · [embedding-and-rag.md](./embedding-and-rag.md) |
| AI 拆书（`decompose/{bookId}/{bookType}`） | `ui/decompose/DecomposeScreen.kt` | [ai-chat-and-decompose.md](./ai-chat-and-decompose.md) |
| 智能推荐（`recommend`） | `ui/recommend/RecommendScreen.kt` | [recommend-stats-and-data.md](./recommend-stats-and-data.md) |
| 阅读统计（`stats`） | `ui/stats/StatsScreen.kt` | [recommend-stats-and-data.md](./recommend-stats-and-data.md) |
| 设置中心（`settings`） | `ui/settings/SettingsScreen.kt` | [settings-and-plugins.md](./settings-and-plugins.md) |
| 使用帮助（`help`） | `ui/help/HelpScreen.kt` | [app-shell-navigation-and-ui.md](./app-shell-navigation-and-ui.md) |
| 开源许可（`licenses`） | `ui/licenses/LicensesScreen.kt` | [app-shell-navigation-and-ui.md](./app-shell-navigation-and-ui.md) |

---

## 三、配套工程底座与演进规划文档

- 整体分层与依赖装配：[../architecture.md](../architecture.md)
- **踩坑与回归经验库（新功能/写单测必查）**：[../lessons-learned.md](../lessons-learned.md)
- **AI 能力演进专项规划（P0–P3）**：[../plans/ai-evolution-plan.md](../plans/ai-evolution-plan.md)
- **UI「去 AI 味」与手动微调改版规划**：[../plans/ui-redesign-plan.md](../plans/ui-redesign-plan.md)
- Readium 9 个魔改补丁台账：[../readium-patches.md](../readium-patches.md)
- Room v22 数据库与备份规范：[../database-guide.md](../database-guide.md)
- 本地环境、正式包交付与 AI 协作 SOP：[../dev-setup.md](../dev-setup.md)
- 后续演进路线图与变更记录：[../roadmap.md](../roadmap.md)、[../../CHANGELOG.md](../../CHANGELOG.md)
