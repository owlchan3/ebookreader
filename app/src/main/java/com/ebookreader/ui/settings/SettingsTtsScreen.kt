package com.ebookreader.ui.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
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
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ebookreader.ui.common.AppBottomSheet
import com.ebookreader.ui.common.ArcaneIcons
import com.ebookreader.ui.common.EditorialTopBar
import com.ebookreader.ui.common.archivalPaperBackground
import com.ebookreader.ui.theme.EBookTheme
import java.util.Locale

@Composable
fun SettingsTtsScreen(
    viewModel: SettingsViewModel,
    onBack: () -> Unit,
) {
    val ttsEnabled by viewModel.ttsEnabled.collectAsState()
    val ttsSpeed by viewModel.ttsSpeed.collectAsState()
    val selectedTtsEngine by viewModel.selectedTtsEngine.collectAsState()
    val ttsEngines by viewModel.ttsEngines.collectAsState()
    val ttsProvider by viewModel.ttsProvider.collectAsState()
    val ttsOpenAiUrl by viewModel.ttsOpenAiUrl.collectAsState()
    val ttsOpenAiKey by viewModel.ttsOpenAiKey.collectAsState()
    val ttsOpenAiModel by viewModel.ttsOpenAiModel.collectAsState()
    val ttsOpenAiVoice by viewModel.ttsOpenAiVoice.collectAsState()
    val ttsModelOptions by viewModel.ttsModelOptions.collectAsState()
    val ttsVoiceOptions by viewModel.ttsVoiceOptions.collectAsState()
    val ttsListStatus by viewModel.ttsListStatus.collectAsState()
    val isFetchingTtsLists by viewModel.isFetchingTtsLists.collectAsState()

    var showEngineSheet by remember { mutableStateOf(false) }
    var showUrlSheet by remember { mutableStateOf(false) }
    var showKeySheet by remember { mutableStateOf(false) }
    var showModelSheet by remember { mutableStateOf(false) }
    var showVoiceSheet by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        viewModel.refreshTtsEngines()
    }
    LaunchedEffect(ttsProvider, ttsOpenAiUrl, ttsOpenAiKey) {
        if (ttsProvider == "openai" && ttsOpenAiUrl.isNotBlank() && ttsOpenAiKey.isNotBlank()) {
            viewModel.fetchTtsLists()
        }
    }

    Scaffold(
        modifier = Modifier.archivalPaperBackground(EBookTheme.colors.background),
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        containerColor = Color.Transparent,
        topBar = {
            EditorialTopBar(
                title = "语音朗读",
                archiveCode = "Voice",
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
            SettingsGroupCard {
                SettingsSwitchRow(
                    icon = ArcaneIcons.ResonanceWave,
                    title = "启用语音朗读 (TTS)",
                    subtitle = "在阅读器内支持系统引擎或云端朗读",
                    checked = ttsEnabled,
                    onCheckedChange = { viewModel.setTtsEnabled(it) },
                )
            }

            Spacer(Modifier.height(EBookTheme.spacing.xl))
            SettingsGroupHeader(title = "朗读语速", indexCode = "01")
            SettingsGroupCard {
                Column(Modifier.padding(horizontal = 16.dp, vertical = 14.dp)) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text("播放倍速", fontSize = 14.sp, fontWeight = FontWeight.Medium, color = EBookTheme.colors.textPrimary)
                        Spacer(Modifier.weight(1f))
                        Text(
                            String.format(Locale.US, "%.1fx", ttsSpeed),
                            style = EBookTheme.typography.numericCaption.copy(fontSize = 14.sp, fontWeight = FontWeight.SemiBold),
                            color = EBookTheme.colors.accent,
                        )
                    }
                    Spacer(Modifier.height(6.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("0.5x", style = EBookTheme.typography.numericCaption, color = EBookTheme.colors.textTertiary)
                        Slider(
                            value = ttsSpeed,
                            onValueChange = { viewModel.setTtsSpeed(it) },
                            valueRange = 0.5f..2.0f,
                            steps = 14,
                            colors = SliderDefaults.colors(
                                thumbColor = EBookTheme.colors.accent,
                                activeTrackColor = EBookTheme.colors.accent,
                                inactiveTrackColor = EBookTheme.colors.surfaceElevated,
                            ),
                            modifier = Modifier.weight(1f).padding(horizontal = 8.dp),
                        )
                        Text("2.0x", style = EBookTheme.typography.numericCaption, color = EBookTheme.colors.textTertiary)
                    }
                }
            }

            Spacer(Modifier.height(EBookTheme.spacing.xl))
            SettingsGroupHeader(title = "合成方案", indexCode = "02")
            SettingsGroupCard {
                TtsProviderOptionRow(
                    selected = ttsProvider != "openai",
                    title = "系统语音引擎",
                    subtitle = "使用设备已安装的离线引擎，无需联网",
                    onClick = { viewModel.setTtsProvider("system") },
                )
                SettingsHairlineDivider(insetStart = false)
                TtsProviderOptionRow(
                    selected = ttsProvider == "openai",
                    title = "OpenAI 兼容",
                    subtitle = "调用云端 /audio/speech 协议，需配置地址与 Key",
                    onClick = { viewModel.setTtsProvider("openai") },
                )
            }

            Spacer(Modifier.height(EBookTheme.spacing.xl))
            SettingsGroupHeader(
                title = if (ttsProvider == "openai") "云端接口配置" else "引擎选择",
                indexCode = "03",
            )
            SettingsGroupCard {
                if (ttsProvider == "openai") {
                    SettingsValueRow(
                        label = "API 地址",
                        value = ttsOpenAiUrl.ifBlank { "未配置" },
                        onClick = { showUrlSheet = true },
                    )
                    SettingsHairlineDivider(insetStart = false)
                    SettingsValueRow(
                        label = "API Key",
                        value = maskSecretKey(ttsOpenAiKey),
                        onClick = { showKeySheet = true },
                    )
                    SettingsHairlineDivider(insetStart = false)
                    SettingsValueRow(
                        label = "获取模型与音色",
                        value = ttsListStatus.ifBlank { "点击获取" },
                        onClick = { viewModel.fetchTtsLists() },
                        trailing = if (isFetchingTtsLists) {
                            { CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp) }
                        } else null,
                    )
                    SettingsHairlineDivider(insetStart = false)
                    SettingsValueRow(
                        label = "模型",
                        value = ttsOpenAiModel.ifBlank { "未设置" },
                        onClick = { showModelSheet = true },
                    )
                    SettingsHairlineDivider(insetStart = false)
                    SettingsValueRow(
                        label = "音色",
                        value = ttsOpenAiVoice.ifBlank { "未设置" },
                        onClick = { showVoiceSheet = true },
                    )
                } else {
                    SettingsValueRow(
                        label = "当前引擎",
                        value = viewModel.ttsEngineLabel,
                        onClick = {
                            viewModel.refreshTtsEngines()
                            showEngineSheet = true
                        },
                    )
                }
            }
            Spacer(Modifier.height(EBookTheme.spacing.xl))
        }
    }

    if (showEngineSheet) {
        AppBottomSheet(
            title = "选择 TTS 引擎",
            archiveCode = "ENGINE",
            onDismissRequest = { showEngineSheet = false },
        ) {
            Column(Modifier.heightIn(max = 380.dp).verticalScroll(rememberScrollState())) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clickable {
                            viewModel.setTtsEngine("")
                            showEngineSheet = false
                        }
                        .padding(vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    RadioButton(
                        selected = selectedTtsEngine.isEmpty(),
                        onClick = {
                            viewModel.setTtsEngine("")
                            showEngineSheet = false
                        },
                    )
                    Spacer(Modifier.width(8.dp))
                    Text("系统默认", fontWeight = if (selectedTtsEngine.isEmpty()) FontWeight.Bold else FontWeight.Normal)
                }
                HorizontalDivider(color = EBookTheme.colors.divider)
                if (ttsEngines.isEmpty()) {
                    Text(
                        "未找到其他已安装的语音引擎",
                        fontSize = 13.sp,
                        color = EBookTheme.colors.textSecondary,
                        modifier = Modifier.padding(vertical = 12.dp),
                    )
                }
                ttsEngines.forEach { engine ->
                    val selected = engine.packageName == selectedTtsEngine
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clickable {
                                viewModel.setTtsEngine(engine.packageName)
                                showEngineSheet = false
                            }
                            .padding(vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(
                            selected = selected,
                            onClick = {
                                viewModel.setTtsEngine(engine.packageName)
                                showEngineSheet = false
                            },
                        )
                        Spacer(Modifier.width(8.dp))
                        Column {
                            Text(engine.label, fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal)
                            Text(engine.packageName, fontSize = 11.sp, color = EBookTheme.colors.textTertiary)
                        }
                    }
                }
            }
        }
    }

    if (showUrlSheet) {
        TtsInputSheet(
            title = "API 地址",
            description = "云端 TTS 接口的 Base URL（不含 /audio/speech 路径）。",
            initialValue = ttsOpenAiUrl,
            onDismiss = { showUrlSheet = false },
            onSave = { viewModel.setTtsOpenAiUrl(it); showUrlSheet = false },
        )
    }
    if (showKeySheet) {
        TtsInputSheet(
            title = "API Key",
            description = "云端 TTS 的 Bearer Token。",
            initialValue = ttsOpenAiKey,
            onDismiss = { showKeySheet = false },
            onSave = { viewModel.setTtsOpenAiKey(it); showKeySheet = false },
        )
    }
    if (showModelSheet) {
        TtsOptionPickerSheet(
            title = "选择 TTS 模型",
            description = "从已获取列表中点选，或手动输入模型名。",
            initialValue = ttsOpenAiModel,
            options = ttsModelOptions,
            onDismiss = { showModelSheet = false },
            onSave = { viewModel.setTtsOpenAiModel(it); showModelSheet = false },
        )
    }
    if (showVoiceSheet) {
        TtsOptionPickerSheet(
            title = "选择朗读音色",
            description = "从已获取列表中点选，或手动输入音色名。",
            initialValue = ttsOpenAiVoice,
            options = ttsVoiceOptions,
            onDismiss = { showVoiceSheet = false },
            onSave = { viewModel.setTtsOpenAiVoice(it); showVoiceSheet = false },
        )
    }
}

@Composable
private fun TtsProviderOptionRow(
    selected: Boolean,
    title: String,
    subtitle: String,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected = selected, onClick = onClick)
        Spacer(Modifier.width(8.dp))
        Column(Modifier.weight(1f)) {
            Text(
                title,
                fontSize = 14.sp,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                color = EBookTheme.colors.textPrimary,
            )
            Text(subtitle, fontSize = 12.sp, color = EBookTheme.colors.textSecondary)
        }
    }
}

@Composable
private fun TtsInputSheet(
    title: String,
    description: String,
    initialValue: String,
    onDismiss: () -> Unit,
    onSave: (String) -> Unit,
) {
    var input by remember(initialValue) { mutableStateOf(initialValue) }
    AppBottomSheet(title = title, archiveCode = "CONFIG", onDismissRequest = onDismiss) {
        Text(description, style = EBookTheme.typography.bodySecondary, color = EBookTheme.colors.textSecondary)
        Spacer(Modifier.height(12.dp))
        OutlinedTextField(
            value = input,
            onValueChange = { input = it },
            label = { Text(title) },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
        )
        Spacer(Modifier.height(16.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            TextButton(onClick = onDismiss) { Text("取消") }
            Spacer(Modifier.width(8.dp))
            Button(
                onClick = { onSave(input.trim()) },
                shape = RoundedCornerShape(EBookTheme.radius.pill),
                colors = ButtonDefaults.buttonColors(
                    containerColor = EBookTheme.colors.accent,
                    contentColor = EBookTheme.colors.onAccent,
                ),
            ) { Text("保存") }
        }
    }
}

@Composable
private fun TtsOptionPickerSheet(
    title: String,
    description: String,
    initialValue: String,
    options: List<String>,
    onDismiss: () -> Unit,
    onSave: (String) -> Unit,
) {
    var input by remember(initialValue) { mutableStateOf(initialValue) }
    AppBottomSheet(title = title, archiveCode = "PICKER", onDismissRequest = onDismiss) {
        Text(description, style = EBookTheme.typography.bodySecondary, color = EBookTheme.colors.textSecondary)
        Spacer(Modifier.height(12.dp))
        OutlinedTextField(
            value = input,
            onValueChange = { input = it },
            label = { Text(title) },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
        )
        if (options.isNotEmpty()) {
            Spacer(Modifier.height(10.dp))
            Column(Modifier.fillMaxWidth().heightIn(max = 220.dp).verticalScroll(rememberScrollState())) {
                options.forEach { opt ->
                    Text(
                        text = opt,
                        fontSize = 14.sp,
                        color = if (opt == input) EBookTheme.colors.accent else EBookTheme.colors.textPrimary,
                        fontWeight = if (opt == input) FontWeight.SemiBold else FontWeight.Normal,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { input = opt }
                            .padding(vertical = 10.dp, horizontal = 4.dp),
                    )
                    HorizontalDivider(color = EBookTheme.colors.divider)
                }
            }
        }
        Spacer(Modifier.height(14.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            TextButton(onClick = onDismiss) { Text("取消") }
            Spacer(Modifier.width(8.dp))
            Button(
                onClick = { onSave(input.trim()) },
                shape = RoundedCornerShape(EBookTheme.radius.pill),
                colors = ButtonDefaults.buttonColors(
                    containerColor = EBookTheme.colors.accent,
                    contentColor = EBookTheme.colors.onAccent,
                ),
            ) { Text("保存") }
        }
    }
}
