package com.ebookreader.ui.decompose

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.filled.AccountTree
import androidx.compose.material.icons.filled.BookmarkAdd
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.FloatingActionButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ebookreader.domain.decompose.AnalysisExporter
import com.ebookreader.domain.decompose.EntityGraphEngine
import com.ebookreader.domain.model.AnalysisSection
import com.ebookreader.domain.model.BookDecomposition
import com.ebookreader.domain.model.DecomposedChapter
import com.ebookreader.domain.model.DialogueTurn
import com.ebookreader.domain.model.LimitationNote
import com.ebookreader.domain.model.PassageNote
import com.ebookreader.domain.model.ReadingOverview
import com.ebookreader.domain.model.StudyQuestion
import com.ebookreader.domain.model.TopicTrack
import com.ebookreader.domain.model.VerificationSummary
import com.ebookreader.ui.common.AppBottomSheet
import com.ebookreader.ui.common.AppTextField
import com.ebookreader.ui.common.ArcaneDivider
import com.ebookreader.ui.common.ArcaneIcons
import com.ebookreader.ui.common.VerticalScrollbar
import com.ebookreader.ui.common.computeLazyListScrollFraction
import com.ebookreader.ui.common.scrollLazyListToFraction
import com.ebookreader.ui.theme.EBookTheme
import kotlinx.coroutines.launch

@Immutable
private sealed interface GuideItem {
    val key: String
    val tocLabel: String?

    data class OverviewBlock(
        val overview: ReadingOverview?,
        val tracks: List<TopicTrack>,
        val cutoffLabel: String,
    ) : GuideItem {
        override val key: String get() = "overview"
        override val tocLabel: String get() = "要点速览"
    }

    data class SectionBlock(val section: AnalysisSection) : GuideItem {
        override val key: String get() = "sec_${section.key}"
        override val tocLabel: String get() = section.title
    }

    data class PassagesBlock(val items: List<PassageNote>) : GuideItem {
        override val key: String get() = "passage_notes"
        override val tocLabel: String get() = "原文细读"
    }

    data class LimitationsBlock(val items: List<LimitationNote>) : GuideItem {
        override val key: String get() = "limitations"
        override val tocLabel: String get() = "局限与争议"
    }

    data class DialogueBlock(val turns: List<DialogueTurn>) : GuideItem {
        override val key: String get() = "dialogue"
        override val tocLabel: String get() = "焦点讨论"
    }

    data class QuestionsBlock(val items: List<StudyQuestion>) : GuideItem {
        override val key: String get() = "study_questions"
        override val tocLabel: String get() = "重点自测"
    }

    data class VerificationBlock(val summary: VerificationSummary) : GuideItem {
        override val key: String get() = "verification"
        override val tocLabel: String? get() = null
    }

    data class ChaptersHeader(val title: String, val count: Int) : GuideItem {
        override val key: String get() = "chapters_header"
        override val tocLabel: String get() = title
    }

    data class ChapterItem(val index: Int, val chapter: DecomposedChapter) : GuideItem {
        override val key: String get() = "ch_${index}_${chapter.chapterIndex}"
        override val tocLabel: String get() = chapter.title
    }
}

/**
 * 书卷风无套娃「导读」主视图：
 * 去除层层边框卡片堆叠，直接在羊皮暖纸背景上以衬线标题、充裕留白与细丝分割线展开内容。
 */
@Composable
fun ReadingGuideTab(
    decomposition: BookDecomposition,
    audioPlayer: DialogueAudioPlayer,
    loadingChapterStructure: String?,
    onOpenChapterStructure: (chapterIndex: Int, chapterTitle: String) -> Unit,
    onCitationTap: (ref: String, context: String) -> Unit,
    onSaveAnnotation: (selectedText: String, noteText: String, chapterHint: String) -> Unit,
    onJumpToChapter: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val colors = EBookTheme.colors
    val listState = rememberLazyListState()
    val tocState = rememberLazyListState()
    val scope = rememberCoroutineScope()

    var searchQuery by remember(decomposition.id) { mutableStateOf("") }
    var collapsedKeys by remember(decomposition.id) { mutableStateOf(emptySet<String>()) }
    var showTocSheet by remember { mutableStateOf(false) }

    val allItems = remember(decomposition) { buildGuideItems(decomposition) }
    val visibleItems = remember(allItems, searchQuery) {
        val q = searchQuery.trim()
        if (q.isEmpty()) {
            allItems
        } else {
            allItems.filter { item ->
                when (item) {
                    is GuideItem.OverviewBlock -> item.overview?.let {
                        it.thesis.contains(q, true) || it.context.contains(q, true) ||
                            it.outcome.contains(q, true) || it.takeaways.any { t -> t.contains(q, true) }
                    } == true
                    is GuideItem.SectionBlock ->
                        item.section.title.contains(q, true) || item.section.content.contains(q, true)
                    is GuideItem.PassagesBlock ->
                        item.items.any { it.quote.contains(q, true) || it.note.contains(q, true) }
                    is GuideItem.LimitationsBlock ->
                        item.items.any { it.topic.contains(q, true) || it.counterpoint.contains(q, true) }
                    is GuideItem.DialogueBlock ->
                        item.turns.any { it.text.contains(q, true) || it.topic.contains(q, true) }
                    is GuideItem.QuestionsBlock ->
                        item.items.any { it.question.contains(q, true) || it.answer.contains(q, true) }
                    is GuideItem.ChapterItem ->
                        item.chapter.title.contains(q, true) || item.chapter.summary.contains(q, true) ||
                            item.chapter.events.contains(q, true) || item.chapter.characters.contains(q, true)
                    else -> false
                }
            }
        }
    }

    fun toggleFold(k: String) {
        collapsedKeys = if (k in collapsedKeys) collapsedKeys - k else collapsedKeys + k
    }

    Column(modifier = modifier.fillMaxSize()) {
        AppTextField(
            value = searchQuery,
            onValueChange = { searchQuery = it },
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = EBookTheme.spacing.lg, vertical = 6.dp),
            placeholder = { Text("在导读、原文细读与章节记录中查找…", fontSize = 13.sp) },
            leadingIcon = { Icon(ArcaneIcons.SearchLens, null, Modifier.size(18.dp)) },
            singleLine = true,
        )

        Box(Modifier.weight(1f).fillMaxWidth()) {
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(
                    start = EBookTheme.spacing.lg,
                    end = EBookTheme.spacing.lg + 6.dp,
                    top = 8.dp,
                    bottom = 80.dp,
                ),
                verticalArrangement = Arrangement.spacedBy(20.dp),
            ) {
                itemsIndexed(visibleItems, key = { _, it -> it.key }) { idx, item ->
                    when (item) {
                        is GuideItem.OverviewBlock -> {
                            OverviewEditorialBlock(
                                overview = item.overview,
                                tracks = item.tracks,
                                chapters = decomposition.chapters,
                                cutoffLabel = item.cutoffLabel,
                                onCitationTap = onCitationTap,
                                onJumpToChapter = onJumpToChapter,
                            )
                        }

                        is GuideItem.SectionBlock -> {
                            val folded = item.key in collapsedKeys
                            Column(Modifier.fillMaxWidth()) {
                                if (idx > 0) {
                                    ArcaneDivider()
                                    Spacer(Modifier.height(14.dp))
                                }
                                EditorialSectionHeader(
                                    title = item.section.title,
                                    folded = folded,
                                    onToggleFold = { toggleFold(item.key) },
                                    onCopy = { copyText(context, item.section.title, item.section.content) },
                                )
                                if (!folded) {
                                    Spacer(Modifier.height(10.dp))
                                    EditorialMarkdownView(
                                        markdown = item.section.content,
                                        onCitationTap = onCitationTap,
                                    )
                                }
                            }
                        }

                        is GuideItem.PassagesBlock -> {
                            val folded = item.key in collapsedKeys
                            Column(Modifier.fillMaxWidth()) {
                                ArcaneDivider()
                                Spacer(Modifier.height(14.dp))
                                EditorialSectionHeader(
                                    title = "原文细读",
                                    folded = folded,
                                    onToggleFold = { toggleFold(item.key) },
                                )
                                if (!folded) {
                                    Spacer(Modifier.height(12.dp))
                                    PassageNotesEditorialList(
                                        notes = item.items,
                                        onCitationTap = onCitationTap,
                                        onSaveAnnotation = onSaveAnnotation,
                                        onJumpToChapter = onJumpToChapter,
                                    )
                                }
                            }
                        }

                        is GuideItem.LimitationsBlock -> {
                            val folded = item.key in collapsedKeys
                            Column(Modifier.fillMaxWidth()) {
                                ArcaneDivider()
                                Spacer(Modifier.height(14.dp))
                                EditorialSectionHeader(
                                    title = "局限与争议",
                                    folded = folded,
                                    onToggleFold = { toggleFold(item.key) },
                                )
                                if (!folded) {
                                    Spacer(Modifier.height(12.dp))
                                    LimitationsEditorialList(
                                        items = item.items,
                                        onCitationTap = onCitationTap,
                                        onJumpToChapter = onJumpToChapter,
                                    )
                                }
                            }
                        }

                        is GuideItem.DialogueBlock -> {
                            val folded = item.key in collapsedKeys
                            Column(Modifier.fillMaxWidth()) {
                                ArcaneDivider()
                                Spacer(Modifier.height(14.dp))
                                EditorialSectionHeader(
                                    title = "焦点讨论",
                                    folded = folded,
                                    onToggleFold = { toggleFold(item.key) },
                                )
                                if (!folded) {
                                    Spacer(Modifier.height(10.dp))
                                    DialogueEditorialBlock(
                                        turns = item.turns,
                                        audioPlayer = audioPlayer,
                                        onCitationTap = onCitationTap,
                                        onJumpToChapter = onJumpToChapter,
                                    )
                                }
                            }
                        }

                        is GuideItem.QuestionsBlock -> {
                            val folded = item.key in collapsedKeys
                            Column(Modifier.fillMaxWidth()) {
                                ArcaneDivider()
                                Spacer(Modifier.height(14.dp))
                                EditorialSectionHeader(
                                    title = "重点自测",
                                    folded = folded,
                                    onToggleFold = { toggleFold(item.key) },
                                )
                                if (!folded) {
                                    Spacer(Modifier.height(10.dp))
                                    StudyQuestionsEditorialList(
                                        questions = item.items,
                                        onCitationTap = onCitationTap,
                                        onSaveAnnotation = onSaveAnnotation,
                                        onJumpToChapter = onJumpToChapter,
                                    )
                                }
                            }
                        }

                        is GuideItem.VerificationBlock -> {
                            VerificationFootnote(item.summary)
                        }

                        is GuideItem.ChaptersHeader -> {
                            Column(Modifier.fillMaxWidth()) {
                                ArcaneDivider()
                                Spacer(Modifier.height(14.dp))
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.Bottom,
                                ) {
                                    Text(
                                        text = item.title,
                                        style = EBookTheme.typography.sectionTitle,
                                        color = colors.textPrimary,
                                    )
                                    Text(
                                        text = "${item.count} 节",
                                        style = EBookTheme.typography.numericCaption,
                                        color = colors.textTertiary,
                                    )
                                }
                            }
                        }

                        is GuideItem.ChapterItem -> {
                            val chIdx = if (item.chapter.chapterIndex >= 0) item.chapter.chapterIndex else item.index
                            ChapterEditorialItem(
                                chapter = item.chapter,
                                hasCachedTree = chIdx in decomposition.extra.chapterStructures,
                                isLoadingTree = loadingChapterStructure == item.chapter.title,
                                onOpenStructure = { onOpenChapterStructure(chIdx, item.chapter.title) },
                                onCitationTap = onCitationTap,
                                onJumpToChapter = onJumpToChapter,
                            )
                        }
                    }
                }
            }

            IsolatedScrollbar(
                listState = listState,
                onScrollFraction = { f -> scope.launch { scrollLazyListToFraction(listState, f) } },
                modifier = Modifier.align(Alignment.CenterEnd).fillMaxHeight().padding(vertical = 8.dp),
            )

            Box(Modifier.align(Alignment.BottomEnd).padding(16.dp)) {
                FloatingActionButton(
                    onClick = { showTocSheet = true },
                    containerColor = colors.surfacePrimary.copy(alpha = 0.95f),
                    contentColor = colors.accent,
                    elevation = FloatingActionButtonDefaults.elevation(0.dp, 0.dp, 0.dp, 0.dp),
                    modifier = Modifier.border(0.6.dp, colors.divider, RoundedCornerShape(EBookTheme.radius.floating)),
                ) {
                    Icon(ArcaneIcons.TableOfContents, "目录定位", Modifier.size(21.dp))
                }
            }
        }
    }

    if (showTocSheet) {
        AppBottomSheet(
            title = "导读与章节目录",
            archiveCode = "CONTENTS",
            lockGestures = true,
            onDismissRequest = { showTocSheet = false },
        ) {
            Box(Modifier.fillMaxWidth().height(400.dp)) {
                LazyColumn(state = tocState, modifier = Modifier.fillMaxSize()) {
                    itemsIndexed(visibleItems, key = { _, r -> "toc_${r.key}" }) { index, row ->
                        val label = row.tocLabel ?: return@itemsIndexed
                        val isChapter = row is GuideItem.ChapterItem
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    scope.launch { listState.scrollToItem(index) }
                                    showTocSheet = false
                                }
                                .padding(vertical = 8.dp, horizontal = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = if (isChapter) "  $label" else label,
                                fontSize = if (isChapter) 13.5.sp else 14.5.sp,
                                fontFamily = if (isChapter) EBookTheme.typography.uiFontFamily else EBookTheme.typography.bookTitleFamily,
                                fontWeight = if (isChapter) FontWeight.Normal else FontWeight.SemiBold,
                                color = if (isChapter) colors.textSecondary else colors.textPrimary,
                            )
                        }
                    }
                }
                IsolatedScrollbar(
                    listState = tocState,
                    onScrollFraction = { f -> scope.launch { scrollLazyListToFraction(tocState, f) } },
                    modifier = Modifier.align(Alignment.CenterEnd).fillMaxHeight(),
                )
            }
        }
    }
}

@Composable
internal fun IsolatedScrollbar(
    listState: LazyListState,
    onScrollFraction: (Float) -> Unit,
    modifier: Modifier = Modifier,
) {
    val fraction = computeLazyListScrollFraction(listState)
    val canScroll = listState.canScrollForward || listState.canScrollBackward
    VerticalScrollbar(
        fraction = fraction,
        onScrollFraction = onScrollFraction,
        modifier = modifier,
        canScroll = canScroll,
    )
}

@Composable
private fun EditorialSectionHeader(
    title: String,
    folded: Boolean,
    onToggleFold: () -> Unit,
    onCopy: (() -> Unit)? = null,
) {
    val colors = EBookTheme.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onToggleFold),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = title,
            style = EBookTheme.typography.sectionTitle,
            color = colors.textPrimary,
            modifier = Modifier.weight(1f),
        )
        if (onCopy != null) {
            IconButton(onClick = onCopy, modifier = Modifier.size(28.dp)) {
                Icon(Icons.Default.ContentCopy, "复制", tint = colors.textTertiary, modifier = Modifier.size(14.5.dp))
            }
        }
        Icon(
            imageVector = if (folded) Icons.AutoMirrored.Filled.KeyboardArrowRight else Icons.Default.KeyboardArrowDown,
            contentDescription = if (folded) "展开" else "收起",
            tint = colors.textTertiary,
            modifier = Modifier.size(19.dp),
        )
    }
}

@Composable
private fun OverviewEditorialBlock(
    overview: ReadingOverview?,
    tracks: List<TopicTrack>,
    chapters: List<DecomposedChapter>,
    cutoffLabel: String,
    onCitationTap: (String, String) -> Unit,
    onJumpToChapter: (String) -> Unit,
) {
    val colors = EBookTheme.colors
    val effectiveTracks = remember(tracks, chapters) {
        tracks.ifEmpty { EntityGraphEngine.buildTopicTracks(chapters, maxTopics = 4) }
    }

    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (cutoffLabel.isNotBlank()) {
            Text(
                text = "分析范围：截至已读进度 $cutoffLabel（未读部分已排除）",
                fontSize = 12.sp,
                color = colors.accent,
                fontWeight = FontWeight.Medium,
            )
        }

        if (overview != null) {
            Text(
                text = "要点速览",
                style = EBookTheme.typography.sectionTitle,
                color = colors.textPrimary,
            )
            if (overview.thesis.isNotBlank()) {
                EditorialMarkdownView(
                    markdown = overview.thesis,
                    fontSize = 15.5.sp,
                    lineHeight = 24.5.sp,
                    onCitationTap = onCitationTap,
                )
            }

            val metaItems = buildList {
                if (overview.context.isNotBlank()) add("背景与定位" to overview.context)
                if (overview.outcome.isNotBlank()) add("结局与结论" to overview.outcome)
            }
            if (metaItems.isNotEmpty()) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(EBookTheme.radius.card))
                        .background(colors.surfacePrimary)
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    metaItems.forEach { (label, body) ->
                        Column {
                            Text(label, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold, color = colors.accent)
                            Spacer(Modifier.height(2.dp))
                            EditorialMarkdownView(
                                markdown = body,
                                fontSize = 13.8.sp,
                                lineHeight = 21.sp,
                                onCitationTap = onCitationTap,
                            )
                        }
                    }
                }
            }

            if (overview.takeaways.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    overview.takeaways.forEachIndexed { idx, line ->
                        Row(verticalAlignment = Alignment.Top) {
                            Text(
                                text = "${idx + 1}.",
                                style = EBookTheme.typography.numericCaption.copy(fontSize = 13.5.sp),
                                color = colors.accent,
                                modifier = Modifier.width(22.dp).padding(top = 2.dp),
                            )
                            EditorialMarkdownView(
                                markdown = line,
                                fontSize = 14.sp,
                                lineHeight = 22.sp,
                                onCitationTap = onCitationTap,
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                }
            }
        }

        if (chapters.size >= 3) {
            ChapterThreadsBar(
                tracks = effectiveTracks,
                chapters = chapters,
                onJumpToChapter = onJumpToChapter,
            )
        }
    }
}

@Composable
private fun ChapterThreadsBar(
    tracks: List<TopicTrack>,
    chapters: List<DecomposedChapter>,
    onJumpToChapter: (String) -> Unit,
) {
    val colors = EBookTheme.colors
    var selectedInfo by remember { mutableStateOf<Pair<String, String>?>(null) }
    val latestChapters by rememberUpdatedState(chapters)
    val palette = AnalysisThemePalette.branchColors()

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 4.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("线索与章节密度分布", fontSize = 12.sp, fontWeight = FontWeight.Medium, color = colors.textSecondary)
            Text("点选色块查看章节", fontSize = 11.sp, color = colors.textTertiary)
        }

        SingleDistributionRow(
            label = "全书节奏",
            barColor = colors.accent,
            chapterCount = chapters.size,
            valueAt = { pos -> chapters.getOrNull(pos)?.weight?.coerceIn(1, 5) ?: 2 },
            onSelectChapter = { pos ->
                val ch = latestChapters.getOrNull(pos) ?: return@SingleDistributionRow
                selectedInfo = ch.title to EditorialMarkdownParser.stripMarkup(ch.events.ifBlank { ch.summary }).take(52)
            },
        )

        tracks.take(4).forEachIndexed { idx, track ->
            SingleDistributionRow(
                label = EditorialMarkdownParser.stripMarkup(track.name).take(6),
                barColor = palette[idx % palette.size],
                chapterCount = chapters.size,
                valueAt = { pos ->
                    val ch = chapters.getOrNull(pos)
                    val key = if (ch != null && ch.chapterIndex >= 0) ch.chapterIndex else pos
                    track.chapterWeights[key]
                        ?: (if (ch?.topics?.any { it.contains(track.name) || track.name.contains(it) } == true) ch.weight else 0)
                },
                onSelectChapter = { pos ->
                    val ch = latestChapters.getOrNull(pos) ?: return@SingleDistributionRow
                    selectedInfo = ch.title to "「${track.name}」· ${EditorialMarkdownParser.stripMarkup(ch.summary).take(46)}"
                },
            )
        }

        selectedInfo?.let { (chTitle, note) ->
            val cleanJump = chTitle.replace(Regex("""（#\d+）$"""), "")
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "《$cleanJump》：$note",
                    fontSize = 12.sp,
                    lineHeight = 18.sp,
                    color = colors.textSecondary,
                    modifier = Modifier.weight(1f),
                )
                if (cleanJump.isNotBlank() && cleanJump != "全文") {
                    Text(
                        text = "阅读本章",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        color = colors.accent,
                        modifier = Modifier
                            .clickable { onJumpToChapter(cleanJump) }
                            .padding(start = 10.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun SingleDistributionRow(
    label: String,
    barColor: Color,
    chapterCount: Int,
    valueAt: (Int) -> Int,
    onSelectChapter: (Int) -> Unit,
) {
    val colors = EBookTheme.colors
    val buckets = chapterCount.coerceIn(1, 40)
    val values = remember(chapterCount, label) {
        IntArray(buckets) { b ->
            val s = (b * chapterCount) / buckets
            val e = (((b + 1) * chapterCount) / buckets).coerceAtLeast(s + 1)
            var peak = 0
            for (c in s until e.coerceAtMost(chapterCount)) peak = maxOf(peak, valueAt(c))
            peak
        }
    }
    val emptyTint = colors.divider.copy(alpha = 0.45f)
    val latestSelect by rememberUpdatedState(onSelectChapter)

    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(
            text = label,
            fontSize = 11.sp,
            color = colors.textSecondary,
            modifier = Modifier.width(56.dp),
        )
        Canvas(
            modifier = Modifier
                .weight(1f)
                .height(11.dp)
                .pointerInput(buckets, chapterCount) {
                    detectTapGestures { tap ->
                        if (size.width <= 0) return@detectTapGestures
                        val b = ((tap.x / size.width) * buckets).toInt().coerceIn(0, buckets - 1)
                        latestSelect(((b * chapterCount) / buckets).coerceIn(0, (chapterCount - 1).coerceAtLeast(0)))
                    }
                },
        ) {
            val gap = 1.8f
            val w = ((size.width - gap * (buckets - 1)) / buckets).coerceAtLeast(1.5f)
            for (b in 0 until buckets) {
                val lv = values[b].coerceIn(0, 5)
                val c = if (lv <= 0) emptyTint else barColor.copy(alpha = (0.20f + lv * 0.16f).coerceIn(0.22f, 1f))
                drawRoundRect(
                    color = c,
                    topLeft = Offset(b * (w + gap), 0f),
                    size = Size(w, size.height),
                    cornerRadius = CornerRadius(2f, 2f),
                )
            }
        }
    }
}

@Composable
private fun PassageNotesEditorialList(
    notes: List<PassageNote>,
    onCitationTap: (String, String) -> Unit,
    onSaveAnnotation: (String, String, String) -> Unit,
    onJumpToChapter: (String) -> Unit,
) {
    val colors = EBookTheme.colors
    Column(verticalArrangement = Arrangement.spacedBy(18.dp)) {
        notes.forEach { item ->
            val cleanChapter = item.chapterTitle.replace(Regex("""（#\d+）$"""), "").trim()
            Column(Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Min),
                ) {
                    Box(
                        modifier = Modifier
                            .width(2.5.dp)
                            .fillMaxHeight()
                            .background(colors.accent),
                    )
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        SelectionContainer {
                            Text(
                                text = "「${EditorialMarkdownParser.stripMarkup(item.quote)}」",
                                fontFamily = EBookTheme.typography.bookTitleFamily,
                                fontSize = 14.8.sp,
                                lineHeight = 23.sp,
                                color = colors.textPrimary,
                            )
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = buildString {
                                    if (cleanChapter.isNotBlank()) append(cleanChapter)
                                    if (item.context.isNotBlank()) {
                                        if (isNotEmpty()) append(" · ")
                                        append(EditorialMarkdownParser.stripMarkup(item.context))
                                    }
                                },
                                fontSize = 12.sp,
                                color = colors.textTertiary,
                                modifier = Modifier.weight(1f),
                            )
                            Text(
                                text = "记入批注",
                                fontSize = 11.8.sp,
                                color = colors.accent,
                                modifier = Modifier
                                    .clickable {
                                        onSaveAnnotation(
                                            item.quote,
                                            EditorialMarkdownParser.stripMarkup(item.note),
                                            cleanChapter,
                                        )
                                    }
                                    .padding(horizontal = 6.dp, vertical = 2.dp),
                            )
                            if (cleanChapter.isNotBlank() && cleanChapter != "全文") {
                                Text(
                                    text = "原文",
                                    fontSize = 11.8.sp,
                                    color = colors.accent,
                                    modifier = Modifier
                                        .clickable { onJumpToChapter(cleanChapter) }
                                        .padding(start = 6.dp, top = 2.dp, bottom = 2.dp),
                                )
                            }
                        }
                    }
                }
                if (item.note.isNotBlank()) {
                    Spacer(Modifier.height(8.dp))
                    EditorialMarkdownView(
                        markdown = item.note,
                        fontSize = 14.2.sp,
                        lineHeight = 22.5.sp,
                        onCitationTap = onCitationTap,
                        modifier = Modifier.padding(start = 14.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun LimitationsEditorialList(
    items: List<LimitationNote>,
    onCitationTap: (String, String) -> Unit,
    onJumpToChapter: (String) -> Unit,
) {
    val colors = EBookTheme.colors
    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        items.forEachIndexed { idx, item ->
            val cleanCh = item.chapterTitle.replace(Regex("""（#\d+）$"""), "").trim()
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = "${idx + 1}. ${EditorialMarkdownParser.stripMarkup(item.topic)}",
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = colors.textPrimary,
                        modifier = Modifier.weight(1f),
                    )
                    if (cleanCh.isNotBlank() && cleanCh != "全文") {
                        Text(
                            text = cleanCh.take(12),
                            fontSize = 11.5.sp,
                            color = colors.accent,
                            modifier = Modifier.clickable { onJumpToChapter(cleanCh) },
                        )
                    }
                }
                if (item.claim.isNotBlank()) {
                    Text(
                        text = "书中设定或主张：${EditorialMarkdownParser.stripMarkup(item.claim)}",
                        fontSize = 13.sp,
                        lineHeight = 19.5.sp,
                        color = colors.textSecondary,
                    )
                }
                EditorialMarkdownView(
                    markdown = item.counterpoint,
                    fontSize = 14.2.sp,
                    lineHeight = 22.5.sp,
                    onCitationTap = onCitationTap,
                )
                if (item.boundary.isNotBlank()) {
                    Text(
                        text = "适用边界：${EditorialMarkdownParser.stripMarkup(item.boundary)}",
                        fontSize = 12.8.sp,
                        lineHeight = 19.sp,
                        color = colors.accent,
                    )
                }
            }
        }
    }
}

@Composable
private fun DialogueEditorialBlock(
    turns: List<DialogueTurn>,
    audioPlayer: DialogueAudioPlayer,
    onCitationTap: (String, String) -> Unit,
    onJumpToChapter: (String) -> Unit,
) {
    val colors = EBookTheme.colors
    val activeIdx by audioPlayer.activeIndex.collectAsState()
    val preparing by audioPlayer.preparing.collectAsState()
    val playing = activeIdx >= 0

    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = if (playing) "正在朗读第 ${activeIdx + 1} / ${turns.size} 段（点选任意段落可跳转朗读）"
                else "共 ${turns.size} 段围绕重点议题的梳理与追问",
                fontSize = 12.2.sp,
                color = colors.textSecondary,
                modifier = Modifier.weight(1f),
            )
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(EBookTheme.radius.pill))
                    .background(if (playing) colors.danger.copy(alpha = 0.14f) else colors.surfaceElevated)
                    .clickable { audioPlayer.toggle(turns, 0) }
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (preparing) {
                    CircularProgressIndicator(Modifier.size(13.dp), strokeWidth = 1.6.dp, color = colors.accent)
                } else {
                    Icon(
                        imageVector = if (playing) ArcaneIcons.StopSquare else ArcaneIcons.ResonanceWave,
                        contentDescription = null,
                        tint = if (playing) colors.danger else colors.accent,
                        modifier = Modifier.size(15.dp),
                    )
                }
                Spacer(Modifier.width(5.dp))
                Text(
                    text = if (playing) "停止" else "朗读",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                    color = if (playing) colors.danger else colors.textPrimary,
                )
            }
        }

        turns.forEachIndexed { idx, turn ->
            val isB = turn.role == "b"
            val isCurrent = idx == activeIdx
            val cleanCh = turn.chapterTitle.replace(Regex("""（#\d+）$"""), "").trim()

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(EBookTheme.radius.card))
                    .background(
                        when {
                            isCurrent -> colors.accentContainer.copy(alpha = 0.45f)
                            isB -> colors.surfaceElevated.copy(alpha = 0.42f)
                            else -> colors.surfacePrimary.copy(alpha = 0.85f)
                        }
                    )
                    .clickable { audioPlayer.playTurn(turns, idx) }
                    .padding(horizontal = 14.dp, vertical = 11.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = turn.speaker,
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = if (isB) colors.accent else colors.textPrimary,
                    )
                    if (turn.topic.isNotBlank()) {
                        Text(
                            text = " · ${EditorialMarkdownParser.stripMarkup(turn.topic)}",
                            fontSize = 12.sp,
                            color = colors.textTertiary,
                        )
                    }
                    Spacer(Modifier.weight(1f))
                    if (cleanCh.isNotBlank() && cleanCh != "全文") {
                        Text(
                            text = cleanCh.take(10),
                            fontSize = 11.2.sp,
                            color = colors.accent,
                            modifier = Modifier.clickable { onJumpToChapter(cleanCh) },
                        )
                    }
                }
                EditorialMarkdownView(
                    markdown = turn.text,
                    fontSize = 14.sp,
                    lineHeight = 22.sp,
                    onCitationTap = onCitationTap,
                )
            }
        }
    }
}

@Composable
private fun StudyQuestionsEditorialList(
    questions: List<StudyQuestion>,
    onCitationTap: (String, String) -> Unit,
    onSaveAnnotation: (String, String, String) -> Unit,
    onJumpToChapter: (String) -> Unit,
) {
    val colors = EBookTheme.colors
    var revealed by remember(questions) { mutableStateOf(emptySet<Int>()) }

    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        questions.forEachIndexed { idx, q ->
            val open = idx in revealed
            val cleanCh = q.chapterTitle.replace(Regex("""（#\d+）$"""), "").trim()
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .animateContentSize()
                    .clip(RoundedCornerShape(EBookTheme.radius.card))
                    .background(colors.surfacePrimary)
                    .clickable { revealed = if (open) revealed - idx else revealed + idx }
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Row(verticalAlignment = Alignment.Top) {
                    Text(
                        text = "问 ${idx + 1}",
                        style = EBookTheme.typography.numericCaption.copy(fontSize = 12.sp),
                        color = colors.accent,
                        modifier = Modifier.padding(top = 3.dp).width(34.dp),
                    )
                    Column(Modifier.weight(1f)) {
                        Text(
                            text = EditorialMarkdownParser.stripMarkup(q.question),
                            fontSize = 14.5.sp,
                            lineHeight = 21.5.sp,
                            fontWeight = FontWeight.Medium,
                            color = colors.textPrimary,
                        )
                        if (!open && q.hint.isNotBlank()) {
                            Spacer(Modifier.height(3.dp))
                            Text(
                                text = "提示：${EditorialMarkdownParser.stripMarkup(q.hint)}",
                                fontSize = 12.sp,
                                color = colors.textTertiary,
                            )
                        }
                    }
                    Text(
                        text = if (open) "收起" else "查看解答",
                        fontSize = 12.sp,
                        color = colors.accent,
                        modifier = Modifier.padding(start = 8.dp, top = 2.dp),
                    )
                }

                if (open) {
                    HorizontalDivider(thickness = 0.5.dp, color = colors.divider)
                    EditorialMarkdownView(
                        markdown = q.answer,
                        fontSize = 13.8.sp,
                        lineHeight = 21.5.sp,
                        onCitationTap = onCitationTap,
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "记入批注",
                            fontSize = 12.sp,
                            color = colors.accent,
                            modifier = Modifier
                                .clickable {
                                    onSaveAnnotation(
                                        EditorialMarkdownParser.stripMarkup(q.question),
                                        EditorialMarkdownParser.stripMarkup(q.answer),
                                        cleanCh,
                                    )
                                }
                                .padding(horizontal = 8.dp, vertical = 2.dp),
                        )
                        if (cleanCh.isNotBlank() && cleanCh != "全文") {
                            Text(
                                text = "前往 $cleanCh",
                                fontSize = 12.sp,
                                color = colors.accent,
                                modifier = Modifier
                                    .clickable { onJumpToChapter(cleanCh) }
                                    .padding(start = 8.dp, top = 2.dp, bottom = 2.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun VerificationFootnote(v: VerificationSummary) {
    val colors = EBookTheme.colors
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Text(
            text = buildString {
                append("原文核对：涵盖 ${v.coveredChapters}/${v.totalChapters} 节")
                if (v.entityEntryCount > 0) append(" · 索引 ${v.entityEntryCount} 条")
                if (v.totalQuotes > 0) append(" · 已核实原句 ${v.verifiedQuotes}/${v.totalQuotes}")
            },
            style = EBookTheme.typography.numericCaption.copy(fontSize = 11.8.sp),
            color = colors.textTertiary,
        )
        v.notes.forEach { n ->
            Text("· $n", fontSize = 11.5.sp, lineHeight = 17.sp, color = colors.textTertiary)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ChapterEditorialItem(
    chapter: DecomposedChapter,
    hasCachedTree: Boolean,
    isLoadingTree: Boolean,
    onOpenStructure: () -> Unit,
    onCitationTap: (String, String) -> Unit,
    onJumpToChapter: (String) -> Unit,
) {
    val colors = EBookTheme.colors
    val cleanTitle = remember(chapter.title) { chapter.title.replace(Regex("""（#\d+）$"""), "") }
    val jumpable = cleanTitle.isNotBlank() && cleanTitle != "全文" && !cleanTitle.startsWith("正文（第 ")

    Column(Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = EditorialMarkdownParser.stripMarkup(chapter.title),
                fontFamily = EBookTheme.typography.bookTitleFamily,
                fontWeight = FontWeight.SemiBold,
                fontSize = 15.sp,
                color = colors.textPrimary,
                modifier = Modifier.weight(1f),
            )
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(EBookTheme.radius.pill))
                    .background(if (hasCachedTree) colors.accentContainer.copy(alpha = 0.55f) else colors.surfaceElevated.copy(alpha = 0.6f))
                    .clickable(enabled = !isLoadingTree, onClick = onOpenStructure)
                    .padding(horizontal = 9.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (isLoadingTree) {
                    CircularProgressIndicator(Modifier.size(11.dp), strokeWidth = 1.5.dp, color = colors.accent)
                } else {
                    Icon(Icons.Default.AccountTree, null, tint = colors.accent, modifier = Modifier.size(12.5.dp))
                }
                Spacer(Modifier.width(4.dp))
                Text(
                    text = "本章结构",
                    fontSize = 11.sp,
                    color = colors.accent,
                    fontWeight = FontWeight.Medium,
                )
            }
            if (jumpable) {
                IconButton(onClick = { onJumpToChapter(cleanTitle) }, modifier = Modifier.size(30.dp)) {
                    Icon(Icons.AutoMirrored.Filled.MenuBook, "阅读本章", tint = colors.accent, modifier = Modifier.size(15.5.dp))
                }
            }
        }

        if (chapter.topics.isNotEmpty()) {
            Spacer(Modifier.height(4.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                chapter.topics.take(4).forEach { topic ->
                    Text(
                        text = "#${EditorialMarkdownParser.stripMarkup(topic)}",
                        fontSize = 11.sp,
                        color = colors.textTertiary,
                    )
                }
            }
        }

        Spacer(Modifier.height(5.dp))
        EditorialMarkdownView(
            markdown = chapter.summary,
            fontSize = 14.sp,
            lineHeight = 22.sp,
            onCitationTap = onCitationTap,
        )
        if (chapter.events.isNotBlank()) {
            Spacer(Modifier.height(4.dp))
            Text(
                text = "要点：${EditorialMarkdownParser.stripMarkup(chapter.events)}",
                fontSize = 12.6.sp,
                lineHeight = 19.sp,
                color = colors.textSecondary,
            )
        }
        if (chapter.characters.isNotBlank()) {
            Spacer(Modifier.height(2.dp))
            Text(
                text = "涉及：${EditorialMarkdownParser.stripMarkup(chapter.characters)}",
                fontSize = 12.6.sp,
                lineHeight = 19.sp,
                color = colors.textTertiary,
            )
        }
        Spacer(Modifier.height(14.dp))
        HorizontalDivider(thickness = 0.5.dp, color = colors.divider)
    }
}

private fun buildGuideItems(d: BookDecomposition): List<GuideItem> {
    val out = ArrayList<GuideItem>(d.chapters.size + 14)
    val ex = d.extra
    if (ex.overview != null || ex.topicTracks.isNotEmpty() || d.chapters.size >= 3 || ex.cutoffLabel.isNotBlank()) {
        out.add(GuideItem.OverviewBlock(ex.overview, ex.topicTracks, ex.cutoffLabel))
    }

    val sections = AnalysisExporter.resolveReadingSections(d)
    sections.forEach { sec -> out.add(GuideItem.SectionBlock(sec)) }

    if (ex.passageNotes.isNotEmpty()) out.add(GuideItem.PassagesBlock(ex.passageNotes))
    if (ex.limitations.isNotEmpty()) out.add(GuideItem.LimitationsBlock(ex.limitations))
    if (ex.dialogue.isNotEmpty()) out.add(GuideItem.DialogueBlock(ex.dialogue))
    if (ex.questions.isNotEmpty()) out.add(GuideItem.QuestionsBlock(ex.questions))
    d.verification?.let { out.add(GuideItem.VerificationBlock(it)) }

    if (d.chapters.isNotEmpty()) {
        val headerTitle = if (d.tier == "compact") "节选原文记录" else "逐章记录"
        out.add(GuideItem.ChaptersHeader(headerTitle, d.chapters.size))
        d.chapters.forEachIndexed { idx, ch -> out.add(GuideItem.ChapterItem(idx, ch)) }
    }
    return out
}

private fun copyText(context: Context, title: String, content: String) {
    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
    cm.setPrimaryClip(ClipData.newPlainText(title, "# $title\n\n$content"))
    Toast.makeText(context, "已复制「$title」", Toast.LENGTH_SHORT).show()
}
