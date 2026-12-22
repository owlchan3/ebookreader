package com.ebookreader.ui.reader

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ebookreader.domain.model.Annotation
import com.ebookreader.domain.model.AnnotationStyle
import com.ebookreader.domain.model.Bookmark
import com.ebookreader.domain.model.LookupState
import com.ebookreader.ui.common.AppBottomSheet
import com.ebookreader.ui.common.ArcaneDivider
import com.ebookreader.ui.common.ArcaneIcons
import com.ebookreader.ui.common.VerticalScrollbar
import com.ebookreader.ui.common.computeScrollFraction
import com.ebookreader.ui.detail.DetailSegmentedPill
import com.ebookreader.ui.theme.EBookTheme
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

internal val readerHighlightColors: List<Int> = listOf(
    0xFFFFEB3B.toInt(), // 黄
    0xFF4CAF50.toInt(), // 绿
    0xFF2196F3.toInt(), // 蓝
    0xFFE91E63.toInt(), // 粉
    0xFFFF9800.toInt(), // 橙
    0xFF9C27B0.toInt(), // 紫
)

private val highlightStyleLabels: List<Pair<AnnotationStyle, String>> = listOf(
    AnnotationStyle.HIGHLIGHT to "高光",
    AnnotationStyle.UNDERLINE to "横线",
    AnnotationStyle.WAVY to "波浪线",
)

/** 1. 书签与页记抽屉（保留 `lockGestures = true` 防误触锁定） */
@Composable
internal fun ReaderBookmarksSheet(
    bookmarks: List<Bookmark>,
    bookmarkPageLabel: (Bookmark) -> String?,
    onAddBookmark: () -> Unit,
    onJumpToBookmark: (Bookmark) -> Unit,
    onRemoveBookmark: (Long) -> Unit,
    onUpdateNote: (Long, String) -> Unit,
    onDismiss: () -> Unit,
) {
    var editingBookmarkId by remember { mutableStateOf<Long?>(null) }
    var editingNote by remember { mutableStateOf("") }

    AppBottomSheet(
        title = "书签",
        archiveCode = "BOOKMARKS",
        lockGestures = true,
        onDismissRequest = {
            editingBookmarkId = null
            onDismiss()
        },
        headerAction = {
            TextButton(onClick = onAddBookmark) {
                Icon(ArcaneIcons.CrossPlus, null, Modifier.size(15.dp))
                Spacer(Modifier.width(4.dp))
                Text("当前页", fontSize = 13.sp)
            }
        },
    ) {
        if (bookmarks.isEmpty()) {
            Text(
                "暂无书签。添加书签后可在此记录当页随笔。",
                color = EBookTheme.colors.textTertiary,
                fontSize = 13.sp,
            )
        } else {
            LazyColumn(Modifier.heightIn(max = 380.dp)) {
                itemsIndexed(bookmarks) { _, bm ->
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 4.dp)
                            .clickable {
                                onJumpToBookmark(bm)
                                onDismiss()
                            },
                        shape = RoundedCornerShape(EBookTheme.radius.card),
                        colors = CardDefaults.cardColors(containerColor = EBookTheme.colors.surfaceElevated),
                        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
                    ) {
                        Column(Modifier.padding(12.dp)) {
                            Row(
                                Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(
                                    ArcaneIcons.BookmarkCatalogue,
                                    contentDescription = null,
                                    modifier = Modifier.size(17.dp),
                                    tint = EBookTheme.colors.accent,
                                )
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    bookmarkPageLabel(bm) ?: bm.title,
                                    modifier = Modifier.weight(1f),
                                    style = EBookTheme.typography.bodySecondary.copy(fontWeight = FontWeight.Medium),
                                )
                                Text(
                                    formatReaderTimestamp(bm.createdTimestamp),
                                    style = EBookTheme.typography.numericCaption,
                                    color = EBookTheme.colors.textTertiary,
                                )
                                IconButton(
                                    onClick = { onRemoveBookmark(bm.id) },
                                    modifier = Modifier.size(30.dp),
                                ) {
                                    Icon(
                                        ArcaneIcons.TrashCanister,
                                        contentDescription = "删除",
                                        modifier = Modifier.size(16.dp),
                                        tint = EBookTheme.colors.danger,
                                    )
                                }
                            }
                            if (editingBookmarkId == bm.id) {
                                Spacer(Modifier.height(6.dp))
                                OutlinedTextField(
                                    value = editingNote,
                                    onValueChange = { editingNote = it },
                                    label = { Text("笔记") },
                                    modifier = Modifier.fillMaxWidth(),
                                    minLines = 2,
                                )
                                Spacer(Modifier.height(4.dp))
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                                    TextButton(onClick = { editingBookmarkId = null }) { Text("取消") }
                                    TextButton(onClick = {
                                        onUpdateNote(bm.id, editingNote)
                                        editingBookmarkId = null
                                    }) { Text("保存") }
                                }
                            } else {
                                if (bm.note.isNotEmpty()) {
                                    Spacer(Modifier.height(4.dp))
                                    Text(
                                        bm.note,
                                        style = EBookTheme.typography.bodySecondary,
                                        color = EBookTheme.colors.textSecondary,
                                    )
                                }
                                TextButton(onClick = {
                                    editingBookmarkId = bm.id
                                    editingNote = bm.note
                                }) {
                                    Text(if (bm.note.isEmpty()) "添加笔记" else "编辑笔记", fontSize = 12.sp)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/** 2. 划线样式与颜色选择抽屉 */
@Composable
internal fun ReaderHighlightSheet(
    pending: PendingSelection,
    onApply: (AnnotationStyle, Int) -> Unit,
    onDismiss: () -> Unit,
) {
    var style by remember(pending) { mutableStateOf(AnnotationStyle.HIGHLIGHT) }
    var color by remember(pending) { mutableStateOf(readerHighlightColors.first()) }
    val haptic = LocalHapticFeedback.current

    AppBottomSheet(
        title = "划线",
        archiveCode = "HIGHLIGHT",
        onDismissRequest = onDismiss,
    ) {
        Text(
            "「${pending.text.take(36)}」",
            style = EBookTheme.typography.bodySecondary,
            fontStyle = FontStyle.Italic,
            color = EBookTheme.colors.textSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.height(EBookTheme.spacing.md))
        Text("线条样式", style = EBookTheme.typography.caption, color = EBookTheme.colors.textSecondary)
        Spacer(Modifier.height(6.dp))
        HighlightStyleSelector(style) { style = it }
        Spacer(Modifier.height(EBookTheme.spacing.md))
        Text("标记墨色", style = EBookTheme.typography.caption, color = EBookTheme.colors.textSecondary)
        Spacer(Modifier.height(8.dp))
        ColorSelector(color) { color = it }
        Spacer(Modifier.height(EBookTheme.spacing.lg))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            TextButton(onClick = onDismiss) { Text("取消") }
            Spacer(Modifier.width(EBookTheme.spacing.sm))
            Button(
                onClick = {
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onApply(style, color)
                },
                shape = RoundedCornerShape(EBookTheme.radius.pill),
                colors = ButtonDefaults.buttonColors(
                    containerColor = EBookTheme.colors.accent,
                    contentColor = EBookTheme.colors.onAccent,
                ),
            ) { Text("划线") }
        }
    }
}

/** 3. 新建批注抽屉 */
@Composable
internal fun ReaderAnnotationInputSheet(
    pending: PendingSelection,
    onSave: (String, AnnotationStyle, Int) -> Unit,
    onDismiss: () -> Unit,
) {
    var note by remember(pending) { mutableStateOf("") }
    var style by remember(pending) { mutableStateOf(AnnotationStyle.HIGHLIGHT) }
    var color by remember(pending) { mutableStateOf(readerHighlightColors.first()) }
    val haptic = LocalHapticFeedback.current

    AppBottomSheet(
        title = "撰写批注",
        archiveCode = "ANNOTATE",
        onDismissRequest = onDismiss,
    ) {
        Column(Modifier.verticalScroll(rememberScrollState())) {
            Text(
                "「${pending.text.take(36)}」",
                style = EBookTheme.typography.bodySecondary,
                fontStyle = FontStyle.Italic,
                color = EBookTheme.colors.textSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(EBookTheme.spacing.sm))
            OutlinedTextField(
                value = note,
                onValueChange = { note = it },
                label = { Text("批注随笔") },
                modifier = Modifier.fillMaxWidth(),
                minLines = 2,
                maxLines = 5,
            )
            Spacer(Modifier.height(EBookTheme.spacing.md))
            Text("线条样式", style = EBookTheme.typography.caption, color = EBookTheme.colors.textSecondary)
            Spacer(Modifier.height(6.dp))
            HighlightStyleSelector(style) { style = it }
            Spacer(Modifier.height(EBookTheme.spacing.md))
            Text("标记墨色", style = EBookTheme.typography.caption, color = EBookTheme.colors.textSecondary)
            Spacer(Modifier.height(8.dp))
            ColorSelector(color) { color = it }
            Spacer(Modifier.height(EBookTheme.spacing.lg))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = onDismiss) { Text("取消") }
                Spacer(Modifier.width(EBookTheme.spacing.sm))
                Button(
                    onClick = { onSave(note, style, color) },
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

/** 4. 离线词典释义抽屉 */
@Composable
internal fun ReaderDictionarySheet(
    lookupState: LookupState,
    onDismiss: () -> Unit,
) {
    when (lookupState) {
        LookupState.Idle -> {}
        LookupState.Loading -> {
            AppBottomSheet(
                title = "查阅辞书",
                archiveCode = "LEXICON",
                onDismissRequest = onDismiss,
            ) {
                Box(Modifier.fillMaxWidth().padding(28.dp), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(Modifier.size(28.dp), strokeWidth = 2.5.dp)
                }
            }
        }
        is LookupState.Success -> {
            val entry = lookupState.entry
            AppBottomSheet(
                title = entry.word,
                archiveCode = "LEXICON",
                onDismissRequest = onDismiss,
            ) {
                Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState())) {
                    if (!entry.phonetic.isNullOrBlank()) {
                        Text(
                            entry.phonetic,
                            style = EBookTheme.typography.bodySecondary,
                            color = EBookTheme.colors.accent,
                        )
                        Spacer(Modifier.height(EBookTheme.spacing.sm))
                    }
                    entry.definitions.forEach { d ->
                        val typeLabel = d.type?.takeIf { it.isNotBlank() }?.let { "【$it】" } ?: ""
                        Text(
                            "• $typeLabel${d.definition}",
                            style = EBookTheme.typography.bodyPrimary,
                            color = EBookTheme.colors.textPrimary,
                        )
                        d.examples.forEach { ex ->
                            Spacer(Modifier.height(2.dp))
                            Text(
                                ex,
                                modifier = Modifier.padding(start = 12.dp),
                                style = EBookTheme.typography.bodySecondary,
                                color = EBookTheme.colors.textSecondary,
                            )
                        }
                        Spacer(Modifier.height(6.dp))
                    }
                    if (!entry.note.isNullOrBlank()) {
                        Spacer(Modifier.height(6.dp))
                        Text(
                            entry.note,
                            style = EBookTheme.typography.bodySecondary,
                            color = EBookTheme.colors.textSecondary,
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    Text(
                        "典源：${entry.source}",
                        style = EBookTheme.typography.caption,
                        color = EBookTheme.colors.textTertiary,
                    )
                }
            }
        }
        is LookupState.Error -> {
            AppBottomSheet(
                title = "辞书未收录",
                archiveCode = "LEXICON",
                onDismissRequest = onDismiss,
            ) {
                Text(
                    lookupState.message,
                    style = EBookTheme.typography.bodyPrimary,
                    color = EBookTheme.colors.textSecondary,
                )
            }
        }
    }
}

/** 5. 批注与划线总览抽屉（保留 `lockGestures = true` 与双页签像素级 VerticalScrollbar） */
@Composable
internal fun ReaderAnnotationsListSheet(
    annotations: List<Annotation>,
    annotationPageLabel: (Annotation) -> String,
    onJumpToPage: (Int) -> Unit,
    onRemoveAnnotation: (Long) -> Unit,
    onEditAnnotation: (Long, String, AnnotationStyle, Int) -> Unit,
    onDismiss: () -> Unit,
) {
    var editingAnnotationId by remember { mutableStateOf<Long?>(null) }
    var editingNote by remember { mutableStateOf("") }
    var editingStyle by remember { mutableStateOf(AnnotationStyle.HIGHLIGHT) }
    var editingColor by remember { mutableStateOf(readerHighlightColors.first()) }
    var showHighlightsTab by remember { mutableStateOf(false) }
    val noteListState = rememberLazyListState()
    val highlightListState = rememberLazyListState()
    val scope = rememberCoroutineScope()

    val noteAnnotations = annotations.filter { it.note.isNotEmpty() }
    val highlightAnnotations = annotations.filter { it.note.isEmpty() }

    AppBottomSheet(
        title = "批注与划线",
        archiveCode = "NOTES",
        lockGestures = true,
        onDismissRequest = {
            editingAnnotationId = null
            onDismiss()
        },
        headerAction = {
            DetailSegmentedPill(
                firstLabel = "批注 (${noteAnnotations.size})",
                secondLabel = "划线 (${highlightAnnotations.size})",
                isSecondSelected = showHighlightsTab,
                onSelectSecond = { showHighlightsTab = it },
            )
            Spacer(Modifier.width(4.dp))
        },
    ) {
        if (!showHighlightsTab) {
            if (noteAnnotations.isEmpty()) {
                Text(
                    "暂无批注。在正文中长按选词后点「批注」即可记录。",
                    color = EBookTheme.colors.textTertiary,
                    fontSize = 13.sp,
                )
            } else {
                Box(Modifier.height(380.dp)) {
                    LazyColumn(Modifier.fillMaxSize(), state = noteListState) {
                        itemsIndexed(noteAnnotations) { _, ann ->
                            Card(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 4.dp)
                                    .clickable {
                                        onJumpToPage(ann.pageIndex)
                                        onDismiss()
                                    },
                                shape = RoundedCornerShape(EBookTheme.radius.card),
                                colors = CardDefaults.cardColors(containerColor = EBookTheme.colors.surfaceElevated),
                                elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
                            ) {
                                Column(Modifier.padding(12.dp)) {
                                    Row(
                                        Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Icon(ArcaneIcons.QuillNib, null, Modifier.size(16.dp), tint = EBookTheme.colors.accent)
                                        Spacer(Modifier.width(8.dp))
                                        Text(
                                            annotationPageLabel(ann),
                                            modifier = Modifier.weight(1f),
                                            style = EBookTheme.typography.bodySecondary.copy(fontWeight = FontWeight.Medium),
                                        )
                                        Text(
                                            formatReaderTimestamp(ann.createdTimestamp),
                                            style = EBookTheme.typography.numericCaption,
                                            color = EBookTheme.colors.textTertiary,
                                        )
                                        IconButton(
                                            onClick = { onRemoveAnnotation(ann.id) },
                                            modifier = Modifier.size(28.dp),
                                        ) {
                                            Icon(ArcaneIcons.TrashCanister, "删除", Modifier.size(16.dp), tint = EBookTheme.colors.danger)
                                        }
                                    }
                                    Spacer(Modifier.height(6.dp))
                                    Row(
                                        Modifier.fillMaxWidth().height(IntrinsicSize.Min),
                                        verticalAlignment = Alignment.Top,
                                    ) {
                                        Box(
                                            Modifier
                                                .width(2.5.dp)
                                                .fillMaxHeight()
                                                .background(EBookTheme.colors.accent),
                                        )
                                        Spacer(Modifier.width(8.dp))
                                        Text(
                                            ann.selectedText,
                                            style = EBookTheme.typography.bodySecondary,
                                            fontStyle = FontStyle.Italic,
                                            color = EBookTheme.colors.textSecondary,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                    if (editingAnnotationId == ann.id) {
                                        Spacer(Modifier.height(6.dp))
                                        OutlinedTextField(
                                            value = editingNote,
                                            onValueChange = { editingNote = it },
                                            label = { Text("笔记") },
                                            modifier = Modifier.fillMaxWidth(),
                                            minLines = 2,
                                        )
                                        Spacer(Modifier.height(8.dp))
                                        HighlightStyleSelector(editingStyle) { editingStyle = it }
                                        Spacer(Modifier.height(6.dp))
                                        ColorSelector(editingColor) { editingColor = it }
                                        Spacer(Modifier.height(4.dp))
                                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                                            TextButton(onClick = { editingAnnotationId = null }) { Text("取消") }
                                            TextButton(onClick = {
                                                onEditAnnotation(ann.id, editingNote, editingStyle, editingColor)
                                                editingAnnotationId = null
                                            }) { Text("保存") }
                                        }
                                    } else {
                                        Spacer(Modifier.height(8.dp))
                                        Box(
                                            Modifier
                                                .fillMaxWidth()
                                                .clip(RoundedCornerShape(EBookTheme.radius.small))
                                                .background(EBookTheme.colors.surfacePrimary)
                                                .padding(10.dp),
                                        ) {
                                            Column {
                                                Text(
                                                    "✦ 笔记",
                                                    fontSize = 10.sp,
                                                    fontWeight = FontWeight.Bold,
                                                    color = EBookTheme.colors.accent,
                                                )
                                                Spacer(Modifier.height(2.dp))
                                                Text(
                                                    ann.note,
                                                    style = EBookTheme.typography.bodySecondary,
                                                    color = EBookTheme.colors.textPrimary,
                                                )
                                            }
                                        }
                                        TextButton(onClick = {
                                            editingAnnotationId = ann.id
                                            editingNote = ann.note
                                            editingStyle = ann.style
                                            editingColor = ann.color
                                        }) { Text("编辑笔记", fontSize = 12.sp) }
                                    }
                                }
                            }
                        }
                    }
                    val noteListInfo = noteListState.layoutInfo
                    val noteVisible = noteListInfo.visibleItemsInfo
                    val noteAvgExtent = if (noteVisible.isEmpty()) 0f else noteVisible.map { it.size.toFloat() }.average().toFloat()
                    val noteViewport = (noteListInfo.viewportEndOffset - noteListInfo.viewportStartOffset).toFloat()
                    val noteFraction = computeScrollFraction(
                        firstVisibleIndex = noteListState.firstVisibleItemIndex,
                        firstVisibleScrollOffset = noteListState.firstVisibleItemScrollOffset,
                        itemExtent = noteAvgExtent,
                        totalItems = noteListInfo.totalItemsCount,
                        columns = 1,
                        viewportExtent = noteViewport,
                    )
                    VerticalScrollbar(
                        fraction = noteFraction,
                        onScrollFraction = { frac ->
                            val info = noteListState.layoutInfo
                            val visible = info.visibleItemsInfo
                            if (visible.isNotEmpty()) {
                                val avg = visible.map { it.size.toFloat() }.average().toFloat()
                                val scrollable = (avg * info.totalItemsCount - noteViewport).coerceAtLeast(1f)
                                val target = frac * scrollable
                                val current = noteListState.firstVisibleItemIndex * avg + noteListState.firstVisibleItemScrollOffset
                                scope.launch { noteListState.scroll { scrollBy(target - current) } }
                            }
                        },
                        modifier = Modifier.align(Alignment.CenterEnd),
                        canScroll = noteListState.canScrollForward || noteListState.canScrollBackward,
                    )
                }
            }
        } else {
            if (highlightAnnotations.isEmpty()) {
                Text(
                    "暂无划线。在正文中长按选词后点「划线」即可标记。",
                    color = EBookTheme.colors.textTertiary,
                    fontSize = 13.sp,
                )
            } else {
                Box(Modifier.height(380.dp)) {
                    LazyColumn(Modifier.fillMaxSize(), state = highlightListState) {
                        itemsIndexed(highlightAnnotations) { _, ann ->
                            Card(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 4.dp)
                                    .clickable {
                                        onJumpToPage(ann.pageIndex)
                                        onDismiss()
                                    },
                                shape = RoundedCornerShape(EBookTheme.radius.card),
                                colors = CardDefaults.cardColors(containerColor = EBookTheme.colors.surfaceElevated),
                                elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
                            ) {
                                Column(Modifier.padding(12.dp)) {
                                    Row(
                                        Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Text(
                                            highlightStyleLabels.firstOrNull { it.first == ann.style }?.second ?: "高光",
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            color = EBookTheme.colors.accent,
                                        )
                                        Spacer(Modifier.width(8.dp))
                                        Text(
                                            annotationPageLabel(ann),
                                            modifier = Modifier.weight(1f),
                                            style = EBookTheme.typography.bodySecondary,
                                        )
                                        Text(
                                            formatReaderTimestamp(ann.createdTimestamp),
                                            style = EBookTheme.typography.numericCaption,
                                            color = EBookTheme.colors.textTertiary,
                                        )
                                        IconButton(
                                            onClick = { onRemoveAnnotation(ann.id) },
                                            modifier = Modifier.size(28.dp),
                                        ) {
                                            Icon(ArcaneIcons.TrashCanister, "删除", Modifier.size(16.dp), tint = EBookTheme.colors.danger)
                                        }
                                    }
                                    Spacer(Modifier.height(6.dp))
                                    Row(
                                        Modifier.fillMaxWidth().height(IntrinsicSize.Min),
                                        verticalAlignment = Alignment.Top,
                                    ) {
                                        Box(
                                            Modifier
                                                .width(3.dp)
                                                .fillMaxHeight()
                                                .background(Color(ann.color.toLong() and 0xFFFFFFFFL)),
                                        )
                                        Spacer(Modifier.width(8.dp))
                                        Text(
                                            ann.selectedText,
                                            style = EBookTheme.typography.bodySecondary,
                                            color = EBookTheme.colors.textPrimary,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                }
                            }
                        }
                    }
                    val hlInfo = highlightListState.layoutInfo
                    val hlVisible = hlInfo.visibleItemsInfo
                    val hlAvgExtent = if (hlVisible.isEmpty()) 0f else hlVisible.map { it.size.toFloat() }.average().toFloat()
                    val hlViewport = (hlInfo.viewportEndOffset - hlInfo.viewportStartOffset).toFloat()
                    val hlFraction = computeScrollFraction(
                        firstVisibleIndex = highlightListState.firstVisibleItemIndex,
                        firstVisibleScrollOffset = highlightListState.firstVisibleItemScrollOffset,
                        itemExtent = hlAvgExtent,
                        totalItems = hlInfo.totalItemsCount,
                        columns = 1,
                        viewportExtent = hlViewport,
                    )
                    VerticalScrollbar(
                        fraction = hlFraction,
                        onScrollFraction = { frac ->
                            val info = highlightListState.layoutInfo
                            val visible = info.visibleItemsInfo
                            if (visible.isNotEmpty()) {
                                val avg = visible.map { it.size.toFloat() }.average().toFloat()
                                val scrollable = (avg * info.totalItemsCount - hlViewport).coerceAtLeast(1f)
                                val target = frac * scrollable
                                val current = highlightListState.firstVisibleItemIndex * avg + highlightListState.firstVisibleItemScrollOffset
                                scope.launch { highlightListState.scroll { scrollBy(target - current) } }
                            }
                        },
                        modifier = Modifier.align(Alignment.CenterEnd),
                        canScroll = highlightListState.canScrollForward || highlightListState.canScrollBackward,
                    )
                }
            }
        }
    }
}

/** 6. 书内全文搜索抽屉 */
@Composable
internal fun ReaderSearchSheet(
    searchQuery: String,
    isSearching: Boolean,
    searchResults: List<SearchResultItem>,
    onQueryChange: (String) -> Unit,
    onPerformSearch: (String) -> Unit,
    onSelectResult: (SearchResultItem) -> Unit,
    onDismiss: () -> Unit,
) {
    AppBottomSheet(
        title = "书内检索",
        archiveCode = "SEARCH",
        onDismissRequest = onDismiss,
    ) {
        OutlinedTextField(
            value = searchQuery,
            onValueChange = onQueryChange,
            label = { Text("输入检索词") },
            leadingIcon = { Icon(ArcaneIcons.SearchLens, null, Modifier.size(18.dp)) },
            modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp, max = 160.dp),
            singleLine = false,
            minLines = 1,
            maxLines = 3,
        )
        Spacer(Modifier.height(EBookTheme.spacing.sm))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            Button(
                onClick = { onPerformSearch(searchQuery) },
                shape = RoundedCornerShape(EBookTheme.radius.pill),
                colors = ButtonDefaults.buttonColors(
                    containerColor = EBookTheme.colors.accent,
                    contentColor = EBookTheme.colors.onAccent,
                ),
            ) {
                Icon(ArcaneIcons.SearchLens, null, Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text("检索")
            }
        }
        Spacer(Modifier.height(EBookTheme.spacing.sm))
        if (isSearching) {
            Box(Modifier.fillMaxWidth().padding(16.dp), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp)
            }
        } else if (searchResults.isNotEmpty()) {
            Text(
                "共命中 ${searchResults.size} 处",
                style = EBookTheme.typography.numericCaption,
                color = EBookTheme.colors.textSecondary,
            )
            Spacer(Modifier.height(6.dp))
            LazyColumn(Modifier.heightIn(max = 320.dp)) {
                itemsIndexed(searchResults) { _, result ->
                    Text(
                        result.title,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(EBookTheme.radius.small))
                            .clickable { onSelectResult(result) }
                            .padding(vertical = 9.dp, horizontal = 4.dp),
                        style = EBookTheme.typography.bodySecondary,
                        color = EBookTheme.colors.textPrimary,
                    )
                    HorizontalDivider(thickness = 0.5.dp, color = EBookTheme.colors.divider)
                }
            }
        } else if (searchQuery.isNotEmpty()) {
            Text("未找到匹配段落", color = EBookTheme.colors.textTertiary, fontSize = 13.sp)
        }
    }
}

/** 7. 阅读排版设置抽屉（字号、亮度、纸张主题、翻页模式、繁简转换；严格遵守 Readium 主题契约） */
@Composable
internal fun ReaderTypographySettingsSheet(
    fontSize: Double,
    brightness: Float,
    themeKey: String,
    scrollMode: Boolean,
    chineseConversion: String,
    onApplyFontSize: (Double) -> Unit,
    onApplyBrightness: (Float) -> Unit,
    onApplyTheme: (String) -> Unit,
    onApplyScrollMode: (Boolean) -> Unit,
    onApplyConversion: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    AppBottomSheet(
        title = "阅读排版",
        archiveCode = "TYPOGRAPHY",
        onDismissRequest = onDismiss,
    ) {
        Column(Modifier.verticalScroll(rememberScrollState())) {
            // 字号
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("字号比例", fontWeight = FontWeight.Medium, fontSize = 14.sp)
                Spacer(Modifier.weight(1f))
                Text(
                    "${"%.2f".format(fontSize).trimEnd('0').trimEnd('.')}x",
                    style = EBookTheme.typography.numericCaption.copy(fontSize = 12.sp),
                    color = EBookTheme.colors.accent,
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(ArcaneIcons.TypographyAa, null, Modifier.size(15.dp), tint = EBookTheme.colors.textSecondary)
                Slider(
                    value = fontSize.toFloat(),
                    onValueChange = {
                        val stepped = ((it * 20).roundToInt() / 20.0).coerceIn(0.8, 1.5)
                        onApplyFontSize(stepped)
                    },
                    valueRange = 0.8f..1.5f,
                    steps = 13,
                    colors = SliderDefaults.colors(
                        thumbColor = EBookTheme.colors.accent,
                        activeTrackColor = EBookTheme.colors.accent,
                        inactiveTrackColor = EBookTheme.colors.surfaceElevated,
                    ),
                    modifier = Modifier.weight(1f).padding(horizontal = 8.dp),
                )
                Icon(ArcaneIcons.TypographyAa, null, Modifier.size(22.dp), tint = EBookTheme.colors.textSecondary)
            }

            Spacer(Modifier.height(EBookTheme.spacing.sm))
            ArcaneDivider()
            Spacer(Modifier.height(EBookTheme.spacing.sm))

            // 亮度
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("画面亮度", fontWeight = FontWeight.Medium, fontSize = 14.sp)
                Spacer(Modifier.weight(1f))
                Text(
                    "${(brightness * 100).toInt()}%",
                    style = EBookTheme.typography.numericCaption.copy(fontSize = 12.sp),
                    color = EBookTheme.colors.accent,
                )
            }
            Slider(
                value = brightness,
                onValueChange = onApplyBrightness,
                valueRange = 0.2f..1.0f,
                colors = SliderDefaults.colors(
                    thumbColor = EBookTheme.colors.accent,
                    activeTrackColor = EBookTheme.colors.accent,
                    inactiveTrackColor = EBookTheme.colors.surfaceElevated,
                ),
                modifier = Modifier.fillMaxWidth(),
            )

            Spacer(Modifier.height(EBookTheme.spacing.sm))
            ArcaneDivider()
            Spacer(Modifier.height(EBookTheme.spacing.sm))

            // 四套纸张主题圆章（直接叠加细纸纹理）
            Text("纸张底色", fontWeight = FontWeight.Medium, fontSize = 14.sp)
            Spacer(Modifier.height(8.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                PaperThemeMedallion("宣纸", Color(0xFFFAF6EE), Color(0xFF241D17), selected = themeKey == "default") {
                    onApplyTheme("default")
                }
                PaperThemeMedallion("棕褐", Color(0xFFEFE3CC), Color(0xFF33261A), selected = themeKey == "sepia") {
                    onApplyTheme("sepia")
                }
                PaperThemeMedallion("松烟青", Color(0xFFE4ECE6), Color(0xFF1F2E24), selected = themeKey == "sage") {
                    onApplyTheme("sage")
                }
                PaperThemeMedallion("暗夜", Color(0xFF181614), Color(0xFFE3D9C6), selected = themeKey == "dark") {
                    onApplyTheme("dark")
                }
            }

            Spacer(Modifier.height(EBookTheme.spacing.md))
            ArcaneDivider()
            Spacer(Modifier.height(EBookTheme.spacing.sm))

            // 翻页模式
            Text("翻页方式", fontWeight = FontWeight.Medium, fontSize = 14.sp)
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OptionPill("左右翻页", selected = !scrollMode) { onApplyScrollMode(false) }
                OptionPill("上下滚动", selected = scrollMode) { onApplyScrollMode(true) }
            }

            Spacer(Modifier.height(EBookTheme.spacing.md))
            ArcaneDivider()
            Spacer(Modifier.height(EBookTheme.spacing.sm))

            // 繁简转换
            Text("繁简转换", fontWeight = FontWeight.Medium, fontSize = 14.sp)
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OptionPill("原样", selected = chineseConversion == "none") { onApplyConversion("none") }
                OptionPill("繁 → 简", selected = chineseConversion == "t2s") { onApplyConversion("t2s") }
                OptionPill("简 → 繁", selected = chineseConversion == "s2t") { onApplyConversion("s2t") }
            }
            Spacer(Modifier.height(EBookTheme.spacing.sm))
        }
    }
}

/** 8. 选词「新建章节标题」底部抽屉（替代原生生硬 AlertDialog） */
@Composable
internal fun ReaderChapterSplitSheet(
    pending: PendingSelection,
    onConfirmSplit: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var titleText by remember(pending) {
        mutableStateOf(pending.text.trim().replace(Regex("""\s+"""), " ").take(80))
    }
    val haptic = LocalHapticFeedback.current
    AppBottomSheet(
        title = "新建章节标题",
        archiveCode = "CHAPTER SPLIT",
        onDismissRequest = onDismiss,
    ) {
        Text(
            "将在选中文字处结束本章并新建新章节；若选中位置在本章开头，则直接更新当前章节标题。",
            style = EBookTheme.typography.bodySecondary,
            color = EBookTheme.colors.textSecondary,
        )
        Spacer(Modifier.height(EBookTheme.spacing.md))
        OutlinedTextField(
            value = titleText,
            onValueChange = { titleText = it },
            label = { Text("章节标题") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(EBookTheme.spacing.md))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            TextButton(onClick = onDismiss) { Text("取消") }
            Spacer(Modifier.width(EBookTheme.spacing.sm))
            Button(
                enabled = titleText.isNotBlank(),
                onClick = {
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onConfirmSplit(titleText)
                },
                shape = RoundedCornerShape(EBookTheme.radius.pill),
                colors = ButtonDefaults.buttonColors(
                    containerColor = EBookTheme.colors.accent,
                    contentColor = EBookTheme.colors.onAccent,
                ),
            ) { Text("确认新建") }
        }
    }
}

@Composable
private fun PaperThemeMedallion(
    label: String,
    bg: Color,
    fg: Color,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val haptic = LocalHapticFeedback.current
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .clip(RoundedCornerShape(EBookTheme.radius.card))
            .clickable {
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                onClick()
            }
            .padding(horizontal = 8.dp, vertical = 4.dp),
    ) {
        Box(
            modifier = Modifier
                .size(38.dp)
                .background(bg, CircleShape)
                .border(
                    width = if (selected) 2.dp else 0.8.dp,
                    color = if (selected) EBookTheme.colors.accent else EBookTheme.colors.divider,
                    shape = CircleShape,
                ),
            contentAlignment = Alignment.Center,
        ) {
            Text("文", fontFamily = EBookTheme.typography.bookTitleFamily, fontSize = 13.sp, color = fg)
        }
        Spacer(Modifier.height(4.dp))
        Text(
            label,
            fontSize = 11.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            color = if (selected) EBookTheme.colors.accent else EBookTheme.colors.textSecondary,
        )
    }
}

@Composable
private fun OptionPill(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val haptic = LocalHapticFeedback.current
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(EBookTheme.radius.pill))
            .background(if (selected) EBookTheme.colors.accentContainer else EBookTheme.colors.surfaceElevated)
            .clickable {
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                onClick()
            }
            .padding(horizontal = 16.dp, vertical = 8.dp),
    ) {
        Text(
            text = label,
            fontSize = 13.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            color = if (selected) EBookTheme.colors.onAccentContainer else EBookTheme.colors.textSecondary,
        )
    }
}

@Composable
private fun HighlightStyleSelector(
    selected: AnnotationStyle,
    onSelect: (AnnotationStyle) -> Unit,
) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        highlightStyleLabels.forEach { (style, label) ->
            OptionPill(label = label, selected = style == selected) { onSelect(style) }
        }
    }
}

@Composable
private fun ColorSelector(
    selected: Int,
    onSelect: (Int) -> Unit,
) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        readerHighlightColors.forEach { color ->
            val isSelected = color == selected
            Box(
                modifier = Modifier
                    .size(28.dp)
                    .clip(CircleShape)
                    .background(Color(color.toLong() and 0xFFFFFFFFL))
                    .border(
                        width = if (isSelected) 2.5.dp else 1.dp,
                        color = if (isSelected) EBookTheme.colors.textPrimary else EBookTheme.colors.divider,
                        shape = CircleShape,
                    )
                    .clickable { onSelect(color) },
            )
        }
    }
}

private fun formatReaderTimestamp(ts: Long): String {
    if (ts == 0L) return ""
    return try {
        val sdf = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault())
        sdf.format(Date(ts))
    } catch (_: Exception) { "" }
}
