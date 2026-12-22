package com.ebookreader.ui.common

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas as AndroidCanvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Shader
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.luminance

/**
 * 轻量级程序化特种纸 / 宣纸肌理工具。
 *
 * 采用 `256 × 256` 无缝周期值噪声（双层纸浆云纹 + 全覆盖细微纸齿 + 棉麻长纤维），
 * 并通过 [Matrix] 将平铺尺度放大至 `1.75f`，确保在高 DPI 手机屏幕上呈现自然可辨的真实纸感。
 */
object PaperTexture {
    private const val TILE_SIZE = 256
    private const val DISPLAY_SCALE = 1.75f

    private val lightShellBrush: ShaderBrush by lazy {
        buildBrush(generatePaperTile(isDark = false, intense = true))
    }
    private val darkShellBrush: ShaderBrush by lazy {
        buildBrush(generatePaperTile(isDark = true, intense = true))
    }
    private val lightReaderBrush: ShaderBrush by lazy {
        buildBrush(generatePaperTile(isDark = false, intense = false))
    }
    private val darkReaderBrush: ShaderBrush by lazy {
        buildBrush(generatePaperTile(isDark = true, intense = false))
    }

    private fun buildBrush(bitmap: Bitmap): ShaderBrush {
        val shader = BitmapShader(bitmap, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT)
        val matrix = Matrix().apply { setScale(DISPLAY_SCALE, DISPLAY_SCALE) }
        shader.setLocalMatrix(matrix)
        return ShaderBrush(shader)
    }

    private fun generatePaperTile(isDark: Boolean, intense: Boolean): Bitmap {
        val bitmap = Bitmap.createBitmap(TILE_SIZE, TILE_SIZE, Bitmap.Config.ARGB_8888)
        val pixels = IntArray(TILE_SIZE * TILE_SIZE)
        var state = if (isDark) 0x19991107L else 0x19990421L

        fun nextInt(bound: Int): Int {
            state = state * 6364136223846793005L + 1442695040888963407L
            val positive = (state ushr 33).toInt() and 0x7FFFFFFF
            return positive % bound
        }

        fun makeGrid(gridSize: Int): FloatArray {
            val g = FloatArray(gridSize * gridSize)
            for (i in g.indices) g[i] = nextInt(1000) / 1000f
            return g
        }

        fun samplePeriodic(grid: FloatArray, gridSize: Int, x: Int, y: Int): Float {
            val fx = x * gridSize.toFloat() / TILE_SIZE
            val fy = y * gridSize.toFloat() / TILE_SIZE
            val x0 = fx.toInt() % gridSize
            val y0 = fy.toInt() % gridSize
            val x1 = (x0 + 1) % gridSize
            val y1 = (y0 + 1) % gridSize
            val tx = fx - fx.toInt()
            val ty = fy - fy.toInt()
            // Smoothstep
            val sx = tx * tx * (3f - 2f * tx)
            val sy = ty * ty * (3f - 2f * ty)
            val v00 = grid[y0 * gridSize + x0]
            val v10 = grid[y0 * gridSize + x1]
            val v01 = grid[y1 * gridSize + x0]
            val v11 = grid[y1 * gridSize + x1]
            val top = v00 + (v10 - v00) * sx
            val bot = v01 + (v11 - v01) * sx
            return top + (bot - top) * sy
        }

        // 双层无缝周期云纹网格（模拟手工纸浆厚度不均）
        val coarse = makeGrid(16)
        val medium = makeGrid(32)
        val scale = if (intense) 1.0f else 0.68f

        for (y in 0 until TILE_SIZE) {
            for (x in 0 until TILE_SIZE) {
                val m = samplePeriodic(coarse, 16, x, y) * 0.62f +
                    samplePeriodic(medium, 32, x, y) * 0.38f
                val grain = nextInt(1000) / 1000f
                val v = (m * 0.58f + grain * 0.42f) // 0..1

                pixels[y * TILE_SIZE + x] = if (!isDark) {
                    if (v < 0.54f) {
                        val t = (0.54f - v) / 0.54f
                        val alpha = ((8f + t * 20f) * scale).toInt().coerceIn(0, 48)
                        android.graphics.Color.argb(alpha, 92, 67, 38)
                    } else {
                        val t = (v - 0.54f) / 0.46f
                        val alpha = ((4f + t * 14f) * scale).toInt().coerceIn(0, 32)
                        android.graphics.Color.argb(alpha, 255, 252, 244)
                    }
                } else {
                    if (v < 0.5f) {
                        val t = (0.5f - v) / 0.5f
                        val alpha = ((6f + t * 16f) * scale).toInt().coerceIn(0, 36)
                        android.graphics.Color.argb(alpha, 0, 0, 0)
                    } else {
                        val t = (v - 0.5f) / 0.5f
                        val alpha = ((5f + t * 15f) * scale).toInt().coerceIn(0, 32)
                        android.graphics.Color.argb(alpha, 216, 199, 168)
                    }
                }
            }
        }
        bitmap.setPixels(pixels, 0, TILE_SIZE, 0, 0, TILE_SIZE, TILE_SIZE)

        val canvas = AndroidCanvas(bitmap)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
        }

        // 有机棉麻纤维（在 4 个边缘镜像绘制保证无缝平铺）
        val fiberCount = if (intense) 220 else 150
        repeat(fiberCount) {
            val x = nextInt(TILE_SIZE).toFloat()
            val y = nextInt(TILE_SIZE).toFloat()
            val len = 10f + nextInt(17)
            val angle = nextInt(360) * Math.PI / 180.0
            val dx = (kotlin.math.cos(angle) * len).toFloat()
            val dy = (kotlin.math.sin(angle) * len).toFloat()
            paint.strokeWidth = 0.9f + (nextInt(9) / 10f)
            val baseAlpha = if (intense) 18 + nextInt(19) else 10 + nextInt(13)
            paint.color = if (!isDark) {
                if (nextInt(4) == 0) android.graphics.Color.argb((baseAlpha * 0.7f).toInt(), 255, 252, 244)
                else android.graphics.Color.argb(baseAlpha, 92, 67, 38)
            } else {
                if (nextInt(3) == 0) android.graphics.Color.argb((baseAlpha * 0.65f).toInt(), 216, 199, 168)
                else android.graphics.Color.argb(baseAlpha, 0, 0, 0)
            }
            for (ox in -1..1) {
                for (oy in -1..1) {
                    val sx = x + ox * TILE_SIZE
                    val sy = y + oy * TILE_SIZE
                    val ex = sx + dx
                    val ey = sy + dy
                    if (ex < -4 || sx > TILE_SIZE + 4 || ey < -4 || sy > TILE_SIZE + 4) continue
                    canvas.drawLine(sx, sy, ex, ey, paint)
                }
            }
        }

        // 极少量古旧宣纸微斑点
        val speckCount = if (intense) 180 else 90
        paint.style = Paint.Style.FILL
        repeat(speckCount) {
            val cx = nextInt(TILE_SIZE).toFloat()
            val cy = nextInt(TILE_SIZE).toFloat()
            val r = 0.7f + (nextInt(10) / 10f)
            val alpha = if (intense) 16 + nextInt(18) else 10 + nextInt(12)
            paint.color = if (!isDark) {
                android.graphics.Color.argb(alpha, 82, 58, 32)
            } else {
                android.graphics.Color.argb(alpha, 212, 190, 152)
            }
            canvas.drawCircle(cx, cy, r, paint)
        }

        return bitmap
    }

    internal fun shellBrush(isDark: Boolean): ShaderBrush =
        if (isDark) darkShellBrush else lightShellBrush

    internal fun readerBrush(isDark: Boolean): ShaderBrush =
        if (isDark) darkReaderBrush else lightReaderBrush
}

/** 判断当前背景色是否属于深色主题，以便在预览与真机环境下自动匹配纸纹。 */
fun isAppDarkTheme(backgroundColor: Color): Boolean = backgroundColor.luminance() < 0.3f

/** 主界面馆藏特种纸背景：底色 + 暖光微渐变 + 明显柔和边缘暗角 + 无缝宣纸云纹与棉麻纤维。 */
fun Modifier.archivalPaperBackground(
    baseColor: Color,
    isDark: Boolean = isAppDarkTheme(baseColor),
): Modifier = drawBehind {
    drawRect(color = baseColor)

    val topGlow = if (isDark) Color(0x14D2B282) else Color(0x16FFFBF2)
    val bottomShade = if (isDark) Color(0x1E000000) else Color(0x145C4326)
    drawRect(
        brush = Brush.verticalGradient(
            colors = listOf(topGlow, Color.Transparent, bottomShade),
        ),
    )

    drawRect(brush = PaperTexture.shellBrush(isDark))

    val vignetteEdge = if (isDark) Color(0x24000000) else Color(0x185C4326)
    drawRect(
        brush = Brush.radialGradient(
            colors = listOf(Color.Transparent, vignetteEdge),
            center = Offset(size.width / 2f, size.height * 0.42f),
            radius = (size.maxDimension * 0.76f).coerceAtLeast(1f),
        ),
    )
}

/**
 * 阅读器内页纸张纹理与柔和页边暗角叠加层。
 * 严格无交互（不添加 pointerInput），不影响 Readium 翻页与自定义选词坐标系。
 */
fun Modifier.readerPaperTextureOverlay(themeKey: String): Modifier = drawBehind {
    val isDark = themeKey == "dark"
    drawRect(brush = PaperTexture.readerBrush(isDark))

    val edgeColor = if (isDark) Color(0x20000000) else Color(0x165C4326)
    drawRect(
        brush = Brush.radialGradient(
            colors = listOf(Color.Transparent, edgeColor),
            center = Offset(size.width / 2f, size.height / 2f),
            radius = (size.maxDimension * 0.75f).coerceAtLeast(1f),
        ),
    )
}
