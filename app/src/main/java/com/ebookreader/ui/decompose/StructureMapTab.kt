package com.ebookreader.ui.decompose

import android.graphics.Paint
import android.graphics.Typeface
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ebookreader.domain.decompose.AnalysisExporter
import com.ebookreader.domain.decompose.StructureLayoutEngine
import com.ebookreader.domain.model.BookDecomposition
import com.ebookreader.domain.model.ChapterEntityLedger
import com.ebookreader.domain.model.DecomposedChapter
import com.ebookreader.domain.model.OutlineNode
import com.ebookreader.domain.model.StructureView
import com.ebookreader.domain.model.TreeDirection
import com.ebookreader.ui.common.ArcaneDivider
import com.ebookreader.ui.common.ArcaneIcons
import com.ebookreader.ui.common.LiquidDropletSegmentedPill
import com.ebookreader.ui.common.LiquidFillChip
import com.ebookreader.ui.common.VerticalScrollbar
import com.ebookreader.ui.common.computeLazyListScrollFraction
import com.ebookreader.ui.common.scrollLazyListToFraction
import com.ebookreader.ui.theme.EBookTheme
import kotlinx.coroutines.launch
import kotlin.math.min

@Immutable
private data class FlatOutlineRow(
    val id: String,
    val node: OutlineNode,
    val depth: Int,
    val branchIdx: Int,
    val hasChildren: Boolean,
    val isCollapsed: Boolean,
    val hiddenCount: Int,
)

/**
 * 「结构」视图：
 * - 支持多角度语义结构切换（主题脉络 / 因果推演 / 人物与概念 / 章节结构）及单章内部结构下钻；
 * - 支持「结构图」自由缩放画布与「大纲列表」虚拟化平铺大纲一键切换。
 */
@Composable
fun StructureMapTab(
    decomposition: BookDecomposition,
    bookTitle: String,
    entityLedger: List<ChapterEntityLedger>,
    chapterDrillTitle: String?,
    chapterDrillRoot: OutlineNode?,
    loadingChapterStructure: String?,
    onExitChapterDrill: () -> Unit,
    onOpenChapterStructure: (chapterIndex: Int, chapterTitle: String) -> Unit,
    onActiveTreeChanged: (label: String, root: OutlineNode, direction: TreeDirection) -> Unit,
    onJumpToChapter: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = EBookTheme.colors
    val branchPalette = AnalysisThemePalette.branchColors()

    val views: List<StructureView> = remember(decomposition, bookTitle, entityLedger) {
        AnalysisExporter.resolveStructureViews(decomposition, bookTitle, entityLedger)
    }
    var selectedViewKey by remember(decomposition.id) {
        mutableStateOf(views.firstOrNull()?.key ?: "main")
    }
    val currentView = remember(views, selectedViewKey) {
        views.firstOrNull { it.key == selectedViewKey } ?: views.first()
    }

    val isDrillingChapter = chapterDrillTitle != null && chapterDrillRoot != null
    val activeRoot = if (chapterDrillTitle != null && chapterDrillRoot != null) chapterDrillRoot else currentView.root
    val activeLabel = if (chapterDrillTitle != null && chapterDrillRoot != null) chapterDrillTitle else currentView.label

    var direction by remember(currentView.key, isDrillingChapter) {
        mutableStateOf(if (isDrillingChapter) TreeDirection.RIGHT else currentView.defaultDirection)
    }
    var showOutlineList by remember(decomposition.id) { mutableStateOf(false) }

    var collapsedIds by remember(activeRoot) {
        mutableStateOf(StructureLayoutEngine.initialCollapsedSet(activeRoot, maxVisible = 44))
    }
    var selectedNodeId by remember(activeRoot) { mutableStateOf<String?>(null) }

    LaunchedEffect(activeLabel, activeRoot, direction) {
        onActiveTreeChanged(activeLabel, activeRoot, direction)
    }

    Column(modifier = modifier.fillMaxSize()) {
        // 1. 单章下钻返回条 或 多角度视图切换条
        if (isDrillingChapter) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onExitChapterDrill)
                    .padding(horizontal = EBookTheme.spacing.lg, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    imageVector = ArcaneIcons.ChevronLeft,
                    contentDescription = "返回全书结构",
                    tint = colors.accent,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(Modifier.width(4.dp))
                Text(
                    text = "返回全书结构",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                    color = colors.accent,
                )
                Text(
                    text = "  ·  本章结构：$activeLabel",
                    fontSize = 13.sp,
                    color = colors.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
            }
        } else if (views.size > 1) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = EBookTheme.spacing.lg, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                views.forEach { v ->
                    LiquidFillChip(
                        label = v.label,
                        selected = v.key == currentView.key,
                        onClick = { selectedViewKey = v.key },
                        unselectedContainerColor = colors.surfacePrimary,
                        selectedContainerColor = colors.accentContainer,
                        unselectedLabelColor = colors.textSecondary,
                        selectedLabelColor = colors.onAccentContainer,
                        minHeight = 30.dp,
                        horizontalPadding = 12.dp,
                    )
                }
            }
        }

        // 2. 二级工具栏：结构图 / 大纲列表 + 方向与折叠控制
        var fitResetTick by remember { mutableStateOf(0) }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = EBookTheme.spacing.lg, vertical = 4.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            LiquidDropletSegmentedPill(
                firstLabel = "结构图",
                secondLabel = "大纲列表",
                isSecondSelected = showOutlineList,
                onSelectSecond = { showOutlineList = it },
            )

            Row(
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (!showOutlineList && activeRoot.children.size >= 2) {
                    val nextDir = if (direction == TreeDirection.BILATERAL) TreeDirection.RIGHT else TreeDirection.BILATERAL
                    Text(
                        text = direction.label,
                        fontSize = 12.sp,
                        color = colors.accent,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier.clickable {
                            direction = nextDir
                            fitResetTick++
                        },
                    )
                }

                val hasCollapsed = collapsedIds.isNotEmpty()
                Text(
                    text = if (hasCollapsed) "全部展开" else "收起深层",
                    fontSize = 12.sp,
                    color = colors.textSecondary,
                    modifier = Modifier.clickable {
                        collapsedIds = if (hasCollapsed) {
                            emptySet()
                        } else {
                            StructureLayoutEngine.collapsibleIds(activeRoot, minDepth = 2)
                                .ifEmpty { StructureLayoutEngine.collapsibleIds(activeRoot, minDepth = 1) }
                        }
                    },
                )

                if (!showOutlineList) {
                    Text(
                        text = "居中",
                        fontSize = 12.sp,
                        color = colors.textSecondary,
                        modifier = Modifier.clickable { fitResetTick++ },
                    )
                }
            }
        }

        Spacer(Modifier.height(4.dp))
        ArcaneDivider()

        // 3. 主体区域
        if (showOutlineList) {
            VirtualizedOutlineList(
                root = activeRoot,
                chapters = decomposition.chapters,
                branchPalette = branchPalette,
                collapsedIds = collapsedIds,
                loadingChapterStructure = loadingChapterStructure,
                isDrillingChapter = isDrillingChapter,
                onToggleCollapse = { id ->
                    collapsedIds = if (id in collapsedIds) collapsedIds - id else collapsedIds + id
                },
                onOpenChapterStructure = onOpenChapterStructure,
                onJumpToChapter = onJumpToChapter,
                modifier = Modifier.weight(1f).fillMaxWidth(),
            )
        } else {
            InteractiveStructureCanvas(
                root = activeRoot,
                direction = direction,
                collapsedIds = collapsedIds,
                selectedNodeId = selectedNodeId,
                fitResetKey = Triple(activeRoot, direction, fitResetTick),
                branchPalette = branchPalette,
                chapters = decomposition.chapters,
                loadingChapterStructure = loadingChapterStructure,
                isDrillingChapter = isDrillingChapter,
                onToggleCollapse = { id ->
                    collapsedIds = if (id in collapsedIds) collapsedIds - id else collapsedIds + id
                },
                onSelectNode = { selectedNodeId = it },
                onOpenChapterStructure = onOpenChapterStructure,
                onJumpToChapter = onJumpToChapter,
                modifier = Modifier.weight(1f).fillMaxWidth(),
            )
        }
    }
}

@Composable
private fun InteractiveStructureCanvas(
    root: OutlineNode,
    direction: TreeDirection,
    collapsedIds: Set<String>,
    selectedNodeId: String?,
    fitResetKey: Any,
    branchPalette: List<Color>,
    chapters: List<DecomposedChapter>,
    loadingChapterStructure: String?,
    isDrillingChapter: Boolean,
    onToggleCollapse: (String) -> Unit,
    onSelectNode: (String?) -> Unit,
    onOpenChapterStructure: (Int, String) -> Unit,
    onJumpToChapter: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = EBookTheme.colors
    val density = LocalDensity.current.density

    val layout = remember(root, collapsedIds, direction) {
        StructureLayoutEngine.compute(root = root, collapsedIds = collapsedIds, direction = direction)
    }

    var scale by remember { mutableFloatStateOf(1f) }
    var offsetX by remember { mutableFloatStateOf(0f) }
    var offsetY by remember { mutableFloatStateOf(0f) }

    Column(modifier = modifier) {
        BoxWithConstraints(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .clipToBounds(),
        ) {
            val viewW = constraints.maxWidth.toFloat().coerceAtLeast(1f)
            val viewH = constraints.maxHeight.toFloat().coerceAtLeast(1f)

            LaunchedEffect(fitResetKey, viewW, viewH) {
                val contentW = (layout.width * density).coerceAtLeast(1f)
                val contentH = (layout.height * density).coerceAtLeast(1f)
                val fit = min(viewW / contentW, viewH / contentH).coerceIn(0.42f, 1.08f)
                scale = fit
                val rootNode = layout.nodes.firstOrNull()
                if (rootNode != null && direction == TreeDirection.BILATERAL) {
                    offsetX = viewW / 2f - rootNode.centerX * density * fit
                    offsetY = (viewH / 2f - rootNode.centerY * density * fit)
                        .coerceIn(minOf(0f, viewH - contentH * fit), maxOf(24f, (viewH - contentH * fit) / 2f))
                } else {
                    offsetX = ((viewW - contentW * fit) / 2f).coerceAtLeast(18f)
                    offsetY = ((viewH - contentH * fit) / 2f).coerceAtLeast(18f)
                }
            }

            val latestLayout by rememberUpdatedState(layout)
            val latestScale by rememberUpdatedState(scale)
            val latestOffsetX by rememberUpdatedState(offsetX)
            val latestOffsetY by rememberUpdatedState(offsetY)
            val latestToggle by rememberUpdatedState(onToggleCollapse)
            val latestSelect by rememberUpdatedState(onSelectNode)

            val rootTextPaint = remember(colors.onAccent, density) {
                Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = colors.onAccent.toArgb()
                    textSize = 15.5f * density
                    typeface = Typeface.create(Typeface.SERIF, Typeface.BOLD)
                }
            }
            val branchTitlePaint = remember(colors.textPrimary, density) {
                Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = colors.textPrimary.toArgb()
                    textSize = 14f * density
                    typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
                }
            }
            val leafTitlePaint = remember(colors.textPrimary, density) {
                Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = colors.textPrimary.toArgb()
                    textSize = 13.5f * density
                    typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
                }
            }
            val summaryPaint = remember(colors.textSecondary, density) {
                Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = colors.textSecondary.toArgb()
                    textSize = 11.5f * density
                }
            }
            val rootSummaryPaint = remember(colors.onAccent, density) {
                Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = colors.onAccent.copy(alpha = 0.86f).toArgb()
                    textSize = 11.5f * density
                }
            }
            val tagPaint = remember(density) {
                Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    textSize = 10.2f * density
                    typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
                }
            }
            val badgeTextPaint = remember(density) {
                Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    textSize = 10f * density
                    textAlign = Paint.Align.CENTER
                    typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
                }
            }
            val curvePath = remember { Path() }

            Canvas(
                modifier = Modifier
                    .fillMaxSize()
                    .clipToBounds()
                    .pointerInput(Unit) {
                        detectTransformGestures { centroid, pan, zoom, _ ->
                            val oldScale = scale
                            val newScale = (oldScale * zoom).coerceIn(0.26f, 2.8f)
                            val factor = newScale / oldScale
                            offsetX = centroid.x - (centroid.x - offsetX) * factor + pan.x
                            offsetY = centroid.y - (centroid.y - offsetY) * factor + pan.y
                            scale = newScale
                        }
                    }
                    .pointerInput(Unit) {
                        detectTapGestures { pos ->
                            val s = (latestScale * density).coerceAtLeast(0.01f)
                            val lx = (pos.x - latestOffsetX) / s
                            val ly = (pos.y - latestOffsetY) / s
                            val badgeHit = latestLayout.hitTestBadge(lx, ly)
                            if (badgeHit != null) {
                                latestToggle(badgeHit.id)
                                return@detectTapGestures
                            }
                            val nodeHit = latestLayout.hitTestNode(lx, ly)
                            latestSelect(if (nodeHit?.id == selectedNodeId) null else nodeHit?.id)
                        }
                    },
            ) {
                val unit = density * scale
                val visLeft = -offsetX / unit
                val visTop = -offsetY / unit
                val visRight = (size.width - offsetX) / unit
                val visBottom = (size.height - offsetY) / unit

                fun sx(x: Float): Float = offsetX + x * unit
                fun sy(y: Float): Float = offsetY + y * unit

                // 1. 绘制三次贝塞尔分支曲线
                for (c in layout.curves) {
                    if (!c.intersects(visLeft, visTop, visRight, visBottom)) continue
                    val bColor = branchPalette[c.branchIndex.coerceAtLeast(0) % branchPalette.size]
                    val x1 = sx(c.startX)
                    val y1 = sy(c.startY)
                    val x2 = sx(c.endX)
                    val y2 = sy(c.endY)
                    val midX = x1 + (x2 - x1) * 0.48f
                    curvePath.reset()
                    curvePath.moveTo(x1, y1)
                    curvePath.cubicTo(midX, y1, midX, y2, x2, y2)
                    drawPath(
                        path = curvePath,
                        color = bColor.copy(alpha = 0.58f),
                        style = Stroke(width = (1.75f * unit).coerceIn(1.2f, 4.2f)),
                    )
                }

                // 2. 绘制节点（根节点实色胶囊、一级分支纸感卡片、深层节点无框底线排版）
                val metrics = StructureLayoutEngine.LayoutMetrics()
                for (n in layout.nodes) {
                    if (!n.intersects(visLeft, visTop, visRight, visBottom)) continue
                    val left = sx(n.x)
                    val top = sy(n.y)
                    val w = n.width * unit
                    val h = n.height * unit
                    val isSelected = n.id == selectedNodeId
                    val bColor = if (n.branchIndex >= 0) {
                        branchPalette[n.branchIndex % branchPalette.size]
                    } else {
                        colors.accent
                    }

                    when (n.depth) {
                        0 -> {
                            val r = 11f * unit
                            drawRoundRect(
                                color = colors.accent,
                                topLeft = Offset(left, top),
                                size = Size(w, h),
                                cornerRadius = CornerRadius(r, r),
                            )
                            if (isSelected) {
                                drawRoundRect(
                                    color = colors.onAccent,
                                    topLeft = Offset(left, top),
                                    size = Size(w, h),
                                    cornerRadius = CornerRadius(r, r),
                                    style = Stroke(width = 2f * unit),
                                )
                            }
                        }

                        1 -> {
                            val r = 8.5f * unit
                            drawRoundRect(
                                color = if (isSelected) colors.accentContainer else colors.surfacePrimary,
                                topLeft = Offset(left, top),
                                size = Size(w, h),
                                cornerRadius = CornerRadius(r, r),
                            )
                            drawRoundRect(
                                color = if (isSelected) bColor else bColor.copy(alpha = 0.45f),
                                topLeft = Offset(left, top),
                                size = Size(w, h),
                                cornerRadius = CornerRadius(r, r),
                                style = Stroke(width = (if (isSelected) 2f else 1.15f) * unit),
                            )
                        }

                        else -> {
                            if (isSelected) {
                                val r = 6f * unit
                                drawRoundRect(
                                    color = bColor.copy(alpha = 0.12f),
                                    topLeft = Offset(left, top),
                                    size = Size(w, h),
                                    cornerRadius = CornerRadius(r, r),
                                )
                            }
                            val uy = sy(n.underlineY)
                            drawLine(
                                color = bColor.copy(alpha = if (isSelected) 0.92f else 0.62f),
                                start = Offset(left, uy),
                                end = Offset(left + w, uy),
                                strokeWidth = (if (isSelected) 2.3f else 1.65f) * unit,
                            )
                        }
                    }

                    // 绘制文字（按 scale 动态字号以保持清晰）
                    drawContext.canvas.nativeCanvas.apply {
                        save()
                        clipRect(left, top, left + w, top + h)
                        var cursorY = top + metrics.padV * unit

                        if (n.tag.isNotEmpty() && n.depth > 0) {
                            tagPaint.color = bColor.toArgb()
                            tagPaint.textSize = 10.2f * unit
                            drawText(n.tag, left + metrics.padH * unit, cursorY + 11f * unit, tagPaint)
                            cursorY += metrics.tagHeight * unit
                        }

                        val tPaint = when (n.depth) {
                            0 -> rootTextPaint.also { it.textSize = 15.2f * unit }
                            1 -> branchTitlePaint.also { it.textSize = 13.8f * unit }
                            else -> leafTitlePaint.also { it.textSize = 13.2f * unit }
                        }
                        for (line in n.titleLines) {
                            drawText(line, left + metrics.padH * unit, cursorY + 15.5f * unit, tPaint)
                            cursorY += metrics.titleLineHeight * unit
                        }

                        if (n.summaryLines.isNotEmpty()) {
                            cursorY += 3.5f * unit
                            val sPaint = if (n.depth == 0) {
                                rootSummaryPaint.also { it.textSize = 11.4f * unit }
                            } else {
                                summaryPaint.also { it.textSize = 11.3f * unit }
                            }
                            for (line in n.summaryLines) {
                                drawText(line, left + metrics.padH * unit, cursorY + 12.5f * unit, sPaint)
                                cursorY += metrics.summaryLineHeight * unit
                            }
                        }
                        restore()
                    }

                    // 折叠/展开圆点徽章
                    if (n.depth > 0 && n.hasChildren) {
                        val bx = sx(n.badgeX)
                        val by = sy(n.badgeY)
                        val br = (if (n.isCollapsed) 10.5f else 8.5f) * unit
                        if (n.isCollapsed) {
                            drawCircle(color = bColor, radius = br, center = Offset(bx, by))
                            badgeTextPaint.color = colors.onAccent.toArgb()
                            badgeTextPaint.textSize = 9.5f * unit
                            val label = "+${n.hiddenCount.coerceAtMost(99)}"
                            drawContext.canvas.nativeCanvas.drawText(label, bx, by + 3.4f * unit, badgeTextPaint)
                        } else {
                            drawCircle(color = colors.surfacePrimary, radius = br, center = Offset(bx, by))
                            drawCircle(
                                color = bColor.copy(alpha = 0.72f),
                                radius = br,
                                center = Offset(bx, by),
                                style = Stroke(width = 1.2f * unit),
                            )
                            drawLine(
                                color = bColor,
                                start = Offset(bx - 3.6f * unit, by),
                                end = Offset(bx + 3.6f * unit, by),
                                strokeWidth = 1.4f * unit,
                            )
                        }
                    }
                }
            }
        }

        // 4. 选中节点底部详情栏（无套娃卡片，直接顶部分割线承载完整摘要与单章下钻/跳转）
        val selectedPlaced = remember(layout, selectedNodeId) {
            selectedNodeId?.let { id -> layout.nodes.firstOrNull { it.id == id } }
        }
        if (selectedPlaced != null) {
            SelectedStructureNodeBar(
                placed = selectedPlaced,
                chapters = chapters,
                isDrillingChapter = isDrillingChapter,
                loadingChapterStructure = loadingChapterStructure,
                onClose = { onSelectNode(null) },
                onOpenChapterStructure = onOpenChapterStructure,
                onJumpToChapter = onJumpToChapter,
            )
        }
    }
}

@Composable
private fun SelectedStructureNodeBar(
    placed: StructureLayoutEngine.PlacedTreeNode,
    chapters: List<DecomposedChapter>,
    isDrillingChapter: Boolean,
    loadingChapterStructure: String?,
    onClose: () -> Unit,
    onOpenChapterStructure: (Int, String) -> Unit,
    onJumpToChapter: (String) -> Unit,
) {
    val colors = EBookTheme.colors
    val jumpChapter = remember(placed.node, chapters) {
        AnalysisExporter.resolveJumpChapter(placed.node, chapters)
    }
    val matchedDecomposedIdx = remember(jumpChapter, chapters) {
        if (jumpChapter == null) -1
        else chapters.indexOfFirst {
            val clean = it.title.replace(Regex("""（#\d+）$"""), "")
            clean == jumpChapter || clean.contains(jumpChapter) || jumpChapter.contains(clean)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(colors.surfacePrimary)
            .padding(horizontal = EBookTheme.spacing.lg, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (placed.tag.isNotBlank()) {
                Text(
                    text = "${placed.tag} · ",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = colors.accent,
                )
            }
            Text(
                text = StructureLayoutEngine.stripMarkup(placed.node.title),
                fontSize = 14.5.sp,
                fontWeight = FontWeight.SemiBold,
                color = colors.textPrimary,
                modifier = Modifier.weight(1f),
            )
            Icon(
                imageVector = ArcaneIcons.CloseCross,
                contentDescription = "收起详情",
                tint = colors.textTertiary,
                modifier = Modifier
                    .size(18.dp)
                    .clickable(onClick = onClose),
            )
        }

        val cleanSummary = StructureLayoutEngine.stripMarkup(placed.node.summary)
        if (cleanSummary.isNotBlank()) {
            Text(
                text = cleanSummary,
                fontSize = 13.5.sp,
                lineHeight = 20.sp,
                color = colors.textSecondary,
            )
        }

        if (jumpChapter != null) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(18.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "关联章节：《$jumpChapter》",
                    fontSize = 12.sp,
                    color = colors.textTertiary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )

                if (!isDrillingChapter && matchedDecomposedIdx >= 0) {
                    val ch = chapters[matchedDecomposedIdx]
                    val realIdx = if (ch.chapterIndex >= 0) ch.chapterIndex else matchedDecomposedIdx
                    val isLoading = loadingChapterStructure == ch.title
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.clickable(enabled = !isLoading) {
                            onOpenChapterStructure(realIdx, ch.title)
                        },
                    ) {
                        if (isLoading) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(12.dp),
                                strokeWidth = 1.6.dp,
                                color = colors.accent,
                            )
                            Spacer(Modifier.width(4.dp))
                        }
                        Text(
                            text = if (isLoading) "整理中…" else "本章结构",
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.Medium,
                            color = colors.accent,
                        )
                    }
                }

                Text(
                    text = "阅读原文",
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.Medium,
                    color = colors.accent,
                    modifier = Modifier.clickable { onJumpToChapter(jumpChapter) },
                )
            }
        }
    }
}

@Composable
private fun VirtualizedOutlineList(
    root: OutlineNode,
    chapters: List<DecomposedChapter>,
    branchPalette: List<Color>,
    collapsedIds: Set<String>,
    loadingChapterStructure: String?,
    isDrillingChapter: Boolean,
    onToggleCollapse: (String) -> Unit,
    onOpenChapterStructure: (Int, String) -> Unit,
    onJumpToChapter: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = EBookTheme.colors
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()

    val flatRows = remember(root, collapsedIds) {
        val list = ArrayList<FlatOutlineRow>()
        fun walk(n: OutlineNode, id: String, depth: Int, branchIdx: Int) {
            val collapsed = id in collapsedIds && n.children.isNotEmpty()
            val hidden = if (collapsed) StructureLayoutEngine.countDescendants(n) else 0
            list.add(
                FlatOutlineRow(
                    id = id,
                    node = n,
                    depth = depth,
                    branchIdx = branchIdx,
                    hasChildren = n.children.isNotEmpty(),
                    isCollapsed = collapsed,
                    hiddenCount = hidden,
                )
            )
            if (!collapsed) {
                n.children.forEachIndexed { idx, child ->
                    walk(child, "$id.$idx", depth + 1, if (depth == 0) idx else branchIdx)
                }
            }
        }
        walk(root, "0", 0, -1)
        list
    }

    Box(modifier = modifier) {
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = EBookTheme.spacing.lg,
                end = EBookTheme.spacing.lg + 6.dp,
                top = 12.dp,
                bottom = 48.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            items(flatRows, key = { it.id }) { row ->
                val indent = (row.depth * 16).coerceAtMost(64).dp
                val bColor = if (row.branchIdx >= 0) {
                    branchPalette[row.branchIdx % branchPalette.size]
                } else {
                    colors.accent
                }
                val jumpChapter = remember(row.node, chapters) {
                    if (row.depth == 0) null else AnalysisExporter.resolveJumpChapter(row.node, chapters)
                }
                val matchedIdx = remember(jumpChapter, chapters) {
                    if (jumpChapter == null) -1
                    else chapters.indexOfFirst {
                        it.title.replace(Regex("""（#\d+）$"""), "") == jumpChapter
                    }
                }

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = indent),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(enabled = row.hasChildren && row.depth > 0) {
                                onToggleCollapse(row.id)
                            }
                            .padding(vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(
                            modifier = Modifier
                                .width(3.dp)
                                .height(if (row.depth <= 1) 18.dp else 14.dp)
                                .clip(RoundedCornerShape(2.dp))
                                .background(bColor.copy(alpha = if (row.depth <= 1) 0.9f else 0.55f)),
                        )
                        Spacer(Modifier.width(10.dp))

                        if (row.node.tag.isNotBlank() && row.depth > 0) {
                            Text(
                                text = "${StructureLayoutEngine.stripMarkup(row.node.tag)} · ",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium,
                                color = bColor,
                            )
                        }

                        Text(
                            text = StructureLayoutEngine.stripMarkup(row.node.title),
                            fontSize = when (row.depth) {
                                0 -> 17.sp
                                1 -> 15.sp
                                else -> 14.sp
                            },
                            fontFamily = if (row.depth <= 1) EBookTheme.typography.bookTitleFamily else EBookTheme.typography.uiFontFamily,
                            fontWeight = if (row.depth <= 1) FontWeight.SemiBold else FontWeight.Medium,
                            color = colors.textPrimary,
                            modifier = Modifier.weight(1f),
                        )

                        if (row.depth > 0 && row.hasChildren) {
                            Text(
                                text = if (row.isCollapsed) "+${row.hiddenCount}" else "收起",
                                fontSize = 11.5.sp,
                                color = bColor,
                                modifier = Modifier.padding(start = 8.dp),
                            )
                        }
                    }

                    val cleanSummary = StructureLayoutEngine.stripMarkup(row.node.summary)
                    if (cleanSummary.isNotBlank()) {
                        Text(
                            text = cleanSummary,
                            fontSize = 13.sp,
                            lineHeight = 19.5.sp,
                            color = colors.textSecondary,
                            modifier = Modifier.padding(start = 13.dp, top = 2.dp),
                        )
                    }

                    if (jumpChapter != null) {
                        Row(
                            modifier = Modifier.padding(start = 13.dp, top = 4.dp),
                            horizontalArrangement = Arrangement.spacedBy(14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            if (!isDrillingChapter && matchedIdx >= 0) {
                                val ch = chapters[matchedIdx]
                                val realIdx = if (ch.chapterIndex >= 0) ch.chapterIndex else matchedIdx
                                val loading = loadingChapterStructure == ch.title
                                Text(
                                    text = if (loading) "整理中…" else "本章结构",
                                    fontSize = 11.5.sp,
                                    color = colors.accent,
                                    modifier = Modifier.clickable(enabled = !loading) {
                                        onOpenChapterStructure(realIdx, ch.title)
                                    },
                                )
                            }
                            Text(
                                text = "跳转《$jumpChapter》",
                                fontSize = 11.5.sp,
                                color = colors.textTertiary,
                                modifier = Modifier.clickable { onJumpToChapter(jumpChapter) },
                            )
                        }
                    }

                    if (row.depth == 1) {
                        Spacer(Modifier.height(8.dp))
                        ArcaneDivider()
                    }
                }
            }
        }

        val fraction = computeLazyListScrollFraction(listState)
        VerticalScrollbar(
            fraction = fraction,
            onScrollFraction = { f -> scope.launch { scrollLazyListToFraction(listState, f) } },
            modifier = Modifier.align(Alignment.CenterEnd),
        )
    }
}
