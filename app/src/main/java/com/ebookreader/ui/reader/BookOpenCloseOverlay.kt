package com.ebookreader.ui.reader

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * 物理书脊 3D 翻开 / 合上覆层（仅在开关书瞬间挂载，展开完毕后自动移出组合树，零常驻开销）：
 * - [openProgress] = 0f：书封平整合拢覆盖页面（在后台遮掩 EPUB IO 与 WebView 首帧初始化）；
 * - [openProgress] = 0f → 1f：书封绕左侧书脊（`TransformOrigin(0f, 0.5f)`）3D 透视向左翻开至 -94°，
 *   同时投射在内页上的书页折影由右向左平滑消散，露出下方已渲染好的正文；
 * - [openProgress] = 1f → 0f：退出阅读时书封自左侧书脊平滑向右翻回合拢，阴影渐深后自然退回书架/详情页。
 */
@Composable
internal fun BookOpenCloseOverlay(
    openProgress: Float,
    title: String,
    author: String,
    themeKey: String,
    modifier: Modifier = Modifier,
) {
    val p = openProgress.coerceIn(0f, 1f)
    if (p >= 0.998f) return

    val density = LocalDensity.current.density
    val palette = bookCoverPaletteFor(themeKey)

    // 1. 投射在内页上的动态合页阴影（随书封开合从右向左平滑收窄淡出）
    val shadowAlpha = ((1f - p) * 0.44f).coerceIn(0f, 0.44f)
    val shadowSpan = (1f - p * 0.85f).coerceIn(0.08f, 1f)

    Box(modifier = modifier.fillMaxSize()) {
        if (shadowAlpha > 0.005f) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.horizontalGradient(
                            0.0f to Color.Black.copy(alpha = shadowAlpha * 0.85f),
                            (shadowSpan * 0.65f).coerceIn(0.05f, 0.92f) to Color.Black.copy(alpha = shadowAlpha * 0.45f),
                            shadowSpan.coerceIn(0.08f, 1f) to Color.Transparent,
                        )
                    ),
            )
        }

        // 2. 绕左侧书脊 3D 旋转的精装布面书封层（不旋转 WebView 本身，杜绝 Android WebView 3D 裁剪黑闪）
        val coverAlpha = ((1f - p) / 0.14f).coerceIn(0f, 1f)
        val rotationAngle = -94f * p

        Box(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    transformOrigin = TransformOrigin(0f, 0.5f)
                    cameraDistance = 16f * density
                    rotationY = rotationAngle
                    alpha = coverAlpha
                }
                .background(palette.coverSurface),
        ) {
            // 左侧书脊布条与压痕折线
            Row(modifier = Modifier.fillMaxSize()) {
                Box(
                    modifier = Modifier
                        .width(18.dp)
                        .fillMaxHeight()
                        .background(
                            Brush.horizontalGradient(
                                listOf(
                                    palette.spineEdge,
                                    palette.spineBand,
                                    palette.spineGroove,
                                )
                            )
                        ),
                )
                Box(
                    modifier = Modifier
                        .width(1.dp)
                        .fillMaxHeight()
                        .background(palette.spineHighlight),
                )
                Spacer(Modifier.weight(1f))
                // 右侧书口微弱纸边切口线，让翻开瞬间更有实体书封厚度感
                Box(
                    modifier = Modifier
                        .width(2.dp)
                        .fillMaxHeight()
                        .background(palette.foreEdge),
                )
            }

            // 居中复古藏书铭牌（纯矢量排版，零图片异步加载闪烁）
            if (title.isNotBlank()) {
                Box(
                    modifier = Modifier
                        .align(Alignment.Center)
                        .padding(start = 42.dp, end = 34.dp)
                        .fillMaxWidth(0.76f)
                        .border(
                            border = BorderStroke(0.8.dp, palette.plateBorder),
                            shape = RoundedCornerShape(3.dp),
                        )
                        .background(palette.plateSurface, RoundedCornerShape(3.dp))
                        .padding(horizontal = 20.dp, vertical = 26.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                    ) {
                        Box(
                            modifier = Modifier
                                .width(28.dp)
                                .height(1.dp)
                                .background(palette.plateAccent),
                        )
                        Spacer(Modifier.height(14.dp))
                        Text(
                            text = title,
                            color = palette.titleColor,
                            fontFamily = FontFamily.Serif,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 20.sp,
                            lineHeight = 28.sp,
                            textAlign = TextAlign.Center,
                            maxLines = 3,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (author.isNotBlank() && author != "未知作者") {
                            Spacer(Modifier.height(10.dp))
                            Text(
                                text = author,
                                color = palette.authorColor,
                                fontFamily = FontFamily.Serif,
                                fontSize = 13.sp,
                                textAlign = TextAlign.Center,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        Spacer(Modifier.height(14.dp))
                        Box(
                            modifier = Modifier
                                .width(28.dp)
                                .height(1.dp)
                                .background(palette.plateAccent),
                        )
                    }
                }
            }

            // 翻折过程中的立体受光渐暗层（0° 亮 → -90° 侧背光）
            if (p > 0.02f) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color.Black.copy(alpha = (p * 0.20f).coerceIn(0f, 0.22f))),
                )
            }
        }
    }
}

private data class BookCoverFlapPalette(
    val coverSurface: Color,
    val spineEdge: Color,
    val spineBand: Color,
    val spineGroove: Color,
    val spineHighlight: Color,
    val foreEdge: Color,
    val plateSurface: Color,
    val plateBorder: Color,
    val plateAccent: Color,
    val titleColor: Color,
    val authorColor: Color,
)

private fun bookCoverPaletteFor(themeKey: String): BookCoverFlapPalette = when (themeKey) {
    "sepia" -> BookCoverFlapPalette(
        coverSurface = Color(0xFFE2D0B1),
        spineEdge = Color(0xFFBFA882),
        spineBand = Color(0xFFCEBA96),
        spineGroove = Color(0xFFA89069),
        spineHighlight = Color(0x55FFF8EB),
        foreEdge = Color(0x2833261A),
        plateSurface = Color(0x88EFE3CC),
        plateBorder = Color(0x558B6F47),
        plateAccent = Color(0x778B6F47),
        titleColor = Color(0xFF33261A),
        authorColor = Color(0xFF6B543C),
    )
    "sage" -> BookCoverFlapPalette(
        coverSurface = Color(0xFFD1DFD4),
        spineEdge = Color(0xFFAAC0B0),
        spineBand = Color(0xFFBDD0C2),
        spineGroove = Color(0xFF8FA997),
        spineHighlight = Color(0x55F3FAF5),
        foreEdge = Color(0x241F2E24),
        plateSurface = Color(0x88E4ECE6),
        plateBorder = Color(0x554E6E59),
        plateAccent = Color(0x774E6E59),
        titleColor = Color(0xFF1F2E24),
        authorColor = Color(0xFF4C6353),
    )
    "dark" -> BookCoverFlapPalette(
        coverSurface = Color(0xFF211E1B),
        spineEdge = Color(0xFF110F0E),
        spineBand = Color(0xFF191714),
        spineGroove = Color(0xFF0A0908),
        spineHighlight = Color(0x22E3D9C6),
        foreEdge = Color(0x26E3D9C6),
        plateSurface = Color(0x55181614),
        plateBorder = Color(0x44A8987F),
        plateAccent = Color(0x66A8987F),
        titleColor = Color(0xFFE3D9C6),
        authorColor = Color(0xFF9F9584),
    )
    else -> BookCoverFlapPalette(
        coverSurface = Color(0xFFECE3D2),
        spineEdge = Color(0xFFCEC1A8),
        spineBand = Color(0xFFDCD1BC),
        spineGroove = Color(0xFFB7A88D),
        spineHighlight = Color(0x66FFFFFF),
        foreEdge = Color(0x22241D17),
        plateSurface = Color(0x99FAF6EE),
        plateBorder = Color(0x559B8465),
        plateAccent = Color(0x779B8465),
        titleColor = Color(0xFF241D17),
        authorColor = Color(0xFF6D5D4B),
    )
}
