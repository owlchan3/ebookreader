package com.ebookreader.domain.decompose

import com.ebookreader.domain.model.DecomposedChapter
import com.ebookreader.domain.model.FactVerificationReport
import com.ebookreader.domain.model.OutlineNode
import com.ebookreader.domain.model.SalvagedQuote
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DecomposeJsonCodecTest {

    @Test
    fun parsePackedMapResponse_extractsChaptersLedgerEntitiesAndSalvagedQuotes() {
        val segments = listOf(
            DynamicMapPacker.ChapterSegment(0, "第一章 初入山门", 1, 1, "正文1", 4000),
            DynamicMapPacker.ChapterSegment(1, "第二章 奇遇", 1, 1, "正文2", 5200),
        )
        val llmRaw = """
            ```json
            {
              "chapters": [
                {
                  "chapterIndex": 0,
                  "title": "第一章 初入山门",
                  "summary": "韩立随三叔前往七玄门参加考核。",
                  "events": ["参加七玄门入门试炼", "被墨大夫收为弟子"],
                  "entities": [
                    {"name": "韩立", "type": "character", "role": "通过试炼拜入墨大夫门下"},
                    {"name": "墨大夫", "type": "character", "role": "收韩立为徒并暗藏图谋"}
                  ],
                  "quote": "凡人修仙，步步惊心。"
                },
                {
                  "chapterIndex": 1,
                  "title": "第二章 奇遇",
                  "summary": "韩立在后山捡到神秘绿液小瓶。",
                  "events": ["拾得掌天瓶"],
                  "entities": [
                    {"name": "韩立", "type": "character", "role": "发现神秘小瓶"},
                    {"name": "掌天瓶", "type": "concept", "role": "凝聚绿液催熟灵草"}
                  ],
                  "quote": "那小瓶通体翠绿，花纹古朴。",
                }
              ]
            }
            ```
        """.trimIndent()

        val result = DecomposeJsonCodec.parsePackedMapResponse(
            raw = llmRaw,
            segments = segments,
            bookId = 9L,
            decompositionId = 77L,
            quoteCategory = "quote",
        )

        assertEquals(2, result.chapters.size)
        assertEquals("第一章 初入山门", result.chapters[0].title)
        assertTrue(result.chapters[0].events.contains("墨大夫"))
        assertTrue(result.chapters[0].characters.contains("韩立"))
        assertEquals(4000, result.chapters[0].charCount)

        assertEquals(4, result.entities.size)
        assertEquals(77L, result.entities[0].decompositionId)
        assertEquals(9L, result.entities[0].bookId)
        assertEquals("掌天瓶", result.entities[3].entityName)
        assertEquals("concept", result.entities[3].entityType)

        assertEquals(2, result.quotes.size)
        assertEquals("凡人修仙，步步惊心。", result.quotes[0].text)
    }

    @Test
    fun parseMergedModuleResponse_handlesDelimiterProtocolAndJsonFallback() {
        val raw = """
            ===MODULE:bookSummary===
            这是一部宏大的科幻史诗。
            分三部展开文明博弈。
            ===MODULE:worldSetting===
            黑暗森林法则与技术爆炸构成底层公理。
            ===MODULE:outlineJson===
            {"title":"全书大纲","children":[{"title":"第一部","summary":"地球往事"}]}
        """.trimIndent()

        val parsed = DecomposeJsonCodec.parseMergedModuleResponse(
            raw,
            listOf("bookSummary", "worldSetting", "outlineJson"),
        )
        assertTrue(parsed["bookSummary"]!!.contains("科幻史诗"))
        assertTrue(parsed["worldSetting"]!!.contains("黑暗森林"))
        assertTrue(parsed["outlineJson"]!!.startsWith("{"))

        // JSON 回退
        val jsonRaw = """{"characters":"叶文洁、罗辑","timeline":"1967 -> 2208"}"""
        val parsedJson = DecomposeJsonCodec.parseMergedModuleResponse(jsonRaw, listOf("characters", "timeline"))
        assertEquals("叶文洁、罗辑", parsedJson["characters"])
        assertEquals("1967 -> 2208", parsedJson["timeline"])
    }

    @Test
    fun roundTrip_outlineChaptersQuotePoolAndVerificationReport() {
        val outline = OutlineNode(
            title = "《三体》全书结构",
            summary = "文明博弈",
            children = listOf(
                OutlineNode(
                    title = "第一卷",
                    summary = "红岸往事",
                    children = listOf(OutlineNode("第一章 科学边界", "纳米材料与倒计时")),
                ),
            ),
        )
        assertEquals(outline, DecomposeJsonCodec.parseOutline(DecomposeJsonCodec.encodeOutline(outline)))

        val chapters = listOf(
            DecomposedChapter("第一章", "梗概\"带引号\"\n第二行", "事件1", "张三、李四", 3200, 0),
        )
        assertEquals(chapters, DecomposeJsonCodec.decodeChapters(DecomposeJsonCodec.encodeChapters(chapters)))

        val quotes = listOf(SalvagedQuote(0, "第一章", "给岁月以文明。", "quote", verified = true))
        assertEquals(quotes, DecomposeJsonCodec.decodeQuotePool(DecomposeJsonCodec.encodeQuotePool(quotes)))

        val report = FactVerificationReport(
            totalChapters = 30,
            coveredChapters = 30,
            ledgerEntityCount = 45,
            totalQuotesSalvaged = 12,
            verifiedQuoteCount = 10,
            invalidChapterRefs = listOf("第99章"),
            ungroundedEntities = listOf("虚构人"),
            warnings = listOf("测试警告"),
        )
        val decoded = DecomposeJsonCodec.decodeVerification(DecomposeJsonCodec.encodeVerification(report))
        assertNotNull(decoded)
        assertEquals(report, decoded)
    }
}
