package com.ebookreader.domain.decompose

import com.ebookreader.domain.model.BookChunk
import com.ebookreader.domain.model.BookModality
import com.ebookreader.domain.model.ChapterEntityLedger
import com.ebookreader.domain.model.DecomposedChapter
import com.ebookreader.domain.model.EntityRelation
import com.ebookreader.domain.model.RelationKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.hypot

class ChapterAndGraphEngineTest {

    @Test
    fun buildChaptersFromChunks_deduplicatesOverlapAndDisambiguatesDuplicateTitles() {
        val sharedOverlap = "这是一段超过二十四个汉字的相邻分块滑动窗口重叠内容，用来检验拼接时不会重复出现。"
        val chunks = listOf(
            BookChunk(id = 1, bookId = 1, chunkIndex = 0, chapterTitle = "序章", content = "卷首内容前半段。$sharedOverlap", charOffset = 0),
            BookChunk(id = 2, bookId = 1, chunkIndex = 1, chapterTitle = "序章", content = "${sharedOverlap}卷首内容后半段。", charOffset = 100),
            BookChunk(id = 3, bookId = 1, chunkIndex = 2, chapterTitle = "尾声", content = "第一卷尾声文字。", charOffset = 300),
            BookChunk(id = 4, bookId = 1, chunkIndex = 3, chapterTitle = "尾声", content = "第二卷尾声文字。", charOffset = 400),
        )

        val chapters = ChapterSourceLoader.buildChaptersFromChunks(chunks)
        assertEquals(3, chapters.size)
        assertEquals("序章", chapters[0].displayTitle)
        // 验证 200 字滑窗重叠区只保留一次
        val occurrences = chapters[0].content.split(sharedOverlap).size - 1
        assertEquals(1, occurrences)
        // 同名不同位置的章节自动编号消歧
        assertEquals("尾声（#1）", chapters[1].displayTitle)
        assertEquals("尾声（#2）", chapters[2].displayTitle)
    }

    @Test
    fun packAndMergeOversizedChapter_splitsParagraphsAndRecombines() {
        val longText = (1..40).joinToString("\n") { idx ->
            "第${idx}段正文：" + "山水田园与制度沿革的具体叙述。".repeat(22)
        }
        val source = listOf(ChapterSourceLoader.SourceChapter(0, "长章", "长章", longText))
        val batches = ChapterSourceLoader.packIntoBatches(source, maxBatchChars = 5_000, maxChaptersPerBatch = 3)
        assertTrue(batches.size >= 2)
        assertTrue(batches.flatMap { it.slices }.all { it.partCount >= 2 })

        val merged = ChapterSourceLoader.mergeChapterSlices(
            listOf(
                DecomposedChapter("长章", "上半章摘要", "事件A；事件B", "甲、乙", 6000, 0, 3, listOf("财政")),
                DecomposedChapter("长章", "下半章摘要", "事件B；事件C", "乙、丙", 6000, 0, 5, listOf("军制")),
            )
        )
        assertEquals(1, merged.size)
        assertEquals(5, merged[0].weight)
        assertTrue(merged[0].summary.contains("上半章摘要") && merged[0].summary.contains("下半章摘要"))
        assertEquals("事件A；事件B；事件C", merged[0].events)
        assertEquals("甲、乙、丙", merged[0].characters)
    }

    @Test
    fun detectModality_distinguishesFiveBookStructures() {
        val (stem, _) = BookGenreProfile.detectModality(
            bookTitle = "数值分析导论",
            tocTitles = listOf("第一章 误差", "第二章 矩阵分解"),
            sampleText = "定理 2.1：设函数满足连续可微条件，下面证明该算法的收敛复杂度与方程解的存在性。",
        )
        assertEquals(BookModality.CONCEPT_STEM, stem)

        val (history, _) = BookGenreProfile.detectModality(
            bookTitle = "史记选",
            tocTitles = listOf("高祖本纪", "留侯世家", "淮阴侯列传"),
            sampleText = "诏令天下，定谥号，改明年年号。",
        )
        assertEquals(BookModality.CLASSICAL_HISTORY, history)

        val (ref, _) = BookGenreProfile.detectModality(
            bookTitle = "唐诗三百首详注",
            tocTitles = listOf("五言古诗", "七言律诗"),
            sampleText = "春眠不觉晓",
        )
        assertEquals(BookModality.DISCRETE_REF, ref)
    }

    @Test
    fun entityGraphEngine_mergesAliasesSeparatesOpponentsAndSlicesTemporally() {
        val ledger = listOf(
            ChapterEntityLedger(1, 10, 1, 0, "第一章", "刘备", "character", "起兵讨贼"),
            ChapterEntityLedger(2, 10, 1, 1, "第二章", "刘玄德", "character", "屯兵平原"),
            ChapterEntityLedger(3, 10, 1, 0, "第一章", "关羽", "character", "随军征战"),
            ChapterEntityLedger(4, 10, 1, 1, "第二章", "吕布", "character", "驻守虎牢"),
            ChapterEntityLedger(5, 10, 1, 4, "第五章", "吕布", "character", "夜袭徐州"),
        )
        val relations = listOf(
            EntityRelation("刘备", "关羽", "结义同袍", RelationKind.COOPERATION, weight = 4, chapterIndex = 0, chapterTitle = "第一章"),
            EntityRelation("刘玄德", "吕布", "收留驻小沛", RelationKind.COOPERATION, weight = 2, chapterIndex = 2, chapterTitle = "第三章"),
            EntityRelation("吕布", "刘备", "袭夺徐州", RelationKind.OPPOSITION, weight = 4, chapterIndex = 4, chapterTitle = "第五章"),
        )
        val aliases = mapOf("刘备" to listOf("刘玄德"))

        val net = EntityGraphEngine.buildNetwork(ledger, relations, aliases)
        val liu = net.nodes.firstOrNull { it.name == "刘备" }
        assertTrue(liu != null)
        assertTrue("刘玄德" in liu!!.aliases)
        assertFalse(net.nodes.any { it.name == "刘玄德" })

        val guan = net.nodes.first { it.name == "关羽" }
        val lv = net.nodes.first { it.name == "吕布" }
        assertEquals(liu.groupId, guan.groupId)
        assertNotEquals(liu.groupId, lv.groupId)

        // 按章节进度切片：第 3 章时刘吕尚为收留协作，第 5 章后标记为跨章关系变化
        val (_, earlyEdges) = EntityGraphEngine.sliceUpToChapter(net, maxChapterIndex = 2)
        val earlyLiuLv = earlyEdges.first {
            (it.sourceId == "刘备" && it.targetId == "吕布") || (it.sourceId == "吕布" && it.targetId == "刘备")
        }
        assertEquals(RelationKind.COOPERATION, earlyLiuLv.kind)
        assertFalse(earlyLiuLv.changedAcrossChapters)

        val (_, fullEdges) = EntityGraphEngine.sliceUpToChapter(net, maxChapterIndex = 5)
        val fullLiuLv = fullEdges.first {
            (it.sourceId == "刘备" && it.targetId == "吕布") || (it.sourceId == "吕布" && it.targetId == "刘备")
        }
        assertEquals(RelationKind.OPPOSITION, fullLiuLv.kind)
        assertTrue(fullLiuLv.changedAcrossChapters)
        assertTrue(fullLiuLv.historyText.contains("→"))

        // 验证力导向布局无节点圆重叠
        val layout = EntityGraphEngine.layoutForceGraph(net)
        assertEquals(net.nodes.size, layout.nodes.size)
        for (i in layout.nodes.indices) {
            for (j in i + 1 until layout.nodes.size) {
                val a = layout.nodes[i]
                val b = layout.nodes[j]
                val dist = hypot(a.x - b.x, a.y - b.y)
                assertTrue("Nodes ${a.node.name} and ${b.node.name} overlapped: dist=$dist", dist >= a.radius + b.radius)
            }
        }

        // 验证出场分布条
        val hist = EntityGraphEngine.computePresence(
            occurrences = ledger.filter { it.entityName == "吕布" },
            totalChapters = 10,
            bucketCount = 10,
        )
        assertEquals(10, hist.buckets.size)
        assertTrue(hist.buckets[1] > 0f && hist.buckets[4] > 0f)
        assertEquals(0f, hist.buckets[8], 0.001f)
    }
}
