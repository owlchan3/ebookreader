package com.ebookreader.ui.settings

import android.widget.Toast
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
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
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.ebookreader.domain.model.Book
import com.ebookreader.domain.model.BookModality
import com.ebookreader.domain.model.LoreScopeType
import com.ebookreader.domain.model.LoreTriggerMode
import com.ebookreader.domain.model.LorebookEntry
import com.ebookreader.domain.model.PromptCategory
import com.ebookreader.domain.model.PromptPreset
import com.ebookreader.domain.model.PromptProfile
import com.ebookreader.domain.model.Tag
import com.ebookreader.domain.prompt.LorebookMatcher
import com.ebookreader.domain.prompt.PromptKeys
import com.ebookreader.domain.prompt.PromptTemplateEngine
import com.ebookreader.ui.common.AppBottomSheet
import com.ebookreader.ui.common.AppConfirmDialog
import com.ebookreader.ui.common.AppTextField
import com.ebookreader.ui.common.ArcaneIcons
import com.ebookreader.ui.common.EditorialTopBar
import com.ebookreader.ui.common.archivalPaperBackground
import com.ebookreader.ui.theme.EBookTheme

@Composable
fun PromptPresetScreen(
    onBack: () -> Unit,
    viewModel: PromptPresetViewModel = viewModel(),
) {
    val context = LocalContext.current
    val selectedTab by viewModel.selectedTab.collectAsState()
    val presets by viewModel.presets.collectAsState()
    val profiles by viewModel.profiles.collectAsState()
    val loreEntries by viewModel.lorebookEntries.collectAsState()
    val allBooks by viewModel.allBooks.collectAsState()
    val allTags by viewModel.allTags.collectAsState()
    val decomposedBookIds by viewModel.decomposedBookIds.collectAsState()
    val selectedPipelineCategory by viewModel.selectedPipelineCategory.collectAsState()
    val selectedModality by viewModel.selectedModality.collectAsState()
    val selectedLoreScope by viewModel.selectedLoreScope.collectAsState()

    var editingPreset by remember { mutableStateOf<PromptPreset?>(null) }
    var pendingDeletePreset by remember { mutableStateOf<PromptPreset?>(null) }
    var creatingPresetCategory by remember { mutableStateOf<PromptCategory?>(null) }
    var editingLore by remember { mutableStateOf<LorebookEntry?>(null) }
    var pendingDeleteLore by remember { mutableStateOf<LorebookEntry?>(null) }
    var creatingLore by remember { mutableStateOf(false) }
    var showImportLoreSheet by remember { mutableStateOf(false) }
    var showRestoreAllSheet by remember { mutableStateOf(false) }

    val activeProfile = remember(profiles) {
        profiles.firstOrNull { it.isActive } ?: profiles.firstOrNull()
    }
    val stackBlocks = remember(presets) {
        presets.filter { it.category == PromptCategory.STACK_BLOCK }
            .sortedBy { it.sortOrder }
    }

    Scaffold(
        modifier = Modifier.archivalPaperBackground(EBookTheme.colors.background),
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        containerColor = Color.Transparent,
        topBar = {
            EditorialTopBar(
                title = "Prompt 编排栈与世界书",
                showBottomRule = true,
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(ArcaneIcons.ArrowBack, "返回", Modifier.size(21.dp))
                    }
                },
                actions = {
                    IconButton(onClick = { showRestoreAllSheet = true }) {
                        Icon(ArcaneIcons.TimeRewind, "恢复全部内置默认", Modifier.size(20.dp))
                    }
                    IconButton(
                        onClick = {
                            when (selectedTab) {
                                PromptCenterTab.STACK -> creatingPresetCategory = PromptCategory.STACK_BLOCK
                                PromptCenterTab.LOREBOOK -> creatingLore = true
                                PromptCenterTab.PIPELINE -> creatingPresetCategory = selectedPipelineCategory
                            }
                        }
                    ) {
                        Icon(ArcaneIcons.CrossPlus, "新建", Modifier.size(21.dp))
                    }
                },
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
        ) {
            // 顶部 3 分段 Tab
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = EBookTheme.spacing.lg, vertical = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                PromptCenterTab.entries.forEach { tab ->
                    FilterPill(
                        label = tab.label,
                        selected = tab == selectedTab,
                        onClick = { viewModel.selectTab(tab) },
                        modifier = Modifier.weight(1f),
                        centerText = true,
                    )
                }
            }

            AnimatedContent(
                targetState = selectedTab,
                transitionSpec = {
                    val forward = targetState.ordinal >= initialState.ordinal
                    (slideInHorizontally(tween(240, easing = FastOutSlowInEasing)) { if (forward) it / 10 else -it / 10 } +
                        fadeIn(tween(200))) togetherWith
                        (slideOutHorizontally(tween(180)) { if (forward) -it / 12 else it / 12 } +
                            fadeOut(tween(150)))
                },
                modifier = Modifier.weight(1f).fillMaxWidth(),
                label = "prompt_center_tab_switch",
            ) { tab ->
            when (tab) {
                PromptCenterTab.STACK -> StackTabContent(
                    profiles = profiles,
                    activeProfile = activeProfile,
                    stackBlocks = stackBlocks,
                    isModified = { viewModel.isModified(it) },
                    onSelectProfile = { viewModel.activateProfile(it.id) },
                    onEditPreset = { editingPreset = it },
                    onToggleBlock = { blockId, enabled ->
                        viewModel.setStackBlockEnabledInActiveProfile(blockId, enabled)
                    },
                    onMoveBlock = { id, delta -> viewModel.moveStackBlockOrder(id, delta) },
                )

                PromptCenterTab.LOREBOOK -> LorebookTabContent(
                    entries = loreEntries,
                    selectedScope = selectedLoreScope,
                    allBooks = allBooks,
                    onSelectScope = { viewModel.selectLoreScope(it) },
                    onOpenImport = {
                        viewModel.refreshDecomposedBookIds()
                        showImportLoreSheet = true
                    },
                    onEditEntry = { editingLore = it },
                    onToggleTriggerMode = { viewModel.toggleLoreTriggerMode(it) },
                    onToggleEnabled = { id, enabled -> viewModel.setLoreEnabled(id, enabled) },
                )

                PromptCenterTab.PIPELINE -> PipelineTabContent(
                    presets = presets,
                    selectedCategory = selectedPipelineCategory,
                    selectedModality = selectedModality,
                    isModified = { viewModel.isModified(it) },
                    onSelectCategory = { viewModel.selectPipelineCategory(it) },
                    onSelectModality = { viewModel.selectModality(it) },
                    onEditPreset = { editingPreset = it },
                    onToggleEnabled = { preset, enabled -> viewModel.toggleEnabled(preset, enabled) },
                )
            }
            }
        }
    }

    // ── 编辑预设/积木抽屉 ──
    editingPreset?.let { target ->
        PromptPresetEditorSheet(
            initialPreset = target,
            isNew = false,
            isModified = viewModel.isModified(target),
            onDismiss = { editingPreset = null },
            onSave = { updated ->
                viewModel.savePreset(updated)
                editingPreset = null
                Toast.makeText(context, "已保存", Toast.LENGTH_SHORT).show()
            },
            onRestoreDefault = {
                viewModel.restoreDefault(target.id)
                editingPreset = null
                Toast.makeText(context, "已恢复默认内容", Toast.LENGTH_SHORT).show()
            },
            onDelete = {
                pendingDeletePreset = target
            },
        )
    }

    // ── 新建自定义积木 / 管道预设抽屉 ──
    creatingPresetCategory?.let { cat ->
        val draft = remember(cat, selectedModality) {
            PromptPreset(
                id = "",
                category = cat,
                modality = selectedModality ?: BookModality.ALL,
                name = "",
                description = "",
                systemPrompt = "",
                userPrompt = "",
                isBuiltIn = false,
                isEnabled = true,
            )
        }
        PromptPresetEditorSheet(
            initialPreset = draft,
            isNew = true,
            isModified = false,
            onDismiss = { creatingPresetCategory = null },
            onSave = { created ->
                viewModel.createCustomPreset(
                    category = created.category,
                    modality = created.modality,
                    name = created.name,
                    description = created.description,
                    systemPrompt = created.systemPrompt,
                    userPrompt = created.userPrompt,
                )
                creatingPresetCategory = null
                Toast.makeText(context, "已新建", Toast.LENGTH_SHORT).show()
            },
            onRestoreDefault = {},
            onDelete = {},
        )
    }

    // ── 编辑 / 新建世界书词条 ──
    editingLore?.let { entry ->
        LorebookEditorSheet(
            initial = entry,
            isNew = false,
            allBooks = allBooks,
            allTags = allTags,
            onDismiss = { editingLore = null },
            onSave = { updated ->
                viewModel.saveLoreEntry(updated)
                editingLore = null
                Toast.makeText(context, "世界书词条已保存", Toast.LENGTH_SHORT).show()
            },
            onDelete = {
                pendingDeleteLore = entry
            },
        )
    }

    if (creatingLore) {
        val defaultScope = selectedLoreScope ?: LoreScopeType.BOOK
        val defaultScopeId = if (defaultScope == LoreScopeType.BOOK) {
            allBooks.firstOrNull()?.id?.toString().orEmpty()
        } else ""
        LorebookEditorSheet(
            initial = LorebookEntry(
                scopeType = defaultScope,
                scopeId = defaultScopeId,
                title = "",
                keys = emptyList(),
                content = "",
                triggerMode = LoreTriggerMode.KEYWORD,
                priority = 50,
            ),
            isNew = true,
            allBooks = allBooks,
            allTags = allTags,
            onDismiss = { creatingLore = false },
            onSave = { created ->
                viewModel.saveLoreEntry(created)
                creatingLore = false
                Toast.makeText(context, "已添加世界书词条", Toast.LENGTH_SHORT).show()
            },
            onDelete = {},
        )
    }

    if (showImportLoreSheet) {
        val decomposedBooks = remember(allBooks, decomposedBookIds) {
            allBooks.filter { it.id in decomposedBookIds }
        }
        AppBottomSheet(
            title = "从拆书结果导入世界书",
            onDismissRequest = { showImportLoreSheet = false },
        ) {
            if (decomposedBooks.isEmpty()) {
                Text(
                    text = "暂无已完成 AI 拆书的书籍。先对任意书籍完成拆书后，可一键导入世界观（蓝灯）与人物小传（绿灯）。",
                    style = EBookTheme.typography.bodySecondary,
                    color = EBookTheme.colors.textSecondary,
                )
            } else {
                Text(
                    text = "将提取「世界观（蓝灯常驻）」与「人物小传（绿灯触发）」，自动跳过同名已有词条。",
                    style = EBookTheme.typography.bodySecondary.copy(fontSize = 12.sp),
                    color = EBookTheme.colors.textSecondary,
                )
                Spacer(Modifier.height(10.dp))
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 320.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    decomposedBooks.forEach { book ->
                        SettingsGroupCard(
                            modifier = Modifier.clickable {
                                viewModel.importLoreFromDecomposition(book.id) { count ->
                                    showImportLoreSheet = false
                                    Toast.makeText(
                                        context,
                                        if (count > 0) "已导入 $count 条世界书词条" else "没有可新增的词条",
                                        Toast.LENGTH_SHORT,
                                    ).show()
                                }
                            }
                        ) {
                            Column(Modifier.padding(horizontal = 14.dp, vertical = 12.dp)) {
                                Text(
                                    text = book.title,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = EBookTheme.colors.textPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                if (book.author.isNotBlank()) {
                                    Text(
                                        text = book.author,
                                        fontSize = 12.sp,
                                        color = EBookTheme.colors.textTertiary,
                                    )
                                }
                            }
                        }
                    }
                }
            }
            Spacer(Modifier.height(12.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = { showImportLoreSheet = false }) { Text("关闭") }
            }
        }
    }

    pendingDeletePreset?.let { target ->
        AppConfirmDialog(
            title = "删除自定义项",
            message = "确定要删除自定义 Prompt「${target.name}」吗？此操作无法撤销。",
            confirmText = "删除",
            isDanger = true,
            onConfirm = {
                viewModel.deleteCustomPreset(target.id)
                pendingDeletePreset = null
                editingPreset = null
                Toast.makeText(context, "已删除自定义项", Toast.LENGTH_SHORT).show()
            },
            onDismiss = { pendingDeletePreset = null },
        )
    }

    pendingDeleteLore?.let { target ->
        AppConfirmDialog(
            title = "删除世界书词条",
            message = "确定要删除词条「${target.title}」吗？此操作无法撤销。",
            confirmText = "删除",
            isDanger = true,
            onConfirm = {
                viewModel.deleteLoreEntry(target.id)
                pendingDeleteLore = null
                editingLore = null
                Toast.makeText(context, "已删除词条", Toast.LENGTH_SHORT).show()
            },
            onDismiss = { pendingDeleteLore = null },
        )
    }

    if (showRestoreAllSheet) {
        AppBottomSheet(
            title = "恢复全部内置默认",
            onDismissRequest = { showRestoreAllSheet = false },
        ) {
            Text(
                text = "将恢复所有内置积木、方案包与管道模板为默认内容；你新建的自定义条目与世界书词条均会完整保留。",
                style = EBookTheme.typography.bodySecondary,
                color = EBookTheme.colors.textSecondary,
            )
            Spacer(Modifier.height(16.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = { showRestoreAllSheet = false }) { Text("取消") }
                Spacer(Modifier.width(8.dp))
                Button(
                    onClick = {
                        viewModel.restoreAllDefaults()
                        showRestoreAllSheet = false
                        Toast.makeText(context, "已恢复内置默认", Toast.LENGTH_SHORT).show()
                    },
                    shape = RoundedCornerShape(EBookTheme.radius.pill),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = EBookTheme.colors.accent,
                        contentColor = EBookTheme.colors.onAccent,
                    ),
                ) { Text("确认恢复") }
            }
        }
    }
}

@Composable
private fun StackTabContent(
    profiles: List<PromptProfile>,
    activeProfile: PromptProfile?,
    stackBlocks: List<PromptPreset>,
    isModified: (PromptPreset) -> Boolean,
    onSelectProfile: (PromptProfile) -> Unit,
    onEditPreset: (PromptPreset) -> Unit,
    onToggleBlock: (String, Boolean) -> Unit,
    onMoveBlock: (String, Int) -> Unit,
) {
    val enabledInProfile = activeProfile?.enabledBlockIds?.toSet().orEmpty()
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = EBookTheme.spacing.lg,
            end = EBookTheme.spacing.lg,
            top = 4.dp,
            bottom = EBookTheme.spacing.xl,
        ),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        // 方案包切换条
        item(key = "profiles_header") {
            SettingsGroupHeader(title = "方案包（一键切换）", indexCode = "01")
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                profiles.forEach { profile ->
                    FilterPill(
                        label = profile.name,
                        selected = profile.id == activeProfile?.id,
                        onClick = { onSelectProfile(profile) },
                    )
                }
            }
            activeProfile?.description?.takeIf { it.isNotBlank() }?.let { desc ->
                Spacer(Modifier.height(6.dp))
                Text(
                    text = desc,
                    style = EBookTheme.typography.bodySecondary.copy(fontSize = 12.sp),
                    color = EBookTheme.colors.textSecondary,
                )
            }
            Spacer(Modifier.height(6.dp))
        }

        item(key = "blocks_header") {
            SettingsGroupHeader(title = "当前方案积木栈（静动分离 · 缓存对齐）", indexCode = "02")
        }

        itemsIndexed(stackBlocks, key = { _, item -> item.id }) { index, block ->
            val checked = block.id in enabledInProfile
            val haptic = LocalHapticFeedback.current
            SettingsGroupCard(modifier = Modifier.clickable { onEditPreset(block) }) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 6.dp, end = 12.dp, top = 8.dp, bottom = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Box(
                            modifier = Modifier
                                .size(36.dp)
                                .clickable(enabled = index > 0) {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    onMoveBlock(block.id, -1)
                                },
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = "▲",
                                fontSize = 12.sp,
                                color = if (index > 0) EBookTheme.colors.accent else EBookTheme.colors.divider,
                            )
                        }
                        Box(
                            modifier = Modifier
                                .size(36.dp)
                                .clickable(enabled = index < stackBlocks.lastIndex) {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    onMoveBlock(block.id, 1)
                                },
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = "▼",
                                fontSize = 12.sp,
                                color = if (index < stackBlocks.lastIndex) EBookTheme.colors.accent else EBookTheme.colors.divider,
                            )
                        }
                    }
                    Spacer(Modifier.width(6.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Text(
                                text = block.name,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Medium,
                                color = EBookTheme.colors.textPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false),
                            )
                            if (isModified(block)) {
                                SmallBadge(text = "已修改", highlight = true)
                            }
                            if (!block.isBuiltIn) {
                                SmallBadge(text = "自定义", highlight = true)
                            }
                        }
                        Spacer(Modifier.height(3.dp))
                        Text(
                            text = "${block.modality.label} · ${block.description}",
                            style = EBookTheme.typography.bodySecondary.copy(fontSize = 12.sp),
                            color = EBookTheme.colors.textSecondary,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Spacer(Modifier.width(6.dp))
                    Switch(
                        checked = checked,
                        onCheckedChange = { onToggleBlock(block.id, it) },
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = EBookTheme.colors.onAccent,
                            checkedTrackColor = EBookTheme.colors.accent,
                            uncheckedTrackColor = EBookTheme.colors.divider,
                        ),
                    )
                }
            }
        }
    }
}

@Composable
private fun LorebookTabContent(
    entries: List<LorebookEntry>,
    selectedScope: LoreScopeType?,
    allBooks: List<Book>,
    onSelectScope: (LoreScopeType?) -> Unit,
    onOpenImport: () -> Unit,
    onEditEntry: (LorebookEntry) -> Unit,
    onToggleTriggerMode: (LorebookEntry) -> Unit,
    onToggleEnabled: (Long, Boolean) -> Unit,
) {
    val bookTitles = remember(allBooks) { allBooks.associate { it.id.toString() to it.title } }
    val filtered = remember(entries, selectedScope) {
        if (selectedScope == null) entries else entries.filter { it.scopeType == selectedScope }
    }

    Column(Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = EBookTheme.spacing.lg)
                .padding(bottom = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            FilterPill(
                label = "全部",
                selected = selectedScope == null,
                onClick = { onSelectScope(null) },
                compact = true,
            )
            LoreScopeType.entries.forEach { scope ->
                FilterPill(
                    label = scope.label,
                    selected = selectedScope == scope,
                    onClick = { onSelectScope(scope) },
                    compact = true,
                )
            }
            Spacer(Modifier.width(4.dp))
            OutlinedButton(
                onClick = onOpenImport,
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                shape = RoundedCornerShape(EBookTheme.radius.pill),
                modifier = Modifier.height(30.dp),
            ) {
                Text("从拆书导入", fontSize = 11.sp)
            }
        }

        if (filtered.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(EBookTheme.spacing.xl),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = "暂无世界书词条。\n蓝灯（常驻）固定进缓存前缀；绿灯（触发）命中关键词才在底部注入，省钱不破缓存。",
                    style = EBookTheme.typography.bodySecondary,
                    color = EBookTheme.colors.textTertiary,
                )
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(
                    start = EBookTheme.spacing.lg,
                    end = EBookTheme.spacing.lg,
                    top = 4.dp,
                    bottom = EBookTheme.spacing.xl,
                ),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                items(filtered, key = { it.id }) { entry ->
                    val scopeLabel = when (entry.scopeType) {
                        LoreScopeType.GLOBAL -> "全局"
                        LoreScopeType.TAG_SERIES -> "标签/系列:${entry.scopeId}"
                        LoreScopeType.BOOK -> bookTitles[entry.scopeId]?.let { "《$it》" } ?: "单书#${entry.scopeId}"
                    }
                    val isConstant = entry.triggerMode == LoreTriggerMode.CONSTANT
                    val lampColor = if (isConstant) Color(0xFF4C7A9E) else Color(0xFF4F8A5B)
                    SettingsGroupCard(modifier = Modifier.clickable { onEditEntry(entry) }) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    // 可点击快速切换蓝灯/绿灯
                                    Surface(
                                        modifier = Modifier.clickable { onToggleTriggerMode(entry) },
                                        shape = RoundedCornerShape(EBookTheme.radius.pill),
                                        color = lampColor.copy(alpha = 0.14f),
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                                        ) {
                                            Box(
                                                modifier = Modifier
                                                    .size(6.dp)
                                                    .background(lampColor, CircleShape)
                                            )
                                            Text(
                                                text = if (isConstant) "蓝灯" else "绿灯",
                                                fontSize = 10.sp,
                                                fontWeight = FontWeight.SemiBold,
                                                color = lampColor,
                                            )
                                        }
                                    }
                                    Text(
                                        text = entry.title,
                                        fontSize = 14.sp,
                                        fontWeight = FontWeight.Medium,
                                        color = EBookTheme.colors.textPrimary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f, fill = false),
                                    )
                                    Text(
                                        text = "P${entry.priority}",
                                        fontSize = 10.sp,
                                        color = EBookTheme.colors.textTertiary,
                                    )
                                }
                                Spacer(Modifier.height(4.dp))
                                Text(
                                    text = buildString {
                                        append(scopeLabel)
                                        if (entry.keys.isNotEmpty()) {
                                            append(" · 词: ")
                                            append(entry.keys.take(4).joinToString("/"))
                                        }
                                    },
                                    fontSize = 11.sp,
                                    color = EBookTheme.colors.accent.copy(alpha = 0.85f),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = entry.content,
                                    style = EBookTheme.typography.bodySecondary.copy(fontSize = 12.sp),
                                    color = EBookTheme.colors.textSecondary,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            Spacer(Modifier.width(8.dp))
                            Switch(
                                checked = entry.isEnabled,
                                onCheckedChange = { onToggleEnabled(entry.id, it) },
                                colors = SwitchDefaults.colors(
                                    checkedThumbColor = EBookTheme.colors.onAccent,
                                    checkedTrackColor = EBookTheme.colors.accent,
                                    uncheckedTrackColor = EBookTheme.colors.divider,
                                ),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PipelineTabContent(
    presets: List<PromptPreset>,
    selectedCategory: PromptCategory,
    selectedModality: BookModality?,
    isModified: (PromptPreset) -> Boolean,
    onSelectCategory: (PromptCategory) -> Unit,
    onSelectModality: (BookModality?) -> Unit,
    onEditPreset: (PromptPreset) -> Unit,
    onToggleEnabled: (PromptPreset, Boolean) -> Unit,
) {
    val pipelineCategories = remember {
        PromptCategory.entries.filter { it != PromptCategory.STACK_BLOCK }
    }
    val filteredPresets = remember(presets, selectedCategory, selectedModality) {
        presets.filter { preset ->
            preset.category == selectedCategory &&
                (selectedCategory != PromptCategory.DECOMPOSE_TEMPLATE ||
                    selectedModality == null ||
                    preset.modality == selectedModality)
        }
    }

    Column(Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = EBookTheme.spacing.lg)
                .padding(bottom = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            pipelineCategories.forEach { cat ->
                FilterPill(
                    label = cat.label,
                    selected = cat == selectedCategory,
                    onClick = { onSelectCategory(cat) },
                    compact = true,
                )
            }
        }

        if (selectedCategory == PromptCategory.DECOMPOSE_TEMPLATE) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = EBookTheme.spacing.lg)
                    .padding(bottom = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                FilterPill(
                    label = "全部模态",
                    selected = selectedModality == null,
                    onClick = { onSelectModality(null) },
                    compact = true,
                )
                BookModality.entries.forEach { mod ->
                    FilterPill(
                        label = mod.label,
                        selected = selectedModality == mod,
                        onClick = { onSelectModality(mod) },
                        compact = true,
                    )
                }
            }
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = EBookTheme.spacing.lg,
                end = EBookTheme.spacing.lg,
                top = 4.dp,
                bottom = EBookTheme.spacing.xl,
            ),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            items(filteredPresets, key = { it.id }) { preset ->
                PromptPresetCard(
                    preset = preset,
                    isModified = isModified(preset),
                    onClick = { onEditPreset(preset) },
                    onToggleEnabled = { onToggleEnabled(preset, it) },
                )
            }
        }
    }
}

@Composable
private fun FilterPill(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    compact: Boolean = false,
    centerText: Boolean = false,
) {
    Surface(
        modifier = modifier.clickable(onClick = onClick),
        shape = RoundedCornerShape(EBookTheme.radius.pill),
        color = if (selected) EBookTheme.colors.accent else EBookTheme.colors.surfacePrimary,
        border = BorderStroke(
            width = 0.6.dp,
            color = if (selected) EBookTheme.colors.accent else EBookTheme.colors.divider,
        ),
    ) {
        Box(
            contentAlignment = if (centerText) Alignment.Center else Alignment.CenterStart,
            modifier = Modifier.padding(
                horizontal = if (compact) 10.dp else 12.dp,
                vertical = if (compact) 5.dp else 7.dp,
            ),
        ) {
            Text(
                text = label,
                fontSize = if (compact) 11.sp else 12.sp,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                color = if (selected) EBookTheme.colors.onAccent else EBookTheme.colors.textSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun PromptPresetCard(
    preset: PromptPreset,
    isModified: Boolean,
    onClick: () -> Unit,
    onToggleEnabled: (Boolean) -> Unit,
) {
    SettingsGroupCard(modifier = Modifier.clickable(onClick = onClick)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = preset.name,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium,
                        color = EBookTheme.colors.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    SmallBadge(
                        text = if (preset.isBuiltIn) "内置" else "自定义",
                        highlight = !preset.isBuiltIn,
                    )
                    if (isModified) {
                        SmallBadge(text = "已修改", highlight = true)
                    }
                }
                Spacer(Modifier.height(4.dp))
                Text(
                    text = "${preset.modality.label} · ${preset.description}",
                    style = EBookTheme.typography.bodySecondary.copy(fontSize = 12.sp),
                    color = EBookTheme.colors.textSecondary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(Modifier.width(8.dp))
            Switch(
                checked = preset.isEnabled,
                onCheckedChange = onToggleEnabled,
                colors = SwitchDefaults.colors(
                    checkedThumbColor = EBookTheme.colors.onAccent,
                    checkedTrackColor = EBookTheme.colors.accent,
                    uncheckedTrackColor = EBookTheme.colors.divider,
                ),
            )
        }
    }
}

@Composable
private fun SmallBadge(text: String, highlight: Boolean) {
    val bg = if (highlight) {
        EBookTheme.colors.accent.copy(alpha = 0.14f)
    } else {
        EBookTheme.colors.divider.copy(alpha = 0.5f)
    }
    val fg = if (highlight) EBookTheme.colors.accent else EBookTheme.colors.textSecondary
    Box(
        modifier = Modifier
            .background(bg, RoundedCornerShape(4.dp))
            .padding(horizontal = 5.dp, vertical = 1.dp),
    ) {
        Text(
            text = text,
            fontSize = 10.sp,
            fontWeight = FontWeight.Medium,
            color = fg,
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PromptPresetEditorSheet(
    initialPreset: PromptPreset,
    isNew: Boolean,
    isModified: Boolean,
    onDismiss: () -> Unit,
    onSave: (PromptPreset) -> Unit,
    onRestoreDefault: () -> Unit,
    onDelete: () -> Unit,
) {
    var category by remember(initialPreset) { mutableStateOf(initialPreset.category) }
    var modality by remember(initialPreset) { mutableStateOf(initialPreset.modality) }
    var name by remember(initialPreset) { mutableStateOf(initialPreset.name) }
    var description by remember(initialPreset) { mutableStateOf(initialPreset.description) }
    var systemPrompt by remember(initialPreset) { mutableStateOf(initialPreset.systemPrompt) }
    var userPrompt by remember(initialPreset) { mutableStateOf(initialPreset.userPrompt) }
    var focusedTarget by remember { mutableStateOf(if (initialPreset.category == PromptCategory.STACK_BLOCK) "system" else "user") }

    AppBottomSheet(
        title = if (isNew) "新建自定义项" else "编辑 Prompt",
        archiveCode = if (initialPreset.isBuiltIn) "BUILT-IN" else "CUSTOM",
        onDismissRequest = onDismiss,
        lockGestures = true,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 460.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (isNew) {
                Text("所属分组", fontSize = 12.sp, color = EBookTheme.colors.textSecondary)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    PromptCategory.entries.forEach { cat ->
                        FilterPill(
                            label = cat.label,
                            selected = category == cat,
                            onClick = { category = cat },
                            compact = true,
                        )
                    }
                }
            }

            Text("适用书籍模态", fontSize = 12.sp, color = EBookTheme.colors.textSecondary)
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                BookModality.entries.forEach { mod ->
                    FilterPill(
                        label = mod.label,
                        selected = modality == mod,
                        onClick = { modality = mod },
                        compact = true,
                    )
                }
            }
            AppTextField(
                value = name,
                onValueChange = { name = it },
                label = { Text("名称") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            AppTextField(
                value = description,
                onValueChange = { description = it },
                label = { Text("用途说明") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )

            AppTextField(
                value = systemPrompt,
                onValueChange = { systemPrompt = it },
                label = { Text("System Prompt（规则与方法）") },
                minLines = if (category == PromptCategory.STACK_BLOCK) 5 else 3,
                maxLines = 10,
                modifier = Modifier
                    .fillMaxWidth()
                    .onFocusChanged { if (it.isFocused) focusedTarget = "system" },
            )

            if (category != PromptCategory.STACK_BLOCK) {
                AppTextField(
                    value = userPrompt,
                    onValueChange = { userPrompt = it },
                    label = { Text("User Prompt（指令模板，可留空）") },
                    minLines = 3,
                    maxLines = 8,
                    modifier = Modifier
                        .fillMaxWidth()
                        .onFocusChanged { if (it.isFocused) focusedTarget = "user" },
                )
            }

            Text(
                text = "点击插入变量占位符（当前目标：${if (focusedTarget == "system") "System" else "User"}）",
                fontSize = 11.sp,
                color = EBookTheme.colors.textTertiary,
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                PromptTemplateEngine.STANDARD_VARIABLES.forEach { variable ->
                    val token = "{{$variable}}"
                    Surface(
                        modifier = Modifier.clickable {
                            if (focusedTarget == "system" || category == PromptCategory.STACK_BLOCK) {
                                systemPrompt += token
                            } else {
                                userPrompt += token
                            }
                        },
                        shape = RoundedCornerShape(6.dp),
                        color = EBookTheme.colors.surfacePrimary,
                        border = BorderStroke(0.6.dp, EBookTheme.colors.divider),
                    ) {
                        Text(
                            text = token,
                            fontSize = 11.sp,
                            color = EBookTheme.colors.accent,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                        )
                    }
                }
            }
        }

        Spacer(Modifier.height(14.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            if (!isNew && initialPreset.isBuiltIn) {
                OutlinedButton(
                    onClick = onRestoreDefault,
                    enabled = isModified,
                    shape = RoundedCornerShape(EBookTheme.radius.pill),
                ) { Text("恢复默认", fontSize = 12.sp) }
            } else if (!isNew && !initialPreset.isBuiltIn) {
                TextButton(onClick = onDelete) {
                    Text("删除", color = EBookTheme.colors.danger)
                }
            } else {
                Spacer(Modifier.width(1.dp))
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = onDismiss) { Text("取消") }
                Spacer(Modifier.width(8.dp))
                Button(
                    onClick = {
                        onSave(
                            initialPreset.copy(
                                category = category,
                                modality = modality,
                                name = name,
                                description = description,
                                systemPrompt = systemPrompt,
                                userPrompt = userPrompt,
                            )
                        )
                    },
                    enabled = name.isNotBlank(),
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

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LorebookEditorSheet(
    initial: LorebookEntry,
    isNew: Boolean,
    allBooks: List<Book>,
    allTags: List<Tag>,
    onDismiss: () -> Unit,
    onSave: (LorebookEntry) -> Unit,
    onDelete: () -> Unit,
) {
    var scopeType by remember(initial) { mutableStateOf(initial.scopeType) }
    var scopeId by remember(initial) { mutableStateOf(initial.scopeId) }
    var triggerMode by remember(initial) { mutableStateOf(initial.triggerMode) }
    var title by remember(initial) { mutableStateOf(initial.title) }
    var keysInput by remember(initial) { mutableStateOf(LorebookMatcher.formatKeys(initial.keys)) }
    var content by remember(initial) { mutableStateOf(initial.content) }
    var priorityInput by remember(initial) { mutableStateOf(initial.priority.toString()) }

    AppBottomSheet(
        title = if (isNew) "新建世界书词条" else "编辑世界书词条",
        onDismissRequest = onDismiss,
        lockGestures = true,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 460.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text("作用域（三级挂载）", fontSize = 12.sp, color = EBookTheme.colors.textSecondary)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                LoreScopeType.entries.forEach { st ->
                    FilterPill(
                        label = st.label,
                        selected = scopeType == st,
                        onClick = {
                            scopeType = st
                            if (st == LoreScopeType.GLOBAL) scopeId = ""
                        },
                        compact = true,
                    )
                }
            }

            if (scopeType == LoreScopeType.TAG_SERIES) {
                AppTextField(
                    value = scopeId,
                    onValueChange = { scopeId = it },
                    label = { Text("标签 / 系列名（命中该标签的书自动共享）") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                if (allTags.isNotEmpty()) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        allTags.take(12).forEach { tag ->
                            FilterPill(
                                label = tag.name,
                                selected = scopeId == tag.name,
                                onClick = { scopeId = tag.name },
                                compact = true,
                            )
                        }
                    }
                }
            } else if (scopeType == LoreScopeType.BOOK && allBooks.isNotEmpty()) {
                Text("绑定书籍", fontSize = 12.sp, color = EBookTheme.colors.textSecondary)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    allBooks.take(15).forEach { book ->
                        val idStr = book.id.toString()
                        FilterPill(
                            label = book.title.take(10),
                            selected = scopeId == idStr,
                            onClick = { scopeId = idStr },
                            compact = true,
                        )
                    }
                }
            }

            Text("激活方式（缓存友好）", fontSize = 12.sp, color = EBookTheme.colors.textSecondary)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                LoreTriggerMode.entries.forEach { mode ->
                    FilterPill(
                        label = mode.label,
                        selected = triggerMode == mode,
                        onClick = { triggerMode = mode },
                        compact = true,
                    )
                }
            }

            AppTextField(
                value = title,
                onValueChange = { title = it },
                label = { Text("词条标题（如：韩立 / 郡县制）") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            AppTextField(
                value = keysInput,
                onValueChange = { keysInput = it },
                label = { Text("触发词 / 别名（逗号或顿号分隔）") },
                placeholder = { Text("如：韩立，韩老魔，厉飞雨") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            AppTextField(
                value = content,
                onValueChange = { content = it },
                label = { Text("设定内容（建议精炼 1–3 句以节省 Token）") },
                minLines = 3,
                maxLines = 8,
                modifier = Modifier.fillMaxWidth(),
            )
            AppTextField(
                value = priorityInput,
                onValueChange = { if (it.length <= 3) priorityInput = it.filter(Char::isDigit) },
                label = { Text("优先级（0–100，预算不足时优先保留高优先级）") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
        }

        Spacer(Modifier.height(14.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            if (!isNew) {
                TextButton(onClick = onDelete) {
                    Text("删除", color = EBookTheme.colors.danger)
                }
            } else {
                Spacer(Modifier.width(1.dp))
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = onDismiss) { Text("取消") }
                Spacer(Modifier.width(8.dp))
                Button(
                    onClick = {
                        val priority = priorityInput.toIntOrNull()?.coerceIn(0, 100) ?: 50
                        onSave(
                            initial.copy(
                                scopeType = scopeType,
                                scopeId = if (scopeType == LoreScopeType.GLOBAL) "" else scopeId,
                                triggerMode = triggerMode,
                                title = title,
                                keys = LorebookMatcher.parseKeys(keysInput),
                                content = content,
                                priority = priority,
                            )
                        )
                    },
                    enabled = title.isNotBlank() && content.isNotBlank(),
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
