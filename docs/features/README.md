# EBookReader 功能设计文档总索引

本目录按功能模块拆解了 EBookReader 的真实实现细节、提示词模板、核心算法参数与边界注意点，既方便项目维护者理解每个功能“底层是怎么运作的”，也方便后续 AI 协作时按需精准查阅、避免猜测。

---

## 文档导航

| 功能模块 | 文档 | 核心内容速览 |
|---|---|---|
| **AI 问答、拆书与简介** | [ai-chat-and-decompose.md](./ai-chat-and-decompose.md) | `DeepSeekClient` 流式 SSE / 思考过程 / `finish_reason=length` 8 轮自动续写、全书问答 3 条路由、AI 拆书 Map-Reduce 与断点续传、**全部真实提示词原文**与源码注意点 |
| **Embedding、RAG 与词云** | [embedding-and-rag.md](./embedding-and-rag.md) | ONNX `bge-small-zh` 端侧分词与 Mean Pooling、1200/200 分块与失效策略、向量 vs BM25 切换检索与回忆/时间加权、jieba + 布隆过滤 + PMI/信息熵关键词与词云提取 |
| **多格式兼容与刷新目录** | [import-formats-and-toc.md](./import-formats-and-toc.md) | EPUB 8 项兼容修复、TXT 编码/清洗/8 条内置章节正则、DOCX/DOC、MOBI7/KF8 防崩溃解析、PDF/CBZ，以及**点击「刷新章节」与「合并章节」的完整重组机制** |
| **标签、书架与书籍关联** | [tags-and-bookshelves.md](./tags-and-bookshelves.md) | 内置「已阅/置顶」标签、标签布尔表达式（`AND/OR/NO/()` → CNF）、命名书架保存与还原、标签改名/删除对书架的影响、文本搜索/排序与三态相关书籍关联 |
| **阅读器、标注、TTS 与词典** | [reader-annotations-tts-dict.md](./reader-annotations-tts-dict.md) | 流式/固定/PDF 三路渲染、精确页码缓存与改字号位置恢复、OpenCC4j 繁简转换缓存、书签/划线/批注装饰、系统+云端流式 TTS 与后台服务、纯离线双词典分流 |
| **推荐、统计与数据备份** | [recommend-stats-and-data.md](./recommend-stats-and-data.md) | 用户画像与书库共现嵌入（路线 B）、7 源联网推荐与五路单本相关性、阅读时长三表结算与删书不丢统计、孤儿存储清理与整库 ZIP 备份重启恢复 |

---

## 配套工程文档

- 整体分层与依赖装配：[../architecture.md](../architecture.md)
- Readium 9 个魔改补丁台账：[../readium-patches.md](../readium-patches.md)
- Room v22 数据库与备份规范：[../database-guide.md](../database-guide.md)
- 本地环境、JDK/离线词典/签名配置：[../dev-setup.md](../dev-setup.md)
- 后续演进路线图与变更记录：[../roadmap.md](../roadmap.md)、[../../CHANGELOG.md](../../CHANGELOG.md)
