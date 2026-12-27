package com.ebookreader.domain.rag

import com.ebookreader.domain.model.BookChunk
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class SpoilerFilterTest {

    private val positions = listOf(
        ChunkPosition(0, "第一章 初入"),
        ChunkPosition(1, "第一章 初入"),
        ChunkPosition(2, "第二章 试炼"),
        ChunkPosition(3, "第二章 试炼"),
        ChunkPosition(4, "第三章 终局"),
    )

    @Test
    fun resolveCutoff_prefersChapterTitleAndIntraChapterProgression() {
        val locator = """{"href":"ch2.xhtml","title":"第二章 试炼","locations":{"progression":0.5,"totalProgression":0.8}}"""
        val cutoff = SpoilerFilter.resolveCutoff(locator, currentPage = 40, totalPages = 100, chunks = positions)
        assertNotNull(cutoff)
        assertEquals("第二章 试炼", cutoff!!.chapterLabel)
        // 第二章有 chunk 2, 3；progression=0.5 -> offset=ceil(0.5*1)=1 -> maxChunkIndex=3
        assertEquals(3, cutoff.maxChunkIndex)
        assertEquals(80, cutoff.progressPercent)
    }

    @Test
    fun resolveCutoff_fallsBackToTotalProgressionThenPageRatio() {
        val byTotalProg = SpoilerFilter.resolveCutoff(
            locatorJson = """{"href":"unknown.xhtml","locations":{"totalProgression":0.5}}""",
            currentPage = 10,
            totalPages = 100,
            chunks = positions,
        )
        assertNotNull(byTotalProg)
        // maxIdx=4, ceil(0.5*4)=2
        assertEquals(2, byTotalProg!!.maxChunkIndex)
        assertEquals(50, byTotalProg.progressPercent)

        val byPages = SpoilerFilter.resolveCutoff(
            locatorJson = null,
            currentPage = 25,
            totalPages = 100,
            chunks = positions,
        )
        assertNotNull(byPages)
        // maxIdx=4, ceil(0.25*4)=1
        assertEquals(1, byPages!!.maxChunkIndex)
        assertEquals(25, byPages.progressPercent)

        // 未开始阅读
        assertNull(SpoilerFilter.resolveCutoff(null, currentPage = 0, totalPages = 100, chunks = positions))
        assertNull(SpoilerFilter.resolveCutoff("""{"locations":{"totalProgression":0.0}}""", 0, 100, positions))
    }

    @Test
    fun filterChunks_onlyCapsTargetBookAndFiltersChapterDirectory() {
        val chunks = listOf(
            BookChunk(id = 1L, bookId = 10L, chunkIndex = 0, chapterTitle = "Ch1", content = "a", charOffset = 0),
            BookChunk(id = 2L, bookId = 10L, chunkIndex = 1, chapterTitle = "Ch2", content = "b", charOffset = 100),
            BookChunk(id = 3L, bookId = 10L, chunkIndex = 2, chapterTitle = "Ch3", content = "c", charOffset = 200),
            BookChunk(id = 4L, bookId = 99L, chunkIndex = 50, chapterTitle = "Ref50", content = "ref", charOffset = 5000),
        )
        val filtered = SpoilerFilter.filterChunks(chunks, mapOf(10L to 1))
        assertEquals(listOf(1L, 2L, 4L), filtered.map { it.id })

        val dir = SpoilerFilter.filterChapterDirectory(
            chapters = listOf("Ch1", "Ch2", "Ch3 终局反转"),
            allowedChapterTitles = setOf("Ch1", "Ch2"),
        )
        assertEquals(listOf("Ch1", "Ch2"), dir)
    }
}
