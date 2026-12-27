package com.ebookreader.domain.decompose

import com.ebookreader.domain.model.BookModality
import com.ebookreader.domain.model.ChapterEntityLedger
import com.ebookreader.domain.model.DecomposedChapter
import com.ebookreader.domain.model.SalvagedQuote
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VolumeTreeReducerAndVerifierTest {

    @Test
    fun formatChaptersForReduce_preservesEventsAndCharacters() {
        val chapters = listOf(
            DecomposedChapter(
                title = "第一章 官渡前夜",
                summary = "袁绍大军南下。",
                events = "荀彧力主坚守官渡；许攸暗中不满",
                characters = "曹操、荀彧、许攸、袁绍",
                charCount = 5000,
                chapterIndex = 0,
            ),
        )
        val formatted = VolumeTreeReducer.formatChaptersForReduce(chapters)
        assertTrue("必须保留 summary", formatted.contains("袁绍大军南下"))
        assertTrue("必须保留 events（修复历史丢弃 bug）", formatted.contains("荀彧力主坚守官渡"))
        assertTrue("必须保留 characters（修复历史丢弃 bug）", formatted.contains("曹操、荀彧、许攸"))
    }

    @Test
    fun partitionIntoVolumes_activatesAbove32ChaptersAndBuildsThreeLevelOutline() {
        assertFalse(VolumeTreeReducer.shouldUseVolumeTree(30))
        assertTrue(VolumeTreeReducer.shouldUseVolumeTree(45))

        val chapters = (0 until 45).map { i ->
            DecomposedChapter("第${i + 1}章", "第${i + 1}章梗概", chapterIndex = i)
        }
        val buckets = VolumeTreeReducer.partitionIntoVolumes(chapters)
        assertTrue("45 章应划分为 3–5 卷", buckets.size in 3..5)
        assertEquals(45, buckets.sumOf { it.chapters.size })

        val digests = buckets.map { b ->
            VolumeTreeReducer.VolumeDigest(b.volumeIndex, b.suggestedTitle, "卷摘要", "卷事件", "卷人物", b.chapters)
        }
        val outline = VolumeTreeReducer.buildThreeLevelOutline("测试长篇", "全书总览", digests)
        assertEquals(buckets.size, outline.children.size)
        assertEquals(45, outline.children.sumOf { it.children.size })
    }

    @Test
    fun mergedReduceBatches_compresses7CallsInto2Or3WithStableSharedPrefix() {
        val stemStrategy = BookModalityRouter.strategyFor(BookModality.CONCEPT_STEM)
        val standardBatches = VolumeTreeReducer.buildMergedReduceBatches(
            strategy = stemStrategy,
            bookType = "stem",
            tier = "standard",
            bookSummaryGoal = "总结教材",
            bookSummaryLen = 600,
            needOutlineJson = true,
            focusPrompt = "热力学第二定律的边界条件",
        )
        assertEquals(2, standardBatches.size)
        assertTrue("Batch 1 预热含总结与大纲", standardBatches[0].moduleKeys.contains("bookSummary"))

        val deepBatches = VolumeTreeReducer.buildMergedReduceBatches(
            strategy = stemStrategy,
            bookType = "stem",
            tier = "deep",
            bookSummaryGoal = "总结教材",
            bookSummaryLen = 900,
            needOutlineJson = false,
            focusPrompt = "",
        )
        assertEquals(3, deepBatches.size)
        assertTrue(deepBatches[1].userPrompt.contains("索引表"))
        assertTrue(deepBatches[2].userPrompt.contains("前置知识"))
    }

    @Test
    fun factVerifier_validatesVerbatimQuotesFlagsOutOfBoundsChaptersAndUngroundedEntities() {
        val chapterTexts = mapOf(
            0 to "第一章正文：曹操字孟德，乃沛国谯县人也。宁教我负天下人，休教天下人负我。",
            1 to "第二章正文：荀彧进言迎奉天子，奠定挟天子以令诸侯之基业。",
        )
        val quotes = listOf(
            SalvagedQuote(0, "第一章", "宁教我负天下人，休教天下人负我。", "quote", verified = false),
            SalvagedQuote(1, "第二章", "这是一句大模型凭空编造的假名言！", "quote", verified = false),
        )

        val verified = DecomposeFactVerifier.verifyQuotePool(quotes, chapterTexts)
        assertTrue("真实原句应通过核验", verified[0].verified)
        assertFalse("编造假句应被剔除", verified[1].verified)

        val ledger = listOf(
            ChapterEntityLedger(1L, 1L, 1L, 0, "第一章", "曹操", "character", "出场"),
            ChapterEntityLedger(2L, 1L, 1L, 1, "第二章", "荀彧", "character", "献策"),
            ChapterEntityLedger(3L, 1L, 1L, 1, "第二章", "钢铁侠", "character", "幻觉实体"),
        )

        val report = DecomposeFactVerifier.verifyReport(
            totalBookChapters = 2,
            realChapterTitles = listOf("第一章", "第二章"),
            decomposedChapters = listOf(
                DecomposedChapter("第一章", "梗概1", chapterIndex = 0),
                DecomposedChapter("第二章", "梗概2", chapterIndex = 1),
            ),
            generatedTexts = listOf("第1章曹操出场，第2章荀彧献策，第18章决战。"),
            ledgerEntries = ledger,
            quotePool = verified,
            corpusSampleForEntityCheck = chapterTexts.values.joinToString("\n"),
        )

        assertEquals(2, report.coveredChapters)
        assertEquals(1, report.verifiedQuoteCount)
        assertEquals(listOf("第18章"), report.invalidChapterRefs)
        assertEquals(listOf("钢铁侠"), report.ungroundedEntities)
        assertTrue(report.warnings.size >= 3)
    }
}
