package com.ebookreader.domain.decompose

import com.ebookreader.domain.model.AnalysisExtraPayload
import com.ebookreader.domain.model.AnalysisSection
import com.ebookreader.domain.model.BookDecomposition
import com.ebookreader.domain.model.ChapterEntityLedger
import com.ebookreader.domain.model.DecomposedChapter
import com.ebookreader.domain.model.OutlineNode
import com.ebookreader.domain.model.ReadingOverview
import com.ebookreader.domain.model.SalvagedQuote
import com.ebookreader.domain.model.StructureView
import com.ebookreader.domain.model.TreeDirection
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StructureAndExportTest {

    private fun sampleTree(): OutlineNode = OutlineNode(
        title = "**《制度与变迁》核心结构**",
        summary = "分析财税与行政成本 [§第一章]",
        children = (1..5).map { b ->
            OutlineNode(
                title = "一级主题 $b",
                summary = "关于第 $b 部分的机制概括与现实约束",
                tag = "模块$b",
                anchorChapter = "第${b}章",
                children = (1..3).map { leaf ->
                    OutlineNode(
                        title = "子论点 $b.$leaf",
                        summary = "具体实证与边界条件说明",
                        anchorChapter = "第${b}章",
                    )
                },
            )
        },
    )

    @Test
    fun structureLayoutEngine_placesNodesWithoutOverlapInBothDirections() {
        val tree = sampleTree()
        for (dir in listOf(TreeDirection.BILATERAL, TreeDirection.RIGHT)) {
            val layout = StructureLayoutEngine.compute(root = tree, direction = dir)
            assertEquals(1 + 5 + 15, layout.nodes.size)
            assertEquals(5 + 15, layout.curves.size)
            // 标记符号与引用角标在结构图中应被剥离干净
            assertFalse(layout.nodes.first().titleLines.joinToString("").contains("**"))
            assertFalse(layout.nodes.first().summaryLines.joinToString("").contains("[§"))

            for (i in layout.nodes.indices) {
                for (j in i + 1 until layout.nodes.size) {
                    val a = layout.nodes[i]
                    val b = layout.nodes[j]
                    val overlapX = a.x < b.rightX - 1f && a.rightX - 1f > b.x
                    val overlapY = a.y < b.bottomY - 1f && a.bottomY - 1f > b.y
                    assertFalse("Tree nodes ${a.id} and ${b.id} overlapped in $dir", overlapX && overlapY)
                }
            }

            val branch = layout.nodes.first { it.depth == 1 }
            assertNotNull(layout.hitTestBadge(branch.badgeX, branch.badgeY))
            assertEquals(branch.id, layout.hitTestNode(branch.centerX, branch.centerY)?.id)
        }
    }

    @Test
    fun verifyAnalysis_checksQuotesAndFlagsOutOfBoundsChapters() {
        val chapterTexts = mapOf(
            0 to "夫战，勇气也。一鼓作气，再而衰，三而竭。",
            1 to "政通人和，百废俱兴，乃重修岳阳楼。",
        )
        val quotes = listOf(
            SalvagedQuote(0, "第一章", "一鼓作气，再而衰，三而竭。"),
            SalvagedQuote(1, "第二章", "这句在原文中根本不存在所以应当被标为未核实。"),
        )
        val (checked, summary) = AnalysisExporter.verifyAnalysis(
            totalBookChapters = 2,
            decomposedChapters = listOf(DecomposedChapter("第一章", "曹刿论战"), DecomposedChapter("第二章", "岳阳楼记")),
            generatedTexts = listOf("前文见第一章，后文第9章另有展开。"),
            ledger = listOf(ChapterEntityLedger(1, 1, 1, 0, "第一章", "一鼓作气")),
            quotes = quotes,
            chapterTexts = chapterTexts,
        )

        assertTrue(checked[0].verified)
        assertFalse(checked[1].verified)
        assertEquals(1, summary.verifiedQuotes)
        assertTrue("第9章" in summary.invalidChapterRefs)
    }

    @Test
    fun exporter_producesCleanMarkdownAndValidOpml() {
        val root = sampleTree()
        val d = BookDecomposition(
            id = 3L,
            bookId = 1L,
            bookType = "humanities",
            modality = "argument",
            tier = "deep",
            reportTitle = "细读",
            outline = root,
            structureViews = listOf(StructureView("theme", "主题脉络", "", TreeDirection.BILATERAL, root)),
            extra = AnalysisExtraPayload(
                overview = ReadingOverview(thesis = "核心结论清晰", takeaways = listOf("第一点", "第二点")),
                sections = listOf(AnalysisSection("bookSummary", "核心命题与全书脉络", "正文段落内容。")),
            ),
            chapters = (1..5).map { DecomposedChapter("第${it}章", "第${it}章摘要") },
            status = "done",
        )

        val md = AnalysisExporter.toMarkdown(d, bookTitle = "制度与变迁", author = "周某")
        assertTrue(md.contains("# 制度与变迁"))
        assertTrue(md.contains("## 要点速览"))
        assertTrue(md.contains("## 核心命题与全书脉络"))
        assertTrue(md.contains("## 结构脉络"))

        val opml = AnalysisExporter.toOpml(root, bookTitle = "制度与变迁", author = "周某")
        assertTrue(opml.startsWith("<?xml version=\"1.0\" encoding=\"UTF-8\"?>"))
        assertTrue(opml.contains("<opml version=\"2.0\">"))
        assertTrue(opml.contains("一级主题 1"))

        assertEquals("第2章", AnalysisExporter.resolveJumpChapter(root.children[1], d.chapters))
    }
}
