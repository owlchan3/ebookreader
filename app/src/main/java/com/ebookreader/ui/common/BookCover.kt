package com.ebookreader.ui.common

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.ebookreader.ui.theme.EBookTheme
import com.ebookreader.ui.theme.PaperCoverSwatch

/**
 * 根据书名稳定映射莫兰迪/宣纸书封色板下标（FNV-1a 确定性哈希，跨进程/跨设备恒定）。
 */
internal fun paperCoverPaletteIndex(title: String, paletteSize: Int): Int {
    if (paletteSize <= 0) return 0
    val normalized = title.trim()
    if (normalized.isEmpty()) return 0
    var hash = 0x811c9dc5L
    for (ch in normalized) {
        hash = hash xor ch.code.toLong()
        hash = (hash * 0x01000193L) and 0xFFFFFFFFL
    }
    return ((hash and 0x7FFFFFFFL) % paletteSize).toInt()
}

/**
 * 计算书封底部阅读进度比例（0f..1f）。
 * 未开始阅读的新书（`!hasStarted` 或 `totalPages <= 0`）返回 `0f`，保持封面底边干净无干扰。
 */
internal fun computeCoverProgressFraction(
    currentPage: Int,
    totalPages: Int,
    hasStarted: Boolean = currentPage > 0,
): Float {
    if (!hasStarted || totalPages <= 0) return 0f
    return ((currentPage + 1).coerceIn(1, totalPages).toFloat() / totalPages.toFloat()).coerceIn(0f, 1f)
}

@Composable
internal fun rememberPaperCoverSwatch(title: String): PaperCoverSwatch {
    val palettes = EBookTheme.colors.paperCoverPalettes
    val idx = remember(title, palettes.size) { paperCoverPaletteIndex(title, palettes.size) }
    return palettes[idx]
}

/**
 * 统一实体感书籍封面组件：
 * - 有封面图片时加载封面，加载失败或无封面时自动渲染「素雅纸感装帧书封」；
 * - 叠加左侧精装书脊折痕微高光、纸边极细描边与自然投影；
 * - 可选在封面底边内嵌 `2.5.dp` 极细阅读进度条，替代突兀的百分比文字堆砌。
 */
@Composable
fun BookCover(
    title: String,
    author: String = "",
    format: String = "",
    coverModel: Any? = null,
    progressFraction: Float? = null,
    elevation: Dp = 3.dp,
    modifier: Modifier = Modifier,
) {
    val shape = RoundedCornerShape(EBookTheme.radius.bookCover)
    var imageLoadFailed by remember(coverModel) { mutableStateOf(false) }
    val hasValidCover = coverModel != null && !imageLoadFailed
    val isDark = EBookTheme.colors.background.luminance() < 0.5f
    val edgeBorderColor = if (isDark) Color.White.copy(alpha = 0.08f) else Color.Black.copy(alpha = 0.07f)

    Surface(
        modifier = modifier,
        shape = shape,
        shadowElevation = elevation,
        color = EBookTheme.colors.surfaceElevated,
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .clip(shape)
                .border(0.5.dp, edgeBorderColor, shape),
        ) {
            if (hasValidCover) {
                // 先铺一层纸感书封作加载底衬，避免大图解码瞬间闪白
                PaperGeneratedCoverContent(title = title, author = author, format = format)
                AsyncImage(
                    model = coverModel,
                    contentDescription = title,
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Crop,
                    onError = { imageLoadFailed = true },
                )
            } else {
                PaperGeneratedCoverContent(title = title, author = author, format = format)
            }

            // 左侧精装书脊微高光与压痕折线
            BookSpineHighlightOverlay(isDark = isDark)

            // 封面底边极细阅读进度条（仅当开启进度显示且已产生阅读进度时呈现）
            if (progressFraction != null && progressFraction > 0f) {
                val clamped = progressFraction.coerceIn(0.03f, 1f)
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .fillMaxWidth()
                        .height(2.5.dp)
                        .background(Color.Black.copy(alpha = if (isDark) 0.38f else 0.16f)),
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxHeight()
                            .fillMaxWidth(clamped)
                            .background(EBookTheme.colors.accent),
                    )
                }
            }
        }
    }
}

/**
 * 无封面书籍自动生成的「素雅纸感书封」：
 * 莫兰迪/宣纸微渐变底 + 古籍细内框装帧线 + 衬线体书名与落款排版（按容器宽度自动切换紧凑/标准/详情大尺寸字号）。
 */
@Composable
private fun PaperGeneratedCoverContent(
    title: String,
    author: String,
    format: String,
) {
    val swatch = rememberPaperCoverSwatch(title)
    val displayTitle = title.ifBlank { "无题" }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.linearGradient(
                    colors = listOf(swatch.paperTop, swatch.paperBottom),
                )
            ),
    ) {
        val w = maxWidth
        val isMicro = w < 68.dp
        val isLarge = w >= 132.dp

        // 细内框装帧线与四角微内凹雅致刻线
        Canvas(modifier = Modifier.fillMaxSize()) {
            val inset = if (isMicro) 4.dp.toPx() else if (isLarge) 12.dp.toPx() else 8.dp.toPx()
            val strokePx = if (isMicro) 0.6.dp.toPx() else 0.85.dp.toPx()
            if (size.width > inset * 2.5f && size.height > inset * 2.5f) {
                val rectW = size.width - inset * 2
                val rectH = size.height - inset * 2
                drawRect(
                    color = swatch.frameLine,
                    topLeft = Offset(inset, inset),
                    size = Size(rectW, rectH),
                    style = Stroke(width = strokePx),
                )
                if (!isMicro) {
                    val innerGap = if (isLarge) 3.5.dp.toPx() else 2.5.dp.toPx()
                    val headerY = inset + rectH * 0.12f
                    // 顶部天头藏书细横栏线
                    drawLine(
                        color = swatch.frameLine,
                        start = Offset(inset + innerGap, headerY),
                        end = Offset(size.width - inset - innerGap, headerY),
                        strokeWidth = strokePx * 0.8f,
                    )
                }
            }
        }

        if (isMicro) {
            // 微缩缩略图（如关联弹窗 36dp / 推荐列表 56dp）：简洁两行衬线短书名
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 6.dp, vertical = 8.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = displayTitle,
                    fontFamily = EBookTheme.typography.bookTitleFamily,
                    fontSize = 10.sp,
                    lineHeight = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = swatch.inkPrimary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center,
                )
            }
        } else {
            val hPad = if (isLarge) 20.dp else 14.dp
            val topPad = if (isLarge) 30.dp else 20.dp
            val bottomPad = if (isLarge) 18.dp else 13.dp
            val titleSize = if (isLarge) 18.sp else 12.5.sp
            val titleLineHeight = if (isLarge) 25.sp else 17.sp
            val metaSize = if (isLarge) 11.sp else 9.sp

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(start = hPad, end = hPad, top = topPad, bottom = bottomPad),
                verticalArrangement = Arrangement.SpaceBetween,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Spacer(Modifier.height(if (isLarge) 8.dp else 4.dp))
                    Text(
                        text = displayTitle,
                        fontFamily = EBookTheme.typography.bookTitleFamily,
                        fontSize = titleSize,
                        lineHeight = titleLineHeight,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 0.4.sp,
                        color = swatch.inkPrimary,
                        maxLines = if (isLarge) 4 else 3,
                        overflow = TextOverflow.Ellipsis,
                        textAlign = TextAlign.Center,
                    )
                    Spacer(Modifier.height(if (isLarge) 10.dp else 6.dp))
                    // 书名下方雅致短横装饰线
                    Box(
                        modifier = Modifier
                            .width(if (isLarge) 24.dp else 16.dp)
                            .height(0.8.dp)
                            .background(swatch.frameLine),
                    )
                }

                val footerText = when {
                    author.isNotBlank() -> author
                    format.isNotBlank() -> format.uppercase()
                    else -> ""
                }
                if (footerText.isNotEmpty()) {
                    Text(
                        text = footerText,
                        fontFamily = EBookTheme.typography.uiFontFamily,
                        fontSize = metaSize,
                        lineHeight = (metaSize.value + 3).sp,
                        color = swatch.inkSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        textAlign = TextAlign.Center,
                    )
                }
            }
        }
    }
}

/**
 * 拟真精装书脊微高光与书沟折痕（左侧 9.dp 渐变层，克制自然不抢戏）。
 */
@Composable
private fun BookSpineHighlightOverlay(isDark: Boolean) {
    val highlightAlpha = if (isDark) 0.14f else 0.24f
    val grooveAlpha = if (isDark) 0.22f else 0.08f
    val edgeAlpha = if (isDark) 0.18f else 0.06f

    Canvas(
        modifier = Modifier
            .fillMaxHeight()
            .width(10.dp),
    ) {
        val w = size.width
        val h = size.height
        // 0..22%: 书脊外缘微暗收边
        drawRect(
            brush = Brush.horizontalGradient(
                colors = listOf(Color.Black.copy(alpha = edgeAlpha), Color.Transparent),
                startX = 0f,
                endX = w * 0.25f,
            ),
            size = Size(w * 0.25f, h),
        )
        // 18%..52%: 书脊受光柔和微高光棱
        drawRect(
            brush = Brush.horizontalGradient(
                colors = listOf(
                    Color.Transparent,
                    Color.White.copy(alpha = highlightAlpha),
                    Color.Transparent,
                ),
                startX = w * 0.15f,
                endX = w * 0.55f,
            ),
            topLeft = Offset(w * 0.15f, 0f),
            size = Size(w * 0.40f, h),
        )
        // 50%..95%: 精装压痕书沟微暗带
        drawRect(
            brush = Brush.horizontalGradient(
                colors = listOf(
                    Color.Transparent,
                    Color.Black.copy(alpha = grooveAlpha),
                    Color.Transparent,
                ),
                startX = w * 0.50f,
                endX = w,
            ),
            topLeft = Offset(w * 0.50f, 0f),
            size = Size(w * 0.50f, h),
        )
    }
}
