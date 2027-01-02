package com.ebookreader.domain.decompose

import com.ebookreader.domain.model.AnalysisDepth
import com.ebookreader.domain.model.BookModality
import com.ebookreader.ui.decompose.DecomposePrompts
import com.ebookreader.domain.model.AnalysisExtraPayload
import com.ebookreader.domain.model.BookChunk
import com.ebookreader.domain.model.OutlineNode
import com.ebookreader.ui.decompose.AnalysisRetryGate
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.yield
import org.junit.Assert.*
import org.junit.Test

class AnalysisIntegrityTest {
    private val chunks = List(3) { BookChunk(it.toLong(), 1, it, "同一章", "片段$it", it * 3) }
    private val parts = (1..2).map { ChapterSourceLoader.ChapterSlice(0, "第一章", it, 2, "内容", 4) }

    @Test fun everyDepthPacksAllEntriesIncludingShortPoems() {
        val chapters = List(25) { ChapterSourceLoader.SourceChapter(it, "篇$it", "篇$it", "正文$it") }
        for (depth in AnalysisDepth.entries) {
            val params = DecomposePrompts.paramsFor(depth.key)
            assertTrue(params.batchMaxChars > 0 && params.batchMaxChapters > 0)
            val batches = ChapterSourceLoader.packIntoBatches(chapters, params.batchMaxChars, params.batchMaxChapters)
            assertEquals(chapters.indices.toList(), batches.flatMap { it.slices }.map { it.chapterIndex })
        }
    }

    @Test fun automaticGenreChecksTitleContentsAndIndependentEvidence() {
        fun detect(title: String, text: String = "") = BookGenreProfile.detectModality(title, emptyList(), text, "novel")
        assertEquals(BookModality.DISCRETE_REF to true, detect("现代汉语词典"))
        assertEquals(BookModality.DISCRETE_REF to true, detect("雪莱诗集"))
        assertEquals(BookModality.ARGUMENT to true, detect("西方哲学史"))
        assertEquals(BookModality.CONCEPT_STEM to true, detect("线性代数"))
        assertEquals(BookModality.CLASSICAL_HISTORY to true, detect("资治通鉴"))
        assertEquals(BookModality.NARRATIVE to true, detect("历史小说集", "诏令 年号 谥号"))
        assertFalse(detect("无题", "算法".repeat(100)).second)
        assertEquals("dictionary", BookGenreProfile.normalizeBookType("工具书与词典"))
        assertEquals("poetry", BookGenreProfile.normalizeBookType("诗词选集"))
        assertEquals("history_academic", BookGenreProfile.normalizeBookType("历史学术研究"))
        val sample = BookGenreProfile.sample(listOf("版权页", "序", "引子", "他笑着说道", "她说完转身")) { it }
        assertEquals(BookModality.NARRATIVE to true, detect("无题", sample))
    }

    @Test fun closeReadingAllowsEmptyThreadsAndLimitations() {
        val tasks = DecomposePrompts.buildSynthesisTasks("诗集", BookGenreProfile.configFor(BookModality.DISCRETE_REF),
            AnalysisDepth.DETAILED, "", "")
        val notes = tasks.single { it.kind == DecomposePrompts.TaskKind.EXTRA_NOTES }.userPrompt
        assertTrue(notes.contains("无关联时返回空数组"))
        assertTrue(notes.contains("不适用时返回空数组"))
    }

    @Test fun shortPoemsAreNotDroppedFromOverview() {
        val samples = ChapterSourceLoader.sampleRepresentativeExcerpts(chunks, targetCount = 2)
        assertEquals(2, samples.size)
        assertEquals("片段0", samples.first().text)
        assertTrue(ChapterSourceLoader.sampleRepresentativeExcerpts(chunks, targetCount = 0).isEmpty())
    }

    @Test fun readLimitSurvivesSaveReopenAndChapterExpansion() {
        val input = chunks.take(2)
        val json = DecomposeJsonCodec.encodeStructureBundle(
            OutlineNode("导读"), emptyList(), AnalysisExtraPayload(cutoffChunkIndex = 1),
        )
        val loaded = DecomposeJsonCodec.decodeStructureBundle(json).extra
        val allowed = AnalysisScope.forReport(chunks, loaded)
        assertEquals(input, allowed)
        assertFalse(ChapterSourceLoader.buildChaptersFromChunks(allowed).single().content.contains("片段2"))
        assertTrue(AnalysisScope.forReport(chunks.takeLast(1), loaded).isEmpty())
        assertTrue(AnalysisScope.forReport(chunks, AnalysisExtraPayload(cutoffChapterIndex = 0)).isEmpty())
        assertEquals(chunks, AnalysisScope.forReport(chunks, AnalysisExtraPayload()))
    }

    @Test fun changedScopeOrSourceInvalidatesCheckpoint() {
        val chapters = ChapterSourceLoader.buildChaptersFromChunks(chunks)
        val key = AnalysisScope.checkpointKey(chapters, "通读", "人物", "1")
        assertNotEquals(key, AnalysisScope.checkpointKey(chapters, "通读", "人物", "2"))
        assertNotEquals(key, AnalysisScope.checkpointKey(chapters, "通读", "主题", "1"))
        assertNotEquals(key, AnalysisScope.checkpointKey(listOf(chapters.single().copy(content = "新正文")), "通读", "人物", "1"))
    }

    @Test fun outOfOrderPartsAreCommittedOnceAndRestoredInReadingOrder() {
        val cp = ChapterCheckpoint("key", null, emptyList(), emptyList())
        fun submit(i: Int) {
            val batch = ChapterSourceLoader.ChapterBatch(i - 1, listOf(parts[i - 1]))
            val json = """[{"chapterIndex":0,"partIndex":$i,"summary":"摘要$i","entities":[{"name":"小明","aliases":["明哥"]}],"relations":[{"src":"小明","dst":"小红","rel":"同事"}],"quote":"这是需要核实的原文$i"}]"""
            val parsed = DecomposeJsonCodec.parseChapterBatch(json, batch.slices, 1, 5)
            assertTrue(parsed.complete)
            cp.add(batch, parsed)
        }
        submit(2)
        assertTrue(cp.chapters().isEmpty())
        assertTrue(cp.newEntities().isEmpty())
        assertTrue(cp.quotes().isEmpty())
        assertTrue(cp.network().relations.isEmpty())
        cp.committed()
        submit(1)
        assertEquals(2, cp.newEntities().size)
        cp.committed()
        assertTrue(cp.newEntities().isEmpty())
        val extra = DecomposeJsonCodec.decodeStructureBundle(cp.encode()).extra
        assertEquals("key", extra.checkpointKey)
        val restored = ChapterCheckpoint("key", extra,
            DecomposeJsonCodec.decodeChapters(DecomposeJsonCodec.encodeChapters(cp.chapters())),
            DecomposeJsonCodec.decodeQuotes(DecomposeJsonCodec.encodeQuotes(cp.quotes())))
        assertEquals("摘要1\n摘要2", restored.chapters().single().summary)
        assertEquals(2, restored.network().relations.size)
        assertEquals(listOf("明哥"), restored.network().nodes.single().aliases)
        assertEquals(2, restored.quotes().size)
        assertTrue(restored.newEntities().isEmpty())
    }

    @Test fun missingPartsCannotBeReplacedByOtherSummaries() {
        for (raw in listOf("", "服务不可用", """[{"chapterIndex":0,"partIndex":2,"summary":"后半章"}]""")) {
            assertFalse(DecomposeJsonCodec.parseChapterBatch(raw, parts, 1, 5).complete)
        }
    }

    @Test fun concurrentFailuresQueueAndCancellationReleasesPrompt() = runBlocking {
        withTimeout(3000) {
            val gate = AnalysisRetryGate()
            val shown = mutableListOf<Int>()
            fun ask(i: Int) = async(start = CoroutineStart.UNDISPATCHED) {
                gate.ask({ shown.add(i) }, {})
            }
            val first = ask(1)
            val second = ask(2)
            gate.progress { fail("重试提示被覆盖") }
            assertEquals(listOf(1), shown)
            gate.answer(true)
            assertTrue(first.await())
            while (shown.size < 2) yield()
            second.cancelAndJoin()
            val third = ask(3)
            gate.answer(true)
            assertTrue(third.await())
            assertEquals(listOf(1,2,3), shown)
        }
    }
}
