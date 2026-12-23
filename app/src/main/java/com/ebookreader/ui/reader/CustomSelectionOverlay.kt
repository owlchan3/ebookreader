package com.ebookreader.ui.reader

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.automirrored.filled.Message
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Create
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Title
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.DpRect
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ebookreader.domain.model.PromptPreset
import com.ebookreader.ui.common.ArcaneIcons
import com.ebookreader.ui.theme.EBookTheme

private enum class Handle { NONE, START, END }

/**
 * Custom selection overlay: draws a translucent highlight over the programmatic selection (per line
 * fragment), two draggable handles for adjusting it, and a floating action menu (copy / share /
 * dictionary / highlight / annotate / new chapter title) near it.
 */
@Composable
internal fun CustomSelectionOverlay(
    rect: DpRect,
    startHandleRect: DpRect?,
    endHandleRect: DpRect?,
    selectionRects: List<DpRect>,
    onCopy: () -> Unit,
    onShare: () -> Unit,
    onHighlight: () -> Unit,
    onAnnotate: () -> Unit,
    onDictionary: () -> Unit,
    onNewChapterTitle: () -> Unit,
    onDismiss: () -> Unit,
    onExtendStart: (DpOffset) -> Unit,
    onExtendEnd: (DpOffset) -> Unit,
    aiEnabled: Boolean = false,
    selectionActions: List<PromptPreset> = emptyList(),
    onAskAiFreeform: () -> Unit = {},
    onSelectionAction: (PromptPreset) -> Unit = {},
) {
    val density = LocalDensity.current

    val handleShift = 12.dp
    val handleShiftPx = with(density) { handleShift.toPx() }
    val rawStartCenter = (startHandleRect?.let {
        DpOffset(it.left + (it.right - it.left) / 2, it.top + (it.bottom - it.top) / 2)
    } ?: DpOffset(rect.left, rect.top))
    val rawEndCenter = (endHandleRect?.let {
        DpOffset(it.left + (it.right - it.left) / 2, it.top + (it.bottom - it.top) / 2)
    } ?: DpOffset(rect.right, rect.bottom))
    // 阅读顺序判定：先比 y（上一行优先），同行再比 x（左侧优先）。
    val startBeforeEnd = rawStartCenter.y < rawEndCenter.y ||
        (rawStartCenter.y == rawEndCenter.y && rawStartCenter.x <= rawEndCenter.x)
    val startDirRight = !startBeforeEnd
    val endDirRight = startBeforeEnd
    val startCenter = DpOffset(rawStartCenter.x + (if (startDirRight) handleShift else -handleShift), rawStartCenter.y)
    val endCenter = DpOffset(rawEndCenter.x + (if (endDirRight) handleShift else -handleShift), rawEndCenter.y)

    val hitRadiusPx = with(density) { 24.dp.toPx() }
    val centers = rememberUpdatedState(startCenter to endCenter)
    val shiftPxState = rememberUpdatedState(
        (if (startDirRight) handleShiftPx else -handleShiftPx) to
            (if (endDirRight) handleShiftPx else -handleShiftPx)
    )

    var isDragging by remember { mutableStateOf(false) }
    val highlightRects = selectionRects.ifEmpty { listOf(rect) }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        for (r in highlightRects) {
            Box(
                modifier = Modifier
                    .offset(x = r.left, y = r.top)
                    .size(
                        width = (r.right - r.left).coerceAtLeast(0.dp),
                        height = (r.bottom - r.top).coerceAtLeast(0.dp)
                    )
                    .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.35f))
            )
        }

        // 2 行 × 3 列紧凑浮层（6 项带图标与中文标签）；启用 AI 时底部追加单行可横滑快捷动作条
        val menuWidth = if (aiEnabled) 248.dp else 224.dp
        val menuHeight = if (aiEnabled) 156.dp else 116.dp
        val menuX = (rect.left + (rect.right - rect.left) / 2 - menuWidth / 2)
            .coerceIn(0.dp, (maxWidth - menuWidth).coerceAtLeast(0.dp))

        val handlePad = 11.dp
        val topBound = minOf(rect.top, startCenter.y - handlePad, endCenter.y - handlePad)
        val bottomBound = maxOf(rect.bottom, startCenter.y + handlePad, endCenter.y + handlePad)
        val menuY = (if (bottomBound + 8.dp + menuHeight <= maxHeight) {
            bottomBound + 8.dp
        } else {
            topBound - 8.dp - menuHeight
        }).coerceIn(0.dp, (maxHeight - menuHeight).coerceAtLeast(0.dp))

        Box(
            Modifier
                .fillMaxSize()
                .pointerInput(Unit) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = true)
                        val (start, end) = centers.value
                        val handle = when {
                            (down.position - Offset(start.x.toPx(), start.y.toPx())).getDistance() <= hitRadiusPx -> Handle.START
                            (down.position - Offset(end.x.toPx(), end.y.toPx())).getDistance() <= hitRadiusPx -> Handle.END
                            else -> Handle.NONE
                        }
                        down.consume()
                        if (handle == Handle.NONE) {
                            drag(down.id) { change -> change.consume() }
                            onDismiss()
                        } else {
                            isDragging = true
                            drag(down.id) { change ->
                                change.consume()
                                val px = change.position
                                val (startSxPx, endSxPx) = shiftPxState.value
                                when (handle) {
                                    Handle.START -> onExtendStart(DpOffset((px.x - startSxPx).toDp(), px.y.toDp()))
                                    Handle.END -> onExtendEnd(DpOffset((px.x - endSxPx).toDp(), px.y.toDp()))
                                    Handle.NONE -> Unit
                                }
                            }
                            isDragging = false
                        }
                    }
                }
        ) {
            HandleCircle(startCenter, MaterialTheme.colorScheme.primary)
            HandleCircle(endCenter, MaterialTheme.colorScheme.primary)

            AnimatedVisibility(
                visible = !isDragging,
                enter = fadeIn(tween(140)) + scaleIn(initialScale = 0.94f, animationSpec = tween(140)),
                exit = fadeOut(tween(100)),
                modifier = Modifier.offset(x = menuX, y = menuY),
            ) {
                SelectionFloatingMenu(
                    onCopy = onCopy,
                    onShare = onShare,
                    onDictionary = onDictionary,
                    onHighlight = onHighlight,
                    onAnnotate = onAnnotate,
                    onNewChapterTitle = onNewChapterTitle,
                    aiEnabled = aiEnabled,
                    selectionActions = selectionActions,
                    onAskAiFreeform = onAskAiFreeform,
                    onSelectionAction = onSelectionAction,
                    modifier = Modifier.pointerInput(Unit) {
                        // 消费卡片内边距/间隙的触摸事件，避免点到按钮缝隙时漏给父层误关闭选区
                        awaitEachGesture {
                            awaitFirstDown(requireUnconsumed = false).consume()
                        }
                    },
                )
            }
        }
    }
}

@Composable
internal fun SelectionFloatingMenu(
    onCopy: () -> Unit,
    onShare: () -> Unit,
    onDictionary: () -> Unit,
    onHighlight: () -> Unit,
    onAnnotate: () -> Unit,
    onNewChapterTitle: () -> Unit,
    modifier: Modifier = Modifier,
    aiEnabled: Boolean = false,
    selectionActions: List<PromptPreset> = emptyList(),
    onAskAiFreeform: () -> Unit = {},
    onSelectionAction: (PromptPreset) -> Unit = {},
) {
    Card(
        modifier = modifier,
        shape = RoundedCornerShape(EBookTheme.radius.floating),
        border = BorderStroke(0.75.dp, EBookTheme.colors.divider),
        colors = CardDefaults.cardColors(
            containerColor = EBookTheme.colors.surfacePrimary.copy(alpha = 0.96f),
        ),
        elevation = CardDefaults.cardElevation(defaultElevation = 6.dp),
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 6.dp, vertical = EBookTheme.spacing.xs),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                SelectionActionItem(ArcaneIcons.CopySheets, "复制", onCopy)
                SelectionActionItem(ArcaneIcons.ShareConstellation, "分享", onShare)
                SelectionActionItem(ArcaneIcons.OpenTome, "词典", onDictionary)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                SelectionActionItem(ArcaneIcons.HighlightMarker, "划线", onHighlight)
                SelectionActionItem(ArcaneIcons.DialogueScroll, "批注", onAnnotate)
                SelectionActionItem(ArcaneIcons.ChapterHeading, "新建标题", onNewChapterTitle)
            }
            if (aiEnabled) {
                HorizontalDivider(
                    thickness = 0.5.dp,
                    color = EBookTheme.colors.divider,
                    modifier = Modifier.padding(vertical = 2.dp),
                )
                val haptic = LocalHapticFeedback.current
                Row(
                    modifier = Modifier
                        .width(236.dp)
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 2.dp, vertical = 2.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "✦ 问AI",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = EBookTheme.colors.onAccent,
                        maxLines = 1,
                        modifier = Modifier
                            .clip(RoundedCornerShape(EBookTheme.radius.pill))
                            .background(EBookTheme.colors.accent)
                            .clickable {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onAskAiFreeform()
                            }
                            .padding(horizontal = 10.dp, vertical = 4.dp),
                    )
                    selectionActions.forEach { preset ->
                        val shortLabel = preset.name
                            .substringBefore(" /")
                            .substringBefore("/")
                            .trim()
                            .take(8)
                        Text(
                            text = shortLabel,
                            fontSize = 11.sp,
                            color = EBookTheme.colors.onAccentContainer,
                            maxLines = 1,
                            modifier = Modifier
                                .clip(RoundedCornerShape(EBookTheme.radius.pill))
                                .background(EBookTheme.colors.accentContainer)
                                .clickable {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    onSelectionAction(preset)
                                }
                                .padding(horizontal = 9.dp, vertical = 4.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SelectionActionItem(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
) {
    val haptic = LocalHapticFeedback.current
    Column(
        modifier = Modifier
            .width(68.dp)
            .clip(RoundedCornerShape(EBookTheme.radius.small))
            .clickable {
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                onClick()
            }
            .padding(vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = EBookTheme.colors.accent,
            modifier = Modifier.size(18.dp),
        )
        Text(
            text = label,
            style = EBookTheme.typography.caption,
            color = EBookTheme.colors.textPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun HandleCircle(center: DpOffset, color: Color) {
    Box(
        Modifier
            .offset(x = center.x - 11.dp, y = center.y - 11.dp)
            .size(22.dp)
            .background(color, CircleShape)
    )
}
