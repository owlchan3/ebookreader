package com.ebookreader.ui.common

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ebookreader.ui.navigation.BottomNavItem
import com.ebookreader.ui.theme.EBookTheme

/**
 * 1999 复古杂志刊头式紧凑顶栏（高度 50.dp，消除原生 TopAppBar 64.dp 的空旷感）。
 *
 * @param title 衬线体主标题
 * @param archiveCode 可选全大写字距拉开英文档案副标（如 `ARCHIVE`、`CATALOGUE`、`ATELIER`）
 */
@Composable
fun EditorialTopBar(
    title: String,
    archiveCode: String? = null,
    containerColor: Color = EBookTheme.colors.background,
    showBottomRule: Boolean = false,
    navigationIcon: (@Composable () -> Unit)? = null,
    actions: @Composable RowScope.() -> Unit = {},
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(containerColor),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(50.dp)
                .padding(
                    start = if (navigationIcon != null) 4.dp else EBookTheme.spacing.lg,
                    end = 6.dp,
                ),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (navigationIcon != null) {
                navigationIcon()
                Spacer(Modifier.width(2.dp))
            }
            Row(
                modifier = Modifier.weight(1f),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = title,
                    fontFamily = EBookTheme.typography.bookTitleFamily,
                    fontSize = 19.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 0.5.sp,
                    color = EBookTheme.colors.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (!archiveCode.isNullOrBlank()) {
                    Box(
                        modifier = Modifier
                            .padding(horizontal = 9.dp)
                            .width(0.8.dp)
                            .height(14.dp)
                            .background(EBookTheme.colors.accent.copy(alpha = 0.45f)),
                    )
                    Text(
                        text = archiveCode.lowercase().replaceFirstChar { it.uppercase() },
                        fontFamily = FontFamily.Cursive,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Normal,
                        letterSpacing = 0.5.sp,
                        color = EBookTheme.colors.accent.copy(alpha = 0.82f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                content = actions,
            )
        }
        if (showBottomRule) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(0.5.dp)
                    .background(EBookTheme.colors.divider),
            )
        }
    }
}

/**
 * Art Deco 装饰艺术细丝线分割器：两侧渐隐古铜细线 + 中央微型空心菱形印记 ◇。
 */
@Composable
fun ArcaneDivider(modifier: Modifier = Modifier) {
    val lineColor = EBookTheme.colors.divider
    val diamondColor = EBookTheme.colors.accent.copy(alpha = 0.55f)
    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(10.dp),
    ) {
        val midY = size.height / 2f
        val midX = size.width / 2f
        val r = 3.2.dp.toPx()
        val gap = 7.dp.toPx()

        drawLine(
            brush = Brush.horizontalGradient(
                colors = listOf(Color.Transparent, lineColor, diamondColor.copy(alpha = 0.35f)),
                startX = 0f,
                endX = midX - gap,
            ),
            start = Offset(0f, midY),
            end = Offset(midX - gap, midY),
            strokeWidth = 0.75.dp.toPx(),
        )
        drawLine(
            brush = Brush.horizontalGradient(
                colors = listOf(diamondColor.copy(alpha = 0.35f), lineColor, Color.Transparent),
                startX = midX + gap,
                endX = size.width,
            ),
            start = Offset(midX + gap, midY),
            end = Offset(size.width, midY),
            strokeWidth = 0.75.dp.toPx(),
        )

        val diamond = Path().apply {
            moveTo(midX, midY - r)
            lineTo(midX + r, midY)
            lineTo(midX, midY + r)
            lineTo(midX - r, midY)
            close()
        }
        drawPath(diamond, color = diamondColor, style = Stroke(width = 0.9.dp.toPx()))
    }
}

/**
 * 1999 馆藏风格底部导航栏：
 * 去除原生 Material 3 臃肿的椭圆药丸选中色块，改用极细古铜顶边线 + 选中项顶部菱形星芒指示器 + 细线几何图标。
 */
@Composable
fun EditorialBottomBar(
    items: List<BottomNavItem>,
    currentRoute: String?,
    onSelect: (BottomNavItem) -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(EBookTheme.colors.surfacePrimary)
            .windowInsetsPadding(WindowInsets.navigationBars),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(0.6.dp)
                .background(EBookTheme.colors.divider),
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(58.dp),
            horizontalArrangement = Arrangement.SpaceAround,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val haptic = LocalHapticFeedback.current
            items.forEach { item ->
                val selected = currentRoute == item.route
                var drawTrigger by remember(item.route) { mutableIntStateOf(0) }
                var wasSelected by remember(item.route) { mutableStateOf(selected) }
                val drawProgress = remember(item.route) { Animatable(1f) }

                LaunchedEffect(selected) {
                    if (selected && !wasSelected) {
                        drawTrigger++
                    }
                    wasSelected = selected
                }
                LaunchedEffect(drawTrigger) {
                    if (drawTrigger > 0) {
                        drawProgress.snapTo(0f)
                        drawProgress.animateTo(
                            targetValue = 1f,
                            animationSpec = tween(durationMillis = 440, easing = FastOutSlowInEasing),
                        )
                    }
                }

                val tint by animateColorAsState(
                    targetValue = if (selected) EBookTheme.colors.accent else EBookTheme.colors.textTertiary,
                    animationSpec = tween(200),
                    label = "nav_tint",
                )
                val labelColor by animateColorAsState(
                    targetValue = if (selected) EBookTheme.colors.textPrimary else EBookTheme.colors.textTertiary,
                    animationSpec = tween(200),
                    label = "nav_label",
                )
                val diamondScale by animateFloatAsState(
                    targetValue = if (selected) 1f else 0f,
                    animationSpec = spring(
                        dampingRatio = Spring.DampingRatioMediumBouncy,
                        stiffness = Spring.StiffnessMedium,
                    ),
                    label = "nav_diamond_scale",
                )
                val diamondRotation by animateFloatAsState(
                    targetValue = if (selected) 0f else -45f,
                    animationSpec = tween(260, easing = FastOutSlowInEasing),
                    label = "nav_diamond_rot",
                )

                Column(
                    modifier = Modifier
                        .weight(1f)
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                drawTrigger++
                                onSelect(item)
                            },
                        )
                        .padding(vertical = 4.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    // 顶部微型实心菱形指示点（选中时旋入缩放绽放）
                    val accentColor = EBookTheme.colors.accent
                    Canvas(
                        modifier = Modifier
                            .size(6.dp)
                            .graphicsLayer {
                                scaleX = diamondScale
                                scaleY = diamondScale
                                rotationZ = diamondRotation
                            },
                    ) {
                        if (diamondScale > 0.02f) {
                            val r = size.minDimension / 2f
                            val p = Path().apply {
                                moveTo(r, 0f)
                                lineTo(r * 2f, r)
                                lineTo(r, r * 2f)
                                lineTo(0f, r)
                                close()
                            }
                            drawPath(p, color = accentColor)
                        }
                    }
                    Spacer(Modifier.height(2.dp))
                    AnimatedArcaneNavIcon(
                        route = item.route,
                        progress = drawProgress.value,
                        color = tint,
                        fallbackIcon = if (selected) item.selectedIcon else item.unselectedIcon,
                        modifier = Modifier.size(21.dp),
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = item.label,
                        fontFamily = EBookTheme.typography.bookTitleFamily,
                        fontSize = 11.sp,
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                        letterSpacing = 0.8.sp,
                        color = labelColor,
                    )
                }
            }
        }
    }
}
