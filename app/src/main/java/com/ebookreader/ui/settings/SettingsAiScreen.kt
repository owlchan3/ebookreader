package com.ebookreader.ui.settings

import android.widget.Toast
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
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ebookreader.ui.common.AppBottomSheet
import com.ebookreader.ui.common.ArcaneIcons
import com.ebookreader.ui.common.EditorialTopBar
import com.ebookreader.ui.common.archivalPaperBackground
import com.ebookreader.ui.theme.EBookTheme

@Composable
fun SettingsAiScreen(
    viewModel: SettingsViewModel,
    onBack: () -> Unit,
    onNavigateToPromptPresets: () -> Unit,
) {
    val context = LocalContext.current
    val aiEnabled by viewModel.aiEnabled.collectAsState()
    val apiKey by viewModel.apiKey.collectAsState()
    val baseUrl by viewModel.baseUrl.collectAsState()
    val currentModel by viewModel.model.collectAsState()
    val fetchedModels by viewModel.fetchedModels.collectAsState()
    val isFetching by viewModel.isFetchingModels.collectAsState()
    val decomposeTier by viewModel.decomposeTier.collectAsState()
    val decomposeMapModel by viewModel.decomposeMapModel.collectAsState()
    val decomposeReduceModel by viewModel.decomposeReduceModel.collectAsState()
    val decomposeApiKey by viewModel.decomposeApiKey.collectAsState()
    val decomposeBaseUrl by viewModel.decomposeBaseUrl.collectAsState()
    val bgEventSummaryEnabled by viewModel.bgEventSummaryEnabled.collectAsState()

    var showApiKeySheet by remember { mutableStateOf(false) }
    var showBaseUrlSheet by remember { mutableStateOf(false) }
    var showModelSheet by remember { mutableStateOf(false) }
    var showDecomposeSheet by remember { mutableStateOf(false) }
    var showDecomposeTierSheet by remember { mutableStateOf(false) }

    val modelLabel = viewModel.modelPresets.find { it.first == currentModel }?.second ?: currentModel

    Scaffold(
        modifier = Modifier.archivalPaperBackground(EBookTheme.colors.background),
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        containerColor = Color.Transparent,
        topBar = {
            EditorialTopBar(
                title = "AI 智能助手",
                archiveCode = "Intelligence",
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
                    icon = ArcaneIcons.ArcaneStar,
                    title = "启用 AI 智能助手",
                    subtitle = "开启全书问答、智能简介与 AI 分析",
                    checked = aiEnabled,
                    onCheckedChange = { viewModel.setAiEnabled(it) },
                )
            }

            Spacer(Modifier.height(EBookTheme.spacing.xl))
            SettingsGroupHeader(title = "对话与基础接口", indexCode = "01")
            SettingsGroupCard {
                SettingsValueRow(
                    label = "API 地址",
                    value = baseUrl.removePrefix("https://").removePrefix("http://").take(26),
                    onClick = { showBaseUrlSheet = true },
                )
                SettingsHairlineDivider(insetStart = false)
                SettingsValueRow(
                    label = "API Key",
                    value = maskSecretKey(apiKey),
                    onClick = { showApiKeySheet = true },
                )
                SettingsHairlineDivider(insetStart = false)
                SettingsValueRow(
                    label = "主模型",
                    value = modelLabel,
                    onClick = { showModelSheet = true },
                )
            }

            Spacer(Modifier.height(EBookTheme.spacing.xl))
            SettingsGroupHeader(title = "AI 分析独立配置", indexCode = "02")
            SettingsGroupCard {
                Text(
                    text = "可配置默认拆书档位与 Map/Reduce 分级模型（如 deepseek-chat 打包拆章 + deepseek-reasoner 顶层综合）；留空项沿用上方主配置。",
                    style = EBookTheme.typography.bodySecondary.copy(fontSize = 12.sp),
                    color = EBookTheme.colors.textSecondary,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                )
                SettingsHairlineDivider(insetStart = false)
                SettingsValueRow(
                    label = "默认拆书档位",
                    value = com.ebookreader.ui.decompose.DecomposePrompts.tierLabel(decomposeTier),
                    onClick = { showDecomposeTierSheet = true },
                )
                SettingsHairlineDivider(insetStart = false)
                SettingsValueRow(
                    label = "逐章模型 (Map)",
                    value = decomposeMapModel.ifBlank { "沿用主模型" },
                    onClick = { showDecomposeSheet = true },
                )
                SettingsHairlineDivider(insetStart = false)
                SettingsValueRow(
                    label = "综合模型 (Reduce)",
                    value = decomposeReduceModel.ifBlank { "沿用主模型" },
                    onClick = { showDecomposeSheet = true },
                )
                SettingsHairlineDivider(insetStart = false)
                SettingsValueRow(
                    label = "逐章 API 地址",
                    value = decomposeBaseUrl.ifBlank { "沿用主地址" },
                    onClick = { showDecomposeSheet = true },
                )
                SettingsHairlineDivider(insetStart = false)
                SettingsValueRow(
                    label = "逐章 API Key",
                    value = if (decomposeApiKey.isBlank()) "沿用主 Key" else maskSecretKey(decomposeApiKey),
                    onClick = { showDecomposeSheet = true },
                )
            }

            Spacer(Modifier.height(EBookTheme.spacing.xl))
            SettingsGroupHeader(title = "提示词与世界书", indexCode = "03")
            SettingsGroupCard {
                SettingsNavigationRow(
                    icon = ArcaneIcons.DialogueScroll,
                    title = "Prompt 编排栈与世界书",
                    subtitle = "管理方案包、全局立场、书籍世界书与高级管道",
                    onClick = onNavigateToPromptPresets,
                )
                SettingsHairlineDivider(insetStart = true)
                SettingsSwitchRow(
                    icon = ArcaneIcons.TimeRewind,
                    title = "后台自动补全事件摘要",
                    subtitle = "默认关闭；长书开启后会额外消耗 Token",
                    checked = bgEventSummaryEnabled,
                    onCheckedChange = { viewModel.setBgEventSummaryEnabled(it) },
                )
            }
            Spacer(Modifier.height(EBookTheme.spacing.xl))
        }
    }

    if (showApiKeySheet) {
        var keyInput by remember(apiKey) { mutableStateOf(apiKey) }
        AppBottomSheet(
            title = "配置 API Key",
            archiveCode = "KEY",
            onDismissRequest = { showApiKeySheet = false },
        ) {
            Text(
                "支持 OpenAI / Anthropic 兼容接口的 Bearer Key。",
                style = EBookTheme.typography.bodySecondary,
                color = EBookTheme.colors.textSecondary,
            )
            Spacer(Modifier.height(12.dp))
            OutlinedTextField(
                value = keyInput,
                onValueChange = { keyInput = it },
                label = { Text("API Key") },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
            )
            Spacer(Modifier.height(16.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = { showApiKeySheet = false }) { Text("取消") }
                Spacer(Modifier.width(8.dp))
                Button(
                    onClick = {
                        viewModel.setApiKey(keyInput.trim())
                        showApiKeySheet = false
                        Toast.makeText(context, "API Key 已保存", Toast.LENGTH_SHORT).show()
                    },
                    shape = RoundedCornerShape(EBookTheme.radius.pill),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = EBookTheme.colors.accent,
                        contentColor = EBookTheme.colors.onAccent,
                    ),
                ) { Text("保存") }
            }
        }
    }

    if (showBaseUrlSheet) {
        var urlInput by remember(baseUrl) { mutableStateOf(baseUrl) }
        AppBottomSheet(
            title = "配置 API 地址",
            archiveCode = "ENDPOINT",
            onDismissRequest = { showBaseUrlSheet = false },
        ) {
            Text(
                "输入兼容 OpenAI / Anthropic 格式的 Base URL。\n默认：https://api.deepseek.com/v1",
                style = EBookTheme.typography.bodySecondary,
                color = EBookTheme.colors.textSecondary,
            )
            Spacer(Modifier.height(12.dp))
            OutlinedTextField(
                value = urlInput,
                onValueChange = { urlInput = it },
                label = { Text("Base URL") },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
            )
            Spacer(Modifier.height(6.dp))
            Text(
                "实际请求路径：{Base URL}/chat/completions",
                style = EBookTheme.typography.caption,
                color = EBookTheme.colors.textTertiary,
            )
            Spacer(Modifier.height(16.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = { showBaseUrlSheet = false }) { Text("取消") }
                Spacer(Modifier.width(8.dp))
                Button(
                    onClick = {
                        viewModel.setBaseUrl(urlInput.trim())
                        showBaseUrlSheet = false
                        Toast.makeText(context, "API 地址已保存", Toast.LENGTH_SHORT).show()
                    },
                    shape = RoundedCornerShape(EBookTheme.radius.pill),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = EBookTheme.colors.accent,
                        contentColor = EBookTheme.colors.onAccent,
                    ),
                ) { Text("保存") }
            }
        }
    }

    if (showModelSheet) {
        val isPreset = viewModel.modelPresets.any { it.first == currentModel }
        var customModelInput by remember(currentModel) { mutableStateOf(if (isPreset) "" else currentModel) }
        var showCustomInput by remember(currentModel) { mutableStateOf(!isPreset) }
        AppBottomSheet(
            title = "选择 AI 模型",
            archiveCode = "MODEL",
            onDismissRequest = { showModelSheet = false },
        ) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .heightIn(max = 380.dp)
                    .verticalScroll(rememberScrollState()),
            ) {
                viewModel.modelPresets.forEach { (id, label) ->
                    val isSelected = id == currentModel
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clickable {
                                viewModel.setModel(id)
                                showModelSheet = false
                            }
                            .padding(vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(
                            selected = isSelected && !showCustomInput,
                            onClick = {
                                viewModel.setModel(id)
                                showModelSheet = false
                            },
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(label, fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal)
                    }
                }
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clickable { showCustomInput = true }
                        .padding(vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    RadioButton(selected = showCustomInput, onClick = { showCustomInput = true })
                    Spacer(Modifier.width(8.dp))
                    Text("自定义模型", fontWeight = if (showCustomInput) FontWeight.Bold else FontWeight.Normal)
                }
                if (showCustomInput) {
                    OutlinedTextField(
                        value = customModelInput,
                        onValueChange = { customModelInput = it },
                        label = { Text("模型名称") },
                        placeholder = { Text("如 gpt-4o, claude-sonnet-4") },
                        modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
                        singleLine = true,
                    )
                }
                Spacer(Modifier.height(8.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "从 API 获取模型列表",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium,
                        color = EBookTheme.colors.textSecondary,
                    )
                    Spacer(Modifier.weight(1f))
                    if (isFetching) {
                        CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                    } else {
                        TextButton(onClick = { viewModel.fetchModels() }) { Text("获取", fontSize = 13.sp) }
                    }
                }
                fetchedModels.forEach { modelId ->
                    val selected = modelId == currentModel
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clickable {
                                viewModel.setModel(modelId)
                                showCustomInput = false
                                showModelSheet = false
                            }
                            .padding(vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(
                            selected = selected,
                            onClick = {
                                viewModel.setModel(modelId)
                                showCustomInput = false
                                showModelSheet = false
                            },
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(modelId, fontSize = 13.sp)
                    }
                }
            }
            Spacer(Modifier.height(12.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = { showModelSheet = false }) { Text("关闭") }
                Spacer(Modifier.width(8.dp))
                Button(
                    onClick = {
                        if (showCustomInput && customModelInput.isNotBlank()) {
                            viewModel.setModel(customModelInput.trim())
                        }
                        showModelSheet = false
                    },
                    shape = RoundedCornerShape(EBookTheme.radius.pill),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = EBookTheme.colors.accent,
                        contentColor = EBookTheme.colors.onAccent,
                    ),
                ) { Text("确定") }
            }
        }
    }

    if (showDecomposeTierSheet) {
        val options = listOf(
            Triple("compact", "极速导读 (L1)", "完整目录 + 语义/MMR 代表段抽样，2 次请求，省 85%–90% 费用"),
            Triple("standard", "经济标准 (L2 · 默认)", "12k–16k 动态打包全覆盖 + 实体账本 + 2 次缓存对齐 Reduce"),
            Triple("deep", "深度全析 (L2)", "动态打包全覆盖 + 卷级树状 Reduce + 人物小传/原句池/拓展阅读"),
        )
        AppBottomSheet(
            title = "默认拆书档位",
            archiveCode = "TIER",
            onDismissRequest = { showDecomposeTierSheet = false },
        ) {
            options.forEach { (key, title, desc) ->
                val selected = decomposeTier == key
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            viewModel.setDecomposeTier(key)
                            showDecomposeTierSheet = false
                        }
                        .padding(vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            title,
                            fontSize = 14.sp,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                            color = if (selected) EBookTheme.colors.accent else EBookTheme.colors.textPrimary,
                        )
                        Spacer(Modifier.height(2.dp))
                        Text(desc, fontSize = 12.sp, color = EBookTheme.colors.textSecondary)
                    }
                    if (selected) {
                        Text("当前", fontSize = 12.sp, color = EBookTheme.colors.accent, fontWeight = FontWeight.SemiBold)
                    }
                }
                SettingsHairlineDivider(insetStart = false)
            }
        }
    }

    if (showDecomposeSheet) {
        var mapModel by remember(decomposeMapModel) { mutableStateOf(decomposeMapModel) }
        var reduceModel by remember(decomposeReduceModel) { mutableStateOf(decomposeReduceModel) }
        var baseUrlInput by remember(decomposeBaseUrl) { mutableStateOf(decomposeBaseUrl) }
        var apiKeyInput by remember(decomposeApiKey) { mutableStateOf(decomposeApiKey) }
        AppBottomSheet(
            title = "AI 分析分模型配置",
            archiveCode = "ANALYSIS",
            onDismissRequest = { showDecomposeSheet = false },
        ) {
            Text(
                "Map 打包拆章可用低价模型（如 deepseek-chat / qwen-flash），Reduce 顶层综合可按需指定推理强模型（如 deepseek-reasoner）。留空项沿用主设置。",
                style = EBookTheme.typography.bodySecondary,
                color = EBookTheme.colors.textSecondary,
            )
            Spacer(Modifier.height(12.dp))
            OutlinedTextField(
                value = mapModel,
                onValueChange = { mapModel = it },
                label = { Text("逐章模型 Map（低价）") },
                placeholder = { Text("留空沿用主模型") },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
            )
            Spacer(Modifier.height(10.dp))
            OutlinedTextField(
                value = reduceModel,
                onValueChange = { reduceModel = it },
                label = { Text("综合模型 Reduce（强推理可选）") },
                placeholder = { Text("留空沿用主模型") },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
            )
            Spacer(Modifier.height(10.dp))
            OutlinedTextField(
                value = baseUrlInput,
                onValueChange = { baseUrlInput = it },
                label = { Text("逐章 API 地址") },
                placeholder = { Text("留空沿用主 API 地址") },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
            )
            Spacer(Modifier.height(10.dp))
            OutlinedTextField(
                value = apiKeyInput,
                onValueChange = { apiKeyInput = it },
                label = { Text("逐章 API Key") },
                placeholder = { Text("留空沿用主 API Key") },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
            )
            Spacer(Modifier.height(16.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = { showDecomposeSheet = false }) { Text("取消") }
                Spacer(Modifier.width(8.dp))
                Button(
                    onClick = {
                        viewModel.setDecomposeMapModel(mapModel)
                        viewModel.setDecomposeReduceModel(reduceModel)
                        viewModel.setDecomposeBaseUrl(baseUrlInput)
                        viewModel.setDecomposeApiKey(apiKeyInput)
                        showDecomposeSheet = false
                    },
                    shape = RoundedCornerShape(EBookTheme.radius.pill),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = EBookTheme.colors.accent,
                        contentColor = EBookTheme.colors.onAccent,
                    ),
                ) { Text("保存") }
            }
        }
    }
}
