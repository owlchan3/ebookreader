package com.ebookreader.ui.theme

import android.content.res.Configuration
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.ebookreader.domain.model.Book
import com.ebookreader.domain.model.ChatMessage
import com.ebookreader.domain.model.PIN_TAG_NAME
import com.ebookreader.domain.model.READ_TAG_NAME
import com.ebookreader.domain.model.TagToken
import com.ebookreader.domain.model.TokenType
import com.ebookreader.ui.bookshelf.BookCard
import com.ebookreader.ui.bookshelf.TagTokenChip
import com.ebookreader.ui.bookshelf.TokenEditor
import com.ebookreader.ui.chat.MessageBubble
import com.ebookreader.ui.common.ArcaneDivider
import com.ebookreader.ui.common.ArcaneIcons
import com.ebookreader.ui.common.BookCover
import com.ebookreader.ui.common.EditorialBottomBar
import com.ebookreader.ui.common.EditorialTopBar
import com.ebookreader.ui.detail.BookDescriptionSection
import com.ebookreader.ui.detail.BookDetailHeaderSection
import com.ebookreader.ui.detail.DetailSegmentedPill
import com.ebookreader.ui.navigation.bottomNavItems
import com.ebookreader.ui.navigation.recommendNavItem
import com.ebookreader.ui.reader.SelectionFloatingMenu
import com.ebookreader.ui.settings.SettingsGroupCard
import com.ebookreader.ui.settings.SettingsGroupHeader
import com.ebookreader.ui.settings.SettingsHairlineDivider
import com.ebookreader.ui.settings.SettingsNavigationRow
import com.ebookreader.ui.settings.SettingsSwitchRow
import com.ebookreader.ui.stats.StatCard

/**
 * 浅色 / 深色双模式并排预览注解。
 * 修改 [DesignTokens.kt] 后，可在 Android Studio 或 Android Compose Preview 面板直接对比双主题效果。
 */
@Preview(
    name = "浅色模式 (Light)",
    showBackground = true,
    backgroundColor = 0xFFFFF8F0,
    widthDp = 380,
)
@Preview(
    name = "深色模式 (Dark)",
    showBackground = true,
    backgroundColor = 0xFF1A1A1A,
    uiMode = Configuration.UI_MODE_NIGHT_YES,
    widthDp = 380,
)
annotation class LightDarkPreview

@Composable
private fun PreviewCanvas(content: @Composable () -> Unit) {
    EBookReaderTheme {
        Surface(
            modifier = Modifier.fillMaxWidth(),
            color = EBookTheme.colors.background,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(EBookTheme.spacing.lg),
            ) {
                content()
            }
        }
    }
}

/** 0. 1999 馆藏杂志风刊头、复古底栏、菱形分割线与 ArcaneIcons 细线几何图标集预览 */
@LightDarkPreview
@Composable
fun ArcaneEditorialShellPreview() {
    EBookReaderTheme {
        Surface(modifier = Modifier.fillMaxWidth(), color = EBookTheme.colors.background) {
            Column(Modifier.fillMaxWidth()) {
                EditorialTopBar(
                    title = "我的书架",
                    archiveCode = "ARCHIVE",
                    showBottomRule = true,
                    actions = {
                        IconButton(onClick = {}) { Icon(ArcaneIcons.SearchLens, null, Modifier.size(20.dp)) }
                        IconButton(onClick = {}) { Icon(ArcaneIcons.EditorialSort, null, Modifier.size(20.dp)) }
                        IconButton(onClick = {}) { Icon(ArcaneIcons.CrossPlus, null, Modifier.size(20.dp)) }
                    },
                )
                Column(Modifier.padding(EBookTheme.spacing.lg), verticalArrangement = Arrangement.spacedBy(EBookTheme.spacing.md)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        listOf(
                            ArcaneIcons.OpenTome to "开卷",
                            ArcaneIcons.QuillNib to "执笔",
                            ArcaneIcons.ArcaneStar to "星轨",
                            ArcaneIcons.ArchivalTag to "藏签",
                            ArcaneIcons.Hourglass to "沙漏",
                            ArcaneIcons.ArchiveCoffer to "典匣",
                        ).forEach { (icon, label) ->
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Icon(icon, null, Modifier.size(22.dp), tint = EBookTheme.colors.accent)
                                Spacer(Modifier.height(4.dp))
                                Text(label, style = EBookTheme.typography.caption, color = EBookTheme.colors.textSecondary)
                            }
                        }
                    }
                    ArcaneDivider()
                }
                EditorialBottomBar(
                    items = listOf(recommendNavItem) + bottomNavItems,
                    currentRoute = "bookshelf",
                    onSelect = {},
                )
            }
        }
    }
}

/** 1. 设计令牌调色盘、三级文字层次与字阶总览画板 */
@OptIn(ExperimentalLayoutApi::class)
@LightDarkPreview
@Composable
fun DesignTokensPalettePreview() {
    PreviewCanvas {
        Text("DesignTokens 调色盘总览", style = EBookTheme.typography.bookDisplayTitle)
        Spacer(Modifier.height(EBookTheme.spacing.xs))
        Text("修改 DesignTokens.kt 即可实时刷新全局视觉参数", style = EBookTheme.typography.bodySecondary, color = EBookTheme.colors.textSecondary)
        Spacer(Modifier.height(EBookTheme.spacing.md))

        // 色彩色卡
        Row(horizontalArrangement = Arrangement.spacedBy(EBookTheme.spacing.sm)) {
            ColorSwatch("主色", EBookTheme.colors.accent, Modifier.weight(1f))
            ColorSwatch("强调底", EBookTheme.colors.accentContainer, Modifier.weight(1f))
            ColorSwatch("卡片底", EBookTheme.colors.surfacePrimary, Modifier.weight(1f))
            ColorSwatch("浮层底", EBookTheme.colors.surfaceElevated, Modifier.weight(1f))
            ColorSwatch("成功", EBookTheme.colors.success, Modifier.weight(1f))
            ColorSwatch("警示", EBookTheme.colors.danger, Modifier.weight(1f))
        }

        Spacer(Modifier.height(EBookTheme.spacing.md))
        Card(
            colors = CardDefaults.cardColors(containerColor = EBookTheme.colors.surfacePrimary),
            shape = RoundedCornerShape(EBookTheme.radius.card),
        ) {
            Column(Modifier.padding(EBookTheme.spacing.md), verticalArrangement = Arrangement.spacedBy(EBookTheme.spacing.xs)) {
                Text("书卷展示标题（衬线体 Serif）", style = EBookTheme.typography.sectionTitle, color = EBookTheme.colors.textPrimary)
                Text("主文本 90%：适合长篇阅读界面的一级正文与标题", style = EBookTheme.typography.bodyPrimary, color = EBookTheme.colors.textPrimary)
                Text("次要文本 60%：作者姓名、功能副标题与说明文字", style = EBookTheme.typography.bodySecondary, color = EBookTheme.colors.textSecondary)
                Text("弱辅助文本 38%：占位提示、时间戳与空状态引导", style = EBookTheme.typography.caption, color = EBookTheme.colors.textTertiary)
                HorizontalDivider(Modifier.padding(vertical = EBookTheme.spacing.xs), color = EBookTheme.colors.divider)
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(EBookTheme.spacing.md)) {
                    Text("等宽统计数字 (tnum):", style = EBookTheme.typography.caption, color = EBookTheme.colors.textSecondary)
                    Text("128.5 小时 · 94%", style = EBookTheme.typography.numericCaption, color = EBookTheme.colors.accent)
                }
            }
        }

        Spacer(Modifier.height(EBookTheme.spacing.md))
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(EBookTheme.spacing.xs),
            verticalArrangement = Arrangement.spacedBy(EBookTheme.spacing.xs),
        ) {
            TagTokenChip(TagToken(TokenType.LPAREN, "(", depth = 0))
            TagTokenChip(TagToken(TokenType.TAG, "古典文学"))
            TagTokenChip(TagToken(TokenType.AND, "AND"))
            TagTokenChip(TagToken(TokenType.OR, "OR"))
            TagTokenChip(TagToken(TokenType.NO, "NO"))
            TagTokenChip(TagToken(TokenType.RPAREN, ")", depth = 0))
        }
    }
}

@Composable
private fun ColorSwatch(label: String, color: Color, modifier: Modifier = Modifier) {
    Column(modifier = modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            Modifier
                .fillMaxWidth()
                .height(32.dp)
                .clip(RoundedCornerShape(EBookTheme.radius.small))
                .background(color)
                .border(1.dp, EBookTheme.colors.divider, RoundedCornerShape(EBookTheme.radius.small))
        )
        Spacer(Modifier.height(2.dp))
        Text(label, style = EBookTheme.typography.caption, color = EBookTheme.colors.textSecondary, maxLines = 1)
    }
}

/** 2. 无封面书籍「素雅纸感装帧书封」6 色莫兰迪/宣纸画廊预览 */
@LightDarkPreview
@Composable
fun PaperBookCoversGalleryPreview() {
    val showcase = listOf(
        Triple("红楼梦", "曹雪芹", 0.42f),
        Triple("瓦尔登湖", "亨利·戴维·梭罗", 0.78f),
        Triple("人类群星闪耀时", "斯蒂芬·茨威格", 0f),
        Triple("宋词三百首笺注", "唐圭璋 笺注", 1.0f),
        Triple("银河帝国：基地三部曲", "艾萨克·阿西莫夫", 0.18f),
        Triple("陶庵梦忆", "张岱", 0f),
    )
    PreviewCanvas {
        Text("素雅纸感书封（自动哈希配色）", style = EBookTheme.typography.sectionTitle)
        Spacer(Modifier.height(EBookTheme.spacing.xs))
        Text("书脊微高光 + 古籍细内框线 + 底边 2.5dp 极细阅读进度条", style = EBookTheme.typography.caption, color = EBookTheme.colors.textSecondary)
        Spacer(Modifier.height(EBookTheme.spacing.md))
        for (rowItems in showcase.chunked(3)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(EBookTheme.spacing.md),
            ) {
                rowItems.forEach { (title, author, progress) ->
                    BookCover(
                        title = title,
                        author = author,
                        format = "EPUB",
                        progressFraction = progress.takeIf { it > 0f },
                        modifier = Modifier
                            .weight(1f)
                            .aspectRatio(0.72f),
                    )
                }
            }
            Spacer(Modifier.height(EBookTheme.spacing.md))
        }
    }
}

/** 3. 书库书籍卡片（3 列去白框呼吸网格态）与布尔标签检索栏预览 */
@LightDarkPreview
@Composable
fun BookshelfComponentsPreview() {
    val sampleBooks = listOf(
        Book(id = 1, title = "红楼梦", author = "曹雪芹", filePath = "/b/1.epub", format = "EPUB", totalPages = 1200, currentPage = 503),
        Book(id = 2, title = "追忆似水年华（全七卷精装典藏本）", author = "马塞尔·普鲁斯特", filePath = "/b/2.epub", format = "EPUB", totalPages = 3400, currentPage = 3399),
        Book(id = 3, title = "乡土中国", author = "费孝通", filePath = "/b/3.mobi", format = "MOBI", totalPages = 0, currentPage = 0),
    )
    PreviewCanvas {
        TokenEditor(
            tokens = listOf(
                TagToken(TokenType.LPAREN, "(", depth = 0),
                TagToken(TokenType.TAG, "文学", tagId = 1),
                TagToken(TokenType.OR, "OR"),
                TagToken(TokenType.TAG, "社科", tagId = 2),
                TagToken(TokenType.RPAREN, ")", depth = 0),
                TagToken(TokenType.AND, "AND"),
                TagToken(TokenType.NO, "NO"),
                TagToken(TokenType.TAG, READ_TAG_NAME, tagId = 3),
            ),
            cursorPos = 8,
            onCursorClick = {},
            onDeleteAtCursor = {},
            onClearAll = {},
            query = "",
            onQueryChange = {},
            isTagMode = true,
        )
        Spacer(Modifier.height(EBookTheme.spacing.md))
        // 使用三等分列模拟书架 3 列网格
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(EBookTheme.spacing.sm),
        ) {
            Box(Modifier.weight(1f)) {
                BookCard(
                    book = sampleBooks[0],
                    isSelected = false,
                    isSelectionMode = false,
                    showProgress = true,
                    onClick = {},
                    onLongClick = {},
                )
            }
            Box(Modifier.weight(1f)) {
                BookCard(
                    book = sampleBooks[1],
                    isSelected = true,
                    isSelectionMode = true,
                    showProgress = true,
                    onClick = {},
                    onLongClick = {},
                )
            }
            Box(Modifier.weight(1f)) {
                BookCard(
                    book = sampleBooks[2],
                    isSelected = false,
                    isSelectionMode = false,
                    showProgress = true,
                    onClick = {},
                    onLongClick = {},
                )
            }
        }
    }
}

/** 4. 书籍详情页氛围头图、呼吸感分段与无框胶囊标签预览 */
@OptIn(ExperimentalLayoutApi::class)
@LightDarkPreview
@Composable
fun BookDetailHeaderPreview() {
    val sampleBook = Book(
        id = 1,
        title = "百年孤独",
        author = "加西亚·马尔克斯",
        description = "多年以后，面对行刑队，奥雷里亚诺·布恩迪亚上校将会回想起父亲带他去见识冰块的那个遥远的下午。那时的马孔多是一个二十户人家的村落，泥巴和芦苇盖成的屋子沿河岸排开。",
        filePath = "/books/solitude.epub",
        format = "EPUB",
        totalPages = 420,
        currentPage = 167,
        totalReadingTime = 19_800L,
        fileSize = 2_621_440L,
    )
    EBookReaderTheme {
        Surface(modifier = Modifier.fillMaxWidth(), color = EBookTheme.colors.background) {
            Column(Modifier.fillMaxWidth()) {
                BookDetailHeaderSection(
                    book = sampleBook,
                    aiEnabled = true,
                    decomposeStatus = "done",
                    onEnlargeCover = {},
                    onReadClick = {},
                    onDecomposeAction = {},
                )
                Column(Modifier.padding(horizontal = EBookTheme.spacing.lg, vertical = EBookTheme.spacing.sm)) {
                    HorizontalDivider(thickness = 0.5.dp, color = EBookTheme.colors.divider)
                    Spacer(Modifier.height(EBookTheme.spacing.md))
                    BookDescriptionSection(description = sampleBook.description)
                    Spacer(Modifier.height(EBookTheme.spacing.lg))
                    HorizontalDivider(thickness = 0.5.dp, color = EBookTheme.colors.divider)
                    Spacer(Modifier.height(EBookTheme.spacing.md))
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text("标签", style = EBookTheme.typography.sectionTitle)
                        Spacer(Modifier.weight(1f))
                        DetailSegmentedPill(
                            firstLabel = "标签",
                            secondLabel = "关键词",
                            isSecondSelected = false,
                            onSelectSecond = {},
                        )
                    }
                    Spacer(Modifier.height(EBookTheme.spacing.sm))
                    val specialColors = readTagChipColors()
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(EBookTheme.spacing.sm)) {
                        FilterChip(
                            selected = true,
                            onClick = {},
                            shape = RoundedCornerShape(EBookTheme.radius.pill),
                            border = null,
                            label = { Text(PIN_TAG_NAME) },
                            colors = FilterChipDefaults.filterChipColors(
                                containerColor = specialColors.container,
                                labelColor = specialColors.label,
                                selectedContainerColor = specialColors.selectedContainer,
                                selectedLabelColor = specialColors.selectedLabel,
                            ),
                        )
                        FilterChip(
                            selected = false,
                            onClick = {},
                            shape = RoundedCornerShape(EBookTheme.radius.pill),
                            border = null,
                            label = { Text(READ_TAG_NAME) },
                            colors = FilterChipDefaults.filterChipColors(
                                containerColor = specialColors.container,
                                labelColor = specialColors.label,
                                selectedContainerColor = specialColors.selectedContainer,
                                selectedLabelColor = specialColors.selectedLabel,
                            ),
                        )
                        FilterChip(
                            selected = true,
                            onClick = {},
                            shape = RoundedCornerShape(EBookTheme.radius.pill),
                            border = null,
                            label = { Text("魔幻现实主义") },
                            colors = FilterChipDefaults.filterChipColors(
                                containerColor = EBookTheme.colors.surfaceElevated,
                                labelColor = EBookTheme.colors.textSecondary,
                                selectedContainerColor = EBookTheme.colors.accentContainer,
                                selectedLabelColor = EBookTheme.colors.onAccentContainer,
                            ),
                        )
                    }
                    Spacer(Modifier.height(EBookTheme.spacing.md))
                }
            }
        }
    }
}

/** 4. 阅读器选词浮层菜单（2×3 紧凑操作卡片）预览 */
@LightDarkPreview
@Composable
fun ReaderSelectionMenuPreview() {
    PreviewCanvas {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(EBookTheme.radius.card))
                .background(EBookTheme.colors.surfacePrimary)
                .padding(EBookTheme.spacing.lg),
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    "第一章  风雪夜归人",
                    style = EBookTheme.typography.sectionTitle,
                    color = EBookTheme.colors.accent,
                    modifier = Modifier
                        .background(EBookTheme.colors.accent.copy(alpha = 0.22f), RoundedCornerShape(4.dp))
                        .padding(horizontal = 6.dp, vertical = 2.dp),
                )
                Spacer(Modifier.height(EBookTheme.spacing.sm))
                Text(
                    "暮色四合，檐角的积雪在灯笼微光里簌簌落下，书斋内茶烟袅袅。",
                    style = EBookTheme.typography.bodyPrimary,
                    color = EBookTheme.colors.textPrimary,
                )
                Spacer(Modifier.height(EBookTheme.spacing.md))
                SelectionFloatingMenu(
                    onCopy = {},
                    onShare = {},
                    onDictionary = {},
                    onHighlight = {},
                    onAnnotate = {},
                    onNewChapterTitle = {},
                )
            }
        }
    }
}

/** 5. AI 对话气泡、设置条目与统计数字卡片预览 */
@LightDarkPreview
@Composable
fun ChatAndSettingsPreview() {
    PreviewCanvas {
        MessageBubble(
            msg = ChatMessage(
                id = 1,
                conversationId = 1,
                role = "user",
                content = "本书前三章的核心叙事线索是什么？",
            ),
            onToggleReasoning = null,
        )
        MessageBubble(
            msg = ChatMessage(
                id = 2,
                conversationId = 1,
                role = "assistant",
                content = "[思考过程]\n检索第 1-3 章摘要，提取人物登场与时空转换脉络。\n[正文]\n前三章围绕**家族迁徙**与**故园记忆**两条线索交替展开。",
            ),
            onToggleReasoning = null,
        )
        Spacer(Modifier.height(EBookTheme.spacing.md))
        SettingsGroupHeader("拓展功能", "02")
        SettingsGroupCard {
            SettingsSwitchRow(
                icon = ArcaneIcons.ArcaneStar,
                title = "AI 智能助手",
                subtitle = "全书问答、智能简介与 AI 分析",
                checked = true,
                onCheckedChange = {},
                onClick = {},
            )
            SettingsHairlineDivider()
            SettingsNavigationRow(
                icon = ArcaneIcons.ArchiveCoffer,
                title = "存储与检索索引",
                subtitle = "空间详情、清理副本与管理索引",
                valueText = "186 MB",
                onClick = {},
            )
        }
        Spacer(Modifier.height(EBookTheme.spacing.sm))
        Row(horizontalArrangement = Arrangement.spacedBy(EBookTheme.spacing.sm)) {
            StatCard("藏书总量", "128 本", Modifier.weight(1f))
            StatCard("累计进度", "64%", Modifier.weight(1f))
        }
    }
}

/** Phase 3：统一底部抽屉与归档风确认卡预览 */
@LightDarkPreview
@Composable
fun UnifiedModalsPreview() {
    EBookReaderTheme {
        Surface(modifier = Modifier.fillMaxWidth(), color = EBookTheme.colors.background) {
            Column(
                Modifier.padding(EBookTheme.spacing.md),
                verticalArrangement = Arrangement.spacedBy(EBookTheme.spacing.md),
            ) {
                com.ebookreader.ui.common.AppConfirmDialogCard(
                    title = "删除书籍",
                    message = "确定删除这本书及其笔记吗？此操作不可撤销。",
                    confirmText = "删除",
                    onConfirm = {},
                    onDismiss = {},
                    isDanger = true,
                )
                com.ebookreader.ui.common.AppBottomSheetSurfaceContent(
                    title = "目录",
                    archiveCode = "INDEX",
                    showCloseButton = true,
                ) {
                    Text("第一章 序幕", Modifier.padding(vertical = 8.dp))
                    Text("第二章 远行", Modifier.padding(vertical = 8.dp))
                }
            }
        }
    }
}
