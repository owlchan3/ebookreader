package com.ebookreader.ui.detail

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.ScrollState
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Cloud
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Save
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.graphics.Color
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.viewmodel.compose.viewModel
import com.ebookreader.ui.common.AppBottomSheet
import com.ebookreader.ui.common.AppConfirmDialog
import com.ebookreader.ui.common.AppDropdownMenu
import com.ebookreader.ui.common.AppDropdownMenuItem
import com.ebookreader.ui.common.AppTextField
import com.ebookreader.ui.common.ArcaneDivider
import com.ebookreader.ui.common.AnimatedFlowItem
import com.ebookreader.ui.common.ArcaneIcons
import com.ebookreader.ui.common.LiquidFillChip
import com.ebookreader.ui.common.PaperSkeletonBox
import com.ebookreader.ui.common.archivalPaperBackground
import com.ebookreader.ui.common.BookCover
import com.ebookreader.ui.common.EditorialTopBar
import com.ebookreader.ui.reader.BookCoverSnapshot
import com.ebookreader.ui.reader.LocalBookOpenTransitionController
import com.ebookreader.ui.theme.EBookTheme
import com.ebookreader.ui.theme.readTagChipColors

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun BookDetailScreen(
    bookId: Long,
    onReadClick: () -> Unit,
    onBack: () -> Unit,
    onBookClick: (Long) -> Unit = {},
    onDecomposeClick: (String) -> Unit = {},
    viewModel: BookDetailViewModel = viewModel(),
) {
    LaunchedEffect(bookId) { viewModel.loadBook(bookId) }

    // Reload book data when returning from reader (screen RESUMEs)
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                viewModel.reloadBook()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val book by viewModel.book.collectAsState()
    val tags by viewModel.tags.collectAsState()
    val allTags by viewModel.allTags.collectAsState()
    val isDeleted by viewModel.isDeleted.collectAsState()
    val relatedBooks by viewModel.relatedBooks.collectAsState()
    val allBooksForDialog by viewModel.allBooks.collectAsState()
    val showAddRelatedDialog by viewModel.showAddRelatedDialog.collectAsState()
    val hasDecomposition by viewModel.hasDecomposition.collectAsState()
    val decomposeStatus by viewModel.decomposeStatus.collectAsState()
    val existingDecomposeBookType by viewModel.existingDecomposeBookType.collectAsState()
    val keywords by viewModel.keywords.collectAsState()
    val isGeneratingKeywords by viewModel.isGeneratingKeywords.collectAsState()
    val recommendations by viewModel.recommendations.collectAsState()
    val isGeneratingRecommendations by viewModel.isGeneratingRecommendations.collectAsState()

    LaunchedEffect(isDeleted) { if (isDeleted) onBack() }

    var showDeleteDialog by remember { mutableStateOf(false) }
    var showNewTagDialog by remember { mutableStateOf(false) }
    var showEditDialog by remember { mutableStateOf(false) }
    var showEnlargeCover by remember { mutableStateOf(false) }
    var showDecomposeDialog by remember { mutableStateOf(false) }
    var showKeywords by remember { mutableStateOf(false) }
    var showRecommend by remember { mutableStateOf(false) }
    val recommendEnabled = remember { viewModel.isRecommendEnabled() }
    var showMenu by remember { mutableStateOf(false) }
    val context = LocalContext.current
    val snackbarHostState = remember { SnackbarHostState() }
    val scrollState = rememberScrollState()
    val coverMessage by viewModel.coverMessage.collectAsState()
    val updateMessage by viewModel.updateMessage.collectAsState()
    val keywordMessage by viewModel.keywordMessage.collectAsState()
    val isUpdating by viewModel.isUpdating.collectAsState()
    val readTagColors = readTagChipColors()

    val coverPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.GetContent()
    ) { uri -> uri?.let { viewModel.updateCover(it) } }

    val updateFilePicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri -> uri?.let { viewModel.updateBook(it) } }

    LaunchedEffect(coverMessage) {
        coverMessage?.let {
            snackbarHostState.showSnackbar(it)
            viewModel.clearCoverMessage()
        }
    }
    LaunchedEffect(updateMessage) {
        updateMessage?.let {
            snackbarHostState.showSnackbar(it)
            viewModel.clearUpdateMessage()
        }
    }
    LaunchedEffect(keywordMessage) {
        keywordMessage?.let {
            snackbarHostState.showSnackbar(it)
            viewModel.clearKeywordMessage()
        }
    }

    Scaffold(
        modifier = Modifier.archivalPaperBackground(EBookTheme.colors.background),
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        snackbarHost = { SnackbarHost(snackbarHostState) },
        containerColor = Color.Transparent,
    ) { padding ->
        val currentBook = book ?: return@Scaffold
        Box(
            Modifier
                .fillMaxSize()
                .padding(padding),
        ) {
            Column(
                Modifier
                    .fillMaxSize()
                    .verticalScroll(scrollState),
            ) {
                // 1. 全宽沉浸氛围渐变头图（直抵顶部，消除顶栏上方大片空白；通过 lambda 延迟读滚动值，避免整页重组）
                val transitionController = LocalBookOpenTransitionController.current
                BookDetailHeaderSection(
                    book = currentBook,
                    aiEnabled = viewModel.isAiEnabled(),
                    decomposeStatus = decomposeStatus,
                    onEnlargeCover = { showEnlargeCover = true },
                    onReadClick = {
                        if (transitionController != null) {
                            transitionController.startOpen(
                                snapshot = BookCoverSnapshot(
                                    bookId = currentBook.id,
                                    title = currentBook.title,
                                    author = currentBook.author,
                                    format = currentBook.format,
                                    coverPath = currentBook.coverPath,
                                ),
                                onNavigateToReader = onReadClick,
                            )
                        } else {
                            onReadClick()
                        }
                    },
                    onDecomposeAction = {
                        if (hasDecomposition) {
                            onDecomposeClick(existingDecomposeBookType)
                        } else {
                            // 直接进入 AI 分析页的配置面板（可选 5 模态 / 档位 / 定向视角，再点开始）
                            onDecomposeClick("auto")
                        }
                    },
                    topBarClearance = true,
                    scrollOffsetProvider = { scrollState.value },
                )

                // 2. 下方无套娃呼吸感分段区（采用 Art Deco 细丝菱形分割线）
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = EBookTheme.spacing.lg, vertical = EBookTheme.spacing.xs),
                ) {
                    // ── 简介 ──
                    if (currentBook.description.isNotEmpty()) {
                        ArcaneDivider()
                        Spacer(Modifier.height(EBookTheme.spacing.md))
                        BookDescriptionSection(description = currentBook.description)
                        Spacer(Modifier.height(EBookTheme.spacing.lg))
                    }

                    // ── 标签 / 关键词 ──
                    ArcaneDivider()
                    Spacer(Modifier.height(EBookTheme.spacing.md))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        AnimatedContent(
                            targetState = showKeywords,
                            transitionSpec = {
                                (slideInVertically(tween(220, easing = FastOutSlowInEasing)) { if (targetState) it / 3 else -it / 3 } +
                                    fadeIn(tween(220))) togetherWith
                                    (slideOutVertically(tween(150)) { if (targetState) -it / 3 else it / 3 } +
                                        fadeOut(tween(140)))
                            },
                            label = "detail_tags_title",
                        ) { showingKeywords ->
                            Text(
                                text = if (showingKeywords) "关键词" else "标签",
                                style = EBookTheme.typography.sectionTitle,
                                color = EBookTheme.colors.textPrimary,
                            )
                        }
                        Spacer(Modifier.weight(1f))
                        DetailSegmentedPill(
                            firstLabel = "标签",
                            secondLabel = "关键词",
                            isSecondSelected = showKeywords,
                            onSelectSecond = { showKeywords = it },
                        )
                        AnimatedVisibility(
                            visible = !showKeywords,
                            enter = expandHorizontally(tween(220, easing = FastOutSlowInEasing), expandFrom = Alignment.End) +
                                fadeIn(tween(200)),
                            exit = shrinkHorizontally(tween(200, easing = FastOutSlowInEasing), shrinkTowards = Alignment.End) +
                                fadeOut(tween(140)),
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Spacer(Modifier.width(EBookTheme.spacing.xs))
                                IconButton(onClick = { showNewTagDialog = true }, modifier = Modifier.size(32.dp)) {
                                    Icon(ArcaneIcons.CrossPlus, "新建标签", Modifier.size(19.dp), tint = EBookTheme.colors.accent)
                                }
                            }
                        }
                    }
                Spacer(Modifier.height(EBookTheme.spacing.md))
                AnimatedContent(
                    targetState = showKeywords,
                    transitionSpec = {
                        (slideInHorizontally(tween(280, easing = FastOutSlowInEasing)) { if (targetState) it / 8 else -it / 8 } +
                            fadeIn(tween(260))) togetherWith
                            (slideOutHorizontally(tween(200, easing = FastOutSlowInEasing)) { if (targetState) -it / 10 else it / 10 } +
                                fadeOut(tween(160))) using SizeTransform(clip = false)
                    },
                    label = "detail_tags_switch",
                ) { showingKeywords ->
                if (showingKeywords) {
                    when {
                        isGeneratingKeywords -> {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(vertical = EBookTheme.spacing.md),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(16.dp),
                                    strokeWidth = 2.dp,
                                    color = EBookTheme.colors.accent,
                                )
                                Text(
                                    "正在提取关键词…",
                                    fontSize = 13.sp,
                                    color = EBookTheme.colors.textSecondary,
                                )
                            }
                        }
                        keywords.isEmpty() -> {
                            Column {
                                OutlinedButton(
                                    onClick = { viewModel.generateKeywords() },
                                    shape = RoundedCornerShape(EBookTheme.radius.pill),
                                ) {
                                    Icon(Icons.Default.Cloud, null, Modifier.size(18.dp))
                                    Spacer(Modifier.width(EBookTheme.spacing.sm))
                                    Text("生成关键词")
                                }
                                Spacer(Modifier.height(EBookTheme.spacing.sm))
                                Text(
                                    "本地统计 + AI 语义提取本书关键词（首次生成约需数秒）",
                                    fontSize = 12.sp,
                                    color = EBookTheme.colors.textSecondary,
                                )
                            }
                        }
                        else -> {
                            WordCloud(keywords = keywords)
                            Spacer(Modifier.height(EBookTheme.spacing.xs))
                            TextButton(onClick = { viewModel.generateKeywords() }) {
                                Icon(ArcaneIcons.RefreshCycle, null, Modifier.size(16.dp))
                                Spacer(Modifier.width(EBookTheme.spacing.xs))
                                Text("重新生成")
                            }
                        }
                    }
                } else {
                    val tagHaptic = androidx.compose.ui.platform.LocalHapticFeedback.current
                    val selectedIds = tags.map { it.id }.toSet()
                    val sortedTags = allTags.sortedByDescending { it.id in selectedIds }
                    // 先让标签 2D FLIP 飞移归位（280ms），落地后再触发液面升降动画（220ms 延迟）；若位置未变则立即升降
                    var lastTappedTagId by remember(bookId) { mutableStateOf<Long?>(null) }
                    var lastTappedMoved by remember(bookId) { mutableStateOf(false) }

                    FlowRow(
                        modifier = Modifier.animateContentSize(animationSpec = tween(260)),
                        horizontalArrangement = Arrangement.spacedBy(EBookTheme.spacing.sm),
                        verticalArrangement = Arrangement.spacedBy(EBookTheme.spacing.sm),
                    ) {
                        sortedTags.forEachIndexed { currentIdx, tag ->
                            key(tag.id) {
                                val isSelected = tag.id in selectedIds
                                val isSpecial = tag.isReadTag || tag.isPinTag
                                val fillDelay = if (tag.id == lastTappedTagId && lastTappedMoved) 220L else 0L
                                AnimatedFlowItem(itemKey = tag.id) {
                                    LiquidFillChip(
                                        label = tag.name,
                                        selected = isSelected,
                                        fillDelayMillis = fillDelay,
                                        onClick = {
                                            tagHaptic.performHapticFeedback(
                                                androidx.compose.ui.hapticfeedback.HapticFeedbackType.TextHandleMove,
                                            )
                                            val nextSelectedIds = if (isSelected) selectedIds - tag.id else selectedIds + tag.id
                                            val nextIdx = allTags
                                                .sortedByDescending { it.id in nextSelectedIds }
                                                .indexOfFirst { it.id == tag.id }
                                            lastTappedTagId = tag.id
                                            lastTappedMoved = nextIdx != currentIdx
                                            if (isSelected) viewModel.removeTag(tag.id)
                                            else viewModel.addTag(tag.id)
                                        },
                                        unselectedContainerColor = if (isSpecial) readTagColors.container else EBookTheme.colors.surfaceElevated,
                                        selectedContainerColor = if (isSpecial) readTagColors.selectedContainer else EBookTheme.colors.accentContainer,
                                        unselectedLabelColor = if (isSpecial) readTagColors.label else EBookTheme.colors.textSecondary,
                                        selectedLabelColor = if (isSpecial) readTagColors.selectedLabel else EBookTheme.colors.onAccentContainer,
                                    )
                                }
                            }
                        }
                    }
                    if (allTags.isEmpty() && tags.isEmpty()) {
                        Text("点击 + 新建标签", color = EBookTheme.colors.textTertiary)
                    }
                }
                }

                // ── 相关书籍 / 推荐书籍 ──
                Spacer(Modifier.height(EBookTheme.spacing.lg))
                ArcaneDivider()
                Spacer(Modifier.height(EBookTheme.spacing.md))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    AnimatedContent(
                        targetState = showRecommend,
                        transitionSpec = {
                            (slideInVertically(tween(220, easing = FastOutSlowInEasing)) { if (targetState) it / 3 else -it / 3 } +
                                fadeIn(tween(220))) togetherWith
                                (slideOutVertically(tween(150)) { if (targetState) -it / 3 else it / 3 } +
                                    fadeOut(tween(140)))
                        },
                        label = "detail_related_title",
                    ) { showingRec ->
                        Text(
                            text = if (showingRec) "推荐书籍" else "相关书籍",
                            style = EBookTheme.typography.sectionTitle,
                            color = EBookTheme.colors.textPrimary,
                        )
                    }
                    Spacer(Modifier.weight(1f))
                    if (recommendEnabled) {
                        DetailSegmentedPill(
                            firstLabel = "相关",
                            secondLabel = "推荐",
                            isSecondSelected = showRecommend,
                            onSelectSecond = { selectRec ->
                                showRecommend = selectRec
                                if (selectRec) viewModel.ensureRecommendations()
                            },
                        )
                    }
                    AnimatedVisibility(
                        visible = !showRecommend,
                        enter = expandHorizontally(tween(220, easing = FastOutSlowInEasing), expandFrom = Alignment.End) +
                            fadeIn(tween(200)),
                        exit = shrinkHorizontally(tween(200, easing = FastOutSlowInEasing), shrinkTowards = Alignment.End) +
                            fadeOut(tween(140)),
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Spacer(Modifier.width(EBookTheme.spacing.xs))
                            IconButton(onClick = { viewModel.showAddRelatedDialog() }, modifier = Modifier.size(32.dp)) {
                                Icon(ArcaneIcons.CrossPlus, "添加相关书籍", Modifier.size(19.dp), tint = EBookTheme.colors.accent)
                            }
                        }
                    }
                }
                Spacer(Modifier.height(EBookTheme.spacing.md))
                AnimatedContent(
                    targetState = showRecommend,
                    transitionSpec = {
                        (slideInHorizontally(tween(280, easing = FastOutSlowInEasing)) { if (targetState) it / 8 else -it / 8 } +
                            fadeIn(tween(260))) togetherWith
                            (slideOutHorizontally(tween(200, easing = FastOutSlowInEasing)) { if (targetState) -it / 10 else it / 10 } +
                                fadeOut(tween(160))) using SizeTransform(clip = false)
                    },
                    label = "detail_related_switch",
                ) { showingRec ->
                if (showingRec) {
                    when {
                        isGeneratingRecommendations -> {
                            Column(
                                modifier = Modifier.fillMaxWidth().padding(vertical = EBookTheme.spacing.sm),
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                repeat(2) {
                                    PaperSkeletonBox(
                                        modifier = Modifier.fillMaxWidth().height(84.dp),
                                        cornerRadius = EBookTheme.radius.card,
                                    )
                                }
                            }
                        }
                        recommendations.isEmpty() -> {
                            Text("暂无推荐，多读几本或补充标签/简介后再试", color = EBookTheme.colors.textTertiary)
                        }
                        else -> {
                            Column(verticalArrangement = Arrangement.spacedBy(EBookTheme.spacing.md)) {
                                recommendations.forEach { item ->
                                    key(item.dismissKey) {
                                        RecommendationRow(
                                            item = item,
                                            onClick = {
                                                if (item.isLocal) {
                                                    onBookClick(item.bookId)
                                                } else {
                                                    item.link?.let { url ->
                                                        runCatching {
                                                            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                                                        }
                                                    }
                                                }
                                            },
                                        )
                                    }
                                }
                            }
                        }
                    }
                } else {
                    if (relatedBooks.isEmpty()) {
                        Text("点击 + 添加相关书籍", color = EBookTheme.colors.textTertiary)
                    } else {
                        Row(
                            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(EBookTheme.spacing.md),
                        ) {
                            relatedBooks.forEach { related ->
                                key(related.id) {
                                    RelatedBookCard(
                                        book = related,
                                        onClick = { onBookClick(related.id) },
                                        onRemove = { viewModel.removeRelatedBook(related.id) },
                                    )
                                }
                            }
                        }
                    }
                }
                }
                Spacer(Modifier.height(EBookTheme.spacing.xxl))
            }
            }

            // 悬浮沉浸式顶栏：独立隔离滚动状态读取，避免滑动 1px 引发整个详情页重组
            FloatingDetailTopBar(
                title = currentBook.title,
                scrollState = scrollState,
                isUpdating = isUpdating,
                showMenu = showMenu,
                onShowMenuChange = { showMenu = it },
                onBack = onBack,
                onEditClick = { showEditDialog = true },
                onUpdateFileClick = { updateFilePicker.launch(arrayOf("*/*")) },
                onDeleteClick = { showDeleteDialog = true },
            )
        }
    }

    if (showDeleteDialog) {
        AppConfirmDialog(
            title = "确认删除",
            message = "确定要删除《${book?.title}》吗？\n书籍文件不会被删除，仅从书架移除。",
            confirmText = "删除",
            isDanger = true,
            onConfirm = { viewModel.deleteBook(); showDeleteDialog = false },
            onDismiss = { showDeleteDialog = false },
        )
    }

    if (showNewTagDialog) {
        var newName by remember { mutableStateOf("") }
        AppBottomSheet(
            title = "新建标签",
            archiveCode = "NEW TAG",
            onDismissRequest = { showNewTagDialog = false },
        ) {
            AppTextField(
                value = newName,
                onValueChange = { newName = it },
                label = { Text("标签名称") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(EBookTheme.spacing.md))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = { showNewTagDialog = false }) { Text("取消") }
                Spacer(Modifier.width(EBookTheme.spacing.sm))
                Button(
                    onClick = {
                        if (newName.isNotBlank()) {
                            viewModel.createAndAddTag(newName.trim())
                            showNewTagDialog = false
                        }
                    },
                    enabled = newName.isNotBlank(),
                    shape = RoundedCornerShape(EBookTheme.radius.pill),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = EBookTheme.colors.accent,
                        contentColor = EBookTheme.colors.onAccent,
                    ),
                ) { Text("创建") }
            }
        }
    }

    // Add related book sheet
    if (showAddRelatedDialog) {
        val relatedIds = relatedBooks.map { it.id }
        AddRelatedBookDialog(
            allBooks = allBooksForDialog,
            currentBookId = bookId,
            relatedBookIds = relatedIds,
            onDismiss = { viewModel.dismissAddRelatedDialog() },
            onConfirm = { selectedIds ->
                selectedIds.forEach { viewModel.addRelatedBook(it) }
                viewModel.dismissAddRelatedDialog()
            },
        )
    }

    // Edit metadata bottom sheet
    if (showEditDialog && book != null) {
        val b = book!!
        var editTitle by remember { mutableStateOf(b.title) }
        var editAuthor by remember { mutableStateOf(b.author) }
        var editDesc by remember { mutableStateOf(b.description) }
        AppBottomSheet(
            title = "编辑书籍信息",
            archiveCode = "METADATA",
            onDismissRequest = { showEditDialog = false },
        ) {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                AppTextField(
                    value = editTitle,
                    onValueChange = { editTitle = it },
                    minLines = 1,
                    maxLines = 3,
                    label = { Text("书名") },
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(EBookTheme.spacing.md))
                AppTextField(
                    value = editAuthor,
                    onValueChange = { editAuthor = it },
                    minLines = 1,
                    maxLines = 3,
                    label = { Text("作者") },
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(EBookTheme.spacing.md))
                AppTextField(
                    value = editDesc,
                    onValueChange = { editDesc = it },
                    label = { Text("简介") },
                    modifier = Modifier.fillMaxWidth(),
                    minLines = 4,
                    maxLines = 8,
                )
                if (viewModel.isAiEnabled()) {
                    Spacer(Modifier.height(EBookTheme.spacing.sm))
                    val isGenerating by viewModel.isGeneratingDesc.collectAsState()
                    OutlinedButton(
                        onClick = {
                            viewModel.generateDescription { generated ->
                                editDesc = generated
                            }
                        },
                        modifier = Modifier.fillMaxWidth(),
                        enabled = !isGenerating,
                        shape = RoundedCornerShape(EBookTheme.radius.pill),
                    ) {
                        if (isGenerating) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.dp,
                            )
                            Spacer(Modifier.width(8.dp))
                            Text("AI 正在生成…")
                        } else {
                            Icon(ArcaneIcons.ArcaneStar, null, Modifier.size(17.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("AI 生成简介")
                        }
                    }
                }
                Spacer(Modifier.height(EBookTheme.spacing.md))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    TextButton(onClick = { showEditDialog = false }) { Text("取消") }
                    Spacer(Modifier.width(EBookTheme.spacing.sm))
                    Button(
                        onClick = {
                            viewModel.updateBookInfo(editTitle.trim(), editAuthor.trim(), editDesc.trim())
                            showEditDialog = false
                        },
                        shape = RoundedCornerShape(EBookTheme.radius.pill),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = EBookTheme.colors.accent,
                            contentColor = EBookTheme.colors.onAccent,
                        ),
                    ) { Text("保存") }
                }
            }
        }
    }

    // Enlarge cover dialog
    if (showEnlargeCover && book != null) {
        val b = book!!
        Dialog(onDismissRequest = { showEnlargeCover = false }) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(EBookTheme.radius.sheet))
                    .background(EBookTheme.colors.surfacePrimary)
                    .border(0.75.dp, EBookTheme.colors.divider, RoundedCornerShape(EBookTheme.radius.sheet))
                    .padding(EBookTheme.spacing.lg),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    b.title,
                    style = EBookTheme.typography.sectionTitle,
                    color = EBookTheme.colors.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(EBookTheme.spacing.md))
                BookCover(
                    title = b.title,
                    author = b.author,
                    format = b.format,
                    coverModel = b.coverPath,
                    elevation = 8.dp,
                    decodeWidthPx = 1080,
                    decodeHeightPx = 1520,
                    modifier = Modifier
                        .fillMaxWidth(0.82f)
                        .aspectRatio(0.71f),
                )
                Spacer(Modifier.height(EBookTheme.spacing.md))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                    TextButton(
                        onClick = { viewModel.saveCoverToGallery() },
                        enabled = b.coverPath != null,
                    ) {
                        Icon(Icons.Default.Save, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("保存到相册")
                    }
                    TextButton(onClick = { coverPicker.launch("image/*") }) {
                        Icon(Icons.Default.PhotoLibrary, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("更换封面")
                    }
                }
            }
        }
    }

    // AI 分析二次确认框
    if (showDecomposeDialog) {
        AppConfirmDialog(
            title = "AI 分析",
            archiveCode = "ANALYSIS",
            message = "将用 AI 深度分析本书（逐章摘要 + 全书总结），会消耗当前 AI 模型的 token，费用与书籍字数成正比，可能需要较长时间。\n\n书籍类型将自动识别。",
            confirmText = "开始分析",
            onConfirm = {
                showDecomposeDialog = false
                onDecomposeClick("auto")
            },
            onDismiss = { showDecomposeDialog = false },
        )
    }
}

@Composable
private fun FloatingDetailTopBar(
    title: String,
    scrollState: ScrollState,
    isUpdating: Boolean,
    showMenu: Boolean,
    onShowMenuChange: (Boolean) -> Unit,
    onBack: () -> Unit,
    onEditClick: () -> Unit,
    onUpdateFileClick: () -> Unit,
    onDeleteClick: () -> Unit,
) {
    val collapseFraction by remember(scrollState) {
        derivedStateOf { (scrollState.value / 180f).coerceIn(0f, 1f) }
    }
    val showTopTitle by remember(scrollState) {
        derivedStateOf { scrollState.value > 100 }
    }
    val showBottomRule by remember(scrollState) {
        derivedStateOf { scrollState.value > 153 }
    }
    val titleAlpha by animateFloatAsState(
        targetValue = if (showTopTitle) 1f else 0f,
        animationSpec = tween(200, easing = FastOutSlowInEasing),
        label = "detail_top_title_alpha",
    )
    EditorialTopBar(
        title = title,
        titleAlpha = titleAlpha,
        containerColor = EBookTheme.colors.background.copy(alpha = 0.96f * collapseFraction),
        showBottomRule = showBottomRule,
        navigationIcon = {
            IconButton(onClick = onBack) {
                Icon(ArcaneIcons.ArrowBack, contentDescription = "返回", Modifier.size(21.dp))
            }
        },
        actions = {
            IconButton(onClick = onEditClick) {
                Icon(ArcaneIcons.QuillNib, contentDescription = "编辑", Modifier.size(19.dp))
            }
            Box {
                IconButton(onClick = { onShowMenuChange(true) }) {
                    Icon(ArcaneIcons.DiamondMore, contentDescription = "更多", Modifier.size(19.dp))
                }
                AppDropdownMenu(
                    expanded = showMenu,
                    onDismissRequest = { onShowMenuChange(false) },
                    headerLabel = "ACTIONS",
                ) {
                    AppDropdownMenuItem(
                        text = "更新书籍文件",
                        icon = ArcaneIcons.TimeRewind,
                        enabled = !isUpdating,
                        onClick = { onShowMenuChange(false); onUpdateFileClick() },
                    )
                    HorizontalDivider(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 2.dp),
                        thickness = 0.5.dp,
                        color = EBookTheme.colors.divider,
                    )
                    AppDropdownMenuItem(
                        text = "删除书籍",
                        icon = ArcaneIcons.TrashCanister,
                        isDanger = true,
                        onClick = { onShowMenuChange(false); onDeleteClick() },
                    )
                }
            }
        },
    )
}
