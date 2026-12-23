package com.ebookreader.domain.rag

import com.ebookreader.domain.model.BookChunk
import com.ebookreader.domain.model.DecomposedChapter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EntityArcTrackerTest {

    @Test
    fun isLongArcQuery_distinguishesArcIntentFromNarrowLookup() {
        assertTrue(EntityArcTracker.isLongArcQuery("梳理一下孟德的一生经历了什么"))
        assertTrue(EntityArcTracker.isLongArcQuery("曹操在全书的出场和成长脉络"))
        assertTrue(EntityArcTracker.isLongArcQuery("王安石变法这条线的来龙去脉和最终结局"))
        assertTrue(EntityArcTracker.isLongArcQuery("总结韩立如何一步步蜕变的"))

        assertFalse(EntityArcTracker.isLongArcQuery("韩立怎么筑基的"))
        assertFalse(EntityArcTracker.isLongArcQuery("第3章发生了什么"))
        assertFalse(EntityArcTracker.isLongArcQuery(""))
    }

    @Test
    fun analyze_reusesLorebookAliasMapAndCoversFullSpanWithoutClimaxMonopoly() {
        val aliasMap = mapOf(
            "曹操" to listOf("曹操", "孟德", "曹公"),
            "袁绍" to listOf("袁绍", "本初"),
        )

        val chunks = (0 until 60).map { idx ->
            val (chapter, content) = when (idx) {
                0 -> "第一回 宴桃园" to "此时孟德初入洛阳，任北部尉。"
                24 -> "第二十五回 屯土山" to "曹公礼遇关羽，赐袍赠马。"
                in 54..59 -> "第五${idx - 49}回 赤壁终局" to "曹操 ".repeat(8) + "率大军南下。"
                else -> "第${idx + 1}回 过渡" to "天下群雄并起，各自征伐。"
            }
            BookChunk(
                id = idx.toLong() + 1L,
                bookId = 1L,
                chunkIndex = idx,
                chapterTitle = chapter,
                content = content,
                charOffset = idx * 1000,
            )
        }

        val result = EntityArcTracker.analyze(
            query = "梳理孟德的完整经历",
            chunks = chunks,
            aliasMap = aliasMap,
            bucketCount = 6,
            maxWindows = 6,
        )

        assertNotNull(result)
        val arc = result!!
        assertEquals(listOf("曹操"), arc.entities.map { it.canonicalName })
        assertTrue(arc.appearanceMapText.contains("孟德"))
        assertTrue(arc.appearanceMapText.contains("曹公"))

        val selectedIndices = arc.windows.map { it.chunk.chunkIndex }
        // 严格升序
        assertEquals(selectedIndices.sorted(), selectedIndices)
        // 首（idx=0，仅提及别名孟德）、中（idx=24，仅提及别名曹公）、尾（54..59）全部覆盖
        assertTrue(selectedIndices.contains(0))
        assertTrue(selectedIndices.contains(24))
        assertTrue(selectedIndices.any { it in 54..59 })
    }

    @Test
    fun analyze_fallbackExtractionAndDenseSnippetWindow() {
        val longText = "前情铺垫。".repeat(120) +
            "关键段落：韩立进入血色禁地，韩立采摘灵药，韩立击杀强敌。" +
            "后文环境描写。".repeat(120)

        val chunks = listOf(
            BookChunk(id = 1L, bookId = 2L, chunkIndex = 0, chapterTitle = "第1章", content = longText, charOffset = 0),
        )
        val result = EntityArcTracker.analyze(
            query = "梳理一下韩立的全书经历",
            chunks = chunks,
            aliasMap = emptyMap(),
            maxWindowChars = 160,
        )
        assertNotNull(result)
        val arc = result!!
        assertEquals(listOf("韩立"), arc.entities.map { it.canonicalName })
        assertEquals(3, arc.totalMentions)
        assertTrue(arc.windows.first().snippet.contains("韩立采摘灵药"))
        assertTrue(arc.windows.first().snippet.length <= 162)

        // 若书中 0 命中，返回 null 供上层平滑回退混合检索
        val missing = EntityArcTracker.analyze("梳理一下不存在角色的经历", chunks, emptyMap())
        assertNull(missing)
    }

    @Test
    fun antiSpoilerThenLongArc_neverLeaksFutureChapters() {
        val aliasMap = mapOf("韩立" to listOf("韩立", "韩老魔"))
        val chunks = listOf(
            BookChunk(id = 1L, bookId = 7L, chunkIndex = 0, chapterTitle = "第一章 山边小村", content = "韩立拜入七玄门。", charOffset = 0),
            BookChunk(id = 2L, bookId = 7L, chunkIndex = 1, chapterTitle = "第二章 墨大夫", content = "韩立修习长春功。", charOffset = 1000),
            BookChunk(id = 3L, bookId = 7L, chunkIndex = 2, chapterTitle = "第一百章 飞升", content = "韩老魔渡劫飞升灵界。", charOffset = 2000),
        )
        val filtered = SpoilerFilter.filterChunks(chunks, mapOf(7L to 1))
        val arc = EntityArcTracker.analyze("韩立的一生经历了什么", filtered, aliasMap)
        assertNotNull(arc)
        assertFalse(arc!!.appearanceMapText.contains("第一百章"))
        assertTrue(arc.windows.all { it.chunk.chunkIndex <= 1 })
    }

    @Test
    fun filterDecomposedChaptersForEntities_matchesAliases() {
        val entities = listOf(ResolvedEntity("曹操", listOf("曹操", "孟德")))
        val chapters = listOf(
            DecomposedChapter("第一回", "群雄讨董", "孟德献刀", "董卓"),
            DecomposedChapter("第二回", "江东争霸", "孙策渡江", "周瑜"),
            DecomposedChapter("第三回", "官渡之战", "以少胜多", "曹操、袁绍"),
        )
        val matched = EntityArcTracker.filterDecomposedChaptersForEntities(chapters, entities)
        assertEquals(listOf("第一回", "第三回"), matched.map { it.title })
    }
}
