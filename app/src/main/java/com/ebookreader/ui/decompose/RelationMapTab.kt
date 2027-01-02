package com.ebookreader.ui.decompose

import android.graphics.Paint
import android.graphics.Typeface
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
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
import com.ebookreader.domain.decompose.EntityGraphEngine
import com.ebookreader.domain.decompose.StructureLayoutEngine
import com.ebookreader.domain.model.BookDecomposition
import com.ebookreader.domain.model.ChapterEntityLedger
import com.ebookreader.domain.model.DecomposedChapter
import com.ebookreader.domain.model.EntityNetwork
import com.ebookreader.domain.model.RelationKind
import com.ebookreader.domain.model.ThreadLink
import com.ebookreader.ui.common.ArcaneDivider
import com.ebookreader.ui.common.ArcaneIcons
import com.ebookreader.ui.common.LiquidDropletSegmentedPill
import com.ebookreader.ui.common.LiquidFillChip
import com.ebookreader.ui.common.VerticalScrollbar
import com.ebookreader.ui.common.computeLazyListScrollFraction
import com.ebookreader.ui.common.scrollLazyListToFraction
import com.ebookreader.ui.theme.EBookTheme
import kotlinx.coroutines.launch
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * 「关系」视图：
 * - 「关系网络」：有向人物/概念关系图，支持按章节进度滑块回看关系演变，点选节点聚焦一度关联；
 * - 「前后呼应」：跨章节铺垫与落点（或前置假设与后续推论）列表。
 */
@Composable
fun RelationMapTab(
    decomposition: BookDecomposition,
    entityLedger: List<ChapterEntityLedger>,
    onCitationTap: (ref: String, context: String) -> Unit,
    onInspectEntityInIndex: (String) -> Unit,
    onJumpToChapter: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = EBookTheme.colors
    val effectiveNetwork: EntityNetwork = remember(decomposition.extra.network, entityLedger) {
        if (decomposition.extra.network.nodes.isNotEmpty()) {
            decomposition.extra.network
        } else {
            EntityGraphEngine.buildNetwork(entityLedger, emptyList())
        }
    }
    val threads = decomposition.extra.threads
    val hasNetwork = effectiveNetwork.nodes.isNotEmpty()
    val hasThreads = threads.isNotEmpty()

    var showThreads by remember(decomposition.id, hasNetwork, hasThreads) {
        mutableStateOf(!hasNetwork && hasThreads)
    }

    if (!hasNetwork && !hasThreads) {
        Box(
            modifier = modifier
                .fillMaxSize()
                .padding(horizontal = 32.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = "当前记录未包含人物概念关系与跨章呼应数据。可在右上角新建「通读」或「细读」分析以提取完整关系网络。",
                fontSize = 14.sp,
                lineHeight = 22.sp,
                color = colors.textSecondary,
            )
        }
        return
    }

    Column(modifier = modifier.fillMaxSize()) {
        if (hasNetwork && hasThreads) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = EBookTheme.spacing.lg, vertical = 6.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                LiquidDropletSegmentedPill(
                    firstLabel = "关系网络",
                    secondLabel = "前后呼应 (${threads.size})",
                    isSecondSelected = showThreads,
                    onSelectSecond = { showThreads = it },
                )
            }
            ArcaneDivider()
        }

        if (showThreads) {
            ThreadsEditorialList(
                threads = threads,
                onCitationTap = onCitationTap,
                onJumpToChapter = onJumpToChapter,
                modifier = Modifier.weight(1f).fillMaxWidth(),
            )
        } else {
            ForceRelationNetworkView(
                network = effectiveNetwork,
                chapters = decomposition.chapters,
                onInspectEntityInIndex = onInspectEntityInIndex,
                onJumpToChapter = onJumpToChapter,
                modifier = Modifier.weight(1f).fillMaxWidth(),
            )
        }
    }
}

@Composable
private fun ForceRelationNetworkView(
    network: EntityNetwork,
    chapters: List<DecomposedChapter>,
    onInspectEntityInIndex: (String) -> Unit,
    onJumpToChapter: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = EBookTheme.colors
    val density = LocalDensity.current.density
    val groupPalette = AnalysisThemePalette.branchColors()

    val maxChapterIdx = remember(network, chapters) {
        val fromCh = chapters.maxOfOrNull { if (it.chapterIndex >= 0) it.chapterIndex else chapters.lastIndex } ?: 0
        val fromNet = maxOf(
            network.nodes.maxOfOrNull { it.lastChapterIndex } ?: 0,
            network.relations.maxOfOrNull { it.chapterIndex } ?: 0,
        )
        maxOf(fromCh, fromNet).coerceAtLeast(0)
    }

    var cutoffChapter by remember(network, maxChapterIdx) { mutableIntStateOf(maxChapterIdx) }
    var filterKind by remember(network) { mutableStateOf<RelationKind?>(null) }
    var selectedEntityId by remember(network) { mutableStateOf<String?>(null) }
    var fitTick by remember { mutableIntStateOf(0) }

    val availableKinds = remember(network) {
        network.relations.map { it.kind }.distinct()
    }

    val fullLayout = remember(network) {
        EntityGraphEngine.layoutForceGraph(network, maxChapterIndex = Int.MAX_VALUE)
    }
    val sliced = remember(network, cutoffChapter) {
        EntityGraphEngine.sliceUpToChapter(network, maxChapterIndex = cutoffChapter)
    }

    val activeNodeIds = remember(sliced.first) { sliced.first.mapTo(HashSet()) { it.id } }
    val visibleNodes = remember(fullLayout.nodes, activeNodeIds) {
        fullLayout.nodes.filter { it.node.id in activeNodeIds }
    }
    val visibleEdges = remember(sliced.second, filterKind) {
        val k = filterKind
        if (k == null) sliced.second else sliced.second.filter { it.kind == k }
    }
    val neighborIds = remember(selectedEntityId, visibleEdges) {
        val sel = selectedEntityId ?: return@remember emptySet<String>()
        val set = HashSet<String>()
        set.add(sel)
        for (e in visibleEdges) {
            if (e.sourceId == sel) set.add(e.targetId)
            if (e.targetId == sel) set.add(e.sourceId)
        }
        set
    }

    Column(modifier = modifier) {
        // 关系类别筛选行
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = EBookTheme.spacing.lg, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            LiquidFillChip(
                label = "全部 (${sliced.second.size})",
                selected = filterKind == null,
                onClick = { filterKind = null },
                unselectedContainerColor = colors.surfacePrimary,
                selectedContainerColor = colors.accentContainer,
                unselectedLabelColor = colors.textSecondary,
                selectedLabelColor = colors.onAccentContainer,
                minHeight = 28.dp,
                horizontalPadding = 10.dp,
            )
            availableKinds.forEach { kind ->
                val relColor = AnalysisThemePalette.relationColor(kind, colors)
                LiquidFillChip(
                    label = kind.label,
                    selected = filterKind == kind,
                    onClick = { filterKind = if (filterKind == kind) null else kind },
                    unselectedContainerColor = colors.surfacePrimary,
                    selectedContainerColor = relColor.copy(alpha = 0.20f),
                    unselectedLabelColor = colors.textSecondary,
                    selectedLabelColor = relColor,
                    minHeight = 28.dp,
                    horizontalPadding = 10.dp,
                )
            }
            Spacer(Modifier.width(4.dp))
            Text(
                text = "居中",
                fontSize = 12.sp,
                color = colors.textSecondary,
                modifier = Modifier.clickable { fitTick++ },
            )
        }

        // 交互关系画布
        var scale by remember { mutableFloatStateOf(1f) }
        var offsetX by remember { mutableFloatStateOf(0f) }
        var offsetY by remember { mutableFloatStateOf(0f) }

        BoxWithConstraints(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .clipToBounds(),
        ) {
            val viewW = constraints.maxWidth.toFloat().coerceAtLeast(1f)
            val viewH = constraints.maxHeight.toFloat().coerceAtLeast(1f)

            LaunchedEffect(fullLayout, fitTick, viewW, viewH) {
                val contentPx = (fullLayout.canvasSize * density).coerceAtLeast(1f)
                val fit = min(viewW / contentPx, viewH / contentPx).coerceIn(0.45f, 1.15f)
                scale = fit
                offsetX = (viewW - contentPx * fit) / 2f
                offsetY = (viewH - contentPx * fit) / 2f
            }

            val latestNodes by rememberUpdatedState(visibleNodes)
            val latestScale by rememberUpdatedState(scale)
            val latestOffsetX by rememberUpdatedState(offsetX)
            val latestOffsetY by rememberUpdatedState(offsetY)
            val latestSelected by rememberUpdatedState(selectedEntityId)

            val nodeNamePaint = remember(colors.textPrimary, density) {
                Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = colors.textPrimary.toArgb()
                    textAlign = Paint.Align.CENTER
                    typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
                }
            }
            val edgeLabelPaint = remember(colors.textSecondary, density) {
                Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    textAlign = Paint.Align.CENTER
                }
            }
            val arrowPath = remember { Path() }

            Canvas(
                modifier = Modifier
                    .fillMaxSize()
                    .clipToBounds()
                    .pointerInput(Unit) {
                        detectTransformGestures { centroid, pan, zoom, _ ->
                            val oldScale = scale
                            val newScale = (oldScale * zoom).coerceIn(0.32f, 2.8f)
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
                            val hit = latestNodes
                                .minByOrNull { hypot(lx - it.x, ly - it.y) }
                                ?.takeIf { hypot(lx - it.x, ly - it.y) <= it.radius + 14f }
                            selectedEntityId = if (hit?.node?.id == latestSelected) null else hit?.node?.id
                        }
                    },
            ) {
                val unit = density * scale
                fun sx(x: Float): Float = offsetX + x * unit
                fun sy(y: Float): Float = offsetY + y * unit

                val posMap = visibleNodes.associateBy { it.node.id }
                val hasFocus = selectedEntityId != null

                // 1. 绘制有向关系连线与箭头
                for (e in visibleEdges) {
                    val src = posMap[e.sourceId] ?: continue
                    val dst = posMap[e.targetId] ?: continue
                    val focused = !hasFocus || e.sourceId == selectedEntityId || e.targetId == selectedEntityId
                    val edgeColor = AnalysisThemePalette.relationColor(e.kind, colors)
                    val alpha = if (focused) 0.78f else 0.14f

                    val x1 = sx(src.x)
                    val y1 = sy(src.y)
                    val x2 = sx(dst.x)
                    val y2 = sy(dst.y)
                    val dx = x2 - x1
                    val dy = y2 - y1
                    val dist = hypot(dx, dy).coerceAtLeast(1f)
                    val ux = dx / dist
                    val uy = dy / dist

                    val startX = x1 + ux * (src.radius * unit + 2f)
                    val startY = y1 + uy * (src.radius * unit + 2f)
                    val endX = x2 - ux * (dst.radius * unit + 4f)
                    val endY = y2 - uy * (dst.radius * unit + 4f)

                    val strokeW = ((1.3f + min(e.totalWeight, 4) * 0.35f) * unit).coerceIn(1f, 4f)
                    drawLine(
                        color = edgeColor.copy(alpha = alpha),
                        start = Offset(startX, startY),
                        end = Offset(endX, endY),
                        strokeWidth = strokeW,
                    )

                    // 方向箭头
                    if (dist > (src.radius + dst.radius + 18f) * unit) {
                        val ang = atan2(dy, dx)
                        val arrowLen = (7.5f * unit).coerceIn(5f, 14f)
                        val spread = 0.46f
                        arrowPath.reset()
                        arrowPath.moveTo(endX, endY)
                        arrowPath.lineTo(
                            endX - arrowLen * cos(ang - spread),
                            endY - arrowLen * sin(ang - spread),
                        )
                        arrowPath.lineTo(
                            endX - arrowLen * cos(ang + spread),
                            endY - arrowLen * sin(ang + spread),
                        )
                        arrowPath.close()
                        drawPath(arrowPath, color = edgeColor.copy(alpha = alpha))
                    }

                    // 关系标签（聚焦时或权重较高/发生跨章变化时显示）
                    if (focused && (hasFocus || scale >= 0.68f || e.changedAcrossChapters)) {
                        val midX = (startX + endX) / 2f
                        val midY = (startY + endY) / 2f
                        val rawLabel = if (e.changedAcrossChapters) "${e.latestLabel} ↻" else e.latestLabel
                        val cleanLabel = StructureLayoutEngine.stripMarkup(rawLabel).take(10)
                        if (cleanLabel.isNotBlank()) {
                            val fontPx = (10.2f * unit).coerceIn(18f, 34f)
                            edgeLabelPaint.textSize = fontPx
                            edgeLabelPaint.color = edgeColor.copy(alpha = 0.95f).toArgb()
                            val tw = edgeLabelPaint.measureText(cleanLabel) + 10f * unit
                            val th = fontPx + 6f * unit
                            drawRoundRect(
                                color = colors.background.copy(alpha = 0.90f),
                                topLeft = Offset(midX - tw / 2f, midY - th / 2f),
                                size = Size(tw, th),
                                cornerRadius = CornerRadius(4f * unit, 4f * unit),
                            )
                            if (e.changedAcrossChapters) {
                                drawRoundRect(
                                    color = edgeColor.copy(alpha = 0.55f),
                                    topLeft = Offset(midX - tw / 2f, midY - th / 2f),
                                    size = Size(tw, th),
                                    cornerRadius = CornerRadius(4f * unit, 4f * unit),
                                    style = Stroke(width = 1f * unit),
                                )
                            }
                            drawContext.canvas.nativeCanvas.drawText(
                                cleanLabel,
                                midX,
                                midY + fontPx * 0.34f,
                                edgeLabelPaint,
                            )
                        }
                    }
                }

                // 2. 绘制实体节点
                for (p in visibleNodes) {
                    val isSel = p.node.id == selectedEntityId
                    val isNeighbor = !hasFocus || p.node.id in neighborIds
                    val nodeAlpha = if (isNeighbor) 1f else 0.20f
                    val baseColor = groupPalette[p.node.groupId.coerceAtLeast(0) % groupPalette.size]
                    val cx = sx(p.x)
                    val cy = sy(p.y)
                    val r = p.radius * unit

                    if (isSel) {
                        drawCircle(
                            color = baseColor.copy(alpha = 0.22f),
                            radius = r + 6f * unit,
                            center = Offset(cx, cy),
                        )
                    }
                    drawCircle(
                        color = colors.surfacePrimary.copy(alpha = nodeAlpha),
                        radius = r,
                        center = Offset(cx, cy),
                    )
                    drawCircle(
                        color = baseColor.copy(alpha = if (isSel) 0.98f else 0.72f * nodeAlpha),
                        radius = r,
                        center = Offset(cx, cy),
                        style = Stroke(width = (if (isSel) 2.5f else 1.6f) * unit),
                    )
                    drawCircle(
                        color = baseColor.copy(alpha = (if (isSel) 0.28f else 0.14f) * nodeAlpha),
                        radius = r,
                        center = Offset(cx, cy),
                    )

                    val fontPx = ((if (p.node.importance >= 0.72f) 12.2f else 11.0f) * unit).coerceIn(19f, 40f)
                    nodeNamePaint.textSize = fontPx
                    nodeNamePaint.color = colors.textPrimary.copy(alpha = nodeAlpha).toArgb()
                    val displayName = p.node.name.take(7)
                    drawContext.canvas.nativeCanvas.drawText(
                        displayName,
                        cx,
                        cy + r + fontPx + 3f * unit,
                        nodeNamePaint,
                    )
                }
            }
        }

        // 章节进度滑块（回看随章节推进的人物登场与关系变化）
        if (maxChapterIdx >= 2) {
            val currentChTitle = remember(cutoffChapter, chapters, maxChapterIdx) {
                if (cutoffChapter >= maxChapterIdx) {
                    "全书（共 ${chapters.size.coerceAtLeast(maxChapterIdx + 1)} 章）"
                } else {
                    val found = chapters.firstOrNull { it.chapterIndex == cutoffChapter }
                        ?: chapters.getOrNull(cutoffChapter)
                    found?.title?.let { "截至《${it.replace(Regex("""（#\d+）$"""), "")}》" }
                        ?: "截至第 ${cutoffChapter + 1} 章"
                }
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(colors.surfacePrimary.copy(alpha = 0.72f))
                    .padding(horizontal = EBookTheme.spacing.lg, vertical = 6.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "演进进度：$currentChTitle",
                        fontSize = 12.sp,
                        color = colors.textSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    if (cutoffChapter < maxChapterIdx) {
                        Text(
                            text = "重置全书",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium,
                            color = colors.accent,
                            modifier = Modifier
                                .clickable { cutoffChapter = maxChapterIdx }
                                .padding(start = 10.dp),
                        )
                    }
                }
                Slider(
                    value = cutoffChapter.toFloat(),
                    onValueChange = { cutoffChapter = it.roundToInt().coerceIn(0, maxChapterIdx) },
                    valueRange = 0f..maxChapterIdx.toFloat(),
                    colors = SliderDefaults.colors(
                        thumbColor = colors.accent,
                        activeTrackColor = colors.accent,
                        inactiveTrackColor = colors.divider,
                    ),
                    modifier = Modifier.height(28.dp),
                )
            }
        }

        // 选中实体关系详情面板
        val selectedNode = remember(visibleNodes, selectedEntityId) {
            selectedEntityId?.let { id -> visibleNodes.firstOrNull { it.node.id == id }?.node }
        }
        if (selectedNode != null) {
            val relatedEdges = remember(visibleEdges, selectedNode.id) {
                visibleEdges.filter { it.sourceId == selectedNode.id || it.targetId == selectedNode.id }
                    .sortedByDescending { (if (it.changedAcrossChapters) 10 else 0) + it.totalWeight }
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
                    Text(
                        text = selectedNode.name,
                        fontFamily = EBookTheme.typography.bookTitleFamily,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold,
                        color = colors.textPrimary,
                    )
                    if (selectedNode.aliases.isNotEmpty()) {
                        Text(
                            text = "（${selectedNode.aliases.take(3).joinToString(" / ")}）",
                            fontSize = 12.sp,
                            color = colors.textTertiary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                    } else {
                        Spacer(Modifier.weight(1f))
                    }
                    Text(
                        text = "在索引中查看",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        color = colors.accent,
                        modifier = Modifier
                            .clickable { onInspectEntityInIndex(selectedNode.name) }
                            .padding(end = 12.dp),
                    )
                    Icon(
                        imageVector = ArcaneIcons.CloseCross,
                        contentDescription = "关闭",
                        tint = colors.textTertiary,
                        modifier = Modifier
                            .size(18.dp)
                            .clickable { selectedEntityId = null },
                    )
                }

                if (selectedNode.summary.isNotBlank()) {
                    Text(
                        text = selectedNode.summary,
                        fontSize = 13.sp,
                        lineHeight = 19.sp,
                        color = colors.textSecondary,
                    )
                }

                relatedEdges.take(4).forEach { edge ->
                    val other = if (edge.sourceId == selectedNode.id) "→ ${edge.targetId}" else "← ${edge.sourceId}"
                    val relColor = AnalysisThemePalette.relationColor(edge.kind, colors)
                    val cleanJump = edge.lastChapterTitle.replace(Regex("""（#\d+）$"""), "")
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(
                            modifier = Modifier
                                .size(6.dp)
                                .clip(CircleShape)
                                .background(relColor),
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = "$other：${edge.historyText}",
                            fontSize = 12.5.sp,
                            color = colors.textPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        if (cleanJump.isNotBlank()) {
                            Text(
                                text = "《${cleanJump.take(10)}》",
                                fontSize = 11.5.sp,
                                color = colors.accent,
                                modifier = Modifier
                                    .clickable { onJumpToChapter(cleanJump) }
                                    .padding(start = 6.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ThreadsEditorialList(
    threads: List<ThreadLink>,
    onCitationTap: (String, String) -> Unit,
    onJumpToChapter: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = EBookTheme.colors
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()

    Box(modifier = modifier) {
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = EBookTheme.spacing.lg,
                end = EBookTheme.spacing.lg + 6.dp,
                top = 12.dp,
                bottom = 56.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            itemsIndexed(threads, key = { idx, t -> "th_${idx}_${t.title}" }) { idx, item ->
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (idx > 0) {
                        ArcaneDivider()
                        Spacer(Modifier.height(6.dp))
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = EditorialMarkdownParser.stripMarkup(item.title),
                            fontFamily = EBookTheme.typography.bookTitleFamily,
                            fontSize = 16.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = colors.textPrimary,
                            modifier = Modifier.weight(1f),
                        )
                        Text(
                            text = if (item.kind == "main") "主线因果" else "前后呼应",
                            fontSize = 11.5.sp,
                            color = colors.accent,
                        )
                    }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(IntrinsicSize.Min),
                    ) {
                        Box(
                            modifier = Modifier
                                .padding(top = 4.dp, bottom = 4.dp)
                                .width(2.dp)
                                .fillMaxHeight()
                                .background(colors.accent.copy(alpha = 0.45f)),
                        )
                        Spacer(Modifier.width(12.dp))
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            ThreadEndpointRow(
                                stepLabel = "前文",
                                chapterTitle = item.earlyChapter,
                                note = item.earlyNote,
                                onJumpToChapter = onJumpToChapter,
                            )
                            ThreadEndpointRow(
                                stepLabel = "后文",
                                chapterTitle = item.laterChapter,
                                note = item.laterNote,
                                onJumpToChapter = onJumpToChapter,
                            )
                        }
                    }

                    if (item.explanation.isNotBlank()) {
                        EditorialMarkdownView(
                            markdown = item.explanation,
                            fontSize = 13.8.sp,
                            lineHeight = 21.sp,
                            onCitationTap = onCitationTap,
                        )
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

@Composable
private fun ThreadEndpointRow(
    stepLabel: String,
    chapterTitle: String,
    note: String,
    onJumpToChapter: (String) -> Unit,
) {
    val colors = EBookTheme.colors
    val cleanCh = chapterTitle.replace(Regex("""（#\d+）$"""), "").trim()
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = stepLabel,
                fontSize = 11.5.sp,
                fontWeight = FontWeight.SemiBold,
                color = colors.accent,
            )
            if (cleanCh.isNotBlank()) {
                Text(
                    text = " · 《$cleanCh》",
                    fontSize = 12.sp,
                    color = colors.accent,
                    modifier = Modifier.clickable { onJumpToChapter(cleanCh) },
                )
            }
        }
        if (note.isNotBlank()) {
            Text(
                text = EditorialMarkdownParser.stripMarkup(note),
                fontSize = 13.8.sp,
                lineHeight = 20.5.sp,
                color = colors.textPrimary,
            )
        }
    }
}
