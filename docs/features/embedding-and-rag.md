# 端侧 Embedding、分块索引、RAG 检索与关键词/词云机制

本文档说明 EBookReader 如何在手机本地完成**正文分块**、**ONNX 句向量计算**、**RAG 检索召回**以及**离线关键词提取与词云生成**。

> 核心源码：[EmbeddingModel.kt](../../app/src/main/java/com/ebookreader/data/ml/EmbeddingModel.kt)、[ChatRepositoryImpl.kt](../../app/src/main/java/com/ebookreader/data/repository/ChatRepositoryImpl.kt)、[KeywordExtractor.kt](../../app/src/main/java/com/ebookreader/data/ml/KeywordExtractor.kt)、[KeywordAutoGenerator.kt](../../app/src/main/java/com/ebookreader/background/KeywordAutoGenerator.kt)。

---

## 一、端侧 Embedding 模型（`EmbeddingModel`）

### 1. 模型与词表
- **模型文件**：`app/src/main/assets/ml/bge-small-zh.onnx`（约 22.9 MB，量化版 `bge-small-zh-v1.5`，可通过 `tools/download_embedding_model.ps1` 重新下载）。
- **词表文件**：`app/src/main/assets/ml/vocab.txt`（21,128 行标准中文 BERT WordPiece 词表）。
- **特殊 Token ID**：`PAD = 0`、`UNK = 100`、`CLS = 101`、`SEP = 102`；最大序列长度 `MAX_LEN = 512`。

### 2. 分词、推理、池化与归一化流程
1. **WordPiece 分词（`tokenize`）**：
   - 统一转小写；每个汉字单独切为一个 token；连续拉丁字母/数字做贪心最长匹配（后续子词加 `##` 前缀，未命中输出 `UNK`）；标点符号直接丢弃；
   - 首尾包裹 `[CLS]` 与 `[SEP]`，最长截断至 512 token，批内按最长样本做 `0` 填充并生成 `attention_mask`、`token_type_ids`。
2. **动态输出探测与池化**：
   - 初始化时喂入 `[CLS][SEP]` 探测输出张量形状（`bge-small-zh-v1.5` 运行时探测为 **512 维**）；
   - 若输出为 3D `last_hidden_state`（`[batch, seq, hidden]`），采用 **Attention-Mask 均值池化（Mean Pooling）**（包含 `[CLS]` 和 `[SEP]` 的全部有效位置求均值），而非单独取 CLS 向量。
3. **L2 归一化**：将向量除以其欧氏范数（norm `< 1e-9` 除外），归一化后两个向量的点积即为余弦相似度。
4. **查询前缀**：当前对 Query 和正文块一视同仁，**未添加** BGE 官方检索指令前缀。
5. **懒加载、并发与降级**：
   - 通过 `ChatRepositoryImpl` 的 `by lazy` 延迟到首次在 IO 线程使用时加载，不拖慢冷启动；
   - 因 ONNX `OrtSession.run` 非线程安全，所有推理调用均由 `embedMutex` 串行化；
   - 若模型缺失或加载异常，`isAvailable()` 返回 `false`，检索无感降级到纯 BM25，不会崩溃。

---

## 二、正文抽取、分块索引与向量持久化（`ChatRepositoryImpl`）

### 1. 正文抽取与章节归属（`ensureIndexed`）
- **格式判定**：优先按磁盘真实扩展名判定（TXT/DOCX/MOBI 导入后实际已转为 EPUB），再回退数据库 `format`。
- **EPUB 章节抽取**：优先通过 Readium 展平 `tableOfContents` 逐章抽正文；失败时手动解析 OPF 的 EPUB3 `nav` 或 EPUB2 `ncx`。若按目录抽出的总字数不足全书一半（`< fullText.length / 2`），自动回退为整本单章，防止漏正文。
- **TXT / PDF**：TXT 按 BOM + 128 KB 采样多编码检测（`GBK`/`GB18030`/`GB2312`/`UTF-8`/`Big5`/`windows-1252`）+ 坏字符复核；PDF 通过 Readium Pdfium 读取前 500 节；非 EPUB 复用 `BookImporter.detectChapters()` 划分章节归属。

### 2. 分块规则与失效策略
- **核心参数**：`CHUNK_SIZE = 1200` 字、`CHUNK_OVERLAP = 200` 字、步长 `1000` 字。
- **两段式切分**：
  1. 先按空行（`\n{2,}`）拆段落，用 `smartSplit` 贪心合并段落至不超过 `1000` 字；
  2. 对单段超过 `1000` 字的再做滑窗切分（每次取 `1200` 字、前进 `1000` 字，段内重叠 `200` 字）。
- **两级失效机制**：
  - 全局算法版本 `CHUNK_INDEX_VERSION = 7`（存于 `chunk_index_meta`）：升级版本号会清空所有 `book_chunks`（级联清空 `chunk_embeddings`）统一重建；
  - 单书文件时间戳：校验 `file.lastModified()`，未变化直接复用现有索引。

### 3. 向量入库与增量重嵌入（`ensureEmbedded` / `reembedChunks`）
- 存入 Room 表 `chunk_embeddings`（外键级联 `book_chunks.id`），Float32 按**小端序（Little-Endian）**序列化为 `BLOB`；版本号 `EMBEDDING_VERSION = 2`。
- **送入向量模型的拼接文本**：`"$chapterTitle $eventSummary $content"`（将章节标题与事件摘要一起编入语义向量）。
- **增量批处理**：每批 `32` 块增量补算未向量化分块；若某批整体失败，降级为逐块重试（连续失败 `>= 2` 次则跳过该批剩余块防卡死）。
- **事件摘要回填**：当后台生成新的 LLM `eventSummary` 后，立即调用 `reembedChunks()` 覆盖更新对应分块的向量。

---

## 三、RAG 检索管线（`searchChunks`）

```mermaid
flowchart TD
    A["searchChunks(bookIds, queries, topK, preferEarlier)"] --> B{"embeddingsReady(bookIds)？<br/>模型可用 且 已向量化分块 ≥ 90%"}
    B -- 是 --> C["稠密向量检索 vectorScore<br/>每条 query 算余弦点积<br/>多查询取 Max"]
    B -- 否 --> D["BM25 倒排检索 bm25Score<br/>k1=1.2, b=0.75，中文 1-gram+2-gram<br/>eventSummary×3 与 content 取 Max"]
    C --> E["后处理 1：回忆/倒叙惩罚 ×0.5<br/>命中 17 个回忆标记词降权"]
    D --> E
    E --> F["后处理 2：时间类问题早期加成<br/>score × (1 + 0.4 × (1 - posRatio))"]
    F --> G["后处理 3：每书每 3 块 1 窗口去重 → 取 Top-K<br/>若不足上限则补 ±1 相邻上下文块"]
```

> **重要实现事实**：当前 `searchChunks()` 采用的是**向量与 BM25 二选一互斥切换**（已向量化比例 `>= 90%` 且模型可用时走纯稠密向量，否则走纯 BM25），**并非** RRF 或加权混合融合。

### BM25 回退打分细节（`Bm25Index`）
- 参数：`k1 = 1.2`、`b = 0.75`，Lucene 风格非负 IDF：$\text{IDF}(t) = \ln\left(\frac{N - df + 0.5}{df + 0.5} + 1\right)$。
- 中文分词：同时生成 **2-gram 二字词**与 **1-gram 单字**；英文/数字按整词小写。
- 双字段索引：分别对 `content` 与 `eventSummary` 建内存倒排索引，`eventSummary` 分数乘 `3.0`，跨字段与跨查询均取最大值（`Max`）。

### 与 `book_decomposition`（拆书）的配合
拆书结果**不参与**本地向量/BM25 检索打分，而是由上层 `ChatViewModel` 在组织 Prompt 时合并（详见 [ai-chat-and-decompose.md](./ai-chat-and-decompose.md)）：主书已完成拆书时，直接跳过 LLM 查询扩展与 LLM 重排，只用本地检索 Top 20 搭配 20,000 字拆书全书视角作答。

---

## 四、离线关键词提取与词云（`KeywordExtractor` + `KeywordAutoGenerator`）

### 1. 词典资产使用清单（`assets/ml/`）
- **实际使用（7 个）**：
  - `jieba_dict.txt`（34.9 万词，DAG 分词主词典 + 词性）与 `custom_dict.txt`（自定义补充词典）
  - `jieba_idf.txt`（27 万词主 IDF 表）与 `thuocl.txt`（14.2 万词清华词库，次级 IDF 兜底 + 词典外高频专名补录）
  - `zh_func.txt`（2.4 万功能词过滤）、`zh_idiom.txt`（4.5 万成语过滤）、`zh_surname.txt`（467 个单复姓，人名锚点）
  - 另配合代码内硬编码的约 230+ `STOPWORDS`、`FUNC_CHARS` 及动作尾字过滤表。
- **历史遗留未引用资产（4 个）**：`zh_freq.txt`、`baidu_stopwords.txt`、`hit_stopwords.txt`、`scu_stopwords.txt` 当前未被任何 Kotlin 代码引用。

### 2. 五阶段提取算法（全部流式分页处理，每页 200 块，自动繁转简）
1. **阶段 1 — 分词与布隆过滤流式 N-gram**：
   - jieba 等价 DAG + DP 分词（最大词长 8）；
   - 对 2–6 字 CJK 串使用 **3 枚布隆过滤器**压内存：疑似姓氏名第 2 次出现即计频，普通 n-gram 第 3 次出现才计频，总表上限 `1,500,000` 条防超长书 OOM。
2. **阶段 2 — 三路候选 + 三步去碎片**：
   - **A 词典词**：频次 `>= 3` 且词性属于 `n/nr/ns/nt/nz/vn/v/a/an`；
   - **B 未登录新词发现**：结合最小凝固度（PMI：`>= 3.0`，`X之Y` 放宽至 `2.0`）与二次扫描左右信息熵（`min(H_left, H_right) >= 1.5`；姓氏名频次放宽至 `>= 2` 并校验左邻多样性）；
   - **C THUOCL 补录**：命中清华词库的词典外高频专名；
   - 严格按顺序清理三类碎片：`姓名+动词尾字`（如 `薛牧来` ⊂ `薛牧`）→ `真子串与前后缀碎片` → `拆出的人名后缀`（如 `无涯` ⊂ `蔺无涯`）。
3. **阶段 3 — TF-IDF × 词性加权**：
   - $\text{score}(t) = f(t) \times \text{IDF}(t) \times w_{\text{pos}}$（三级 IDF：`jieba_idf` → `thuocl` 估算 → 中位数 `medianIdf`；词性权重：名词/专名/新词 `1.0`、动名词 `0.85`、形容词 `0.6`、动词 `0.2`）。
4. **阶段 4 — MMR 去冗余与归一化**：
   - MMR 贪心选出 `TOP_N = 50` 个（`MMR_LAMBDA = 0.6`，子串包含惩罚），最终线性归一化到 `[0.05, 1.0]` 存入 `book_keywords` 表供详情页词云与推荐系统使用。

### 3. 后台调度机制（`KeywordAutoGenerator`）
- 进程级单例 + 全局 `Mutex` 串行化（一次只算一本书，不抢占阅读流畅度），捕获 `OutOfMemoryError` 自动 `System.gc()` 不闪退；
- 新书导入后自动异步触发（幂等：已有关键词即跳过）；在书籍详情页点「重新生成」或「更新文件」时会传 `forceReindex = true` 强制删块重算。
