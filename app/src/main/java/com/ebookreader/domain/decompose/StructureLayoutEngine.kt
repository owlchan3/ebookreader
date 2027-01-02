package com.ebookreader.domain.decompose

import com.ebookreader.domain.model.OutlineNode
import com.ebookreader.domain.model.TreeDirection
import kotlin.math.hypot
import kotlin.math.max

/**
 * 纯 Kotlin 结构树双方向排版引擎（支持左右对称展开与向右展开，保证同层节点无重叠）。
 */
object StructureLayoutEngine {

    private val MARKUP_REGEX = Regex("""\*{1,3}|`|~~|^#{1,6}\s+|[\[【]§[^\]】]{1,32}[\]】]""")
    private val LINK_REGEX = Regex("""\[([^\]]+)]\([^)]+\)""")

    data class LayoutMetrics(
        val margin: Float = 54f,
        val gapX: Float = 74f,
        val gapY: Float = 18f,
        val rootWidth: Float = 264f,
        val branchWidth: Float = 248f,
        val leafWidth: Float = 272f,
        val padH: Float = 15f,
        val padV: Float = 11f,
        val tagHeight: Float = 18f,
        val titleLineHeight: Float = 22f,
        val summaryLineHeight: Float = 18f,
        val maxTitleLines: Int = 2,
        val maxSummaryLines: Int = 3,
    )

    data class PlacedTreeNode(
        val id: String,
        val node: OutlineNode,
        val depth: Int,
        val branchIndex: Int,
        val side: Int, // 0 根节点, +1 右侧, -1 左侧
        val x: Float,
        val y: Float,
        val width: Float,
        val height: Float,
        val tag: String,
        val titleLines: List<String>,
        val summaryLines: List<String>,
        val isCollapsed: Boolean,
        val hiddenCount: Int,
        val hasChildren: Boolean,
    ) {
        val rightX: Float get() = x + width
        val bottomY: Float get() = y + height
        val centerX: Float get() = x + width / 2f
        val centerY: Float get() = y + height / 2f
        val underlineY: Float get() = (bottomY - 3.5f).coerceAtLeast(y + 18f)
        val badgeX: Float get() = if (side < 0) x - 5f else rightX + 5f
        val badgeY: Float get() = if (depth >= 2) underlineY else centerY

        fun contains(px: Float, py: Float): Boolean =
            px in x..rightX && py in y..bottomY

        fun intersects(left: Float, top: Float, right: Float, bottom: Float): Boolean =
            rightX + 24f >= left && x - 24f <= right && bottomY + 20f >= top && y - 20f <= bottom
    }

    data class TreeCurve(
        val fromId: String,
        val toId: String,
        val branchIndex: Int,
        val startX: Float,
        val startY: Float,
        val endX: Float,
        val endY: Float,
    ) {
        fun intersects(left: Float, top: Float, right: Float, bottom: Float): Boolean {
            val minX = minOf(startX, endX) - 20f
            val maxX = maxOf(startX, endX) + 20f
            val minY = minOf(startY, endY) - 24f
            val maxY = maxOf(startY, endY) + 24f
            return maxX >= left && minX <= right && maxY >= top && minY <= bottom
        }
    }

    data class TreeLayout(
        val nodes: List<PlacedTreeNode>,
        val curves: List<TreeCurve>,
        val width: Float,
        val height: Float,
        val direction: TreeDirection,
    ) {
        fun hitTestBadge(x: Float, y: Float, radius: Float = 23f): PlacedTreeNode? =
            nodes.lastOrNull { it.depth > 0 && it.hasChildren && hypot(x - it.badgeX, y - it.badgeY) <= radius }

        fun hitTestNode(x: Float, y: Float): PlacedTreeNode? =
            nodes.lastOrNull { it.contains(x, y) }
    }

    fun stripMarkup(raw: String): String {
        if (raw.isEmpty()) return ""
        return MARKUP_REGEX.replace(LINK_REGEX.replace(raw, "$1"), "").trim()
    }

    fun countDescendants(node: OutlineNode): Int {
        var count = node.children.size
        for (c in node.children) count += countDescendants(c)
        return count
    }

    fun collapsibleIds(root: OutlineNode, minDepth: Int = 1): Set<String> {
        val ids = LinkedHashSet<String>()
        fun walk(n: OutlineNode, id: String, depth: Int) {
            if (depth >= minDepth && n.children.isNotEmpty()) ids.add(id)
            n.children.forEachIndexed { idx, c -> walk(c, "$id.$idx", depth + 1) }
        }
        walk(root, "0", 0)
        return ids
    }

    fun initialCollapsedSet(root: OutlineNode, maxVisible: Int = 44): Set<String> {
        if (1 + countDescendants(root) <= maxVisible) return emptySet()
        for (depth in listOf(3, 2, 1)) {
            val set = collapsibleIds(root, minDepth = depth)
            if (countVisible(root, set) <= maxVisible || depth == 1) return set
        }
        return emptySet()
    }

    private fun countVisible(root: OutlineNode, collapsed: Set<String>): Int {
        fun walk(n: OutlineNode, id: String): Int {
            if (id in collapsed || n.children.isEmpty()) return 1
            return 1 + n.children.indices.sumOf { idx -> walk(n.children[idx], "$id.$idx") }
        }
        return walk(root, "0")
    }

    private class MeasuredSubtree(
        val id: String,
        val node: OutlineNode,
        val depth: Int,
        val branchIndex: Int,
        val width: Float,
        val height: Float,
        val tag: String,
        val titleLines: List<String>,
        val summaryLines: List<String>,
        val isCollapsed: Boolean,
        val hiddenCount: Int,
        val children: List<MeasuredSubtree>,
        val subtreeHeight: Float,
        val maxSpanWidth: Float,
    )

    fun compute(
        root: OutlineNode,
        collapsedIds: Set<String> = emptySet(),
        direction: TreeDirection = TreeDirection.RIGHT,
        metrics: LayoutMetrics = LayoutMetrics(),
    ): TreeLayout {
        fun measure(node: OutlineNode, id: String, depth: Int, branchIdx: Int): MeasuredSubtree {
            val w = when (depth) {
                0 -> metrics.rootWidth
                1 -> metrics.branchWidth
                else -> metrics.leafWidth
            }
            val innerW = (w - metrics.padH * 2f).coerceAtLeast(80f)
            val titleUnits = (innerW / if (depth == 0) 16.5f else 14.2f).coerceAtLeast(6f)
            val summaryUnits = (innerW / 12.2f).coerceAtLeast(8f)

            val cleanTitle = stripMarkup(node.title).ifBlank { "未命名" }
            val cleanSummary = stripMarkup(node.summary).replace('\n', ' ')
            val cleanTag = stripMarkup(node.tag).take(10)

            val tLines = wrapLines(cleanTitle, titleUnits, metrics.maxTitleLines)
            val sLines = if (cleanSummary.isNotBlank()) wrapLines(cleanSummary, summaryUnits, metrics.maxSummaryLines) else emptyList()

            val tagH = if (cleanTag.isNotEmpty() && depth > 0) metrics.tagHeight else 0f
            val contentH = tagH + tLines.size * metrics.titleLineHeight +
                if (sLines.isNotEmpty()) 4f + sLines.size * metrics.summaryLineHeight else 0f
            val boxH = (contentH + metrics.padV * 2f).coerceAtLeast(42f)

            val collapsed = id in collapsedIds && node.children.isNotEmpty()
            val hidden = if (collapsed) countDescendants(node) else 0
            val kids = if (collapsed) {
                emptyList()
            } else {
                node.children.mapIndexed { idx, child ->
                    measure(child, "$id.$idx", depth + 1, if (depth == 0) idx else branchIdx)
                }
            }

            val kidsH = if (kids.isEmpty()) 0f else kids.sumOf { it.subtreeHeight.toDouble() }.toFloat() + metrics.gapY * (kids.size - 1)
            val subH = max(boxH, kidsH)
            val childSpanW = kids.maxOfOrNull { it.maxSpanWidth } ?: 0f
            val spanW = if (kids.isEmpty()) w else w + metrics.gapX + childSpanW

            return MeasuredSubtree(
                id = id,
                node = node,
                depth = depth,
                branchIndex = branchIdx,
                width = w,
                height = boxH,
                tag = cleanTag,
                titleLines = tLines,
                summaryLines = sLines,
                isCollapsed = collapsed,
                hiddenCount = hidden,
                children = kids,
                subtreeHeight = subH,
                maxSpanWidth = spanW,
            )
        }

        val rootTree = measure(root, "0", 0, -1)
        return if (direction == TreeDirection.BILATERAL && rootTree.children.size >= 2) {
            placeBilateral(rootTree, metrics)
        } else {
            placeRight(rootTree, metrics)
        }
    }

    private fun placeRight(rootTree: MeasuredSubtree, m: LayoutMetrics): TreeLayout {
        val nodes = ArrayList<PlacedTreeNode>()
        val curves = ArrayList<TreeCurve>()
        var maxR = 0f
        var maxB = 0f

        fun place(sub: MeasuredSubtree, x: Float, topY: Float): PlacedTreeNode {
            val ny = topY + (sub.subtreeHeight - sub.height) / 2f
            val placed = PlacedTreeNode(
                id = sub.id,
                node = sub.node,
                depth = sub.depth,
                branchIndex = sub.branchIndex,
                side = if (sub.depth == 0) 0 else 1,
                x = x,
                y = ny,
                width = sub.width,
                height = sub.height,
                tag = sub.tag,
                titleLines = sub.titleLines,
                summaryLines = sub.summaryLines,
                isCollapsed = sub.isCollapsed,
                hiddenCount = sub.hiddenCount,
                hasChildren = sub.node.children.isNotEmpty(),
            )
            nodes.add(placed)
            maxR = max(maxR, placed.rightX)
            maxB = max(maxB, placed.bottomY)

            if (sub.children.isNotEmpty()) {
                val kidsH = sub.children.sumOf { it.subtreeHeight.toDouble() }.toFloat() + m.gapY * (sub.children.size - 1)
                var cy = topY + (sub.subtreeHeight - kidsH) / 2f
                val childX = x + sub.width + m.gapX
                for (kid in sub.children) {
                    val kp = place(kid, childX, cy)
                    curves.add(
                        TreeCurve(
                            fromId = placed.id,
                            toId = kp.id,
                            branchIndex = kp.branchIndex.coerceAtLeast(0),
                            startX = placed.rightX,
                            startY = if (placed.depth >= 2) placed.underlineY else placed.centerY,
                            endX = kp.x,
                            endY = if (kp.depth >= 2) kp.underlineY else kp.centerY,
                        )
                    )
                    cy += kid.subtreeHeight + m.gapY
                }
            }
            return placed
        }

        place(rootTree, m.margin, m.margin)
        return TreeLayout(
            nodes = nodes,
            curves = curves,
            width = (maxR + m.margin).coerceAtLeast(m.rootWidth + m.margin * 2f),
            height = (maxB + m.margin).coerceAtLeast(180f),
            direction = TreeDirection.RIGHT,
        )
    }

    private fun placeBilateral(rootTree: MeasuredSubtree, m: LayoutMetrics): TreeLayout {
        val rightKids = ArrayList<MeasuredSubtree>()
        val leftKids = ArrayList<MeasuredSubtree>()
        var rightH = 0f
        var leftH = 0f

        for (kid in rootTree.children) {
            if (rightH <= leftH) {
                if (rightKids.isNotEmpty()) rightH += m.gapY * 1.35f
                rightKids.add(kid)
                rightH += kid.subtreeHeight
            } else {
                if (leftKids.isNotEmpty()) leftH += m.gapY * 1.35f
                leftKids.add(kid)
                leftH += kid.subtreeHeight
            }
        }

        val leftSpanW = leftKids.maxOfOrNull { it.maxSpanWidth } ?: 0f
        val rootX = m.margin + if (leftKids.isNotEmpty()) leftSpanW + m.gapX else 0f
        val totalH = maxOf(rootTree.height, rightH, leftH)
        val centerY = m.margin + totalH / 2f
        val rootY = centerY - rootTree.height / 2f

        val nodes = ArrayList<PlacedTreeNode>()
        val curves = ArrayList<TreeCurve>()
        var maxR = rootX + rootTree.width
        var maxB = rootY + rootTree.height

        val rootPlaced = PlacedTreeNode(
            id = rootTree.id,
            node = rootTree.node,
            depth = 0,
            branchIndex = -1,
            side = 0,
            x = rootX,
            y = rootY,
            width = rootTree.width,
            height = rootTree.height,
            tag = rootTree.tag,
            titleLines = rootTree.titleLines,
            summaryLines = rootTree.summaryLines,
            isCollapsed = rootTree.isCollapsed,
            hiddenCount = rootTree.hiddenCount,
            hasChildren = true,
        )
        nodes.add(rootPlaced)

        fun placeWing(sub: MeasuredSubtree, anchorX: Float, topY: Float, side: Int): PlacedTreeNode {
            val nx = if (side > 0) anchorX else anchorX - sub.width
            val ny = topY + (sub.subtreeHeight - sub.height) / 2f
            val placed = PlacedTreeNode(
                id = sub.id,
                node = sub.node,
                depth = sub.depth,
                branchIndex = sub.branchIndex,
                side = side,
                x = nx,
                y = ny,
                width = sub.width,
                height = sub.height,
                tag = sub.tag,
                titleLines = sub.titleLines,
                summaryLines = sub.summaryLines,
                isCollapsed = sub.isCollapsed,
                hiddenCount = sub.hiddenCount,
                hasChildren = sub.node.children.isNotEmpty(),
            )
            nodes.add(placed)
            maxR = max(maxR, placed.rightX)
            maxB = max(maxB, placed.bottomY)

            if (sub.children.isNotEmpty()) {
                val kidsH = sub.children.sumOf { it.subtreeHeight.toDouble() }.toFloat() + m.gapY * (sub.children.size - 1)
                var cy = topY + (sub.subtreeHeight - kidsH) / 2f
                val nextAnchor = if (side > 0) placed.rightX + m.gapX else placed.x - m.gapX
                for (kid in sub.children) {
                    val kp = placeWing(kid, nextAnchor, cy, side)
                    curves.add(
                        TreeCurve(
                            fromId = placed.id,
                            toId = kp.id,
                            branchIndex = kp.branchIndex.coerceAtLeast(0),
                            startX = if (side > 0) placed.rightX else placed.x,
                            startY = if (placed.depth >= 2) placed.underlineY else placed.centerY,
                            endX = if (side > 0) kp.x else kp.rightX,
                            endY = if (kp.depth >= 2) kp.underlineY else kp.centerY,
                        )
                    )
                    cy += kid.subtreeHeight + m.gapY
                }
            }
            return placed
        }

        var ry = centerY - rightH / 2f
        for (kid in rightKids) {
            val kp = placeWing(kid, rootPlaced.rightX + m.gapX, ry, side = 1)
            curves.add(
                TreeCurve(
                    fromId = rootPlaced.id,
                    toId = kp.id,
                    branchIndex = kp.branchIndex.coerceAtLeast(0),
                    startX = rootPlaced.rightX,
                    startY = rootPlaced.centerY,
                    endX = kp.x,
                    endY = kp.centerY,
                )
            )
            ry += kid.subtreeHeight + m.gapY * 1.35f
        }

        var ly = centerY - leftH / 2f
        for (kid in leftKids) {
            val kp = placeWing(kid, rootPlaced.x - m.gapX, ly, side = -1)
            curves.add(
                TreeCurve(
                    fromId = rootPlaced.id,
                    toId = kp.id,
                    branchIndex = kp.branchIndex.coerceAtLeast(0),
                    startX = rootPlaced.x,
                    startY = rootPlaced.centerY,
                    endX = kp.rightX,
                    endY = kp.centerY,
                )
            )
            ly += kid.subtreeHeight + m.gapY * 1.35f
        }

        return TreeLayout(
            nodes = nodes,
            curves = curves,
            width = (maxR + m.margin).coerceAtLeast(m.rootWidth + m.margin * 2f),
            height = (maxB + m.margin).coerceAtLeast(200f),
            direction = TreeDirection.BILATERAL,
        )
    }

    internal fun wrapLines(text: String, maxUnits: Float, maxLines: Int): List<String> {
        if (text.isEmpty() || maxLines <= 0) return emptyList()
        val out = ArrayList<String>()
        val buf = StringBuilder()
        var units = 0f

        for (ch in text) {
            val u = if (ch.code <= 0x7F) (if (ch == ' ') 0.35f else 0.56f) else 1.0f
            if (units + u > maxUnits && buf.isNotEmpty()) {
                if (out.size + 1 >= maxLines) {
                    val clipped = if (buf.length > 1) buf.substring(0, buf.length - 1) + "…" else "…"
                    out.add(clipped)
                    return out
                }
                out.add(buf.toString())
                buf.setLength(0)
                units = 0f
            }
            buf.append(ch)
            units += u
        }
        if (buf.isNotEmpty()) out.add(buf.toString())
        return out
    }
}
