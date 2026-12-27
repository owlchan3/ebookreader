package com.ebookreader.ui.common

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class VerticalScrollbarMathTest {

    @Test
    fun computeVariableItemFraction_handlesTopBottomAndVariableHeightsSmoothly() {
        // 顶部精确为 0
        assertEquals(
            0f,
            computeVariableItemFraction(
                canScrollBackward = false,
                canScrollForward = true,
                totalItems = 50,
                firstIndex = 0,
                firstVisiblePortionPassed = 0f,
                lastIndex = 5,
                lastVisiblePortionShown = 0.5f,
            ),
            1e-4f,
        )

        // 底部精确为 1
        assertEquals(
            1f,
            computeVariableItemFraction(
                canScrollBackward = true,
                canScrollForward = false,
                totalItems = 50,
                firstIndex = 44,
                firstVisiblePortionPassed = 0.2f,
                lastIndex = 49,
                lastVisiblePortionShown = 1f,
            ),
            1e-4f,
        )

        // 2 个超高卡片（每张卡片是视口 2 倍高，单屏仅显示 0.5 张卡片）仍单调递增
        val p1 = computeVariableItemFraction(true, true, 2, 0, 0.5f, 0, 1.0f)
        val p2 = computeVariableItemFraction(true, true, 2, 1, 0.0f, 1, 0.5f)
        assertTrue("滚过第一张卡片时进度应单调递增: $p1 < $p2", p1 < p2)
        assertTrue(p1 in 0.2f..0.45f)
        assertTrue(p2 in 0.55f..0.8f)
    }

    @Test
    fun fractionToScrollPosition_mapsBoundariesAndMidpointAccurately() {
        assertEquals(0 to 0, fractionToScrollPosition(0f, 100f, 100, 1, 500f))
        val (midIdx, _) = fractionToScrollPosition(0.5f, 100f, 100, 1, 500f)
        // scrollableRows = 100 - 5 = 95, 0.5 * 95 = 47.5
        assertEquals(47, midIdx)
        val (endIdx, _) = fractionToScrollPosition(1f, 100f, 100, 1, 500f)
        assertEquals(95, endIdx)
    }
}
