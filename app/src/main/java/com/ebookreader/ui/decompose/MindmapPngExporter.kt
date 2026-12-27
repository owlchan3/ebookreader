package com.ebookreader.ui.decompose

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import com.ebookreader.domain.decompose.MindmapLayoutEngine
import com.ebookreader.domain.model.OutlineNode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.OutputStream
import kotlin.math.sqrt

/**
 * 思维导图高清长图 PNG 渲染与导出器。
 *
 * 复用 [MindmapLayoutEngine] 的确定性排版坐标，将整棵大纲树绘制为高清晰度暖纸色 PNG；
 * 内置显存防爆上限（默认 2x 高清缩放，超大规模书籍自动等比降采样确保绝不触发 OOM）。
 */
object MindmapPngExporter {

    private const val HEADER_HEIGHT = 76f
    private const val FOOTER_HEIGHT = 36f
    private const val MAX_BITMAP_PIXELS = 24_000_000.0 // ~96MB ARGB_8888 硬上限防 OOM
    private const val MAX_BITMAP_DIM = 8192

    data class ExportResult(
        val success: Boolean,
        val message: String,
    )

    /** 渲染并保存到系统相册（Pictures/EBookReader/）。 */
    suspend fun saveToGallery(
        context: Context,
        outline: OutlineNode,
        bookTitle: String,
        subtitle: String,
        fileName: String,
        collapsedIds: Set<String> = emptySet(),
    ): ExportResult = withContext(Dispatchers.IO) {
        val bitmap = try {
            renderBitmap(outline, bookTitle, subtitle, collapsedIds)
        } catch (t: Throwable) {
            return@withContext ExportResult(false, "渲染导图失败：${t.message ?: "内存不足"}")
        }
        try {
            val values = ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME, fileName)
                put(MediaStore.Images.Media.MIME_TYPE, "image/png")
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/EBookReader")
                }
            }
            val resolver = context.contentResolver
            val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
                ?: return@withContext ExportResult(false, "无法创建相册图片")
            resolver.openOutputStream(uri)?.use { out ->
                writePng(bitmap, out)
            } ?: return@withContext ExportResult(false, "无法写入相册文件")
            ExportResult(true, "已保存高清导图至相册（Pictures/EBookReader）")
        } catch (e: Exception) {
            ExportResult(false, "保存相册失败：${e.message ?: "未知错误"}")
        } finally {
            bitmap.recycle()
        }
    }

    /** 渲染并写入 SAF 选定的目标 [destUri]。 */
    suspend fun saveToUri(
        context: Context,
        destUri: Uri,
        outline: OutlineNode,
        bookTitle: String,
        subtitle: String,
        collapsedIds: Set<String> = emptySet(),
    ): ExportResult = withContext(Dispatchers.IO) {
        val bitmap = try {
            renderBitmap(outline, bookTitle, subtitle, collapsedIds)
        } catch (t: Throwable) {
            return@withContext ExportResult(false, "渲染导图失败：${t.message ?: "内存不足"}")
        }
        try {
            val out = context.contentResolver.openOutputStream(destUri)
                ?: return@withContext ExportResult(false, "无法打开目标文件")
            out.use { writePng(bitmap, it) }
            ExportResult(true, "已导出高清思维导图 PNG")
        } catch (e: Exception) {
            ExportResult(false, "导出 PNG 失败：${e.message ?: "未知错误"}")
        } finally {
            bitmap.recycle()
        }
    }

    private fun writePng(bitmap: Bitmap, out: OutputStream) {
        bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
        out.flush()
    }

    internal fun renderBitmap(
        outline: OutlineNode,
        bookTitle: String,
        subtitle: String,
        collapsedIds: Set<String> = emptySet(),
    ): Bitmap {
        val layout = MindmapLayoutEngine.layout(outline, collapsedIds = collapsedIds)
        val logicalW = layout.contentWidth.coerceAtLeast(640f)
        val logicalH = layout.contentHeight + HEADER_HEIGHT + FOOTER_HEIGHT

        // 默认 2x 高清，若总像素或边长超限则平滑下调缩放比防止 OOM
        var scale = 2.0f
        val pixelsAt2x = (logicalW * scale).toDouble() * (logicalH * scale).toDouble()
        if (pixelsAt2x > MAX_BITMAP_PIXELS) {
            scale = (scale * sqrt(MAX_BITMAP_PIXELS / pixelsAt2x)).toFloat()
        }
        if (logicalW * scale > MAX_BITMAP_DIM) {
            scale = minOf(scale, MAX_BITMAP_DIM / logicalW)
        }
        if (logicalH * scale > MAX_BITMAP_DIM) {
            scale = minOf(scale, MAX_BITMAP_DIM / logicalH)
        }
        scale = scale.coerceAtLeast(0.5f)

        val bmpW = (logicalW * scale).toInt().coerceAtLeast(1)
        val bmpH = (logicalH * scale).toInt().coerceAtLeast(1)
        val bitmap = Bitmap.createBitmap(bmpW, bmpH, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.scale(scale, scale)

        // 暖纸色底色
        val bgColor = Color.parseColor("#FAF7F0")
        val cardBgColor = Color.parseColor("#FFFDF9")
        val inkPrimary = Color.parseColor("#231F1C")
        val inkSecondary = Color.parseColor("#665E55")
        val ruleColor = Color.parseColor("#DDD3C3")
        canvas.drawColor(bgColor)

        // 顶部刊头
        val headerTitlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = inkPrimary
            textSize = 22f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val headerSubPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = inkSecondary
            textSize = 13f
        }
        val rulePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = ruleColor
            strokeWidth = 1.2f
        }
        val titleText = bookTitle.trim().ifBlank { outline.title }.take(40)
        canvas.drawText(titleText, 48f, 38f, headerTitlePaint)
        if (subtitle.isNotBlank()) {
            canvas.drawText(subtitle.take(72), 48f, 60f, headerSubPaint)
        }
        canvas.drawLine(48f, HEADER_HEIGHT - 4f, logicalW - 48f, HEADER_HEIGHT - 4f, rulePaint)

        // 平移进入思维导图主体坐标系
        canvas.save()
        canvas.translate(0f, HEADER_HEIGHT)

        // 1. 绘制贝塞尔连线
        val edgePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 2.4f
            strokeCap = Paint.Cap.ROUND
        }
        val path = Path()
        for (edge in layout.edges) {
            edgePaint.color = MindmapPalette.branchArgb(edge.branchIndex)
            edgePaint.alpha = 190
            path.reset()
            path.moveTo(edge.startX, edge.startY)
            path.cubicTo(edge.c1X, edge.c1Y, edge.c2X, edge.c2Y, edge.endX, edge.endY)
            canvas.drawPath(path, edgePaint)
        }

        // 2. 绘制节点卡片与文字
        val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
        val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
        val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val summaryPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = 11.5f
            color = inkSecondary
        }
        val badgePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = 10.5f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            color = Color.WHITE
            textAlign = Paint.Align.CENTER
        }

        val rect = RectF()
        val accentRect = RectF()
        for (node in layout.nodes) {
            val branchArgb = MindmapPalette.branchArgb(node.branchIndex)
            rect.set(node.x, node.y, node.rightX, node.bottomY)
            val corner = if (node.depth == 0) 14f else 10f

            if (node.depth == 0) {
                fillPaint.color = MindmapPalette.ROOT_ACCENT_ARGB
                canvas.drawRoundRect(rect, corner, corner, fillPaint)
            } else {
                fillPaint.color = cardBgColor
                canvas.drawRoundRect(rect, corner, corner, fillPaint)
                strokePaint.color = branchArgb
                strokePaint.alpha = if (node.depth == 1) 210 else 130
                strokePaint.strokeWidth = if (node.depth == 1) 1.8f else 1.1f
                canvas.drawRoundRect(rect, corner, corner, strokePaint)

                // 左侧分支色条
                fillPaint.color = branchArgb
                accentRect.set(node.x, node.y + 6f, node.x + 4.5f, node.bottomY - 6f)
                canvas.drawRoundRect(accentRect, 3f, 3f, fillPaint)
            }

            // 节点标题与摘要文本
            val textX = node.x + 15f
            var cursorY = node.y + 12f + 16f
            titlePaint.textSize = when (node.depth) {
                0 -> 15.5f
                1 -> 13.8f
                else -> 13f
            }
            titlePaint.color = if (node.depth == 0) Color.WHITE else inkPrimary
            for (line in node.titleLines) {
                canvas.drawText(line, textX, cursorY, titlePaint)
                cursorY += 22f
            }
            if (node.summaryLines.isNotEmpty()) {
                cursorY += 2f
                summaryPaint.color = if (node.depth == 0) Color.parseColor("#F5E9E2") else inkSecondary
                for (line in node.summaryLines) {
                    canvas.drawText(line, textX, cursorY, summaryPaint)
                    cursorY += 18f
                }
            }

            // 折叠态徽标 (+N)
            if (node.isCollapsed && node.hiddenChildCount > 0) {
                fillPaint.color = branchArgb
                val badgeX = node.rightX + 2f
                val badgeY = node.centerY
                canvas.drawCircle(badgeX, badgeY, 12f, fillPaint)
                canvas.drawText("+${node.hiddenChildCount}", badgeX, badgeY + 4f, badgePaint)
            }
        }
        canvas.restore()

        // 底部水印
        val footerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = inkSecondary
            textSize = 11f
            alpha = 180
        }
        canvas.drawText(
            "Generated by EBookReader AI Analysis · ${layout.nodes.size} nodes",
            48f,
            logicalH - 12f,
            footerPaint,
        )

        return bitmap
    }
}
