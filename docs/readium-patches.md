# Readium Toolkit 定制补丁台账

本项目通过 `settings.gradle.kts` 中的 `includeBuild("readium-kit")` 以源码复合构建方式引入 Readium Kotlin Toolkit `3.3.0`。
自初始导入提交 `deff27a` 以来，共修改了 **15 个生产源码文件**。

> **重要**：修改 `readium-kit/` 中任何文件前必须先核对本文档，修改后必须同步更新本台账，并在真机上同时验证**左右翻页**与**上下滚动**两种模式。

---

## 1. 修改文件清单（相对仓库根目录）

1. `readium-kit/readium/navigators/web/internals/src/main/kotlin/org/readium/navigator/web/internals/pager/RenditionScrollState.kt`
2. `readium-kit/readium/navigators/web/internals/src/main/kotlin/org/readium/navigator/web/internals/server/WebViewServer.kt`
3. `readium-kit/readium/navigators/web/internals/src/main/kotlin/org/readium/navigator/web/internals/webapi/ReadiumCssApi.kt`
4. `readium-kit/readium/navigators/web/internals/src/main/kotlin/org/readium/navigator/web/internals/webapi/SelectionApi.kt`
5. `readium-kit/readium/navigators/web/internals/src/main/kotlin/org/readium/navigator/web/internals/webview/RelaxedWebView.kt`
6. `readium-kit/readium/navigators/web/reflowable/src/main/kotlin/org/readium/navigator/web/reflowable/ReflowableWebRendition.kt`
7. `readium-kit/readium/navigators/web/reflowable/src/main/kotlin/org/readium/navigator/web/reflowable/ReflowableWebRenditionState.kt`
8. `readium-kit/readium/navigators/web/reflowable/src/main/kotlin/org/readium/navigator/web/reflowable/css/ReadiumCssInjector.kt`
9. `readium-kit/readium/navigators/web/reflowable/src/main/kotlin/org/readium/navigator/web/reflowable/resource/ReflowableResource.kt`
10. `readium-kit/readium/navigators/web/internals/src/main/kotlin/org/readium/navigator/web/internals/webview/WebViewScrollController.kt`
11. `readium-kit/readium/navigators/web/reflowable/src/main/kotlin/org/readium/navigator/web/reflowable/ReflowableWebRenditionFactory.kt`
12. `readium-kit/readium/navigators/web/reflowable/src/main/kotlin/org/readium/navigator/web/reflowable/resource/ReflowablePagingLayoutInfo.kt`
13. `readium-kit/readium/navigators/web/reflowable/src/main/kotlin/org/readium/navigator/web/reflowable/PageTapGuard.kt`
14. `readium-kit/readium/navigators/web/internals/src/main/kotlin/org/readium/navigator/web/internals/webview/ComposableWebView.kt`
15. `readium-kit/readium/navigators/web/reflowable/src/main/kotlin/org/readium/navigator/web/reflowable/resource/ReflowableResourceState.kt`

---

## 2. 补丁模块与不可破坏不变量

### 模块 I：从分析跳章后返回原位置

- 涉及上表 1、7、9、10、14、15，以及应用层的 ReaderScreen.kt、ReaderViewModel.kt。
- 旧 WebView 延迟释放时可能清空同章节的新控制器。只有持有对应实例的回调才能释放和更新它。位置请求也按实例核对，旧请求取消或定位结束不得影响后发的同位置请求。
- 原定位分两处执行，若移动接口先就绪，后来的尺寸通知可能无法再次触发章内锚点定位。现在由同一协程等待尺寸与定位接口，保留非章首 600ms 范围轮询、1500ms 撤罩兜底和导航 5 秒超时。重新定位时停止旧翻页动画。
- 分页模式单章占满视口时，滑动和点击都须等待当前章落位。两章同时可见时保留相邻章尚未加载的吸附兜底。章内已消耗全部滑动距离时跳过邻章归位及外层滑动。此规则细化模块 G。
- 从分析打开书籍直接使用目标章和目录锚点，返回位置取开书前的进度。真机回归用长章中间页，分别从同章锚点、相邻章、相隔至少五章处返回，验证点击和滑动各只前进一页。另验单页诗集、真实章末、滚动模式、选词和字号切换。

### 模块 H：分页点按跨章保护

- 修改 ReflowableWebRendition.kt、ReflowableWebRenditionState.kt、WebViewScrollController.kt，新增 PageTapGuard.kt。
- 原来控制器缺失、布局中暂时为零的范围和动画目标到达末页都会触发跨章。分页点击只接收当前章的事件，待实际偏移到达稳定边缘才跨章。未就绪时短暂重查，超时丢弃本次点按，不推断章末。此规则替代模块 B 的分页空控制器兜底。
- 保留章内动画目标累加、滚动模式、手势翻章、选词和 go() 超时。单页章只在点击时复核范围，不延迟首屏显示。

### 模块 A：程序化选词、自定义手柄与边界修正（`05fc592`、`047a1e5`、`ab5dfc7`）
- **文件**：`ReadiumCssInjector.kt`、`RelaxedWebView.kt`、`RenditionScrollState.kt`、`SelectionApi.kt`、`ReflowableResource.kt`、`ReflowableWebRendition.kt`、`ReflowableWebRenditionState.kt`。
- **改动原因**：原生 WebView 选词在 CSS 多栏分页下跨栏闪烁、手柄拖至边缘会回滚章首（Readium #325）；现代 Chromium 已移除 `Range.expand('word')`。因此改为禁用原生选词、由应用层 Compose `CustomSelectionOverlay` 接管。
- **核心机制**：
  - `ReadiumCssInjector.withSettings()` 恒定注入 `disableSelection = true`（`user-select: none`）。
  - `RelaxedWebView` 禁用原生 `startActionMode`（返回 `null`），通过 `GestureDetector` 捕获长按并回传物理像素坐标。
  - `ReflowableWebRendition` 新增 `onSelectionChanged: (DpRect?) -> Unit` 回调；`ReflowableWebRenditionController` 暴露 `extendSelectionStart/End` 并返回 `ReflowableSelectionGeometry`（含逐行 `selectionRects` 与双端手柄矩形）。
  - `SelectionApi.kt` 用 `caretRangeFromPoint` + `Intl.Segmenter` + 几何距离 `distToRect` 实现中英文分词，用 `window.__selStart/__selEnd/__selStartRect/__selEndRect/__selBlank` 处理手柄交叉、垂直留白钳制与水平留白迟滞防抖；`getCurrentSelectionUnsafe` 绕过失效的 Hypothesis `TextRange.fromRange`，直接读取 `window.getSelection()`。
- **不可破坏不变量**：
  1. **坐标系契约**：`selectAtPoint` 接收 WebView 局部 dp 坐标（无 padding），`extendStart/End` 接收外层 `Box` dp 坐标（内部减 `paddingShift`）；返回 Kotlin 的 `DpRect` 必须先除以 `document.body.currentCSSZoom` 再加 `paddingShift`。
  2. **原生选词双保险**：`disableSelection = true` 与 `startActionMode() = null` 须同时保留，且保留 `setCustomSelectionActionModeCallback` 签名兼容固定版式路径。
  3. **禁止回退 `getCurrentSelectionUnsafe`**：不要改回旧版 Hypothesis 选区读取逻辑（注意当前 `textBefore`/`textAfter` 恒为空串）。

### 模块 B：流式翻页防黑屏、首屏进度落位与导航防死锁（`ab5dfc7`、`4d49de7`、`9d2c3ed`）
- **文件**：`RelaxedWebView.kt`、`ReflowableResource.kt`、`ReflowableWebRenditionState.kt`。
- **改动原因**：离屏预加载 WebView 的 `requestAnimationFrame` 会被 Chromium 节流，导致 `scrollController` 延迟不创建而永久黑屏；提前创建后又可能因 `maxScrollX/Y == 0` 把阅读进度钳制归零；异步解码图片后 WebView 硬件层偶发不重绘；异常章节会导致 `navigatorMutex` 死锁。
- **核心机制**：
  - `ReflowableResource` 在 WebView `onCreated` 时立即创建 `WebViewScrollController` 并绑定 `OnScrollChangeListener`。
  - 通过 `documentSized` 闸门 + 最多 2000ms（步长 20ms）轮询 `maxScrollX/Y > 0` 确保 `pendingLocation` 精准落位后再撤去占位遮罩。
  - 撤遮罩后用双 `requestAnimationFrame` 临时施加 `translateZ(0)` 强制硬件层重绘；另有 1500ms 占位兜底超时。
  - `RelaxedWebView.invokeOnWebViewUpToDate` 先注册 `setNextLayoutListener` 再调用 `requestLayout()` 消除同步布局竞态。
  - `ReflowableNavigationDelegate.go()` 用 `withTimeoutOrNull(5000L)` 防止 `navigatorMutex` 死锁；`moveForward/Backward` 在 `scrollController == null` 时回退 `pagerState.scrollToPage(currentPage ± 1)` 脱困。
- **不可破坏不变量**：
  1. `onCreated` 提前建 `scrollController` 与 `documentSized` 闸门 + `maxScroll` 轮询**必须成对存在**。
  2. 强制重绘只允许改合成层属性（`translateZ(0)`），**严禁**切 `display: none` 引发整章重排。
  3. `go()` 的 5 秒超时与取消清理 `invokeOnCancellation { cleanUp() }` 不可移除。

### 模块 C：主题背景透明、强制横排与 JS 属性转义（`4d49de7`、`9d2c3ed`）
- **文件**：`ReadiumCssInjector.kt`、`ReadiumCssApi.kt`。
- **核心机制**：
  - `<head>` 注入 `<style>html, body { background-color: transparent !important; }</style>`，支持 `overridePublisherColors = false` 时既保留书籍彩色文字又透出棕褐/暗黑底色。
  - 在 `afterCss` 之后按 `overrides["writing-mode"]` 注入 `:root, :root * { writing-mode: $wm !important; [direction: ltr !important;] }`，彻底压制繁体竖排书子元素自带的 `vertical-rl`。
  - `ReadiumCssApi.setProperties()` 对 CSS key/value 做 `\` 和 `"` 转义，避免破坏 `evaluateJavascript` 字符串拼接。
- **不可破坏不变量**：
  1. `transparent !important` 与 `afterCss` 之后的 `:root, :root *` 规则顺序不可颠倒。
  2. `escapeJsString()` 不可移除。

### 模块 D：本地 `WebViewServer` 禁止 HTML 缓存（`4d49de7`）
- **文件**：`WebViewServer.kt`（`serveResource()`）。
- **核心机制**：仅对 `mediaType?.isHtml == true` 写入 `Cache-Control: no-store`，防止更新应用或注入脚本变更后 WebView 命中旧 HTML 缓存。
- **不可破坏不变量**：只对 HTML 禁缓存，不要对图片/字体加 `no-store`，且保持 `Accept-Ranges: bytes` 分片响应逻辑。

### 模块 E：流式点按与跨章平滑翻页动画
- **文件**：`WebViewScrollController.kt`、`ReflowableWebRenditionState.kt`。
- **改动原因**：点按左右边缘翻页与跨章翻页原直接调用同步 `scrollBy` / `scrollToPage`，存在 `0ms` 生硬瞬跳感。
- **核心机制**：
  - `WebViewScrollController` 的 `moveLeft`/`moveRight`/`moveTop`/`moveBottom` 改用可随时中断的 `ValueAnimator`（`230ms`、`DecelerateInterpolator(1.6f)`），并维护 `animatedTargetX/Y` 作为 `canMove*` 与连点目标的计算基准。
  - `ReflowableNavigationDelegate.moveForward/Backward` 跨章时改为 `pagerState.animateScrollToPage(..., tween(260, FastOutSlowInEasing))`。
- **不可破坏不变量**：
  1. `scrollBy`、`scrollToMin`、`scrollToMax`、`moveToProgression` 及 `go()`（含 5s 超时）**必须保持同步逻辑不变**，以免破坏模块 B 首屏落位与手指拖拽跟手性。
  2. 连点翻页必须基于 `currentEffectiveScrollX/Y()` 累加页码，防止动画未结束时连点卡在同一页。

### 模块 F：流式开书首屏提速、削减预载 WebView 与容器 O(1) 资源查找
- **文件**：`ReflowableWebRenditionFactory.kt`、`ReflowableWebRendition.kt`、`WebViewServer.kt`。
- **改动原因**：
  1. `createRenditionState()` 原在调用方协程（主线程）同步调用 `positionsService.positionsByReadingOrder()`，千章长书需分配并复制数万个 `Locator`，且与 `ReaderViewModel` 的后台计算并发竞态；
  2. `ReflowableWebRendition` 原配置 `beyondViewportPageCount = 3`，开书/翻章瞬间同时实例化 7 个 Chromium WebView（含 7 次全量 `Jsoup.parse` CSS 注入与离屏轮询）；
  3. `WebViewServer.urlFromContainer()` 每次资源请求均对 `container.entries` 做线性扫描。
- **核心机制**：
  - `ReflowableWebRenditionFactory.createRenditionState()` 新增可选参数 `positionCounts: List<Int>? = null`（逐项 `coerceAtLeast(1)` 防 `Position(0)` 空指针），调用方传入缓存计数或首次占位后可完全跳过全书 `Locator` 构建；未传时回退至 `withContext(Dispatchers.Default)` 计算，永不阻塞主线程。
  - `ReflowableWebRendition` 将 `beyondViewportPageCount` 从 `3` 调为 `2`（兼顾开书开销与单页短章/诗集连续跨章预热）。
  - `WebViewServer` 懒构建 `normalizedEntryIndex: Map<String, Url>`（`putIfAbsent` 保留原首个匹配优先语义），将 `urlFromContainer()` 降为两次 `HashMap` O(1) 查找。

### 模块 G：单页短章/诗集 0ms 开书撤罩与跨章防滑动锁死
- **文件**：`ReflowableResource.kt`、`RenditionScrollState.kt`、`ReflowablePagingLayoutInfo.kt`。
- **改动原因**：
  1. `ReflowableResource` 原在 `onDocumentLoadedAndSizedDelegate` 中无条件轮询 `maxScrollX/Y > 0` 长达 `2000ms`；诗集等一章一页的短章 `maxScrollX` 恒为 `0`，导致每次开书或进章都被占位遮罩硬卡 `1.5–2s`。
  2. `RenditionScrollState` 在相邻章 WebView 尚未完成 `onCreated`（`scrollController == null`）时，`scrollWebviewToEdge` 返回 `false` 直接 `return available`、`consumeInWebview` 也返回 `available`，且 `ReflowablePagingLayoutInfo.visiblePageOffsets` 直接返回 `emptyList()`；一章一页高频连续跨章滑动时极易锁死无法翻页或松手半卡。
- **核心机制**：
  - `ReflowableResource` 仅当目标位置为非章首（`targetProgression > 0.001` 或锚点定位）时才轮询 `maxScrollX/Y > 0`（上限缩短至 `600ms`）；章首与单页章直接跳过轮询 `0ms` 撤除占位遮罩。
  - `RenditionScrollState` 放行 `scrollController == null` 时的跨章滑动并由 `consumeInWebview` 返回 `0f` 交给外层 `Pager` 推进。
  - `ReflowablePagingLayoutInfo.visiblePageOffsets` 在相邻页 `scrollController == null` 时按 `0` 兜底计算吸附偏移，保证松手必定吸附到整页边界。
- **不可破坏不变量**：
  1. 非章首定位（`targetProgression > 0.001` 或锚点）仍须保留 `maxScrollX/Y > 0` 短轮询，防止长章恢复阅读进度被钳制归零。
  2. `ReflowablePagingLayoutInfo` 在 `scrollController != null` 时须完全保持原有精确偏移公式不变。
- **不可破坏不变量**：
  1. `positionNumbers` 每项必须 `>= 1`，防止 `ReflowableWebPublication.positionForProgression()` 算出 `Position(0)` 触发空指针。
  2. `beyondViewportPageCount` 不可降为 `0`，否则相邻跨章翻页失去预热会产生明显闪烁。
  3. `normalizedEntryIndex` 必须保留「先匹配完整 `withoutFragment`、再回退 `removeQuery()`」两级顺序与 `putIfAbsent` 首个条目优先语义。

---

## 3. `app/` 中的强耦合点

1. `ui/reader/ReaderScreen.kt` & `ui/reader/CustomSelectionOverlay.kt`：直接依赖 `onSelectionChanged`、`extendSelectionStart/End`、`ReflowableSelectionGeometry` 与 `clearSelection()`。
2. `ui/reader/ReaderViewModel.kt`：
   - 主题配置依赖 `overridePublisherColors = false` + 透明背景注入；
   - `buildPreferences()` 锁定 `verticalText = false` + `ReadingProgression.LTR`，依赖全局横排 CSS 注入；
   - 翻页、字号重排恢复与搜索跳转依赖 `go()` 5s 超时及首屏进度落位机制。

## 4. 升级上游 Readium 时的建议流程

1. 先基于 `deff27a..HEAD` 对上述 9 个文件导出补丁参考（`git diff deff27a..HEAD -- readium-kit/`）。
2. 新建独立分支升级 `readium-kit/` 后，按模块 A→D 逐项重放并核验不变量。
3. 跑通 `:app:assembleDebug` 后在真机执行翻页/滚动双模式选词、繁体竖排书横排显示、大章节跳页与切字号恢复测试。
