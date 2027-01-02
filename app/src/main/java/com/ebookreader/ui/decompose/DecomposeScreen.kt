package com.ebookreader.ui.decompose

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.activity.compose.BackHandler
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.ebookreader.domain.decompose.AnalysisExporter
import com.ebookreader.domain.model.AnalysisDepth
import com.ebookreader.domain.model.AnalysisRequest
import com.ebookreader.domain.model.BookDecomposition
import com.ebookreader.domain.model.BookModality
import com.ebookreader.domain.model.ChapterEntityLedger
import com.ebookreader.domain.model.OutlineNode
import com.ebookreader.domain.model.TreeDirection
import com.ebookreader.ui.common.AppBottomSheet
import com.ebookreader.ui.common.AppConfirmDialog
import com.ebookreader.ui.common.AppTextField
import com.ebookreader.ui.common.ArcaneDivider
import com.ebookreader.ui.common.ArcaneIcons
import com.ebookreader.ui.common.EditorialTopBar
import com.ebookreader.ui.common.LiquidFillChip
import com.ebookreader.ui.common.archivalPaperBackground
import com.ebookreader.ui.theme.EBookTheme
import kotlinx.coroutines.delay

private enum class AnalysisMainTab(val label: String) {
    GUIDE("导读"),
    STRUCTURE("结构"),
    RELATIONS("关系"),
    INDEX("索引"),
}

/**
 * 书籍内容分析主页面：
 * 顶栏统一为 `EditorialTopBar("内容分析")`，结果态提供「导读 · 结构 · 关系 · 索引」四个主视图，
 * 支持多份分析记录切换、句内 `[§章节]` 原文对照抽屉、单章结构下钻与多格式导出。
 */
@Composable
fun DecomposeScreen(
    bookId: Long,
    bookType: String = "auto",
    onBack: () -> Unit,
    onJumpToChapter: (String) -> Unit = {},
    viewModel: DecomposeViewModel = viewModel(),
) {
    val context = LocalContext.current
    val colors = EBookTheme.colors

    val state by viewModel.state.collectAsState()
    val bookTitle by viewModel.bookTitle.collectAsState()
    val bookAuthor by viewModel.bookAuthor.collectAsState()
    val detectedModality by viewModel.detectedModality.collectAsState()
    val defaultDepth by viewModel.defaultDepth.collectAsState()
    val showNewForm by viewModel.showNewAnalysisForm.collectAsState()
    val entityLedger by viewModel.entityLedger.collectAsState()
    val passagePreview by viewModel.passagePreview.collectAsState()
    val loadingChapterStructure by viewModel.loadingChapterStructure.collectAsState()

    val notificationPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (!granted) {
            Toast.makeText(context, "分析会继续。允许应用通知后，才能在通知栏查看进度。", Toast.LENGTH_LONG).show()
        }
    }

    fun startWithProgress(request: AnalysisRequest) {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
        viewModel.start(bookId, request)
    }

    val audioPlayer = remember(context) { DialogueAudioPlayer(context) }
    DisposableEffect(audioPlayer) {
        onDispose { audioPlayer.release() }
    }

    LaunchedEffect(bookId, bookType) {
        viewModel.initialize(bookId)
    }

    // 在分析页前台使用进程内任务；离开页面或锁屏时再申请后台保活。
    LifecycleResumeEffect(bookId) {
        onPauseOrDispose { viewModel.continueInBackground(bookId) }
    }

    var showExportSheet by remember { mutableStateOf(false) }
    var showDeleteConfirm by remember { mutableStateOf(false) }
    var showDiscardConfirm by remember { mutableStateOf(false) }
    var showOtherRunningNotice by remember { mutableStateOf(false) }

    val doneState = state as? DecomposeState.Done
    val activeReport = doneState?.decomposition

    var activeTreeLabel by remember(activeReport?.id) { mutableStateOf("主题脉络") }
    var activeTreeRoot by remember(activeReport?.id) {
        mutableStateOf(
            activeReport?.outline
                ?: activeReport?.let { AnalysisExporter.resolveStructureViews(it, bookTitle).firstOrNull()?.root }
                ?: OutlineNode(bookTitle.ifBlank { "全书结构" }),
        )
    }
    var activeTreeDirection by remember(activeReport?.id) { mutableStateOf(TreeDirection.BILATERAL) }

    BackHandler(enabled = showNewForm && doneState != null) {
        viewModel.closeNewAnalysisForm()
    }

    Scaffold(
        modifier = Modifier
            .fillMaxSize()
            .archivalPaperBackground(colors.background)
            .statusBarsPadding()
            .navigationBarsPadding(),
        containerColor = Color.Transparent,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {
            EditorialTopBar(
                title = "内容分析",
                containerColor = Color.Transparent,
                showBottomRule = true,
                navigationIcon = {
                    IconButton(
                        onClick = {
                            if (showNewForm && doneState != null) {
                                viewModel.closeNewAnalysisForm()
                            } else {
                                onBack()
                            }
                        },
                    ) {
                        Icon(
                            imageVector = ArcaneIcons.ArrowBack,
                            contentDescription = "返回",
                            tint = colors.textPrimary,
                            modifier = Modifier.size(21.dp),
                        )
                    }
                },
                actions = {
                    if (activeReport != null && !showNewForm) {
                        IconButton(
                            onClick = {
                                viewModel.syncToLorebook(bookId, activeReport.id) { added ->
                                    val msg = when {
                                        added > 0 -> "已新增 $added 条设定与人物词条到世界书"
                                        added == 0 -> "世界书中已包含相关词条"
                                        else -> "同步失败"
                                    }
                                    Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                                }
                            },
                        ) {
                            Icon(
                                imageVector = ArcaneIcons.OpenTome,
                                contentDescription = "同步到世界书",
                                tint = colors.textSecondary,
                                modifier = Modifier.size(20.dp),
                            )
                        }
                        IconButton(onClick = { showExportSheet = true }) {
                            Icon(
                                imageVector = ArcaneIcons.ShareConstellation,
                                contentDescription = "导出与分享",
                                tint = colors.textSecondary,
                                modifier = Modifier.size(20.dp),
                            )
                        }
                        IconButton(onClick = { viewModel.openNewAnalysisForm() }) {
                            Icon(
                                imageVector = ArcaneIcons.CrossPlus,
                                contentDescription = "新建分析",
                                tint = colors.textSecondary,
                                modifier = Modifier.size(20.dp),
                            )
                        }
                        IconButton(onClick = { showDeleteConfirm = true }) {
                            Icon(
                                imageVector = ArcaneIcons.TrashCanister,
                                contentDescription = "删除当前分析",
                                tint = colors.textSecondary,
                                modifier = Modifier.size(19.dp),
                            )
                        }
                    }
                },
            )
        },
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
        ) {
            when (val s = state) {
                is DecomposeState.Idle -> {
                    AnalysisSetupView(
                        bookTitle = bookTitle,
                        bookAuthor = bookAuthor,
                        detectedModality = detectedModality,
                        defaultDepth = defaultDepth,
                        hasExistingReports = false,
                        onCancelForm = {},
                        onStart = { req ->
                            if (viewModel.isOtherBookRunning(bookId)) {
                                showOtherRunningNotice = true
                            } else {
                                startWithProgress(req)
                            }
                        },
                    )
                }

                is DecomposeState.Generating -> {
                    AnalysisProgressView(
                        state = s,
                        bookTitle = bookTitle,
                        onContinueInBackground = onBack,
                        onRequestCancel = { showDiscardConfirm = true },
                    )
                }

                is DecomposeState.NeedsRetry -> {
                    RetryPromptView(
                        state = s,
                        onRetry = { viewModel.answerRetry(true) },
                        onStop = { viewModel.pauseOrLeave(bookId) },
                    )
                }

                is DecomposeState.Error -> {
                    AnalysisErrorView(
                        message = s.message,
                        onReconfigure = { viewModel.pauseOrLeave(bookId) },
                    )
                }

                is DecomposeState.Done -> {
                    if (showNewForm) {
                        AnalysisSetupView(
                            bookTitle = bookTitle,
                            bookAuthor = bookAuthor,
                            detectedModality = detectedModality,
                            defaultDepth = defaultDepth,
                            hasExistingReports = true,
                            onCancelForm = { viewModel.closeNewAnalysisForm() },
                            onStart = { req ->
                                if (viewModel.isOtherBookRunning(bookId)) {
                                    showOtherRunningNotice = true
                                } else {
                                    startWithProgress(req)
                                }
                            },
                        )
                    } else {
                        AnalysisResultView(
                            bookId = bookId,
                            bookTitle = bookTitle,
                            decomposition = s.decomposition,
                            allReports = s.allReports,
                            entityLedger = entityLedger,
                            audioPlayer = audioPlayer,
                            loadingChapterStructure = loadingChapterStructure,
                            onSelectReport = { rid ->
                                audioPlayer.stop()
                                viewModel.selectReport(bookId, rid)
                            },
                            onOpenCitation = { ref, ctx ->
                                viewModel.openCitation(bookId, ref, ctx, s.decomposition)
                            },
                            onLoadChapterStructure = { chIdx, chTitle, onReady ->
                                viewModel.loadChapterStructure(
                                    bookId = bookId,
                                    reportId = s.decomposition.id,
                                    chapterIndex = chIdx,
                                    chapterTitle = chTitle,
                                    onReady = onReady,
                                    onError = { msg -> Toast.makeText(context, msg, Toast.LENGTH_SHORT).show() },
                                )
                            },
                            onSaveAnnotation = { text, note, chHint ->
                                viewModel.saveToAnnotations(bookId, text, note, chHint) { ok ->
                                    Toast.makeText(
                                        context,
                                        if (ok) "已存入本书批注" else "保存批注失败",
                                        Toast.LENGTH_SHORT,
                                    ).show()
                                }
                            },
                            onActiveTreeChanged = { label, root, dir ->
                                activeTreeLabel = label
                                activeTreeRoot = root
                                activeTreeDirection = dir
                            },
                            onJumpToChapter = { chTitle ->
                                audioPlayer.stop()
                                onJumpToChapter(chTitle)
                            },
                        )
                    }
                }
            }
        }
    }

    // 句内 `[§章节]` 原文段落对照抽屉
    passagePreview?.let { preview ->
        PassagePreviewSheet(
            preview = preview,
            onDismiss = { viewModel.dismissCitation() },
            onSaveAnnotation = {
                viewModel.saveToAnnotations(
                    bookId = bookId,
                    selectedText = preview.passage,
                    noteText = preview.queryHint.ifBlank { "来自内容分析引用 ${preview.refTag}" },
                    chapterHint = preview.chapterTitle,
                ) { ok ->
                    Toast.makeText(
                        context,
                        if (ok) "已保存至本书批注" else "保存批注失败",
                        Toast.LENGTH_SHORT,
                    ).show()
                }
            },
            onJumpToChapter = {
                val clean = preview.chapterTitle.replace(Regex("""（#\d+）$"""), "")
                viewModel.dismissCitation()
                if (clean.isNotBlank()) onJumpToChapter(clean)
            },
        )
    }

    // 导出抽屉
    if (showExportSheet && activeReport != null) {
        AnalysisExportSheet(
            decomposition = activeReport,
            bookTitle = bookTitle,
            author = bookAuthor,
            activeTreeLabel = activeTreeLabel,
            activeTreeRoot = activeTreeRoot,
            activeTreeDirection = activeTreeDirection,
            onDismiss = { showExportSheet = false },
        )
    }

    // 删除确认
    if (showDeleteConfirm && activeReport != null) {
        AppConfirmDialog(
            title = "删除当前分析记录",
            message = "删除后不可恢复；若本书还有其他分析记录将自动切换，不影响原书正文与批注。",
            confirmText = "删除",
            isDanger = true,
            onConfirm = {
                showDeleteConfirm = false
                audioPlayer.stop()
                viewModel.deleteReport(bookId, activeReport.id) {}
            },
            onDismiss = { showDeleteConfirm = false },
        )
    }

    // 中止进度确认
    if (showDiscardConfirm) {
        AppConfirmDialog(
            title = "停止当前分析",
            message = "下次以相同设置和阅读范围启动时，可从最近保存的完整章节继续。未完成的章节会重新分析。确认停止吗？",
            confirmText = "停止任务",
            isDanger = true,
            onConfirm = {
                showDiscardConfirm = false
                viewModel.pauseOrLeave(bookId)
            },
            onDismiss = { showDiscardConfirm = false },
        )
    }

    if (showOtherRunningNotice) {
        AppConfirmDialog(
            title = "已有正在进行的分析任务",
            message = "后台正在整理另一本书的内容，请待其完成或暂停后再启动新任务。",
            confirmText = "知道了",
            dismissText = null,
            onConfirm = { showOtherRunningNotice = false },
            onDismiss = { showOtherRunningNotice = false },
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AnalysisSetupView(
    bookTitle: String,
    bookAuthor: String,
    detectedModality: BookModality?,
    defaultDepth: AnalysisDepth,
    hasExistingReports: Boolean,
    onCancelForm: () -> Unit,
    onStart: (AnalysisRequest) -> Unit,
) {
    val colors = EBookTheme.colors

    var selectedModality by remember { mutableStateOf<BookModality?>(null) }
    var focusQuery by remember { mutableStateOf("") }

    var selectedDepth by remember(defaultDepth) { mutableStateOf(defaultDepth) }

    val modalityChoices = remember {
        listOf(
            null to "自动识别",
            BookModality.NARRATIVE to "小说与叙事",
            BookModality.ARGUMENT to "人文与社科",
            BookModality.CONCEPT_STEM to "理工与医学",
            BookModality.CLASSICAL_HISTORY to "史籍与文献",
            BookModality.DISCRETE_REF to "诗词与工具书",
        )
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = EBookTheme.spacing.lg, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp),
    ) {
        // 书籍抬头
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            if (bookTitle.isNotBlank()) {
                Text(
                    text = bookTitle,
                    style = EBookTheme.typography.bookDisplayTitle,
                    color = colors.textPrimary,
                )
            }
            val subMeta = buildList {
                if (bookAuthor.isNotBlank()) add(bookAuthor)
                if (selectedModality == null) {
                    val label = modalityChoices.firstOrNull { it.first == detectedModality }?.second
                    add(if (detectedModality == null) "开始分析时识别体裁" else "识别体裁：$label")
                }
            }.joinToString(" · ")
            Text(
                text = subMeta,
                fontSize = 13.sp,
                color = colors.textSecondary,
            )
        }

        ArcaneDivider()

        // 1. 书籍体裁
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(
                text = "体裁与导读结构",
                style = EBookTheme.typography.sectionTitle,
                color = colors.textPrimary,
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                modalityChoices.forEach { (mod, label) ->
                    LiquidFillChip(
                        label = label,
                        selected = selectedModality == mod,
                        onClick = { selectedModality = mod },
                        unselectedContainerColor = colors.surfacePrimary,
                        selectedContainerColor = colors.accentContainer,
                        unselectedLabelColor = colors.textSecondary,
                        selectedLabelColor = colors.onAccentContainer,
                        minHeight = 32.dp,
                    )
                }
            }
        }

        ArcaneDivider()

        // 2. 分析精细度
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                text = "分析深度",
                style = EBookTheme.typography.sectionTitle,
                color = colors.textPrimary,
            )
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(EBookTheme.radius.card))
                    .background(colors.surfacePrimary),
            ) {
                AnalysisDepth.entries.forEachIndexed { idx, depth ->
                    val selected = selectedDepth == depth
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { selectedDepth = depth }
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(
                            modifier = Modifier
                                .size(16.dp)
                                .clip(CircleShape)
                                .border(
                                    width = if (selected) 5.dp else 1.4.dp,
                                    color = if (selected) colors.accent else colors.textTertiary,
                                    shape = CircleShape,
                                ),
                        )
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(
                                text = depth.label,
                                fontSize = 14.5.sp,
                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                color = if (selected) colors.textPrimary else colors.textSecondary,
                            )
                            Spacer(Modifier.height(2.dp))
                            Text(
                                text = depth.description,
                                fontSize = 12.sp,
                                lineHeight = 18.sp,
                                color = colors.textSecondary,
                            )
                        }
                    }
                    if (idx < AnalysisDepth.entries.lastIndex) {
                        ArcaneDivider()
                    }
                }
            }
        }

        ArcaneDivider()

        // 3. 关注重点（选填）
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                text = "关注重点（选填）",
                style = EBookTheme.typography.sectionTitle,
                color = colors.textPrimary,
            )
            AppTextField(
                value = focusQuery,
                onValueChange = { focusQuery = it },
                modifier = Modifier.fillMaxWidth(),
                minLines = 2,
                maxLines = 4,
            )
        }

        Spacer(Modifier.height(4.dp))

        // 启动按钮
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (hasExistingReports) {
                TextButton(
                    onClick = onCancelForm,
                    modifier = Modifier.height(46.dp),
                ) {
                    Text("返回已有结果", color = colors.textSecondary, fontSize = 14.sp)
                }
            }
            Button(
                onClick = {
                    onStart(
                        AnalysisRequest(
                            depth = selectedDepth,
                            modalityOverride = selectedModality,
                            focusQuery = focusQuery.trim(),
                        )
                    )
                },
                shape = RoundedCornerShape(EBookTheme.radius.card),
                colors = ButtonDefaults.buttonColors(
                    containerColor = colors.accent,
                    contentColor = colors.onAccent,
                ),
                modifier = Modifier
                    .weight(1f)
                    .height(46.dp),
            ) {
                Text("开始分析", fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
            }
        }

        Spacer(Modifier.height(20.dp))
    }
}

@Composable
private fun AnalysisProgressView(
    state: DecomposeState.Generating,
    bookTitle: String,
    onContinueInBackground: () -> Unit,
    onRequestCancel: () -> Unit,
) {
    val colors = EBookTheme.colors
    var nowMs by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(state.startedAtMs) {
        while (true) {
            delay(1_000L)
            nowMs = System.currentTimeMillis()
        }
    }
    val elapsedSec = ((nowMs - state.startedAtMs) / 1000L).coerceAtLeast(0L)
    val elapsedText = "%02d:%02d".format(elapsedSec / 60, elapsedSec % 60)
    val progress = if (state.total > 0) {
        (state.done.toFloat() / state.total.toFloat()).coerceIn(0.02f, 0.99f)
    } else 0.05f

    val stages = listOf("逐章整理", "关系脉络", "核查原文", "撰写导读")

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = EBookTheme.spacing.lg, vertical = 24.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            if (bookTitle.isNotBlank()) {
                Text(
                    text = bookTitle,
                    style = EBookTheme.typography.sectionTitle,
                    color = colors.textPrimary,
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = state.stageTitle,
                    fontSize = 13.5.sp,
                    fontWeight = FontWeight.Medium,
                    color = colors.accent,
                )
                Text(
                    text = "已用时 $elapsedText · ${state.done}/${state.total}",
                    style = EBookTheme.typography.numericCaption,
                    color = colors.textTertiary,
                )
            }
        }

        LinearProgressIndicator(
            progress = { progress },
            modifier = Modifier
                .fillMaxWidth()
                .height(5.dp)
                .clip(RoundedCornerShape(3.dp)),
            color = colors.accent,
            trackColor = colors.divider,
        )

        // 四步阶段条
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            stages.forEachIndexed { index, label ->
                val stepNo = index + 1
                val active = stepNo == state.stageIndex
                val finished = stepNo < state.stageIndex
                Text(
                    text = "${stepNo}.${label}",
                    fontSize = 12.sp,
                    fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                    color = when {
                        active -> colors.accent
                        finished -> colors.textPrimary
                        else -> colors.textTertiary
                    },
                )
            }
        }

        Text(
            text = state.currentStepText,
            fontSize = 13.5.sp,
            lineHeight = 20.sp,
            color = colors.textSecondary,
        )

        if (state.recentNotes.isNotEmpty()) {
            ArcaneDivider()
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "最近整理记录",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                    color = colors.textTertiary,
                )
                state.recentNotes.forEach { note ->
                    Text(
                        text = "· $note",
                        fontSize = 12.5.sp,
                        lineHeight = 18.5.sp,
                        color = colors.textSecondary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }

        Spacer(Modifier.height(8.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TextButton(onClick = onRequestCancel) {
                Text("停止分析", fontSize = 13.5.sp, color = colors.danger)
            }
            Spacer(Modifier.weight(1f))
            Button(
                onClick = onContinueInBackground,
                shape = RoundedCornerShape(EBookTheme.radius.card),
                colors = ButtonDefaults.buttonColors(
                    containerColor = colors.surfacePrimary,
                    contentColor = colors.textPrimary,
                ),
            ) {
                Text("后台继续阅读", fontSize = 13.5.sp)
            }
        }
    }
}

@Composable
private fun RetryPromptView(
    state: DecomposeState.NeedsRetry,
    onRetry: () -> Unit,
    onStop: () -> Unit,
) {
    val colors = EBookTheme.colors
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 28.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = "网络请求超时",
            style = EBookTheme.typography.sectionTitle,
            color = colors.textPrimary,
        )
        Spacer(Modifier.height(8.dp))
        Text(
            text = "在整理「${state.label}」时未收到完整摘要（已完成 ${state.done}/${state.total}）。是否重试该步骤？",
            fontSize = 14.sp,
            lineHeight = 21.sp,
            color = colors.textSecondary,
        )
        Spacer(Modifier.height(20.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            TextButton(onClick = onStop) {
                Text("停止并保留进度", color = colors.textSecondary)
            }
            Button(
                onClick = onRetry,
                colors = ButtonDefaults.buttonColors(
                    containerColor = colors.accent,
                    contentColor = colors.onAccent,
                ),
                shape = RoundedCornerShape(EBookTheme.radius.card),
            ) {
                Text("重试")
            }
        }
    }
}

@Composable
private fun AnalysisErrorView(
    message: String,
    onReconfigure: () -> Unit,
) {
    val colors = EBookTheme.colors
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 28.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = "未能完成分析",
            style = EBookTheme.typography.sectionTitle,
            color = colors.textPrimary,
        )
        Spacer(Modifier.height(8.dp))
        Text(
            text = message,
            fontSize = 14.sp,
            lineHeight = 21.sp,
            color = colors.textSecondary,
        )
        Spacer(Modifier.height(20.dp))
        Button(
            onClick = onReconfigure,
            colors = ButtonDefaults.buttonColors(
                containerColor = colors.accent,
                contentColor = colors.onAccent,
            ),
            shape = RoundedCornerShape(EBookTheme.radius.card),
        ) {
            Text("返回重新设置")
        }
    }
}

@Composable
private fun AnalysisResultView(
    bookId: Long,
    bookTitle: String,
    decomposition: BookDecomposition,
    allReports: List<BookDecomposition>,
    entityLedger: List<ChapterEntityLedger>,
    audioPlayer: DialogueAudioPlayer,
    loadingChapterStructure: String?,
    onSelectReport: (Long) -> Unit,
    onOpenCitation: (ref: String, context: String) -> Unit,
    onLoadChapterStructure: (chapterIndex: Int, chapterTitle: String, onReady: (OutlineNode) -> Unit) -> Unit,
    onSaveAnnotation: (selectedText: String, noteText: String, chapterHint: String) -> Unit,
    onActiveTreeChanged: (label: String, root: OutlineNode, direction: TreeDirection) -> Unit,
    onJumpToChapter: (String) -> Unit,
) {
    val colors = EBookTheme.colors
    var currentTabIndex by remember(bookId) { mutableIntStateOf(0) }
    val currentTab = AnalysisMainTab.entries[currentTabIndex]

    var chapterDrillTitle by remember(decomposition.id) { mutableStateOf<String?>(null) }
    var chapterDrillRoot by remember(decomposition.id) { mutableStateOf<OutlineNode?>(null) }
    var pendingIndexQuery by remember(decomposition.id) { mutableStateOf("") }

    Column(modifier = Modifier.fillMaxSize()) {
        // 多份分析记录切换条（存在 ≥2 份记录时展示）
        if (allReports.size > 1) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = EBookTheme.spacing.lg, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                allReports.forEach { r ->
                    val label = r.reportTitle.ifBlank { AnalysisDepth.fromKey(r.tier).label }
                    LiquidFillChip(
                        label = label,
                        selected = r.id == decomposition.id,
                        onClick = { onSelectReport(r.id) },
                        unselectedContainerColor = colors.surfacePrimary,
                        selectedContainerColor = colors.accentContainer,
                        unselectedLabelColor = colors.textSecondary,
                        selectedLabelColor = colors.onAccentContainer,
                        minHeight = 28.dp,
                        horizontalPadding = 11.dp,
                    )
                }
            }
        }

        // 四主视图切换栏：导读 · 结构 · 关系 · 索引
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = EBookTheme.spacing.lg, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            AnalysisMainTab.entries.forEachIndexed { idx, tab ->
                LiquidFillChip(
                    label = tab.label,
                    selected = currentTabIndex == idx,
                    onClick = { currentTabIndex = idx },
                    unselectedContainerColor = colors.surfacePrimary,
                    selectedContainerColor = colors.accent,
                    unselectedLabelColor = colors.textSecondary,
                    selectedLabelColor = colors.onAccent,
                    modifier = Modifier.weight(1f),
                    minHeight = 33.dp,
                    horizontalPadding = 8.dp,
                )
            }
        }

        ArcaneDivider()

        // 当前主视图内容
        when (currentTab) {
            AnalysisMainTab.GUIDE -> {
                ReadingGuideTab(
                    decomposition = decomposition,
                    audioPlayer = audioPlayer,
                    loadingChapterStructure = loadingChapterStructure,
                    onOpenChapterStructure = { chIdx, chTitle ->
                        val cached = decomposition.extra.chapterStructures[chIdx]
                        if (cached != null) {
                            chapterDrillTitle = chTitle
                            chapterDrillRoot = cached
                            currentTabIndex = AnalysisMainTab.STRUCTURE.ordinal
                        } else {
                            onLoadChapterStructure(chIdx, chTitle) { node ->
                                chapterDrillTitle = chTitle
                                chapterDrillRoot = node
                                currentTabIndex = AnalysisMainTab.STRUCTURE.ordinal
                            }
                        }
                    },
                    onCitationTap = onOpenCitation,
                    onSaveAnnotation = onSaveAnnotation,
                    onJumpToChapter = onJumpToChapter,
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                )
            }

            AnalysisMainTab.STRUCTURE -> {
                StructureMapTab(
                    decomposition = decomposition,
                    bookTitle = bookTitle,
                    entityLedger = entityLedger,
                    chapterDrillTitle = chapterDrillTitle,
                    chapterDrillRoot = chapterDrillRoot,
                    loadingChapterStructure = loadingChapterStructure,
                    onExitChapterDrill = {
                        chapterDrillTitle = null
                        chapterDrillRoot = null
                    },
                    onOpenChapterStructure = { chIdx, chTitle ->
                        val cached = decomposition.extra.chapterStructures[chIdx]
                        if (cached != null) {
                            chapterDrillTitle = chTitle
                            chapterDrillRoot = cached
                        } else {
                            onLoadChapterStructure(chIdx, chTitle) { node ->
                                chapterDrillTitle = chTitle
                                chapterDrillRoot = node
                            }
                        }
                    },
                    onActiveTreeChanged = onActiveTreeChanged,
                    onJumpToChapter = onJumpToChapter,
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                )
            }

            AnalysisMainTab.RELATIONS -> {
                RelationMapTab(
                    decomposition = decomposition,
                    entityLedger = entityLedger,
                    onCitationTap = onOpenCitation,
                    onInspectEntityInIndex = { entityName ->
                        pendingIndexQuery = entityName
                        currentTabIndex = AnalysisMainTab.INDEX.ordinal
                    },
                    onJumpToChapter = onJumpToChapter,
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                )
            }

            AnalysisMainTab.INDEX -> {
                EntityIndexTab(
                    decomposition = decomposition,
                    entityLedger = entityLedger,
                    initialQuery = pendingIndexQuery,
                    onConsumedInitialQuery = { pendingIndexQuery = "" },
                    onJumpToChapter = onJumpToChapter,
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                )
            }
        }
    }
}

@Composable
private fun PassagePreviewSheet(
    preview: PassagePreview,
    onDismiss: () -> Unit,
    onSaveAnnotation: () -> Unit,
    onJumpToChapter: () -> Unit,
) {
    val colors = EBookTheme.colors
    val cleanTitle = preview.chapterTitle.replace(Regex("""（#\d+）$"""), "").ifBlank { "原书段落" }

    AppBottomSheet(
        title = cleanTitle,
        onDismissRequest = onDismiss,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (preview.queryHint.isNotBlank()) {
                Text(
                    text = "核对依据：${preview.queryHint}",
                    fontSize = 12.sp,
                    color = colors.textTertiary,
                )
            }

            SelectionContainer {
                Text(
                    text = preview.passage,
                    fontSize = 15.sp,
                    lineHeight = 24.sp,
                    color = colors.textPrimary,
                )
            }

            ArcaneDivider()

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TextButton(onClick = onSaveAnnotation) {
                    Icon(
                        imageVector = ArcaneIcons.HighlightMarker,
                        contentDescription = null,
                        tint = colors.accent,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(Modifier.width(6.dp))
                    Text("保存为批注", fontSize = 13.5.sp, color = colors.accent)
                }

                Button(
                    onClick = onJumpToChapter,
                    shape = RoundedCornerShape(EBookTheme.radius.card),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = colors.accent,
                        contentColor = colors.onAccent,
                    ),
                ) {
                    Text("阅读本章原文", fontSize = 13.5.sp)
                }
            }
        }
    }
}
