package com.ebookreader.ui.decompose

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoStories
import androidx.compose.material.icons.filled.FileDownload
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.FloatingActionButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.ebookreader.domain.decompose.MindmapLayoutEngine
import com.ebookreader.domain.decompose.OutlineExporter
import com.ebookreader.domain.model.BookDecomposition
import com.ebookreader.domain.model.BookModality
import com.ebookreader.domain.model.DecomposedChapter
import com.ebookreader.domain.model.FactVerificationReport
import com.ebookreader.domain.model.OutlineNode
import com.ebookreader.ui.common.AppBottomSheet
import com.ebookreader.ui.common.AppConfirmDialog
import com.ebookreader.ui.common.AppFilterPill
import com.ebookreader.ui.common.AppTextField
import com.ebookreader.ui.common.ArcaneIcons
import com.ebookreader.ui.common.EditorialTopBar
import com.ebookreader.ui.common.VerticalScrollbar
import com.ebookreader.ui.common.archivalPaperBackground
import com.ebookreader.ui.common.computeLazyListScrollFraction
import com.ebookreader.ui.common.scrollLazyListToFraction
import com.ebookreader.ui.theme.EBookTheme
import kotlinx.coroutines.launch

private enum class DecomposeViewMode(val label: String) {
    REPORT("完整报告"),
    OUTLINE_TREE("大纲树"),
    MINDMAP("思维导图"),
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DecomposeScreen(
    bookId: Long,
    bookType: String,
    onBack: () -> Unit,
    onJumpToChapter: (String) -> Unit = {},
    viewModel: DecomposeViewModel = viewModel(),
) {
    val state by viewModel.state.collectAsState()
    val bookTitle by viewModel.bookTitle.collectAsState()
    val bookAuthor by viewModel.bookAuthor.collectAsState()
    val detectedModality by viewModel.detectedModality.collectAsState()
    val modalityPresets by viewModel.modalityPresets.collectAsState()
    val defaultTier by viewModel.defaultTier.collectAsState()
    val showCreateNewSetup by viewModel.showCreateNewSetup.collectAsState()
    var showDeleteDialog by remember { mutableStateOf(false) }
    var showExportSheet by remember { mutableStateOf(false) }
    var collapsedNodeIds by remember(bookId) { mutableStateOf<Set<String>>(emptySet()) }

    LaunchedEffect(bookId, bookType) {
        viewModel.initialize(bookId, bookType)
    }

    Scaffold(
        modifier = Modifier.archivalPaperBackground(EBookTheme.colors.background),
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        containerColor = Color.Transparent,
        topBar = {
            EditorialTopBar(
                title = "AI 分析",
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(ArcaneIcons.ArrowBack, "返回", Modifier.size(21.dp))
                    }
                },
                actions = {
                    if (state is DecomposeState.Done && !showCreateNewSetup) {
                        IconButton(onClick = { showExportSheet = true }) {
                            Icon(Icons.Default.FileDownload, "导出大纲与思维导图", Modifier.size(20.dp))
                        }
                        IconButton(onClick = { viewModel.openNewReportSetup() }) {
                            Icon(Icons.Default.Add, "新建视角报告", Modifier.size(20.dp))
                        }
                    }
                    if ((state is DecomposeState.Done && !showCreateNewSetup) || state is DecomposeState.Generating) {
                        IconButton(onClick = { showDeleteDialog = true }) {
                            Icon(
                                ArcaneIcons.TrashCanister,
                                "删除当前报告",
                                Modifier.size(19.dp),
                                tint = EBookTheme.colors.danger,
                            )
                        }
                    }
                },
            )
        },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
            val s = state
            if (showCreateNewSetup && s is DecomposeState.Done) {
                DecomposeSetupPanel(
                    detectedModality = detectedModality,
                    defaultTier = defaultTier,
                    modalityPresets = modalityPresets,
                    hintBookType = bookType,
                    hasExistingReports = true,
                    onCancelNewReport = { viewModel.closeNewReportSetup() },
                    onStart = { req -> viewModel.startAnalysis(bookId, req) },
                )
            } else {
                when (s) {
                    is DecomposeState.Idle -> {
                        DecomposeSetupPanel(
                            detectedModality = detectedModality,
                            defaultTier = defaultTier,
                            modalityPresets = modalityPresets,
                            hintBookType = bookType,
                            hasExistingReports = false,
                            onCancelNewReport = {},
                            onStart = { req -> viewModel.startAnalysis(bookId, req) },
                        )
                    }
                    is DecomposeState.Generating -> {
                        Column(Modifier.fillMaxSize().padding(24.dp)) {
                            Text("正在拆解 · ${s.phaseLabel}", fontWeight = FontWeight.Bold, fontSize = 18.sp)
                            Spacer(Modifier.height(8.dp))
                            val progressDesc = if (s.total > 0) "进度 ${s.done}/${s.total} · ${shortTitle(s.currentChapter)}"
                            else shortTitle(s.currentChapter)
                            Text(progressDesc, color = EBookTheme.colors.textSecondary)
                            Spacer(Modifier.height(12.dp))
                            if (s.total > 0) {
                                LinearProgressIndicator(
                                    progress = { (s.done.toFloat() / s.total).coerceIn(0f, 1f) },
                                    modifier = Modifier.fillMaxWidth(),
                                    color = EBookTheme.colors.accent,
                                    trackColor = EBookTheme.colors.surfaceElevated,
                                )
                            } else {
                                LinearProgressIndicator(
                                    modifier = Modifier.fillMaxWidth(),
                                    color = EBookTheme.colors.accent,
                                    trackColor = EBookTheme.colors.surfaceElevated,
                                )
                            }
                            Spacer(Modifier.height(16.dp))
                            Text(
                                "已生成的批次与实体账本会自动保存，中途返回可从断点续传。",
                                fontSize = 12.sp,
                                color = EBookTheme.colors.textTertiary,
                            )
                        }
                    }
                    is DecomposeState.NeedsRetry -> {
                        Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally) {
                            Text("正在拆解…", fontWeight = FontWeight.Bold, fontSize = 18.sp)
                            Spacer(Modifier.height(8.dp))
                            Text(
                                "进度 ${s.done}/${s.total} · ${shortTitle(s.chapterTitle)}",
                                color = EBookTheme.colors.textSecondary,
                            )
                        }
                        AppConfirmDialog(
                            title = "批次生成失败",
                            message = "「${shortTitle(s.chapterTitle)}」已自动重试 3 次仍失败。是否重试？",
                            confirmText = "重试",
                            onConfirm = { viewModel.answerRetry(true) },
                            onDismiss = { viewModel.answerRetry(false) },
                            dismissText = "标记失败并继续",
                            archiveCode = "RETRY",
                            dismissOnOutside = false,
                        )
                    }
                    is DecomposeState.Done -> {
                        DecomposeResult(
                            decomposition = s.decomposition,
                            allReports = s.allReports,
                            bookTitle = bookTitle,
                            typeLabel = viewModel.bookTypeLabel(s.decomposition.bookType),
                            collapsedNodeIds = collapsedNodeIds,
                            onCollapsedIdsChange = { collapsedNodeIds = it },
                            onSelectReport = { reportId ->
                                collapsedNodeIds = emptySet()
                                viewModel.selectReport(bookId, reportId)
                            },
                            onCreateNewReport = { viewModel.openNewReportSetup() },
                            onJumpToChapter = onJumpToChapter,
                            onOpenExport = { showExportSheet = true },
                        )
                    }
                    is DecomposeState.Error -> {
                        Column(
                            Modifier.align(Alignment.Center).padding(24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Text("分析失败：${s.message}", color = EBookTheme.colors.danger)
                            Spacer(Modifier.height(10.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                TextButton(onClick = { viewModel.cancel() }) { Text("修改参数") }
                                TextButton(onClick = { viewModel.start(bookId, bookType) }) { Text("重试") }
                            }
                        }
                    }
                }
            }
        }
    }

    val doneState = state as? DecomposeState.Done
    if (showExportSheet && doneState != null) {
        DecomposeExportSheet(
            decomposition = doneState.decomposition,
            bookTitle = bookTitle.ifBlank { "AI 分析报告" },
            bookAuthor = bookAuthor,
            collapsedIds = collapsedNodeIds,
            onDismiss = { showExportSheet = false },
        )
    }

    if (showDeleteDialog) {
        val currentState = state
        val isDone = currentState is DecomposeState.Done
        val reportCount = (currentState as? DecomposeState.Done)?.allReports?.size ?: 0
        AppConfirmDialog(
            title = if (isDone) "删除当前分析报告" else "删除分析进度",
            message = when {
                isDone && reportCount > 1 -> "确定删除当前选中的这份分析报告及其实体账本吗？本书其余 ${reportCount - 1} 份报告将保留。"
                isDone -> "确定删除这本书的 AI 分析结果吗？删除后可重新配置并开始分析。"
                else -> "确定删除当前的分析进度并重新开始吗？"
            },
            confirmText = "删除",
            isDanger = true,
            onConfirm = {
                showDeleteDialog = false
                if (currentState is DecomposeState.Done) {
                    viewModel.deleteReport(bookId, currentState.decomposition.id) {
                        // 删除最后一份后留在配置页，方便用户直接重跑
                    }
                } else {
                    viewModel.deleteProgressAndRestart(bookId, bookType)
                }
            },
            onDismiss = { showDeleteDialog = false },
        )
    }
}

private sealed interface RowItem {
    val title: String
    data class Section(val sectionTitle: String, val body: String, val highlight: Boolean = false) : RowItem {
        override val title get() = sectionTitle
    }
    data class VerificationRow(val report: FactVerificationReport) : RowItem {
        override val title get() = "事实校验"
    }
    data class OutlineRow(val node: OutlineNode) : RowItem {
        override val title get() = "全书大纲"
    }
    data class ChapterRow(val chapter: DecomposedChapter) : RowItem {
        override val title get() = chapter.title
    }
}

@Composable
private fun DecomposeResult(
    decomposition: BookDecomposition,
    allReports: List<BookDecomposition>,
    bookTitle: String,
    typeLabel: String,
    collapsedNodeIds: Set<String>,
    onCollapsedIdsChange: (Set<String>) -> Unit,
    onSelectReport: (Long) -> Unit,
    onCreateNewReport: () -> Unit,
    onJumpToChapter: (String) -> Unit,
    onOpenExport: () -> Unit,
) {
    val listState = rememberLazyListState()
    val tocListState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    var query by remember { mutableStateOf("") }
    var showToc by remember { mutableStateOf(false) }
    var viewMode by remember(decomposition.id) { mutableStateOf(DecomposeViewMode.REPORT) }

    val effectiveOutline = remember(decomposition, bookTitle) {
        OutlineExporter.resolveEffectiveOutline(decomposition, bookTitle)
    }

    fun toggleCollapse(nodeId: String) {
        onCollapsedIdsChange(
            if (nodeId in collapsedNodeIds) collapsedNodeIds - nodeId else collapsedNodeIds + nodeId
        )
    }

    fun expandAll() = onCollapsedIdsChange(emptySet())
    fun collapseToVolumes() = onCollapsedIdsChange(MindmapLayoutEngine.collectCollapsibleBranchIds(effectiveOutline, minDepth = 1))

    Column(Modifier.fillMaxSize()) {
        // 多报告切换条 + 模态/档位元信息
        ReportSwitcherBar(
            active = decomposition,
            allReports = allReports,
            typeLabel = typeLabel,
            onSelectReport = onSelectReport,
            onCreateNewReport = onCreateNewReport,
        )

        // 双层视图切换栏（完整报告 / 彩色折叠大纲树 / 缩放 Canvas 思维导图）
        val haptic = LocalHapticFeedback.current
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            DecomposeViewMode.entries.forEach { mode ->
                AppFilterPill(
                    label = mode.label,
                    selected = viewMode == mode,
                    onClick = {
                        if (viewMode != mode) {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            viewMode = mode
                        }
                    },
                )
            }
        }

        AnimatedContent(
            targetState = viewMode,
            transitionSpec = {
                val forward = targetState.ordinal >= initialState.ordinal
                (slideInHorizontally(tween(240, easing = FastOutSlowInEasing)) { if (forward) it / 10 else -it / 10 } +
                    fadeIn(tween(220))) togetherWith
                    (slideOutHorizontally(tween(180)) { if (forward) -it / 12 else it / 12 } +
                        fadeOut(tween(150)))
            },
            modifier = Modifier.weight(1f).fillMaxWidth(),
            label = "decompose_view_mode",
        ) { mode ->
        when (mode) {
            DecomposeViewMode.MINDMAP -> {
                MindmapCanvasView(
                    root = effectiveOutline,
                    collapsedIds = collapsedNodeIds,
                    onToggleCollapse = ::toggleCollapse,
                    onExpandAll = ::expandAll,
                    onCollapseToVolumes = ::collapseToVolumes,
                    onJumpToChapter = onJumpToChapter,
                    onOpenExport = onOpenExport,
                    modifier = Modifier.fillMaxSize(),
                )
            }

            DecomposeViewMode.OUTLINE_TREE -> {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                ) {
                    CollapsibleOutlineTree(
                        root = effectiveOutline,
                        collapsedIds = collapsedNodeIds,
                        onToggleCollapse = ::toggleCollapse,
                        onExpandAll = ::expandAll,
                        onCollapseToVolumes = ::collapseToVolumes,
                        onOpenMindmap = { viewMode = DecomposeViewMode.MINDMAP },
                        onJumpToChapter = onJumpToChapter,
                    )
                    Spacer(Modifier.height(24.dp))
                }
            }

            DecomposeViewMode.REPORT -> {
                val rows = buildRows(decomposition, effectiveOutline)
                val visibleRows = if (query.isBlank()) rows
                else rows.filter { it is RowItem.ChapterRow && it.chapter.matches(query) }

                Column(Modifier.fillMaxSize()) {
                    AppTextField(
                        value = query,
                        onValueChange = { query = it },
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
                        placeholder = { Text("搜索章节标题、梗概、事件或实体…", fontSize = 13.sp) },
                        leadingIcon = { Icon(ArcaneIcons.SearchLens, null, Modifier.size(18.dp)) },
                        singleLine = true,
                    )

                    Box(Modifier.weight(1f).fillMaxWidth()) {
                        LazyColumn(
                            state = listState,
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            itemsIndexed(visibleRows, key = { i, r -> "${r.key()}_$i" }) { _, row ->
                                when (row) {
                                    is RowItem.Section -> {
                                        if (row.body.isBlank()) {
                                            Text(
                                                row.sectionTitle,
                                                fontSize = 16.sp,
                                                fontWeight = FontWeight.Bold,
                                                modifier = Modifier.padding(horizontal = 4.dp, vertical = 4.dp),
                                            )
                                        } else {
                                            SectionCard(row.sectionTitle, row.highlight) {
                                                Text(row.body, fontSize = 14.sp, lineHeight = 22.sp)
                                            }
                                        }
                                    }
                                    is RowItem.VerificationRow -> VerificationCard(row.report)
                                    is RowItem.OutlineRow -> SectionCard("全书结构大纲（可折叠）", highlight = false) {
                                        CollapsibleOutlineTree(
                                            root = row.node,
                                            collapsedIds = collapsedNodeIds,
                                            onToggleCollapse = ::toggleCollapse,
                                            onExpandAll = ::expandAll,
                                            onCollapseToVolumes = ::collapseToVolumes,
                                            onOpenMindmap = { viewMode = DecomposeViewMode.MINDMAP },
                                            onJumpToChapter = onJumpToChapter,
                                        )
                                    }
                                    is RowItem.ChapterRow -> ChapterRow(row.chapter, onJumpToChapter)
                                }
                            }
                        }

                        // 右侧滑条（仅包裹列表区域，支持不等高卡片平滑定位）
                        VerticalScrollbar(
                            fraction = computeLazyListScrollFraction(listState),
                            onScrollFraction = { frac ->
                                scope.launch { scrollLazyListToFraction(listState, frac) }
                            },
                            modifier = Modifier.align(Alignment.CenterEnd).fillMaxHeight().padding(vertical = 8.dp),
                            canScroll = listState.canScrollForward || listState.canScrollBackward,
                        )

                        // 目录按钮
                        Box(Modifier.align(Alignment.BottomEnd).padding(16.dp)) {
                            FloatingActionButton(
                                onClick = { showToc = true },
                                containerColor = EBookTheme.colors.surfacePrimary.copy(alpha = 0.95f),
                                contentColor = EBookTheme.colors.accent,
                                elevation = FloatingActionButtonDefaults.elevation(0.dp, 0.dp, 0.dp, 0.dp),
                                modifier = Modifier.border(0.75.dp, EBookTheme.colors.divider, RoundedCornerShape(16.dp)),
                            ) {
                                Icon(ArcaneIcons.TableOfContents, "目录", Modifier.size(22.dp))
                            }
                        }
                    }
                }

                if (showToc) {
                    AppBottomSheet(
                        title = "分析目录",
                        archiveCode = "INDEX",
                        lockGestures = true,
                        onDismissRequest = { showToc = false },
                        content = {
                            Box(Modifier.fillMaxWidth().height(400.dp)) {
                                LazyColumn(state = tocListState, modifier = Modifier.fillMaxSize()) {
                                    itemsIndexed(visibleRows, key = { i, r -> "toc_${r.key()}_$i" }) { index, row ->
                                        Row(
                                            Modifier.fillMaxWidth()
                                                .clickable {
                                                    scope.launch { listState.animateScrollToItem(index) }
                                                    showToc = false
                                                }
                                                .padding(vertical = 8.dp),
                                        ) {
                                            Text(
                                                when (row) {
                                                    is RowItem.ChapterRow -> row.chapter.title
                                                    else -> row.title
                                                },
                                                fontSize = 14.sp,
                                                color = if (row is RowItem.ChapterRow) EBookTheme.colors.textPrimary
                                                else EBookTheme.colors.accent,
                                                fontWeight = if (row is RowItem.ChapterRow) FontWeight.Normal else FontWeight.SemiBold,
                                            )
                                        }
                                    }
                                }
                                VerticalScrollbar(
                                    fraction = computeLazyListScrollFraction(tocListState),
                                    onScrollFraction = { frac ->
                                        scope.launch { scrollLazyListToFraction(tocListState, frac) }
                                    },
                                    modifier = Modifier.align(Alignment.CenterEnd).fillMaxHeight(),
                                    canScroll = tocListState.canScrollForward || tocListState.canScrollBackward,
                                )
                            }
                        },
                    )
                }
            }
        }
        }
    }
}

@Composable
private fun ReportSwitcherBar(
    active: BookDecomposition,
    allReports: List<BookDecomposition>,
    typeLabel: String,
    onSelectReport: (Long) -> Unit,
    onCreateNewReport: () -> Unit,
) {
    val modalityLabel = BookModality.fromKey(active.modality).label
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)) {
        Text(
            text = "$modalityLabel · $typeLabel · ${DecomposePrompts.tierLabel(active.tier)}" +
                if (active.focusPrompt.isNotBlank()) " · 视角：${shortTitle(active.focusPrompt, 24)}" else "",
            fontSize = 11.sp,
            color = EBookTheme.colors.textSecondary,
        )
        if (allReports.size > 1) {
            Spacer(Modifier.height(4.dp))
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                allReports.forEach { report ->
                    AppFilterPill(
                        label = report.reportTitle.ifBlank { DecomposePrompts.tierLabel(report.tier) },
                        selected = report.id == active.id,
                        fontSize = 11.sp,
                        onClick = { onSelectReport(report.id) },
                    )
                }
                AppFilterPill(
                    label = "+ 新视角",
                    selected = false,
                    fontSize = 11.sp,
                    onClick = onCreateNewReport,
                )
            }
        }
    }
}

@Composable
private fun VerificationCard(report: FactVerificationReport) {
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = EBookTheme.colors.surfacePrimary,
        border = BorderStroke(0.75.dp, EBookTheme.colors.divider),
    ) {
        Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                text = "零成本事实校验 · 覆盖 ${report.coveredChapters}/${report.totalChapters} 章 · 实体账本 ${report.ledgerEntityCount} 条" +
                    if (report.totalQuotesSalvaged > 0) " · 实证原句 ${report.verifiedQuoteCount}/${report.totalQuotesSalvaged}" else "",
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium,
                color = EBookTheme.colors.textSecondary,
            )
            report.warnings.forEach { w ->
                Text("• $w", fontSize = 11.sp, lineHeight = 16.sp, color = EBookTheme.colors.accent)
            }
        }
    }
}

private fun RowItem.key(): String = when (this) {
    is RowItem.Section -> "sec_$sectionTitle"
    is RowItem.VerificationRow -> "verification"
    is RowItem.OutlineRow -> "outline"
    is RowItem.ChapterRow -> "ch_${chapter.title}"
}

private fun DecomposedChapter.matches(q: String): Boolean =
    title.contains(q, true) || summary.contains(q, true) ||
        events.contains(q, true) || characters.contains(q, true)

private fun buildRows(d: BookDecomposition, effectiveOutline: OutlineNode): List<RowItem> {
    val rows = mutableListOf<RowItem>()
    if (d.bookSummary.isNotBlank()) {
        val header = if (d.focusPrompt.isNotBlank()) "定向分析总结" else if (d.tier == "compact") "全书极速导读" else "全书总结"
        rows.add(RowItem.Section(header, d.bookSummary, highlight = true))
    }

    d.verification?.let { rows.add(RowItem.VerificationRow(it)) }

    if (effectiveOutline.children.isNotEmpty()) {
        rows.add(RowItem.OutlineRow(effectiveOutline))
    }

    val titles = DecomposePrompts.deepModules(d.bookType, d.modality).associateBy { it.key }
    fun section(key: String, content: String, fallbackTitle: String) {
        if (content.isNotBlank()) {
            rows.add(RowItem.Section(titles[key]?.title ?: fallbackTitle, content))
        }
    }
    section("characters", d.characters, "人物关系")
    section("timeline", d.timeline, "时间线")
    section("quotes", d.quotes, "精选原句")
    section("characterBios", d.characterBios, "人物小传")
    section("worldSetting", d.worldSetting, "世界观与设定")
    if (d.chapterOverview.isNotBlank() && d.tier != "compact") {
        rows.add(RowItem.Section("卷级综述", d.chapterOverview))
    }
    section("extendedReading", d.extendedReading, "拓展阅读")

    if (d.chapters.isNotEmpty()) {
        val listHeader = if (d.tier == "compact") "代表原文选段（L1 抽样）" else "每章概述"
        rows.add(RowItem.Section(listHeader, ""))
        d.chapters.forEach { rows.add(RowItem.ChapterRow(it)) }
    }
    return rows
}

private fun shortTitle(title: String, max: Int = 30): String =
    if (title.length <= max) title else title.take(max) + "…"

@Composable
private fun ChapterRow(ch: DecomposedChapter, onJumpToChapter: (String) -> Unit) {
    Column(Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                ch.title,
                fontWeight = FontWeight.SemiBold,
                fontSize = 14.sp,
                modifier = Modifier.weight(1f),
            )
            IconButton(
                onClick = { onJumpToChapter(ch.title) },
                modifier = Modifier.size(30.dp),
            ) {
                Icon(
                    Icons.AutoMirrored.Filled.MenuBook,
                    contentDescription = "跳转到本章阅读",
                    tint = EBookTheme.colors.accent,
                    modifier = Modifier.size(16.dp),
                )
            }
        }
        Spacer(Modifier.height(4.dp))
        Text(ch.summary, fontSize = 13.sp, lineHeight = 20.sp, color = EBookTheme.colors.textPrimary.copy(alpha = 0.85f))
        if (ch.events.isNotBlank()) {
            Spacer(Modifier.height(4.dp))
            Text("关键事件：${ch.events}", fontSize = 12.sp, lineHeight = 18.sp, color = EBookTheme.colors.textSecondary)
        }
        if (ch.characters.isNotBlank()) {
            Spacer(Modifier.height(4.dp))
            Text("实体/概念：${ch.characters}", fontSize = 12.sp, lineHeight = 18.sp, color = EBookTheme.colors.textSecondary)
        }
        Spacer(Modifier.height(8.dp))
        HorizontalDivider(thickness = 0.5.dp, color = EBookTheme.colors.divider)
    }
}

@Composable
private fun SectionCard(title: String, highlight: Boolean, content: @Composable () -> Unit) {
    Card(
        shape = RoundedCornerShape(EBookTheme.radius.card),
        colors = CardDefaults.cardColors(
            containerColor = if (highlight) EBookTheme.colors.accentContainer.copy(alpha = 0.72f) else EBookTheme.colors.surfacePrimary,
        ),
        border = BorderStroke(
            width = 0.6.dp,
            color = if (highlight) EBookTheme.colors.accent.copy(alpha = 0.45f) else EBookTheme.colors.divider,
        ),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
    ) {
        Column(Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (highlight) {
                    Icon(
                        ArcaneIcons.OpenTome,
                        null,
                        Modifier.padding(end = 6.dp).size(18.dp),
                        tint = EBookTheme.colors.onAccentContainer,
                    )
                }
                Text(
                    title,
                    fontWeight = FontWeight.Bold,
                    color = if (highlight) EBookTheme.colors.onAccentContainer else EBookTheme.colors.textPrimary,
                )
            }
            Spacer(Modifier.height(8.dp))
            content()
        }
    }
}
