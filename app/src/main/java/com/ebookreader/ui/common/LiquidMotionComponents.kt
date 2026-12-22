package com.ebookreader.ui.common

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.round
import androidx.compose.ui.unit.sp
import com.ebookreader.ui.theme.EBookTheme
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.sin

/**
 * 液面上升 / 下降双波纹胶囊芯片（用于书籍详情标签与书库命名书架切换）。
 *
 * 选中时液面从底部伴随柔和双层波纹升至满格；取消选中时伴随波纹回落清空。
 * 静止态（`fillLevel == 0` 或 `1`）走快速路径，零多余逐帧计算。
 */
@Composable
fun LiquidFillChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    unselectedContainerColor: Color,
    selectedContainerColor: Color,
    unselectedLabelColor: Color,
    selectedLabelColor: Color,
    modifier: Modifier = Modifier,
    minHeight: Dp = 32.dp,
    horizontalPadding: Dp = 14.dp,
    fillDelayMillis: Long = 0L,
) {
    val fillLevel = remember { Animatable(if (selected) 1f else 0f) }
    val wavePhase = remember { Animatable(0f) }
    var initialized by remember { mutableStateOf(false) }

    LaunchedEffect(selected) {
        if (!initialized) {
            initialized = true
            fillLevel.snapTo(if (selected) 1f else 0f)
            return@LaunchedEffect
        }
        if (fillDelayMillis > 0L) {
            delay(fillDelayMillis)
        }
        coroutineScope {
            launch {
                fillLevel.animateTo(
                    targetValue = if (selected) 1f else 0f,
                    animationSpec = tween(
                        durationMillis = if (selected) 480 else 420,
                        easing = FastOutSlowInEasing,
                    ),
                )
            }
            launch {
                wavePhase.snapTo(0f)
                wavePhase.animateTo(
                    targetValue = (2.0 * PI * 2.4).toFloat(),
                    animationSpec = tween(durationMillis = 520, easing = LinearEasing),
                )
            }
        }
    }

    val level = fillLevel.value.coerceIn(0f, 1f)
    val phase = wavePhase.value
    val textColor = lerp(unselectedLabelColor, selectedLabelColor, level)
    val shape = RoundedCornerShape(EBookTheme.radius.pill)
    val wavePathFront = remember { Path() }
    val wavePathBack = remember { Path() }
    val crestPath = remember { Path() }

    Box(
        modifier = modifier
            .defaultMinSize(minHeight = minHeight)
            .clip(shape)
            .background(unselectedContainerColor)
            .drawBehind {
                if (level <= 0.005f) return@drawBehind
                if (level >= 0.995f) {
                    drawRect(color = selectedContainerColor)
                    return@drawBehind
                }

                val w = size.width
                val h = size.height
                val surfaceY = h * (1f - level)
                // 波幅随液面高度呈正弦包络：起止平稳、升降中段最灵动
                val amp = (sin(level * PI).toFloat() * 4.2.dp.toPx()).coerceAtLeast(0f)
                val step = 3f

                // 后层半透明波浪
                wavePathBack.reset()
                wavePathBack.moveTo(0f, h)
                var x = 0f
                while (x <= w) {
                    val norm = x / w.coerceAtLeast(1f)
                    val wy = surfaceY + sin(norm * 2.2f * PI.toFloat() + phase + 1.6f) * amp * 0.78f
                    wavePathBack.lineTo(x, wy)
                    x += step
                }
                wavePathBack.lineTo(w, h)
                wavePathBack.close()
                drawPath(path = wavePathBack, color = selectedContainerColor.copy(alpha = 0.52f))

                // 前层主液面与极细光泽液缘
                wavePathFront.reset()
                crestPath.reset()
                wavePathFront.moveTo(0f, h)
                x = 0f
                var first = true
                while (x <= w) {
                    val norm = x / w.coerceAtLeast(1f)
                    val wy = surfaceY + sin(norm * 2.8f * PI.toFloat() - phase) * amp
                    wavePathFront.lineTo(x, wy)
                    if (first) {
                        crestPath.moveTo(x, wy)
                        first = false
                    } else {
                        crestPath.lineTo(x, wy)
                    }
                    x += step
                }
                wavePathFront.lineTo(w, h)
                wavePathFront.close()
                drawPath(path = wavePathFront, color = selectedContainerColor)
                drawPath(
                    path = crestPath,
                    color = Color.White.copy(alpha = 0.28f),
                    style = Stroke(width = 1.dp.toPx()),
                )
            }
            .clickable(onClick = onClick)
            .padding(horizontal = horizontalPadding, vertical = 6.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            fontSize = 13.sp,
            fontWeight = if (level > 0.5f) FontWeight.SemiBold else FontWeight.Normal,
            color = textColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

private data class DropletSpec(
    val delay: Float,
    val duration: Float,
    val yRatio: Float,
    val radiusDp: Float,
    val arcAmpDp: Float,
)

private val segmentedDroplets = listOf(
    DropletSpec(delay = 0.02f, duration = 0.50f, yRatio = 0.50f, radiusDp = 4.6f, arcAmpDp = -2.2f),
    DropletSpec(delay = 0.07f, duration = 0.46f, yRatio = 0.34f, radiusDp = 2.8f, arcAmpDp = -4.2f),
    DropletSpec(delay = 0.11f, duration = 0.48f, yRatio = 0.68f, radiusDp = 3.1f, arcAmpDp = 3.8f),
    DropletSpec(delay = 0.16f, duration = 0.52f, yRatio = 0.48f, radiusDp = 4.0f, arcAmpDp = 1.6f),
    DropletSpec(delay = 0.21f, duration = 0.44f, yRatio = 0.28f, radiusDp = 2.3f, arcAmpDp = -3.4f),
    DropletSpec(delay = 0.26f, duration = 0.48f, yRatio = 0.72f, radiusDp = 2.5f, arcAmpDp = 2.9f),
    DropletSpec(delay = 0.30f, duration = 0.48f, yRatio = 0.52f, radiusDp = 3.6f, arcAmpDp = -1.4f),
    DropletSpec(delay = 0.34f, duration = 0.46f, yRatio = 0.40f, radiusDp = 2.1f, arcAmpDp = 2.4f),
    DropletSpec(delay = 0.38f, duration = 0.44f, yRatio = 0.62f, radiusDp = 2.7f, arcAmpDp = -2.8f),
)

/**
 * 多液滴流向分段胶囊切换器（用于书籍详情「标签 | 关键词」、「相关 | 推荐」）。
 *
 * 切换时原选中项如液池般收缩倾倒，9 颗错峰微拉长的液滴沿弧线飞流向目标项并在目标侧汇聚铺满。
 */
@Composable
fun LiquidDropletSegmentedPill(
    firstLabel: String,
    secondLabel: String,
    isSecondSelected: Boolean,
    onSelectSecond: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    val haptic = LocalHapticFeedback.current
    val flowProgress = remember { Animatable(1f) }
    var flowDir by remember { mutableIntStateOf(1) }
    var prevSelected by remember { mutableStateOf(isSecondSelected) }

    LaunchedEffect(isSecondSelected) {
        if (isSecondSelected != prevSelected) {
            flowDir = if (isSecondSelected) 1 else -1
            prevSelected = isSecondSelected
            flowProgress.snapTo(0f)
            flowProgress.animateTo(
                targetValue = 1f,
                animationSpec = tween(durationMillis = 820, easing = FastOutSlowInEasing),
            )
        }
    }

    val p = flowProgress.value.coerceIn(0f, 1f)
    val surfaceColor = EBookTheme.colors.surfacePrimary
    val dividerColor = EBookTheme.colors.divider
    val accentTint = lerp(EBookTheme.colors.accent, surfaceColor, 0.38f)

    val firstTextColor by animateColorAsState(
        targetValue = if (!isSecondSelected) EBookTheme.colors.textPrimary else EBookTheme.colors.textSecondary,
        animationSpec = tween(320),
        label = "liquid_pill_first_text",
    )
    val secondTextColor by animateColorAsState(
        targetValue = if (isSecondSelected) EBookTheme.colors.textPrimary else EBookTheme.colors.textSecondary,
        animationSpec = tween(320),
        label = "liquid_pill_second_text",
    )

    Box(
        modifier = modifier
            .clip(RoundedCornerShape(EBookTheme.radius.pill))
            .background(EBookTheme.colors.surfaceElevated)
            .padding(3.dp),
    ) {
        Row(
            modifier = Modifier
                .width(IntrinsicSize.Max)
                .widthIn(min = 108.dp)
                .drawBehind {
                    val halfW = size.width / 2f
                    val h = size.height
                    val corner = CornerRadius(h / 2f, h / 2f)

                    if (p >= 0.995f) {
                        val activeLeft = if (isSecondSelected) halfW else 0f
                        drawRoundRect(
                            color = surfaceColor,
                            topLeft = Offset(activeLeft, 0f),
                            size = Size(halfW, h),
                            cornerRadius = corner,
                        )
                        drawRoundRect(
                            color = dividerColor,
                            topLeft = Offset(activeLeft, 0f),
                            size = Size(halfW, h),
                            cornerRadius = corner,
                            style = Stroke(width = 0.6.dp.toPx()),
                        )
                        return@drawBehind
                    }

                    // 1. 原选中侧倾倒收缩
                    val drain = (1f - (p / 0.52f)).coerceIn(0f, 1f)
                    if (drain > 0.02f) {
                        val srcW = halfW * drain
                        val srcLeft = if (flowDir > 0) halfW - srcW else halfW
                        drawRoundRect(
                            color = surfaceColor.copy(alpha = 0.45f + 0.55f * drain),
                            topLeft = Offset(srcLeft, h * 0.08f * (1f - drain)),
                            size = Size(srcW, h * (1f - 0.16f * (1f - drain))),
                            cornerRadius = corner,
                        )
                    }

                    // 2. 目标侧汇聚充盈
                    val fillRaw = ((p - 0.34f) / 0.66f).coerceIn(0f, 1f)
                    val fill = 1f - (1f - fillRaw) * (1f - fillRaw)
                    if (fill > 0.02f) {
                        val dstW = halfW * fill
                        val dstLeft = if (flowDir > 0) halfW else halfW - dstW
                        drawRoundRect(
                            color = surfaceColor.copy(alpha = 0.5f + 0.5f * fill),
                            topLeft = Offset(dstLeft, h * 0.06f * (1f - fill)),
                            size = Size(dstW, h * (1f - 0.12f * (1f - fill))),
                            cornerRadius = corner,
                        )
                    }

                    // 3. 9 颗错峰流向目标侧的液滴
                    val srcPourX = if (flowDir > 0) halfW * 0.55f else halfW * 1.45f
                    val dstReceiveX = if (flowDir > 0) halfW * 1.45f else halfW * 0.55f

                    for (d in segmentedDroplets) {
                        val localT = ((p - d.delay) / d.duration).coerceIn(0f, 1f)
                        if (localT <= 0f || localT >= 1f) continue
                        val easedT = localT * localT * (3f - 2f * localT)
                        val x = srcPourX + (dstReceiveX - srcPourX) * easedT
                        val y = h * d.yRatio + sin(easedT * PI).toFloat() * d.arcAmpDp.dp.toPx()
                        val r = d.radiusDp.dp.toPx()
                        val vel = 6f * localT * (1f - localT) // 中途拉长
                        val rx = r * (1f + 0.55f * vel)
                        val ry = r * (1f - 0.25f * vel)

                        drawOval(
                            color = accentTint.copy(alpha = 0.55f),
                            topLeft = Offset(x - rx - 0.6.dp.toPx(), y - ry - 0.6.dp.toPx()),
                            size = Size((rx + 0.6.dp.toPx()) * 2f, (ry + 0.6.dp.toPx()) * 2f),
                        )
                        drawOval(
                            color = surfaceColor.copy(alpha = 0.94f),
                            topLeft = Offset(x - rx, y - ry),
                            size = Size(rx * 2f, ry * 2f),
                        )
                    }
                },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(EBookTheme.radius.pill))
                    .clickable {
                        if (isSecondSelected) {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onSelectSecond(false)
                        }
                    }
                    .padding(horizontal = 12.dp, vertical = 4.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = firstLabel,
                    fontSize = 12.sp,
                    fontWeight = if (!isSecondSelected) FontWeight.SemiBold else FontWeight.Normal,
                    color = firstTextColor,
                    maxLines = 1,
                    textAlign = TextAlign.Center,
                )
            }
            Box(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(EBookTheme.radius.pill))
                    .clickable {
                        if (!isSecondSelected) {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onSelectSecond(true)
                        }
                    }
                    .padding(horizontal = 12.dp, vertical = 4.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = secondLabel,
                    fontSize = 12.sp,
                    fontWeight = if (isSecondSelected) FontWeight.SemiBold else FontWeight.Normal,
                    color = secondTextColor,
                    maxLines = 1,
                    textAlign = TextAlign.Center,
                )
            }
        }
    }
}

/**
 * FlowRow 2D FLIP 平滑飞移容器：
 * 当子项在父级 FlowRow 中因排序或换行发生位置变化时，通过 `onPlaced` 计算相对位移并在 GPU 层平滑滑向新位置
 * （基于 `positionInParent`，页面滚动不会误触发动画）。
 */
@Composable
fun AnimatedFlowItem(
    itemKey: Any,
    modifier: Modifier = Modifier,
    durationMillis: Int = 280,
    content: @Composable () -> Unit,
) {
    var lastPos by remember(itemKey) { mutableStateOf<IntOffset?>(null) }
    val animOffset = remember(itemKey) { Animatable(IntOffset.Zero, IntOffset.VectorConverter) }
    val scope = rememberCoroutineScope()

    Box(
        modifier = modifier
            .onPlaced { coordinates ->
                val newPos = coordinates.positionInParent().round()
                val prevPos = lastPos
                if (prevPos != null && prevPos != newPos) {
                    val currentVisual = prevPos + animOffset.value
                    val delta = currentVisual - newPos
                    lastPos = newPos
                    scope.launch {
                        animOffset.snapTo(delta)
                        animOffset.animateTo(
                            targetValue = IntOffset.Zero,
                            animationSpec = tween(durationMillis = durationMillis, easing = FastOutSlowInEasing),
                        )
                    }
                } else {
                    lastPos = newPos
                }
            }
            .graphicsLayer {
                translationX = animOffset.value.x.toFloat()
                translationY = animOffset.value.y.toFloat()
            },
    ) {
        content()
    }
}
