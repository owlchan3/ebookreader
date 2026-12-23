package com.ebookreader.domain.rag

import com.ebookreader.domain.model.BookModality
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ClassicalQueryBridgerTest {

    @Test
    fun isClassicalContext_detectsModalitiesTitlesTagsAndChapters() {
        assertTrue(
            ClassicalQueryBridger.isClassicalContext(
                activeProfileModality = BookModality.CLASSICAL_HISTORY,
                hasClassicalStackBlock = false,
                decomposedBookType = null,
                bookTitle = "随便什么书",
                bookTags = emptySet(),
            )
        )
        assertTrue(
            ClassicalQueryBridger.isClassicalContext(
                activeProfileModality = BookModality.ALL,
                hasClassicalStackBlock = true,
                decomposedBookType = null,
                bookTitle = "通鉴笔记",
                bookTags = emptySet(),
            )
        )
        assertTrue(
            ClassicalQueryBridger.isClassicalContext(
                activeProfileModality = BookModality.ALL,
                hasClassicalStackBlock = false,
                decomposedBookType = "history",
                bookTitle = "二十四史选读",
                bookTags = emptySet(),
            )
        )
        assertTrue(
            ClassicalQueryBridger.isClassicalContext(
                activeProfileModality = BookModality.ALL,
                hasClassicalStackBlock = false,
                decomposedBookType = null,
                bookTitle = "资治通鉴",
                bookTags = emptySet(),
            )
        )
        assertTrue(
            ClassicalQueryBridger.isClassicalContext(
                activeProfileModality = BookModality.ALL,
                hasClassicalStackBlock = false,
                decomposedBookType = null,
                bookTitle = "古卷残编",
                bookTags = setOf("史料"),
            )
        )
        assertTrue(
            ClassicalQueryBridger.isClassicalContext(
                activeProfileModality = BookModality.ALL,
                hasClassicalStackBlock = false,
                decomposedBookType = null,
                bookTitle = "未知合集",
                bookTags = emptySet(),
                sampleChapterTitles = listOf("五帝本纪第一", "项羽本纪第七"),
            )
        )
        assertFalse(
            ClassicalQueryBridger.isClassicalContext(
                activeProfileModality = BookModality.NARRATIVE,
                hasClassicalStackBlock = false,
                decomposedBookType = "webnovel",
                bookTitle = "凡人修仙传",
                bookTags = setOf("仙侠", "修真"),
                sampleChapterTitles = listOf("第一章 山边小村", "第二章 青牛镇"),
            )
        )
    }

    @Test
    fun bridgeLocalTerms_expandsClassicalEquivalentsAndLoreAliases() {
        val aliasMap = mapOf("王安石" to listOf("王安石", "介甫", "半山"))
        val bridged = ClassicalQueryBridger.bridgeLocalTerms("王安石变法的赋税改革和军队后勤", aliasMap)
        assertTrue(bridged.isNotEmpty())
        val joined = bridged.joinToString(" | ")
        assertTrue(joined.contains("变法") || joined.contains("改制"))
        assertTrue(joined.contains("赋"))
        assertTrue(joined.contains("粮"))
        assertTrue(joined.contains("介甫"))

        val augmented = ClassicalQueryBridger.augmentLocalQueries("王安石变法的赋税改革", aliasMap)
        assertEquals("王安石变法的赋税改革", augmented.first())
        assertTrue(augmented.size >= 2)
    }

    @Test
    fun parseExpandedQueries_stripsNumberingLabelsAndFallsBack() {
        val raw = """
            1. 现代词：王安石变法 赋税
            2、文言词：青苗法 均输 赋役 改制
            - 异名：王介甫 荆公
            • 熙宁变法 卷一
            5. 多余的第五条
        """.trimIndent()

        val parsed = ClassicalQueryBridger.parseExpandedQueries(raw, "回退词", maxQueries = 4)
        assertEquals(
            listOf("王安石变法 赋税", "青苗法 均输 赋役 改制", "王介甫 荆公", "熙宁变法 卷一"),
            parsed,
        )
        assertEquals(listOf("原问题"), ClassicalQueryBridger.parseExpandedQueries("   \n\n  ", "原问题"))
    }
}
