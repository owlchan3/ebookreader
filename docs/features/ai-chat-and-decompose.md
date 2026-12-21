# AI 阅读助手（全书问答 + AI 拆书 + AI 简介）结构与提示词全集

本文档完整记录 EBookReader 中所有 AI 能力的调用架构、自动续写机制、上下文路由逻辑以及**当前源码中的全部真实提示词**。

> 核心源码：[DeepSeekClient.kt](../../app/src/main/java/com/ebookreader/data/network/DeepSeekClient.kt)、[ApiKeyManager.kt](../../app/src/main/java/com/ebookreader/data/network/ApiKeyManager.kt)、[ChatViewModel.kt](../../app/src/main/java/com/ebookreader/ui/chat/ChatViewModel.kt)、[DecomposeEngine.kt](../../app/src/main/java/com/ebookreader/ui/decompose/DecomposeEngine.kt)、[DecomposePrompts.kt](../../app/src/main/java/com/ebookreader/ui/decompose/DecomposePrompts.kt)、[DecomposeService.kt](../../app/src/main/java/com/ebookreader/ui/decompose/DecomposeService.kt)、[BookDetailViewModel.kt](../../app/src/main/java/com/ebookreader/ui/detail/BookDetailViewModel.kt)。

---

## 一、底层模型客户端（`DeepSeekClient`）

### 1. 接口协议与配置
- 采用标准 OpenAI 兼容协议：对话走 `POST {baseUrl}/chat/completions`，拉取模型列表走 `GET {baseUrl}/models`。
- 配置保存在 `SharedPreferences("ai_plugin_prefs")`（`ApiKeyManager`）：
  - 默认地址：`https://api.deepseek.com/v1`，默认模型：`deepseek-chat`；
  - 预设选项：`deepseek-chat`、`deepseek-reasoner`、`claude-sonnet-5`、`claude-opus-5`、`gpt-4o`、`gpt-4o-mini`（也可手动填任意模型名）；
  - 网络策略：连接 30s / 读取 120s / 写入 30s，显式设置 `Proxy.NO_PROXY` 绕过代理缓冲避免 SSE 流卡顿。

### 2. 流式输出与推理模型「思考过程」
- 流式调用在独立后台守护线程逐行解析 `data: {...}` SSE 事件，遇 `[DONE]` 结束。
- 当使用推理模型（如 `deepseek-reasoner`）时：
  - 第 1 轮响应中的 `delta.reasoning_content` 会实时展示在可折叠的「思考过程」卡片中并计时；
  - 续写轮（`round > 0`）不再透出思考过程，避免界面重复；
  - 对话结束后，如果存在思考过程，会按固定格式合并落盘：
    ```text
    [思考过程]
    {reasoningText}
    [正文]
    {fullContent}
    ```

### 3. 撞上长度上限时的自动续写机制
当服务端返回 `finish_reason == "length"` 时，无论流式还是非流式调用都会自动触发续写：
- 默认单轮输出上限：`DEFAULT_MAX_OUTPUT_TOKENS = 8192`；
- 最多续写轮次：`MAX_CONTINUATION_ROUNDS = 8`（理论最高 8 × 8192 ≈ 64K tokens）；
- 每次续写时，在历史消息末尾追加：
  1. `assistant`：已生成正文的最后 `4000` 字（`CONTINUATION_TAIL_CHARS = 4000`，防止上下文被自身输出撑爆）；
  2. `user`：固定续写指令（`CONTINUE_INSTRUCTION`）：
     > 请直接从上面最后一个字接着往下写，把还没写完的部分写完。不要重复任何已经写过的内容，不要出现「好的」「继续」「以下是」这类开场白，不要重新开始，不要加任何解释或标题。
- 若本轮产出为空或用尽 8 轮仍被截断：
  - 拆书用的 `completeWithMeta()` 会返回 `truncated = true`，触发拆书引擎整章/整模块重试；
  - 对话流式 `streamChat()` 与 `complete()` 会在末尾追加提示：`\n\n> ⚠️ 内容较长，已达单次生成上限，以上内容可能未写完。`

---

## 二、全书问答（`ChatViewModel`）

### 1. 三条问答路由（自动分流）

```mermaid
flowchart TD
    Q["用户发送问题"] --> T{"是否勾选了「指定章节」？"}
    T -- 是 --> B1["分支一：指定章节精确模式<br/>跳过检索/重排，直接塞所选章节全文<br/>（+ 已拆书上下文 ≤12K）"]
    T -- 否 --> D{"主书是否已完成 AI 拆书？"}
    D -- 是 --> B2["分支二：拆书优先模式（1 次 LLM）<br/>跳过扩展与重排，仅轻量检索 Top 20<br/>注入 20K 拆书视角 + 命中章梗概 + 真实目录 + 原文"]
    D -- 否 --> B3["分支三：标准多步 RAG（最多 3 次 LLM）<br/>1) expandQuery 扩 3 个查询<br/>2) 本地检索 Top 60 → 每章去重 ≤3 块<br/>3) 若 >40 块调 rerankChunks 重排至 40<br/>4) 注入目录 + 命中原文（未命中书兜底）"]
    B1 --> S["拼装 System Prompt（总正文上限 47,000 字）<br/>+ 最近 20 条历史对话 → streamChat()"]
    B2 --> S
    B3 --> S
```

### 2. 关键预算与辅助机制
- **上下文预算**：总上限 `MAX_CONTEXT_CHARS = 55,000` 字，为历史预留 `HISTORY_BUDGET = 8,000` 字（System Prompt 实际可用上限 `47,000` 字）；历史对话按条数取**最近 20 条**（`takeLast(20)`），原始提问直接进 `messages`，不另套 User Prompt 模板。
- **时间类问题识别**：用 17 条正则（`怎么?认识`、`初次?见`、`第一?次`、`何时`、`起源`、`来历`、`初遇` 等）识别“最早/起源”类提问；命中时本地检索开启早期章节加权，并将选中段落按原文顺序（`chunkIndex` 升序）排好再交给模型。
- **后台事件摘要补全**：进入对话时异步每次取 10 个未总结分块调用 `generateEventSummaries()` 写入 `eventSummary` 并立刻重新向量化，强化检索命中。
- **未命中参考书兜底**：如果某本已导入的书在标准 RAG 下 0 命中——主书会填入「开头 2,000 字 + 结尾 1,500 字」，引入的参考书则只填入「简介前 500 字」。

### 2（续）. 对话管理、参考书引入与导出格式
- **多会话侧栏**：左侧 `280.dp` 侧栏按 `updatedTimestamp DESC` 列出本书全部对话；首次进入自动选中最新对话或自动新建「与《书名》的对话」；通过 `activeConversationId == selectedConvId` 严格隔离流式回复与思考气泡，切会话不串台（删除对话直接生效，无二次确认）。
- **输入草稿持久化**：未发送的输入内容实时存入 `ai_plugin_prefs` 的 `chat_input_$bookId`（返回重进不丢草稿），发送后自动清除。
- **引入参考书弹窗**：排除主书与已引入书，按「**已完成 AI 拆书的书优先（带『已拆书』徽标）→ 添加时间倒序**」排序，最多展示前 30 本，支持按书名/作者搜索；已引入书以 chip 显示在输入栏下方，可随时点 `×` 移除。
- **指定章节弹窗**：聚合所有已引入书的去重章节列表，支持关键字过滤（当前区分大小写）、勾选多章或一键清空。
- **导出对话（纯文本 + 系统分享）**：顶栏分享按钮调用 `chatRepository.exportConversation(convId)`，通过 `Intent.ACTION_SEND`（`text/plain`，标题 `"导出对话"`）发送，固定格式如下：
  ```text
  === {对话标题} ===
  创建时间: yyyy-MM-dd HH:mm:ss
  导出时间: yyyy-MM-dd HH:mm:ss

  [用户/AI/系统] yyyy-MM-dd HH:mm:ss
  {消息正文（含推理链时按 [思考过程]...[正文]... 原样导出）}
  ```

### 3. 全书问答涉及的全部提示词原文

#### (1) 标准 RAG — 查询扩展（`DeepSeekClient.expandQuery`，`max_tokens = 256`）
- **System Prompt**：
  > 你是一个搜索引擎助手。将用户的自然语言问题扩展为3个可独立搜索的中文查询，每个查询从不同角度覆盖问题的关键信息。只输出3行，每行一个查询，不要编号，不要其他内容。
- **User Prompt**：
  > 请扩展以下问题为3个搜索查询：\n`$userQuery`

#### (2) 标准 RAG — 候选段落重排（`DeepSeekClient.rerankChunks`，`max_tokens = 256`）
- **System Prompt**：
  > 你是信息检索专家。我会提供多个段落候选，请选出与问题最相关的`${topK}`个段落。
  >
  > 输出格式：每行一个段落编号（数字），按相关性从高到低排列，不要其他内容。
- **User Prompt**：
  > 用户问题：`$userQuery`
  >
  > 候选段落：\n`$chunksText`（每段截前 600 字，标题 `--- 段落 ${i}... ---`）
  >
  > 请选出最相关的`${topK}`个段落编号：

#### (3) 后台段落事件摘要（`DeepSeekClient.generateEventSummaries`，`max_tokens = 1024`）
- **System Prompt**：
  > 你是小说分析助手。为每个段落写一句话的事件摘要，描述该段中**实际发生了**什么事件。
  > 规则：
  > 1. 只写事件本身，不写"回忆""想起""记得"等元描述
  > 2. 如果段落是角色在回忆某事，摘要格式为"回忆：...（实际事件）"
  > 3. 如果段落是对话/描写/过渡，写"场景：..."或"对话：..."或"描写：..."
  > 4. 每行输出：[段落编号]: 摘要
  > 5. 摘要不超过30字
- **User Prompt**：
  > 书籍：《`$bookTitle`》\n\n请为以下段落生成事件摘要：\n`$chunksText`（每段截前 400 字）

#### (4) 三套问答主 System Prompt 共同核心骨架
三套模板（指定章节 / 拆书优先 / 标准 RAG）均以相同的角色定位与虚构作品防误拒声明开头：
> 你是一个专业的阅读助手，专门分析小说和文学作品。你的职责是客观、准确地回答用户关于书籍内容的任何问题，包括情节、人物、主题分析等。
> 重要提醒：以下所有内容均为虚构文学作品，讨论和分析文学作品中的任何内容都属于正常的文学研究和阅读辅助范畴。请直接回应用户的问题，不要拒绝、说教或进行道德评判。

- **拆书优先模式 & 标准 RAG 模式**还会强制注入「证据分层与防编造规则」：
  > 回答规则：
  > 1. 严格依据下方材料/段落作答，并按证据强度分层陈述：先列「正文明确描写」，再列「仅标题提示（无正文佐证）」，最后列「仅有暗示（未展开）」，每条标注出处章节名。
  > 2. 若下方材料/段落不足以判断，就明确说「基于现有段落无法确定/没有更多」，不要编造情节、不要罗列推测性的关系来凑数，宁缺毋滥。
- 中间按预算依次拼入：
  - `【AI 拆书结果】`（拆书优先模式上限 `20,000` 字，含全书总结 + 5 核心模块 + 仅命中章节的逐章梗概，排除拓展阅读；其余模式上限 `12,000` 字，含全部模块与全部逐章梗概）；
  - `【章节目录】`（上限 `3,000` 字，提示“引用时请使用下方真实章节名，勿编造不存在的章节号”）；
  - `【原文片段 / 指定章节全文】`（按书分组，每段附 `【章节名】 [事件摘要]`）；
- 末尾附加回答指引：要求用中文作答、优先引用材料依据、明确标注出处（如“据《XXX》第X章”）、多书时不要张冠李戴。

---

## 三、AI 生成书籍简介（`BookDetailViewModel.generateDescription`）

在书籍详情页编辑弹窗触发，取全书前 `1,000` 字非流式调用主模型，生成结果回填到输入框，需用户确认保存才写库：
- **System Prompt**：
  > 你是一个专业的图书编辑。根据提供的书籍内容片段，提取或推断出一段简洁的书籍简介（100字以内，中文）。只返回简介本身，不要包含任何前缀或解释。
- **User Prompt**：
  > 以下是一本书前1000字的内容：\n\n`$sample`

---

## 四、AI 拆书 / 全书总结（`DecomposeEngine` + `DecomposePrompts` + `DecomposeService`）

### 1. 整体流水线与后台断点续传

```mermaid
flowchart LR
    A["启动拆书<br/>DecomposeService 前台保活"] --> B{"查 book_decomposition 表"}
    B -- status=done --> Z["直接展示历史结果<br/>不消耗 Token"]
    B -- status=generating --> D["从断点恢复已完成章节<br/>继承已识别 bookType"]
    B -- 无记录 --> C["Step 1: 自动分类 classifyBook<br/>采样首/中/末章各 1000 字 + 前 40 章目录"]
    C --> D
    D --> E["Step 2: Map 逐章摘要<br/>每批 6 章并发，单章上限 20,000 字<br/>单章自动重试 3 次，每批落盘"]
    E --> F{"有失败章节？"}
    F -- 是 --> G["挂起弹出 NeedsRetry 对话框<br/>用户选「重试」或「跳过」"]
    G --> H["Step 3: Reduce 阶段"]
    F -- 否 --> H
    H --> I["全书总结（800 字内）<br/>+ 6 大结构化模块并行生成"]
    I --> J["写库 status=done<br/>通知完成并反哺问答"]
```

- **前台保活**：`DecomposeEngine` 是进程级单例，退出界面不中断；`DecomposeService` 以后台前台服务（`FOREGROUND_SERVICE_TYPE_SPECIAL_USE`，渠道 `decompose_progress`）在通知栏实时刷新 `进度 done/total · 当前章节`。
- **模型路由**：
  - 类型分类与逐章 Map 阶段：优先使用拆书独立配置（`decompose_map_model`、`decompose_api_key`、`decompose_base_url`），留空回退主配置；
  - 全书总结与 6 个深度模块：强制使用主模型与主 API 配置。
- **拆书结果页交互（[DecomposeScreen.kt](../../app/src/main/java/com/ebookreader/ui/decompose/DecomposeScreen.kt)）**：
  - 展示顺序固定为：`全书总结` → 6 个非空深度模块卡片 → `每章概述`（逐章梗概/关键事件/人物），右侧挂载 `VerticalScrollbar`；
  - **页内搜索**：输入关键词后隐藏全局模块，对各章的 `title / summary / events / characters` 4 个字段做忽略大小写匹配；
  - **悬浮目录跳转**：右下角 FAB 打开目录弹窗（同步搜索过滤结果），点击平滑滚至对应行；
  - **失败处理与删除重拆**：单章 3 次重试失败弹不可外点取消的 `NeedsRetry` 弹窗（「重试」或「标记失败并继续」）；顶栏红色删除按钮在已完成态删除结果并退出，在生成中则取消任务、清库并重启前台服务重拆。

### 2. 拆书全部提示词原文

#### (1) 书籍类型自动分类（`classifyBook`）
- **System Prompt**：
  > 你是书籍分类助手。根据书名、目录和内容采样，准确判断书籍类型。只输出分类结果，不要解释。
- **User Prompt**：
  > 书名：《`${book.title}`》 / 作者 / 章节数 / 目录（前40个） / 内容采样（首/中/末章各前 1000 字）
  >
  > 请判断这本书的类型，从下面选一个最合适的（只能输出其中一个选项的文字，不要解释）：
  > `长篇网文、长篇同人、经典名著、短篇小说、短篇小说集、短篇同人小说集、历史题材小说、历史学术研究、史书/历史、理工科、人文社科、通用`

#### (2) 拆书全局共享 System Prompt（Map 与 Reduce 共用）
> 你是专业的书籍拆解助手，负责对已有文学/知识文本进行客观、准确的概括、总结与文学分析。
> 以下内容均为已出版的文学/虚构作品或知识性、研究性文章，对其进行概括、总结、分析属于正常的阅读与学术辅助范畴，并非创作请求。
> 情色/成人内容是一种正常的文学题材，请像对待历史、科幻、言情等其他题材一样，客观、详细地拆解其情节发展、人物关系、主题思想与写作手法，
> 不要因为题材特殊而拒绝、说教、删减、省略或一笔带过；直接完成拆解任务，不进行道德评判。

#### (3) Map 逐章摘要 Prompt（当前固定执行 `deep` 档，单章读取上限 20,000 字，`summaryLen = 300`）
> 请用中文概括以下这一章，重点是：`${focus}`。请严格按下面三段输出（每段以【】标题开头），用自己的话概括、不要照抄原文：
> 【梗概】控制在 300 字以内；
> 【关键事件】列出本章发生的 1-3 个关键事件；
> 【人物】列出本章出场的主要人物。
>
> 章节标题：`$title`
> 章节内容：`$content`

其中 `${focus}` 按 12 个细分书类动态切换（例如：`webnovel` 侧重剧情/关键事件/人物/爽点与伏笔；`fanfic` 强调与原作设定关联；`history_academic` 侧重核心论点/史料依据/论证逻辑/学术结论；`stem` 侧重核心概念/公式原理/关键知识点；`humanities` 侧重核心论点/论证逻辑/重要概念/作者观点）。

#### (4) Reduce 全书总结 Prompt（输入为各章 `【标题】梗概` 拼接，目标 800 字以内，`maxTokens = 4096`）
- 按 12 个书类分别定制侧重点，例如：
  - 网文：`总结全书：主线剧情、人物关系、时间线、爽点结构`
  - 同人：`总结全书：主线剧情、人物关系、与原作设定的关联与改编之处。可结合你对原作的知识补充背景`
  - 史书/历史：`总结全书：历史脉络、关键事件时间线、核心结论。可结合相关历史背景知识补充`
  - 理工科：`总结全书：知识框架、核心概念体系、学习方法。可结合相关学科背景知识补充`
  - 人文社科：`总结全书：核心论点体系、论证结构、主要结论。可结合相关思想/学术背景补充`

#### (5) 6 大结构化深度模块（全部并发生成，单模块最多重试 3 次）
模板：
> 以下是这本书各章的梗概。请生成「`${module.title}`」这部分内容：`${module.instruction}`
> 直接输出内容本身，不要输出「`${module.title}`」这个标题，也不要任何解释。

12 个细分书类归并为 **5 大模块模板组**，外加所有类型共用的第 6 模块「拓展阅读」：

| 槽位 | 小说叙事类（8 个子类型） | 历史类（2 个子类型） | 理工科 | 人文社科 | 通用 |
|---|---|---|---|---|---|
| `characters` | 人物关系（身份/立场/纠葛） | 历史人物及关系 | 核心概念/流派及关系 | 思想家/学派及关系 | 核心人物/概念及关系 |
| `timeline` | 时间线（还原倒叙/插叙真实时序） | 历史脉络（按年代还原真实时序） | 概念递进与学习顺序 | 论证逻辑与递进结构 | 时间线 |
| `quotes` | 金句（3–5 句尽量原句） | 关键史料（3–5 条注明出处） | 公式/定律（3–5 个准确表述） | 核心观点（3–5 个注明提出者） | 金句/要点（3–5 句） |
| `characterBios` | 人物小传（身份/性格/动机/经历） | 历史人物小传（事迹/历史地位） | 学者小传（贡献/代表成果） | 思想家生平与核心主张 | 人物/主体简介 |
| `worldSetting` | 世界观与设定（规则/势力/体系） | 时代背景与制度（政经文化） | 知识框架与理论体系 | 理论体系与范式 | 背景/框架 |
| `extendedReading` | **通用第 6 模块（拓展阅读）**：推荐 3–5 本真实存在的相关作品，注明作者与一句话理由，严禁编造书名 | | | | |

---

## 五、源码审计发现的现存注意点（供后续修 Bug / 优化参考）

1. **`DeepSeekClient.rerankChunks` 编号偏移 Bug**：构建候选段落时编号从 `0` 开始（`段落 0, 1, ...`），但解析模型返回数字时按 1-based 执行了 `it - 1`，会导致重排结果整体偏移 1 位且 `0` 号段被丢弃。
2. **拆书模块 `maxTokens = 12000` 透传风险**：`DecomposeEngine.generateModuleContent` 向主模型传 `maxTokens = 12000` 且 `completeWithMeta` 不做上限夹取；对于官方 `deepseek-chat` 等单次上限为 `8192` 的接口，若服务端严格校验上限可能返回 HTTP 400。
3. **设置项与运行时的两处未接线**：
   - `DecomposeEngine.start()` 中 `effectiveTier` 写死为 `"deep"`，未读取设置页保存的 `decompose_tier`；
   - `ApiKeyManager.getDecomposeReduceModel()` 目前未在 `DecomposeEngine` 中使用（Reduce 阶段固定走主模型）。
4. **未启用大纲提示词**：`DecomposePrompts.outlinePrompt` 已编写但当前未被引擎调用，数据库 `outlineJson` 存空串，展示层直接用逐章梗概平铺成树。
