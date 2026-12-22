package com.ebookreader.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.InputChip
import androidx.compose.material3.InputChipDefaults
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ebookreader.data.network.ChapterPattern
import com.ebookreader.domain.model.Tag
import com.ebookreader.ui.common.AppBottomSheet
import com.ebookreader.ui.common.AppConfirmDialog
import com.ebookreader.ui.common.ArcaneIcons
import com.ebookreader.ui.theme.EBookTheme
import com.ebookreader.ui.theme.readTagChipColors

/** 设置首页 → 标签管理底部抽屉。 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun SettingsTagsSheet(
    tags: List<Tag>,
    onCreateTag: (String) -> Unit,
    onUpdateTag: (Tag) -> Unit,
    onDeleteTag: (Tag) -> Unit,
    onDismiss: () -> Unit,
) {
    var newTagName by remember { mutableStateOf("") }
    var editingTag by remember { mutableStateOf<Tag?>(null) }
    var deletingTag by remember { mutableStateOf<Tag?>(null) }
    var showReadIntro by remember { mutableStateOf(false) }
    var showPinIntro by remember { mutableStateOf(false) }

    val specialColors = readTagChipColors()

    AppBottomSheet(
        title = "标签管理",
        archiveCode = "TAGS",
        onDismissRequest = onDismiss,
    ) {
        if (tags.isEmpty()) {
            Text("暂无标签，在下方新建一个吧。", style = EBookTheme.typography.bodySecondary, color = EBookTheme.colors.textTertiary)
        } else {
            Column(Modifier.fillMaxWidth().heightIn(max = 260.dp).verticalScroll(rememberScrollState())) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    tags.forEach { tag ->
                        key(tag.id) {
                            when {
                                tag.isReadTag -> InputChip(
                                    selected = false,
                                    onClick = { showReadIntro = true },
                                    label = { Text(tag.name, fontSize = 13.sp) },
                                    colors = InputChipDefaults.inputChipColors(
                                        containerColor = specialColors.container,
                                        labelColor = specialColors.label,
                                    ),
                                )
                                tag.isPinTag -> InputChip(
                                    selected = false,
                                    onClick = { showPinIntro = true },
                                    label = { Text(tag.name, fontSize = 13.sp) },
                                    colors = InputChipDefaults.inputChipColors(
                                        containerColor = specialColors.container,
                                        labelColor = specialColors.label,
                                    ),
                                )
                                else -> InputChip(
                                    selected = false,
                                    onClick = { editingTag = tag },
                                    label = { Text(tag.name, fontSize = 13.sp) },
                                    trailingIcon = {
                                        IconButton(
                                            onClick = { deletingTag = tag },
                                            modifier = Modifier.size(16.dp),
                                        ) {
                                            Icon(ArcaneIcons.TrashCanister, "删除", Modifier.size(13.dp), tint = EBookTheme.colors.danger)
                                        }
                                    },
                                )
                            }
                        }
                    }
                }
            }
        }

        Spacer(Modifier.height(12.dp))
        HorizontalDivider(color = EBookTheme.colors.divider)
        Spacer(Modifier.height(12.dp))

        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = newTagName,
                onValueChange = { newTagName = it },
                label = { Text("新建标签") },
                modifier = Modifier.weight(1f),
                singleLine = true,
            )
            Spacer(Modifier.width(8.dp))
            Button(
                enabled = newTagName.isNotBlank(),
                onClick = {
                    onCreateTag(newTagName.trim())
                    newTagName = ""
                },
                shape = RoundedCornerShape(EBookTheme.radius.pill),
                colors = ButtonDefaults.buttonColors(
                    containerColor = EBookTheme.colors.accent,
                    contentColor = EBookTheme.colors.onAccent,
                ),
            ) { Text("添加") }
        }
    }

    editingTag?.let { tag ->
        var editName by remember(tag.id) { mutableStateOf(tag.name) }
        AppBottomSheet(title = "编辑标签", archiveCode = "EDIT", onDismissRequest = { editingTag = null }) {
            OutlinedTextField(
                value = editName,
                onValueChange = { editName = it },
                label = { Text("标签名称") },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
            )
            Spacer(Modifier.height(14.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = { editingTag = null }) { Text("取消") }
                Spacer(Modifier.width(8.dp))
                Button(
                    enabled = editName.isNotBlank(),
                    onClick = {
                        onUpdateTag(tag.copy(name = editName.trim()))
                        editingTag = null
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

    deletingTag?.let { tag ->
        AppConfirmDialog(
            title = "删除标签",
            archiveCode = "DELETE",
            message = "确定要删除标签「${tag.name}」吗？\n该标签将从所有书籍和书架中移除。",
            confirmText = "删除",
            isDanger = true,
            onConfirm = {
                onDeleteTag(tag)
                deletingTag = null
            },
            onDismiss = { deletingTag = null },
        )
    }

    if (showReadIntro) {
        AppConfirmDialog(
            title = "「已阅」标签",
            archiveCode = "SYSTEM",
            message = "特殊系统标签，不可删除。标记为「已阅」的书籍在统计中全本视为已读（进度按 100% 计算）。",
            confirmText = "知道了",
            dismissText = null,
            onConfirm = { showReadIntro = false },
            onDismiss = { showReadIntro = false },
        )
    }

    if (showPinIntro) {
        AppConfirmDialog(
            title = "「置顶」标签",
            archiveCode = "SYSTEM",
            message = "特殊系统标签，不可删除。当书架按「最近阅读」排列时，带「置顶」的书籍固定排在最前面。",
            confirmText = "知道了",
            dismissText = null,
            onConfirm = { showPinIntro = false },
            onDismiss = { showPinIntro = false },
        )
    }
}

/** 设置首页 → 自定义章节识别正则底部抽屉。 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun SettingsChapterPatternsSheet(
    patterns: List<ChapterPattern>,
    isValidPattern: (String) -> Boolean,
    onAddPattern: (String) -> Unit,
    onTogglePattern: (String, Boolean) -> Unit,
    onRemovePattern: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var patternInput by remember { mutableStateOf("") }
    val errorMsg = if (patternInput.isNotBlank() && !isValidPattern(patternInput)) "正则表达式语法无效" else null

    AppBottomSheet(
        title = "章节识别规则",
        archiveCode = "REGEX",
        onDismissRequest = onDismiss,
    ) {
        Text(
            "添加标准 Regex 规则用于识别章节标题；点击规则可启用/停用。",
            style = EBookTheme.typography.bodySecondary,
            color = EBookTheme.colors.textSecondary,
        )
        Spacer(Modifier.height(10.dp))
        if (patterns.isEmpty()) {
            Text(
                "尚未添加自定义规则。示例：^\\s*第[\\d]+章\\s+.*$",
                style = EBookTheme.typography.caption,
                color = EBookTheme.colors.textTertiary,
                modifier = Modifier.padding(vertical = 8.dp),
            )
        } else {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
            ) {
                patterns.forEach { p ->
                    key(p.pattern) {
                        InputChip(
                            selected = p.enabled,
                            onClick = { onTogglePattern(p.pattern, !p.enabled) },
                            label = {
                                Text(
                                    p.pattern,
                                    fontSize = 12.sp,
                                    maxLines = 1,
                                    color = if (p.enabled) EBookTheme.colors.textPrimary else EBookTheme.colors.textTertiary,
                                )
                            },
                            trailingIcon = {
                                IconButton(
                                    onClick = { onRemovePattern(p.pattern) },
                                    modifier = Modifier.size(16.dp),
                                ) {
                                    Icon(ArcaneIcons.TrashCanister, "删除规则", Modifier.size(13.dp), tint = EBookTheme.colors.danger)
                                }
                            },
                        )
                    }
                }
            }
        }
        HorizontalDivider(color = EBookTheme.colors.divider)
        Spacer(Modifier.height(12.dp))
        Row(verticalAlignment = Alignment.Top) {
            OutlinedTextField(
                value = patternInput,
                onValueChange = { patternInput = it },
                label = { Text("正则表达式") },
                placeholder = { Text("^\\s*第[\\d]+章\\s+.*$") },
                singleLine = true,
                isError = errorMsg != null,
                supportingText = errorMsg?.let { msg -> { Text(msg, color = EBookTheme.colors.danger) } },
                modifier = Modifier.weight(1f),
            )
            Spacer(Modifier.width(8.dp))
            Button(
                enabled = patternInput.isNotBlank() && errorMsg == null,
                onClick = {
                    onAddPattern(patternInput.trim())
                    patternInput = ""
                },
                shape = RoundedCornerShape(EBookTheme.radius.pill),
                colors = ButtonDefaults.buttonColors(
                    containerColor = EBookTheme.colors.accent,
                    contentColor = EBookTheme.colors.onAccent,
                ),
                modifier = Modifier.padding(top = 8.dp),
            ) { Text("添加") }
        }
    }
}
