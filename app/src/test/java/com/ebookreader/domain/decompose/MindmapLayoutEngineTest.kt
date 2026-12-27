package com.ebookreader.domain.decompose

import com.ebookreader.domain.model.OutlineNode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MindmapLayoutEngineTest {

    private fun sampleTree(): OutlineNode = OutlineNode(
        title = "全书大纲",
        summary = "一段总览摘要",
        children = listOf(
            OutlineNode(
                title = "第一卷 初出茅庐",
                summary = "少年离家踏上征途",
                children = listOf(
                    OutlineNode("第一章 启程", "离开青阳镇"),
                    OutlineNode("第二章 奇遇", "山洞获得秘籍"),
                    OutlineNode("第三章 初战", "击败强敌"),
                ),
            ),
            OutlineNode(
                title = "第二卷 风云际会",
                summary = "宗门大比与暗流涌动",
                children = listOf(
                    OutlineNode("第四章 入宗", "拜入内门"),
                    OutlineNode("第五章 大比", "一战成名"),
                ),
            ),
        ),
    )

    @Test
    fun layout_positionsAllNodesWithoutOverlapAndConnectsEveryEdge() {
        val layout = MindmapLayoutEngine.layout(sampleTree())
        // 1 root + 2 volumes + 5 chapters = 8 nodes, 7 edges
        assertEquals(8, layout.nodes.size)
        assertEquals(7, layout.edges.size)
        assertTrue(layout.contentWidth > 600f)
        assertTrue(layout.contentHeight > 200f)

        // 检查同一层级所有兄弟节点在 Y 轴互不重叠
        val byDepth = layout.nodes.groupBy { it.depth }
        for ((_, group) in byDepth) {
            val sorted = group.sortedBy { it.y }
            for (i in 1 until sorted.size) {
                assertTrue(
                    "同层节点不应重叠: ${sorted[i - 1].node.title} vs ${sorted[i].node.title}",
                    sorted[i].y >= sorted[i - 1].bottomY,
                )
            }
        }

        // 检查每条边精确连接父节点右侧中点与子节点左侧中点
        val byId = layout.nodes.associateBy { it.id }
        for (edge in layout.edges) {
            val parent = byId[edge.fromId]!!
            val child = byId[edge.toId]!!
            assertEquals(parent.rightX, edge.startX, 0.01f)
            assertEquals(parent.centerY, edge.startY, 0.01f)
            assertEquals(child.x, edge.endX, 0.01f)
            assertEquals(child.centerY, edge.endY, 0.01f)
        }
    }

    @Test
    fun layout_collapseHidesDescendantsAndSetsHiddenChildCount() {
        val root = sampleTree()
        val volumeIds = MindmapLayoutEngine.collectCollapsibleBranchIds(root, minDepth = 1)
        assertEquals(setOf("0.0", "0.1"), volumeIds)

        val collapsed = MindmapLayoutEngine.layout(root, collapsedIds = setOf("0.0"))
        // 隐藏了 0.0 下的 3 个章节 → 8 - 3 = 5 节点
        assertEquals(5, collapsed.nodes.size)
        val vol0 = collapsed.nodes.first { it.id == "0.0" }
        assertTrue(vol0.isCollapsed)
        assertEquals(3, vol0.hiddenChildCount)
    }

    @Test
    fun hitTest_findsNodeAtCenterAndReturnsNullOutside() {
        val layout = MindmapLayoutEngine.layout(sampleTree())
        val target = layout.nodes.first { it.node.title == "第二章 奇遇" }
        val hit = layout.hitTest(target.centerX, target.centerY)
        assertNotNull(hit)
        assertEquals(target.id, hit!!.id)

        assertNull(layout.hitTest(0f, 0f))
        assertNull(layout.hitTest(layout.contentWidth + 50f, layout.contentHeight + 50f))
    }

    @Test
    fun wrapText_wrapsCjkAndAsciiWithinMaxLinesWithEllipsis() {
        val longText = "这是一段非常非常长的中文标题用于测试思维导图节点自动折行以及超出最大行数上限后的省略号截断效果"
        val lines = MindmapLayoutEngine.wrapText(longText, maxUnitsPerLine = 10f, maxLines = 2)
        assertEquals(2, lines.size)
        assertTrue(lines.last().endsWith("…"))
    }
}
