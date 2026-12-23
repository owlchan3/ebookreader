package com.ebookreader.ui.decompose

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ebookreader.domain.decompose.BookModalityRouter
import com.ebookreader.domain.model.BookModality
import com.ebookreader.domain.model.DecomposeRequest
import com.ebookreader.domain.model.PromptPreset
import com.ebookreader.ui.theme.EBookTheme

private val SELECTABLE_MODALITIES = listOf(
    BookModality.NARRATIVE,
    BookModality.ARGUMENT,
    BookModality.CONCEPT_STEM,
    BookModality.DISCRETE_REF,
    BookModality.CLASSICAL_HISTORY,
)

private data class TierOption(
    val key: String,
    val title: String,
    val subtitle: String,
)

private val TIER_OPTIONS = listOf(
    TierOption("compact", "极速导读 (L1)", "语义/MMR 代表段抽样，2 次请求，10–20 秒"),
    TierOption("standard", "经济标准 (L2)", "12k–16k 动态打包全覆盖 + 实体账本 + 2 次 Reduce"),
    TierOption("deep", "深度全析 (L2)", "动态打包全覆盖 + 卷级树状 Reduce + 完整人物小传/原句池"),
)

/**
 * 拆书启动前配置面板：5 模态预览/切换 + 离散条目保护提示 + 档位选择 + 读者定向视角输入与 P0 预设芯片。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DecomposeSetupPanel(
    detectedModality: BookModality,
    defaultTier: String,
    modalityPresets: List<PromptPreset>,
    hintBookType: String,
    hasExistingReports: Boolean,
    onCancelNewReport: () -> Unit,
    onStart: (DecomposeRequest) -> Unit,
) {
    var selectedModality by remember(detectedModality) { mutableStateOf(detectedModality) }
    var selectedTier by remember(detectedModality, defaultTier) {
        mutableStateOf(
            if (detectedModality == BookModality.DISCRETE_REF) "compact"
            else defaultTier.ifBlank { "standard" }
        )
    }
    var focusPrompt by remember { mutableStateOf("") }
    var selectedPresetId by remember { mutableStateOf("") }

    LaunchedEffect(selectedModality) {
        if (selectedModality == BookModality.DISCRETE_REF && selectedTier != "compact") {
            // 仅在切到离散参考型时自动提示用户默认推荐 L1，仍允许手动再点回 L2
            selectedTier = "compact"
        }
    }

    val strategy = BookModalityRouter.strategyFor(selectedModality)

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        // 1. 书籍结构模态分流（5 模态）
        Surface(
            shape = RoundedCornerShape(12.dp),
            color = EBookTheme.colors.surfacePrimary,
            border = BorderStroke(0.75.dp, EBookTheme.colors.divider),
        ) {
            Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("1. 书籍结构模态（已 0 Token 预判）", fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    SELECTABLE_MODALITIES.forEach { mod ->
                        FilterChip(
                            selected = selectedModality == mod,
                            onClick = { selectedModality = mod },
                            label = { Text(mod.label, fontSize = 12.sp) },
                        )
                    }
                }
                Text(
                    text = strategy.modalityGuidance,
                    fontSize = 12.sp,
                    lineHeight = 18.sp,
                    color = EBookTheme.colors.textSecondary,
                )
                if (strategy.defaultDisableFullMap) {
                    Text(
                        text = "提示：此类离散条目/诗歌/参考书默认关闭全量逐章拆书，推荐直接使用「极速导读 (L1)」以节省 85%+ 费用。",
                        fontSize = 12.sp,
                        lineHeight = 17.sp,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
            }
        }

        // 2. 分析档位选择（接通 decompose_tier）
        Surface(
            shape = RoundedCornerShape(12.dp),
            color = EBookTheme.colors.surfacePrimary,
            border = BorderStroke(0.75.dp, EBookTheme.colors.divider),
        ) {
            Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("2. 分析档位", fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                TIER_OPTIONS.forEach { opt ->
                    val isSelected = selectedTier == opt.key
                    Surface(
                        onClick = { selectedTier = opt.key },
                        shape = RoundedCornerShape(10.dp),
                        color = if (isSelected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
                        else EBookTheme.colors.background,
                        border = BorderStroke(
                            width = if (isSelected) 1.2.dp else 0.75.dp,
                            color = if (isSelected) MaterialTheme.colorScheme.primary else EBookTheme.colors.divider,
                        ),
                    ) {
                        Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp)) {
                            Text(
                                text = opt.title,
                                fontSize = 13.sp,
                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                color = if (isSelected) MaterialTheme.colorScheme.primary else EBookTheme.colors.textPrimary,
                            )
                            Spacer(Modifier.height(2.dp))
                            Text(
                                text = opt.subtitle,
                                fontSize = 11.sp,
                                color = EBookTheme.colors.textSecondary,
                            )
                        }
                    }
                }
            }
        }

        // 3. 读者定向视角 / 我最关心的问题 + P0 预设芯片
        Surface(
            shape = RoundedCornerShape(12.dp),
            color = EBookTheme.colors.surfacePrimary,
            border = BorderStroke(0.75.dp, EBookTheme.colors.divider),
        ) {
            Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("3. 定向视角 / 最关心的问题（可选）", fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                Text(
                    text = "留空则生成全书综合报告；输入特定问题可保存为独立定向报告，与全书报告并存。",
                    fontSize = 12.sp,
                    color = EBookTheme.colors.textSecondary,
                )
                OutlinedTextField(
                    value = focusPrompt,
                    onValueChange = { focusPrompt = it },
                    modifier = Modifier.fillMaxWidth(),
                    placeholder = { Text("例如：梳理主角与反派势力的博弈脉络 / 提炼核心公式与适用边界…", fontSize = 12.sp) },
                    minLines = 2,
                    maxLines = 4,
                )
                if (modalityPresets.isNotEmpty()) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        modalityPresets.forEach { preset ->
                            val active = selectedPresetId == preset.id
                            FilterChip(
                                selected = active,
                                onClick = {
                                    if (active) {
                                        selectedPresetId = ""
                                    } else {
                                        selectedPresetId = preset.id
                                        if (focusPrompt.isBlank()) {
                                            focusPrompt = preset.name.removePrefix("定向：")
                                        }
                                    }
                                },
                                label = { Text(preset.name.removePrefix("定向："), fontSize = 11.sp) },
                            )
                        }
                    }
                }
            }
        }

        // 4. 启动操作栏
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            if (hasExistingReports) {
                OutlinedButton(onClick = onCancelNewReport) {
                    Text("返回已有报告")
                }
                Spacer(Modifier.width(10.dp))
            }
            Button(
                onClick = {
                    onStart(
                        DecomposeRequest(
                            bookType = hintBookType.ifBlank { "auto" },
                            tier = selectedTier,
                            modalityOverride = selectedModality,
                            focusPrompt = focusPrompt.trim(),
                            focusPresetId = selectedPresetId,
                            forceFullMapForDiscrete = selectedModality == BookModality.DISCRETE_REF && selectedTier != "compact",
                        )
                    )
                },
                colors = ButtonDefaults.buttonColors(
                    containerColor = EBookTheme.colors.accent,
                    contentColor = EBookTheme.colors.onAccent,
                ),
            ) {
                Text("开始 AI 分析")
            }
        }
        Spacer(Modifier.height(16.dp))
    }
}
