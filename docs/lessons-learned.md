# 踩坑与回归经验库（Lessons Learned）

本文件持续记录 EBookReader 在开发与真机测试中踩过的真实坑点、根因分析以及对应的**预防规则与自动化回归测试**。
AI 在设计新功能、写单元测试或做代码审查前，应优先对照本清单，避免在不同模块重复犯同类错误。

---

## 一、两条通用防踩坑总则（从真实反馈提炼）

### 总则 1：凡改动共享持久化资源，必做「跨功能交互矩阵」+「多步串联单测」
> **教训来源**：新增「选词新建标题」直接修改 `.epub`，而旧版「合并章节」却从源 `.txt` 全量重建 `.epub`——单独测两个功能都通过，一组合使用「合并章节」就把「新建章节」全抹掉了。

- **强制动作**：每当新增或修改任何会写 `.epub`、Room 表或 `SharedPreferences` 的功能时，**必须先列出所有同样读写该资源的其他功能**（例如针对 `.epub`：`新建标题` ↔ `合并章节` ↔ `刷新章节` ↔ `繁简转换 .t2s2/.s2t2` ↔ `页数缓存` ↔ `RAG 分块`），逐一核对是否会互相覆盖，并至少写一条**多步顺序组合单测**（如 `splitThenMergeAnotherChapter_preservesManuallySplitChapter`）。

### 总则 2：拦截边界场景前，先反问「用户是不是想做合理的相邻操作？」
> **教训来源**：用户在本章开头选中「第一章 xxxxx」点「新建标题」，其实想**扩充/重命名当前章节标题**；程序却因为“前面没正文”机械报错「选中文字已在本章开头，无需拆分」。

- **强制动作**：在给边界条件写 `throw IllegalArgumentException(...)` 之前，先站在真实读者视角问一句：**“用户为什么会在这里点这个按钮？能不能把报错转化成顺滑的预期行为？”**（如章首点「新建标题」→ 自动改为更新当前章节标题）。

---

## 二、历史真实故障与对应回归测试台账

| # | 真实故障 / 真机反馈 | 根因 | 预防规则 | 回归测试 / 门禁 |
|---|---|---|---|---|
| 1 | Android 8–14 导入 MOBI 闪退（`NoSuchMethodError`） | `MobiBytes.asciiAt` 调用了 API 35 专有 `ByteBuffer.get(offset, dst)` | 所有新功能合并前必须在本地与 CI 跑 `:app:lintDebug`（`NewApi` 检查） | Android Lint `NewApi` + `MobiParserTest` |
| 2 | `.docx/.doc/.azw/.azw3` 系统「打开方式」静默失效 | `AndroidManifest.xml` 中 `pathPattern` 缺少 `android:host="*"` | 改 Manifest 后必跑 `:app:lintDebug`（`AppLinkUrlError`） | Android Lint `AppLinkUrlError` |
| 3 | `ChatRepositoryImpl.kt` 被工具误判为二进制无法读取 | 源码字符常量中直接写入了原始 `0x00` 字节 | 控制字符一律写 `\u0000` Unicode 转义 | `AGENTS.md` 红线 #7 |
| 4 | 重排结果整体错位 1 位、丢弃第 0 段 | `rerankChunks` 给模型 0-based 编号，解析却按 1-based 减 1 | LLM 编号协议提取纯函数单测验证 | `DeepSeekClientRerankTest` |
| 5 | 重复词消歧在真机失效 & 中文目录 EPUB 拆章不跳页 | Readium 选区 `Locator` 不填 `progression`；`Url(...)` 拒收未编码中文路径 | 消费 Readium API 必须核对 `readium-kit/` 实际实现；非 ASCII 路径用 `Url.fromDecodedPath` | `EpubChapterSplitterTest`（中文目录用例） |
| 6 | 跨 `<p>` / `<br/>` 选词拆章报「未定位到文字」 | WebView 跨块选区会插入 `\n`，而纯文本拼接无空格 | 选区文本匹配保留「精确 → 空白折叠 → 无空白紧凑」三级回退 | `EpubChapterSplitterTest`（跨行用例） |
| 7 | 合并章节导致之前手动新建的章节消失 | 旧版合并章节走 `reconvertTxt` 从 `.txt` 全量重建覆盖了 `.epub` | 同资源操作统一就地原子修改（`EpubChapterSplitter.mergeChapterWithPrevious`）+ 写多步串联单测 | `EpubChapterSplitterTest.splitThenMergeAnotherChapter_preservesManuallySplitChapter` |
| 8 | 试图在章首扩充标题（`第一章` → `第一章 xxx`）被报错拦截 | 未区分“章中拆分”与“章首重命名标题”的用户意图 | 章首无前置正文时自动走 `renamedOnly` 更新当前章节标题 | `EpubChapterSplitterTest.splitChapterAtSelection_atChapterStart_renamesCurrentChapterTitleInsteadOfSplitting` |
