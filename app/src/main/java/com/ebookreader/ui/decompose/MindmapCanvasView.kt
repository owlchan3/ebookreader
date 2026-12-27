package com.ebookreader.ui.decompose

import android.graphics.Paint
import android.graphics.Typeface
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CenterFocusStrong
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.FileDownload
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.UnfoldLess
import androidx.compose.material.icons.filled.UnfoldMore
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ebookreader.domain.decompose.MindmapLayoutEngine
import com.ebookreader.domain.model.OutlineNode
import com.ebookreader.ui.theme.EBookTheme

private const val MIN_LOGICAL_ZOOM = 0.12f
private const val MAX_LOGICAL_ZOOM = 5.0f

/**
 * 全景导图与导出态：支持按屏幕密度自适应的双指缩放（12%–500%）、自由平移、双击放大、
 * 点击折叠/选中节点跳转原文的 Canvas 思维导图。
 *
 * 严格使用 `clipToBounds()` 裁剪绘制区域，防止平移/缩放越界遮挡上方视图切换栏与顶栏。
 */
@Composable
fun MindmapCanvasView(
    root: OutlineNode,
    collapsedIds: Set<String>,
    onToggleCollapse: (String) -> Unit,
    onExpandAll: () -> Unit,
    onCollapseToVolumes: () -> Unit,
    onJumpToChapter: (String) -> Unit,
    onOpenExport: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val layout = remember(root, collapsedIds) {
        MindmapLayoutEngine.layout(root, collapsedIds = collapsedIds)
    }

    // 按屏幕密度将逻辑单位映射到真实 dp/sp：100% 即清晰可读字号（13-15.5sp），最高可放至 500%
    val density = LocalDensity.current.density.coerceAtLeast(1f)
    val minScalePx = MIN_LOGICAL_ZOOM * density
    val maxScalePx = MAX_LOGICAL_ZOOM * density

    var viewportSize by remember { mutableStateOf(IntSize.Zero) }
    var scalePx by remember(density) { mutableFloatStateOf(0.85f * density) }
    var offset by remember { mutableStateOf(Offset.Zero) }
    var initializedFit by remember { mutableStateOf(false) }
    var selectedNode by remember { mutableStateOf<MindmapLayoutEngine.PositionedNode?>(null) }

    fun applyZoomAround(anchor: Offset, factor: Float) {
        val oldScale = scalePx
        val newScale = (oldScale * factor).coerceIn(minScalePx, maxScalePx)
        val ratio = newScale / oldScale
        offset = Offset(
            x = anchor.x - (anchor.x - offset.x) * ratio,
            y = anchor.y - (anchor.y - offset.y) * ratio,
        )
        scalePx = newScale
    }

    fun fitToViewport() {
        if (viewportSize.width <= 0 || viewportSize.height <= 0) return
        val sx = (viewportSize.width * 0.92f) / layout.contentWidth.coerceAtLeast(1f)
        val sy = (viewportSize.height * 0.84f) / layout.contentHeight.coerceAtLeast(1f)
        val targetScale = minOf(sx, sy).coerceIn(minScalePx, 1.35f * density)
        scalePx = targetScale
        val scaledW = layout.contentWidth * targetScale
        val scaledH = layout.contentHeight * targetScale
        offset = Offset(
            x = ((viewportSize.width - scaledW) / 2f).coerceAtLeast(16f),
            y = ((viewportSize.height - scaledH) / 2f).coerceAtLeast(28f),
        )
    }

    LaunchedEffect(viewportSize, layout.nodes.size) {
        if (!initializedFit && viewportSize.width > 0 && viewportSize.height > 0) {
            fitToViewport()
            initializedFit = true
        }
    }

    val surfaceColor = EBookTheme.colors.surfacePrimary
    val bgColor = EBookTheme.colors.background
    val inkPrimaryArgb = EBookTheme.colors.textPrimary.toArgb()
    val inkSecondaryArgb = EBookTheme.colors.textSecondary.toArgb()
    val selectedBorderColor = EBookTheme.colors.accent
    val haptic = LocalHapticFeedback.current

    val titlePaint = remember {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
    }
    val summaryPaint = remember {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = 11.5f
        }
    }
    val badgePaint = remember {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = 10.5f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            color = android.graphics.Color.WHITE
            textAlign = Paint.Align.CENTER
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .clipToBounds()
            .background(bgColor)
            .onSizeChanged { viewportSize = it },
    ) {
        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .clipToBounds()
                .pointerInput(layout, density) {
                    detectTransformGestures { centroid, pan, zoom, _ ->
                        val oldScale = scalePx
                        val newScale = (oldScale * zoom).coerceIn(minScalePx, maxScalePx)
                        val scaleRatio = newScale / oldScale
                        offset = Offset(
                            x = centroid.x - (centroid.x - offset.x) * scaleRatio + pan.x,
                            y = centroid.y - (centroid.y - offset.y) * scaleRatio + pan.y,
                        )
                        scalePx = newScale
                    }
                }
                .pointerInput(layout, density) {
                    detectTapGestures(
                        onDoubleTap = { tapOffset ->
                            val currentLogical = scalePx / density
                            if (currentLogical < 1.35f) {
                                applyZoomAround(tapOffset, (1.6f * density) / scalePx)
                            } else {
                                fitToViewport()
                            }
                        },
                        onTap = { tapOffset ->
                            val canvasX = (tapOffset.x - offset.x) / scalePx
                            val canvasY = (tapOffset.y - offset.y) / scalePx
                            val hit = layout.hitTest(canvasX, canvasY)
                            if (hit != null) {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            }
                            selectedNode = hit
                        },
                    )
                },
        ) {
            withTransform({
                translate(left = offset.x, top = offset.y)
                scale(scaleX = scalePx, scaleY = scalePx, pivot = Offset.Zero)
            }) {
                // 1. 贝塞尔连线
                val path = Path()
                for (edge in layout.edges) {
                    path.reset()
                    path.moveTo(edge.startX, edge.startY)
                    path.cubicTo(edge.c1X, edge.c1Y, edge.c2X, edge.c2Y, edge.endX, edge.endY)
                    drawPath(
                        path = path,
                        color = MindmapPalette.branchColor(edge.branchIndex).copy(alpha = 0.72f),
                        style = Stroke(width = 2.4f, cap = StrokeCap.Round),
                    )
                }

                // 2. 节点卡片 + 文字
                for (node in layout.nodes) {
                    val branchColor = MindmapPalette.branchColor(node.branchIndex)
                    val isSelected = selectedNode?.id == node.id
                    val corner = if (node.depth == 0) 14f else 10f

                    if (node.depth == 0) {
                        drawRoundRect(
                            color = MindmapPalette.ROOT_ACCENT,
                            topLeft = Offset(node.x, node.y),
                            size = Size(node.width, node.height),
                            cornerRadius = CornerRadius(corner, corner),
                        )
                    } else {
                        drawRoundRect(
                            color = surfaceColor,
                            topLeft = Offset(node.x, node.y),
                            size = Size(node.width, node.height),
                            cornerRadius = CornerRadius(corner, corner),
                        )
                        drawRoundRect(
                            color = if (isSelected) selectedBorderColor else branchColor.copy(alpha = if (node.depth == 1) 0.85f else 0.50f),
                            topLeft = Offset(node.x, node.y),
                            size = Size(node.width, node.height),
                            cornerRadius = CornerRadius(corner, corner),
                            style = Stroke(width = if (isSelected) 2.8f else if (node.depth == 1) 1.8f else 1.1f),
                        )
                        drawRoundRect(
                            color = branchColor,
                            topLeft = Offset(node.x, node.y + 6f),
                            size = Size(4.5f, (node.height - 12f).coerceAtLeast(8f)),
                            cornerRadius = CornerRadius(3f, 3f),
                        )
                    }

                    val nc = drawContext.canvas.nativeCanvas
                    val textX = node.x + 15f
                    var cursorY = node.y + 12f + 16f
                    titlePaint.textSize = when (node.depth) {
                        0 -> 15.5f
                        1 -> 13.8f
                        else -> 13f
                    }
                    titlePaint.color = if (node.depth == 0) android.graphics.Color.WHITE else inkPrimaryArgb
                    for (line in node.titleLines) {
                        nc.drawText(line, textX, cursorY, titlePaint)
                        cursorY += 22f
                    }
                    if (node.summaryLines.isNotEmpty()) {
                        cursorY += 2f
                        summaryPaint.color = if (node.depth == 0) 0xFFF5E9E2.toInt() else inkSecondaryArgb
                        for (line in node.summaryLines) {
                            nc.drawText(line, textX, cursorY, summaryPaint)
                            cursorY += 18f
                        }
                    }

                    if (node.isCollapsed && node.hiddenChildCount > 0) {
                        val badgeCenter = Offset(node.rightX + 2f, node.centerY)
                        drawCircle(color = branchColor, radius = 12f, center = badgeCenter)
                        nc.drawText("+${node.hiddenChildCount}", badgeCenter.x, badgeCenter.y + 4f, badgePaint)
                    }
                }
            }
        }

        // 左上角轻提示（以真实屏幕字号百分比展示）
        val displayPercent = ((scalePx / density) * 100f).toInt()
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = EBookTheme.colors.surfacePrimary.copy(alpha = 0.92f),
            border = BorderStroke(0.75.dp, EBookTheme.colors.divider),
            modifier = Modifier.align(Alignment.TopStart).padding(12.dp),
        ) {
            Text(
                text = "缩放 $displayPercent% · 双击放大 / 点击节点跳章",
                fontSize = 11.sp,
                color = EBookTheme.colors.textSecondary,
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
            )
        }

        // 右下角紧凑控制工具条（以视口中心为缩放锚点）
        val viewportCenter = Offset(viewportSize.width / 2f, viewportSize.height / 2f)
        Surface(
            shape = RoundedCornerShape(22.dp),
            color = EBookTheme.colors.surfacePrimary.copy(alpha = 0.95f),
            border = BorderStroke(0.75.dp, EBookTheme.colors.divider),
            modifier = Modifier.align(Alignment.BottomEnd).padding(14.dp),
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = { applyZoomAround(viewportCenter, 0.75f) }, modifier = Modifier.size(36.dp)) {
                    Icon(Icons.Default.Remove, "缩小", Modifier.size(18.dp))
                }
                IconButton(onClick = { applyZoomAround(viewportCenter, 1.35f) }, modifier = Modifier.size(36.dp)) {
                    Icon(Icons.Default.Add, "放大", Modifier.size(18.dp))
                }
                IconButton(onClick = { fitToViewport() }, modifier = Modifier.size(36.dp)) {
                    Icon(Icons.Default.CenterFocusStrong, "适配全屏", Modifier.size(18.dp))
                }
                IconButton(
                    onClick = {
                        if (collapsedIds.isEmpty()) onCollapseToVolumes() else onExpandAll()
                        initializedFit = false
                    },
                    modifier = Modifier.size(36.dp),
                ) {
                    Icon(
                        if (collapsedIds.isEmpty()) Icons.Default.UnfoldLess else Icons.Default.UnfoldMore,
                        if (collapsedIds.isEmpty()) "折叠至卷纲" else "全部展开",
                        Modifier.size(18.dp),
                    )
                }
                IconButton(onClick = onOpenExport, modifier = Modifier.size(36.dp)) {
                    Icon(Icons.Default.FileDownload, "导出导图", Modifier.size(18.dp), tint = MaterialTheme.colorScheme.primary)
                }
            }
        }

        // 选中节点底部详情浮卡（平滑滑入/淡出）
        var lastSelectedNode by remember { mutableStateOf<MindmapLayoutEngine.PositionedNode?>(null) }
        if (selectedNode != null) {
            lastSelectedNode = selectedNode
        }
        AnimatedVisibility(
            visible = selectedNode != null,
            enter = slideInVertically(tween(220, easing = FastOutSlowInEasing)) { it / 2 } + fadeIn(tween(180)),
            exit = slideOutVertically(tween(180, easing = FastOutSlowInEasing)) { it / 2 } + fadeOut(tween(140)),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(start = 14.dp, end = 14.dp, bottom = 64.dp)
                .fillMaxWidth(),
        ) {
            val active = selectedNode ?: lastSelectedNode ?: return@AnimatedVisibility
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = EBookTheme.colors.surfacePrimary.copy(alpha = 0.98f),
                border = BorderStroke(1.dp, MindmapPalette.branchColor(active.branchIndex).copy(alpha = 0.65f)),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(Modifier.padding(14.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = active.node.title,
                            fontSize = 14.5.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.weight(1f),
                        )
                        IconButton(onClick = { selectedNode = null }, modifier = Modifier.size(28.dp)) {
                            Icon(Icons.Default.Close, "关闭", Modifier.size(16.dp))
                        }
                    }
                    if (active.node.summary.isNotBlank()) {
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = active.node.summary,
                            fontSize = 12.5.sp,
                            lineHeight = 18.sp,
                            color = EBookTheme.colors.textSecondary,
                        )
                    }
                    Spacer(Modifier.height(10.dp))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                        if (active.hasChildren && active.depth > 0) {
                            OutlinedButton(
                                onClick = {
                                    onToggleCollapse(active.id)
                                    selectedNode = null
                                },
                            ) {
                                Text(if (active.isCollapsed) "展开子节点 (+${active.hiddenChildCount})" else "折叠本分支", fontSize = 12.sp)
                            }
                            Spacer(Modifier.width(8.dp))
                        }
                        if (active.depth > 0) {
                            Button(
                                onClick = {
                                    onJumpToChapter(active.node.title)
                                    selectedNode = null
                                },
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = EBookTheme.colors.accent,
                                    contentColor = EBookTheme.colors.onAccent,
                                ),
                            ) {
                                Icon(Icons.AutoMirrored.Filled.MenuBook, null, Modifier.size(15.dp))
                                Spacer(Modifier.width(5.dp))
                                Text("跳回本章阅读", fontSize = 12.sp)
                            }
                        }
                    }
                }
            }
        }
    }
}
