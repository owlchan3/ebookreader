package com.ebookreader.ui.chat

import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Message
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Psychology
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.ebookreader.domain.model.Book
import com.ebookreader.ui.common.AppBottomSheet
import com.ebookreader.ui.common.ArcaneIcons
import com.ebookreader.ui.common.archivalPaperBackground
import com.ebookreader.ui.common.EditorialTopBar
import com.ebookreader.ui.theme.EBookTheme
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChatScreen(
    bookId: Long,
    onBack: () -> Unit,
    viewModel: ChatViewModel = viewModel(),
) {
    LaunchedEffect(bookId) { viewModel.init(bookId) }

    val book by viewModel.book.collectAsState()
    val conversations by viewModel.conversations.collectAsState()
    val selectedConvId by viewModel.selectedConversationId.collectAsState()
    val messages by viewModel.messages.collectAsState()
    val streamingContent by viewModel.streamingContent.collectAsState()
    val reasoningContent by viewModel.reasoningContent.collectAsState()
    val isReasoning by viewModel.isReasoning.collectAsState()
    val thinkingTimeMs by viewModel.thinkingTimeMs.collectAsState()
    val showReasoning by viewModel.showReasoning.collectAsState()
    val isStreaming by viewModel.isStreaming.collectAsState()
    val isThinking by viewModel.isThinking.collectAsState()
    val activeConversationId by viewModel.activeConversationId.collectAsState()
    // 只有「正在处理的对话」与「当前选中的对话」一致时，才显示流式/思考气泡
    val isActiveConversation = activeConversationId == selectedConvId
    val showDrawer by viewModel.showConversationDrawer.collectAsState()
    val allBooks by viewModel.allBooks.collectAsState()
    val showImportDialog by viewModel.showImportDialog.collectAsState()
    val importedIds by viewModel.importedBookIds.collectAsState()
    val decomposedBookIds by viewModel.decomposedBookIds.collectAsState()
    val isLoadingBook by viewModel.isLoadingBook.collectAsState()
    val loadError by viewModel.loadError.collectAsState()
    val diagnostic by viewModel.diagnostic.collectAsState()
    val indexProgress by viewModel.indexProgress.collectAsState()
    val tokenEstimate by viewModel.tokenEstimate.collectAsState()
    val chapterFilter by viewModel.chapterFilter.collectAsState()
    val allChapters by viewModel.allChapters.collectAsState()
    val antiSpoilerEnabled by viewModel.antiSpoilerEnabled.collectAsState()
    val spoilerCutoff by viewModel.spoilerCutoff.collectAsState()

    val context = LocalContext.current
    val listState = rememberLazyListState()
    val inputText by viewModel.inputText.collectAsState()
    var showDiagnostic by remember { mutableStateOf(false) }

    // Scroll to bottom when new messages arrive (always)
    LaunchedEffect(messages.size) {
        if (messages.isNotEmpty()) {
            listState.animateScrollToItem(messages.size - 1)
        }
    }

    // During streaming, only auto-scroll if user is already at the bottom.
    // If user has scrolled up to read, don't yank them back.
    LaunchedEffect(streamingContent, isActiveConversation) {
        if (streamingContent.isNotEmpty() && isActiveConversation) {
            val layoutInfo = listState.layoutInfo
            val lastVisible = layoutInfo.visibleItemsInfo.lastOrNull()
            val totalItems = layoutInfo.totalItemsCount
            // User is "at bottom" if the last item is visible
            val atBottom = lastVisible != null && lastVisible.index >= totalItems - 1
            if (atBottom) {
                listState.animateScrollToItem(totalItems - 1)
            }
        }
    }

    Scaffold(
        modifier = Modifier.archivalPaperBackground(EBookTheme.colors.background),
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        containerColor = androidx.compose.ui.graphics.Color.Transparent,
        topBar = {
            EditorialTopBar(
                title = book?.title ?: "AI 对话",
                archiveCode = "DIALOGUE",
                showBottomRule = true,
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(ArcaneIcons.ArrowBack, "返回", Modifier.size(21.dp))
                    }
                },
                actions = {
                    IconButton(onClick = { showDiagnostic = !showDiagnostic }) {
                        Icon(
                            ArcaneIcons.TuningScale,
                            contentDescription = "诊断信息",
                            modifier = Modifier.size(19.dp),
                            tint = if (showDiagnostic)
                                EBookTheme.colors.accent
                            else
                                EBookTheme.colors.textSecondary,
                        )
                    }
                    IconButton(onClick = { viewModel.createNewConversation() }) {
                        Icon(ArcaneIcons.CrossPlus, "新建对话", Modifier.size(20.dp))
                    }
                    IconButton(onClick = { viewModel.toggleConversationDrawer() }) {
                        Icon(ArcaneIcons.DialogueScroll, "对话列表", Modifier.size(20.dp))
                    }
                    if (selectedConvId != null) {
                        IconButton(onClick = {
                            val exported = viewModel.exportConversation()
                            if (exported.isNotEmpty()) {
                                val sendIntent = Intent().apply {
                                    action = Intent.ACTION_SEND
                                    putExtra(Intent.EXTRA_TEXT, exported)
                                    type = "text/plain"
                                }
                                context.startActivity(Intent.createChooser(sendIntent, "导出对话"))
                            }
                        }) {
                            Icon(Icons.Default.Share, "导出", Modifier.size(19.dp))
                        }
                    }
                },
            )
        },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding).imePadding()) {
            Row(Modifier.fillMaxSize()) {
                // Conversation drawer
                if (showDrawer) {
                    Column(
                        Modifier
                            .width(280.dp)
                            .fillMaxHeight()
                            .background(EBookTheme.colors.surfaceElevated)
                            .padding(EBookTheme.spacing.md)
                    ) {
                        Text("历史对话", fontWeight = FontWeight.Bold, fontSize = 16.sp)
                        Spacer(Modifier.height(EBookTheme.spacing.sm))
                        if (conversations.isEmpty()) {
                            Text("暂无对话", fontSize = 13.sp,
                                color = EBookTheme.colors.textTertiary)
                        } else {
                            LazyColumn(Modifier.weight(1f)) {
                                items(conversations, key = { it.id }) { conv ->
                                    Card(
                                        modifier = Modifier.fillMaxWidth()
                                            .padding(vertical = 3.dp)
                                            .clickable {
                                                viewModel.selectConversation(conv.id)
                                                viewModel.toggleConversationDrawer()
                                            },
                                        colors = CardDefaults.cardColors(
                                            containerColor = if (selectedConvId == conv.id)
                                                EBookTheme.colors.accentContainer
                                            else EBookTheme.colors.surfacePrimary
                                        ),
                                    ) {
                                        Row(Modifier.padding(10.dp),
                                            verticalAlignment = Alignment.CenterVertically) {
                                            Column(Modifier.weight(1f)) {
                                                Text(conv.title, fontSize = 14.sp,
                                                    fontWeight = FontWeight.Medium,
                                                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                                                Text(formatTimestamp(conv.updatedTimestamp),
                                                    style = EBookTheme.typography.numericCaption,
                                                    color = EBookTheme.colors.textTertiary)
                                            }
                                            IconButton(
                                                onClick = { viewModel.deleteConversation(conv.id) },
                                                modifier = Modifier.size(28.dp),
                                            ) {
                                                Icon(Icons.Default.Delete, "删除", Modifier.size(16.dp),
                                                    tint = EBookTheme.colors.danger)
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                // Main chat area
                Column(Modifier.weight(1f).fillMaxHeight()) {
                    if (selectedConvId == null) {
                        Box(Modifier.weight(1f).fillMaxWidth(),
                            contentAlignment = Alignment.Center) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                if (isLoadingBook) {
                                    CircularProgressIndicator(Modifier.size(36.dp))
                                    Spacer(Modifier.height(EBookTheme.spacing.md))
                                    Text("正在加载《${book?.title ?: "…"}》…", fontSize = 14.sp,
                                        color = EBookTheme.colors.textSecondary)
                                } else {
                                    Icon(ArcaneIcons.DialogueScroll, null, Modifier.size(56.dp),
                                        tint = EBookTheme.colors.accent.copy(alpha = 0.4f))
                                    Spacer(Modifier.height(EBookTheme.spacing.lg))
                                    if (loadError != null) {
                                        Text("⚠ 书籍导入异常", fontWeight = FontWeight.Medium, color = EBookTheme.colors.danger)
                                        Spacer(Modifier.height(EBookTheme.spacing.xs))
                                        Text(loadError!!, fontSize = 12.sp,
                                            color = EBookTheme.colors.textSecondary,
                                            modifier = Modifier.padding(horizontal = EBookTheme.spacing.xxl))
                                    } else {
                                        Text("点击 + 新建对话",
                                            color = EBookTheme.colors.textTertiary)
                                    }
                                    Spacer(Modifier.height(EBookTheme.spacing.sm))
                                    TextButton(onClick = { viewModel.createNewConversation() }) {
                                        Text("开始对话")
                                    }
                                    // Diagnostic toggle
                                    Spacer(Modifier.height(EBookTheme.spacing.xs))
                                    TextButton(onClick = { showDiagnostic = !showDiagnostic }) {
                                        Icon(
                                            ArcaneIcons.TuningScale,
                                            contentDescription = null,
                                            modifier = Modifier.size(16.dp),
                                        )
                                        Spacer(Modifier.width(EBookTheme.spacing.xs))
                                        Text(if (showDiagnostic) "隐藏诊断" else "诊断信息",
                                            fontSize = 12.sp)
                                    }
                                    if (showDiagnostic && diagnostic.isNotEmpty()) {
                                        val scrollStateV = rememberScrollState()
                                        val scrollStateH = rememberScrollState()
                                        Box(
                                            Modifier
                                                .fillMaxWidth()
                                                .weight(1f)
                                                .padding(horizontal = EBookTheme.spacing.md)
                                                .verticalScroll(scrollStateV)
                                                .horizontalScroll(scrollStateH)
                                                .background(
                                                    EBookTheme.colors.surfaceElevated,
                                                    RoundedCornerShape(EBookTheme.radius.card),
                                                )
                                                .padding(EBookTheme.spacing.sm),
                                        ) {
                                            Text(
                                                diagnostic,
                                                fontSize = 10.sp,
                                                color = EBookTheme.colors.textSecondary,
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    } else {
                        // Diagnostic panel (collapsible, scrollable)
                        if (showDiagnostic && diagnostic.isNotEmpty()) {
                            val scrollStateV = rememberScrollState()
                            val scrollStateH = rememberScrollState()
                            Box(
                                Modifier
                                    .fillMaxWidth()
                                    .heightIn(max = 200.dp)
                                    .background(
                                        EBookTheme.colors.surfaceElevated,
                                        RoundedCornerShape(EBookTheme.radius.card),
                                    )
                                    .padding(EBookTheme.spacing.sm)
                                    .verticalScroll(scrollStateV)
                                    .horizontalScroll(scrollStateH),
                            ) {
                                Text(
                                    diagnostic,
                                    fontSize = 10.sp,
                                    color = EBookTheme.colors.textSecondary,
                                )
                            }
                        }
                        LazyColumn(
                            modifier = Modifier.weight(1f).fillMaxWidth().padding(horizontal = EBookTheme.spacing.md),
                            state = listState,
                        ) {
                            // 对话开始前的水印：发送第一条消息后消失
                            if (messages.isEmpty()) {
                                item {
                                    Box(Modifier.fillParentMaxSize(), contentAlignment = Alignment.Center) {
                                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                            Text(
                                                "进行 AI 分析以获得更好的对话效果",
                                                fontSize = 13.sp,
                                                color = EBookTheme.colors.textTertiary,
                                            )
                                            indexProgress?.let {
                                                Spacer(Modifier.height(EBookTheme.spacing.sm))
                                                Text(
                                                    it,
                                                    fontSize = 12.sp,
                                                    color = EBookTheme.colors.textTertiary,
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                            items(messages, key = { it.id }) { msg ->
                                MessageBubble(msg, onToggleReasoning = null)
                            }
                            // Thinking indicator during retrieval pipeline
                            if (isThinking && streamingContent.isEmpty() && isActiveConversation) {
                                item {
                                    Row(
                                        Modifier.fillMaxWidth().padding(vertical = EBookTheme.spacing.xs),
                                        horizontalArrangement = Arrangement.Start,
                                    ) {
                                        Box(
                                            Modifier
                                                .clip(RoundedCornerShape(EBookTheme.radius.sheet, EBookTheme.radius.sheet, EBookTheme.radius.sheet, EBookTheme.spacing.xs))
                                                .background(EBookTheme.colors.surfaceElevated)
                                                .padding(EBookTheme.spacing.md),
                                        ) {
                                            Column {
                                                Row(verticalAlignment = Alignment.CenterVertically) {
                                                    CircularProgressIndicator(
                                                        Modifier.size(14.dp),
                                                        strokeWidth = 2.dp,
                                                    )
                                                    Spacer(Modifier.width(EBookTheme.spacing.sm))
                                                    Text(
                                                        "正在检索相关内容…",
                                                        fontSize = 13.sp,
                                                        color = EBookTheme.colors.textSecondary,
                                                    )
                                                }
                                                if (tokenEstimate.isNotEmpty()) {
                                                    Spacer(Modifier.height(EBookTheme.spacing.xs))
                                                    Text(
                                                        tokenEstimate,
                                                        style = EBookTheme.typography.numericCaption,
                                                        color = EBookTheme.colors.accent,
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                            if (streamingContent.isNotEmpty() && isActiveConversation) {
                                item {
                                    StreamingBubble(
                                        content = streamingContent,
                                        reasoningContent = reasoningContent,
                                        isReasoning = isReasoning,
                                        thinkingTimeMs = thinkingTimeMs,
                                        showReasoning = showReasoning,
                                        onToggleReasoning = { viewModel.toggleShowReasoning() },
                                    )
                                }
                            }
                            item { Spacer(Modifier.height(8.dp)) }
                        }

                        // ── Compact control strip: chapter filter + optional anti-spoiler pill ──
                        val flatChapters = allChapters.values.flatten().distinct()
                        var showChapterDialog by remember { mutableStateOf(false) }
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            if (flatChapters.isNotEmpty()) {
                                Icon(
                                    Icons.AutoMirrored.Filled.MenuBook,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp),
                                    tint = if (chapterFilter.isNotEmpty())
                                        EBookTheme.colors.accent
                                    else
                                        EBookTheme.colors.textTertiary,
                                )
                                Spacer(Modifier.width(EBookTheme.spacing.xs))
                                Text(
                                    if (chapterFilter.isEmpty()) "指定章节"
                                    else "已选 ${chapterFilter.size} 章",
                                    fontSize = 11.sp,
                                    color = EBookTheme.colors.textSecondary,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(EBookTheme.radius.small))
                                        .clickable { showChapterDialog = true }
                                        .padding(horizontal = 4.dp, vertical = 2.dp),
                                )
                                if (chapterFilter.isNotEmpty()) {
                                    // Show selected chapter names as compact chips
                                    chapterFilter.take(2).forEach { name ->
                                        Spacer(Modifier.width(EBookTheme.spacing.xs))
                                        Text(
                                            name,
                                            fontSize = 10.sp,
                                            color = EBookTheme.colors.onAccentContainer,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier
                                                .widthIn(max = 72.dp)
                                                .background(
                                                    EBookTheme.colors.accentContainer,
                                                    RoundedCornerShape(EBookTheme.radius.small),
                                                )
                                                .padding(horizontal = 6.dp, vertical = 2.dp),
                                        )
                                    }
                                    if (chapterFilter.size > 2) {
                                        Text(
                                            " +${chapterFilter.size - 2}",
                                            fontSize = 10.sp,
                                            color = EBookTheme.colors.textSecondary,
                                        )
                                    }
                                    Spacer(Modifier.width(4.dp))
                                    TextButton(
                                        onClick = { viewModel.clearChapterFilter() },
                                        modifier = Modifier.height(24.dp),
                                        contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 4.dp),
                                    ) {
                                        Text("清空", fontSize = 10.sp)
                                    }
                                }
                            }
                            Spacer(Modifier.weight(1f))
                            // Lightweight optional anti-spoiler pill
                            val spoilerLabel = when {
                                !antiSpoilerEnabled -> "防剧透"
                                spoilerCutoff != null -> "防剧透 · ${spoilerCutoff!!.progressPercent}%"
                                else -> "防剧透 · 未开读"
                            }
                            Text(
                                text = spoilerLabel,
                                fontSize = 10.sp,
                                fontWeight = if (antiSpoilerEnabled) FontWeight.Medium else FontWeight.Normal,
                                color = if (antiSpoilerEnabled) {
                                    EBookTheme.colors.onAccentContainer
                                } else {
                                    EBookTheme.colors.textSecondary
                                },
                                maxLines = 1,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(EBookTheme.radius.pill))
                                    .background(
                                        if (antiSpoilerEnabled) {
                                            EBookTheme.colors.accentContainer
                                        } else {
                                            EBookTheme.colors.surfaceElevated
                                        }
                                    )
                                    .clickable { viewModel.toggleAntiSpoiler() }
                                    .padding(horizontal = 8.dp, vertical = 4.dp),
                            )
                            if (flatChapters.isNotEmpty()) {
                                Spacer(Modifier.width(4.dp))
                                TextButton(
                                    onClick = { showChapterDialog = true },
                                    modifier = Modifier.height(24.dp),
                                    contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 6.dp),
                                ) {
                                    Text(
                                        if (chapterFilter.isEmpty()) "选章" else "改章",
                                        fontSize = 11.sp,
                                    )
                                }
                            }
                        }

                        // Chapter selection bottom sheet
                        if (flatChapters.isNotEmpty() && showChapterDialog) {
                                var searchText by remember { mutableStateOf("") }
                                val filtered = if (searchText.isBlank()) flatChapters
                                else flatChapters.filter { it.contains(searchText) }
                                AppBottomSheet(
                                    title = "选择章节",
                                    archiveCode = "CHAPTERS",
                                    onDismissRequest = { showChapterDialog = false },
                                    headerAction = {
                                        Text(
                                            "${chapterFilter.size}/${flatChapters.size}",
                                            style = EBookTheme.typography.numericCaption.copy(fontSize = 13.sp),
                                            color = EBookTheme.colors.textSecondary,
                                        )
                                    },
                                ) {
                                    OutlinedTextField(
                                        value = searchText,
                                        onValueChange = { searchText = it },
                                        modifier = Modifier.fillMaxWidth(),
                                        placeholder = { Text("搜索章节…") },
                                        singleLine = true,
                                        shape = RoundedCornerShape(EBookTheme.radius.card),
                                        leadingIcon = {
                                            Icon(ArcaneIcons.SearchLens, null, Modifier.size(18.dp))
                                        },
                                    )
                                    Spacer(Modifier.height(EBookTheme.spacing.sm))
                                    LazyColumn(Modifier.heightIn(max = 360.dp)) {
                                        items(filtered) { chapter ->
                                            val selected = chapter in chapterFilter
                                            Row(
                                                Modifier
                                                    .fillMaxWidth()
                                                    .clip(RoundedCornerShape(EBookTheme.radius.small))
                                                    .clickable { viewModel.toggleChapterFilter(chapter) }
                                                    .padding(vertical = 6.dp, horizontal = 4.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                            ) {
                                                Checkbox(
                                                    checked = selected,
                                                    onCheckedChange = { viewModel.toggleChapterFilter(chapter) },
                                                )
                                                Spacer(Modifier.width(8.dp))
                                                Text(
                                                    chapter,
                                                    fontSize = 14.sp,
                                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                                                    color = if (selected)
                                                        EBookTheme.colors.accent
                                                    else
                                                        EBookTheme.colors.textPrimary,
                                                )
                                            }
                                        }
                                        if (filtered.isEmpty()) {
                                            item {
                                                Text(
                                                    "无匹配章节",
                                                    color = EBookTheme.colors.textTertiary,
                                                    modifier = Modifier.padding(EBookTheme.spacing.lg),
                                                )
                                            }
                                        }
                                    }
                                    Spacer(Modifier.height(EBookTheme.spacing.sm))
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        TextButton(onClick = {
                                            viewModel.clearChapterFilter()
                                            showChapterDialog = false
                                        }) {
                                            Text("清空全部", color = EBookTheme.colors.danger)
                                        }
                                        Button(
                                            onClick = { showChapterDialog = false },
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

                        // Input bar
                        Row(Modifier.fillMaxWidth().padding(8.dp),
                            verticalAlignment = Alignment.Bottom) {
                            IconButton(
                                onClick = { viewModel.showImportDialog() },
                                modifier = Modifier.size(40.dp),
                            ) {
                                Icon(ArcaneIcons.OpenTome, "导入书籍", Modifier.size(21.dp),
                                    tint = EBookTheme.colors.accent)
                            }
                            OutlinedTextField(
                                value = inputText,
                                onValueChange = { viewModel.setInputText(it) },
                                modifier = Modifier.weight(1f),
                                placeholder = { Text("输入消息…") },
                                maxLines = 4,
                                shape = RoundedCornerShape(20.dp),
                            )
                            Spacer(Modifier.width(8.dp))
                            IconButton(
                                onClick = {
                                    if (inputText.isNotBlank() && !isStreaming) {
                                        viewModel.sendMessage(inputText)
                                        viewModel.setInputText("")
                                    }
                                },
                                modifier = Modifier.size(40.dp),
                                enabled = inputText.isNotBlank() && !isStreaming,
                            ) {
                                Icon(ArcaneIcons.SendQuill, "发送", Modifier.size(20.dp),
                                    tint = if (inputText.isNotBlank() && !isStreaming)
                                        EBookTheme.colors.accent
                                    else EBookTheme.colors.textTertiary)
                            }
                        }

                        // Imported books chips
                        if (importedIds.size > 1) {
                            Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                importedIds.forEach { id ->
                                    val b = allBooks.find { it.id == id }
                                    if (b != null) {
                                        Card(
                                            shape = RoundedCornerShape(12.dp),
                                            colors = CardDefaults.cardColors(
                                                containerColor = MaterialTheme.colorScheme.secondaryContainer),
                                        ) {
                                            Row(Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                                verticalAlignment = Alignment.CenterVertically) {
                                                Text(b.title, fontSize = 11.sp, maxLines = 1)
                                                if (id != bookId) {
                                                    Spacer(Modifier.width(4.dp))
                                                    IconButton(
                                                        onClick = { viewModel.removeImportedBook(id) },
                                                        modifier = Modifier.size(16.dp),
                                                    ) {
                                                        Icon(Icons.Default.Close, "移除", Modifier.size(12.dp))
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    // Import book bottom sheet
    if (showImportDialog) {
        var searchQuery by remember { mutableStateOf("") }
        val filteredBooks = allBooks.filter { b ->
            b.id != bookId && !importedIds.contains(b.id) &&
                (searchQuery.isEmpty() || b.title.contains(searchQuery, ignoreCase = true) ||
                    b.author.contains(searchQuery, ignoreCase = true))
        }.sortedWith(
            compareByDescending<Book> { it.id in decomposedBookIds }
                .thenByDescending { it.addedTimestamp }
        )
        AppBottomSheet(
            title = "导入参考书籍",
            archiveCode = "REFERENCES",
            onDismissRequest = { viewModel.dismissImportDialog() },
        ) {
            Text(
                "选择加入对话上下文的书籍，AI 将交叉参考所选书籍内容回答提问。",
                fontSize = 12.sp,
                color = EBookTheme.colors.textSecondary,
            )
            Spacer(Modifier.height(EBookTheme.spacing.sm))
            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                label = { Text("搜索书籍") },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                leadingIcon = { Icon(ArcaneIcons.SearchLens, null, Modifier.size(18.dp)) },
            )
            Spacer(Modifier.height(EBookTheme.spacing.sm))
            if (filteredBooks.isEmpty()) {
                Text(
                    if (searchQuery.isEmpty()) "没有更多可导入的书籍" else "未找到匹配的书籍",
                    color = EBookTheme.colors.textTertiary,
                    fontSize = 13.sp,
                )
            } else {
                LazyColumn(Modifier.heightIn(max = 320.dp)) {
                    items(filteredBooks.take(30)) { b ->
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(EBookTheme.radius.small))
                                .clickable { viewModel.importBook(b.id) }
                                .padding(vertical = 8.dp, horizontal = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(Modifier.weight(1f)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(b.title, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                                    if (b.id in decomposedBookIds) {
                                        Spacer(Modifier.width(6.dp))
                                        Text(
                                            "已分析",
                                            fontSize = 10.sp,
                                            color = EBookTheme.colors.accent,
                                            fontWeight = FontWeight.Bold,
                                            modifier = Modifier
                                                .background(
                                                    EBookTheme.colors.accentContainer,
                                                    RoundedCornerShape(EBookTheme.spacing.xs),
                                                )
                                                .padding(horizontal = 5.dp, vertical = 1.dp),
                                        )
                                    }
                                }
                                if (b.author.isNotEmpty()) {
                                    Text(b.author, fontSize = 12.sp, color = EBookTheme.colors.textSecondary)
                                }
                            }
                            IconButton(
                                onClick = { viewModel.importBook(b.id) },
                                modifier = Modifier.size(32.dp),
                            ) {
                                Icon(ArcaneIcons.CrossPlus, "导入", Modifier.size(18.dp), tint = EBookTheme.colors.accent)
                            }
                        }
                    }
                }
            }
            Spacer(Modifier.height(EBookTheme.spacing.sm))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                Button(
                    onClick = { viewModel.dismissImportDialog() },
                    shape = RoundedCornerShape(EBookTheme.radius.pill),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = EBookTheme.colors.accent,
                        contentColor = EBookTheme.colors.onAccent,
                    ),
                ) { Text("完成") }
            }
        }
    }
}

/** Parses stored message content to separate reasoning from answer body. */
private data class ParsedMessage(val reasoning: String, val answer: String)

private fun parseStoredMessage(content: String): ParsedMessage {
    val reasoningMarker = "[思考过程]"
    val answerMarker = "[正文]"
    val rStart = content.indexOf(reasoningMarker)
    val aStart = content.indexOf(answerMarker)
    if (rStart >= 0 && aStart > rStart) {
        val reasoning = content.substring(rStart + reasoningMarker.length, aStart).trim()
        val answer = content.substring(aStart + answerMarker.length).trim()
        return ParsedMessage(reasoning, answer)
    }
    return ParsedMessage("", content)
}

@Composable
internal fun MessageBubble(
    msg: com.ebookreader.domain.model.ChatMessage,
    onToggleReasoning: (() -> Unit)?,
) {
    val isUser = msg.role == "user"
    val parsed = if (!isUser) parseStoredMessage(msg.content) else null
    var showStoredReasoning by remember { mutableStateOf(false) }

    Column(Modifier.fillMaxWidth().padding(vertical = EBookTheme.spacing.xs),
        horizontalAlignment = if (isUser) Alignment.End else Alignment.Start) {
        Text(if (isUser) "你" else "AI", fontSize = 11.sp,
            color = EBookTheme.colors.textTertiary,
            modifier = Modifier.padding(horizontal = EBookTheme.spacing.sm, vertical = 2.dp))
        Box(Modifier.widthIn(max = 300.dp).clip(RoundedCornerShape(
            topStart = EBookTheme.radius.sheet, topEnd = EBookTheme.radius.sheet,
            bottomStart = if (isUser) EBookTheme.radius.sheet else EBookTheme.spacing.xs,
            bottomEnd = if (isUser) EBookTheme.spacing.xs else EBookTheme.radius.sheet))
            .background(if (isUser) EBookTheme.colors.accent
            else EBookTheme.colors.surfaceElevated)
            .padding(EBookTheme.spacing.md)) {
            Column {
                // Collapsible reasoning section for stored messages
                if (parsed != null && parsed.reasoning.isNotEmpty()) {
                    Row(
                        Modifier.fillMaxWidth().clickable { showStoredReasoning = !showStoredReasoning }
                            .padding(bottom = if (showStoredReasoning) 6.dp else 0.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            ArcaneIcons.ArcaneStar,
                            contentDescription = null,
                            modifier = Modifier.size(14.dp),
                            tint = EBookTheme.colors.accent,
                        )
                        Spacer(Modifier.width(EBookTheme.spacing.xs))
                        Text("思考过程",
                            fontSize = 11.sp,
                            color = EBookTheme.colors.accent)
                        Spacer(Modifier.weight(1f))
                        Text(if (showStoredReasoning) "▲" else "▼",
                            fontSize = 10.sp,
                            color = EBookTheme.colors.textSecondary)
                    }
                    if (showStoredReasoning) {
                        Box(Modifier.fillMaxWidth()
                            .background(
                                EBookTheme.colors.surfacePrimary,
                                RoundedCornerShape(EBookTheme.radius.small))
                            .padding(6.dp)) {
                            SelectionContainer {
                                Text(parsed.reasoning,
                                    fontSize = 12.sp,
                                    color = EBookTheme.colors.textSecondary,
                                    lineHeight = 18.sp)
                            }
                        }
                    }
                }
                // Answer text (always selectable)
                SelectionContainer {
                    val answerText = if (parsed != null) parsed.answer else msg.content
                    if (isUser) {
                        Text(answerText,
                            color = EBookTheme.colors.onAccent,
                            fontSize = 15.sp)
                    } else {
                        Text(parseMarkdown(answerText),
                            color = EBookTheme.colors.textPrimary,
                            fontSize = 15.sp)
                    }
                }
            }
        }
    }
}

@Composable
internal fun StreamingBubble(
    content: String,
    reasoningContent: String,
    isReasoning: Boolean,
    thinkingTimeMs: Long,
    showReasoning: Boolean,
    onToggleReasoning: () -> Unit,
) {
    val thinkingSec = if (thinkingTimeMs > 0) thinkingTimeMs / 1000.0 else 0.0
    val hasReasoning = reasoningContent.isNotEmpty()

    Column(Modifier.fillMaxWidth().padding(vertical = EBookTheme.spacing.xs),
        horizontalAlignment = Alignment.Start) {
        Text("AI", fontSize = 11.sp,
            color = EBookTheme.colors.textTertiary,
            modifier = Modifier.padding(horizontal = EBookTheme.spacing.sm, vertical = 2.dp))

        // Reasoning panel (collapsible)
        if (hasReasoning) {
            Box(
                Modifier
                    .widthIn(max = 300.dp)
                    .clip(RoundedCornerShape(EBookTheme.radius.sheet, EBookTheme.radius.sheet, EBookTheme.radius.sheet, EBookTheme.spacing.xs))
                    .background(EBookTheme.colors.surfaceElevated)
                    .padding(EBookTheme.spacing.md),
            ) {
                Column {
                    Row(
                        Modifier.fillMaxWidth().clickable { onToggleReasoning() },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            ArcaneIcons.ArcaneStar,
                            contentDescription = null,
                            modifier = Modifier.size(14.dp),
                            tint = EBookTheme.colors.accent,
                        )
                        Spacer(Modifier.width(EBookTheme.spacing.xs))
                        Text(
                            if (isReasoning) "思考中…" else "已思考 " + "%.1f".format(thinkingSec) + "秒",
                            style = EBookTheme.typography.numericCaption,
                            color = EBookTheme.colors.accent)
                        Spacer(Modifier.weight(1f))
                        Icon(
                            if (showReasoning) Icons.Default.Close else Icons.AutoMirrored.Filled.Message,
                            contentDescription = null,
                            modifier = Modifier.size(14.dp),
                            tint = EBookTheme.colors.textSecondary,
                        )
                    }
                    if (showReasoning) {
                        Spacer(Modifier.height(EBookTheme.spacing.xs))
                        Box(Modifier.fillMaxWidth()
                            .background(
                                EBookTheme.colors.surfacePrimary,
                                RoundedCornerShape(EBookTheme.radius.small))
                            .padding(6.dp)) {
                            SelectionContainer {
                                Text(
                                    reasoningContent,
                                    fontSize = 12.sp,
                                    color = EBookTheme.colors.textSecondary,
                                    lineHeight = 18.sp,
                                )
                            }
                        }
                    }
                }
            }
            Spacer(Modifier.height(EBookTheme.spacing.xs))
        }

        // Answer bubble — 流式输出期间文本每个 token 都会重绘，SelectionContainer 的长按选择
        // 会被下一次重绘瞬间重置（表现为"有时选不中"）。流式阶段用普通 Text，落库后由
        // MessageBubble 里的 SelectionContainer 提供可选文本。
        Box(Modifier.widthIn(max = 300.dp)
            .clip(RoundedCornerShape(EBookTheme.radius.sheet, EBookTheme.radius.sheet, EBookTheme.radius.sheet, EBookTheme.spacing.xs))
            .background(EBookTheme.colors.surfaceElevated)
            .padding(EBookTheme.spacing.md)) {
            Text(parseMarkdown(content.ifEmpty { "…" }),
                color = EBookTheme.colors.textPrimary,
                fontSize = 15.sp)
        }

        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(start = EBookTheme.spacing.sm, top = 2.dp),
        ) {
            Icon(
                ArcaneIcons.ArcaneStar,
                contentDescription = null,
                modifier = Modifier.size(12.dp),
                tint = EBookTheme.colors.accent,
            )
            Spacer(Modifier.width(EBookTheme.spacing.xs))
            Text(
                if (isReasoning) "思考中…"
                else if (thinkingTimeMs > 0) "已思考 " + "%.1f".format(thinkingSec) + "秒 · 正在输入…"
                else "正在输入…",
                style = EBookTheme.typography.numericCaption,
                color = EBookTheme.colors.accent)
        }
    }
}

private fun formatTimestamp(ts: Long): String {
    if (ts == 0L) return ""
    return try {
        val sdf = SimpleDateFormat("MM-dd HH:mm", Locale.getDefault())
        sdf.format(Date(ts))
    } catch (_: Exception) { "" }
}

/**
 * 轻量 markdown 渲染：把 AI 答案里的 `**加粗**`、`*斜体*`、`` `代码` ``、
 * `# / ## / ### 标题`、`- 列表` 转成 AnnotatedString，其余按原样输出。
 * 刻意只做最常见标记，避免引入完整 markdown 库；未闭合的标记按普通文本处理（流式截断容错）。
 */
private fun parseMarkdown(text: String): AnnotatedString = buildAnnotatedString {
    val lines = text.split('\n')
    for ((idx, rawLine) in lines.withIndex()) {
        if (idx > 0) append('\n')
        val t = rawLine.trim()
        when {
            t.startsWith("### ") -> withStyle(SpanStyle(fontWeight = FontWeight.Bold)) {
                appendInlineMarkdown(t.removePrefix("### "))
            }
            t.startsWith("## ") -> withStyle(SpanStyle(fontWeight = FontWeight.Bold)) {
                appendInlineMarkdown(t.removePrefix("## "))
            }
            t.startsWith("# ") -> withStyle(SpanStyle(fontWeight = FontWeight.Bold)) {
                appendInlineMarkdown(t.removePrefix("# "))
            }
            t.startsWith("- ") -> {
                append("• ")
                appendInlineMarkdown(t.removePrefix("- "))
            }
            else -> appendInlineMarkdown(rawLine)
        }
    }
}

private fun AnnotatedString.Builder.appendInlineMarkdown(text: String) {
    var i = 0
    while (i < text.length) {
        when {
            text.startsWith("**", i) -> {
                val end = text.indexOf("**", i + 2)
                if (end > i + 2) {
                    withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append(text, i + 2, end) }
                    i = end + 2
                } else { append(text[i]); i++ }
            }
            text.startsWith("*", i) -> {
                val end = text.indexOf("*", i + 1)
                if (end > i + 1) {
                    withStyle(SpanStyle(fontStyle = FontStyle.Italic)) { append(text, i + 1, end) }
                    i = end + 1
                } else { append(text[i]); i++ }
            }
            text.startsWith("`", i) -> {
                val end = text.indexOf("`", i + 1)
                if (end > i + 1) {
                    withStyle(SpanStyle(fontFamily = FontFamily.Monospace)) { append(text, i + 1, end) }
                    i = end + 1
                } else { append(text[i]); i++ }
            }
            else -> { append(text[i]); i++ }
        }
    }
}
