package com.ebookreader.ui.decompose

import android.content.Intent
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountTree
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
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
import com.ebookreader.domain.decompose.BookModalityRouter
import com.ebookreader.domain.decompose.OutlineExporter
import com.ebookreader.domain.model.BookDecomposition
import com.ebookreader.domain.model.BookModality
import com.ebookreader.ui.common.AppBottomSheet
import com.ebookreader.ui.theme.EBookTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 拆书大纲与思维导图一键导出抽屉（Markdown / OPML / 高清长图 PNG / 快速分享）。
 */
@Composable
fun DecomposeExportSheet(
    decomposition: BookDecomposition,
    bookTitle: String,
    bookAuthor: String,
    collapsedIds: Set<String> = emptySet(),
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var exportingLabel by remember { mutableStateOf<String?>(null) }

    val effectiveOutline = remember(decomposition, bookTitle) {
        OutlineExporter.resolveEffectiveOutline(decomposition, bookTitle)
    }
    val subtitle = remember(decomposition) {
        val mod = BookModality.fromKey(decomposition.modality).label
        val tier = DecomposePrompts.tierLabel(decomposition.tier)
        val type = BookModalityRouter.bookTypeLabel(decomposition.bookType)
        "$mod · $type · $tier" + if (decomposition.focusPrompt.isNotBlank()) " · ${decomposition.focusPrompt}" else ""
    }

    val mdLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("text/markdown"),
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            exportingLabel = "正在导出 Markdown…"
            val ok = withContext(Dispatchers.IO) {
                try {
                    val text = OutlineExporter.toMarkdown(
                        decomposition = decomposition,
                        bookTitle = bookTitle,
                        author = bookAuthor,
                        includeFullSections = true,
                    )
                    context.contentResolver.openOutputStream(uri)?.use { out ->
                        out.write(text.toByteArray(Charsets.UTF_8))
                        out.flush()
                    } != null
                } catch (_: Exception) {
                    false
                }
            }
            exportingLabel = null
            Toast.makeText(context, if (ok) "已导出 Markdown 大纲 (.md)" else "导出 Markdown 失败", Toast.LENGTH_SHORT).show()
            if (ok) onDismiss()
        }
    }

    val opmlLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("text/x-opml"),
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            exportingLabel = "正在导出 OPML…"
            val ok = withContext(Dispatchers.IO) {
                try {
                    val xml = OutlineExporter.toOpml(
                        outline = effectiveOutline,
                        bookTitle = bookTitle,
                        author = bookAuthor,
                    )
                    context.contentResolver.openOutputStream(uri)?.use { out ->
                        out.write(xml.toByteArray(Charsets.UTF_8))
                        out.flush()
                    } != null
                } catch (_: Exception) {
                    false
                }
            }
            exportingLabel = null
            Toast.makeText(context, if (ok) "已导出 OPML 导图（兼容 XMind / 幕布）" else "导出 OPML 失败", Toast.LENGTH_SHORT).show()
            if (ok) onDismiss()
        }
    }

    AppBottomSheet(
        title = "导出大纲与思维导图",
        archiveCode = "EXPORT",
        onDismissRequest = { if (exportingLabel == null) onDismiss() },
    ) {
        if (exportingLabel != null) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(vertical = 20.dp),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                Spacer(Modifier.width(12.dp))
                Text(exportingLabel.orEmpty(), fontSize = 14.sp)
            }
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                ExportActionCard(
                    icon = Icons.Default.Description,
                    title = "导出 Markdown 完整大纲 (.md)",
                    subtitle = "包含全书总结、彩色大纲树层级、各模块与逐章摘要，适合导入 Obsidian / Notion",
                    onClick = {
                        val name = OutlineExporter.buildSafeFileName(bookTitle, decomposition.reportTitle, "md")
                        mdLauncher.launch(name)
                    },
                )
                ExportActionCard(
                    icon = Icons.Default.AccountTree,
                    title = "导出 OPML 导图文件 (.opml)",
                    subtitle = "XMind / 幕布 / MindNode 通用标准格式，节点保留标题与摘要备注",
                    onClick = {
                        val name = OutlineExporter.buildSafeFileName(bookTitle, decomposition.reportTitle, "opml")
                        opmlLauncher.launch(name)
                    },
                )
                ExportActionCard(
                    icon = Icons.Default.Image,
                    title = "保存高清思维导图长图 (.png)",
                    subtitle = "按当前树展开状态渲染高清暖纸长图并保存至系统相册（Pictures/EBookReader）",
                    onClick = {
                        scope.launch {
                            exportingLabel = "正在渲染高清思维导图长图…"
                            val fileName = OutlineExporter.buildSafeFileName(bookTitle, decomposition.reportTitle, "png")
                            val res = MindmapPngExporter.saveToGallery(
                                context = context,
                                outline = effectiveOutline,
                                bookTitle = bookTitle,
                                subtitle = subtitle,
                                fileName = fileName,
                                collapsedIds = collapsedIds,
                            )
                            exportingLabel = null
                            Toast.makeText(context, res.message, Toast.LENGTH_LONG).show()
                            if (res.success) onDismiss()
                        }
                    },
                )
                ExportActionCard(
                    icon = Icons.Default.Share,
                    title = "系统快速分享（纯文本大纲）",
                    subtitle = "直接发送到微信、备忘录或其他笔记应用",
                    onClick = {
                        val md = OutlineExporter.toMarkdown(
                            decomposition = decomposition,
                            bookTitle = bookTitle,
                            author = bookAuthor,
                            includeFullSections = false,
                        )
                        val sendIntent = Intent(Intent.ACTION_SEND).apply {
                            type = "text/plain"
                            putExtra(Intent.EXTRA_SUBJECT, "$bookTitle — AI 大纲")
                            putExtra(Intent.EXTRA_TEXT, md)
                        }
                        context.startActivity(Intent.createChooser(sendIntent, "分享大纲"))
                        onDismiss()
                    },
                )
            }
            Spacer(Modifier.height(8.dp))
        }
    }
}

@Composable
private fun ExportActionCard(
    icon: ImageVector,
    title: String,
    subtitle: String,
    onClick: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = EBookTheme.colors.surfacePrimary,
        border = BorderStroke(0.75.dp, EBookTheme.colors.divider),
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(22.dp),
            )
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(title, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(2.dp))
                Text(subtitle, fontSize = 11.5.sp, lineHeight = 16.sp, color = EBookTheme.colors.textSecondary)
            }
        }
    }
}
