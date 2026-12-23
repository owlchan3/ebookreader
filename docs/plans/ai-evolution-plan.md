# AI 能力演进专项规划（P0–P3）

> **文档定位**：本文件沉淀了项目关于「AI 体系全面升级」的可行性评估、底层架构共识（书籍理解底座）、优先级排序、DeepSeek 成本优化策略与安全护栏。后续开启新对话落地任一子阶段时，直接按本文档对应章节推进即可。
> **关联现状文档**：[../features/ai-chat-and-decompose.md](../features/ai-chat-and-decompose.md) · [../features/embedding-and-rag.md](../features/embedding-and-rag.md) · [../database-guide.md](../database-guide.md)

---

## 一、必要性 × 难度 × 推荐优先级总览

| 阶段 | 方向 | 必要性 | 实现难度 | 推荐优先级 | 核心判断 |
|---|---|---|---|---|---|
| **阶段 A** | **预设 Prompt 统一管理中心** | 高 | 低–中 | **P0（底座先行）** | 是后续「悬浮窗快捷动作」「5 模态拆书模板」「Agent 角色」的共同基础设施，先抽离最省返工 |
| **阶段 B** | **书内 AI 提准 + 长线追踪 + 可隐藏悬浮窗** | 极高 | 中 | **P1（最高体感收益）** | 基于「书籍理解底座」落地 RRF 真混合检索 + 实体跨度分桶长线追踪 + 静动分离缓存 + 选词直达悬浮窗，解决跨章剧情/人物经历漏答问题 |
| **阶段 C** | **AI 拆书重构（5 模态分流 / 经济快拆 / 思维导图）** | 高 | 中–高 | **P2（核心差异化）** | 按题材分流告别一刀切；动态打包 Map + 实体账本 + 缓存对齐的卷级树状 Reduce 大幅降本提速；竖屏优先落地「可折叠树 + 导出/缩放导图」 |
| **阶段 D** | **App 级书籍管理 Agent** | 中–高 | 高 | **P3（压轴演进）** | 借助 L0/L1 轻量建档覆盖全书库；涉及多步工具调用（Function Calling）与批量写库权限，必须在底座稳固且配好确认护栏后上线 |

> **核心判断**：「廉价、快速、准确地分析书籍内容」并非仅是 P2 拆书页的体验优化，而是贯穿 **P1（跨章长线问答）、P2（多模态经济拆书）、P3（全库 Agent 建档与跨书检索）** 的共同底层要求。

---

## 二、核心架构共识：书籍理解底座（Book Understanding Layer）

为打破「廉价 / 快速 / 准确」不可能三角，同时覆盖超跨学科书目（百万字网文、传统小说、短篇/同人、社科专著、诗歌集、科普、工具书/词典、理工教材、史料原文），统一抽象 **L0 → L3 四级渐进理解底座**，按需逐级加深。

### 2.1 四级渐进理解金字塔（L0 → L3）

| 层级 | 目标 | 成本 / 耗时 | 核心产出 | 服务场景 |
|---|---|---|---|---|
| **L0 · 本机零成本层** | 榨干手机端已有算力 | **0 元** / 秒级 | 实体出场地图、角色共现矩阵、章节字数画像、语义/MMR 代表段、文本降噪清洗 | 全功能前置增强（复用现有 `KeywordExtractor` + `bge-small-zh`） |
| **L1 · 极速骨架层** | 快速摸清一本书讲什么 | **极低（2–5 次请求）** / 10–20 秒 | 5 种结构模态分类、核心主旨、结构骨架、人物/概念初稿、标签建议 | 新书导读、P1 未拆书问答兜底、P3 全库轻建档 |
| **L2 · 经济全覆盖层** | 不漏章、不丢长线、不爆窗 | 较现状 **降本 70%–85%**，提速 **3–5 倍** | 动态打包 Map + 结构化 `chapter_entities` 实体账本 + 原句池 + 卷级树状 Reduce | 深度拆书、思维导图、P1 高质量跨章全局问答 |
| **L3 · 按需定向层** | 问哪深挖哪 | **按实际提问付费** | 未拆书也能跑的「实体跨度分桶长线追踪」+ 检索驱动定向专题分析（RAG-Guided Analysis） | P1 陪读悬浮窗、长线人物/伏笔追问、专题考据 |

### 2.2 多题材适配：5 种书籍结构模态分流

放弃对所有书籍套用同一套「逐章梗概 → 时间线/人物关系」模板。L0/L1 识别后按信息组织方式路由到 5 种模态：

| 结构模态 | 典型书目 | 为什么通用拆书会失效 | 最优「廉价 + 快速 + 准确」策略 |
|---|---|---|---|
| **① 长线叙事型** | 百万字网文、传统小说、长篇同人 | 逐章单发太贵；纯 RAG 丢长线与配角 | **动态打包 Map（4–6 章/包）+ 实体-章节倒排账本 + 卷级树状 Reduce**；未拆书时走「实体跨度分桶长线追踪」 |
| **② 论证体系型** | 经济学、政治学、社会学、史学专著、科普 | 重点是论点/论据/因果，而非剧情时间线 | **以完整目录树为骨架**，打包抽取每章「核心命题 → 支撑案例/数据 → 与前人分歧」；Reduce 输出论点树与思想脉络 |
| **③ 概念/符号依赖型** | 数学、物理、化学、生物、医学教材 | 二手摘要极易把公式、边界条件、剂量、机理“糊”错 | **严禁靠二手梗概回答细节！** 拆书改为输出「概念/定理/公式/机制索引表 + 前置依赖图」；问答强走 **BM25 精确术语匹配 + 原文直出** |
| **④ 离散条目/参考型** | 诗歌集、词典、工具书、短篇集 | 整本 Map-Reduce 无意义且极度烧钱 | **默认关闭全量拆书！** L0 仅建条目/词头精确索引 + 句向量；L1 仅抽样 10–15 篇出体例/风格导读；问答直接精准定位原条目 + 单篇精析 |
| **⑤ 史料/古籍原典型** | 编年/纪传史书、历史文献原文 | 现代汉语向量模型 `bge-small-zh` 对文言召回偏弱 | **强化字/词级 BM25 + 跨卷实体/纪年扫描**；查询扩展增加**「古今词桥接」**（如现代词自动扩出对应文言检索词与异名），强制回答附带原文出处 |

### 2.3 跨章节长线与任意角色经历追踪（Entity-Chapter Ledger）

针对核心准确度要求——**准确回答跨章节长线、任意角色/概念的完整经历**，同时避开纯 RAG（Top-K 扎堆高潮漏首尾）和常规 Map-Reduce（二三线配角在压缩中蒸发）的双重缺陷：

- **核心原则**：找“角色/概念在哪出现过”不靠语义向量猜，而靠 **100% 精确的本地索引**；只把真正相关的章节/片段送给 LLM 串联。
- **前置公共步骤**：
  1. **实体与别名展开**：识别提问目标实体，轻量归并常见别名（本名 / 字号 / 官职 / 绰号，如“曹操 / 孟德 / 曹公”）；
  2. **全书本地精确扫描（0 Token）**：扫描本地 `book_chunks`，生成 100% 不漏章的出场地图（如 `Ch.3 → Ch.18 → Ch.67 → … → Ch.742` 及频次）。
- **双路径执行**：
  - **未拆书路径（L3 跨度分桶追踪）**：把全部出场章节按时间顺序均分为 K 个阶段桶（如 10–15 桶，完整覆盖起/承/转/合），每桶抽取实体出现最密集的段落窗口（前后 300–500 字），按章节升序排好，仅需 **1–2 次 DeepSeek 请求** 串联出全书经历。
  - **已拆书路径（L2 结构化账本过滤）**：直接从落库的结构化章节事件账本（`chapter_entities` / 章节 `events`）中 `SELECT` 出仅含该实体的全部章节事件，**1 次请求** 按时间轴完整还原；若某章细节存疑，再由本地按章节号回补原文片段核对。
- **跨学科复用**：同一套账本可直接用于**纪传体史书**（跨本纪/列传/志的人物与制度追踪）和**理工/社科教材**（某概念/定理/学派从首次定义 → 推导 → 应用 → 批判的完整脉络）。

### 2.4 DeepSeek 优先的成本压榨与模型分级路由

主力 API 为 **DeepSeek**（中文语感、古文功底、指令遵循与性价比均衡），核心省钱杠杆是吃满 **Context Caching 自动前缀缓存**（缓存命中输入单价约为原价 1 折）：

1. **Reduce 阶段前缀对齐 +「1 预热后并发」**
   - 将完全不变的 `[System Prompt + 全书/全卷摘要材料]` 固定放在最前，把变化的各模块指令置于末尾；
   - **避免冷并发全部 Cache Miss**：先发第 1 条请求预热缓存，收到响应后再并发其余模块；同时合并同源强相关模块（如「全书总结 + 世界观 + 卷级大纲 JSON」合并、「人物关系 + 人物小传」合并），将现状 7 次调用压至 **2–3 次**。
2. **多轮书内问答（P1）静动分离**
   - `System Prompt` 仅放**不变内容**（角色指令 + 全书骨架/目录 + 当前固定章节全文）；
   - 每轮新检索出来的**动态 RAG 片段**随当轮 `User Message` 注入，避免每追问一次就让前几万字背景缓存全部作废。
3. **Map 打包阶段共享公共前缀**
   - 同一本书的所有 Map 包共用同一段 `[System Prompt + 书名/结构模态 + L0 核心实体词表]` 作为公共前缀，稳定触发缓存命中并统一各批次人物称呼。
4. **分级模型路由与外部互补预留**
   - **主力路线**：`deepseek-chat` 负责打包 Map、日常问答与实体串联；`deepseek-reasoner` 仅在顶层复杂综合或用户手动开启深度思考时调用（此时输入已被压缩为高纯度材料）；正式接通设置页预留的 `decompose_tier` 与 `decompose_reduce_model`。
   - **可选互补通道**（依托现有 OpenAI 兼容独立配置预留）：需要极致压低海量网文 Map 成本时，可按需接入更廉价的轻量通道（如 `qwen-flash` / `qwen-turbo`、`doubao` 轻量档、`glm-4-flash` 做分类/标签）；若网络允许且常读 30–50 万字以内社科专著/同人/单卷史料，可选配 **1M 超长上下文模型**（如 `gemini-2.5-flash`）整本直喂，跳过 Map 损耗。
5. **顺带清理的现状源码隐性坑点**
   - 修复 `DecomposeEngine.kt` 中 `effectiveTier` 写死 `"deep"` 导致档位配置未生效的问题；
   - 修复单章 `take(20000)` 硬截断丢弃后半章正文的问题（改为超长章反向拆分）；
   - 修复 Map 阶段生成的 `events` / `characters` 在 Reduce 拼接时被丢弃的问题；
   - 修复「金句 / 关键史料 / 公式定律」仅对着二手梗概生成导致失真的问题（改为 Map 阶段顺手打捞真实原句池）；
   - 评估收口 `ChatViewModel` 进入对话时静默全量执行的 `generateEventSummaries()`（改为按需或显式开关控制，防止百万字长书在后台隐性消耗大量 Token）。

---

## 三、分阶段技术蓝图与落地要点（P0–P3）

### P0：Prompt 编排栈、方案包与书籍世界书（Harness 升级版）

1. **核心架构**
   - 借鉴 SillyTavern「Prompt Manager + World Info」与 Harness 分层思想，从扁平列表升级为 **3 层管理体系**：
     1. **前台编排栈 + 方案包（Profile）**：含「全局前置立场」在内的 10 块高密度积木均支持独立开关、上下调序、编辑与恢复默认（全局立场默认在 5 套方案包中开启，确立客观实证、无道德说教的研究立场），涵盖证据分层与常识隔离、去 AI 味规范、4 步跨章长线规范、5 模态分析法与苏格拉底启发追问。
     2. **书籍世界书（Book Lorebook）**：支持三级挂载（全局 / 标签·系列 / 单书）、**蓝灯常驻（固定入 System 静态前缀）vs 绿灯触发（命中关键词于底部 `@D` 注入）**、优先级预算裁剪、以及从拆书结果一键导入世界观与人物小传；词条别名/触发词同步供 P1-a 跨章实体追踪复用。
     3. **高级管道模板**：收拢查询扩展、重排、事件摘要、简介生成、拆书分类/Map/Reduce/模块/大纲、划词快捷动作与 Agent 规则，平时折叠不干扰前台。
2. **缓存与成本护栏**
   - **静动分离**：`PromptStackAssembler` 将不变的全局立场、积木栈、蓝灯世界书与静态书目背景固定在 System 前缀，绿灯世界书与动态 RAG 片段临时附加于最后一条 User 消息前（不污染落盘记录），吃满 DeepSeek 1 折前缀缓存。
   - **拆书 Reduce 预热**：`DecomposeEngine.generateDeepModules` 将公共 `chaptersText` 放入 `systemPrompt` 并采用「先发 1 个模块预热缓存，完成后并发其余模块」。
   - **收口隐性开销**：后台自动补全事件摘要（`bg_event_summary_enabled`）改为默认关闭。
   - 所有内置模板与方案包均支持「一键恢复默认」（保留自定义条目与世界书），并随 Room v24 整库自动接入 `BackupManager`。

---

### P1：书内 AI 对话升级（检索提准 + 长线追踪 + 可隐藏悬浮窗 + 陪读闭环）

#### 1. 检索、长线与成本五大升级
- **① 升级为真正的 BM25 + 向量 RRF（Reciprocal Rank Fusion）混合检索**
  - *现状缺陷*：`ChatRepositoryImpl.searchChunks()` 目前在向量就绪后完全跳过 BM25，导致人名、地名、公式符号、专有设定词的精确命中率下降。
  - *改进方案*：同时跑向量 Top-K 与 BM25 Top-K，通过 `score = 1/(k + rank_vec) + 1/(k + rank_bm25)`（`k = 60`）融合排序后再送入重排/上下文拼接。
- **② 补齐 `bge-small-zh` 查询侧官方指令前缀**
  - *现状缺陷*：`EmbeddingModel.embed()` 对文档分块和用户提问使用了完全相同的裸文本输入。
  - *改进方案*：分块入库保持裸文本（无需重算老书向量），仅在**用户提问编码**前拼接 BGE 官方检索前缀：`"为这个句子生成表示以用于检索相关文章："`。
- **③ L0 本地实体出场扫描 + 跨度分桶长线追踪路由 + 古今词桥接**
  - 自动识别「某角色/概念/伏笔的全书经历」类问题，切入 §2.3 的长线追踪路由；对史料/古籍模态自动增加「古今词桥接」查询扩展，提升文言召回。
- **④ 多轮问答静动分离与后台隐性开销收口**
  - 按 §2.4 拆分 `System Prompt`（静态背景）与 `User Message`（动态检索片段），吃满 DeepSeek 多轮前缀缓存；将后台静默 `generateEventSummaries()` 改为按需或开关触发。
- **⑤ 轻量可选「防剧透开关」（次要辅助功能）**
  - 将 `ReaderViewModel` 当前所在的 `chapterIndex / progression` 传给书内问答；用户主动开启「防剧透模式」时，仅在检索层过滤 `chunkIndex <= currentPositionChunkIndex`。**不引入复杂的跟读滚动拆书状态机**，保持架构轻盈。

#### 2. 可隐藏悬浮窗交互设计
- **严禁申请系统级 `SYSTEM_ALERT_WINDOW` 悬浮窗权限**（国产 ROM 授权繁琐、易被后台强杀且脱离阅读上下文）。
- **推荐形态**：在 `ReaderScreen` 内部实现**「边缘可吸附迷你胶囊 + 50%~75% 半屏可拖拽浮层」**（交互手感与现有流式 TTS 悬浮胶囊保持一致）：
  - 收起态：贴边半透明小图标，不挡正文翻页，AI 后台流式生成时显示微弱呼吸进度；
  - 展开态：无需离开当前书页即可连续追问，回答中的 `[引用片段]` 支持点击直接联动阅读器跳转到原文对应位置（提供「返回原阅读处」小按钮）。

#### 3. 陪读闭环
- 在 `CustomSelectionOverlay`（选词菜单）或悬浮窗顶部挂载 P0 的「划词快捷动作」胶囊；
- 支持将 AI 的某条精彩回答**一键转存为当前选区的批注（`AnnotationEntity`）**，打通「阅读疑惑 → AI 解答 → 沉淀个人笔记」闭环。

---

### P2：AI 拆书重构（5 模态分流 + 经济快拆 + 缓存对齐 Reduce + 多形态思维导图）

#### 1. 5 模态自适应与经济分析档位
- **模态自适应路由**：按 §2.2 自动识别书目结构模态——离散条目/词典/工具书默认关闭全量拆书；理工/医学教材改为提取概念/公式/机制索引表与依赖图；长线叙事与论证专著走完整打包流水线。
- **L1 极速导读档（Fast / Cheap Tier）**：
  - 结合「完整目录树 + L0 核心实体表 + 基于本地 `chunk_embeddings` 的语义/MMR 代表段抽样」（替代盲目截每章前 800 字），仅用 **2–5 次请求（约 10–20 秒）** 产出全书核心导读与阅读建议，Token 成本降低约 85%–90%。
- **L2 经济全覆盖档（动态打包 Map + 实体账本 + 原句打捞）**：
  - 按 `12,000–16,000` 字窗口动态打包相邻 4–6 短章（遇超长章则反向拆分，根治 `take(20000)` 截断），共享 `[System Prompt + 书类 + L0 实体表]` 公共前缀；
  - 要求输出紧凑结构化 JSON，同步落库 `chapter_entities` 实体-章节倒排账本，并在每包顺手打捞 0–1 句**真实原文金句/公式/关键史料**供后续筛选。
- **卷级树状 Reduce（RAPTOR 思想）+ Prefix Caching 对齐**：
  - 章节数 > 30–40 章时增加「卷/篇级归纳」中间层，防止爆上下文与中间遗忘，并天然产出「全书 → 卷 → 章」三级树供大纲/导图直接复用；
  - 严格执行 §2.4 的「固定前缀 + 1 预热后并发 + 同源模块合并为 2–3 次」，接通 `decompose_tier` 与 `decompose_reduce_model`；
  - 增加零成本代码级事实校验（核验章节引用号是否越界、提及核心实体是否存在于本地索引）。

#### 2. 读者定向拆书与多报告并存
- 启动拆书前提供可选的「我最关心的问题 / 定向视角」输入框 + P0 预设芯片（支持走 L3 检索驱动定向分析，低成本直读一手原文）；
- 数据库演进：将 `book_decomposition` 从以 `bookId` 为唯一主键演进为支持**同一本书保存多份不同视角/模式的拆书档案**（并配套结构化实体-章节索引表，需编写 Room 增量 `Migration` 并同步 `BackupManager`，严守 [../database-guide.md](../database-guide.md)）。

#### 3. 思维导图与可视化输出选型
- 考虑到手机竖屏宽度有限，传统左右放射状脑图字极小、拖拽吃力，采用**双层渲染架构**：
  1. **主力阅读态（首选落地）**：基于卷级树状 Reduce 或严格 JSON 层级树，在 App 内渲染为**「可折叠彩色层级大纲树」**，单手滑动顺畅、字号清晰，节点支持点击跳回对应章节；
  2. **全景导图与导出态**：基于同一份 JSON 树提供双指缩放/平移的 Canvas 思维导图视图，并支持一键导出为 **Markdown 大纲 / OPML（XMind & 幕布通用格式）/ 高清长图 PNG**。

---

### P3：App 级书籍管理 Agent

1. **核心定位**
   - 位于书库/全局入口的「私人藏书管家」，借助 **L0 本地画像 + L1 极速骨架** 低成本为全书库建立轻量知识卡，能够跨书检索内容、回答阅读统计、辅助整理标签与命名书架、根据心情推荐当前书库里的存书。
2. **工具集分级与安全护栏（Tool Registry）**
   - **只读工具（零风险，Agent 可自动连续调用）**：
     - `search_books`：按书名、作者、标签、格式、阅读进度、字数筛选书库；
     - `search_across_books`：跨多本书做语义 + 关键词检索（复用 `ChatRepositoryImpl` 多书 RAG 能力，适合“我书库里哪几本书提到了王阳明心学？”）；
     - `get_reading_stats`：查询本周/本月阅读时长、完读率与偏好分布；
     - `get_annotations`：跨书检索用户的划线与批注笔记。
   - **写操作工具（必须生成「变更预览确认卡」，用户点击确认后才落库）**：
     - `batch_update_tags`：批量打标签/移除标签（如“把所有刘慈欣的书加上『硬科幻』”）；
     - `create_or_update_bookshelf`：自动生成布尔表达式创建命名书架（`tag_groups`）；
     - `relate_books`：批量建立系列书/同主题关联；
     - `enrich_book_metadata`：批量生成或补全缺失简介。
   - **绝对禁区**：**永不向 Agent 开放删除书籍文件、清空数据库或覆盖备份的工具接口**。
3. **工程稳定性保障**
   - **双协议兼容**：用户可能在设置中填写不支持标准 OpenAI `tools` 字段的第三方兼容接口，需实现「原生 Function Calling + System Prompt 约束 JSON Action 回退解析」双通道；
   - **防死循环熔断**：单次用户指令最多允许 `maxToolSteps = 5` 轮工具调用，并提供随时中断按钮与单次 Token 消耗提示。

---

## 四、推荐实施节奏（按「一件事开一条新对话」拆单）

每次准备推进时，建议按以下粒度单独开一条新对话，每单均可独立打包验收与随时回退：

1. **第 1 单（P0）**：`PromptPreset` 数据层 + 管理 UI + 替换现有 4 处硬编码提示词（支持按 5 种书籍结构模态分组与恢复默认）。
2. **第 2 单（P1-a）**：本地检索与长线底座升级（BM25+向量 RRF + BGE 查询前缀 + L0 实体出场地图与跨度分桶长线追踪 + 史料古今词桥接 + 对话静动分离缓存优化 + 可选防剧透过滤 + 单元测试）。
3. **第 3 单（P1-b）**：阅读器内置可折叠 AI 悬浮窗 + 选词快捷动作 + 引用跳原文 + AI 回答一键转批注。
4. **第 4 单（P2-a）**：拆书引擎重构（5 模态分流 + L1 语义抽样极速档 + L2 动态打包 Map/原句打捞/实体账本 + 卷级树状与缓存对齐 Reduce + 定向问题与多报告 Room 迁移）。
5. **第 5 单（P2-b）**：拆书 JSON 层级树交互视图 + Canvas 缩放思维导图与 Markdown/OPML/PNG 导出。
6. **第 6 单（P3）**：全局藏书管理 Agent（L0/L1 全库轻建档 + 只读跨书检索管家 → 写操作预览确认卡）。

---

## 五、用户偏好备忘与 P3 新对话交接清单（供新对话直接开工）

### 1. 用户偏好与核心约束
- **最高优先级指标**：准确、廉价、快速。
- **阅读谱系**：极度跨学科（百万字网文、传统小说、短篇/同人、社科专著、诗歌集、科普、工具书/词典、理工/医学教材、史料原文）。
- **主力 API**：DeepSeek（`deepseek-chat` 日常主力、`deepseek-reasoner` 按需深度思考），核心省钱杠杆是 **Context Caching 前缀缓存（1 折输入）**。
- **准确度首要标准**：小说与史料最看重**跨章节长线剧情与任意角色/概念的完整经历**；防剧透仅作为**轻量可选开关**。
- **UI 约定**：功能先落地，复古馆藏风格与液态动效统一对齐已记入 [./ui-redesign-plan.md](./ui-redesign-plan.md)，后续集中打磨；交互控件保持克制统一（例如选词菜单里「问 AI」保持与复制/分享/词典一致的单个按钮，不塞杂乱胶囊条，快捷动作收敛在展开的浮层内）。

### 2. 已落地的可复用底座（当前最新分支 `feat/decompose-mindmap-export` · Room v25）
- **P0（分支 `feat/prompt-preset-center` · Commit `9e6c08c`）**：
  - `PromptPresetRepository` + 5 套内置方案包 + 10 块高密度积木 + 5 模态拆书预设（`DECOMPOSE_MODALITY_*`）；
  - 三级书籍世界书（`LorebookRepository` + `LorebookMatcher` + `DecomposeLoreImporter`，蓝灯常驻 / 绿灯触发 / 拆书一键导入）；
  - `PromptStackAssembler` 静动分离缓存对齐；`bg_event_summary_enabled` 默认关闭。
- **P1-a（分支 `feat/rag-hybrid-long-arc` · Commit `0c5e9c9`）**：
  - `domain/rag/HybridRrfFusion.kt`（BM25 + 向量 `k = 60` 真混合融合，支持权重调节）；
  - `EmbeddingModel.QUERY_INSTRUCTION_PREFIX` 与 `embedQueries()`（仅查询侧加 BGE 官方前缀，`EMBEDDING_VERSION` 维持 `2` 不重算老书向量）；
  - `domain/rag/EntityArcTracker.kt`（0 Token 本地实体出场地图 + 跨度分桶窗口抽样 + 复用世界书 `aliasMap` + `filterDecomposedChaptersForEntities`）；
  - `domain/rag/ClassicalQueryBridger.kt`（古籍/史料模态检测 + 古今词桥接词表 + `CHAT_RAG_EXPAND_CLASSICAL` 模板）；
  - `domain/rag/SpoilerFilter.kt`（按当前阅读进度过滤主书分块与章节目录，默认关闭）。
- **P1-b（分支 `feat/reader-ai-overlay` · Commits `8634731`、`550b16a`）**：
  - `ui/reader/ReaderAiFloatingOverlay.kt`（阅读器内嵌可折叠 AI 陪读浮层：右侧边缘可吸附迷你胶囊 + 42%–80% 可拖拽半屏抽屉，零 `SYSTEM_ALERT_WINDOW` 权限）；
  - `CustomSelectionOverlay.kt` 统一单按钮「问 AI」直达浮层，展开浮层内挂 P0 `SELECTION_ACTION` 快捷动作芯片；
  - `domain/rag/CitationParser.kt`（中文/阿拉伯数字章号匹配 + 短句精定位跳原文 + 「返回原阅读处」锚点 + AI 回答一键转存 `AnnotationEntity`）。
- **P2-a（分支 `feat/decompose-v2-engine` · Commit `3dc7fbf`）**：
  - `domain/decompose/BookModalityRouter.kt`（5 模态分流 + 离散条目默认 L1 保护 + 理工教材零误差索引表/依赖图）；
  - `domain/decompose/MmrRepresentativeSampler.kt`（L1 语义/MMR 代表段抽样极速导读档）；
  - `domain/decompose/DynamicMapPacker.kt` + `DecomposeJsonCodec.kt`（12k–16k 动态打包 Map + 超长章反向拆分根治 `take(20000)` + `chapter_entities` 实体账本 + 原句池打捞）；
  - `domain/decompose/VolumeTreeReducer.kt` + `DecomposeFactVerifier.kt`（>32 章卷级树状 Reduce + Prefix Caching 1 预热后并发 + 零成本事实校验）；
  - Room `v24 → v25` 无损迁移（`25.json` 已导出）：`book_decomposition` 多报告并存 + `chapter_entities` 倒排账本；接通 `decompose_tier` / `decompose_reduce_model`、`DecomposeSetupPanel` 定向视角输入与 `ChatViewModel` L2 账本联动。
- **P2-b（分支 `feat/decompose-mindmap-export`）**：
  - `domain/decompose/OutlineExporter.kt`（Markdown 完整/仅树大纲 + OPML 2.0 XML，兼容 XMind / 幕布）；
  - `domain/decompose/MindmapLayoutEngine.kt`（纯 Kotlin 无重叠左→右树排版、折叠与点击命中测试）；
  - `ui/decompose/CollapsibleOutlineTree.kt`（主力竖屏可折叠彩色大纲树，节点点击通过 `Screen.Reader(bookId, targetChapter)` 跳回阅读器对应章节）+ `MindmapCanvasView.kt`（严格 `clipToBounds()` 裁剪 + 按 `LocalDensity` 映射 `12%–500%` 双指缩放/平移/双击放大 Canvas 思维导图）；
  - `ui/decompose/MindmapPngExporter.kt` + `DecomposeExportSheet.kt`（防 OOM 高清长图 PNG 保存相册 + SAF 导出 `.md` / `.opml` + 快速分享）；
  - 顺带彻底修复全应用 `VerticalScrollbar.kt` 的 `.pointerInput(Unit)` 过期闭包与不等高列表跳变问题（覆盖书库、阅读器目录、批注划线、AI 分析完整报告与目录）。
- **当前验证基线**：Room `v25`（`25.json` 已导出）、**101 条 JVM 单测（30 Suites）全绿**、`:app:lintDebug`（0 Error / 0 Fatal）、`:app:assembleRelease` 正式签名包全绿通过。

### 3. 第 6 单（P3：App 级书籍管理 Agent）新对话直接开工清单
- **建议分支**：从当前 `feat/decompose-mindmap-export` 切出新分支 `feat/librarian-agent`。
- **可直接复用的现有底座**：
  - 书籍/标签/书架/关联：`BookRepository`（`BookDao`）、`TagRepository`（`TagDao`、`tag_groups` 布尔检索表达式）、`AnnotationRepository`、`DailyReadingSessionDao` / `DailyBookReadingDao`（阅读统计）；
  - 跨书语义 + 关键词检索：`ChatRepository.searchChunks(bookIds, queries, ...)`（已升级 RRF 混合检索 + BGE 查询前缀）；
  - L0/L1 轻量建档：`BookModalityRouter`、`MmrRepresentativeSampler`、`DecomposeEngine`（`compact` L1 极速档）、`BookDecompositionDao`（`getDoneBookIds()` / `getByBookId()`）；
  - 预设规则：`PromptKeys.AGENT_LIBRARIAN_DEFAULT`、`PromptKeys.AGENT_AUTO_TAGGER`（已内置于 `DefaultPromptPresets`）与 `PromptPresetRepository`；
  - 基础设施：`DeepSeekClient`（支持 OpenAI 兼容接口）、`ApiKeyManager`、`Injector`。
- **核心交付（4 项 + 严格安全护栏）**：
  1. **Agent 工具注册表与执行引擎（纯 Kotlin 领域层 `domain/agent/`）**：
     - **只读工具（零风险，自动连续调用）**：`search_books`（按书名/作者/标签/格式/进度/字数筛选）、`search_across_books`（跨多书 RRF 语义+关键词检索）、`get_reading_stats`（本周/本月/累计阅读时长、完读率与题材分布）、`get_annotations`（跨书检索划线与批注笔记）；
     - **写操作工具（必须先生成「变更预览确认卡」，用户点击确认后才落库）**：`batch_update_tags`（批量打/删标签）、`create_or_update_bookshelf`（生成布尔表达式创建/更新命名书架 `tag_groups`）、`relate_books`（批量建立系列/同主题关联）、`enrich_book_metadata`（批量生成或补全缺失简介）；
     - **绝对禁区**：严禁注册或暴露删除书籍文件、清空数据库、覆盖备份等破坏性工具接口。
  2. **双协议兼容 + 防死循环熔断**：
     - 兼容不支持原生 OpenAI `tools` 字段的第三方兼容中转站：实现「原生 Function Calling + System Prompt 约束 JSON Action 回退解析」双通道；
     - 单次用户指令硬上限 `maxToolSteps = 5`，提供随时中断按钮与单次 Token / 步骤可视化提示。
  3. **书库/全局入口 UI（`ui/agent/LibrarianAgentScreen.kt` + `LibrarianAgentViewModel.kt`）**：
     - 在书库顶栏/全局入口挂载「藏书管家」入口（仅在 AI 助手开启时显示，保持视觉克制）；
     - 展示工具调用折叠进度条、跨书引用直达书籍详情/阅读器、以及带逐项勾选/拒绝能力的「变更预览确认卡」。
  4. **纯 Kotlin 单元测试与门禁**：
     - 覆盖工具参数解析、双协议回退解析、写操作拦截（未经确认绝不执行写库）、`maxToolSteps = 5` 熔断、布尔书架表达式校验，跑通 `:app:testDebugUnitTest`、`:app:lintDebug`、`:app:assembleRelease`。
