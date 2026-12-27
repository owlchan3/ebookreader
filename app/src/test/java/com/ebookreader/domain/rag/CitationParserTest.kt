package com.ebookreader.domain.rag

import com.ebookreader.domain.model.BookChunk
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CitationParserTest {

    @Test
    fun extractSearchNeedle_picksCleanBodyClauseAndStripsMarkdown() {
        val needle = CitationParser.extractSearchNeedle("短。\n**韩立在血色禁地之中采摘到了珍稀灵药**，随后遭遇强敌。", maxLen = 20)
        assertEquals("韩立在血色禁地之中采摘到了珍稀灵药，随后", needle)
        assertFalse(needle.contains("*"))
    }

    @Test
    fun matchTocHref_handlesExactNormalizedSubstringAndChineseArabicNumerals() {
        val toc = listOf(
            "第一章 山边小村" to "ch1.xhtml",
            "第十五章 血色试炼" to "ch15.xhtml",
            "第一百零二回 官渡鏖兵" to "ch102.xhtml",
            "项羽本纪" to "xiangyu.xhtml",
        )

        assertEquals("xiangyu.xhtml", CitationParser.matchTocHref("项羽本纪", toc))
        assertEquals("ch15.xhtml", CitationParser.matchTocHref("第15章", toc))
        assertEquals("ch102.xhtml", CitationParser.matchTocHref("第102回", toc))
        assertEquals("ch15.xhtml", CitationParser.matchTocHref("血色试炼", toc))
        assertNull(CitationParser.matchTocHref("完全不存在的章节", toc))
    }

    @Test
    fun extractCitations_combinesInlineChaptersClassicalTitlesAndRetrievedRefs() {
        val tocTitles = listOf("第一章 山边小村", "第十五章 血色试炼", "项羽本纪")
        val refs = listOf(
            CitationRef("第十五章 血色试炼", "韩立进入血色禁地后非常谨慎", chunkIndex = 30, bookId = 1L),
            CitationRef("第三章 墨大夫", "墨大夫传授口诀给韩立", chunkIndex = 5, bookId = 1L),
        )
        val answer = "据第15章与《项羽本纪》记载，此事早在【第一章 山边小村】便有伏笔。"
        val targets = CitationParser.extractCitations(answer, tocTitles, refs, maxTargets = 6)

        val titles = targets.map { it.chapterTitle }
        assertTrue(titles.contains("第一章 山边小村"))
        assertTrue(titles.contains("第十五章 血色试炼"))
        assertTrue(titles.contains("项羽本纪"))
        assertTrue(titles.contains("第三章 墨大夫"))

        val ch15 = targets.first { it.chapterTitle == "第十五章 血色试炼" }
        assertEquals("韩立进入血色禁地后非常谨慎", ch15.excerpt)
        assertEquals(30, ch15.chunkIndex)
    }

    @Test
    fun formatAiAnnotationNote_stripsReasoningAddsPrefixIdempotentlyAndCapsLength() {
        val raw = "[思考过程]\n先分析动机\n[正文]\n## 核心结论\n韩立行事极其谨慎。"
        val formatted = CitationParser.formatAiAnnotationNote(raw)
        assertEquals("【AI 陪读】\n核心结论\n韩立行事极其谨慎。", formatted)
        assertEquals(formatted, CitationParser.formatAiAnnotationNote(formatted))

        val truncated = CitationParser.formatAiAnnotationNote("甲".repeat(50), maxChars = 20)
        assertTrue(truncated.startsWith("【AI 陪读】"))
        assertTrue(truncated.endsWith("…"))
        assertTrue(truncated.length <= 21)
    }

    @Test
    fun fromChunks_filtersToPrimaryBookAndDeduplicatesAdjacentChunks() {
        val chunks = listOf(
            BookChunk(id = 1L, bookId = 1L, chunkIndex = 0, chapterTitle = "第1章", content = "第一段正文内容足够长以供定位", charOffset = 0),
            BookChunk(id = 2L, bookId = 1L, chunkIndex = 1, chapterTitle = "第1章", content = "相邻块应被去重跳过不重复", charOffset = 1000),
            BookChunk(id = 3L, bookId = 99L, chunkIndex = 0, chapterTitle = "参考书", content = "不应进入主书引用列表", charOffset = 0),
            BookChunk(id = 4L, bookId = 1L, chunkIndex = 4, chapterTitle = "第2章", content = "第二章正文内容足够长以供定位", charOffset = 4000),
        )
        val refs = CitationParser.fromChunks(chunks, primaryBookId = 1L)
        assertEquals(listOf("第1章", "第2章"), refs.map { it.chapterTitle })
    }
}
