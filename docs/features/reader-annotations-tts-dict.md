# 阅读器渲染、页码缓存、标注、语音朗读与离线词典

本文档说明打开一本书后，阅读器内部各子系统的工作原理与关键实现细节。

---

## 一、三种渲染路径与阅读界面状态

[ReaderViewModel.kt](../../app/src/main/java/com/ebookreader/ui/reader/ReaderViewModel.kt) 根据书籍格式与 Readium 布局元数据进入不同状态（`ReaderUiState`）：

| 状态 | 适用书籍 | 底层组件 | 支持能力 |
|---|---|---|---|
| `Ready` | 流式 EPUB（含由 TXT/DOCX/DOC/MOBI/AZW3 转换生成的 EPUB） | Readium `ReflowableWebRendition`（含 `readium-kit/` 9 个定制补丁） | 字号/主题/亮度、左右翻页 & 上下滚动、繁简转换、自定义选词手柄、划线/批注、离线词典、TTS 朗读、全文搜索 |
| `FixedReady` | 固定版式 EPUB / 漫画类 | Readium `FixedWebRendition` | 翻页、复制/分享（走 `TextSelectionActionModeCallback`） |
| `PdfReady` | PDF | `AndroidPdfViewer`（`AndroidView` 嵌入） | 固定版式翻页与缩放（不支持重排/划线/字号） |

> 关于 `readium-kit/` 中的自定义选词、防黑屏、横排强制与背景透明补丁，详见 [../readium-patches.md](../readium-patches.md)。

---

## 一（续）、阅读手势、热区、亮度与三套主题

### 1. 顶栏/底栏 3 秒自动隐藏与点击热区
- **点击热区（EPUB / 固定版式 / PDF 统一）**：屏幕左右两侧固定 **`120.dp`** 宽度为翻页热区（左上一页、右下一页，不按屏幕百分比）；中间区域点击切换顶栏/底栏显示。
- **3 秒自动隐藏条件**：仅当 `isUiVisible == true` **且** 未在拖动进度条 **且** 左侧目录抽屉关闭 **且** 书签/批注/搜索/设置面板全部关闭时，开始 3,000ms 倒计时自动收起；顶栏隐藏时左上角以浅灰小字显示当前章节名（最多 2 行）。
- **目录抽屉手势保护**：PDF 收起态与文字选择态禁用从左缘滑出目录，防止与翻页或拖手柄冲突。

### 2. 亮度调节（20%–100%）
- **实现方式**：未修改系统窗口亮度，而是在阅读内容上方叠加全屏半透明黑色遮罩 `Color.Black.copy(alpha = 1.0f - brightness)`（透明度 `0.0..0.8`，默认 `1.0f` 无遮罩），持久化于 `reader_prefs` 的 `reader_brightness`。

### 3. 三套阅读主题色值（持久化于 `reader_prefs` 的 `reader_theme`）
流式 EPUB 均设置 `overridePublisherColors = false`（保留书籍自带彩色强调字）并锁定横排 LTR：

| 主题 | 重排 EPUB 正文色 / 背景色 | 设置面板色块 | PDF 背景色 |
|---|---|---|---|
| **默认**（`default`） | 默认白底近黑字（不覆写） | `#FFFFFF` / `#121212` | `#FFFFFF` |
| **棕褐**（`sepia`） | 字 `#3A2D1F` / 底 `#E6D0A3`（链接 `#7A4A12`） | `#F0E2C4` / `#3A2D1F` | `#FAF4E8` |
| **暗黑**（`dark`） | 字 `#FFEFD5` / 底 `#000000`（链接 `#63CAFF`） | `#000000` / `#FFEFD5` | `#000000` |

### 4. 书内全文搜索（`performSearch`）
- 调用 Readium `publication.search(query)` 拉取全部分页命中结果；每条展示 `【章节名】前文25字「命中词」后文25字`；
- 点击结果调用 `goToLocator()`：流式阅读优先按 `textAnchor > cssSelector > htmlId > progression` 精确定位到命中词，PDF 按 `locations.position - 1` 跳页。

---

## 二、精确页码计算、缓存与字号重排恢复

### 1. 两层持久化缓存（存在 `ApiKeyManager` 的 `SharedPreferences`）
1. **章节基准位置数**（字号无关）：键 `"poscount_${book.id}"`。
   - 开书命中缓存立即显示；缺失时不阻塞开书，在 IO 线程异步调用 Readium `publication.positionsByReadingOrder()` 计算并落盘。
2. **精确排版页数**（与书 + 字号 + 屏幕宽度绑定）：键 `"pagecount_${book.id}_${fontSize.toFloat()}_${screenWidthPx}"`，保存 `Map<Int, Int>`（章节索引 → 实测页数）。
   - 每当翻到某一章时，`updatePagePosition()` 读取当前视口在章节内的跨度 `pageWidth = end - start`，算出该章精确页数 `round(1.0 / pageWidth).coerceAtLeast(1)` 并持久化。
   - **刻意不做全局比例估算**：已翻阅过的章节用实测精确页数，未翻阅过的章节保持基准 position 数，避免阅读过程中总页数来回抖动漂移。

### 2. 调整字号如何回到原阅读位置（`applyFontSize()`）
1. 改字号前先保存当前的逻辑位置 `prevLoc = ctrl?.location`（包含章节 `href` 与章内比例 `progression`，与排版字号无关）；
2. 应用新字号，同时切换到新字号对应的页数缓存键重算 `_totalPages`；
3. 在协程中等待 `delay(300)` 让 WebView 完成异步重排，再调用 `ctrl.goTo(ReflowableWebGoLocation(prevLoc.href, prevLoc.progression))` 精准滚回原处。

---

## 三、OpenCC4j 词级繁简转换

- 按书单独持久化在 `reader_prefs` 的 `"reader_conversion_${bookId}"`（`none` / `t2s` / `s2t`）。
- 切换模式时：`applyChineseConversion()` 先保存当前进度 → 关闭当前 `Publication` → 重新 `loadBook()`。
- **转换与缓存机制**（`BookImporter.convertEpubChinese()`）：
  - 在书籍同目录生成转换副本 `${原名}.t2s2.epub` 或 `.s2t2.epub`，只要原书未更新（`outFile.lastModified() >= epubFile.lastModified()`）下次直接复用缓存，不重复转换；
  - 遍历 EPUB 内所有 `.xhtml`/`.html`/`.htm`，使用 `Jsoup.parse(..., Parser.xmlParser())` 只转换非 `<script>`/`<style>` 下的 `TextNode`，读取 `node.wholeText` 完整保留原始换行与缩进，再调用 OpenCC4j（`ZhConverterUtil.toSimple()` / `toTraditional()`）做词级转换，避免「皇后→皇後」类单字误转。

---

## 四、书签、划线与批注

| 维度 | 书签（`bookmarks` 表） | 划线（`annotations` 表，`note == ""`） | 批注（`annotations` 表，`note` 非空） |
|---|---|---|---|
| 定位方式 | 整页/视口级 `locatorJson` | 选区级 `locatorJson`（含 `text{highlight,before,after}`）+ `selectedText` + 创建时 `pageIndex` | 同划线 |
| 正文高亮装饰 | 无 | 3 种样式 × 6 种颜色，通过 `controller.decorations` 实时渲染 | 同划线 |
| 样式渲染细节 | — | `HIGHLIGHT`（高光）、`UNDERLINE`（CSS `linear-gradient` 横线，抗暗黑主题覆写）、`WAVY`（内联色 SVG 波浪线） | 同划线 |
| 页码/百分比 | 按 `locatorJson` 结合当前页数缓存实时重算 | 按创建时的 `pageIndex` 与当前 `_totalPages` 计算 | 同划线 |

> 装饰合并保护：`refreshDecorations()` 会把 `"annotations"` 装饰组与 `"tts"` 朗读高亮组合并后再统一下发，防止朗读高亮冲掉用户的划线标记。

### 选词浮层、固定版式菜单与弹窗防误触设计
- **流式自定义选词浮层**（[CustomSelectionOverlay.kt](../../app/src/main/java/com/ebookreader/ui/reader/CustomSelectionOverlay.kt)）：
  - 逐行绘制半透明选区（`primary` 35% 透明度），起止圆形手柄（`22.dp`，命中半径 `24.dp`）按阅读顺序水平向外偏移 `12.dp` 避免遮挡文字，两手柄交叉后自动换向；
  - 拖动期间隐藏浮动菜单，拖动事件经 `Channel.CONFLATED` 合并节流后串行调用 `controller.extendSelectionStart/End`；
  - 浮动菜单采用 2 行 × 3 列紧凑带文字标签布局（`212.dp × 108.dp`），避让手柄优先放下方（溢出则放上方），提供**复制 / 分享 / 词典 / 划线 / 批注 / 新建标题** 6 项；点击「新建标题」可从选中文字处结束当前章节并将剩余部分新建为新章节（详见 [import-formats-and-toc.md](./import-formats-and-toc.md)）；6 种预设颜色为黄 `#FFEB3B`、绿 `#4CAF50`、蓝 `#2196F3`、粉 `#E91E63`、橙 `#FF9800`、紫 `#9C27B0`。
- **固定版式选词菜单**（[TextSelectionActionModeCallback.kt](../../app/src/main/java/com/ebookreader/ui/reader/TextSelectionActionModeCallback.kt)）：加载 `menu_text_selection.xml`，当前固定版式仅启用「复制」与「分享」。
- **书签 / 批注弹窗防误触**：两个 `ModalBottomSheet` 均锁定 `sheetGesturesEnabled = false`、`dragHandle = null`、`shouldDismissOnBackPress = false`（仅点击外部遮罩关闭）；批注/划线两页签与左侧目录抽屉均挂载自定义像素级拖动滚动条 [VerticalScrollbar.kt](../../app/src/main/java/com/ebookreader/ui/common/VerticalScrollbar.kt)。

---

## 五、语音朗读（系统 TTS + 云端合成）

```mermaid
flowchart TD
    A["点击朗读 startTts()"] --> B["直接从 EPUB ZIP 抽取当前章 HTML<br/>去标签/解码实体 → 按句切分（粘回右引号）"]
    B --> C["二分调用 JS 桥 getProgressionForTextAnchor<br/>定位当前屏幕第一句"]
    C --> D{"apiKeyManager.getTtsProvider()"}
    D -- 系统 TTS --> E["单句探测 synthesizeToFile()"]
    E -- 成功 --> F["每 6 句批合成 WAV + 拼接<br/>静音检测精修每句时间戳 → MediaPlayer 播放"]
    E -- 失败回退 --> G["TextToSpeech.speak() 逐句队列播放"]
    D -- 云端 OpenAI/MiMo --> H["首句立即合成开播 + Semaphore(3) 并发预合成后续批次<br/>裁切首尾静音 → MediaPlayer 串联续播"]
    F --> I["每 100ms 轮询播放进度 → 高亮当前句 + 自动滚屏/翻页 + 章末自动切下章"]
    H --> I
```

- **系统语音引擎**：
  - 优先采用 `synthesizeToFile()` 每 `TTS_BATCH_SIZE = 6` 句合成为 WAV 文件拼接后交给 `MediaPlayer` 播放（支持精准时间戳和更顺滑停顿）；如果部分手机引擎不支持导出文件，自动降级为 `TextToSpeech.speak()` 队列朗读。
  - **句子时间戳精修（`buildCumTimesMs`）**：先按字数比例估算每句边界，再扫描 WAV 中的 `>= 200ms` 静音段（相邻 `<= 100ms` 合并），在估计边界窗口内对齐到最靠后的静音结束点，让高亮跳转紧贴真实停顿。
- **云端语音合成**（[CloudTtsClient.kt](../../app/src/main/java/com/ebookreader/data/network/CloudTtsClient.kt)）：
  - 兼容标准 OpenAI `POST /audio/speech`（返回 WAV），并特例适配小米 MiMo（`POST /chat/completions` 解析 Base64 `audio`），429/5xx 自动重试 `3` 次；
  - 采用流式预热策略：第 1 句单独立刻合成开播，后台最多 3 路并发预合成第 2 句、头部剩余句（至第 6 句）和后续每 6 句一批，并裁剪每批首尾静音。
- **自动跟随与后台保活**：
  - 播放时每 `100ms` 同步当前句高亮；上下滚动模式在视口 30%~70% 舒适带外触发 `smoothScrollTo()`，左右翻页模式按 `floor(r / pageWidth) > currentPage` 精准翻页；
  - [TtsPlaybackService.kt](../../app/src/main/java/com/ebookreader/ui/reader/TtsPlaybackService.kt) 通过 `FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK` 维持熄屏/后台播放，并通过进程级 `TtsServiceBridge` 与 `ReaderViewModel` 双向同步通知栏暂停/继续/停止按钮。

---

## 六、离线词典查询

实现位于 [DictionaryService.kt](../../app/src/main/java/com/ebookreader/data/dictionary/DictionaryService.kt)、[MoedictParser.kt](../../app/src/main/java/com/ebookreader/data/local/MoedictParser.kt) 和 [EcdictParser.kt](../../app/src/main/java/com/ebookreader/data/local/EcdictParser.kt)：

- **纯本地、零网络请求**：查询词先截断到前 80 字符，判断是否包含汉字（`[\u4e00-\u9fff]`）：
  - **含中文 → `MoedictParser`**：懒加载 `assets/dictionaries/moedict.jsonl`（《重编国语辞典修订本》），在内存中建立约 17 万词条的「简体/繁体词头 → 原始 JSON 行」索引，命中时再解析单行 JSON（拼音、词性、释义、例句/典故）；
  - **不含中文 → `EcdictParser`**：懒加载 `assets/dictionaries/ecdict.jsonl`（ECDICT 英汉词典），建立约 7 万词条的小写词头索引，命中后解析音标与多行中文释义。
- 词典文件因体积约 49MB 未入 Git 仓库，配置方式见 [../dev-setup.md](../dev-setup.md)。

## 第 3 阶段 UI 统一（浮层语言）

- 阅读器顶/底栏、TTS 胶囊、目录抽屉拆至 `ReaderOverlays.kt`；各类 Sheet 拆至 `ReaderSheets.kt`，`ReaderScreen.kt` 仅负责装配。
- 通用抽屉/确认框：`ui/common/AppModalComponents.kt`（`AppBottomSheet` / `AppConfirmDialog`）；含 `VerticalScrollbar` 的抽屉必须 `lockGestures = true`。
- 浮层材质：`surfacePrimary` 0.94~0.96 透明度 + 0.6~0.75dp `divider` 细线 + `ArcaneIcons` 线性图标。
