package com.ebookreader.ui.reader

import android.graphics.Bitmap
import android.graphics.Matrix
import android.graphics.Paint
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import kotlin.math.hypot

/**
 * 书籍「翻开 / 合上」拟真对角折角翻页覆层（与书内「拟真翻页」共用同一套贝塞尔折角渲染内核）：
 * - 前页与翻折纸背均为 **100% 不透明**，关闭书籍时完全盖住正文，绝不半透明透字；
 * - 从右下角向左上角斜向掀起页角翻开（而非垂直卷轴），关闭时再从左向右斜折拂回合上；
 * - 翻开完毕（`openProgress >= 0.998f`）自动移出组合树，零常驻开销。
 */
@Composable
internal fun BookOpenCloseOverlay(
    openProgress: Float,
    title: String,
    author: String,
    themeKey: String,
    modifier: Modifier = Modifier,
) {
    @Suppress("UNUSED_VARIABLE")
    val unusedMeta = title.length + author.length

    val p = openProgress.coerceIn(0f, 1f)
    if (p >= 0.998f) return

    val palette = pageCurlPaletteFor(themeKey)

    Canvas(modifier = modifier.fillMaxSize()) {
        val w = size.width
        val h = size.height
        if (w <= 1f || h <= 1f) return@Canvas
        val touch = BezierPageCurlGeometry.touchPointForProgress(
            progress = p,
            width = w,
            height = h,
            anchorTop = false,
        )
        val solution = BezierPageCurlGeometry.solve(
            width = w,
            height = h,
            touchX = touch.x,
            touchY = touch.y,
            anchorTop = false,
        )
        drawBezierPageCurl(
            solution = solution,
            palette = palette,
            frontBitmap = null,
            underBitmap = null,
        )
    }
}

internal data class PageCurlPalette(
    val paperFront: Color,
    val paperBack: Color,
    val curlHighlight: Color,
    val creaseShadow: Color,
    val castShadow: Color,
    val edgeRim: Color,
)

internal fun pageCurlPaletteFor(themeKey: String): PageCurlPalette = when (themeKey) {
    "sepia" -> PageCurlPalette(
        paperFront = Color(0xFFEFE3CC),
        paperBack = Color(0xFFE5D4B7),
        curlHighlight = Color(0xFFFFFAF0),
        creaseShadow = Color(0xFF5D462B),
        castShadow = Color(0xFF281C0F),
        edgeRim = Color(0xFF8C704D),
    )
    "sage" -> PageCurlPalette(
        paperFront = Color(0xFFE4ECE6),
        paperBack = Color(0xFFD6E3DA),
        curlHighlight = Color(0xFFF6FCF8),
        creaseShadow = Color(0xFF395443),
        castShadow = Color(0xFF142219),
        edgeRim = Color(0xFF5E7B68),
    )
    "dark" -> PageCurlPalette(
        paperFront = Color(0xFF181614),
        paperBack = Color(0xFF23201C),
        curlHighlight = Color(0xFF3B3630),
        creaseShadow = Color(0xFF000000),
        castShadow = Color(0xFF000000),
        edgeRim = Color(0xFF544D44),
    )
    else -> PageCurlPalette(
        paperFront = Color(0xFFFAF6EE),
        paperBack = Color(0xFFF0E8DA),
        curlHighlight = Color(0xFFFFFFFF),
        creaseShadow = Color(0xFF72624E),
        castShadow = Color(0xFF241D17),
        edgeRim = Color(0xFFA3927B),
    )
}

/**
 * 统一绘制拟真对角折角翻页（书内翻页与开关书共用）：
 * - [underBitmap]：仅在「向前/上一页」翻回时用于承接被盖住的离场页；正向翻页时传 null 直接透出底层真实 WebView；
 * - [frontBitmap]：正在被翻起的页面快照；开关书时传 null，绘制 100% 不透明的同主题纸面；
 * - 纸页正面与翻起纸背均严格 **100% 不透明**，绝不出现透字穿帮。
 */
internal fun DrawScope.drawBezierPageCurl(
    solution: PageCurlSolution,
    palette: PageCurlPalette,
    frontBitmap: Bitmap?,
    underBitmap: Bitmap?,
) {
    val w = size.width
    val h = size.height
    if (w <= 1f || h <= 1f) return

    // 0. 可选底层承载页（用于翻回上一页时托底，避免露出空白）
    if (underBitmap != null && !underBitmap.isRecycled) {
        drawBitmapFullBleed(underBitmap, w, h, alpha = 255)
    }

    if (solution.isTurned) return

    if (solution.isFlat) {
        if (frontBitmap != null && !frontBitmap.isRecycled) {
            drawBitmapFullBleed(frontBitmap, w, h, alpha = 255)
        } else {
            drawRect(color = palette.paperFront)
        }
        return
    }

    val unflippedPath = buildPolyPath(solution.unflippedPoly)
    val revealedPath = buildPolyPath(solution.revealedPoly)
    val backsidePath = buildCurvedBacksidePath(solution)

    val mx = solution.foldMid.x
    val my = solution.foldMid.y
    val nx = solution.normalX
    val ny = solution.normalY
    val depth = solution.flapDepth.coerceAtLeast(8f)

    // 1. 下方露出页上的斜向柔影（位于 revealedPath 内，沿法向量指向被掀页角渐隐）
    val castDepth = (depth * 0.55f).coerceIn(w * 0.04f, w * 0.24f)
    clipPath(revealedPath) {
        drawPath(
            path = revealedPath,
            brush = Brush.linearGradient(
                0.00f to palette.castShadow.copy(alpha = 0.28f),
                0.28f to palette.castShadow.copy(alpha = 0.13f),
                0.68f to palette.castShadow.copy(alpha = 0.03f),
                1.00f to Color.Transparent,
                start = Offset(mx, my),
                end = Offset(mx + nx * castDepth, my + ny * castDepth),
            ),
        )
    }

    // 2. 尚未翻起的前页（100% 不透明，彻底遮盖底层，绝不透字）
    clipPath(unflippedPath) {
        if (frontBitmap != null && !frontBitmap.isRecycled) {
            drawBitmapFullBleed(frontBitmap, w, h, alpha = 255)
        } else {
            drawRect(color = palette.paperFront)
        }
        // 被翻起的纸背投射到前页上的细微近折影（衬托纸角离开页面的立体浮起感）
        val frontShadowDepth = (depth * 0.22f).coerceIn(10f, w * 0.10f)
        drawPath(
            path = unflippedPath,
            brush = Brush.linearGradient(
                0.00f to palette.creaseShadow.copy(alpha = 0.14f),
                0.45f to palette.creaseShadow.copy(alpha = 0.04f),
                1.00f to Color.Transparent,
                start = Offset(mx, my),
                end = Offset(mx - nx * frontShadowDepth, my - ny * frontShadowDepth),
            ),
        )
    }

    // 3. 翻折过去的纸背（100% 不透明纸底 + 可选极淡镜像透墨 + 纸脊曲面高光与折痕影）
    clipPath(backsidePath) {
        // 3a. 100% 不透明纸背底色
        drawPath(path = backsidePath, color = palette.paperBack)

        // 3b. 书内拟真翻页时叠加一层 12% 透明度的精确镜像文字，模拟真实薄纸背面隐约可见的印刷墨迹
        if (frontBitmap != null && !frontBitmap.isRecycled) {
            drawReflectedBitmap(frontBitmap, w, h, mx, my, nx, ny, alpha = 30)
        }

        // 3c. 纸背曲面受光：折痕处微暗 → 拱起纸脊柔白高光 → 远端自然纸背色
        val gradEnd = Offset(mx - nx * depth, my - ny * depth)
        drawPath(
            path = backsidePath,
            brush = Brush.linearGradient(
                0.00f to palette.creaseShadow.copy(alpha = 0.20f),
                0.18f to palette.curlHighlight.copy(alpha = 0.42f),
                0.52f to palette.curlHighlight.copy(alpha = 0.14f),
                0.88f to Color.Transparent,
                1.00f to palette.creaseShadow.copy(alpha = 0.08f),
                start = Offset(mx, my),
                end = gradEnd,
            ),
        )
    }

    // 4. 翻起纸背边缘的极细纸张切口线，让折角边界清晰而不生硬
    drawPath(
        path = backsidePath,
        color = palette.edgeRim.copy(alpha = 0.24f),
        style = Stroke(width = 1.2f),
    )
}

private fun buildPolyPath(points: List<CurlPoint>): Path = Path().apply {
    if (points.isEmpty()) return@apply
    moveTo(points[0].x, points[0].y)
    for (i in 1 until points.size) {
        lineTo(points[i].x, points[i].y)
    }
    close()
}

/**
 * 为翻起的纸背构建带柔韧微弧的轮廓路径：
 * 折线两端点到被掀页角的边微微外凸，避免纯直线三角形显得像硬折纸。
 */
private fun buildCurvedBacksidePath(sol: PageCurlSolution): Path {
    val pts = sol.backsidePoly
    if (pts.size < 3) return buildPolyPath(pts)
    val bowScale = (sol.flapDepth * 0.06f).coerceIn(0f, 18f)
    return Path().apply {
        if (pts.size == 3) {
            // 三角形折角：pts = [E, A, H]
            val e = pts[0]
            val a = pts[1]
            val h = pts[2]
            moveTo(e.x, e.y)
            quadraticTo(
                (e.x + a.x) * 0.5f - sol.normalX * bowScale,
                (e.y + a.y) * 0.5f - sol.normalY * bowScale,
                a.x,
                a.y,
            )
            quadraticTo(
                (a.x + h.x) * 0.5f - sol.normalX * bowScale,
                (a.y + h.y) * 0.5f - sol.normalY * bowScale,
                h.x,
                h.y,
            )
            // 折线本身也略带极轻弧度，更贴近柔软纸页
            val foldLen = hypot(h.x - e.x, h.y - e.y)
            val foldBow = (foldLen * 0.012f).coerceIn(0f, 10f)
            quadraticTo(
                (h.x + e.x) * 0.5f - sol.normalX * foldBow,
                (h.y + e.y) * 0.5f - sol.normalY * foldBow,
                e.x,
                e.y,
            )
            close()
        } else {
            // 梯形整页翻过：pts = [E, A, A_top, T]
            val e = pts[0]
            val a = pts[1]
            val aTop = pts[2]
            val t = pts[3]
            moveTo(e.x, e.y)
            quadraticTo(
                (e.x + a.x) * 0.5f - sol.normalX * bowScale * 0.7f,
                (e.y + a.y) * 0.5f - sol.normalY * bowScale * 0.7f,
                a.x,
                a.y,
            )
            lineTo(aTop.x, aTop.y)
            quadraticTo(
                (aTop.x + t.x) * 0.5f - sol.normalX * bowScale * 0.7f,
                (aTop.y + t.y) * 0.5f - sol.normalY * bowScale * 0.7f,
                t.x,
                t.y,
            )
            val foldLen = hypot(t.x - e.x, t.y - e.y)
            val foldBow = (foldLen * 0.010f).coerceIn(0f, 10f)
            quadraticTo(
                (t.x + e.x) * 0.5f - sol.normalX * foldBow,
                (t.y + e.y) * 0.5f - sol.normalY * foldBow,
                e.x,
                e.y,
            )
            close()
        }
    }
}

private fun DrawScope.drawBitmapFullBleed(bitmap: Bitmap, w: Float, h: Float, alpha: Int) {
    drawIntoCanvas { canvas ->
        val paint = Paint(Paint.FILTER_BITMAP_FLAG).apply { this.alpha = alpha }
        val dst = android.graphics.RectF(0f, 0f, w, h)
        canvas.nativeCanvas.drawBitmap(bitmap, null, dst, paint)
    }
}

/** 按精确 Householder 镜像矩阵将前页快照反射到翻折纸背上，营造真实薄纸背面微透印刷感。 */
private fun DrawScope.drawReflectedBitmap(
    bitmap: Bitmap,
    w: Float,
    h: Float,
    mx: Float,
    my: Float,
    nx: Float,
    ny: Float,
    alpha: Int,
) {
    val r00 = 1f - 2f * nx * nx
    val r01 = -2f * nx * ny
    val r10 = -2f * nx * ny
    val r11 = 1f - 2f * ny * ny
    val tx = mx - (r00 * mx + r01 * my)
    val ty = my - (r10 * mx + r11 * my)

    val scaleX = w / bitmap.width.coerceAtLeast(1).toFloat()
    val scaleY = h / bitmap.height.coerceAtLeast(1).toFloat()

    val reflectMatrix = Matrix().apply {
        setValues(floatArrayOf(r00, r01, tx, r10, r11, ty, 0f, 0f, 1f))
        preScale(scaleX, scaleY)
    }
    drawIntoCanvas { canvas ->
        val paint = Paint(Paint.FILTER_BITMAP_FLAG).apply { this.alpha = alpha }
        canvas.nativeCanvas.drawBitmap(bitmap, reflectMatrix, paint)
    }
}
