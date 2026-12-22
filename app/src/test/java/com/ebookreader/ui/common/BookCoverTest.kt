package com.ebookreader.ui.common

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BookCoverTest {

    @Test
    fun paperCoverPaletteIndex_isDeterministicAndWithinBounds() {
        val titles = listOf(
            "红楼梦",
            "百年孤独",
            "The Brothers Karamazov",
            "  追忆似水年华  ",
            "1984",
            "",
            "   ",
        )
        for (title in titles) {
            val idx1 = paperCoverPaletteIndex(title, paletteSize = 6)
            val idx2 = paperCoverPaletteIndex(title.trim(), paletteSize = 6)
            assertEquals("Trimmed title should map to identical palette index", idx1, idx2)
            assertTrue("Index $idx1 out of bounds", idx1 in 0 until 6)
        }
        assertEquals(0, paperCoverPaletteIndex("任意书名", paletteSize = 0))
    }

    @Test
    fun computeCoverProgressFraction_handlesUnreadInProgressAndCompletedStates() {
        // 未开始阅读的新书（即使导入时已算出总页数）不应显示进度条
        assertEquals(0f, computeCoverProgressFraction(currentPage = 0, totalPages = 320, hasStarted = false), 1e-5f)
        assertEquals(0f, computeCoverProgressFraction(currentPage = 0, totalPages = 0, hasStarted = true), 1e-5f)

        // 已开卷停在第 0 页：显示 1/totalPages
        assertEquals(0.01f, computeCoverProgressFraction(currentPage = 0, totalPages = 100, hasStarted = true), 1e-5f)

        // 读到中段与末页
        assertEquals(0.50f, computeCoverProgressFraction(currentPage = 49, totalPages = 100, hasStarted = true), 1e-5f)
        assertEquals(1.0f, computeCoverProgressFraction(currentPage = 99, totalPages = 100, hasStarted = true), 1e-5f)
        // 越界页码安全钳制
        assertEquals(1.0f, computeCoverProgressFraction(currentPage = 150, totalPages = 100, hasStarted = true), 1e-5f)
    }
}
