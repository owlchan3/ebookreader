package com.ebookreader.ui.bookshelf

import com.ebookreader.domain.model.Tag
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TagQueryParserTest {

    private val tags = listOf(
        Tag(id = 1L, name = "科幻"),
        Tag(id = 2L, name = "历史"),
        Tag(id = 3L, name = "悬疑"),
        Tag(id = 4L, name = "SciFi"),
    )

    @Test
    fun parseTagQueryFull_blankQueryReturnsEmpty() {
        val res = BookshelfViewModel.parseTagQueryFull("   ", tags)
        assertTrue(res.positiveGroups.isEmpty())
        assertTrue(res.negativeTagIds.isEmpty())
    }

    @Test
    fun parseTagQueryFull_handlesAndOrPrecedenceAndCnfDistribution() {
        // (科幻 AND 历史) OR 悬疑  =>  CNF: [[1, 3], [2, 3]]
        val res = BookshelfViewModel.parseTagQueryFull("科幻 AND 历史 OR 悬疑", tags)
        assertEquals(listOf(listOf(1L, 3L), listOf(2L, 3L)), res.positiveGroups)
        assertTrue(res.negativeTagIds.isEmpty())
    }

    @Test
    fun parseTagQueryFull_handlesCaseInsensitiveMatchAndNegation() {
        val res = BookshelfViewModel.parseTagQueryFull("scifi AND NO 历史 AND NO 不存在", tags)
        assertEquals(listOf(listOf(4L)), res.positiveGroups)
        assertEquals(setOf(2L), res.negativeTagIds)
    }

    @Test
    fun parseTagQueryFull_handlesGroupedNegationAndUnknownPositiveTag() {
        val negGroup = BookshelfViewModel.parseTagQueryFull("NO (科幻 OR 悬疑)", tags)
        assertTrue(negGroup.positiveGroups.isEmpty())
        assertEquals(setOf(1L, 3L), negGroup.negativeTagIds)

        val unknownPos = BookshelfViewModel.parseTagQueryFull("未知标签", tags)
        assertEquals(listOf(listOf(-1L)), unknownPos.positiveGroups)
    }
}
