package com.ebookreader.domain.decompose

import com.ebookreader.domain.model.AnalysisExtraPayload
import com.ebookreader.domain.model.AnalysisSection
import com.ebookreader.domain.model.DecomposedChapter
import com.ebookreader.domain.model.DialogueTurn
import com.ebookreader.domain.model.EntityNetwork
import com.ebookreader.domain.model.EntityNode
import com.ebookreader.domain.model.EntityRelation
import com.ebookreader.domain.model.LimitationNote
import com.ebookreader.domain.model.OutlineNode
import com.ebookreader.domain.model.PassageNote
import com.ebookreader.domain.model.ReadingOverview
import com.ebookreader.domain.model.RelationKind
import com.ebookreader.domain.model.SourcePassage
import com.ebookreader.domain.model.StructureView
import com.ebookreader.domain.model.StudyQuestion
import com.ebookreader.domain.model.ThreadLink
import com.ebookreader.domain.model.TreeDirection
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DecomposeJsonCodecTest {

    @Test
    fun tryParseJson_healsUnescapedInnerQuotesAndFences() {
        val raw = """
            ```json
            {
              "title": "第三章",
              "summary": "主角提到"先按兵不动"，随后转身离开。"
            }
            ```
        """.trimIndent()

        val parsed = DecomposeJsonCodec.tryParseJson(raw) as? Map<*, *>
        assertNotNull(parsed)
        assertEquals("第三章", parsed!!["title"])
        assertTrue(parsed["summary"].toString().contains("先按兵不动"))
    }

    @Test
    fun parseChapterBatch_recoversClosedItemsFromTruncatedJsonAndExtractsRelations() {
        val slices = listOf(
            ChapterSourceLoader.ChapterSlice(0, "第一章 起端", 1, 1, "正文一", 1200),
            ChapterSourceLoader.ChapterSlice(1, "第二章 交锋", 1, 1, "正文二", 1500),
        )
        // 模拟输出在第二章之后意外截断，未闭合数组与外层大括号
        val truncated = """
            {"chapters":[
              {
                "chapterIndex":0,
                "partIndex":1,
                "title":"第一章 起端",
                "summary":"林觉初到洛城，结识沈舟。",
                "weight":4,
                "topics":["洛城","漕运"],
                "events":["抵达洛城","茶楼夜谈"],
                "entities":[{"name":"林觉","aliases":["林子明"],"type":"character","role":"赴任查账"}],
                "relations":[{"src":"林觉","dst":"沈舟","rel":"结盟查案","kind":"ally","weight":3,"note":"共享账册"}],
                "quote":"洛城的水，比账本上的墨还要浑。"
              },
              {
                "chapterIndex":1,
                "partIndex":1,
                "title":"第二章 交锋",
                "summary":"盐商周氏销毁旧档
        """.trimIndent()

        val batch = DecomposeJsonCodec.parseChapterBatch(
            raw = truncated,
            segments = slices,
            bookId = 7L,
            decompositionId = 99L,
        )

        assertEquals(2, batch.chapters.size)
        assertEquals("林觉初到洛城，结识沈舟。", batch.chapters[0].summary)
        assertEquals(4, batch.chapters[0].weight)
        assertEquals(listOf("洛城", "漕运"), batch.chapters[0].topics)
        assertEquals(listOf("林子明"), batch.aliases["林觉"])
        assertEquals(1, batch.relations.size)
        assertEquals(RelationKind.COOPERATION, batch.relations[0].kind)
        assertEquals(1, batch.quotes.size)
        assertEquals("洛城的水，比账本上的墨还要浑。", batch.quotes[0].text)
    }

    @Test
    fun parseTaggedSections_handlesMarkdownDecoratedTags() {
        val raw = """
            ### <<<SECTION:bookSummary|核心命题与全书脉络>>>
            本书围绕地方财政与盐引制度展开分析 [§第一章]。

            **<<<SECTION:worldSetting|核心概念与理论前提>>>**
            - **包税制**：将征收成本转嫁给商团。
        """.trimIndent()

        val sections = DecomposeJsonCodec.parseTaggedSections(
            raw = raw,
            expectedBlueprints = listOf(
                "bookSummary" to "默认总览",
                "worldSetting" to "默认概念",
            ),
        )

        assertEquals(2, sections.size)
        assertEquals("bookSummary", sections[0].key)
        assertEquals("核心命题与全书脉络", sections[0].title)
        assertTrue(sections[0].content.contains("盐引制度"))
        assertEquals("worldSetting", sections[1].key)
        assertTrue(sections[1].content.contains("包税制"))
    }

    @Test
    fun encodeAndDecodeStructureBundle_roundTripsViewsAndExtraPayload() {
        val root = OutlineNode(
            title = "全书主题结构",
            summary = "主干说明",
            children = listOf(
                OutlineNode("分支一", "细节一", tag = "制度", anchorChapter = "第一章"),
                OutlineNode("分支二", "细节二", tag = "后果", anchorChapter = "第四章"),
            ),
        )
        val views = listOf(
            StructureView("theme", "主题脉络", "核心议题", TreeDirection.BILATERAL, root),
            StructureView("flow", "因果推演", "先后链条", TreeDirection.RIGHT, root),
        )
        val extra = AnalysisExtraPayload(
            overview = ReadingOverview(
                thesis = "围绕财政改革成败展开制度比较。",
                context = "经济史专著",
                outcome = "短期增收但长期削弱基层弹性。",
                takeaways = listOf("要点一", "要点二"),
            ),
            sections = listOf(AnalysisSection("bookSummary", "核心命题", "正文内容")),
            network = EntityNetwork(
                nodes = listOf(EntityNode("张居正", "张居正", aliases = listOf("张太岳"), importance = 0.95f)),
                relations = listOf(EntityRelation("张居正", "高拱", "政见冲突", RelationKind.OPPOSITION, weight = 3, chapterIndex = 2, chapterTitle = "第三章")),
            ),
            threads = listOf(
                ThreadLink(
                    title = "考成法伏线",
                    earlyChapter = "第二章",
                    earlyNote = "驿递积弊",
                    laterChapter = "第七章",
                    laterNote = "全面清丈",
                    explanation = "前期整顿文书传递为清丈奠定执行基础。",
                )
            ),
            passageNotes = listOf(PassageNote("天下之事，不难于立法，而难于法之必行。", "第二章", 1, "奏疏背景", "点明执行成本")),
            limitations = listOf(LimitationNote("样本范围", "南北赋役可统一折银", "江南与西北白银流通密度差异悬殊", "货币化程度高的州县", "第五章")),
            dialogue = listOf(
                DialogueTurn("a", "梳理", "赋役折银", "折银降低了实物运输损耗。", "第四章"),
                DialogueTurn("b", "追问", "银贵谷贱", "白银供给波动时农户税负如何变化？", "第五章"),
            ),
            questions = listOf(StudyQuestion("为何清丈能扩大税基？", "对比隐匿田亩", "查清豪强寄庄田后摊薄了小农税额。", "第七章")),
            sourcePassages = listOf(SourcePassage(1, "第二章", "原书段落内容", "考成法核查")),
            chapterStructures = mapOf(1 to OutlineNode("第二章内部结构", children = listOf(OutlineNode("起笔")))),
            cutoffChapterIndex = 7,
            cutoffLabel = "第七章（70%）",
        )

        val encoded = DecomposeJsonCodec.encodeStructureBundle(root, views, extra)
        val decoded = DecomposeJsonCodec.decodeStructureBundle(
            encoded,
            chapters = listOf(DecomposedChapter("第一章", "摘要"), DecomposedChapter("第二章", "摘要")),
        )

        assertEquals("全书主题结构", decoded.primaryRoot.title)
        assertEquals(2, decoded.views.size)
        assertEquals(TreeDirection.RIGHT, decoded.views[1].defaultDirection)
        assertEquals("围绕财政改革成败展开制度比较。", decoded.extra.overview?.thesis)
        assertEquals(1, decoded.extra.sections.size)
        assertEquals(listOf("张太岳"), decoded.extra.network.nodes.first().aliases)
        assertEquals(RelationKind.OPPOSITION, decoded.extra.network.relations.first().kind)
        assertEquals(1, decoded.extra.threads.size)
        assertEquals(1, decoded.extra.passageNotes.size)
        assertEquals(1, decoded.extra.limitations.size)
        assertEquals(2, decoded.extra.dialogue.size)
        assertEquals(1, decoded.extra.questions.size)
        assertEquals(1, decoded.extra.sourcePassages.size)
        assertEquals("第二章内部结构", decoded.extra.chapterStructures[1]?.title)
        assertEquals("第七章（70%）", decoded.extra.cutoffLabel)
    }

    @Test
    fun smartClip_cutsAtChineseSentenceBoundary() {
        val text = "第一句完整结束。第二句也在这里顺利收尾！第三句非常长而且在上限处还没有讲完需要被截掉"
        val clipped = DecomposeJsonCodec.smartClip(text, 24)
        assertEquals("第一句完整结束。第二句也在这里顺利收尾！", clipped)
    }
}
