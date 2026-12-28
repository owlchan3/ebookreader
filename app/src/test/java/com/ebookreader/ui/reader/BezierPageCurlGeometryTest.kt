package com.ebookreader.ui.reader

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BezierPageCurlGeometryTest {

    @Test
    fun solve_transitionsCleanlyFromFlatToTriangleToTrapezoidToTurnedWithoutNaN() {
        val w = 1080f
        val h = 2340f

        val flat = BezierPageCurlGeometry.solve(w, h, w, h, anchorTop = false)
        assertTrue(flat.isFlat)
        assertFalse(flat.isTurned)

        var sawTriangle = false
        var sawTrapezoid = false
        for (step in 1..99) {
            val p = step / 100f
            val pt = BezierPageCurlGeometry.touchPointForProgress(p, w, h, anchorTop = false)
            val sol = BezierPageCurlGeometry.solve(w, h, pt.x, pt.y, anchorTop = false)
            if (sol.isFlat || sol.isTurned) continue

            // 所有多边形坐标均无 NaN / Infinity
            for (poly in listOf(sol.unflippedPoly, sol.backsidePoly, sol.revealedPoly)) {
                assertTrue("Polygon must have >= 3 vertices", poly.size >= 3)
                for (v in poly) {
                    assertFalse("NaN x at p=$p", v.x.isNaN() || v.x.isInfinite())
                    assertFalse("NaN y at p=$p", v.y.isNaN() || v.y.isInfinite())
                }
            }
            if (sol.revealedPoly.size == 3) sawTriangle = true
            if (sol.revealedPoly.size == 4) sawTrapezoid = true
            // 折线始终具有斜向角度（不是垂直卷轴：foldStart.x != foldEnd.x 或 foldStart.y != foldEnd.y）
            assertTrue(sol.flapDepth > 0f)
        }
        assertTrue("Should pass through diagonal corner triangle stage", sawTriangle)
        assertTrue("Should pass through full-height trapezoid turn stage", sawTrapezoid)

        val turned = BezierPageCurlGeometry.solve(w, h, -w, h * 0.75f, anchorTop = false)
        assertTrue(turned.isTurned)
    }

    @Test
    fun reflectPoint_mapsBottomRightCornerExactlyOntoTouchPoint() {
        val w = 1000f
        val h = 2000f
        val sol = BezierPageCurlGeometry.solve(w, h, 420f, 1500f, anchorTop = false)
        assertFalse(sol.isFlat)
        assertFalse(sol.isTurned)
        val reflectedCorner = BezierPageCurlGeometry.reflectPoint(
            p = CurlPoint(w, h),
            mid = sol.foldMid,
            nx = sol.normalX,
            ny = sol.normalY,
        )
        assertEquals(sol.liftedCorner.x, reflectedCorner.x, 1e-2f)
        assertEquals(sol.liftedCorner.y, reflectedCorner.y, 1e-2f)
    }

    @Test
    fun solve_supportsTopRightAnchorCornerAsWell() {
        val w = 1080f
        val h = 2340f
        val pt = BezierPageCurlGeometry.touchPointForProgress(0.35f, w, h, anchorTop = true)
        val sol = BezierPageCurlGeometry.solve(w, h, pt.x, pt.y, anchorTop = true)
        assertFalse(sol.isFlat)
        assertFalse(sol.isTurned)
        assertTrue(sol.backsidePoly.size in 3..4)
        assertTrue(sol.unflippedPoly.size >= 4)
    }
}
