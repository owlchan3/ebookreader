package com.ebookreader.ui.common

import androidx.compose.foundation.Canvas
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import com.ebookreader.ui.navigation.Screen

private data class DrawnStroke(
    val path: Path,
    val strokeWidth: Float = 1.5f,
    val join: StrokeJoin = StrokeJoin.Round,
)

private fun buildStrokesForRoute(route: String): List<DrawnStroke>? = when (route) {
    // 书库（LibraryArchive）：底托书架 → 左册 → 中高册 → 右斜册 → 顶部菱形星芒
    Screen.Bookshelf.route -> listOf(
        DrawnStroke(Path().apply { moveTo(3.5f, 19.5f); lineTo(20.5f, 19.5f) }),
        DrawnStroke(Path().apply { moveTo(5f, 19.5f); lineTo(5f, 6.5f); lineTo(8.2f, 6.5f); lineTo(8.2f, 19.5f) }),
        DrawnStroke(Path().apply { moveTo(5f, 9.2f); lineTo(8.2f, 9.2f) }),
        DrawnStroke(Path().apply { moveTo(8.2f, 19.5f); lineTo(8.2f, 4.8f); lineTo(12f, 4.8f); lineTo(12f, 19.5f) }),
        DrawnStroke(Path().apply { moveTo(8.2f, 16.5f); lineTo(12f, 16.5f) }),
        DrawnStroke(Path().apply { moveTo(16.0f, 19.5f); lineTo(13.2f, 6.8f); lineTo(16.4f, 6.0f); lineTo(19.2f, 19.5f) }),
        DrawnStroke(
            path = Path().apply {
                moveTo(18.5f, 3.2f); lineTo(19.4f, 4.4f); lineTo(18.5f, 5.6f); lineTo(17.6f, 4.4f); close()
            },
            strokeWidth = 1.2f,
            join = StrokeJoin.Miter,
        ),
    )

    // 书架（BookmarkCatalogue）：燕尾外框 → 顶部横栏 → 中央空心菱形纹章
    Screen.Tags.route -> listOf(
        DrawnStroke(
            path = Path().apply {
                moveTo(6.8f, 3.5f); lineTo(17.2f, 3.5f); lineTo(17.2f, 20.5f)
                lineTo(12f, 16.6f); lineTo(6.8f, 20.5f); close()
            },
            join = StrokeJoin.Miter,
        ),
        DrawnStroke(
            path = Path().apply { moveTo(6.8f, 6.4f); lineTo(17.2f, 6.4f) },
            join = StrokeJoin.Miter,
        ),
        DrawnStroke(
            path = Path().apply {
                moveTo(12f, 8.8f); lineTo(14.1f, 11.4f); lineTo(12f, 14.0f); lineTo(9.9f, 11.4f); close()
            },
            join = StrokeJoin.Miter,
        ),
    )

    // 推荐（AstrolabeCompass）：星盘外环 → 四向细刻度 → 斜向菱形罗盘针
    Screen.Recommend.route -> listOf(
        DrawnStroke(Path().apply { addArc(Rect(3.5f, 3.5f, 20.5f, 20.5f), -90f, 359.9f) }),
        DrawnStroke(Path().apply { moveTo(12f, 3.5f); lineTo(12f, 5.2f) }),
        DrawnStroke(Path().apply { moveTo(18.8f, 12f); lineTo(20.5f, 12f) }),
        DrawnStroke(Path().apply { moveTo(12f, 18.8f); lineTo(12f, 20.5f) }),
        DrawnStroke(Path().apply { moveTo(3.5f, 12f); lineTo(5.2f, 12f) }),
        DrawnStroke(
            path = Path().apply {
                moveTo(15.8f, 8.2f); lineTo(13.4f, 13.4f); lineTo(8.2f, 15.8f); lineTo(10.6f, 10.6f); close()
            },
            join = StrokeJoin.Miter,
        ),
    )

    // 设置（ChronometerDial）：顶冠 → 冠柄 → 外表盘 → 内偏心轨环 → 指针
    Screen.Settings.route -> listOf(
        DrawnStroke(Path().apply { moveTo(10.2f, 2.8f); lineTo(13.8f, 2.8f) }),
        DrawnStroke(Path().apply { moveTo(12f, 2.8f); lineTo(12f, 4.5f) }),
        DrawnStroke(Path().apply { addArc(Rect(4f, 4.5f, 20f, 20.5f), -90f, 359.9f) }),
        DrawnStroke(Path().apply { addArc(Rect(8.2f, 8.7f, 15.8f, 16.3f), -90f, 359.9f) }),
        DrawnStroke(Path().apply { moveTo(12f, 8.2f); lineTo(12f, 12.5f); lineTo(15.0f, 14.2f) }),
    )

    else -> null
}

/**
 * 底部导航「一笔绘成」线性图标组件：
 * 使用 [PathMeasure] 按总弧长顺序绘制每段几何线条，绘制中在笔尖位置呈现极轻的古铜微光笔锋。
 */
@Composable
fun AnimatedArcaneNavIcon(
    route: String,
    progress: Float,
    color: Color,
    fallbackIcon: ImageVector,
    modifier: Modifier = Modifier,
) {
    val strokes = remember(route) { buildStrokesForRoute(route) }
    if (strokes == null) {
        Icon(imageVector = fallbackIcon, contentDescription = null, tint = color, modifier = modifier)
        return
    }

    val measuredData = remember(strokes) {
        val measure = PathMeasure()
        val lengths = strokes.map { s ->
            measure.setPath(s.path, false)
            measure.length
        }
        lengths to lengths.sum()
    }
    val partialPath = remember { Path() }
    val measure = remember { PathMeasure() }

    val clamped = progress.coerceIn(0f, 1f)
    // 使用 Offscreen 离屏合成层 + 内部不透明描边，彻底消除半透明线条交叉处亮度叠加发亮的问题
    val opaqueColor = color.copy(alpha = 1f)
    val layerAlpha = color.alpha

    Canvas(
        modifier = modifier.graphicsLayer(
            compositingStrategy = CompositingStrategy.Offscreen,
            alpha = layerAlpha,
        ),
    ) {
        val scale = size.minDimension / 24f
        val (lengths, totalLength) = measuredData
        if (totalLength <= 0f || clamped <= 0f) return@Canvas

        var remaining = totalLength * clamped
        var penTip = Offset.Unspecified

        withTransform({ scale(scale, scale, pivot = Offset.Zero) }) {
            for (i in strokes.indices) {
                if (remaining <= 0f) break
                val stroke = strokes[i]
                val len = lengths[i]
                val style = Stroke(
                    width = stroke.strokeWidth,
                    cap = StrokeCap.Round,
                    join = stroke.join,
                )
                if (remaining >= len) {
                    drawPath(path = stroke.path, color = opaqueColor, style = style)
                    remaining -= len
                } else {
                    measure.setPath(stroke.path, false)
                    partialPath.reset()
                    measure.getSegment(0f, remaining, partialPath, startWithMoveTo = true)
                    drawPath(path = partialPath, color = opaqueColor, style = style)
                    penTip = measure.getPosition(remaining)
                    remaining = 0f
                }
            }

            // 绘制过程笔尖古铜微光
            if (clamped in 0.02f..0.98f && penTip != Offset.Unspecified) {
                val fadeOut = (1f - ((clamped - 0.8f).coerceAtLeast(0f) / 0.2f)).coerceIn(0f, 1f)
                drawCircle(
                    color = opaqueColor.copy(alpha = 0.28f * fadeOut),
                    radius = 2.6f,
                    center = penTip,
                )
                drawCircle(
                    color = opaqueColor.copy(alpha = 0.9f * fadeOut),
                    radius = 1.1f,
                    center = penTip,
                )
            }
        }
    }
}
