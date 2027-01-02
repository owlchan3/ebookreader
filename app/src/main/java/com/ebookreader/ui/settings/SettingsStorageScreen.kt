package com.ebookreader.ui.settings

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ebookreader.ui.common.AppBottomSheet
import com.ebookreader.ui.common.AppConfirmDialog
import com.ebookreader.ui.common.ArcaneIcons
import com.ebookreader.ui.common.EditorialTopBar
import com.ebookreader.ui.common.archivalPaperBackground
import com.ebookreader.ui.theme.EBookTheme

@Composable
fun SettingsStorageScreen(
    viewModel: SettingsViewModel,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val storageDetail by viewModel.storageDetail.collectAsState()
    val bookIndexList by viewModel.bookIndexList.collectAsState()
    val cleanupMessage by viewModel.cleanupMessage.collectAsState()

    var showBookIndexSheet by remember { mutableStateOf(false) }
    var showClearAllConfirm by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        viewModel.refreshStorageDetail()
        viewModel.refreshBookIndexCounts()
    }

    LaunchedEffect(cleanupMessage) {
        cleanupMessage?.let {
            Toast.makeText(context, it, Toast.LENGTH_LONG).show()
            viewModel.clearCleanupMessage()
            viewModel.refreshStorageDetail()
        }
    }

    Scaffold(
        modifier = Modifier.archivalPaperBackground(EBookTheme.colors.background),
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        containerColor = Color.Transparent,
        topBar = {
            EditorialTopBar(
                title = "存储与检索索引",
                showBottomRule = true,
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(ArcaneIcons.ArrowBack, "返回", Modifier.size(21.dp))
                    }
                },
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = EBookTheme.spacing.lg, vertical = EBookTheme.spacing.md),
        ) {
            SettingsGroupHeader(title = "空间占用概览", indexCode = "01")
            SettingsGroupCard {
                val detail = storageDetail
                if (detail == null) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(24.dp),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                        Spacer(Modifier.width(10.dp))
                        Text("正在统计存储空间…", fontSize = 13.sp, color = EBookTheme.colors.textSecondary)
                    }
                } else {
                    val rawTotal = detail.booksBytes + detail.coversBytes + detail.dictionaryBytes + detail.cacheBytes + detail.dbFileBytes
                    val totalBytes = rawTotal.coerceAtLeast(1L)
                    val booksFrac = detail.booksBytes.toFloat() / totalBytes
                    val coversFrac = detail.coversBytes.toFloat() / totalBytes
                    val dictCacheFrac = (detail.dictionaryBytes + detail.cacheBytes).toFloat() / totalBytes
                    val indexFrac = (detail.indexBytes.coerceAtMost(detail.dbFileBytes)).toFloat() / totalBytes
                    val otherDbFrac = ((detail.dbFileBytes - detail.indexBytes).coerceAtLeast(0L)).toFloat() / totalBytes

                    Column(Modifier.padding(16.dp)) {
                        Text(
                            "应用数据总占用（含缓存与数据库）",
                            style = EBookTheme.typography.caption,
                            color = EBookTheme.colors.textTertiary,
                        )
                        Spacer(Modifier.height(2.dp))
                        Text(
                            formatSettingsBytes(rawTotal),
                            style = EBookTheme.typography.numericStat,
                            color = EBookTheme.colors.textPrimary,
                        )
                        Spacer(Modifier.height(12.dp))

                        // 分段占比进度条
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(8.dp)
                                .clip(RoundedCornerShape(4.dp))
                                .background(EBookTheme.colors.surfaceElevated),
                        ) {
                            if (booksFrac > 0.01f) {
                                Box(Modifier.weight(booksFrac).fillMaxHeight().background(EBookTheme.colors.accent))
                            }
                            if (coversFrac > 0.01f) {
                                Box(Modifier.weight(coversFrac).fillMaxHeight().background(EBookTheme.colors.success))
                            }
                            if (dictCacheFrac > 0.01f) {
                                Box(Modifier.weight(dictCacheFrac).fillMaxHeight().background(EBookTheme.colors.textSecondary.copy(alpha = 0.5f)))
                            }
                            if (indexFrac > 0.01f) {
                                Box(Modifier.weight(indexFrac).fillMaxHeight().background(EBookTheme.colors.accent.copy(alpha = 0.45f)))
                            }
                            if (otherDbFrac > 0.01f) {
                                Box(Modifier.weight(otherDbFrac).fillMaxHeight().background(EBookTheme.colors.textTertiary))
                            }
                        }
                        Spacer(Modifier.height(14.dp))

                        StorageBreakdownRow("书籍文件", detail.booksBytes, EBookTheme.colors.accent)
                        Text(
                            "文件 ${detail.bookFileCount} 个 / 书架 ${detail.bookCount} 本 · ${detail.bookBreakdown.replace('\n', '，')}",
                            style = EBookTheme.typography.caption,
                            color = EBookTheme.colors.textTertiary,
                            modifier = Modifier.padding(start = 14.dp, bottom = 6.dp),
                        )
                        StorageBreakdownRow("封面缓存", detail.coversBytes, EBookTheme.colors.success)
                        StorageBreakdownRow("离线词典索引", detail.dictionaryBytes, EBookTheme.colors.textSecondary)
                        StorageBreakdownRow("临时缓存与 WebView", detail.cacheBytes, EBookTheme.colors.textSecondary.copy(alpha = 0.65f))
                        StorageBreakdownRow("检索索引（含向量）", detail.indexBytes, EBookTheme.colors.accent.copy(alpha = 0.45f))
                        StorageBreakdownRow("AI 分析结果", detail.decomposeBytes, EBookTheme.colors.textSecondary)
                        StorageBreakdownRow("对话记录", detail.chatBytes, EBookTheme.colors.textSecondary)
                        StorageBreakdownRow("数据库文件（含 WAL）", detail.dbFileBytes, EBookTheme.colors.textTertiary)
                        Spacer(Modifier.height(8.dp))
                        Text(
                            "检索索引在对书籍使用 AI 对话或 AI 分析时自动生成，删除可释放空间，下次使用会自动重建。",
                            style = EBookTheme.typography.caption,
                            color = EBookTheme.colors.textTertiary,
                        )
                    }
                }
            }

            Spacer(Modifier.height(EBookTheme.spacing.xl))
            SettingsGroupHeader(title = "清理与索引管理", indexCode = "02")
            SettingsGroupCard {
                SettingsNavigationRow(
                    icon = ArcaneIcons.Hourglass,
                    title = "一键清理冗余文件与缓存",
                    subtitle = "清理已删书残留、孤儿封面、临时缓存并压缩数据库",
                    onClick = { viewModel.cleanupStorage() },
                )
                SettingsHairlineDivider()
                SettingsNavigationRow(
                    icon = ArcaneIcons.ArchiveCoffer,
                    title = "按书籍管理检索索引",
                    subtitle = "选择单本书删除其检索向量与分块",
                    valueText = if (bookIndexList.isEmpty()) "暂无索引" else "${bookIndexList.size} 本",
                    onClick = {
                        viewModel.refreshBookIndexCounts()
                        showBookIndexSheet = true
                    },
                )
                SettingsHairlineDivider()
                SettingsNavigationRow(
                    icon = ArcaneIcons.TrashCanister,
                    title = "清空全部检索索引",
                    subtitle = "删除所有书的索引并压缩数据库",
                    isDanger = true,
                    onClick = { showClearAllConfirm = true },
                )
            }
            Spacer(Modifier.height(EBookTheme.spacing.xl))
        }
    }

    if (showBookIndexSheet) {
        AppBottomSheet(
            title = "管理单书检索索引",
            onDismissRequest = { showBookIndexSheet = false },
        ) {
            if (bookIndexList.isEmpty()) {
                Text(
                    "当前没有书籍索引（使用 AI 对话或 AI 分析后才会生成索引）。",
                    style = EBookTheme.typography.bodySecondary,
                    color = EBookTheme.colors.textSecondary,
                )
            } else {
                Column(Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState())) {
                    bookIndexList.forEach { info ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    viewModel.deleteBookIndex(info.bookId)
                                    showBookIndexSheet = false
                                }
                                .padding(vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(info.title, fontSize = 14.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text("索引块数：${info.count}", style = EBookTheme.typography.numericCaption, color = EBookTheme.colors.textSecondary)
                            }
                            Text("删除", fontSize = 13.sp, color = EBookTheme.colors.danger, fontWeight = FontWeight.Medium)
                        }
                    }
                }
            }
        }
    }

    if (showClearAllConfirm) {
        AppConfirmDialog(
            title = "清空全部检索索引",
            archiveCode = "PURGE",
            message = "确定删除所有书籍的检索索引吗？删除后再次使用 AI 对话 / AI 分析时会自动重建。",
            confirmText = "清空",
            isDanger = true,
            onConfirm = {
                showClearAllConfirm = false
                viewModel.clearAllIndexes()
            },
            onDismiss = { showClearAllConfirm = false },
        )
    }
}

@Composable
private fun StorageBreakdownRow(label: String, bytes: Long, dotColor: Color) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(7.dp)
                .clip(RoundedCornerShape(2.dp))
                .background(dotColor),
        )
        Spacer(Modifier.width(7.dp))
        Text(label, fontSize = 13.sp, color = EBookTheme.colors.textPrimary, modifier = Modifier.weight(1f))
        Text(
            formatSettingsBytes(bytes),
            style = EBookTheme.typography.numericCaption.copy(fontSize = 13.sp),
            color = EBookTheme.colors.textSecondary,
        )
    }
}
