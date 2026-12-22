package com.ebookreader.ui.reader

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ebookreader.ui.common.ArcaneDivider
import com.ebookreader.ui.common.ArcaneIcons
import com.ebookreader.ui.common.VerticalScrollbar
import com.ebookreader.ui.common.computeScrollFraction
import com.ebookreader.ui.common.fractionToScrollPosition
import com.ebookreader.ui.theme.EBookTheme

/**
 * 阅读器顶部微磨砂羊皮纸浮层栏：统一 52.dp 紧凑高度、1.5f 细线几何图标与等宽页码副标题。
 */
@Composable
internal fun ReaderTopOverlayBar(
    bookTitle: String,
    pageLabel: String,
    aiEnabled: Boolean,
    onBack: () -> Unit,
    onChatClick: () -> Unit,
    onOpenToc: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(EBookTheme.colors.surfacePrimary.copy(alpha = 0.94f)),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(52.dp)
                .padding(horizontal = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onBack) {
                Icon(
                    ArcaneIcons.ArrowBack,
                    contentDescription = "返回",
                    modifier = Modifier.size(20.dp),
                    tint = EBookTheme.colors.textPrimary,
                )
            }
            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(horizontal = 4.dp),
            ) {
                Text(
                    text = bookTitle,
                    fontFamily = EBookTheme.typography.bookTitleFamily,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = EBookTheme.colors.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (pageLabel.isNotEmpty()) {
                    Text(
                        text = pageLabel,
                        style = EBookTheme.typography.numericCaption,
                        color = EBookTheme.colors.textSecondary,
                        maxLines = 1,
                    )
                }
            }
            if (aiEnabled) {
                IconButton(onClick = onChatClick) {
                    Icon(
                        ArcaneIcons.DialogueScroll,
                        contentDescription = "AI 对话",
                        modifier = Modifier.size(20.dp),
                        tint = EBookTheme.colors.textPrimary,
                    )
                }
            }
            IconButton(onClick = onOpenToc) {
                Icon(
                    ArcaneIcons.TableOfContents,
                    contentDescription = "目录",
                    modifier = Modifier.size(20.dp),
                    tint = EBookTheme.colors.textPrimary,
                )
            }
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(0.6.dp)
                .background(EBookTheme.colors.divider),
        )
    }
}

/**
 * 阅读器底部微磨砂纸感悬浮控制台：整合阅读进度滑轨与 1.5f 细线几何操作栏。
 */
@Composable
internal fun ReaderBottomOverlayBar(
    currentPageIndex: Int,
    totalPages: Int,
    sliderPosition: Float,
    ttsEnabled: Boolean,
    ttsActive: Boolean,
    onSliderChange: (Float) -> Unit,
    onSliderFinished: () -> Unit,
    onShowBookmarks: () -> Unit,
    onShowAnnotations: () -> Unit,
    onPrevChapter: () -> Unit,
    onShowSearch: () -> Unit,
    onNextChapter: () -> Unit,
    onShowSettings: () -> Unit,
    onToggleTts: () -> Unit,
) {
    val haptic = LocalHapticFeedback.current
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 8.dp),
        shape = RoundedCornerShape(EBookTheme.radius.sheet),
        color = EBookTheme.colors.surfacePrimary.copy(alpha = 0.95f),
        border = BorderStroke(0.75.dp, EBookTheme.colors.divider),
        shadowElevation = 4.dp,
    ) {
        Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)) {
            if (totalPages > 1) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "${currentPageIndex + 1}",
                        style = EBookTheme.typography.numericCaption,
                        color = EBookTheme.colors.textSecondary,
                    )
                    Slider(
                        value = sliderPosition,
                        onValueChange = onSliderChange,
                        onValueChangeFinished = {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onSliderFinished()
                        },
                        colors = SliderDefaults.colors(
                            thumbColor = EBookTheme.colors.accent,
                            activeTrackColor = EBookTheme.colors.accent,
                            inactiveTrackColor = EBookTheme.colors.surfaceElevated,
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .height(34.dp)
                            .padding(horizontal = 8.dp),
                    )
                    Text(
                        text = "$totalPages",
                        style = EBookTheme.typography.numericCaption,
                        color = EBookTheme.colors.textSecondary,
                    )
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = onShowBookmarks) {
                    Icon(ArcaneIcons.BookmarkCatalogue, "书签", Modifier.size(20.dp), tint = EBookTheme.colors.textPrimary)
                }
                IconButton(onClick = onShowAnnotations) {
                    Icon(ArcaneIcons.QuillNib, "批注", Modifier.size(19.dp), tint = EBookTheme.colors.textPrimary)
                }
                IconButton(onClick = {
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onPrevChapter()
                }) {
                    Icon(ArcaneIcons.ChevronLeft, "上一章", Modifier.size(21.dp), tint = EBookTheme.colors.textPrimary)
                }
                IconButton(onClick = onShowSearch) {
                    Icon(ArcaneIcons.SearchLens, "搜索", Modifier.size(20.dp), tint = EBookTheme.colors.textPrimary)
                }
                IconButton(onClick = {
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onNextChapter()
                }) {
                    Icon(ArcaneIcons.ChevronRight, "下一章", Modifier.size(21.dp), tint = EBookTheme.colors.textPrimary)
                }
                IconButton(onClick = onShowSettings) {
                    Icon(ArcaneIcons.TypographyAa, "阅读设置", Modifier.size(20.dp), tint = EBookTheme.colors.textPrimary)
                }
                if (ttsEnabled) {
                    IconButton(onClick = onToggleTts) {
                        Icon(
                            ArcaneIcons.ResonanceWave,
                            contentDescription = "听书",
                            modifier = Modifier.size(20.dp),
                            tint = if (ttsActive) EBookTheme.colors.accent else EBookTheme.colors.textPrimary,
                        )
                    }
                }
            }
        }
    }
}

/**
 * TTS 悬浮朗读胶囊与展开面板（微磨砂纸感材质 + 古铜细描边 + 1.5f 几何播放图标）。
 */
@Composable
internal fun ReaderTtsFloatingOverlay(
    state: TtsPlaybackState,
    minimized: Boolean,
    synthesisProgress: String,
    onExpand: () -> Unit,
    onMinimize: () -> Unit,
    onPlayPause: () -> Unit,
    onStop: () -> Unit,
    onNext: () -> Unit,
    onPrev: () -> Unit,
    onDrag: (Float, Float) -> Unit,
) {
    val isPlaying = state is TtsPlaybackState.Playing
    val pulseTransition = rememberInfiniteTransition(label = "tts_pulse")
    val pulseAlpha by pulseTransition.animateFloat(
        initialValue = if (isPlaying) 0.58f else 1f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(900, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "tts_pulse_alpha",
    )
    val pulseScale by pulseTransition.animateFloat(
        initialValue = if (isPlaying) 0.94f else 1f,
        targetValue = if (isPlaying) 1.07f else 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(900, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "tts_pulse_scale",
    )

    AnimatedContent(
        targetState = minimized,
        transitionSpec = {
            (fadeIn(tween(180)) + scaleIn(initialScale = 0.92f, animationSpec = tween(200)))
                .togetherWith(fadeOut(tween(140)) + scaleOut(targetScale = 0.92f, animationSpec = tween(160)))
        },
        label = "tts_morph",
    ) { isMini ->
    if (isMini) {
        Surface(
            modifier = Modifier
                .clip(RoundedCornerShape(EBookTheme.radius.pill))
                .clickable(onClick = onExpand)
                .pointerInput(Unit) {
                    detectDragGestures { change, dragAmount ->
                        change.consume()
                        onDrag(dragAmount.x, dragAmount.y)
                    }
                },
            shape = RoundedCornerShape(EBookTheme.radius.pill),
            color = EBookTheme.colors.surfacePrimary.copy(alpha = 0.95f),
            border = BorderStroke(1.dp, EBookTheme.colors.accent.copy(alpha = 0.55f)),
            shadowElevation = 4.dp,
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    imageVector = ArcaneIcons.ResonanceWave,
                    contentDescription = "播放/暂停",
                    modifier = Modifier
                        .size(16.dp)
                        .graphicsLayer {
                            alpha = pulseAlpha
                            scaleX = pulseScale
                            scaleY = pulseScale
                        },
                    tint = EBookTheme.colors.accent,
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    text = if (isPlaying) "朗读中" else "已暂停",
                    style = EBookTheme.typography.caption.copy(fontWeight = FontWeight.SemiBold),
                    color = EBookTheme.colors.textPrimary,
                )
            }
        }
    } else {
        Card(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp)
                .pointerInput(Unit) {
                    detectDragGestures { change, dragAmount ->
                        change.consume()
                        onDrag(dragAmount.x, dragAmount.y)
                    }
                },
            colors = CardDefaults.cardColors(
                containerColor = EBookTheme.colors.surfacePrimary.copy(alpha = 0.96f),
            ),
            border = BorderStroke(0.75.dp, EBookTheme.colors.divider),
            elevation = CardDefaults.cardElevation(defaultElevation = 6.dp),
            shape = RoundedCornerShape(EBookTheme.radius.floating),
        ) {
            Column(Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
                // Art Deco 细线夹菱形拖拽把手
                val ornamentColor = EBookTheme.colors.accent.copy(alpha = 0.45f)
                Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                    Canvas(Modifier.width(38.dp).height(6.dp)) {
                        val cy = size.height / 2f
                        val cx = size.width / 2f
                        val dr = 2.dp.toPx()
                        drawLine(ornamentColor, Offset(0f, cy), Offset(cx - dr * 2f, cy), 0.85.dp.toPx())
                        drawLine(ornamentColor, Offset(cx + dr * 2f, cy), Offset(size.width, cy), 0.85.dp.toPx())
                        val p = Path().apply {
                            moveTo(cx, cy - dr); lineTo(cx + dr, cy); lineTo(cx, cy + dr); lineTo(cx - dr, cy); close()
                        }
                        drawPath(p, ornamentColor, style = Stroke(width = 0.85.dp.toPx()))
                    }
                }
                Spacer(Modifier.height(6.dp))

                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    when (state) {
                        is TtsPlaybackState.Initializing -> {
                            CircularProgressIndicator(Modifier.size(14.dp), strokeWidth = 1.8.dp)
                            Spacer(Modifier.width(8.dp))
                            Text(
                                synthesisProgress.ifEmpty { "正在调校语音引擎…" },
                                fontSize = 13.sp,
                                color = EBookTheme.colors.textSecondary,
                                modifier = Modifier.weight(1f),
                            )
                        }
                        is TtsPlaybackState.Error -> {
                            Text(
                                state.message,
                                fontSize = 13.sp,
                                color = EBookTheme.colors.danger,
                                modifier = Modifier.weight(1f),
                            )
                        }
                        is ActiveTts -> {
                            Column(Modifier.weight(1f)) {
                                Text(
                                    "第 ${state.sentenceIndex + 1} / ${state.totalSentences} 句",
                                    style = EBookTheme.typography.numericCaption,
                                    color = EBookTheme.colors.accent,
                                )
                                Spacer(Modifier.height(3.dp))
                                Text(
                                    state.sentence,
                                    fontFamily = EBookTheme.typography.bookTitleFamily,
                                    fontSize = 14.sp,
                                    lineHeight = 20.sp,
                                    color = EBookTheme.colors.textPrimary,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                        else -> Spacer(Modifier.weight(1f))
                    }
                    Spacer(Modifier.width(4.dp))
                    IconButton(onClick = onMinimize, modifier = Modifier.size(28.dp)) {
                        Icon(
                            ArcaneIcons.ChevronDown,
                            contentDescription = "收起胶囊",
                            modifier = Modifier.size(18.dp),
                            tint = EBookTheme.colors.textSecondary,
                        )
                    }
                }

                Spacer(Modifier.height(6.dp))
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(onClick = onPrev, modifier = Modifier.size(32.dp)) {
                        Icon(ArcaneIcons.SkipPrev, "上一句", Modifier.size(18.dp), tint = EBookTheme.colors.textPrimary)
                    }
                    val isPlaying = state is TtsPlaybackState.Playing
                    IconButton(onClick = onPlayPause, modifier = Modifier.size(38.dp)) {
                        Icon(
                            if (isPlaying) ArcaneIcons.PauseBars else ArcaneIcons.PlayOutline,
                            contentDescription = if (isPlaying) "暂停" else "播放",
                            modifier = Modifier.size(22.dp),
                            tint = EBookTheme.colors.accent,
                        )
                    }
                    IconButton(onClick = onNext, modifier = Modifier.size(32.dp)) {
                        Icon(ArcaneIcons.SkipNext, "下一句", Modifier.size(18.dp), tint = EBookTheme.colors.textPrimary)
                    }
                    IconButton(onClick = onStop, modifier = Modifier.size(32.dp)) {
                        Icon(ArcaneIcons.StopSquare, "停止", Modifier.size(17.dp), tint = EBookTheme.colors.danger)
                    }
                }
            }
        }
    }
    }
}

/**
 * 阅读器左侧馆藏目录侧滑抽屉（保留单击跳章、长按合并章节与像素级 VerticalScrollbar）。
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun ReaderTocDrawerContent(
    tocItems: List<TocItem>,
    currentTocIndex: Int,
    isRefreshingToc: Boolean,
    tocListState: LazyListState,
    onRefreshClick: () -> Unit,
    onSelectChapter: (TocItem) -> Unit,
    onLongPressChapter: (TocItem) -> Unit,
    onScrollToPosition: (Int, Int) -> Unit,
) {
    ModalDrawerSheet(
        modifier = Modifier.width(304.dp),
        drawerContainerColor = EBookTheme.colors.surfacePrimary,
        drawerContentColor = EBookTheme.colors.textPrimary,
    ) {
        Column(Modifier.fillMaxSize().padding(EBookTheme.spacing.lg)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.Bottom,
                ) {
                    Text(
                        "目录",
                        style = EBookTheme.typography.sectionTitle,
                        color = EBookTheme.colors.textPrimary,
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        "CONTENTS",
                        fontSize = 9.sp,
                        fontWeight = FontWeight.Medium,
                        letterSpacing = 1.6.sp,
                        color = EBookTheme.colors.accent.copy(alpha = 0.75f),
                        modifier = Modifier.padding(bottom = 2.dp),
                    )
                }
                if (isRefreshingToc) {
                    CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                } else {
                    IconButton(
                        onClick = onRefreshClick,
                        modifier = Modifier.size(32.dp),
                    ) {
                        Icon(
                            ArcaneIcons.TimeRewind,
                            contentDescription = "刷新章节",
                            modifier = Modifier.size(19.dp),
                            tint = EBookTheme.colors.accent,
                        )
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
            ArcaneDivider()
            Spacer(Modifier.height(8.dp))

            if (tocItems.isEmpty()) {
                Text("暂无目录条目", color = EBookTheme.colors.textTertiary, fontSize = 13.sp)
            } else {
                Box(Modifier.fillMaxHeight().weight(1f, fill = false)) {
                    LazyColumn(Modifier.fillMaxSize(), state = tocListState) {
                        itemsIndexed(tocItems) { index, item ->
                            val isCurrent = index == currentTocIndex
                            val tocHaptic = LocalHapticFeedback.current
                            val itemColor by animateColorAsState(
                                targetValue = if (isCurrent) EBookTheme.colors.accent else EBookTheme.colors.textPrimary,
                                animationSpec = tween(180),
                                label = "toc_item_color",
                            )
                            Text(
                                text = if (isCurrent) "✦ ${item.title}" else item.title,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(EBookTheme.radius.small))
                                    .combinedClickable(
                                        onClick = {
                                            tocHaptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                            onSelectChapter(item)
                                        },
                                        onLongClick = {
                                            tocHaptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                            onLongPressChapter(item)
                                        },
                                    )
                                    .padding(
                                        vertical = 10.dp,
                                        horizontal = (item.level * 14 + 4).dp,
                                    ),
                                style = EBookTheme.typography.bodySecondary,
                                fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Normal,
                                color = itemColor,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            HorizontalDivider(thickness = 0.5.dp, color = EBookTheme.colors.divider)
                        }
                    }
                    val tocInfo = tocListState.layoutInfo
                    val firstTocItem = tocInfo.visibleItemsInfo.firstOrNull()
                    val tocItemExtent = firstTocItem?.size?.toFloat() ?: 0f
                    val tocViewportExtent = (tocInfo.viewportEndOffset - tocInfo.viewportStartOffset).toFloat()
                    val tocFraction = computeScrollFraction(
                        firstVisibleIndex = tocListState.firstVisibleItemIndex,
                        firstVisibleScrollOffset = tocListState.firstVisibleItemScrollOffset,
                        itemExtent = tocItemExtent,
                        totalItems = tocInfo.totalItemsCount,
                        columns = 1,
                        viewportExtent = tocViewportExtent,
                    )
                    VerticalScrollbar(
                        fraction = tocFraction,
                        onScrollFraction = { frac ->
                            val (idx, offset) = fractionToScrollPosition(
                                frac,
                                tocItemExtent,
                                tocInfo.totalItemsCount,
                                1,
                                tocViewportExtent,
                            )
                            onScrollToPosition(idx, offset)
                        },
                        modifier = Modifier.align(Alignment.CenterEnd),
                        canScroll = tocInfo.totalItemsCount > tocInfo.visibleItemsInfo.size,
                    )
                }
            }
        }
    }
}
