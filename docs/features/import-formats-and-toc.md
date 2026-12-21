# 多格式书籍兼容与「刷新目录 / 合并章节」重组机制

本文档说明 EBookReader 如何导入并兼容 **EPUB、TXT、DOCX、DOC、MOBI、AZW/AZW3、PDF、CBZ** 等格式，以及在阅读器目录里点击**「刷新章节」**或**长按「合并章节」**时，底层究竟按什么规则重新组织目录。

> 核心源码：[BookImporter.kt](../../app/src/main/java/com/ebookreader/data/importer/BookImporter.kt)、[data/importer/mobi/](../../app/src/main/java/com/ebookreader/data/importer/mobi)、[ReaderViewModel.kt](../../app/src/main/java/com/ebookreader/ui/reader/ReaderViewModel.kt)、[ReaderScreen.kt](../../app/src/main/java/com/ebookreader/ui/reader/ReaderScreen.kt)。

---

## 一、导入总入口、去重与崩溃隔离

### 1. 三种导入入口
1. **书库右上角「+」批量导入**（`OpenMultipleDocuments`）：支持多选文件，逐本导入并汇总提示「成功 / 已存在 / 失败」。
2. **其他应用「打开方式」**（`ACTION_VIEW`）：在 [AndroidManifest.xml](../../app/src/main/AndroidManifest.xml) 声明标准 MIME 及 `content://`/`file://` 扩展名兜底，由 `MainActivity.importRequests` 转发给书库执行导入。
3. **书籍详情页「更新文件」**：替换底层书籍文件、封面与总字数，保留书名、作者、简介、标签、相关书与累计阅读时长，并强制重算关键词与同作者关联。

### 2. 去重与安全守卫
- **去重规则**：提取去扩展名的主文件名 `baseName`（兼容 TXT/DOCX/MOBI 转成 EPUB 后扩展名变化），同时查数据库 `filePath`（含 `*_fixed.*`）和当前批次 `seenInBatch`，重复即跳过。
- **防闪退隔离**：`BookImporter.importFromUri()` 透传协程取消异常 `CancellationException`，其余捕获 **`Throwable`**（而非仅 `Exception`），兜住畸形文件引起的 `OutOfMemoryError` / `StackOverflowError`，保证最坏也只是提示「导入失败」，不杀进程。
- **临时文件清理**：复制失败立即删半截文件；MOBI/AZW3 转换在 `finally` 中必删原始文件；入库成功后异步触发**同作者自动关联**与**后台关键词提取**（全局串行，不阻塞阅读）。

---

## 二、各格式兼容链路总览

| 格式 | 导入后最终存储形式 | 是否保留源文件 | 渲染方式 | 刷新目录 / 合并章节 |
|---|---|---|---|---|
| **EPUB** | 兼容修复后的 `.epub`（有改动时替换原文件） | — | Readium 流式 / 固定版式 | 不支持 |
| **TXT** | 转成 EPUB3 `.epub` + `.genv` | **保留同目录 `.txt`** | Readium 流式 | **支持** |
| **DOCX** | 抽纯文本成 `.txt` → 转成 EPUB3 `.epub` | 删 `.docx`，**保留 `.txt`** | Readium 流式 | **支持** |
| **DOC** | Apache POI 抽纯文本成 `.txt` → 转 EPUB3 | 删 `.doc`，**保留 `.txt`** | Readium 流式 | **支持**（依赖 `.txt` 存在） |
| **MOBI / AZW / AZW3**（含 `.bin`/`.prc` 内容嗅探） | 自研解析器转 EPUB3 `.epub` + `.genv` | 转换后删除源文件 | Readium 流式 | 不支持 |
| **PDF** | 保留原始 `.pdf` | 原始文件 | `AndroidPdfViewer` 固定版式 | 不支持 |
| **CBZ** | 保留原始 `.cbz` | 原始文件 | Readium 固定版式 `FixedWebRendition` | 不支持 |

---

## 三、各格式兼容处理细节

### 1. EPUB 兼容性修复（8 项自动修复）
导入期由 `sanitizeEpubXhtml()` 对 ZIP 两遍扫描，有修复才生成 `*_fixed.epub` 替换原文件（保留 `mimetype` 无压缩 `STORED` 模式）：
1. **剥离不支持的 DRM**：检测到 `META-INF/encryption.xml` 含 `EncryptedKey`（如多看加密）时，跳过写入该清单及对应加密资源，避免整本书打不开；
2. **多看混淆文件名重命名**：对清单中含 `*` 或 `:` 的文件名重命名为 `id.ext`，并同步替换所有文本条目中的原始名及 `%2A`/`%3A` 引用；
3. **修复未转义 `&`**：把非合法实体的孤立 `&` 替换为 `&amp;`；
4. **非法 XML 字符清洗**：剔除 BOM、私用区、非法控制字符与孤立代理项；
5. **截断 `</html>` 尾部垃圾**：修复 Readium 严格 XHTML 解析报错 `Extra content at the end of the document`；
6. **封面 `background-image` 撑满**：注入 `html,body{height:100%;margin:0;padding:0}`；
7. **防插图撑破页面**：含 `<img>`/`<svg>` 时注入 `max-width:100%!important;max-height:95vh!important;height:auto!important`；
8. **超大图片降采样**：分辨率超过 `2000×2000` 的图片等比缩放到最长边 `2000px`（JPEG 85%）。

> **打开期补救（`SANITIZE_VERSION = 2`）**：早期旧版本导入的存量 EPUB 在打开前，会经 `ensureEpubTrailingStripped()` 幂等补跑一次 `</html>` 尾部清理（记录在 `importer_prefs` 的 `trailing_strip_v2_<path>`）。

### 2. TXT 编码、清洗与章节识别管线
1. **编码识别（`detectCharset`）**：采样前 **132 KiB**（135,168 字节）；优先识别 UTF-8 / UTF-16BE / UTF-16LE BOM；无 BOM 时依次测试 `UTF-8 / GBK / GB18030 / GB2312 / Big5`，优先选 0 乱码（`U+FFFD` 为 0）且汉字数最多者（平局 `UTF-8` 优先）。
2. **三级文本清洗**：
   - `sanitizeForXml()`：去 BOM `U+FEFF`、私用区 `0xE000..0xF8FF`、非字符与 XML 非法控制符；
   - `stripWatermark()`：检测到反字节序水印标记 `U+0A00` 时删除至该行行尾；
   - `stripGarbled()`：滑动窗口（`window = 6, threshold = 2`），任意 6 字符窗口含 ≥2 个非白名单可疑字符时整段剔除。
3. **章节识别（`BookImporter.detectChapters`）**：
   - **8 条内置正则**：
     1. `^\s*(第[零一二三四五六七八九十百千万\d]+[章节回卷部集篇])(?![\p{L}\p{N}])\s*.*$`（负向前瞻防「第一节课」误判）
     2. `(第[零一二三四五六七八九十百千万\d]+话)(?![\p{L}\p{N}])\s*.*$`（允许 `< 第2话 >` 等写法）
     3. `^\s*[Cc]hapter\s+\d+.*$`
     4. `^\s*(序章|楔子|前言|后记|尾声|番外...|附录...|终章|引子|写在前面)\s*.*$`
     5. `^\s*(Prologue|Epilogue|Preface|Foreword|Afterword|Acknowledgments?)\s*.*$`
     6. `^\s*[Pp]art\s+\d+.*$`
     7. `^\s*[Bb]ook\s+\d+.*$`
     8. `^\s*[Vv]olume\s+\d+.*$`
   - **三遍过滤**：
     - 第一遍：按行匹配，首条命中即记录；
     - 第二遍（**伪章节过滤 + 去重**）：到下一标题跨度不足 **`100` 字**视为目录页或短句丢弃；同名标题去重（保留首个满 100 字的真实章节）；
     - 第三遍（**超 30 章白名单过滤**）：若识别出 `> 30` 章，只保留包含 `章/回/卷/节/部/篇/话` 或以 `序/楔/前言/后记/尾声/番外/附录/终章/引子/Prologue/Epilogue/Chapter` 开头的标题。
4. **打包为 EPUB3**：生成 `OEBPS/nav.xhtml` + `content.opf` + `c0..cN.xhtml`，并在同目录写版本标记 `${name}.genv = "3"`（`EPUB_GEN_VERSION = 3`）。

### 3. DOCX 与 DOC
- **DOCX**：不依赖外部重型库，直接用 `ZipFile` + Android 内置 `XmlPullParser` 解析 `word/document.xml` 中的 `<p>`/`<t>` 提取段落，写成同名 UTF-8 `.txt` 后走完整 TXT→EPUB 管线，最后删除源 `.docx`（保留 `.txt`）。
- **DOC**：用 Apache POI `poi-scratchpad`（`HWPFDocument` + `WordExtractor`）抽取纯文本段落，同样写成同名 `.txt` 转 EPUB，删除源 `.doc`（保留 `.txt`）。

### 4. MOBI / AZW / AZW3（含 `.bin`/`.prc` 嗅探）
- **内容嗅探**：QQ/浏览器另存为 `.bin`/`.prc` 时，检查文件偏移 `[60..67]` 是否为 `"BOOKMOBI"`，命中即按 MOBI 导入。
- **防崩溃硬限额**：单文件 ≤ `150 MB`、解压正文 ≤ `64 MB`、HUFF/CDIC 嵌套深度 ≤ `32`、KF8 重建 ≤ `128 MB`、mobi7 DOM 展平深度 ≤ `256`；加密 DRM（`cryptoType == 2`）直接友好报错拒绝。
- **双路径分叉**：
  - **mobi7（含双核组合文件，`version < 8`）**：
    - 优先在字节层按 `<mbp:pagebreak>` 切章；自动寻找含最多 `<a filepos="...">` 的块作为内联目录块，用 `filepos` 区间映射赋予章节标题并将目录链接重写为 `c{i}.xhtml`；
    - 无 `<mbp:pagebreak>` 时按三级回退：① 复用 `BookImporter.detectChapters` 正则切分 → ② 按 `h1..h6` 切分 → ③ 单章超 `20,000` 字按 2 万字均分（优先断在块级换行处）防止翻页黑屏；
    - 抽取 JPEG/PNG/GIF 图片与封面，将 `<img recindex="N">` 改写为 `images/imageXXXXX.ext`。
  - **纯 KF8 / AZW3（`version >= 8`）**：
    - 移植 KindleUnpack 算法解析 `FDST / INDX / TAGX / CTOC / ORDT2` 骨架与碎片表重建完整 XHTML；
    - 清洗 CSS（去 `@font-face` / `duokan-*`，浅色主题下自动提亮深色强调字色），重写 `kindle:embed:` 图片与 `kindle:pos:fid:off:` 锚点，剔除可见字数 `< 20` 的空壳页。

### 5. PDF 与 CBZ
- **PDF**：不转换，由 Readium `PdfiumDocumentFactory` 抽取元数据、页数与首页封面（字数按 `totalPages × 600` 估算）；阅读时交给 `AndroidPdfViewer` 固定版式渲染，并通过构造伪 `Locator(href="/pdf", position=page+1)` 复用统一进度与书签系统。
- **CBZ**：不预处理，由 Readium 解析并自动落入固定版式渲染器 `FixedWebRendition`。

---

## 四、点击「刷新章节 / 刷新目录」后会发生什么？（完整内幕）

当你在阅读页打开目录抽屉并点击右上角「刷新章节」时，`ReaderViewModel.refreshToc()` 会按如下步骤重新组织目录：

```mermaid
flowchart TD
    A["点击「刷新章节」并确认弹窗"] --> B["读取设置页已启用的自定义正则<br/>ApiKeyManager.getEnabledChapterPatterns()"]
    B --> C{"同目录存在 .txt<br/>或格式为 TXT/DOCX？"}
    C -- 否（原生 EPUB/MOBI/PDF） --> Z["提示「仅支持 TXT/DOCX」并中止"]
    C -- 是 --> D["清空该书的隐藏/合并章节记录<br/>clearHiddenChapterTitles(bookId)<br/>（此前合并的章节会全部还原）"]
    D --> E["关闭当前 Readium Publication<br/>释放文件句柄"]
    E --> F{"同目录 .txt 是否存在？"}
    F -- 存在 --> G["直接读取同目录 .txt"]
    F -- 不存在（老版本书） --> H["reconstructSourceTxt()<br/>按 EPUB spine 倒推出文本写回 .txt"]
    G --> I["reconvertTxt() 重跑完整 TXT 清洗链<br/>+ 8 条内置正则 + 启用的用户自定义正则<br/>+ <100 字过滤 + 去重 + >30 章白名单"]
    H --> I
    I --> J["重新打包 EPUB3 原地覆写 book.filePath<br/>更新 .genv = 3"]
    J --> K["重新打开书籍 loadBook()<br/>Readium 重新解析 nav.xhtml 生成新目录<br/>（若开启繁简转换，因时间戳变新会自动重转）"]
```

### 关于「刷新章节」必须知道的 4 个关键事实
1. **目录数据来源**：数据库里的 `chapters` 表当前实际**未启用**（无 `ChapterDao`），你看到的目录完全来自 Readium 解析重新生成的 `OEBPS/nav.xhtml`。
2. **自定义正则何时生效**：首次导入 TXT/DOCX/DOC 与在阅读页点击「刷新章节」都会把内置 8 条正则与你启用的自定义正则一起运行；即使全书命中超过 30 章，用户显式启用的自定义正则命中的章节也会被无条件保留，不会被超 30 章白名单误杀。
3. **为何会提示“当前阅读位置可能丢失”**：刷新前不会清空旧的 `currentLocator`，但重分章后 `c0.xhtml, c1.xhtml...` 的章节编号整体发生位移，重新打开时按旧 `href` 恢复可能错位或回到章首。
4. **会还原之前合并过的章节**：刷新章节会先清空该书的 `hidden_chapters_${bookId}`，从头重新切分。

---

## 五、长按「合并章节」与打开时「自动版本重建」

### 1. 长按目录项「合并章节」（EPUB 原地合并，保留所有手动新建章节）
- 调用 `EpubChapterSplitter.prepareMergeWithPrevious()` + `commitMerge()` **直接在当前 `.epub` 内合并**（不再从源 `.txt` 重建，因此不会覆盖之前手动「新建标题」拆出的章节，且原生 EPUB 与 MOBI/AZW3 书也全部支持）：
  - 将目标章 `<body>` 子节点无损追加到上一章 `<body>` 末尾；
  - 从 OPF `<spine>` / `<manifest>`、EPUB3 `nav.xhtml` 与 EPUB2 `toc.ncx` 移除目标章（若含子目录项则自动提升不丢失），并原子写回 ZIP；
  - 第一章及紧接封面页的首章受保护不可合并；清理旧繁简副本与页数缓存后安全重载。

### 2. 选词「新建标题」手动拆分 / 扩充章节标题（[EpubChapterSplitter.kt](../../app/src/main/java/com/ebookreader/data/importer/EpubChapterSplitter.kt)）
在任意流式 EPUB 阅读界面长按选中文字后，点击浮动菜单中的**「新建标题」**：
1. 弹出确认框（默认以选中文字作为标题，支持微调）；
2. `EpubChapterSplitter.prepareSplit()` 定位当前章节 XHTML，支持精确 / 空白折叠 / 跨 `<p>` 与 `<br/>` 紧凑匹配，并利用当前视口进度消歧重复词（繁简视图自动反查）；
3. **自动区分两种意图**：
   - **选中位置在章节中间**：按 DOM 节点路径安全切分为前后两份合法 XHTML，原章保留前文并结束，剩余部分新建为同目录新章文件并更新 OPF + `nav.xhtml` + `toc.ncx`，重载后直跳新章首屏；
   - **选中位置在本章开头（例如将「第一章」扩充为「第一章 xxxxx」）**：直接更新当前章节 `<title>`、`nav.xhtml` 与 `toc.ncx` 中的目录标题，不产生空章节；
4. 采用两阶段原子提交（只读校验失败不关书、不丢阅读位置；写盘失败自动 `.bak` 回滚）。

### 3. 打开书时的自动重建机制（`ReaderViewModel.openPublication()`）
每次打开书时按顺序检查三件事：
1. **TXT/EPUB 生成版本检查（`EPUB_GEN_VERSION = 3`）**：如果同目录存在 `.txt`，且 `.epub` 缺失、或 `.genv` 版本不等于 `3`、或 `.txt` 修改时间晚于 `.epub`，会自动用默认规则重建 `.epub`（注意：此自动重建不带自定义正则和 `hiddenTitles`）；
2. **OpenCC 繁简转换缓存检查**：若开启 `t2s`/`s2t`，自动复用或重建 `.t2s2.epub`/`.s2t2.epub`；
3. **EPUB 尾部残留补救（`SANITIZE_VERSION = 2`）**：幂等清理历史老 EPUB 的 `</html>` 尾部残留内容。
