package com.ebookreader.ui.reader

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.Text
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.DpRect
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.zIndex
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.viewmodel.compose.viewModel
import com.ebookreader.di.Injector
import com.ebookreader.domain.model.PromptCategory
import com.ebookreader.ui.chat.ChatViewModel
import com.ebookreader.ui.common.AppConfirmDialog
import com.ebookreader.ui.common.readerPaperTextureOverlay
import com.ebookreader.ui.theme.EBookTheme
import java.io.File
import kotlin.math.roundToInt
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.consumeAsFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import org.readium.navigator.common.InputListener
import org.readium.navigator.common.TapContext
import org.readium.navigator.common.TapEvent
import org.readium.navigator.common.defaultInputListener
import org.readium.navigator.web.fixedlayout.FixedWebRendition
import org.readium.navigator.web.reflowable.ReflowableWebRendition
import org.readium.r2.shared.ExperimentalReadiumApi
import org.readium.r2.shared.publication.Locator

private fun copyToClipboard(context: Context, text: String) {
    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    cm.setPrimaryClip(ClipData.newPlainText("selection", text))
}

private fun shareText(context: Context, text: String) {
    val intent = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_TEXT, text)
    }
    context.startActivity(Intent.createChooser(intent, "分享选中文字"))
}

/** A pending handle-drag extension, coalesced through [Channel.CONFLATED] in the reader screen. */
private sealed interface SelectionDragOp {
    data class ExtendStart(val offset: DpOffset) : SelectionDragOp
    data class ExtendEnd(val offset: DpOffset) : SelectionDragOp
}

@OptIn(ExperimentalReadiumApi::class)
@Composable
fun ReaderScreen(
    bookId: Long,
    onBack: () -> Unit,
    onChatClick: () -> Unit = {},
    targetChapter: String = "",
    viewModel: ReaderViewModel = viewModel(),
) {
    LaunchedEffect(bookId) { viewModel.loadBook(bookId) }

    // 回到阅读页时重置计时起点，避免聊天等停留时间被算进阅读时长；
    // 离开阅读页（后台/返回）时立刻结算本次阅读时长，避免切到后台这段时间被漏记导致统计偏短。
    LifecycleResumeEffect(Unit) {
        viewModel.onScreenResume()
        onPauseOrDispose { viewModel.saveProgress() }
    }

    val book by viewModel.book.collectAsState()
    val uiState by viewModel.uiState.collectAsState()
    val context = LocalContext.current

    // P2-b: 从拆书大纲树/思维导图节点点击跳转至指定章节（待控制器就绪后触发一次，并保留「返回原阅读处」锚点）
    var handledInitialChapterJump by remember(bookId, targetChapter) { mutableStateOf(false) }
    LaunchedEffect(uiState, targetChapter, handledInitialChapterJump) {
        if (targetChapter.isBlank() || handledInitialChapterJump) return@LaunchedEffect
        val readyForJump = (uiState is ReaderUiState.Ready && (uiState as ReaderUiState.Ready).controller != null) ||
            uiState is ReaderUiState.PdfReady
        if (readyForJump) {
            handledInitialChapterJump = true
            viewModel.jumpToCitation(
                target = com.ebookreader.domain.rag.CitationTarget(
                    label = targetChapter,
                    chapterTitle = targetChapter,
                    excerpt = "",
                    chunkIndex = -1,
                ),
                onFeedback = { msg ->
                    android.widget.Toast.makeText(context, msg, android.widget.Toast.LENGTH_SHORT).show()
                },
            )
        }
    }
    val bookmarks by viewModel.bookmarks.collectAsState()
    val annotations by viewModel.annotations.collectAsState()
    val pendingHighlight by viewModel.pendingHighlight.collectAsState()
    val pendingAnnotation by viewModel.pendingAnnotation.collectAsState()
    val pendingChapterSplit by viewModel.pendingChapterSplit.collectAsState()
    val lookupState by viewModel.lookupState.collectAsState()
    val pageLabel by viewModel.currentPageLabel.collectAsState()
    val currentPageIndex by viewModel.currentPageIndex.collectAsState()
    val totalPages by viewModel.totalPages.collectAsState()
    val tocItems by viewModel.tocItems.collectAsState()
    val currentChapterTitle by viewModel.currentChapterTitle.collectAsState()
    val currentChapterIndex by viewModel.currentChapterIndex.collectAsState()
    val fontSize by viewModel.fontSize.collectAsState()
    val themeKey by viewModel.themeKey.collectAsState()
    val scrollMode by viewModel.scrollMode.collectAsState()
    val pageTurnMode by viewModel.pageTurnMode.collectAsState()
    val brightness by viewModel.brightness.collectAsState()
    val chineseConversion by viewModel.chineseConversion.collectAsState()
    val searchQuery by viewModel.searchQuery.collectAsState()
    val searchResults by viewModel.searchResults.collectAsState()
    val isSearching by viewModel.isSearching.collectAsState()
    val isRefreshingToc by viewModel.isRefreshingToc.collectAsState()
    val tocRefreshMessage by viewModel.tocRefreshMessage.collectAsState()
    val ttsState by viewModel.ttsState.collectAsState()
    val ttsSynthesisProgress by viewModel.ttsSynthesisProgress.collectAsState()
    val returnReadingAnchor by viewModel.returnReadingAnchor.collectAsState()
    val scope = rememberCoroutineScope()

    val aiEnabled = remember { Injector.apiKeyManager().isEnabled() }
    var aiOverlayMode by remember(bookId) { mutableStateOf(ReaderAiOverlayMode.HIDDEN) }
    var aiSelectionAnchor by remember(bookId) { mutableStateOf<AiSelectionAnchor?>(null) }
    var aiInitialized by remember(bookId) { mutableStateOf(false) }
    val aiChatViewModel: ChatViewModel = viewModel(key = "reader_ai_chat_$bookId")
    LaunchedEffect(aiInitialized, bookId, aiEnabled) {
        if (aiEnabled && aiInitialized) {
            aiChatViewModel.init(bookId)
        }
    }
    LaunchedEffect(aiOverlayMode) {
        if (aiOverlayMode == ReaderAiOverlayMode.EXPANDED) {
            viewModel.prioritizeIndexing()
        }
    }
    val selectionActionPresets by remember(aiEnabled) {
        if (aiEnabled) {
            Injector.promptPresetRepository().observeAll().map { list ->
                list.filter { it.category == PromptCategory.SELECTION_ACTION && it.isEnabled }
                    .sortedBy { it.sortOrder }
            }
        } else {
            flowOf(emptyList())
        }
    }.collectAsState(initial = emptyList())

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { /* no-op */ }

    fun startTtsWithNotificationPermission() {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
        viewModel.toggleTtsPlayPause()
    }

    var isUiVisible by remember { mutableStateOf(false) }
    var showBookmarksSheet by remember { mutableStateOf(false) }
    var showAnnotationsSheet by remember { mutableStateOf(false) }
    var showSearchSheet by remember { mutableStateOf(false) }
    var showSettingsSheet by remember { mutableStateOf(false) }
    var sliderPosition by remember { mutableFloatStateOf(0f) }
    var isDraggingProgress by remember { mutableStateOf(false) }
    var isSelecting by remember { mutableStateOf(false) }

    var showRefreshTocDialog by remember { mutableStateOf(false) }
    var showDeleteChapterDialog by remember { mutableStateOf<TocItem?>(null) }

    var ttsOffsetX by remember { mutableStateOf(0f) }
    var ttsOffsetY by remember { mutableStateOf(0f) }
    var ttsMinimized by remember { mutableStateOf(false) }

    LaunchedEffect(ttsState) {
        if (ttsState is TtsPlaybackState.Idle) {
            ttsOffsetX = 0f
            ttsOffsetY = 0f
            ttsMinimized = false
        }
    }

    val drawerState = rememberDrawerState(initialValue = DrawerValue.Closed)
    val tocListState = rememberLazyListState()

    val currentTocIndex = if (currentChapterIndex >= 0) {
        var result = -1
        for ((i, item) in tocItems.withIndex()) {
            if (item.readingOrderIndex in 0..currentChapterIndex) result = i
        }
        result
    } else -1

    LaunchedEffect(drawerState.isOpen, currentTocIndex) {
        if (drawerState.isOpen && currentTocIndex >= 0) {
            tocListState.animateScrollToItem(currentTocIndex)
        }
    }

    LaunchedEffect(isUiVisible, isDraggingProgress, drawerState.isOpen, showBookmarksSheet, showAnnotationsSheet, showSearchSheet, showSettingsSheet, aiOverlayMode) {
        val panelOpen = showBookmarksSheet || showAnnotationsSheet || showSearchSheet || showSettingsSheet ||
            aiOverlayMode == ReaderAiOverlayMode.EXPANDED
        if (isUiVisible && !isDraggingProgress && !drawerState.isOpen && !panelOpen) {
            delay(3000)
            isUiVisible = false
        }
    }

    LaunchedEffect(tocRefreshMessage) {
        tocRefreshMessage?.let { msg ->
            Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
            viewModel.clearRefreshMessage()
        }
    }

    LaunchedEffect(currentPageIndex, totalPages) {
        if (totalPages > 1) {
            sliderPosition = currentPageIndex.toFloat() / (totalPages - 1).coerceAtLeast(1)
        }
    }

    ModalNavigationDrawer(
        drawerState = drawerState,
        gesturesEnabled = (uiState !is ReaderUiState.PdfReady && !isSelecting) || drawerState.isOpen,
        drawerContent = {
            ReaderTocDrawerContent(
                tocItems = tocItems,
                currentTocIndex = currentTocIndex,
                isRefreshingToc = isRefreshingToc,
                tocListState = tocListState,
                onRefreshClick = { showRefreshTocDialog = true },
                onSelectChapter = { item ->
                    viewModel.goToTocItem(item.href)
                    scope.launch { drawerState.close() }
                },
                onLongPressChapter = { item ->
                    showDeleteChapterDialog = item
                },
                onScrollToPosition = { index, offset ->
                    scope.launch { tocListState.scrollToItem(index, offset) }
                },
            )
        },
    ) {
        val centerTapListener = remember {
            object : InputListener {
                override fun onTap(event: TapEvent, context: TapContext) {
                    isUiVisible = !isUiVisible
                }
            }
        }

        val readerSurfaceColor = when (themeKey) {
            "sepia" -> Color(0xFFEFE3CC)
            "sage" -> Color(0xFFE4ECE6)
            "dark" -> Color(0xFF181614)
            else -> Color(0xFFFAF6EE)
        }
        // 物理书脊 3D 翻开 / 合上动效控制器：
        // 打开时先在合拢书封背后悄悄完成 EPUB IO 与 WebView 首帧挂载，随后绕左侧书脊平滑翻开；
        // 关闭时（系统返回手势或顶栏返回键）先将书封平滑向右翻回合上，再无缝退回书架/详情页。
        val bookOpenProgress = remember(bookId) { Animatable(0f) }
        var isClosingBook by remember(bookId) { mutableStateOf(false) }
        val contentReady = uiState !is ReaderUiState.Loading
        val latestContentReady by rememberUpdatedState(contentReady)

        LaunchedEffect(bookId) {
            // Phase A：指尖轻掀纸页右角（0 -> 0.05，55ms），在柔纸背后悄悄放行 EPUB IO 与 WebView 首帧挂载
            bookOpenProgress.animateTo(
                targetValue = 0.05f,
                animationSpec = tween(durationMillis = 55, easing = FastOutSlowInEasing),
            )
            // 最多等 160ms 让快书完成首帧挂载后再轻柔翻过，掩盖卡顿且不拖泥带水
            var waited = 0L
            while (!latestContentReady && waited < 160L) {
                delay(16L)
                waited += 16L
            }
            if (!isClosingBook) {
                // Phase B：像翻过一片薄纸一样轻盈柔滑地从右向左滑过（0.05 -> 1.0，360ms）
                bookOpenProgress.animateTo(
                    targetValue = 1f,
                    animationSpec = tween(
                        durationMillis = 360,
                        easing = CubicBezierEasing(0.22f, 0.14f, 0.18f, 1.0f),
                    ),
                )
            }
        }

        val triggerCloseBook: () -> Unit = {
            if (!isClosingBook) {
                isClosingBook = true
                isUiVisible = false
                aiOverlayMode = ReaderAiOverlayMode.HIDDEN
                viewModel.saveProgress()
                scope.launch {
                    // 轻柔地将一片纸页自左向右拂回盖合（290ms），落地后淡出回书架/详情页
                    bookOpenProgress.animateTo(
                        targetValue = 0f,
                        animationSpec = tween(
                            durationMillis = 290,
                            easing = CubicBezierEasing(0.26f, 0.08f, 0.22f, 1.0f),
                        ),
                    )
                    onBack()
                }
            }
        }

        // 拦截系统返回键/侧滑返回，播放「合上书籍」动效后再退回（目录抽屉/AI 展开面板打开时优先交由它们处理）
        BackHandler(
            enabled = !drawerState.isOpen &&
                !isClosingBook &&
                aiOverlayMode != ReaderAiOverlayMode.EXPANDED &&
                !isSelecting,
        ) {
            triggerCloseBook()
        }

        Box(Modifier.fillMaxSize().background(readerSurfaceColor)) {
            when (val state = uiState) {
                is ReaderUiState.Loading -> {
                    // 快速开书（< 280ms）不闪转圈，直接保持纸色底面静候文字落纸；仅在长书耗时加载时显示指示器
                    var showSpinner by remember(bookId) { mutableStateOf(false) }
                    LaunchedEffect(bookId) {
                        delay(280)
                        showSpinner = true
                    }
                    if (showSpinner) {
                        CircularProgressIndicator(
                            modifier = Modifier.align(Alignment.Center),
                            color = EBookTheme.colors.accent,
                        )
                    }
                }
                is ReaderUiState.Error -> Text(
                    state.message,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.align(Alignment.Center).padding(16.dp),
                )
                is ReaderUiState.Ready -> {
                    val controller = state.controller

                    var customSelectionRect by remember(controller) { mutableStateOf<DpRect?>(null) }
                    var startHandleRect by remember(controller) { mutableStateOf<DpRect?>(null) }
                    var endHandleRect by remember(controller) { mutableStateOf<DpRect?>(null) }
                    var selectionRects by remember(controller) { mutableStateOf<List<DpRect>>(emptyList()) }
                    var selectedText by remember(controller) { mutableStateOf<String?>(null) }
                    var selectedLocator by remember(controller) { mutableStateOf<Locator?>(null) }

                    val dragChannel = remember(controller) { Channel<SelectionDragOp>(Channel.CONFLATED) }

                    LaunchedEffect(controller) {
                        dragChannel.consumeAsFlow().collect { op ->
                            val geo = when (op) {
                                is SelectionDragOp.ExtendStart -> controller?.extendSelectionStart(op.offset)
                                is SelectionDragOp.ExtendEnd -> controller?.extendSelectionEnd(op.offset)
                            }
                            if (geo != null) {
                                customSelectionRect = geo.selection.rect
                                startHandleRect = geo.startHandleRect
                                endHandleRect = geo.endHandleRect
                                selectionRects = geo.selectionRects
                                selectedText = geo.selection.text
                                selectedLocator = geo.selection.location.toLocator()
                            }
                        }
                    }

                    Box(Modifier.fillMaxSize()) {
                        ReflowableWebRendition(
                            modifier = Modifier.fillMaxSize(),
                            state = state.state,
                            inputListener = defaultInputListener(
                                controller = state.controller,
                                tapEdges = setOf(Orientation.Horizontal),
                                minimumHorizontalEdgeSize = 120.dp,
                                horizontalEdgeThresholdPercent = null,
                                fallbackListener = centerTapListener,
                            ),
                            onSelectionChanged = { rect ->
                                customSelectionRect = rect
                                isSelecting = rect != null
                                if (rect == null) {
                                    startHandleRect = null
                                    endHandleRect = null
                                    selectionRects = emptyList()
                                    selectedText = null
                                    selectedLocator = null
                                } else {
                                    val lineCenterY = rect.top + (rect.bottom - rect.top) / 2
                                    startHandleRect = DpRect(rect.left, lineCenterY, rect.left, lineCenterY)
                                    endHandleRect = DpRect(rect.right, lineCenterY, rect.right, lineCenterY)
                                    selectionRects = listOf(rect)
                                    scope.launch {
                                        val sel = controller?.currentSelection()
                                        selectedText = sel?.text
                                        selectedLocator = sel?.location?.toLocator()
                                    }
                                }
                            },
                        )

                        // 无交互细纸纹与页边暗角叠加层（直接开启，不挂载 pointerInput）
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .readerPaperTextureOverlay(themeKey),
                        )

                        // 可选「拟真翻页」手势与贝塞尔折角翻页覆层（仅在选择拟真翻页时启用，长按选词自动透传）
                        if (pageTurnMode == "curl" && !scrollMode) {
                            PageCurlOverlay(
                                controller = controller,
                                themeKey = themeKey,
                                enabled = !isSelecting &&
                                    !drawerState.isOpen &&
                                    !isClosingBook &&
                                    aiOverlayMode != ReaderAiOverlayMode.EXPANDED &&
                                    bookOpenProgress.value >= 0.99f,
                                onCenterTap = { isUiVisible = !isUiVisible },
                            )
                        }

                        customSelectionRect?.let { rect ->
                            CustomSelectionOverlay(
                                rect = rect,
                                startHandleRect = startHandleRect,
                                endHandleRect = endHandleRect,
                                selectionRects = selectionRects,
                                onCopy = {
                                    scope.launch {
                                        val live = controller?.currentSelection()?.text
                                        val text = listOfNotNull(live, selectedText).firstOrNull { it.isNotBlank() }
                                        if (!text.isNullOrBlank()) {
                                            copyToClipboard(context, text)
                                            Toast.makeText(context, "已复制", Toast.LENGTH_SHORT).show()
                                        }
                                        controller?.clearSelection()
                                    }
                                },
                                onShare = {
                                    scope.launch {
                                        val live = controller?.currentSelection()?.text
                                        val text = listOfNotNull(live, selectedText).firstOrNull { it.isNotBlank() }
                                        if (!text.isNullOrBlank()) {
                                            shareText(context, text)
                                        }
                                        controller?.clearSelection()
                                    }
                                },
                                onHighlight = {
                                    scope.launch {
                                        val sel = controller?.currentSelection()
                                        val liveText = sel?.text
                                        val liveLocator = sel?.location?.toLocator()
                                        val text = listOfNotNull(liveText, selectedText).firstOrNull { it.isNotBlank() }
                                        val locator = selectedLocator ?: liveLocator
                                        if (!text.isNullOrBlank() && locator != null) {
                                            viewModel.onHighlightRequested(text, locator)
                                        }
                                        controller?.clearSelection()
                                    }
                                },
                                onAnnotate = {
                                    scope.launch {
                                        val sel = controller?.currentSelection()
                                        val liveText = sel?.text
                                        val liveLocator = sel?.location?.toLocator()
                                        val text = listOfNotNull(liveText, selectedText).firstOrNull { it.isNotBlank() }
                                        val locator = selectedLocator ?: liveLocator
                                        if (!text.isNullOrBlank() && locator != null) {
                                            viewModel.onAnnotateRequested(text, locator)
                                        }
                                        controller?.clearSelection()
                                    }
                                },
                                onDictionary = {
                                    scope.launch {
                                        val live = controller?.currentSelection()?.text
                                        val text = listOfNotNull(live, selectedText).firstOrNull { it.isNotBlank() }
                                        controller?.clearSelection()
                                        if (!text.isNullOrBlank()) {
                                            viewModel.onLookupRequested(text)
                                        }
                                    }
                                },
                                onNewChapterTitle = {
                                    scope.launch {
                                        val sel = controller?.currentSelection()
                                        val liveText = sel?.text
                                        val liveLocator = sel?.location?.toLocator()
                                        val text = listOfNotNull(liveText, selectedText).firstOrNull { it.isNotBlank() }
                                        val locator = liveLocator ?: selectedLocator
                                        controller?.clearSelection()
                                        if (!text.isNullOrBlank() && locator != null) {
                                            viewModel.onNewChapterTitleRequested(text, locator)
                                        }
                                    }
                                },
                                onDismiss = {
                                    controller?.clearSelection()
                                    customSelectionRect = null
                                    isSelecting = false
                                },
                                onExtendStart = { offset ->
                                    dragChannel.trySend(SelectionDragOp.ExtendStart(offset))
                                },
                                onExtendEnd = { offset ->
                                    dragChannel.trySend(SelectionDragOp.ExtendEnd(offset))
                                },
                                aiEnabled = aiEnabled,
                                onAskAi = {
                                    scope.launch {
                                        val sel = controller?.currentSelection()
                                        val text = listOfNotNull(sel?.text, selectedText).firstOrNull { it.isNotBlank() }
                                        val locator = sel?.location?.toLocator() ?: selectedLocator
                                        controller?.clearSelection()
                                        if (!text.isNullOrBlank() && locator != null) {
                                            aiSelectionAnchor = AiSelectionAnchor(
                                                text = text,
                                                locator = locator,
                                                pageIndex = currentPageIndex,
                                                chapterTitle = currentChapterTitle,
                                            )
                                            aiInitialized = true
                                            aiChatViewModel.init(bookId)
                                            aiOverlayMode = ReaderAiOverlayMode.EXPANDED
                                            isUiVisible = false
                                        }
                                    }
                                },
                            )
                        }
                    }
                }
                is ReaderUiState.FixedReady -> {
                    val controller = state.fixedState.controller
                    val selectionActionMode = remember(controller) {
                        controller?.let { TextSelectionActionModeCallback(context, it, scope) }
                    }
                    Box(Modifier.fillMaxSize()) {
                        FixedWebRendition(
                            modifier = Modifier.fillMaxSize(),
                            state = state.fixedState,
                            inputListener = defaultInputListener(
                                controller = state.fixedState.controller,
                                tapEdges = setOf(Orientation.Horizontal),
                                minimumHorizontalEdgeSize = 120.dp,
                                horizontalEdgeThresholdPercent = null,
                                fallbackListener = centerTapListener,
                            ),
                            textSelectionActionModeCallback = selectionActionMode,
                        )
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .readerPaperTextureOverlay(themeKey),
                        )
                    }
                }
                is ReaderUiState.PdfReady -> {
                    val pdfPage by viewModel.pdfPage.collectAsState()
                    val pdfBackground = when (themeKey) {
                        "sepia" -> android.graphics.Color.parseColor("#EFE3CC")
                        "sage" -> android.graphics.Color.parseColor("#E4ECE6")
                        "dark" -> android.graphics.Color.parseColor("#181614")
                        else -> android.graphics.Color.parseColor("#FAF6EE")
                    }
                    key(scrollMode) {
                        Box(Modifier.fillMaxSize()) {
                            AndroidView(
                                factory = { ctx ->
                                    val initialPage = book?.currentPage ?: 0
                                    val pdfView = com.github.barteksc.pdfviewer.PDFView(ctx, null)
                                    pdfView.setBackgroundColor(pdfBackground)
                                    pdfView.fromFile(File(state.filePath))
                                        .defaultPage(initialPage)
                                        .onLoad { _ -> pdfView.jumpTo(initialPage, false) }
                                        .onPageChange { page, count ->
                                            viewModel.onPdfPageChanged(page, count)
                                        }
                                        .onTap { e ->
                                            if (drawerState.isOpen) {
                                                scope.launch { drawerState.close() }
                                            } else {
                                                val density = pdfView.resources.displayMetrics.density
                                                val xDp = e.x / density
                                                when {
                                                    xDp < 120f -> viewModel.goToPdfPage(pdfPage - 1)
                                                    xDp > pdfView.width / density - 120f -> viewModel.goToPdfPage(pdfPage + 1)
                                                    else -> isUiVisible = !isUiVisible
                                                }
                                            }
                                            true
                                        }
                                        .pageFitPolicy(com.github.barteksc.pdfviewer.util.FitPolicy.BOTH)
                                        .swipeHorizontal(!scrollMode)
                                        .enableSwipe(true)
                                        .spacing(0)
                                        .load()
                                    pdfView
                                },
                                update = { pdfView ->
                                    if (pdfView.currentPage != pdfPage) {
                                        pdfView.jumpTo(pdfPage, true)
                                    }
                                    pdfView.setBackgroundColor(pdfBackground)
                                },
                                modifier = Modifier.fillMaxSize(),
                            )
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .readerPaperTextureOverlay(themeKey),
                            )
                        }
                    }
                }
            }

            // 物理书脊 3D 翻开 / 合上覆层（仅在开关书瞬间存在，展开完毕后零开销移出）
            if (bookOpenProgress.value < 0.998f) {
                BookOpenCloseOverlay(
                    openProgress = bookOpenProgress.value,
                    title = book?.title.orEmpty(),
                    author = book?.author.orEmpty(),
                    themeKey = themeKey,
                    modifier = Modifier.zIndex(10f),
                )
            }

            // 亮度遮罩（亮度 < 1 时叠加半透明黑色）
            if (brightness < 1.0f) {
                Box(
                    Modifier
                        .fillMaxSize()
                        .background(Color.Black.copy(alpha = 1.0f - brightness))
                        .zIndex(1f),
                )
            }

            // 顶部留白处小字显示当前章节名（靠左、最多两行）
            if (currentChapterTitle.isNotEmpty() && !isUiVisible) {
                Text(
                    currentChapterTitle,
                    Modifier.align(Alignment.TopStart).padding(start = 16.dp, end = 16.dp, top = 6.dp),
                    fontSize = 11.sp,
                    color = EBookTheme.colors.textTertiary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            // 统一微磨砂纸感顶栏
            AnimatedVisibility(
                visible = isUiVisible,
                enter = fadeIn() + slideInVertically { -it },
                exit = fadeOut() + slideOutVertically { -it },
                modifier = Modifier.align(Alignment.TopCenter),
            ) {
                ReaderTopOverlayBar(
                    bookTitle = book?.title ?: "阅读",
                    pageLabel = pageLabel,
                    aiEnabled = aiEnabled,
                    onBack = { triggerCloseBook() },
                    onChatClick = {
                        viewModel.saveProgress()
                        aiInitialized = true
                        aiChatViewModel.init(bookId)
                        aiOverlayMode = if (aiOverlayMode == ReaderAiOverlayMode.EXPANDED) {
                            ReaderAiOverlayMode.COLLAPSED
                        } else {
                            ReaderAiOverlayMode.EXPANDED
                        }
                        isUiVisible = false
                    },
                    onOpenToc = { scope.launch { drawerState.open() } },
                )
            }

            // TTS 朗读悬浮胶囊 / 展开面板（保留最后非 Idle 状态以完整播放退场动画）
            var lastActiveTtsState by remember { mutableStateOf<TtsPlaybackState?>(null) }
            if (ttsState !is TtsPlaybackState.Idle) {
                lastActiveTtsState = ttsState
            }
            AnimatedVisibility(
                visible = ttsState !is TtsPlaybackState.Idle,
                enter = fadeIn() + slideInVertically { it },
                exit = fadeOut() + slideOutVertically { it },
                modifier = Modifier
                    .offset { IntOffset(ttsOffsetX.roundToInt(), ttsOffsetY.roundToInt()) }
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 104.dp),
            ) {
                val renderedTtsState = if (ttsState !is TtsPlaybackState.Idle) ttsState else lastActiveTtsState
                if (renderedTtsState != null) {
                    ReaderTtsFloatingOverlay(
                        state = renderedTtsState,
                        minimized = ttsMinimized,
                        synthesisProgress = ttsSynthesisProgress,
                        onExpand = { ttsMinimized = false },
                        onMinimize = { ttsMinimized = true },
                        onPlayPause = { startTtsWithNotificationPermission() },
                        onStop = { viewModel.stopTts() },
                        onNext = { viewModel.ttsNextSentence() },
                        onPrev = { viewModel.ttsPrevSentence() },
                        onDrag = { dx, dy ->
                            ttsOffsetX += dx
                            ttsOffsetY += dy
                        },
                    )
                }
            }

            // 统一微磨砂纸感底部控制台
            AnimatedVisibility(
                visible = isUiVisible,
                enter = fadeIn() + slideInVertically { it },
                exit = fadeOut() + slideOutVertically { it },
                modifier = Modifier.align(Alignment.BottomCenter),
            ) {
                ReaderBottomOverlayBar(
                    currentPageIndex = currentPageIndex,
                    totalPages = totalPages,
                    sliderPosition = sliderPosition,
                    ttsEnabled = Injector.apiKeyManager().isTtsEnabled(),
                    ttsActive = ttsState !is TtsPlaybackState.Idle,
                    onSliderChange = {
                        isDraggingProgress = true
                        sliderPosition = it
                    },
                    onSliderFinished = {
                        isDraggingProgress = false
                        val targetPage = (sliderPosition * (totalPages - 1)).roundToInt()
                        viewModel.goToPage(targetPage)
                    },
                    onShowBookmarks = { showBookmarksSheet = true },
                    onShowAnnotations = { showAnnotationsSheet = true },
                    onPrevChapter = { viewModel.moveToPrevChapter() },
                    onShowSearch = { showSearchSheet = true },
                    onNextChapter = { viewModel.moveToNextChapter() },
                    onShowSettings = { showSettingsSheet = true },
                    onToggleTts = { startTtsWithNotificationPermission() },
                )
            }

            // 引用跳转后的独立返回胶囊（悬浮窗收起/隐藏时显示）
            var lastReturnAnchor by remember { mutableStateOf(returnReadingAnchor) }
            if (returnReadingAnchor != null) {
                lastReturnAnchor = returnReadingAnchor
            }
            AnimatedVisibility(
                visible = returnReadingAnchor != null && aiOverlayMode != ReaderAiOverlayMode.EXPANDED,
                enter = fadeIn() + slideInVertically { -it / 2 },
                exit = fadeOut() + slideOutVertically { -it / 2 },
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(top = 58.dp, end = 12.dp)
                    .zIndex(3f),
            ) {
                val anchor = returnReadingAnchor ?: lastReturnAnchor
                if (anchor != null) {
                    ReaderReturnFromCitationPill(
                        anchor = anchor,
                        onReturn = { viewModel.returnFromCitation() },
                        onDismiss = { viewModel.dismissReturnAnchor() },
                    )
                }
            }

            // 阅读器内嵌可折叠 AI 陪读悬浮窗（零系统悬浮窗权限）
            if (aiEnabled && aiOverlayMode != ReaderAiOverlayMode.HIDDEN) {
                val aiMessages by aiChatViewModel.messages.collectAsState()
                val aiStreamingContent by aiChatViewModel.streamingContent.collectAsState()
                val aiReasoningContent by aiChatViewModel.reasoningContent.collectAsState()
                val aiIsReasoning by aiChatViewModel.isReasoning.collectAsState()
                val aiIsThinking by aiChatViewModel.isThinking.collectAsState()
                val aiIsStreaming by aiChatViewModel.isStreaming.collectAsState()
                val aiTokenEstimate by aiChatViewModel.tokenEstimate.collectAsState()
                val aiAntiSpoilerEnabled by aiChatViewModel.antiSpoilerEnabled.collectAsState()
                val aiSpoilerCutoff by aiChatViewModel.spoilerCutoff.collectAsState()
                val aiInputText by aiChatViewModel.inputText.collectAsState()
                val aiMessageCitations by aiChatViewModel.messageCitations.collectAsState()
                val tocTitleList = remember(tocItems) { tocItems.map { it.title } }

                Box(Modifier.fillMaxSize().zIndex(4f)) {
                    ReaderAiFloatingOverlay(
                        mode = aiOverlayMode,
                        messages = aiMessages,
                        streamingContent = aiStreamingContent,
                        reasoningContent = aiReasoningContent,
                        isReasoning = aiIsReasoning,
                        isThinking = aiIsThinking,
                        isStreaming = aiIsStreaming,
                        tokenEstimate = aiTokenEstimate,
                        antiSpoilerEnabled = aiAntiSpoilerEnabled,
                        spoilerCutoff = aiSpoilerCutoff,
                        selectionAnchor = aiSelectionAnchor,
                        selectionActions = selectionActionPresets,
                        returnReadingAnchor = returnReadingAnchor,
                        tocTitles = tocTitleList,
                        messageCitations = aiMessageCitations,
                        inputText = aiInputText,
                        onInputTextChange = { aiChatViewModel.setInputText(it) },
                        onSend = { text ->
                            aiInitialized = true
                            aiChatViewModel.init(bookId)
                            aiChatViewModel.sendMessage(text)
                        },
                        onSendWithSelection = { question, anchor ->
                            aiInitialized = true
                            aiChatViewModel.init(bookId)
                            aiChatViewModel.sendMessageWithSelectionContext(
                                question = question,
                                selectedText = anchor.text,
                                chapterTitle = anchor.chapterTitle,
                            )
                        },
                        onRunSelectionAction = { preset, anchor ->
                            aiInitialized = true
                            aiChatViewModel.init(bookId)
                            aiChatViewModel.sendSelectionAction(
                                preset = preset,
                                selectedText = anchor.text,
                                chapterTitle = anchor.chapterTitle,
                            )
                        },
                        onClearSelectionAnchor = { aiSelectionAnchor = null },
                        onToggleAntiSpoiler = { aiChatViewModel.toggleAntiSpoiler() },
                        onJumpToCitation = { target ->
                            val totalChunks = aiSpoilerCutoff?.totalChunks ?: 0
                            viewModel.jumpToCitation(target, totalChunks = totalChunks) { msg ->
                                Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                            }
                        },
                        onReturnFromCitation = { viewModel.returnFromCitation() },
                        onCopyText = { text ->
                            copyToClipboard(context, text)
                            Toast.makeText(context, "已复制", Toast.LENGTH_SHORT).show()
                        },
                        onSaveAsAnnotation = { answer, anchor, done ->
                            viewModel.saveAiAnswerAsAnnotation(answer, anchor) { ok, msg ->
                                Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                                done(ok)
                            }
                        },
                        onModeChange = { nextMode -> aiOverlayMode = nextMode },
                        onOpenFullChat = {
                            viewModel.saveProgress()
                            onChatClick()
                        },
                    )
                }
            }
        }
    }

    // ── 统一圆角底部抽屉与馆藏确认框 ──

    if (showBookmarksSheet) {
        ReaderBookmarksSheet(
            bookmarks = bookmarks,
            bookmarkPageLabel = { viewModel.bookmarkPageLabel(it) },
            onAddBookmark = { viewModel.addBookmark() },
            onJumpToBookmark = { bm ->
                if (bm.locatorJson != "{}") viewModel.goToLocator(bm.locatorJson)
            },
            onRemoveBookmark = { viewModel.removeBookmark(it) },
            onUpdateNote = { id, note -> viewModel.updateBookmarkNote(id, note) },
            onDismiss = { showBookmarksSheet = false },
        )
    }

    pendingHighlight?.let { ph ->
        ReaderHighlightSheet(
            pending = ph,
            onApply = { style, color -> viewModel.applyHighlight(style, color) },
            onDismiss = { viewModel.dismissPendingHighlight() },
        )
    }

    pendingAnnotation?.let { pa ->
        ReaderAnnotationInputSheet(
            pending = pa,
            onSave = { note, style, color -> viewModel.saveAnnotation(note, style, color) },
            onDismiss = { viewModel.dismissPendingAnnotation() },
        )
    }

    ReaderDictionarySheet(
        lookupState = lookupState,
        onDismiss = { viewModel.dismissLookup() },
    )

    if (showAnnotationsSheet) {
        ReaderAnnotationsListSheet(
            annotations = annotations,
            annotationPageLabel = { viewModel.annotationPageLabel(it) },
            onJumpToPage = { viewModel.goToPage(it) },
            onRemoveAnnotation = { viewModel.removeAnnotation(it) },
            onEditAnnotation = { id, note, style, color -> viewModel.editAnnotation(id, note, style, color) },
            onDismiss = { showAnnotationsSheet = false },
        )
    }

    if (showSearchSheet) {
        ReaderSearchSheet(
            searchQuery = searchQuery,
            isSearching = isSearching,
            searchResults = searchResults,
            onQueryChange = { viewModel.setSearchQuery(it) },
            onPerformSearch = { viewModel.performSearch(it) },
            onSelectResult = { res ->
                viewModel.goToLocator(res.locator.toJSON().toString())
                showSearchSheet = false
            },
            onDismiss = {
                showSearchSheet = false
                viewModel.clearSearch()
            },
        )
    }

    if (showSettingsSheet) {
        ReaderTypographySettingsSheet(
            fontSize = fontSize,
            brightness = brightness,
            themeKey = themeKey,
            pageTurnMode = pageTurnMode,
            chineseConversion = chineseConversion,
            onApplyFontSize = { viewModel.applyFontSize(it) },
            onApplyBrightness = { viewModel.applyBrightness(it) },
            onApplyTheme = { viewModel.applyTheme(it) },
            onApplyPageTurnMode = { viewModel.applyPageTurnMode(it) },
            onApplyConversion = { viewModel.applyChineseConversion(it) },
            onDismiss = { showSettingsSheet = false },
        )
    }

    pendingChapterSplit?.let { pending ->
        ReaderChapterSplitSheet(
            pending = pending,
            onConfirmSplit = { viewModel.confirmSplitChapter(it) },
            onDismiss = { viewModel.dismissPendingChapterSplit() },
        )
    }

    if (showRefreshTocDialog) {
        AppConfirmDialog(
            title = "刷新章节",
            archiveCode = "CHAPTERS",
            message = "将使用内置规则和自定义正则表达式重新识别章节标题（会重置此前手动新建或合并的章节）。\n\n这将会关闭并重新打开书籍，当前阅读位置可能丢失。确定继续吗？",
            confirmText = "刷新",
            onConfirm = {
                showRefreshTocDialog = false
                viewModel.refreshToc()
            },
            onDismiss = { showRefreshTocDialog = false },
        )
    }

    showDeleteChapterDialog?.let { chapterItem ->
        AppConfirmDialog(
            title = "合并章节",
            archiveCode = "MERGE",
            message = "将「${chapterItem.title}」的内容合并到上一章并移除该章节标题。\n\n正文内容不会丢失，且不会影响其他手动新建的章节。",
            confirmText = "合并",
            onConfirm = {
                viewModel.deleteChapter(chapterItem)
                showDeleteChapterDialog = null
            },
            onDismiss = { showDeleteChapterDialog = null },
        )
    }
}
