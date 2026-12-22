package com.ebookreader.ui.common

import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.ImageShader
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.luminance
import android.graphics.Bitmap
import android.graphics.Canvas as AndroidCanvas
import android.graphics.Paint

/**
 * 轻量级程序化纸张肌理工具（确定性伪随机平铺 128×128 瓦片，启动后仅生成一次并全局缓存）。
 *
 * - [archivalPaperBackground]：用于书架、详情、设置等主界面的温润纸面底色 + 微渐变 + 细纸纤维。
 * - [readerPaperTextureOverlay]：用于阅读器内页的无交互纸纹与极微页边暗角（不挂载任何 pointerInput）。
 */
object PaperTexture {
    private const val TILE_SIZE = 128

    private val lightPaperTile: ImageBitmap by lazy { generateLightTile() }
    private val darkPaperTile: ImageBitmap by lazy { generateDarkTile() }

    val lightBrush: ShaderBrush by lazy {
        ShaderBrush(ImageShader(lightPaperTile, TileMode.Repeated, TileMode.Repeated))
    }

    val darkBrush: ShaderBrush by lazy {
        ShaderBrush(ImageShader(darkPaperTile, TileMode.Repeated, TileMode.Repeated))
    }

    private fun generateLightTile(): ImageBitmap {
        val bitmap = Bitmap.createBitmap(TILE_SIZE, TILE_SIZE, Bitmap.Config.ARGB_8888)
        val canvas = AndroidCanvas(bitmap)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        var state = 0x19990421L

        fun nextInt(bound: Int): Int {
            state = (state * 6364136223846793005L + 1442695040888963407L)
            val positive = (state ushr 33).toInt() and 0x7FFFFFFF
            return positive % bound
        }

        // 细碎暖褐纸尘颗粒
        repeat(650) {
            val x = nextInt(TILE_SIZE).toFloat()
            val y = nextInt(TILE_SIZE).toFloat()
            val alpha = nextInt(12) // 0..11
            paint.color = android.graphics.Color.argb(alpha, 92, 67, 38)
            bitmap.setPixel(x.toInt(), y.toInt(), paint.color)
        }

        // 稀疏暖白纤维高光点
        repeat(160) {
            val x = nextInt(TILE_SIZE)
            val y = nextInt(TILE_SIZE)
            val alpha = nextInt(9) // 0..8
            bitmap.setPixel(x, y, android.graphics.Color.argb(alpha, 255, 252, 244))
        }

        // 极淡短纸纤维（3–6px）
        paint.strokeWidth = 0.8f
        repeat(90) {
            val x = nextInt(TILE_SIZE).toFloat()
            val y = nextInt(TILE_SIZE).toFloat()
            val len = 3f + nextInt(4)
            val dx = if (nextInt(2) == 0) len else -len
            val dy = (nextInt(3) - 1).toFloat()
            val alpha = 5 + nextInt(8) // 5..12
            paint.color = android.graphics.Color.argb(alpha, 92, 67, 38)
            canvas.drawLine(x, y, x + dx, y + dy, paint)
        }

        return bitmap.asImageBitmap()
    }

    private fun generateDarkTile(): ImageBitmap {
        val bitmap = Bitmap.createBitmap(TILE_SIZE, TILE_SIZE, Bitmap.Config.ARGB_8888)
        var state = 0x19990421L

        fun nextInt(bound: Int): Int {
            state = (state * 6364136223846793005L + 1442695040888963407L)
            val positive = (state ushr 33).toInt() and 0x7FFFFFFF
            return positive % bound
        }

        // 极淡香槟金尘颗粒
        repeat(420) {
            val x = nextInt(TILE_SIZE)
            val y = nextInt(TILE_SIZE)
            val alpha = nextInt(9) // 0..8
            bitmap.setPixel(x, y, android.graphics.Color.argb(alpha, 216, 199, 168))
        }

        // 深烟墨噪点
        repeat(380) {
            val x = nextInt(TILE_SIZE)
            val y = nextInt(TILE_SIZE)
            val alpha = nextInt(11) // 0..10
            bitmap.setPixel(x, y, android.graphics.Color.argb(alpha, 0, 0, 0))
        }

        return bitmap.asImageBitmap()
    }
}

/** 判断当前背景色是否属于深色主题，以便在预览与真机环境下自动匹配纸纹。 */
fun isAppDarkTheme(backgroundColor: Color): Boolean = backgroundColor.luminance() < 0.3f

/** 主界面馆藏纸感背景：底色 + 极淡纵向暖亮微渐变 + 边缘暗角 + 细纸纤维平铺纹理。 */
fun Modifier.archivalPaperBackground(
    baseColor: Color,
    isDark: Boolean = isAppDarkTheme(baseColor),
): Modifier = drawBehind {
    drawRect(color = baseColor)

    val topGlow = if (isDark) Color(0x0AD2B282) else Color(0x0BFFFBF2)
    val bottomShade = if (isDark) Color(0x12000000) else Color(0x0A5C4326)
    drawRect(
        brush = Brush.verticalGradient(
            colors = listOf(topGlow, Color.Transparent, bottomShade),
        ),
    )

    val vignetteEdge = if (isDark) Color(0x14000000) else Color(0x095C4326)
    drawRect(
        brush = Brush.radialGradient(
            colors = listOf(Color.Transparent, vignetteEdge),
            center = Offset(size.width / 2f, size.height * 0.42f),
            radius = (size.maxDimension * 0.78f).coerceAtLeast(1f),
        ),
    )

    drawRect(brush = if (isDark) PaperTexture.darkBrush else PaperTexture.lightBrush)
}

/**
 * 阅读器内页纸张纹理与极微页边暗角叠加层。
 * 严格无交互（不添加 pointerInput），不影响 Readium 翻页与自定义选词坐标系。
 */
fun Modifier.readerPaperTextureOverlay(themeKey: String): Modifier = drawBehind {
    val isDark = themeKey == "dark"
    drawRect(brush = if (isDark) PaperTexture.darkBrush else PaperTexture.lightBrush)

    val edgeColor = if (isDark) Color(0x14000000) else Color(0x0D5C4326)
    drawRect(
        brush = Brush.radialGradient(
            colors = listOf(Color.Transparent, edgeColor),
            center = Offset(size.width / 2f, size.height / 2f),
            radius = (size.maxDimension * 0.76f).coerceAtLeast(1f),
        ),
    )
}
