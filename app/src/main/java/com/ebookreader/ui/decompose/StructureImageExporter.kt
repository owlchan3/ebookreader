package com.ebookreader.ui.decompose

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ebookreader.domain.decompose.AnalysisExporter
import com.ebookreader.domain.decompose.StructureLayoutEngine
import com.ebookreader.domain.model.BookDecomposition
import com.ebookreader.domain.model.OutlineNode
import com.ebookreader.domain.model.TreeDirection
import com.ebookreader.ui.common.AppBottomSheet
import com.ebookreader.ui.common.ArcaneDivider
import com.ebookreader.ui.common.ArcaneIcons
import com.ebookreader.ui.theme.EBookTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.OutputStream
import kotlin.math.min
import kotlin.math.sqrt

/**
 * 馆藏暖纸高清结构图 PNG 渲染器与多格式导出抽屉（.md / .opml / .png / 纯文本分享）。
 */
object StructureImageExporter {

    private const val MAX_PIXELS = 24_000_000f
    private const val MAX_DIMENSION = 8192

    fun renderBitmap(
        bookTitle: String,
        viewLabel: String,
        root: OutlineNode,
        direction: TreeDirection,
    ): Bitmap {
        val layout = StructureLayoutEngine.compute(
            root = root,
            collapsedIds = emptySet(),
            direction = direction,
        )
        val rawW = layout.width.coerceAtLeast(520f)
        val rawH = (layout.height + 44f).coerceAtLeast(360f)

        var scale = 2.2f
        if (rawW * scale > MAX_DIMENSION) scale = min(scale, MAX_DIMENSION / rawW)
        if (rawH * scale > MAX_DIMENSION) scale = min(scale, MAX_DIMENSION / rawH)
        val totalPx = (rawW * scale) * (rawH * scale)
        if (totalPx > MAX_PIXELS) {
            scale *= sqrt(MAX_PIXELS / totalPx)
        }
        scale = scale.coerceAtLeast(0.75f)

        val bmpW = (rawW * scale).toInt().coerceIn(320, MAX_DIMENSION)
        val bmpH = (rawH * scale).toInt().coerceIn(240, MAX_DIMENSION)
        val bitmap = Bitmap.createBitmap(bmpW, bmpH, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val pal = AnalysisThemePalette.ExportParchment

        canvas.drawColor(pal.PAPER_BG)

        val curvePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 1.85f * scale
            strokeCap = Paint.Cap.ROUND
        }
        val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
        val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }

        val rootTitlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = pal.ROOT_TEXT
            textSize = 15.2f * scale
            typeface = Typeface.create(Typeface.SERIF, Typeface.BOLD)
        }
        val rootSummaryPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xE0FCF9F2.toInt()
            textSize = 11.4f * scale
        }
        val branchTitlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = pal.TEXT_PRIMARY
            textSize = 13.8f * scale
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        val leafTitlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = pal.TEXT_PRIMARY
            textSize = 13.2f * scale
        }
        val summaryPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = pal.TEXT_SECONDARY
            textSize = 11.3f * scale
        }
        val tagPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = 10.2f * scale
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        val footerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = pal.TEXT_TERTIARY
            textSize = 11f * scale
        }

        val path = Path()
        for (c in layout.curves) {
            val color = pal.BRANCH_ARGB[c.branchIndex.coerceAtLeast(0) % pal.BRANCH_ARGB.size]
            curvePaint.color = (color and 0x00FFFFFF) or (0x9E shl 24)
            val x1 = c.startX * scale
            val y1 = c.startY * scale
            val x2 = c.endX * scale
            val y2 = c.endY * scale
            val mx = x1 + (x2 - x1) * 0.48f
            path.reset()
            path.moveTo(x1, y1)
            path.cubicTo(mx, y1, mx, y2, x2, y2)
            canvas.drawPath(path, curvePaint)
        }

        val metrics = StructureLayoutEngine.LayoutMetrics()
        val rect = RectF()
        for (n in layout.nodes) {
            val left = n.x * scale
            val top = n.y * scale
            val w = n.width * scale
            val h = n.height * scale
            rect.set(left, top, left + w, top + h)
            val bColor = if (n.branchIndex >= 0) {
                pal.BRANCH_ARGB[n.branchIndex % pal.BRANCH_ARGB.size]
            } else {
                pal.ROOT_BG
            }

            when (n.depth) {
                0 -> {
                    fillPaint.color = pal.ROOT_BG
                    canvas.drawRoundRect(rect, 11f * scale, 11f * scale, fillPaint)
                }
                1 -> {
                    fillPaint.color = pal.CARD_BG
                    canvas.drawRoundRect(rect, 8.5f * scale, 8.5f * scale, fillPaint)
                    strokePaint.color = (bColor and 0x00FFFFFF) or (0x80 shl 24)
                    strokePaint.strokeWidth = 1.2f * scale
                    canvas.drawRoundRect(rect, 8.5f * scale, 8.5f * scale, strokePaint)
                }
                else -> {
                    strokePaint.color = (bColor and 0x00FFFFFF) or (0xA8 shl 24)
                    strokePaint.strokeWidth = 1.7f * scale
                    val uy = n.underlineY * scale
                    canvas.drawLine(left, uy, left + w, uy, strokePaint)
                }
            }

            canvas.save()
            canvas.clipRect(rect)
            var cy = top + metrics.padV * scale
            if (n.tag.isNotEmpty() && n.depth > 0) {
                tagPaint.color = bColor
                canvas.drawText(n.tag, left + metrics.padH * scale, cy + 11f * scale, tagPaint)
                cy += metrics.tagHeight * scale
            }
            val tPaint = when (n.depth) {
                0 -> rootTitlePaint
                1 -> branchTitlePaint
                else -> leafTitlePaint
            }
            for (line in n.titleLines) {
                canvas.drawText(line, left + metrics.padH * scale, cy + 15.5f * scale, tPaint)
                cy += metrics.titleLineHeight * scale
            }
            if (n.summaryLines.isNotEmpty()) {
                cy += 3.5f * scale
                val sPaint = if (n.depth == 0) rootSummaryPaint else summaryPaint
                for (line in n.summaryLines) {
                    canvas.drawText(line, left + metrics.padH * scale, cy + 12.5f * scale, sPaint)
                    cy += metrics.summaryLineHeight * scale
                }
            }
            canvas.restore()
        }

        val caption = buildString {
            if (bookTitle.isNotBlank()) append("《$bookTitle》")
            if (viewLabel.isNotBlank()) {
                if (isNotEmpty()) append(" · ")
                append(viewLabel)
            }
        }
        if (caption.isNotBlank()) {
            canvas.drawText(caption, 28f * scale, bmpH - 16f * scale, footerPaint)
        }
        return bitmap
    }

    suspend fun saveToGallery(
        context: Context,
        bookTitle: String,
        viewLabel: String,
        root: OutlineNode,
        direction: TreeDirection,
    ): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val fileName = AnalysisExporter.safeFileName(bookTitle, viewLabel, "png")
            val bitmap = renderBitmap(bookTitle, viewLabel, root, direction)
            try {
                val resolver = context.contentResolver
                val values = ContentValues().apply {
                    put(MediaStore.Images.Media.DISPLAY_NAME, fileName)
                    put(MediaStore.Images.Media.MIME_TYPE, "image/png")
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/EBookReader")
                        put(MediaStore.Images.Media.IS_PENDING, 1)
                    }
                }
                val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
                    ?: error("无法创建相册图片文件")
                resolver.openOutputStream(uri)?.use { out ->
                    check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)) { "写入图片失败" }
                } ?: error("无法打开文件输出流")
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    values.clear()
                    values.put(MediaStore.Images.Media.IS_PENDING, 0)
                    resolver.update(uri, values, null, null)
                }
                fileName
            } finally {
                bitmap.recycle()
            }
        }
    }

    suspend fun saveToUri(
        context: Context,
        uri: Uri,
        bookTitle: String,
        viewLabel: String,
        root: OutlineNode,
        direction: TreeDirection,
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val bitmap = renderBitmap(bookTitle, viewLabel, root, direction)
            try {
                context.contentResolver.openOutputStream(uri)?.use { out: OutputStream ->
                    check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)) { "写入图片失败" }
                } ?: error("无法打开保存路径")
            } finally {
                bitmap.recycle()
            }
        }
    }
}

@Composable
fun AnalysisExportSheet(
    decomposition: BookDecomposition,
    bookTitle: String,
    author: String,
    activeTreeLabel: String,
    activeTreeRoot: OutlineNode,
    activeTreeDirection: TreeDirection,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var exportingPng by remember { mutableStateOf(false) }

    val mdLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("text/markdown"),
    ) { uri ->
        if (uri != null) {
            scope.launch {
                val md = withContext(Dispatchers.Default) {
                    AnalysisExporter.toMarkdown(
                        d = decomposition,
                        bookTitle = bookTitle,
                        author = author,
                        fullContent = true,
                        outlineOverride = activeTreeRoot,
                    )
                }
                val ok = withContext(Dispatchers.IO) {
                    runCatching {
                        context.contentResolver.openOutputStream(uri)?.use {
                            it.write(md.toByteArray(Charsets.UTF_8))
                        } != null
                    }.getOrDefault(false)
                }
                Toast.makeText(context, if (ok) "已导出 Markdown 文档" else "导出失败", Toast.LENGTH_SHORT).show()
                if (ok) onDismiss()
            }
        }
    }

    val opmlLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("text/x-opml"),
    ) { uri ->
        if (uri != null) {
            scope.launch {
                val opml = withContext(Dispatchers.Default) {
                    AnalysisExporter.toOpml(
                        outline = activeTreeRoot,
                        bookTitle = bookTitle,
                        author = author,
                    )
                }
                val ok = withContext(Dispatchers.IO) {
                    runCatching {
                        context.contentResolver.openOutputStream(uri)?.use {
                            it.write(opml.toByteArray(Charsets.UTF_8))
                        } != null
                    }.getOrDefault(false)
                }
                Toast.makeText(context, if (ok) "已导出 OPML 大纲" else "导出失败", Toast.LENGTH_SHORT).show()
                if (ok) onDismiss()
            }
        }
    }

    AppBottomSheet(
        title = "导出与分享",
        onDismissRequest = onDismiss,
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            ExportOptionRow(
                icon = ArcaneIcons.ScrollSheet,
                title = "导出 Markdown 全文 (.md)",
                subtitle = "包含导读正文、结构脉络、前后呼应、原文细读与各章记录",
                onClick = {
                    val fileName = AnalysisExporter.safeFileName(bookTitle, decomposition.reportTitle, "md")
                    mdLauncher.launch(fileName)
                },
            )
            ArcaneDivider()
            ExportOptionRow(
                icon = ArcaneIcons.TableOfContents,
                title = "导出大纲文件 (.opml)",
                subtitle = "当前「$activeTreeLabel」结构树，可在思维导图或笔记软件中打开",
                onClick = {
                    val fileName = AnalysisExporter.safeFileName(bookTitle, activeTreeLabel, "opml")
                    opmlLauncher.launch(fileName)
                },
            )
            ArcaneDivider()
            ExportOptionRow(
                icon = ArcaneIcons.SelectFrame,
                title = "保存结构图到相册 (.png)",
                subtitle = "将当前「$activeTreeLabel」渲染为高清暖纸长图存入系统相册",
                trailingLoading = exportingPng,
                onClick = {
                    if (exportingPng) return@ExportOptionRow
                    exportingPng = true
                    scope.launch {
                        val res = StructureImageExporter.saveToGallery(
                            context = context,
                            bookTitle = bookTitle,
                            viewLabel = activeTreeLabel,
                            root = activeTreeRoot,
                            direction = activeTreeDirection,
                        )
                        exportingPng = false
                        res.fold(
                            onSuccess = { name ->
                                Toast.makeText(context, "已保存至相册 Pictures/EBookReader/$name", Toast.LENGTH_LONG).show()
                                onDismiss()
                            },
                            onFailure = { e ->
                                Toast.makeText(context, "保存图片失败：${e.message}", Toast.LENGTH_SHORT).show()
                            },
                        )
                    }
                },
            )
            ArcaneDivider()
            ExportOptionRow(
                icon = ArcaneIcons.ShareConstellation,
                title = "作为文本发送或分享",
                subtitle = "调用系统分享面板发送到备忘录或其他应用",
                onClick = {
                    scope.launch {
                        val text = withContext(Dispatchers.Default) {
                            AnalysisExporter.toMarkdown(
                                d = decomposition,
                                bookTitle = bookTitle,
                                author = author,
                                fullContent = true,
                                outlineOverride = activeTreeRoot,
                            )
                        }
                        runCatching {
                            val send = Intent(Intent.ACTION_SEND).apply {
                                type = "text/plain"
                                putExtra(Intent.EXTRA_SUBJECT, "《$bookTitle》内容分析")
                                putExtra(Intent.EXTRA_TEXT, text)
                            }
                            context.startActivity(Intent.createChooser(send, "分享内容分析"))
                        }
                        onDismiss()
                    }
                },
            )
        }
    }
}

@Composable
private fun ExportOptionRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    trailingLoading: Boolean = false,
    onClick: () -> Unit,
) {
    val colors = EBookTheme.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = !trailingLoading, onClick = onClick)
            .padding(vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = colors.accent,
            modifier = Modifier.size(21.dp),
        )
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(
                text = title,
                fontSize = 14.5.sp,
                fontWeight = FontWeight.Medium,
                color = colors.textPrimary,
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = subtitle,
                fontSize = 12.sp,
                lineHeight = 17.5.sp,
                color = colors.textSecondary,
            )
        }
        if (trailingLoading) {
            CircularProgressIndicator(
                modifier = Modifier.size(18.dp),
                strokeWidth = 2.dp,
                color = colors.accent,
            )
        }
    }
}
