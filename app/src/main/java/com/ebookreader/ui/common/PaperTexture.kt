package com.ebookreader.ui.common

import android.graphics.Bitmap
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageShader
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.luminance
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.sin

/**
 * 克制耐看的细棉纸 / 轻压纹馆藏纸张肌理工具。
 *
 * - 原生 1:1 像素尺度平铺（`192 × 192`），不放大、不起块、不绘制随机线条/污斑；
 * - 主界面使用「三角分布哑光纸齿 + 极微纸浆起伏 + 若隐若现横向压纹（Laid Paper）」；
 * - 阅读器内页仅叠加极淡细哑光纸齿（无压纹、无 `pointerInput`），确保小字笔画锐利清晰。
 */
object PaperTexture {
    private const val TILE_SIZE = 192

    private val lightShellBrush: ShaderBrush by lazy {
        buildBrush(generateTile(isDark = false, isShell = true))
    }
    private val darkShellBrush: ShaderBrush by lazy {
        buildBrush(generateTile(isDark = true, isShell = true))
    }
    private val lightReaderBrush: ShaderBrush by lazy {
        buildBrush(generateTile(isDark = false, isShell = false))
    }
    private val darkReaderBrush: ShaderBrush by lazy {
        buildBrush(generateTile(isDark = true, isShell = false))
    }

    private fun buildBrush(bitmap: Bitmap): ShaderBrush =
        ShaderBrush(ImageShader(bitmap.asImageBitmap(), TileMode.Repeated, TileMode.Repeated))

    private fun generateTile(isDark: Boolean, isShell: Boolean): Bitmap {
        val bitmap = Bitmap.createBitmap(TILE_SIZE, TILE_SIZE, Bitmap.Config.ARGB_8888)
        val pixels = IntArray(TILE_SIZE * TILE_SIZE)
        var state = if (isDark) 0x19991107L else 0x19990421L

        fun nextFloat(): Float {
            state = state * 6364136223846793005L + 1442695040888963407L
            val positive = (state ushr 33).toInt() and 0x7FFFFFFF
            return (positive % 10000) / 10000f
        }

        // 极柔和 8×8 周期平滑起伏（模拟自然纸浆温润呼吸感）
        val gridSize = 8
        val grid = FloatArray(gridSize * gridSize) { nextFloat() }

        fun sampleSoftWave(x: Int, y: Int): Float {
            val fx = x * gridSize.toFloat() / TILE_SIZE
            val fy = y * gridSize.toFloat() / TILE_SIZE
            val x0 = fx.toInt() % gridSize
            val y0 = fy.toInt() % gridSize
            val x1 = (x0 + 1) % gridSize
            val y1 = (y0 + 1) % gridSize
            val tx = fx - fx.toInt()
            val ty = fy - fy.toInt()
            val sx = tx * tx * (3f - 2f * tx)
            val sy = ty * ty * (3f - 2f * ty)
            val v00 = grid[y0 * gridSize + x0]
            val v10 = grid[y0 * gridSize + x1]
            val v01 = grid[y1 * gridSize + x0]
            val v11 = grid[y1 * gridSize + x1]
            val top = v00 + (v10 - v00) * sx
            val bot = v01 + (v11 - v01) * sx
            return (top + (bot - top) * sy) * 2f - 1f // -1..+1
        }

        val darkMaxAlpha = if (isShell) 9f else 5f
        val lightMaxAlpha = if (isShell) {
            if (isDark) 6f else 7f
        } else {
            5f
        }

        for (y in 0 until TILE_SIZE) {
            // 极淡横向压纹（仅主界面，192 / 6 = 32 个完整周期保证无缝平铺）
            val laidRib = if (isShell) sin(y * 2.0 * PI / 6.0).toFloat() else 0f
            for (x in 0 until TILE_SIZE) {
                // 三角分布哑光纸齿（中间集中、边缘稀疏，避免生硬电视雪花感）
                val tooth = nextFloat() + nextFloat() - 1f // -1..+1
                val wave = sampleSoftWave(x, y) // -1..+1

                val value = if (isShell) {
                    tooth * 0.68f + wave * 0.20f + laidRib * (0.12f + 0.05f * wave)
                } else {
                    tooth * 0.80f + wave * 0.20f
                }.coerceIn(-1f, 1f)

                pixels[y * TILE_SIZE + x] = if (!isDark) {
                    if (value < 0f) {
                        val a = (-value * darkMaxAlpha).toInt().coerceIn(0, darkMaxAlpha.toInt())
                        android.graphics.Color.argb(a, 92, 67, 38)
                    } else {
                        val a = (value * lightMaxAlpha).toInt().coerceIn(0, lightMaxAlpha.toInt())
                        android.graphics.Color.argb(a, 255, 253, 247)
                    }
                } else {
                    if (value < 0f) {
                        val a = (-value * darkMaxAlpha).toInt().coerceIn(0, darkMaxAlpha.toInt())
                        android.graphics.Color.argb(a, 0, 0, 0)
                    } else {
                        val a = (value * lightMaxAlpha).toInt().coerceIn(0, lightMaxAlpha.toInt())
                        android.graphics.Color.argb(a, 224, 210, 186)
                    }
                }
            }
        }
        bitmap.setPixels(pixels, 0, TILE_SIZE, 0, 0, TILE_SIZE, TILE_SIZE)
        return bitmap
    }

    internal fun shellBrush(isDark: Boolean): ShaderBrush =
        if (isDark) darkShellBrush else lightShellBrush

    internal fun readerBrush(isDark: Boolean): ShaderBrush =
        if (isDark) darkReaderBrush else lightReaderBrush

    /** 在应用冷启动后台线程预热当前深浅色对应的细棉纸贴图，避免首帧绘制阶段阻塞主线程。 */
    fun prewarmAsync(isDark: Boolean) {
        CoroutineScope(Dispatchers.Default).launch {
            runCatching {
                shellBrush(isDark)
                readerBrush(isDark)
            }
        }
    }
}

/** 判断当前背景色是否属于深色主题，以便在预览与真机环境下自动匹配纸纹。 */
fun isAppDarkTheme(backgroundColor: Color): Boolean = backgroundColor.luminance() < 0.3f

/** 主界面细棉压纹纸背景：底色 + 柔和纸面受光渐变 + 原生 1:1 哑光压纹 + 极微边缘暗角（使用 drawWithCache 缓存渐变 Shader）。 */
fun Modifier.archivalPaperBackground(
    baseColor: Color,
    isDark: Boolean = isAppDarkTheme(baseColor),
): Modifier = drawWithCache {
    val topGlow = if (isDark) Color(0x0AD2B282) else Color(0x0BFFFDF7)
    val bottomShade = if (isDark) Color(0x12000000) else Color(0x085C4326)
    val verticalBrush = Brush.verticalGradient(
        colors = listOf(topGlow, Color.Transparent, bottomShade),
    )
    val textureBrush = PaperTexture.shellBrush(isDark)
    val vignetteEdge = if (isDark) Color(0x10000000) else Color(0x095C4326)
    val radialBrush = Brush.radialGradient(
        colors = listOf(Color.Transparent, vignetteEdge),
        center = Offset(size.width / 2f, size.height * 0.42f),
        radius = (size.maxDimension * 0.78f).coerceAtLeast(1f),
    )
    onDrawBehind {
        drawRect(color = baseColor)
        drawRect(brush = verticalBrush)
        drawRect(brush = textureBrush)
        drawRect(brush = radialBrush)
    }
}

/**
 * 阅读器内页极淡哑光纸齿叠加层。
 * 严格无交互（不添加 pointerInput），无横向压纹，确保正文清晰锐利（缓存径向暗角 Shader）。
 */
fun Modifier.readerPaperTextureOverlay(themeKey: String): Modifier = drawWithCache {
    val isDark = themeKey == "dark"
    val textureBrush = PaperTexture.readerBrush(isDark)
    val edgeColor = if (isDark) Color(0x0B000000) else Color(0x065C4326)
    val radialBrush = Brush.radialGradient(
        colors = listOf(Color.Transparent, edgeColor),
        center = Offset(size.width / 2f, size.height / 2f),
        radius = (size.maxDimension * 0.78f).coerceAtLeast(1f),
    )
    onDrawBehind {
        drawRect(brush = textureBrush)
        drawRect(brush = radialBrush)
    }
}
