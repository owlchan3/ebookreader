package com.ebookreader.ui.reader

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.layout.onSizeChanged
import com.ebookreader.ui.common.AppTextField
import kotlinx.coroutines.launch
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ebookreader.domain.model.ChatMessage
import com.ebookreader.domain.model.PromptPreset
import com.ebookreader.domain.rag.CitationParser
import com.ebookreader.domain.rag.CitationRef
import com.ebookreader.domain.rag.CitationTarget
import com.ebookreader.domain.rag.SpoilerCutoff
import com.ebookreader.ui.chat.parseMarkdown
import com.ebookreader.ui.chat.parseStoredMessage
import com.ebookreader.ui.common.ArcaneIcons
import com.ebookreader.ui.theme.EBookTheme
import org.readium.r2.shared.publication.Locator
import kotlin.math.roundToInt

enum class ReaderAiOverlayMode {
    HIDDEN,
    COLLAPSED,
    EXPANDED,
}

data class AiSelectionAnchor(
    val text: String,
    val locator: Locator,
    val pageIndex: Int,
    val chapterTitle: String,
)

data class ReturnReadingAnchor(
    val locatorJson: String,
    val pageIndex: Int,
    val chapterTitle: String,
    val pageLabel: String,
)

/**
 * 阅读器内嵌可折叠 AI 陪读浮层（零 `SYSTEM_ALERT_WINDOW` 系统权限）：
 * - `COLLAPSED`：边缘可吸附迷你胶囊（默认停靠右侧，避免与左侧目录抽屉手势冲突），流式生成时带微弱呼吸动效；
 * - `EXPANDED`：42%–80% 半屏可拖拽抽屉，上方正文仍保持可见，支持引用跳原文与一键转批注。
 */
@Composable
internal fun ReaderAiFloatingOverlay(
    mode: ReaderAiOverlayMode,
    messages: List<ChatMessage>,
    streamingContent: String,
    reasoningContent: String,
    isReasoning: Boolean,
    isThinking: Boolean,
    isStreaming: Boolean,
    tokenEstimate: String,
    antiSpoilerEnabled: Boolean,
    spoilerCutoff: SpoilerCutoff?,
    selectionAnchor: AiSelectionAnchor?,
    selectionActions: List<PromptPreset>,
    returnReadingAnchor: ReturnReadingAnchor?,
    tocTitles: List<String>,
    messageCitations: Map<Long, List<CitationRef>>,
    inputText: String,
    onInputTextChange: (String) -> Unit,
    onSend: (String) -> Unit,
    onSendWithSelection: (String, AiSelectionAnchor) -> Unit,
    onRunSelectionAction: (PromptPreset, AiSelectionAnchor) -> Unit,
    onClearSelectionAnchor: () -> Unit,
    onToggleAntiSpoiler: () -> Unit,
    onJumpToCitation: (CitationTarget) -> Unit,
    onReturnFromCitation: () -> Unit,
    onCopyText: (String) -> Unit,
    onSaveAsAnnotation: (String, AiSelectionAnchor?, (Boolean) -> Unit) -> Unit,
    onModeChange: (ReaderAiOverlayMode) -> Unit,
    onOpenFullChat: () -> Unit,
) {
    var dockRight by remember { mutableStateOf(true) }
    var capsuleYFraction by remember { mutableFloatStateOf(0.68f) }
    var panelHeightFraction by remember { mutableFloatStateOf(0.56f) }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val density = LocalDensity.current
        val widthPx = with(density) { maxWidth.toPx() }.coerceAtLeast(1f)
        val heightPx = with(density) { maxHeight.toPx() }.coerceAtLeast(1f)

        AnimatedContent(
            targetState = mode,
            transitionSpec = {
                (fadeIn(tween(180)) + scaleIn(initialScale = 0.94f, animationSpec = tween(200)))
                    .togetherWith(fadeOut(tween(140)) + scaleOut(targetScale = 0.94f, animationSpec = tween(160)))
            },
            label = "reader_ai_overlay_morph",
            modifier = Modifier.fillMaxSize(),
        ) { currentMode ->
            when (currentMode) {
                ReaderAiOverlayMode.HIDDEN -> Unit
                ReaderAiOverlayMode.COLLAPSED -> {
                    val isBusy = isThinking || isStreaming
                    val scope = rememberCoroutineScope()
                    val marginPx = with(density) { 10.dp.toPx() }
                    val minYPx = with(density) { 56.dp.toPx() }
                    val maxYPx = (heightPx - with(density) { 120.dp.toPx() }).coerceAtLeast(minYPx)
                    var capsuleWidthPx by remember { mutableFloatStateOf(with(density) { 72.dp.toPx() }) }
                    var isDragging by remember { mutableStateOf(false) }

                    val rightDockX = (widthPx - capsuleWidthPx - marginPx).coerceAtLeast(marginPx)
                    val initialX = if (dockRight) rightDockX else marginPx
                    val initialY = (capsuleYFraction.coerceIn(0.15f, 0.78f) * heightPx).coerceIn(minYPx, maxYPx)
                    val offsetX = remember { Animatable(initialX) }
                    val offsetY = remember { Animatable(initialY) }

                    LaunchedEffect(widthPx, heightPx, capsuleWidthPx, dockRight) {
                        if (!isDragging) {
                            val targetX = if (dockRight) (widthPx - capsuleWidthPx - marginPx).coerceAtLeast(marginPx) else marginPx
                            val targetY = (capsuleYFraction.coerceIn(0.15f, 0.78f) * heightPx).coerceIn(minYPx, maxYPx)
                            offsetX.snapTo(targetX)
                            offsetY.snapTo(targetY)
                        }
                    }

                    Box(modifier = Modifier.fillMaxSize()) {
                        ReaderAiMiniCapsule(
                            isBusy = isBusy,
                            modifier = Modifier
                                .align(Alignment.TopStart)
                                .onSizeChanged { size ->
                                    if (size.width > 0) capsuleWidthPx = size.width.toFloat()
                                }
                                .offset {
                                    IntOffset(
                                        x = offsetX.value.roundToInt(),
                                        y = offsetY.value.roundToInt(),
                                    )
                                }
                                .pointerInput(widthPx, heightPx, capsuleWidthPx) {
                                    detectDragGestures(
                                        onDragStart = { isDragging = true },
                                        onDragEnd = {
                                            isDragging = false
                                            val centerX = offsetX.value + capsuleWidthPx / 2f
                                            val snapRight = centerX >= widthPx / 2f
                                            dockRight = snapRight
                                            val clampedY = offsetY.value.coerceIn(minYPx, maxYPx)
                                            capsuleYFraction = (clampedY / heightPx).coerceIn(0.15f, 0.78f)
                                            val targetX = if (snapRight) {
                                                (widthPx - capsuleWidthPx - marginPx).coerceAtLeast(marginPx)
                                            } else {
                                                marginPx
                                            }
                                            scope.launch {
                                                offsetX.animateTo(
                                                    targetValue = targetX,
                                                    animationSpec = spring(
                                                        dampingRatio = Spring.DampingRatioMediumBouncy,
                                                        stiffness = Spring.StiffnessMediumLow,
                                                    ),
                                                )
                                            }
                                        },
                                        onDragCancel = {
                                            isDragging = false
                                            val targetX = if (dockRight) {
                                                (widthPx - capsuleWidthPx - marginPx).coerceAtLeast(marginPx)
                                            } else {
                                                marginPx
                                            }
                                            scope.launch {
                                                offsetX.animateTo(
                                                    targetValue = targetX,
                                                    animationSpec = spring(
                                                        dampingRatio = Spring.DampingRatioMediumBouncy,
                                                        stiffness = Spring.StiffnessMediumLow,
                                                    ),
                                                )
                                            }
                                        },
                                    ) { change, dragAmount ->
                                        change.consume()
                                        val nextX = (offsetX.value + dragAmount.x)
                                            .coerceIn(0f, (widthPx - capsuleWidthPx).coerceAtLeast(0f))
                                        val nextY = (offsetY.value + dragAmount.y).coerceIn(minYPx, maxYPx)
                                        scope.launch {
                                            offsetX.snapTo(nextX)
                                            offsetY.snapTo(nextY)
                                        }
                                    }
                                },
                            onClick = { onModeChange(ReaderAiOverlayMode.EXPANDED) },
                        )
                    }
                }

                ReaderAiOverlayMode.EXPANDED -> {
                    Box(modifier = Modifier.fillMaxSize()) {
                        ReaderAiExpandedPanel(
                            heightFraction = panelHeightFraction,
                            onResizeDragDelta = { dyPx ->
                                panelHeightFraction = (panelHeightFraction - dyPx / heightPx).coerceIn(0.24f, 0.80f)
                            },
                            onResizeDragEnd = {
                                if (panelHeightFraction < 0.32f) {
                                    panelHeightFraction = 0.56f
                                    onModeChange(ReaderAiOverlayMode.COLLAPSED)
                                } else {
                                    panelHeightFraction = panelHeightFraction.coerceIn(0.42f, 0.80f)
                                }
                            },
                            messages = messages,
                            streamingContent = streamingContent,
                            reasoningContent = reasoningContent,
                            isReasoning = isReasoning,
                            isThinking = isThinking,
                            isStreaming = isStreaming,
                            tokenEstimate = tokenEstimate,
                            antiSpoilerEnabled = antiSpoilerEnabled,
                            spoilerCutoff = spoilerCutoff,
                            selectionAnchor = selectionAnchor,
                            selectionActions = selectionActions,
                            returnReadingAnchor = returnReadingAnchor,
                            tocTitles = tocTitles,
                            messageCitations = messageCitations,
                            inputText = inputText,
                            onInputTextChange = onInputTextChange,
                            onSend = onSend,
                            onSendWithSelection = onSendWithSelection,
                            onRunSelectionAction = onRunSelectionAction,
                            onClearSelectionAnchor = onClearSelectionAnchor,
                            onToggleAntiSpoiler = onToggleAntiSpoiler,
                            onJumpToCitation = { target ->
                                // 跳转时适当收矮浮层至半屏，确保上方原文可见
                                if (panelHeightFraction > 0.56f) {
                                    panelHeightFraction = 0.50f
                                }
                                onJumpToCitation(target)
                            },
                            onReturnFromCitation = onReturnFromCitation,
                            onCopyText = onCopyText,
                            onSaveAsAnnotation = onSaveAsAnnotation,
                            onCollapse = { onModeChange(ReaderAiOverlayMode.COLLAPSED) },
                            onClose = { onModeChange(ReaderAiOverlayMode.HIDDEN) },
                            onOpenFullChat = onOpenFullChat,
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .fillMaxWidth()
                                .fillMaxHeight(panelHeightFraction.coerceIn(0.24f, 0.80f))
                                .imePadding(),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ReaderAiMiniCapsule(
    isBusy: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val pulseTransition = rememberInfiniteTransition(label = "reader_ai_pulse")
    val pulseAlpha by pulseTransition.animateFloat(
        initialValue = if (isBusy) 0.52f else 1f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(850, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "reader_ai_pulse_alpha",
    )
    val pulseScale by pulseTransition.animateFloat(
        initialValue = if (isBusy) 0.93f else 1f,
        targetValue = if (isBusy) 1.09f else 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(850, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "reader_ai_pulse_scale",
    )

    Surface(
        modifier = modifier
            .clip(RoundedCornerShape(EBookTheme.radius.pill))
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(EBookTheme.radius.pill),
        color = EBookTheme.colors.surfacePrimary.copy(alpha = 0.90f),
        border = BorderStroke(1.dp, EBookTheme.colors.accent.copy(alpha = if (isBusy) 0.78f else 0.45f)),
        shadowElevation = 4.dp,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            Icon(
                imageVector = ArcaneIcons.ArcaneStar,
                contentDescription = "展开 AI 陪读",
                tint = EBookTheme.colors.accent,
                modifier = Modifier
                    .size(15.dp)
                    .graphicsLayer {
                        alpha = pulseAlpha
                        scaleX = pulseScale
                        scaleY = pulseScale
                    },
            )
            Text(
                text = if (isBusy) "生成中" else "AI",
                style = EBookTheme.typography.caption.copy(fontWeight = FontWeight.SemiBold),
                color = EBookTheme.colors.textPrimary,
            )
        }
    }
}

@Composable
internal fun ReaderReturnFromCitationPill(
    anchor: ReturnReadingAnchor,
    onReturn: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val label = anchor.chapterTitle.ifBlank { anchor.pageLabel }.ifBlank { "原位置" }
        .take(12)
        .let { if ((anchor.chapterTitle.ifBlank { anchor.pageLabel }).length > 12) "$it…" else it }
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(EBookTheme.radius.pill),
        color = EBookTheme.colors.accentContainer.copy(alpha = 0.95f),
        border = BorderStroke(0.75.dp, EBookTheme.colors.accent.copy(alpha = 0.5f)),
        shadowElevation = 4.dp,
    ) {
        Row(
            modifier = Modifier
                .clickable(onClick = onReturn)
                .padding(start = 10.dp, end = 4.dp, top = 5.dp, bottom = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                text = "↩ 返回 · $label",
                fontSize = 11.sp,
                fontWeight = FontWeight.Medium,
                color = EBookTheme.colors.onAccentContainer,
                maxLines = 1,
            )
            Icon(
                imageVector = ArcaneIcons.CloseCross,
                contentDescription = "关闭返回提示",
                tint = EBookTheme.colors.onAccentContainer.copy(alpha = 0.7f),
                modifier = Modifier
                    .size(18.dp)
                    .clip(RoundedCornerShape(EBookTheme.radius.pill))
                    .clickable(onClick = onDismiss)
                    .padding(3.dp),
            )
        }
    }
}

@Composable
private fun ReaderAiExpandedPanel(
    heightFraction: Float,
    onResizeDragDelta: (Float) -> Unit,
    onResizeDragEnd: () -> Unit,
    messages: List<ChatMessage>,
    streamingContent: String,
    reasoningContent: String,
    isReasoning: Boolean,
    isThinking: Boolean,
    isStreaming: Boolean,
    tokenEstimate: String,
    antiSpoilerEnabled: Boolean,
    spoilerCutoff: SpoilerCutoff?,
    selectionAnchor: AiSelectionAnchor?,
    selectionActions: List<PromptPreset>,
    returnReadingAnchor: ReturnReadingAnchor?,
    tocTitles: List<String>,
    messageCitations: Map<Long, List<CitationRef>>,
    inputText: String,
    onInputTextChange: (String) -> Unit,
    onSend: (String) -> Unit,
    onSendWithSelection: (String, AiSelectionAnchor) -> Unit,
    onRunSelectionAction: (PromptPreset, AiSelectionAnchor) -> Unit,
    onClearSelectionAnchor: () -> Unit,
    onToggleAntiSpoiler: () -> Unit,
    onJumpToCitation: (CitationTarget) -> Unit,
    onReturnFromCitation: () -> Unit,
    onCopyText: (String) -> Unit,
    onSaveAsAnnotation: (String, AiSelectionAnchor?, (Boolean) -> Unit) -> Unit,
    onCollapse: () -> Unit,
    onClose: () -> Unit,
    onOpenFullChat: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val listState = rememberLazyListState()
    val savedMsgIds = remember { mutableStateMapOf<Long, Boolean>() }
    val haptic = LocalHapticFeedback.current

    LaunchedEffect(messages.size) {
        if (messages.isNotEmpty()) {
            listState.animateScrollToItem(messages.size - 1)
        }
    }
    LaunchedEffect(streamingContent) {
        if (streamingContent.isNotEmpty()) {
            val info = listState.layoutInfo
            val lastVisible = info.visibleItemsInfo.lastOrNull()
            if (lastVisible != null && lastVisible.index >= info.totalItemsCount - 2) {
                listState.scrollToItem((info.totalItemsCount - 1).coerceAtLeast(0))
            }
        }
    }

    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(
            topStart = EBookTheme.radius.sheet,
            topEnd = EBookTheme.radius.sheet,
        ),
        color = EBookTheme.colors.surfacePrimary.copy(alpha = 0.97f),
        border = BorderStroke(0.75.dp, EBookTheme.colors.divider),
        shadowElevation = 10.dp,
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            // 可拖拽刊头（仅刊头响应高度缩放，避免与消息列表滚动冲突）
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .pointerInput(Unit) {
                        detectDragGestures(
                            onDragEnd = { onResizeDragEnd() },
                            onDragCancel = { onResizeDragEnd() },
                        ) { change, dragAmount ->
                            change.consume()
                            onResizeDragDelta(dragAmount.y)
                        }
                    }
                    .padding(top = 6.dp, bottom = 2.dp),
            ) {
                val ornamentColor = EBookTheme.colors.accent.copy(alpha = 0.45f)
                Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                    Canvas(Modifier.width(42.dp).height(6.dp)) {
                        val cy = size.height / 2f
                        val cx = size.width / 2f
                        val dr = 2.2.dp.toPx()
                        drawLine(ornamentColor, Offset(0f, cy), Offset(cx - dr * 2f, cy), 0.9.dp.toPx())
                        drawLine(ornamentColor, Offset(cx + dr * 2f, cy), Offset(size.width, cy), 0.9.dp.toPx())
                        val p = Path().apply {
                            moveTo(cx, cy - dr); lineTo(cx + dr, cy); lineTo(cx, cy + dr); lineTo(cx - dr, cy); close()
                        }
                        drawPath(p, ornamentColor, style = Stroke(width = 0.9.dp.toPx()))
                    }
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 12.dp, end = 6.dp, top = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        ArcaneIcons.ArcaneStar,
                        contentDescription = null,
                        tint = EBookTheme.colors.accent,
                        modifier = Modifier.size(15.dp),
                    )
                    Spacer(Modifier.width(5.dp))
                    Text(
                        text = "AI 陪读",
                        fontFamily = EBookTheme.typography.bookTitleFamily,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = EBookTheme.colors.textPrimary,
                    )
                    Spacer(Modifier.width(8.dp))
                    val spoilerLabel = when {
                        !antiSpoilerEnabled -> "防剧透"
                        spoilerCutoff != null -> "防剧透·${spoilerCutoff.progressPercent}%"
                        else -> "防剧透·未开读"
                    }
                    Text(
                        text = spoilerLabel,
                        fontSize = 10.sp,
                        color = if (antiSpoilerEnabled) EBookTheme.colors.onAccentContainer else EBookTheme.colors.textSecondary,
                        modifier = Modifier
                            .clip(RoundedCornerShape(EBookTheme.radius.pill))
                            .background(if (antiSpoilerEnabled) EBookTheme.colors.accentContainer else EBookTheme.colors.surfaceElevated)
                            .clickable(onClick = onToggleAntiSpoiler)
                            .padding(horizontal = 7.dp, vertical = 3.dp),
                    )
                    Spacer(Modifier.weight(1f))
                    TextButton(
                        onClick = onOpenFullChat,
                        modifier = Modifier.height(28.dp),
                        contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 6.dp),
                    ) {
                        Text("全屏", fontSize = 11.sp, color = EBookTheme.colors.accent)
                    }
                    IconButton(onClick = onCollapse, modifier = Modifier.size(28.dp)) {
                        Icon(
                            ArcaneIcons.ChevronDown,
                            contentDescription = "收起为胶囊",
                            tint = EBookTheme.colors.textSecondary,
                            modifier = Modifier.size(17.dp),
                        )
                    }
                    IconButton(onClick = onClose, modifier = Modifier.size(28.dp)) {
                        Icon(
                            ArcaneIcons.CloseCross,
                            contentDescription = "隐藏悬浮窗",
                            tint = EBookTheme.colors.textSecondary,
                            modifier = Modifier.size(15.dp),
                        )
                    }
                }
            }
            HorizontalDivider(thickness = 0.6.dp, color = EBookTheme.colors.divider)

            // 引用跳转后的返回横幅
            if (returnReadingAnchor != null) {
                val returnLabel = returnReadingAnchor.chapterTitle
                    .ifBlank { returnReadingAnchor.pageLabel }
                    .ifBlank { "原位置" }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(EBookTheme.colors.accentContainer.copy(alpha = 0.72f))
                        .clickable(onClick = onReturnFromCitation)
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "↩ 返回原阅读处（$returnLabel）",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Medium,
                        color = EBookTheme.colors.onAccentContainer,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        text = "点击返回",
                        fontSize = 10.sp,
                        color = EBookTheme.colors.accent,
                    )
                }
            }

            // 当前选段引用条 + P0 快捷动作芯片
            if (selectionAnchor != null) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(EBookTheme.colors.surfaceElevated.copy(alpha = 0.7f))
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = "选段：「${selectionAnchor.text.replace('\n', ' ').take(48)}${if (selectionAnchor.text.length > 48) "…" else ""}」",
                            fontSize = 11.sp,
                            color = EBookTheme.colors.textSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        Icon(
                            imageVector = ArcaneIcons.CloseCross,
                            contentDescription = "清除选段",
                            tint = EBookTheme.colors.textTertiary,
                            modifier = Modifier
                                .size(18.dp)
                                .clip(RoundedCornerShape(EBookTheme.radius.pill))
                                .clickable(onClick = onClearSelectionAnchor)
                                .padding(3.dp),
                        )
                    }
                    if (selectionActions.isNotEmpty()) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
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
                                            onRunSelectionAction(preset, selectionAnchor)
                                        }
                                        .padding(horizontal = 9.dp, vertical = 3.dp),
                                )
                            }
                        }
                    }
                }
                HorizontalDivider(thickness = 0.5.dp, color = EBookTheme.colors.divider)
            }

            // 对话消息流
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp),
            ) {
                if (messages.isEmpty() && !isThinking && streamingContent.isEmpty()) {
                    item {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 28.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = "边读边问，回答支持点击引用跳原文与一键转批注",
                                fontSize = 12.sp,
                                color = EBookTheme.colors.textTertiary,
                            )
                        }
                    }
                }
                items(messages, key = { it.id }) { msg ->
                    val isUser = msg.role == "user"
                    val parsed = if (!isUser) parseStoredMessage(msg.content) else null
                    val isError = !isUser && (parsed?.answer.orEmpty().startsWith("[错误]") || parsed?.answer.orEmpty().startsWith("[系统错误]"))
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 4.dp),
                        horizontalAlignment = if (isUser) Alignment.End else Alignment.Start,
                    ) {
                        Box(
                            modifier = Modifier
                                .widthIn(max = 310.dp)
                                .clip(
                                    RoundedCornerShape(
                                        topStart = 12.dp,
                                        topEnd = 12.dp,
                                        bottomStart = if (isUser) 12.dp else 4.dp,
                                        bottomEnd = if (isUser) 4.dp else 12.dp,
                                    )
                                )
                                .background(
                                    if (isUser) EBookTheme.colors.accent
                                    else EBookTheme.colors.surfaceElevated
                                )
                                .padding(horizontal = 11.dp, vertical = 8.dp),
                        ) {
                            SelectionContainer {
                                if (isUser) {
                                    Text(
                                        text = msg.content,
                                        fontSize = 13.5.sp,
                                        lineHeight = 19.sp,
                                        color = EBookTheme.colors.onAccent,
                                    )
                                } else {
                                    Text(
                                        text = parseMarkdown(parsed?.answer.orEmpty()),
                                        fontSize = 13.5.sp,
                                        lineHeight = 20.sp,
                                        color = EBookTheme.colors.textPrimary,
                                    )
                                }
                            }
                        }

                        if (!isUser && !isError && parsed != null) {
                            val citations = remember(msg.id, parsed.answer, tocTitles, messageCitations[msg.id]) {
                                CitationParser.extractCitations(
                                    answerText = parsed.answer,
                                    tocTitles = tocTitles,
                                    retrievedRefs = messageCitations[msg.id].orEmpty(),
                                    maxTargets = 5,
                                )
                            }
                            if (citations.isNotEmpty()) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(top = 4.dp)
                                        .horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                                ) {
                                    citations.forEach { target ->
                                        Text(
                                            text = "↗ ${target.label}",
                                            fontSize = 10.sp,
                                            color = EBookTheme.colors.accent,
                                            maxLines = 1,
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(EBookTheme.radius.small))
                                                .background(EBookTheme.colors.accentContainer.copy(alpha = 0.65f))
                                                .clickable {
                                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                    onJumpToCitation(target)
                                                }
                                                .padding(horizontal = 6.dp, vertical = 3.dp),
                                        )
                                    }
                                }
                            }
                            val saved = savedMsgIds[msg.id] == true
                            Row(
                                modifier = Modifier.padding(top = 3.dp),
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = "复制",
                                    fontSize = 11.sp,
                                    color = EBookTheme.colors.textSecondary,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(EBookTheme.radius.small))
                                        .clickable { onCopyText(parsed.answer) }
                                        .padding(horizontal = 2.dp, vertical = 2.dp),
                                )
                                Text(
                                    text = if (saved) "已转存批注 ✓" else "转为批注",
                                    fontSize = 11.sp,
                                    fontWeight = if (saved) FontWeight.Medium else FontWeight.Normal,
                                    color = if (saved) EBookTheme.colors.accent else EBookTheme.colors.textSecondary,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(EBookTheme.radius.small))
                                        .clickable(enabled = !saved) {
                                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                            onSaveAsAnnotation(parsed.answer, selectionAnchor) { ok ->
                                                if (ok) savedMsgIds[msg.id] = true
                                            }
                                        }
                                        .padding(horizontal = 2.dp, vertical = 2.dp),
                                )
                            }
                        }
                    }
                }

                if (isThinking && streamingContent.isEmpty()) {
                    item {
                        Row(
                            modifier = Modifier.padding(vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            CircularProgressIndicator(Modifier.size(13.dp), strokeWidth = 1.8.dp)
                            Spacer(Modifier.width(7.dp))
                            Text(
                                text = if (tokenEstimate.isNotEmpty()) "正在检索… · $tokenEstimate" else "正在检索相关内容…",
                                fontSize = 12.sp,
                                color = EBookTheme.colors.textSecondary,
                            )
                        }
                    }
                }

                if (streamingContent.isNotEmpty()) {
                    item {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 4.dp),
                            horizontalAlignment = Alignment.Start,
                        ) {
                            Box(
                                modifier = Modifier
                                    .widthIn(max = 310.dp)
                                    .clip(RoundedCornerShape(12.dp, 12.dp, 12.dp, 4.dp))
                                    .background(EBookTheme.colors.surfaceElevated)
                                    .padding(horizontal = 11.dp, vertical = 8.dp),
                            ) {
                                Text(
                                    text = parseMarkdown(streamingContent),
                                    fontSize = 13.5.sp,
                                    lineHeight = 20.sp,
                                    color = EBookTheme.colors.textPrimary,
                                )
                            }
                            if (isReasoning && reasoningContent.isNotEmpty()) {
                                Text(
                                    text = "思考中…",
                                    fontSize = 10.sp,
                                    color = EBookTheme.colors.accent,
                                    modifier = Modifier.padding(top = 2.dp, start = 4.dp),
                                )
                            }
                        }
                    }
                }
                item { Spacer(Modifier.height(6.dp)) }
            }

            // 紧凑输入栏
            HorizontalDivider(thickness = 0.5.dp, color = EBookTheme.colors.divider)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 6.dp),
                verticalAlignment = Alignment.Bottom,
            ) {
                AppTextField(
                    value = inputText,
                    onValueChange = onInputTextChange,
                    modifier = Modifier.weight(1f),
                    placeholder = {
                        Text(
                            if (selectionAnchor != null) "追问当前选段…" else "输入问题…",
                            fontSize = 13.sp,
                        )
                    },
                    maxLines = 3,
                    shape = RoundedCornerShape(18.dp),
                    textStyle = androidx.compose.ui.text.TextStyle(fontSize = 13.5.sp),
                )
                Spacer(Modifier.width(6.dp))
                IconButton(
                    onClick = {
                        val text = inputText.trim()
                        if (text.isNotEmpty() && !isStreaming && !isThinking) {
                            if (selectionAnchor != null) {
                                onSendWithSelection(text, selectionAnchor)
                                onClearSelectionAnchor()
                            } else {
                                onSend(text)
                            }
                            onInputTextChange("")
                        }
                    },
                    enabled = inputText.isNotBlank() && !isStreaming && !isThinking,
                    modifier = Modifier.size(38.dp),
                ) {
                    Icon(
                        ArcaneIcons.SendQuill,
                        contentDescription = "发送",
                        modifier = Modifier.size(19.dp),
                        tint = if (inputText.isNotBlank() && !isStreaming && !isThinking) {
                            EBookTheme.colors.accent
                        } else {
                            EBookTheme.colors.textTertiary
                        },
                    )
                }
            }
        }
    }
}
