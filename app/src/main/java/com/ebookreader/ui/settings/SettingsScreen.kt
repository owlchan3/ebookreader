package com.ebookreader.ui.settings

import android.app.Activity
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.ebookreader.BuildConfig
import com.ebookreader.ui.common.AppConfirmDialog
import com.ebookreader.ui.common.ArcaneIcons
import com.ebookreader.ui.common.EditorialTopBar
import com.ebookreader.ui.common.archivalPaperBackground
import com.ebookreader.ui.theme.EBookTheme
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 方案 A 设置首页：四分组清晰结构 + 零外层套娃 + 零原生 AlertDialog。
 *
 * 1. 阅读与书库 (`01`)：行内阅读进度开关、标签管理抽屉、章节识别规则抽屉
 * 2. 拓展功能 (`02`)：AI 智能助手、语音朗读 (TTS)、智能推荐（各自独立开关 + 点击进入专属配置页）
 * 3. 数据与归档 (`03`)：阅读统计、存储与检索索引子页、导出/导入全库备份
 * 4. 关于 (`04`)：使用帮助、开源许可、版本信息
 */
@Composable
fun SettingsScreen(
    onNavigateToAi: () -> Unit = {},
    onNavigateToTts: () -> Unit = {},
    onNavigateToRecommend: () -> Unit = {},
    onNavigateToStorage: () -> Unit = {},
    onNavigateToStats: () -> Unit = {},
    onNavigateToLicenses: () -> Unit = {},
    onNavigateToHelp: () -> Unit = {},
    viewModel: SettingsViewModel = viewModel(),
) {
    val showReadingProgress by viewModel.showReadingProgress.collectAsState()
    val tags by viewModel.tags.collectAsState()
    val chapterPatterns by viewModel.chapterPatterns.collectAsState()

    val aiEnabled by viewModel.aiEnabled.collectAsState()
    val currentModel by viewModel.model.collectAsState()

    val ttsEnabled by viewModel.ttsEnabled.collectAsState()
    val ttsProvider by viewModel.ttsProvider.collectAsState()
    val ttsSpeed by viewModel.ttsSpeed.collectAsState()

    val recommendEnabled by viewModel.recommendEnabled.collectAsState()
    val preferredGenres by viewModel.preferredGenres.collectAsState()

    val storageDetail by viewModel.storageDetail.collectAsState()
    val isBackingUp by viewModel.isBackingUp.collectAsState()
    val backupMessage by viewModel.backupMessage.collectAsState()

    var showTagsSheet by remember { mutableStateOf(false) }
    var showPatternsSheet by remember { mutableStateOf(false) }

    val exportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            result.data?.data?.let { viewModel.exportBackup(it) }
        }
    }
    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let { viewModel.importBackup(it) }
    }

    LaunchedEffect(Unit) {
        viewModel.refreshTtsEngines()
        viewModel.refreshStorageDetail()
    }

    val modelLabel = viewModel.modelPresets.find { it.first == currentModel }?.second ?: currentModel
    val aiSubtitle = if (aiEnabled) "已启用 · $modelLabel" else "全书问答、智能简介与 AI 分析"
    val ttsSubtitle = if (ttsEnabled) {
        val engineText = if (ttsProvider == "openai") "OpenAI 兼容" else "系统引擎"
        "$engineText · ${String.format(Locale.US, "%.1fx", ttsSpeed)}"
    } else {
        "系统引擎或云端语音朗读"
    }
    val recommendSubtitle = if (recommendEnabled) {
        if (preferredGenres.isEmpty()) "已启用 · 未设偏好题材" else "已启用 · ${preferredGenres.size} 个偏好题材"
    } else {
        "个性化书库与外部书源推荐"
    }
    val storageValueText = storageDetail?.let {
        formatSettingsBytes(it.booksBytes + it.coversBytes + it.dbFileBytes)
    } ?: "查看与清理"

    Scaffold(
        modifier = Modifier.archivalPaperBackground(EBookTheme.colors.background),
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        containerColor = Color.Transparent,
        topBar = {
            EditorialTopBar(
                title = "设置",
                archiveCode = "Atelier",
                showBottomRule = true,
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
            // ── 01 阅读与书库 ──
            SettingsGroupHeader(title = "阅读与书库", indexCode = "01")
            SettingsGroupCard {
                SettingsSwitchRow(
                    icon = ArcaneIcons.OpenTome,
                    title = "书库显示阅读进度",
                    subtitle = if (showReadingProgress) "封面下方始终显示已读百分比" else "仅显示书名与作者，界面更简洁",
                    checked = showReadingProgress,
                    onCheckedChange = { viewModel.setShowReadingProgress(it) },
                )
                SettingsHairlineDivider()
                SettingsNavigationRow(
                    icon = ArcaneIcons.ArchivalTag,
                    title = "标签管理",
                    valueText = "${tags.size} 个",
                    onClick = { showTagsSheet = true },
                )
                SettingsHairlineDivider()
                SettingsNavigationRow(
                    icon = ArcaneIcons.ChapterHeading,
                    title = "章节识别规则",
                    valueText = "${chapterPatterns.count { it.enabled }} 条已启用",
                    onClick = { showPatternsSheet = true },
                )
            }

            Spacer(Modifier.height(EBookTheme.spacing.xl))

            // ── 02 拓展功能（原插件仓库，移除外层套娃） ──
            SettingsGroupHeader(title = "拓展功能", indexCode = "02")
            SettingsGroupCard {
                SettingsSwitchRow(
                    icon = ArcaneIcons.ArcaneStar,
                    title = "AI 智能助手",
                    subtitle = aiSubtitle,
                    checked = aiEnabled,
                    onCheckedChange = { viewModel.setAiEnabled(it) },
                    onClick = onNavigateToAi,
                )
                SettingsHairlineDivider()
                SettingsSwitchRow(
                    icon = ArcaneIcons.ResonanceWave,
                    title = "语音朗读 (TTS)",
                    subtitle = ttsSubtitle,
                    checked = ttsEnabled,
                    onCheckedChange = { viewModel.setTtsEnabled(it) },
                    onClick = onNavigateToTts,
                )
                SettingsHairlineDivider()
                SettingsSwitchRow(
                    icon = ArcaneIcons.AstrolabeCompass,
                    title = "智能推荐",
                    subtitle = recommendSubtitle,
                    checked = recommendEnabled,
                    onCheckedChange = { viewModel.setRecommendEnabled(it) },
                    onClick = onNavigateToRecommend,
                )
            }

            Spacer(Modifier.height(EBookTheme.spacing.xl))

            // ── 03 数据与归档 ──
            SettingsGroupHeader(title = "数据与归档", indexCode = "03")
            SettingsGroupCard {
                SettingsNavigationRow(
                    icon = ArcaneIcons.ChronicleStats,
                    title = "阅读统计",
                    subtitle = "时长、进度与馆藏概览",
                    onClick = onNavigateToStats,
                )
                SettingsHairlineDivider()
                SettingsNavigationRow(
                    icon = ArcaneIcons.ArchiveCoffer,
                    title = "存储与检索索引",
                    subtitle = "空间详情、清理副本与管理索引",
                    valueText = storageValueText,
                    onClick = onNavigateToStorage,
                )
                SettingsHairlineDivider()
                SettingsNavigationRow(
                    icon = ArcaneIcons.CopySheets,
                    title = "导出全库备份",
                    subtitle = "打包书库、书签、笔记与设置",
                    onClick = {
                        val intent = Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
                            addCategory(Intent.CATEGORY_OPENABLE)
                            type = "application/zip"
                            putExtra(
                                Intent.EXTRA_TITLE,
                                "EBookReader_backup_${SimpleDateFormat("yyyyMMdd_HHmm", Locale.US).format(Date())}.zip",
                            )
                        }
                        exportLauncher.launch(intent)
                    },
                    trailing = if (isBackingUp) {
                        { CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp) }
                    } else null,
                )
                SettingsHairlineDivider()
                SettingsNavigationRow(
                    icon = ArcaneIcons.TimeRewind,
                    title = "导入备份恢复",
                    subtitle = "恢复将覆盖当前所有数据",
                    onClick = { importLauncher.launch(arrayOf("*/*")) },
                )
            }

            Spacer(Modifier.height(EBookTheme.spacing.xl))

            // ── 04 关于 ──
            SettingsGroupHeader(title = "关于", indexCode = "04")
            SettingsGroupCard {
                SettingsNavigationRow(
                    icon = ArcaneIcons.CompassHelp,
                    title = "使用帮助",
                    onClick = onNavigateToHelp,
                )
                SettingsHairlineDivider()
                SettingsNavigationRow(
                    icon = ArcaneIcons.ScrollSheet,
                    title = "开源许可",
                    onClick = onNavigateToLicenses,
                )
                SettingsHairlineDivider()
                SettingsNavigationRow(
                    icon = ArcaneIcons.EmblemInfo,
                    title = "EBookReader",
                    valueText = "v${BuildConfig.VERSION_NAME}",
                    onClick = null,
                )
            }

            Spacer(Modifier.height(EBookTheme.spacing.xl))
        }
    }

    if (showTagsSheet) {
        SettingsTagsSheet(
            tags = tags,
            onCreateTag = { viewModel.createTag(it) },
            onUpdateTag = { viewModel.updateTag(it) },
            onDeleteTag = { viewModel.deleteTag(it) },
            onDismiss = { showTagsSheet = false },
        )
    }

    if (showPatternsSheet) {
        SettingsChapterPatternsSheet(
            patterns = chapterPatterns,
            isValidPattern = { viewModel.isValidPattern(it) },
            onAddPattern = { viewModel.addChapterPattern(it) },
            onTogglePattern = { p, enabled -> viewModel.setChapterPatternEnabled(p, enabled) },
            onRemovePattern = { viewModel.removeChapterPattern(it) },
            onDismiss = { showPatternsSheet = false },
        )
    }

    backupMessage?.let { msg ->
        AppConfirmDialog(
            title = "备份与恢复",
            archiveCode = "ARCHIVE",
            message = msg,
            confirmText = "知道了",
            dismissText = null,
            onConfirm = { viewModel.clearBackupMessage() },
            onDismiss = { viewModel.clearBackupMessage() },
        )
    }
}
