package com.ebookreader.ui.reader

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.sin

/** 2D 几何点（纯 Kotlin，无 Android 依赖，供 JVM 单测直接验证）。 */
data class CurlPoint(val x: Float, val y: Float)

/**
 * 拟真对角折角翻页（Bezier / 垂直平分折线几何）一次求解结果：
 * - [isFlat]：完全平贴未翻起（前页 100% 不透明覆盖屏幕）；
 * - [isTurned]：已完全翻过左书脊（后页 100% 露出）；
 * - [unflippedPoly]：尚未翻起的前页多边形（100% 不透明，绝不透字）；
 * - [backsidePoly]：翻折过去的纸背多边形（100% 不透明，与前页沿折线严密贴合）；
 * - [revealedPoly]：翻起后下方露出的下一页区域多边形；
 * - [foldStart]、[foldEnd]：斜向折痕两端点（分别落在底/顶边与右/对边）；
 * - [foldMid]、[normalX]、[normalY]：折线中点与指向被掀页角的单位法向量（用于阴影梯度与镜像矩阵）。
 */
data class PageCurlSolution(
    val isFlat: Boolean = false,
    val isTurned: Boolean = false,
    val unflippedPoly: List<CurlPoint> = emptyList(),
    val backsidePoly: List<CurlPoint> = emptyList(),
    val revealedPoly: List<CurlPoint> = emptyList(),
    val foldStart: CurlPoint = CurlPoint(0f, 0f),
    val foldEnd: CurlPoint = CurlPoint(0f, 0f),
    val liftedCorner: CurlPoint = CurlPoint(0f, 0f),
    val foldMid: CurlPoint = CurlPoint(0f, 0f),
    val normalX: Float = 1f,
    val normalY: Float = 0f,
    val flapDepth: Float = 0f,
)

/**
 * 纯 Kotlin 拟真翻页（对角折角翻页）几何求解器：
 * 统一服务于「书籍翻开 / 合上」与「书内可选拟真翻页」，通过被掀页角 `F` 与落点 `A`
 * 的垂直平分折线精确切分三块无重叠区域（未翻前页 / 翻起纸背 / 下方露出页），
 * 同时正确处理折线落于右边（三角折角）与跨过顶/底边（梯形整页翻过）两种阶段。
 */
object BezierPageCurlGeometry {

    /**
     * 将归一化进度 `p ∈ [0, 1]` 映射为自然对角翻页弧线上的触点 `A(x, y)`：
     * - `p = 0`：右下角平贴 `(w, h)`；
     * - 中段：自然向左上方微抬掀角，形成明显的斜向折角纸背（绝非垂直卷轴）；
     * - `p = 1`：页角滑出左侧 `(-0.98w, h * 0.72)`，折线平稳抵达左书脊 `x = 0`。
     */
    fun touchPointForProgress(
        progress: Float,
        width: Float,
        height: Float,
        anchorTop: Boolean = false,
    ): CurlPoint {
        val p = progress.coerceIn(0f, 1f)
        if (p <= 0.001f) return CurlPoint(width, if (anchorTop) 0f else height)
        if (p >= 0.999f) return CurlPoint(-width * 1.02f, if (anchorTop) height * 0.24f else height * 0.76f)

        // X 轴从右缘 w 平滑掠过屏幕至左侧 -1.02w（当 ax = -w 时折线恰好抵达左书脊 x = 0）
        val ax = width * (1f - 2.02f * p)
        // Y 轴沿柔和弧线向内抬起，确保整段翻页始终具有自然的斜向纸角（类似拇指斜掀书角）
        val lift = height * (0.28f * sin(PI * p.toDouble()).toFloat() + 0.14f * p)
        val ay = if (anchorTop) lift.coerceIn(2f, height * 0.45f)
        else (height - lift).coerceIn(height * 0.55f, height - 2f)
        return CurlPoint(ax, ay)
    }

    /** 点 `P` 关于过 `M`、法向量为 `(nx, ny)`（非零）的直线的精确镜像点。 */
    fun reflectPoint(
        p: CurlPoint,
        mid: CurlPoint,
        nx: Float,
        ny: Float,
    ): CurlPoint {
        val len2 = nx * nx + ny * ny
        if (len2 < 1e-6f) return p
        val dot = (p.x - mid.x) * nx + (p.y - mid.y) * ny
        val factor = 2f * dot / len2
        return CurlPoint(p.x - factor * nx, p.y - factor * ny)
    }

    /**
     * 计算当前触点 `touch` 下的完整拟真折角几何。
     * 保证无 NaN、无除零、且 `unflippedPoly` 与 `revealedPoly` 严密拼接铺满整屏（100% 不透明不透字）。
     */
    fun solve(
        width: Float,
        height: Float,
        touchX: Float,
        touchY: Float,
        anchorTop: Boolean = false,
    ): PageCurlSolution {
        if (width <= 1f || height <= 1f) return PageCurlSolution(isFlat = true)

        val fx = width
        val fy = if (anchorTop) 0f else height
        val oppositeY = if (anchorTop) height else 0f

        // 触点几乎未离开页角 → 完全平贴
        if (touchX >= width - 1.5f && abs(touchY - fy) <= 2f) {
            return PageCurlSolution(isFlat = true)
        }
        // 触点已越过左对称点 (-w) → 整页完全翻过去
        if (touchX <= -width * 0.99f) {
            return PageCurlSolution(isTurned = true)
        }

        // 限制触点不贴死水平/垂直退化线，避免除零并保持真实斜折角
        val ax = touchX.coerceIn(-width * 0.99f, width - 1.5f)
        val rawAy = touchY.coerceIn(1f, height - 1f)
        val minDy = (height * 0.02f).coerceAtLeast(2f)
        val ay = if (anchorTop) {
            rawAy.coerceAtLeast(minDy)
        } else {
            rawAy.coerceAtMost(height - minDy)
        }

        val mx = (ax + fx) * 0.5f
        val my = (ay + fy) * 0.5f
        val rawNx = fx - ax // > 0，指向右缘页角
        val rawNy = fy - ay // anchorTop=false 时 > 0（指向下），anchorTop=true 时 < 0（指向上）
        val nLen = hypot(rawNx, rawNy).coerceAtLeast(1e-4f)
        val nx = rawNx / nLen
        val ny = rawNy / nLen
        val mid = CurlPoint(mx, my)

        // 垂直平分线方程：(x - mx) * nx + (y - my) * ny = 0
        // 1. 与锚点所在水平边（y = fy）的交点 E
        val exRaw = mx - (fy - my) * (ny / nx.coerceAtLeast(1e-4f))
        if (exRaw <= 0.5f) {
            // 折线在底/顶边已完全越过左书脊 → 视为完全翻过
            return PageCurlSolution(isTurned = true)
        }
        val ex = exRaw.coerceIn(0f, width)
        val ePt = CurlPoint(ex, fy)

        // 2. 与右边缘（x = w）的交点 H
        val hyRaw = if (abs(ny) > 1e-4f) my - (width - mx) * (nx / ny) else oppositeY

        val foldInsideRightEdge = if (anchorTop) hyRaw in 0f..height else hyRaw in 0f..height

        val cornerF = CurlPoint(fx, fy)
        val cornerOpposite = CurlPoint(fx, oppositeY)
        val liftedA = CurlPoint(ax, ay)

        val unflipped: List<CurlPoint>
        val backside: List<CurlPoint>
        val revealed: List<CurlPoint>
        val foldEnd: CurlPoint

        if (foldInsideRightEdge) {
            // 阶段 1：折角三角形（折线一端在锚点水平边 E，另一端在右边缘 H）
            val hPt = CurlPoint(width, hyRaw.coerceIn(0f, height))
            foldEnd = hPt
            revealed = listOf(ePt, cornerF, hPt)
            backside = listOf(ePt, liftedA, hPt)
            unflipped = if (anchorTop) {
                listOf(CurlPoint(0f, 0f), ePt, hPt, CurlPoint(width, height), CurlPoint(0f, height))
            } else {
                listOf(CurlPoint(0f, 0f), CurlPoint(width, 0f), hPt, ePt, CurlPoint(0f, height))
            }
        } else {
            // 阶段 2：整页大翻梯形（折线跨过整个高度，另一端落在对侧水平边 y = oppositeY 上的 T）
            val txRaw = mx - (oppositeY - my) * (ny / nx.coerceAtLeast(1e-4f))
            val tx = txRaw.coerceIn(0f, width)
            val tPt = CurlPoint(tx, oppositeY)
            val liftedOpposite = reflectPoint(cornerOpposite, mid, nx, ny)
            foldEnd = tPt
            revealed = listOf(ePt, cornerF, cornerOpposite, tPt)
            backside = listOf(ePt, liftedA, liftedOpposite, tPt)
            unflipped = if (anchorTop) {
                listOf(CurlPoint(0f, 0f), ePt, tPt, CurlPoint(0f, height))
            } else {
                listOf(CurlPoint(0f, 0f), tPt, ePt, CurlPoint(0f, height))
            }
        }

        // 被掀页角到折线的垂直距离（即翻起纸背的有效宽度，用于阴影与光照梯度尺度）
        val flapDepth = abs((liftedA.x - mx) * nx + (liftedA.y - my) * ny).coerceAtLeast(4f)

        return PageCurlSolution(
            isFlat = false,
            isTurned = false,
            unflippedPoly = unflipped,
            backsidePoly = backside,
            revealedPoly = revealed,
            foldStart = ePt,
            foldEnd = foldEnd,
            liftedCorner = liftedA,
            foldMid = mid,
            normalX = nx,
            normalY = ny,
            flapDepth = flapDepth,
        )
    }
}
