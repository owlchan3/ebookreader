package com.ebookreader.ui.bookshelf

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.runtime.mutableIntStateOf
import kotlinx.coroutines.coroutineScope
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.automirrored.filled.LibraryBooks
import androidx.compose.material.icons.automirrored.filled.Sort
import androidx.compose.material.icons.automirrored.filled.Backspace
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SelectAll
import androidx.compose.material.icons.filled.Sell
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.InputChip
import androidx.compose.material3.InputChipDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import com.ebookreader.ui.common.AppTextField
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.ebookreader.MainActivity
import com.ebookreader.di.Injector
import com.ebookreader.domain.model.Book
import com.ebookreader.domain.model.Tag
import com.ebookreader.domain.model.TagGroup
import com.ebookreader.ui.common.AppBottomSheet
import com.ebookreader.ui.common.AppConfirmDialog
import com.ebookreader.ui.common.AppDropdownMenu
import com.ebookreader.ui.common.AppDropdownMenuItem
import com.ebookreader.ui.common.ArcaneDivider
import com.ebookreader.ui.common.ArcaneIcons
import com.ebookreader.ui.common.BookCover
import com.ebookreader.ui.common.EditorialTopBar
import com.ebookreader.ui.common.LiquidFillChip
import com.ebookreader.ui.common.VerticalScrollbar
import com.ebookreader.ui.common.archivalPaperBackground
import com.ebookreader.ui.common.computeCoverProgressFraction
import com.ebookreader.ui.common.computeLazyGridScrollFraction
import com.ebookreader.ui.common.scrollLazyGridToFraction
import com.ebookreader.ui.theme.EBookTheme
import com.ebookreader.ui.theme.readTagChipColors
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class, ExperimentalLayoutApi::class)
@Composable
fun BookshelfScreen(
    onBookClick: (Long) -> Unit,
    onBookRead: (Long) -> Unit,
    viewModel: BookshelfViewModel = viewModel(),
) {
    val books by viewModel.books.collectAsState()
    val isImporting by viewModel.isImporting.collectAsState()
    val importProgress by viewModel.importProgress.collectAsState()
    val importError by viewModel.importError.collectAsState()
    val selectedIds by viewModel.selectedIds.collectAsState()
    val isSelectionMode by viewModel.isSelectionMode.collectAsState()
    val searchQuery by viewModel.searchQuery.collectAsState()
    val allTags by viewModel.allTags.collectAsState()
    val tagGroups by viewModel.tagGroups.collectAsState()
    val selectedTagIds by viewModel.selectedTagIds.collectAsState()
    val selectedTagGroupId by viewModel.selectedTagGroupId.collectAsState()
    val searchMode by viewModel.searchMode.collectAsState()
    val sortMode by viewModel.sortMode.collectAsState()
    val batchOpMessage by viewModel.batchOpMessage.collectAsState()
    val showSearch by viewModel.showSearch.collectAsState()
    val tokens by viewModel.tokens.collectAsState()
    val cursorPos by viewModel.cursorPos.collectAsState()

    val haptic = androidx.compose.ui.platform.LocalHapticFeedback.current
    val scope = rememberCoroutineScope()

    // 书库是否显示阅读进度：设置页可改，这里监听偏好变化以便返回书库时立即生效。
    val context = LocalContext.current
    var showProgress by remember {
        mutableStateOf(Injector.apiKeyManager().isShowReadingProgress())
    }
    DisposableEffect(Unit) {
        val prefs = context.getSharedPreferences("ai_plugin_prefs", android.content.Context.MODE_PRIVATE)
        val listener = android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (key == "bookshelf_show_progress") showProgress = prefs.getBoolean(key, true)
        }
        prefs.registerOnSharedPreferenceChangeListener(listener)
        onDispose { prefs.unregisterOnSharedPreferenceChangeListener(listener) }
    }
    val gridState = rememberLazyGridState()
    val readTagColors = readTagChipColors()

    // 切换排序或标签分组时：
    // 1) 记录切入方向与切换前的书籍集合，覆盖「有相同书」与「完全无重叠」两类动效；
    // 2) 在切换触发与异步 Room 数据返回后都强制 scrollToItem(0)，彻底消除锚定滞留不回顶问题。
    val shelfOrder = remember(tagGroups) { listOf<Long?>(null) + tagGroups.map { it.id } }
    var lastScrollKey by remember { mutableStateOf(sortMode to selectedTagGroupId) }
    var lastShelfId by remember { mutableStateOf(selectedTagGroupId) }
    var pendingResetToTop by remember { mutableStateOf(false) }
    var transitionDir by remember { mutableIntStateOf(1) }
    var transitionNonce by remember { mutableIntStateOf(0) }
    var previousBookIds by remember { mutableStateOf<Set<Long>>(emptySet()) }

    val currentScrollKey = sortMode to selectedTagGroupId
    if (currentScrollKey != lastScrollKey) {
        val oldIdx = shelfOrder.indexOf(lastShelfId)
        val newIdx = shelfOrder.indexOf(selectedTagGroupId)
        transitionDir = when {
            oldIdx >= 0 && newIdx >= 0 && oldIdx != newIdx -> if (newIdx > oldIdx) 1 else -1
            else -> 1
        }
        previousBookIds = books.map { it.id }.toSet()
        lastScrollKey = currentScrollKey
        lastShelfId = selectedTagGroupId
        pendingResetToTop = true
        transitionNonce++
    }

    LaunchedEffect(transitionNonce) {
        if (transitionNonce > 0) {
            gridState.scrollToItem(0)
        }
    }
    LaunchedEffect(books) {
        if (pendingResetToTop) {
            gridState.scrollToItem(0)
            pendingResetToTop = false
        }
    }

    var showSortMenu by remember { mutableStateOf(false) }
    var showDeleteDialog by remember { mutableStateOf(false) }
    var showBatchTagDialog by remember { mutableStateOf(false) }
    var showSaveGroupDialog by remember { mutableStateOf(false) }
    var newGroupName by remember { mutableStateOf("") }
    val snackbarHostState = remember { SnackbarHostState() }

    val filePickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments()
    ) { uris: List<Uri> -> if (uris.isNotEmpty()) viewModel.importBooks(uris) }

    // 「打开方式」传入的待导入文件
    val pendingImport by MainActivity.importRequests.collectAsState()
    LaunchedEffect(pendingImport) {
        pendingImport?.let { uri ->
            MainActivity.importRequests.value = null
            viewModel.importBooks(listOf(uri))
        }
    }

    LaunchedEffect(importError) {
        importError?.let { msg ->
            launch {
                snackbarHostState.showSnackbar(msg, duration = SnackbarDuration.Short)
            }
            delay(1800L)
            snackbarHostState.currentSnackbarData?.dismiss()
            viewModel.clearImportError()
        }
    }
    LaunchedEffect(batchOpMessage) {
        batchOpMessage?.let { msg ->
            launch {
                snackbarHostState.showSnackbar(msg, duration = SnackbarDuration.Short)
            }
            delay(1800L)
            snackbarHostState.currentSnackbarData?.dismiss()
            viewModel.clearBatchMessage()
        }
    }

    Scaffold(
        modifier = Modifier.archivalPaperBackground(EBookTheme.colors.background),
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        containerColor = Color.Transparent,
        topBar = {
            val topBarMode = when {
                isSelectionMode -> 2
                showSearch -> 1
                else -> 0
            }
            AnimatedContent(
                targetState = topBarMode,
                transitionSpec = {
                    when {
                        targetState == 1 -> {
                            (expandVertically(tween(240, easing = FastOutSlowInEasing), expandFrom = Alignment.Top) +
                                fadeIn(tween(200))) togetherWith
                                (fadeOut(tween(130)) + shrinkVertically(tween(180), shrinkTowards = Alignment.Top))
                        }
                        initialState == 1 -> {
                            (fadeIn(tween(220)) + slideInVertically(tween(220, easing = FastOutSlowInEasing)) { -it / 4 }) togetherWith
                                (shrinkVertically(tween(220, easing = FastOutSlowInEasing), shrinkTowards = Alignment.Top) +
                                    fadeOut(tween(150)))
                        }
                        else -> {
                            (fadeIn(tween(200)) + slideInVertically(tween(220, easing = FastOutSlowInEasing)) { -it / 5 }) togetherWith
                                fadeOut(tween(150))
                        }
                    }.using(SizeTransform(clip = false))
                },
                label = "bookshelf_top_bar_mode",
            ) { mode ->
                when (mode) {
                2 -> {
                    EditorialTopBar(
                        title = "已选 ${selectedIds.size} 本",
                        containerColor = EBookTheme.colors.accentContainer,
                        showBottomRule = true,
                        navigationIcon = {
                            IconButton(onClick = { viewModel.exitSelectionMode() }) {
                                Icon(ArcaneIcons.CloseCross, "取消", Modifier.size(20.dp))
                            }
                        },
                        actions = {
                            IconButton(onClick = { viewModel.selectAll() }) {
                                Icon(ArcaneIcons.SelectFrame, "全选", Modifier.size(20.dp))
                            }
                            IconButton(onClick = { showBatchTagDialog = true }) {
                                Icon(ArcaneIcons.ArchivalTag, "标签", Modifier.size(20.dp))
                            }
                            IconButton(onClick = { viewModel.associateSelected() }) {
                                Icon(ArcaneIcons.ChainLink, "关联", Modifier.size(20.dp))
                            }
                            IconButton(onClick = { showDeleteDialog = true }) {
                                Icon(ArcaneIcons.TrashCanister, "删除", Modifier.size(20.dp), tint = EBookTheme.colors.danger)
                            }
                        },
                    )
                }
                1 -> {
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .animateContentSize(androidx.compose.animation.core.tween(220))
                            .padding(top = 6.dp, bottom = 2.dp),
                    ) {
                        TokenEditor(
                            tokens = tokens,
                            cursorPos = cursorPos,
                            onCursorClick = { viewModel.moveCursorTo(it) },
                            onDeleteAtCursor = { viewModel.deleteAtCursor() },
                            onClearAll = { viewModel.closeSearch() },
                            query = searchQuery,
                            onQueryChange = { viewModel.setSearchQuery(it) },
                            isTagMode = searchMode == SearchMode.TAG,
                            onToggleSearchMode = {
                                haptic.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.TextHandleMove)
                                viewModel.toggleSearchMode()
                            },
                            modifier = Modifier.padding(horizontal = EBookTheme.spacing.lg),
                        )
                        // TAG 模式：运算符与快捷操作（退格 / 清空 / 保存）合为紧凑单行
                        androidx.compose.animation.AnimatedVisibility(
                            visible = searchMode == SearchMode.TAG,
                            enter = androidx.compose.animation.expandVertically() + androidx.compose.animation.fadeIn(),
                            exit = androidx.compose.animation.shrinkVertically() + androidx.compose.animation.fadeOut(),
                        ) {
                            Column(Modifier.fillMaxWidth()) {
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState())
                                    .padding(horizontal = EBookTheme.spacing.lg, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                OperatorTokenChip(
                                    label = "AND",
                                    bg = EBookTheme.colors.tokenAndBg,
                                    fg = EBookTheme.colors.tokenAndText,
                                    onClick = {
                                        haptic.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.TextHandleMove)
                                        viewModel.insertAnd()
                                    },
                                )
                                OperatorTokenChip(
                                    label = "OR",
                                    bg = EBookTheme.colors.tokenOrBg,
                                    fg = EBookTheme.colors.tokenOrText,
                                    onClick = {
                                        haptic.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.TextHandleMove)
                                        viewModel.insertOr()
                                    },
                                )
                                OperatorTokenChip(
                                    label = "NO",
                                    bg = EBookTheme.colors.tokenNoBg,
                                    fg = EBookTheme.colors.tokenNoText,
                                    onClick = {
                                        haptic.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.TextHandleMove)
                                        viewModel.insertNo()
                                    },
                                )
                                OperatorTokenChip(
                                    label = "(",
                                    bg = EBookTheme.colors.tokenParenBase.copy(alpha = 0.24f),
                                    fg = EBookTheme.colors.tokenParenText,
                                    onClick = {
                                        haptic.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.TextHandleMove)
                                        viewModel.insertOpenParen()
                                    },
                                )
                                OperatorTokenChip(
                                    label = ")",
                                    bg = EBookTheme.colors.tokenParenBase.copy(alpha = 0.24f),
                                    fg = EBookTheme.colors.tokenParenText,
                                    onClick = {
                                        haptic.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.TextHandleMove)
                                        viewModel.insertCloseParen()
                                    },
                                )
                                Box(
                                    Modifier
                                        .padding(horizontal = 2.dp)
                                        .width(0.8.dp)
                                        .height(16.dp)
                                        .background(EBookTheme.colors.divider),
                                )
                                TextButton(
                                    onClick = { viewModel.deleteAtCursor() },
                                    modifier = Modifier.height(28.dp),
                                    contentPadding = PaddingValues(horizontal = 6.dp),
                                ) {
                                    Icon(Icons.AutoMirrored.Filled.Backspace, null, Modifier.size(14.dp))
                                    Spacer(Modifier.width(3.dp))
                                    Text("退格", fontSize = 11.sp)
                                }
                                TextButton(
                                    onClick = { viewModel.clearTokens() },
                                    modifier = Modifier.height(28.dp),
                                    contentPadding = PaddingValues(horizontal = 6.dp),
                                ) {
                                    Icon(ArcaneIcons.TrashCanister, null, Modifier.size(14.dp),
                                        tint = EBookTheme.colors.danger)
                                    Spacer(Modifier.width(3.dp))
                                    Text("清空", fontSize = 11.sp, color = EBookTheme.colors.danger)
                                }
                                TextButton(
                                    onClick = {
                                        showSaveGroupDialog = true
                                        newGroupName = ""
                                    },
                                    enabled = tokens.isNotEmpty(),
                                    modifier = Modifier.height(28.dp),
                                    contentPadding = PaddingValues(horizontal = 6.dp),
                                ) {
                                    Icon(ArcaneIcons.BookmarkCatalogue, null, Modifier.size(14.dp))
                                    Spacer(Modifier.width(3.dp))
                                    Text("保存", fontSize = 11.sp)
                                }
                            }
                            // Tag chips to insert
                            if (allTags.isNotEmpty()) {
                                Column(
                                    Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = EBookTheme.spacing.lg, vertical = EBookTheme.spacing.xs)
                                        .height(80.dp)
                                        .verticalScroll(rememberScrollState()),
                                ) {
                                    FlowRow(
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        verticalArrangement = Arrangement.spacedBy(4.dp),
                                    ) {
                                        allTags.forEach { tag ->
                                            val isSelected = tag.id in selectedTagIds
                                            key(tag.id) {
                                                FilterChip(
                                                    selected = isSelected,
                                                    onClick = {
                                                        haptic.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.TextHandleMove)
                                                        viewModel.insertTagName(tag.name)
                                                    },
                                                    label = { Text(tag.name, fontSize = 12.sp) },
                                                    shape = RoundedCornerShape(EBookTheme.radius.pill),
                                                    border = null,
                                                    colors = if (tag.isReadTag || tag.isPinTag) {
                                                        FilterChipDefaults.filterChipColors(
                                                            containerColor = readTagColors.container,
                                                            labelColor = readTagColors.label,
                                                            selectedContainerColor = readTagColors.selectedContainer,
                                                            selectedLabelColor = readTagColors.selectedLabel,
                                                        )
                                                    } else FilterChipDefaults.filterChipColors(
                                                        containerColor = EBookTheme.colors.surfaceElevated,
                                                        labelColor = EBookTheme.colors.textSecondary,
                                                        selectedContainerColor = EBookTheme.colors.accentContainer,
                                                        selectedLabelColor = EBookTheme.colors.onAccentContainer,
                                                    ),
                                                    modifier = Modifier.height(30.dp),
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                            }
                        }
                        Spacer(Modifier.height(4.dp))
                        ArcaneDivider(Modifier.padding(horizontal = EBookTheme.spacing.lg))
                    }
                }
                else -> {
                    EditorialTopBar(
                        title = "我的书架",
                        archiveCode = "ARCHIVE",
                        actions = {
                            IconButton(onClick = { viewModel.openSearch() }) {
                                Icon(ArcaneIcons.SearchLens, "搜索", Modifier.size(20.dp), tint = EBookTheme.colors.textPrimary)
                            }
                            Box {
                                IconButton(onClick = { showSortMenu = !showSortMenu }) {
                                    Icon(ArcaneIcons.EditorialSort, "排序", Modifier.size(20.dp), tint = EBookTheme.colors.textPrimary)
                                }
                                AppDropdownMenu(
                                    expanded = showSortMenu,
                                    onDismissRequest = { showSortMenu = false },
                                    headerLabel = "SORT BY",
                                ) {
                                    AppDropdownMenuItem(
                                        text = "最近阅读",
                                        selected = sortMode == SortMode.RECENT,
                                        onClick = { viewModel.setSortMode(SortMode.RECENT); showSortMenu = false },
                                    )
                                    AppDropdownMenuItem(
                                        text = "按书名",
                                        selected = sortMode == SortMode.TITLE,
                                        onClick = { viewModel.setSortMode(SortMode.TITLE); showSortMenu = false },
                                    )
                                    AppDropdownMenuItem(
                                        text = "按作者",
                                        selected = sortMode == SortMode.AUTHOR,
                                        onClick = { viewModel.setSortMode(SortMode.AUTHOR); showSortMenu = false },
                                    )
                                    AppDropdownMenuItem(
                                        text = "按添加时间",
                                        selected = sortMode == SortMode.DATE_ADDED,
                                        onClick = { viewModel.setSortMode(SortMode.DATE_ADDED); showSortMenu = false },
                                    )
                                }
                            }
                            IconButton(onClick = {
                                filePickerLauncher.launch(arrayOf(
                                    "application/epub+zip", "application/pdf",
                                    "application/x-mobipocket-ebook", "text/plain", "*/*"
                                ))
                            }) {
                                Icon(ArcaneIcons.CrossPlus, "导入", Modifier.size(20.dp), tint = EBookTheme.colors.textPrimary)
                            }
                        },
                    )
                }
                }
            }
        },
        snackbarHost = { SnackbarHost(snackbarHostState) },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(top = padding.calculateTopPadding())) {
            // 命名书架快捷筛选栏：无边框温润胶囊，左右边距与下方书架网格严格对齐
            AnimatedVisibility(
                visible = tagGroups.isNotEmpty() && !isSelectionMode,
                enter = expandVertically(tween(220, easing = FastOutSlowInEasing)) + fadeIn(tween(180)),
                exit = shrinkVertically(tween(180, easing = FastOutSlowInEasing)) + fadeOut(tween(140)),
            ) {
                Column {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState())
                            .padding(horizontal = EBookTheme.spacing.lg, vertical = EBookTheme.spacing.xs),
                        horizontalArrangement = Arrangement.spacedBy(EBookTheme.spacing.sm),
                    ) {
                        LiquidFillChip(
                            label = "全部",
                            selected = selectedTagGroupId == null,
                            onClick = {
                                haptic.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.TextHandleMove)
                                viewModel.clearTagGroup()
                            },
                            unselectedContainerColor = EBookTheme.colors.surfaceElevated,
                            selectedContainerColor = EBookTheme.colors.accentContainer,
                            unselectedLabelColor = EBookTheme.colors.textSecondary,
                            selectedLabelColor = EBookTheme.colors.onAccentContainer,
                        )
                        tagGroups.forEach { group ->
                            key(group.id) {
                                val isActive = selectedTagGroupId == group.id
                                LiquidFillChip(
                                    label = group.name,
                                    selected = isActive,
                                    onClick = {
                                        haptic.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.TextHandleMove)
                                        if (isActive) viewModel.clearTagGroup()
                                        else viewModel.selectTagGroup(group)
                                    },
                                    unselectedContainerColor = EBookTheme.colors.surfaceElevated,
                                    selectedContainerColor = EBookTheme.colors.accentContainer,
                                    unselectedLabelColor = EBookTheme.colors.textSecondary,
                                    selectedLabelColor = EBookTheme.colors.onAccentContainer,
                                )
                            }
                        }
                    }
                    Spacer(Modifier.height(EBookTheme.spacing.xs))
                }
            }


            // 轻量化馆藏计数细栏（衔接顶栏与书封网格）
            AnimatedVisibility(
                visible = books.isNotEmpty() && !isSelectionMode && !showSearch,
                enter = expandVertically(tween(200, easing = FastOutSlowInEasing)) + fadeIn(tween(180)),
                exit = shrinkVertically(tween(160, easing = FastOutSlowInEasing)) + fadeOut(tween(130)),
            ) {
                val sortLabel = when (sortMode) {
                    SortMode.RECENT -> "最近阅读"
                    SortMode.TITLE -> "按书名"
                    SortMode.AUTHOR -> "按作者"
                    SortMode.DATE_ADDED -> "按添加时间"
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = EBookTheme.spacing.lg, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "共 ${books.size} 册",
                        style = EBookTheme.typography.numericCaption,
                        color = EBookTheme.colors.textSecondary,
                    )
                    Spacer(Modifier.width(8.dp))
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(0.5.dp)
                            .background(EBookTheme.colors.divider),
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = sortLabel,
                        style = EBookTheme.typography.caption,
                        color = EBookTheme.colors.textTertiary,
                    )
                }
            }

            // Book grid
            AnimatedContent(
                targetState = books.isEmpty() && !isImporting,
                transitionSpec = { fadeIn(tween(220)) togetherWith fadeOut(tween(160)) },
                modifier = Modifier.weight(1f),
                label = "bookshelf_content_empty_or_grid",
            ) { isEmptyState ->
            if (isEmptyState) {
                val isSearchFiltered = showSearch && (searchQuery.isNotBlank() || tokens.isNotEmpty())
                val isShelfEmpty = selectedTagGroupId != null
                val (emptyTitle, emptyHint) = when {
                    isSearchFiltered -> "未找到匹配书籍" to "试试清空关键词，或切换书名 / 标签检索模式"
                    isShelfEmpty -> "当前书架暂无藏书" to "可为书籍添加对应标签，或在标签管理中调整书架规则"
                    else -> "书架空空如也" to "点击右上角 + 导入你的第一本书"
                }
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier.padding(horizontal = EBookTheme.spacing.xl),
                    ) {
                        Icon(
                            if (isSearchFiltered) ArcaneIcons.SearchLens else ArcaneIcons.LibraryArchive,
                            null,
                            Modifier.size(56.dp),
                            tint = EBookTheme.colors.accent.copy(alpha = 0.5f),
                        )
                        Spacer(Modifier.height(EBookTheme.spacing.lg))
                        Text(
                            emptyTitle,
                            style = EBookTheme.typography.sectionTitle,
                            color = EBookTheme.colors.textSecondary,
                        )
                        Spacer(Modifier.height(EBookTheme.spacing.xs))
                        Text(
                            emptyHint,
                            color = EBookTheme.colors.textTertiary,
                            fontSize = 14.sp,
                            textAlign = TextAlign.Center,
                        )
                    }
                }
            } else {
                Box(Modifier.fillMaxSize()) {
                    LazyVerticalGrid(
                        columns = GridCells.Fixed(3),
                        contentPadding = PaddingValues(
                            start = EBookTheme.spacing.lg,
                            end = EBookTheme.spacing.lg,
                            top = EBookTheme.spacing.sm,
                            bottom = EBookTheme.spacing.xl,
                        ),
                        horizontalArrangement = Arrangement.spacedBy(EBookTheme.spacing.lg),
                        verticalArrangement = Arrangement.spacedBy(20.dp),
                        modifier = Modifier.fillMaxSize(),
                        state = gridState,
                    ) {
                        if (isImporting) item(contentType = "importing") { ImportingCard(importProgress) }
                        items(
                            count = books.size,
                            key = { idx -> books[idx].id },
                            contentType = { "book" },
                        ) { idx ->
                            val book = books[idx]
                            val isEntering = transitionNonce > 0 && book.id !in previousBookIds
                            BookCard(
                                book = book,
                                isSelected = book.id in selectedIds,
                                isSelectionMode = isSelectionMode,
                                showProgress = showProgress,
                                transitionNonce = transitionNonce,
                                transitionDir = transitionDir,
                                isEntering = isEntering,
                                staggerIndex = idx,
                                onClick = {
                                    if (isSelectionMode) viewModel.toggleSelection(book.id)
                                    else onBookClick(book.id)
                                },
                                onLongClick = {
                                    haptic.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.LongPress)
                                    viewModel.enterSelectionMode(book.id)
                                },
                                modifier = Modifier.animateItem(
                                    fadeInSpec = tween(240),
                                    fadeOutSpec = tween(180),
                                    placementSpec = spring(
                                        dampingRatio = 0.85f,
                                        stiffness = Spring.StiffnessMediumLow,
                                    ),
                                ),
                            )
                        }
                    }
                    VerticalScrollbar(
                        fraction = computeLazyGridScrollFraction(gridState, columns = 3),
                        onScrollFraction = { frac ->
                            scope.launch { scrollLazyGridToFraction(gridState, columns = 3, fraction = frac) }
                        },
                        modifier = Modifier.align(Alignment.CenterEnd),
                        canScroll = gridState.canScrollForward || gridState.canScrollBackward,
                    )
                }
            }
            }
        }
    }

    // Delete confirmation
    if (showDeleteDialog) {
        AppConfirmDialog(
            title = "确认删除",
            message = "确定要删除选中的 ${selectedIds.size} 本书吗？\n书籍物理文件不会被删除，仅从书架名录移除。",
            confirmText = "删除",
            isDanger = true,
            onConfirm = { viewModel.deleteSelected(); showDeleteDialog = false },
            onDismiss = { showDeleteDialog = false },
        )
    }

    // Batch tag management bottom sheet
    if (showBatchTagDialog) {
        var showNewTagInput by remember { mutableStateOf(false) }
        var newTagName by remember { mutableStateOf("") }
        AppBottomSheet(
            title = "批量管理标签",
            archiveCode = "TAGS",
            onDismissRequest = { showBatchTagDialog = false },
        ) {
            Text(
                "为选中的 ${selectedIds.size} 本书管理标签（点击即刻生效）",
                fontSize = 13.sp,
                color = EBookTheme.colors.textSecondary,
            )
            Spacer(Modifier.height(EBookTheme.spacing.md))
            Text("点击添加标签", fontWeight = FontWeight.Medium, fontSize = 13.sp, color = EBookTheme.colors.textPrimary)
            Spacer(Modifier.height(6.dp))
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                allTags.forEach { tag ->
                    AssistChip(
                        onClick = { viewModel.batchAddTag(tag.id) },
                        shape = RoundedCornerShape(EBookTheme.radius.pill),
                        border = null,
                        label = { Text(tag.name, fontSize = 12.sp) },
                        colors = if (tag.isReadTag || tag.isPinTag) {
                            AssistChipDefaults.assistChipColors(
                                containerColor = readTagColors.container,
                                labelColor = readTagColors.label,
                            )
                        } else AssistChipDefaults.assistChipColors(
                            containerColor = EBookTheme.colors.surfaceElevated,
                            labelColor = EBookTheme.colors.textPrimary,
                        ),
                        modifier = Modifier.height(32.dp),
                    )
                }
            }
            Spacer(Modifier.height(EBookTheme.spacing.md))
            Text("点击移除标签", fontWeight = FontWeight.Medium, fontSize = 13.sp, color = EBookTheme.colors.danger)
            Spacer(Modifier.height(6.dp))
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                allTags.forEach { tag ->
                    InputChip(
                        selected = false,
                        onClick = { viewModel.batchRemoveTag(tag.id) },
                        shape = RoundedCornerShape(EBookTheme.radius.pill),
                        border = null,
                        label = { Text(tag.name, fontSize = 12.sp) },
                        colors = if (tag.isReadTag || tag.isPinTag) {
                            InputChipDefaults.inputChipColors(
                                containerColor = readTagColors.container,
                                labelColor = readTagColors.label,
                            )
                        } else InputChipDefaults.inputChipColors(
                            containerColor = EBookTheme.colors.surfaceElevated,
                            labelColor = EBookTheme.colors.textSecondary,
                        ),
                        trailingIcon = {
                            Icon(ArcaneIcons.CloseCross, "移除", Modifier.size(13.dp))
                        },
                        modifier = Modifier.height(32.dp),
                    )
                }
            }
            Spacer(Modifier.height(EBookTheme.spacing.md))
            AnimatedVisibility(
                visible = showNewTagInput,
                enter = expandVertically(tween(200, easing = FastOutSlowInEasing)) + fadeIn(tween(180)),
                exit = shrinkVertically(tween(160, easing = FastOutSlowInEasing)) + fadeOut(tween(130)),
            ) {
                Column {
                    AppTextField(
                        value = newTagName,
                        onValueChange = { newTagName = it },
                        label = { Text("新标签名") },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                    )
                    Spacer(Modifier.height(EBookTheme.spacing.sm))
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TextButton(onClick = { showNewTagInput = !showNewTagInput }) {
                    Icon(ArcaneIcons.CrossPlus, null, Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(if (showNewTagInput) "收起新建" else "新建标签")
                }
                Button(
                    onClick = {
                        if (showNewTagInput && newTagName.isNotBlank()) {
                            viewModel.createAndBatchAddTag(newTagName.trim())
                        }
                        showBatchTagDialog = false
                    },
                    shape = RoundedCornerShape(EBookTheme.radius.pill),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = EBookTheme.colors.accent,
                        contentColor = EBookTheme.colors.onAccent,
                    ),
                ) {
                    Text("完成")
                }
            }
        }
    }

    // Save filter as tag group bottom sheet
    if (showSaveGroupDialog) {
        AppBottomSheet(
            title = "保存为书架",
            archiveCode = "SHELF",
            onDismissRequest = { showSaveGroupDialog = false },
        ) {
            Text(
                "将当前标签检索表达式保存为顶部快捷书架",
                fontSize = 13.sp,
                color = EBookTheme.colors.textSecondary,
            )
            Spacer(Modifier.height(EBookTheme.spacing.sm))
            AppTextField(
                value = newGroupName,
                onValueChange = { newGroupName = it },
                label = { Text("书架名称") },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
            )
            Spacer(Modifier.height(EBookTheme.spacing.md))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = { showSaveGroupDialog = false }) { Text("取消") }
                Spacer(Modifier.width(EBookTheme.spacing.sm))
                Button(
                    onClick = {
                        if (newGroupName.isNotBlank()) {
                            viewModel.saveCurrentFilterAsGroup(newGroupName.trim())
                        }
                        showSaveGroupDialog = false
                    },
                    enabled = newGroupName.isNotBlank(),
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

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun BookCard(
    book: Book,
    isSelected: Boolean,
    isSelectionMode: Boolean,
    showProgress: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    modifier: Modifier = Modifier,
    transitionNonce: Int = 0,
    transitionDir: Int = 1,
    isEntering: Boolean = false,
    staggerIndex: Int = 0,
) {
    val hasStarted = book.currentPage > 0 || book.lastReadTimestamp > 0L || !book.currentLocator.isNullOrEmpty()
    val progressFraction = if (showProgress) {
        computeCoverProgressFraction(
            currentPage = book.currentPage,
            totalPages = book.totalPages,
            hasStarted = hasStarted,
        )
    } else null

    val coverShape = RoundedCornerShape(EBookTheme.radius.bookCover)
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val pressScale by animateFloatAsState(
        targetValue = if (isPressed) 0.965f else 1f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMedium,
        ),
        label = "book_card_press",
    )

    // 切入新书架时，非重叠书籍按方向柔和错峰滑入；重叠书籍保持纯 animateItem 位移不闪烁
    val enterProgress = remember(book.id) { Animatable(if (isEntering) 0f else 1f) }
    LaunchedEffect(transitionNonce, isEntering) {
        if (isEntering) {
            enterProgress.snapTo(0f)
            delay((staggerIndex.coerceAtMost(8) * 24L))
            enterProgress.animateTo(
                targetValue = 1f,
                animationSpec = tween(durationMillis = 260, easing = FastOutSlowInEasing),
            )
        } else {
            enterProgress.snapTo(1f)
        }
    }
    val ep = enterProgress.value

    Column(
        modifier = modifier
            .fillMaxWidth()
            .graphicsLayer {
                scaleX = pressScale * (0.94f + 0.06f * ep)
                scaleY = pressScale * (0.94f + 0.06f * ep)
                alpha = ep
                translationX = transitionDir * (1f - ep) * 24.dp.toPx()
                translationY = (1f - ep) * 10.dp.toPx()
            }
            .clip(RoundedCornerShape(EBookTheme.radius.small))
            .combinedClickable(
                interactionSource = interactionSource,
                indication = LocalIndication.current,
                onClick = onClick,
                onLongClick = onLongClick,
            ),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(0.72f)
                .alpha(if (isSelectionMode && !isSelected) 0.80f else 1f),
        ) {
            BookCover(
                title = book.title,
                author = book.author,
                format = book.format,
                coverModel = book.coverPath,
                progressFraction = progressFraction,
                elevation = if (isSelected) 5.dp else 3.dp,
                modifier = Modifier
                    .fillMaxSize()
                    .then(
                        if (isSelected) {
                            Modifier.border(2.dp, EBookTheme.colors.accent, coverShape)
                        } else Modifier
                    ),
            )
            if (isSelectionMode) {
                if (isSelected) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(6.dp)
                            .size(22.dp)
                            .background(EBookTheme.colors.surfacePrimary, CircleShape),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            Icons.Default.CheckCircle,
                            contentDescription = "已选中",
                            modifier = Modifier.size(22.dp),
                            tint = EBookTheme.colors.accent,
                        )
                    }
                } else {
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(6.dp)
                            .size(20.dp)
                            .background(Color.Black.copy(alpha = 0.18f), CircleShape)
                            .border(1.5.dp, Color.White.copy(alpha = 0.85f), CircleShape),
                    )
                }
            }
        }
        Spacer(Modifier.height(EBookTheme.spacing.sm))
        Text(
            text = book.title,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            style = EBookTheme.typography.bookCardTitle,
            color = EBookTheme.colors.textPrimary,
            modifier = Modifier.fillMaxWidth(),
        )
        Text(
            text = book.author.ifBlank { " " },
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            style = EBookTheme.typography.caption,
            color = EBookTheme.colors.textSecondary,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
private fun ImportingCard(progress: Pair<Int, Int>?) {
    Column(Modifier.fillMaxWidth()) {
        Card(
            modifier = Modifier.fillMaxWidth().aspectRatio(0.72f),
            shape = RoundedCornerShape(EBookTheme.radius.bookCover),
            colors = CardDefaults.cardColors(containerColor = EBookTheme.colors.surfaceElevated),
            elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
        ) {
            Column(
                Modifier.fillMaxSize().padding(EBookTheme.spacing.md),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text("导入中…", style = EBookTheme.typography.bookCardTitle, color = EBookTheme.colors.textPrimary)
                Spacer(Modifier.height(EBookTheme.spacing.sm))
                if (progress != null && progress.second > 0) {
                    LinearProgressIndicator(
                        progress = { progress.first.toFloat() / progress.second },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "${progress.first} / ${progress.second}",
                        style = EBookTheme.typography.numericCaption,
                        color = EBookTheme.colors.textSecondary,
                    )
                } else {
                    CircularProgressIndicator(Modifier.size(26.dp), strokeWidth = 2.5.dp)
                }
            }
        }
        Spacer(Modifier.height(EBookTheme.spacing.sm))
        Text("正在解析书籍", style = EBookTheme.typography.bookCardTitle, color = EBookTheme.colors.textSecondary, maxLines = 1)
        Text(" ", style = EBookTheme.typography.caption)
    }
}

@Composable
private fun OperatorTokenChip(
    label: String,
    bg: Color,
    fg: Color,
    onClick: () -> Unit,
) {
    Surface(
        modifier = Modifier
            .height(28.dp)
            .clip(RoundedCornerShape(EBookTheme.radius.pill))
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(EBookTheme.radius.pill),
        color = bg,
        border = BorderStroke(0.6.dp, fg.copy(alpha = 0.25f)),
    ) {
        Box(
            modifier = Modifier.padding(horizontal = 10.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = label,
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                color = fg,
            )
        }
    }
}
