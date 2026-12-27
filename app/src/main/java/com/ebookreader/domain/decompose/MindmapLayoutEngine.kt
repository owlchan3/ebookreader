package com.ebookreader.domain.decompose

import com.ebookreader.domain.model.OutlineNode
import kotlin.math.max

/**
 * 思维导图纯 Kotlin 确定性树状排版引擎（左→右横排树，无重叠、支持节点折叠与点击命中测试）。
 *
 * 同一套排版结果同时驱动：
 * 1. App 内交互式双指缩放/平移 Compose `Canvas` 思维导图；
 * 2. 离线高清长图 PNG 导出器（`MindmapPngExporter`）。
 */
object MindmapLayoutEngine {

    data class Config(
        val padding: Float = 48f,
        val levelGapX: Float = 72f,
        val siblingGapY: Float = 18f,
        val rootWidth: Float = 260f,
        val branchWidth: Float = 248f,
        val leafWidth: Float = 276f,
        val padH: Float = 16f,
        val padV: Float = 12f,
        val titleLineHeight: Float = 22f,
        val summaryLineHeight: Float = 18f,
        val titleSummaryGap: Float = 5f,
        val maxTitleLines: Int = 2,
        val maxSummaryLines: Int = 3,
    )

    data class PositionedNode(
        val id: String,
        val node: OutlineNode,
        val depth: Int,
        val branchIndex: Int, // -1 表示根节点；0..N-1 表示所属一级分支索引（决定分支配色）
        val x: Float,
        val y: Float,
        val width: Float,
        val height: Float,
        val titleLines: List<String>,
        val summaryLines: List<String>,
        val isCollapsed: Boolean,
        val hiddenChildCount: Int,
        val hasChildren: Boolean,
    ) {
        val centerX: Float get() = x + width / 2f
        val centerY: Float get() = y + height / 2f
        val rightX: Float get() = x + width
        val bottomY: Float get() = y + height

        fun contains(px: Float, py: Float): Boolean =
            px >= x && px <= x + width && py >= y && py <= y + height
    }

    data class MindmapEdge(
        val fromId: String,
        val toId: String,
        val branchIndex: Int,
        val startX: Float,
        val startY: Float,
        val c1X: Float,
        val c1Y: Float,
        val c2X: Float,
        val c2Y: Float,
        val endX: Float,
        val endY: Float,
    )

    data class MindmapLayout(
        val nodes: List<PositionedNode>,
        val edges: List<MindmapEdge>,
        val contentWidth: Float,
        val contentHeight: Float,
    ) {
        /** 点击命中测试（返回坐标落入的节点，未命中返回 null）。 */
        fun hitTest(x: Float, y: Float): PositionedNode? =
            nodes.lastOrNull { it.contains(x, y) }
    }

    /** 收集树中所有有子节点的非根分支 ID（用于「仅看卷纲」一键折叠）。 */
    fun collectCollapsibleBranchIds(root: OutlineNode, minDepth: Int = 1): Set<String> {
        val ids = LinkedHashSet<String>()
        fun walk(node: OutlineNode, id: String, depth: Int) {
            if (depth >= minDepth && node.children.isNotEmpty()) {
                ids.add(id)
            }
            node.children.forEachIndexed { idx, child ->
                walk(child, "$id.$idx", depth + 1)
            }
        }
        walk(root, "0", 0)
        return ids
    }

    /** 统计子树中所有后代节点数量（用于折叠后的 `+N` 徽标）。 */
    fun countDescendants(node: OutlineNode): Int {
        var total = node.children.size
        for (c in node.children) total += countDescendants(c)
        return total
    }

    /**
     * 对 [root] 执行无重叠左→右树状排版。
     *
     * @param collapsedIds 被折叠的节点 ID 集合（不展开其子节点，显示 `hiddenChildCount`）
     */
    fun layout(
        root: OutlineNode,
        collapsedIds: Set<String> = emptySet(),
        config: Config = Config(),
    ): MindmapLayout {
        class MeasureBox(
            val id: String,
            val node: OutlineNode,
            val depth: Int,
            val branchIndex: Int,
            val width: Float,
            val height: Float,
            val titleLines: List<String>,
            val summaryLines: List<String>,
            val isCollapsed: Boolean,
            val hiddenChildCount: Int,
            val children: List<MeasureBox>,
            val subtreeHeight: Float,
        )

        fun measure(
            node: OutlineNode,
            id: String,
            depth: Int,
            branchIndex: Int,
        ): MeasureBox {
            val width = when (depth) {
                0 -> config.rootWidth
                1 -> config.branchWidth
                else -> config.leafWidth
            }
            val innerWidth = (width - config.padH * 2f).coerceAtLeast(80f)
            // 估算每行大约可容纳的 CJK 字符单位数（title 字号略大于 summary）
            val titleCharUnits = (innerWidth / if (depth == 0) 16.5f else 14.5f).coerceAtLeast(6f)
            val summaryCharUnits = (innerWidth / 12.2f).coerceAtLeast(8f)

            val titleLines = wrapText(node.title.trim().ifBlank { "未命名" }, titleCharUnits, config.maxTitleLines)
            val summaryLines = if (node.summary.isNotBlank()) {
                wrapText(node.summary.trim().replace('\n', ' '), summaryCharUnits, config.maxSummaryLines)
            } else {
                emptyList()
            }

            val textHeight = titleLines.size * config.titleLineHeight +
                if (summaryLines.isNotEmpty()) config.titleSummaryGap + summaryLines.size * config.summaryLineHeight else 0f
            val boxHeight = (textHeight + config.padV * 2f).coerceAtLeast(44f)

            val collapsed = id in collapsedIds && node.children.isNotEmpty()
            val hiddenCount = if (collapsed) countDescendants(node) else 0
            val childBoxes = if (collapsed) {
                emptyList()
            } else {
                node.children.mapIndexed { idx, child ->
                    val childBranch = if (depth == 0) idx else branchIndex
                    measure(child, "$id.$idx", depth + 1, childBranch)
                }
            }

            val childrenTotalHeight = if (childBoxes.isEmpty()) {
                0f
            } else {
                childBoxes.sumOf { it.subtreeHeight.toDouble() }.toFloat() +
                    config.siblingGapY * (childBoxes.size - 1)
            }
            val subtreeHeight = max(boxHeight, childrenTotalHeight)
            return MeasureBox(
                id = id,
                node = node,
                depth = depth,
                branchIndex = branchIndex,
                width = width,
                height = boxHeight,
                titleLines = titleLines,
                summaryLines = summaryLines,
                isCollapsed = collapsed,
                hiddenChildCount = hiddenCount,
                children = childBoxes,
                subtreeHeight = subtreeHeight,
            )
        }

        val rootBox = measure(root, "0", depth = 0, branchIndex = -1)
        val positioned = mutableListOf<PositionedNode>()
        val edges = mutableListOf<MindmapEdge>()
        var maxRight = 0f
        var maxBottom = 0f

        fun place(box: MeasureBox, leftX: Float, topY: Float): PositionedNode {
            val nodeY = topY + (box.subtreeHeight - box.height) / 2f
            val pos = PositionedNode(
                id = box.id,
                node = box.node,
                depth = box.depth,
                branchIndex = box.branchIndex,
                x = leftX,
                y = nodeY,
                width = box.width,
                height = box.height,
                titleLines = box.titleLines,
                summaryLines = box.summaryLines,
                isCollapsed = box.isCollapsed,
                hiddenChildCount = box.hiddenChildCount,
                hasChildren = box.node.children.isNotEmpty(),
            )
            positioned.add(pos)
            maxRight = max(maxRight, pos.rightX)
            maxBottom = max(maxBottom, pos.bottomY)

            if (box.children.isNotEmpty()) {
                val childrenHeight = box.children.sumOf { it.subtreeHeight.toDouble() }.toFloat() +
                    config.siblingGapY * (box.children.size - 1)
                var cursorY = topY + (box.subtreeHeight - childrenHeight) / 2f
                val childX = leftX + box.width + config.levelGapX
                for (childBox in box.children) {
                    val childPos = place(childBox, childX, cursorY)
                    val startX = pos.rightX
                    val startY = pos.centerY
                    val endX = childPos.x
                    val endY = childPos.centerY
                    val midX = startX + (endX - startX) * 0.5f
                    edges.add(
                        MindmapEdge(
                            fromId = pos.id,
                            toId = childPos.id,
                            branchIndex = childPos.branchIndex.coerceAtLeast(0),
                            startX = startX,
                            startY = startY,
                            c1X = midX,
                            c1Y = startY,
                            c2X = midX,
                            c2Y = endY,
                            endX = endX,
                            endY = endY,
                        )
                    )
                    cursorY += childBox.subtreeHeight + config.siblingGapY
                }
            }
            return pos
        }

        place(rootBox, leftX = config.padding, topY = config.padding)
        return MindmapLayout(
            nodes = positioned,
            edges = edges,
            contentWidth = (maxRight + config.padding).coerceAtLeast(config.rootWidth + config.padding * 2f),
            contentHeight = (maxBottom + config.padding).coerceAtLeast(160f),
        )
    }

    /** 中英文混合字符宽度估算自动折行（超出行数上限时末行截断加省略号）。 */
    internal fun wrapText(text: String, maxUnitsPerLine: Float, maxLines: Int): List<String> {
        if (text.isEmpty() || maxLines <= 0) return emptyList()
        val lines = mutableListOf<String>()
        val current = StringBuilder()
        var currentUnits = 0f

        for (i in text.indices) {
            val ch = text[i]
            val unit = charWidthUnit(ch)
            if (currentUnits + unit > maxUnitsPerLine && current.isNotEmpty()) {
                if (lines.size + 1 >= maxLines) {
                    val trimmed = if (current.length > 1) current.substring(0, current.length - 1) + "…" else "…"
                    lines.add(trimmed)
                    return lines
                }
                lines.add(current.toString())
                current.setLength(0)
                currentUnits = 0f
            }
            current.append(ch)
            currentUnits += unit
        }
        if (current.isNotEmpty()) {
            lines.add(current.toString())
        }
        return lines
    }

    private fun charWidthUnit(ch: Char): Float = when {
        ch.code <= 0x7F -> if (ch == ' ') 0.35f else 0.56f
        else -> 1.0f
    }
}
