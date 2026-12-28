package com.ebookreader.ui.detail

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoStories
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import androidx.compose.ui.platform.LocalContext
import com.ebookreader.domain.model.Book
import com.ebookreader.ui.common.AppConfirmDialog
import com.ebookreader.ui.common.ArcaneIcons
import com.ebookreader.ui.common.BookCover
import com.ebookreader.ui.common.LiquidDropletSegmentedPill
import com.ebookreader.ui.common.rememberPaperCoverSwatch
import com.ebookreader.ui.reader.BOOK_TRANSITION_COVER_DECODE_H
import com.ebookreader.ui.reader.BOOK_TRANSITION_COVER_DECODE_W
import com.ebookreader.ui.reader.LocalBookOpenTransitionController
import com.ebookreader.ui.recommend.RecommendationItem
import com.ebookreader.ui.theme.EBookTheme

/**
 * 书籍详情页顶部氛围头图 + 立体装帧书封 + 内嵌进度 + 主次行动按钮区。
 * 有封面时采用模糊封面氛围渐变背景；无封面时自动提取该书莫兰迪/宣纸主色晕染过渡。
 */
@Composable
internal fun BookDetailHeaderSection(
    book: Book,
    aiEnabled: Boolean,
    decomposeStatus: String?,
    onEnlargeCover: () -> Unit,
    onReadClick: () -> Unit,
    onDecomposeAction: () -> Unit,
    topBarClearance: Boolean = false,
    scrollOffsetProvider: () -> Int = { 0 },
) {
    val bg = EBookTheme.colors.background
    val context = LocalContext.current
    val swatch = rememberPaperCoverSwatch(book.title)
    val hasStarted = book.currentPage > 0 || book.lastReadTimestamp > 0L || !book.currentLocator.isNullOrEmpty()
    val displayPage = if (hasStarted && book.totalPages > 0) {
        (book.currentPage + 1).coerceIn(1, book.totalPages)
    } else 0
    val progressFraction = if (hasStarted && book.totalPages > 0) {
        (displayPage.toFloat() / book.totalPages.toFloat()).coerceIn(0f, 1f)
    } else 0f

    Box(modifier = Modifier.fillMaxWidth().clipToBounds()) {
        // 氛围渐变头图底衬（随页面上滑 0.4x 视差上移；在 graphicsLayer 绘制阶段读取偏移，零重组开销）
        Box(
            modifier = Modifier
                .matchParentSize()
                .graphicsLayer { translationY = scrollOffsetProvider() * 0.4f },
        ) {
            if (book.coverPath != null) {
                val blurredCoverRequest = remember(book.coverPath) {
                    ImageRequest.Builder(context)
                        .data(book.coverPath)
                        .size(160, 220)
                        .crossfade(true)
                        .build()
                }
                AsyncImage(
                    model = blurredCoverRequest,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .fillMaxSize()
                        .blur(28.dp)
                        .alpha(0.36f),
                )
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(
                                colors = listOf(
                                    bg.copy(alpha = 0.42f),
                                    bg.copy(alpha = 0.84f),
                                    bg,
                                )
                            )
                        ),
                )
            } else {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(
                                colors = listOf(
                                    swatch.paperTop.copy(alpha = 0.72f),
                                    swatch.paperBottom.copy(alpha = 0.28f),
                                    bg,
                                )
                            )
                        ),
                )
            }
        }

        // 前景内容：立体书封 + 书卷排版信息 + 主次行动点
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(
                    start = EBookTheme.spacing.lg,
                    end = EBookTheme.spacing.lg,
                    top = if (topBarClearance) 46.dp else EBookTheme.spacing.md,
                    bottom = EBookTheme.spacing.md,
                ),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.Top,
            ) {
                val coverInteraction = remember { MutableInteractionSource() }
                val coverPressed by coverInteraction.collectIsPressedAsState()
                val coverScale by animateFloatAsState(
                    targetValue = if (coverPressed) 0.965f else 1f,
                    animationSpec = spring(
                        dampingRatio = Spring.DampingRatioMediumBouncy,
                        stiffness = Spring.StiffnessMedium,
                    ),
                    label = "detail_cover_press",
                )
                val transitionController = LocalBookOpenTransitionController.current
                val hideStaticCover = transitionController?.hiddenSourceBookId == book.id
                BookCover(
                    title = book.title,
                    author = book.author,
                    format = book.format,
                    coverModel = book.coverPath,
                    elevation = 8.dp,
                    decodeWidthPx = BOOK_TRANSITION_COVER_DECODE_W,
                    decodeHeightPx = BOOK_TRANSITION_COVER_DECODE_H,
                    modifier = Modifier
                        .width(114.dp)
                        .aspectRatio(0.71f)
                        .onGloballyPositioned { coords ->
                            transitionController?.registerCoverBounds(book.id, coords.boundsInWindow())
                        }
                        .graphicsLayer {
                            scaleX = coverScale
                            scaleY = coverScale
                            alpha = if (hideStaticCover) 0f else 1f
                        }
                        .clickable(
                            interactionSource = coverInteraction,
                            indication = null,
                            onClick = onEnlargeCover,
                        ),
                )
                Spacer(Modifier.width(EBookTheme.spacing.lg))
                Column(modifier = Modifier.weight(1f)) {
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = book.title,
                        style = EBookTheme.typography.bookDisplayTitle,
                        color = EBookTheme.colors.textPrimary,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (book.author.isNotBlank()) {
                        Spacer(Modifier.height(EBookTheme.spacing.xs))
                        Text(
                            text = book.author,
                            style = EBookTheme.typography.bodyPrimary,
                            color = EBookTheme.colors.textSecondary,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Spacer(Modifier.height(10.dp))
                    // 无框精炼元数据胶囊与阅读时长
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(EBookTheme.spacing.sm),
                    ) {
                        if (book.format.isNotBlank()) {
                            Box(
                                modifier = Modifier
                                    .background(
                                        EBookTheme.colors.surfaceElevated,
                                        RoundedCornerShape(EBookTheme.radius.small),
                                    )
                                    .padding(horizontal = 7.dp, vertical = 2.dp),
                            ) {
                                Text(
                                    text = book.format.uppercase(),
                                    style = EBookTheme.typography.numericCaption,
                                    color = EBookTheme.colors.accent,
                                )
                            }
                        }
                        if (book.fileSize > 0) {
                            Text(
                                text = formatDetailFileSize(book.fileSize),
                                style = EBookTheme.typography.numericCaption.copy(fontSize = 12.sp),
                                color = EBookTheme.colors.textSecondary,
                            )
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = "累计阅读 ${formatDetailReadingTime(book.totalReadingTime)}",
                        style = EBookTheme.typography.numericCaption.copy(fontSize = 12.sp),
                        color = EBookTheme.colors.textSecondary,
                    )

                    // 轻量内嵌阅读进度（去除厚重灰框套娃）
                    if (book.totalPages > 0) {
                        Spacer(Modifier.height(EBookTheme.spacing.md))
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(4.dp)
                                .clip(RoundedCornerShape(2.dp))
                                .background(EBookTheme.colors.divider),
                        ) {
                            if (progressFraction > 0f) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxHeight()
                                        .fillMaxWidth(progressFraction.coerceIn(0.03f, 1f))
                                        .clip(RoundedCornerShape(2.dp))
                                        .background(EBookTheme.colors.accent),
                                )
                            }
                        }
                        Spacer(Modifier.height(EBookTheme.spacing.xs))
                        val progressLabel = if (hasStarted) {
                            "已读 ${(progressFraction * 100).toInt()}% · 第 $displayPage / ${book.totalPages} 页"
                        } else {
                            "共 ${book.totalPages} 页 · 尚未开卷"
                        }
                        Text(
                            text = progressLabel,
                            style = EBookTheme.typography.numericCaption,
                            color = EBookTheme.colors.textTertiary,
                        )
                    }
                }
            }

            Spacer(Modifier.height(EBookTheme.spacing.lg))

            // 主次双行动栏：左侧「AI 分析」次按钮，右侧「继续阅读」主焦点（贴合右手单手热区）
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(EBookTheme.spacing.sm),
            ) {
                if (aiEnabled) {
                    FilledTonalButton(
                        onClick = onDecomposeAction,
                        modifier = Modifier.height(46.dp),
                        shape = RoundedCornerShape(EBookTheme.radius.floating),
                        colors = ButtonDefaults.filledTonalButtonColors(
                            containerColor = EBookTheme.colors.surfaceElevated,
                            contentColor = EBookTheme.colors.textPrimary,
                        ),
                        contentPadding = PaddingValues(horizontal = 14.dp),
                    ) {
                        Icon(
                            ArcaneIcons.ArcaneStar,
                            contentDescription = null,
                            modifier = Modifier.size(17.dp),
                            tint = EBookTheme.colors.accent,
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = when (decomposeStatus) {
                                "done" -> "查看分析"
                                "generating" -> "继续分析"
                                else -> "AI 分析"
                            },
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Medium,
                        )
                    }
                }

                Button(
                    onClick = onReadClick,
                    modifier = Modifier
                        .weight(1f)
                        .height(46.dp),
                    shape = RoundedCornerShape(EBookTheme.radius.floating),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = EBookTheme.colors.accent,
                        contentColor = EBookTheme.colors.onAccent,
                    ),
                ) {
                    Icon(ArcaneIcons.OpenTome, contentDescription = null, modifier = Modifier.size(19.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = if (hasStarted && book.totalPages > 0) {
                            "继续阅读 (${(progressFraction * 100).toInt()}%)"
                        } else {
                            "开始阅读"
                        },
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 15.sp,
                    )
                }
            }
        }
    }
}

/** 呼吸感可折叠简介区块（超过 4 行支持平滑展开/收起，无外框束缚） */
@Composable
internal fun BookDescriptionSection(description: String) {
    var expanded by remember(description) { mutableStateOf(false) }
    var hasOverflow by remember(description) { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .animateContentSize(),
    ) {
        Text("简介", style = EBookTheme.typography.sectionTitle, color = EBookTheme.colors.textPrimary)
        Spacer(Modifier.height(EBookTheme.spacing.sm))
        Text(
            text = description,
            style = EBookTheme.typography.bodyPrimary.copy(lineHeight = 24.sp),
            color = EBookTheme.colors.textSecondary,
            maxLines = if (expanded) Int.MAX_VALUE else 4,
            overflow = TextOverflow.Ellipsis,
            onTextLayout = { result ->
                if (!expanded) {
                    hasOverflow = result.hasVisualOverflow
                }
            },
        )
        if (hasOverflow || expanded) {
            Spacer(Modifier.height(EBookTheme.spacing.xs))
            Text(
                text = if (expanded) "收起" else "展开全文",
                style = EBookTheme.typography.bodySecondary.copy(fontWeight = FontWeight.Medium),
                color = EBookTheme.colors.accent,
                modifier = Modifier
                    .clip(RoundedCornerShape(EBookTheme.radius.small))
                    .clickable { expanded = !expanded }
                    .padding(vertical = 2.dp, horizontal = 2.dp),
            )
        }
    }
}

/** 轻量二选一分段胶囊切换器（多液滴流向切换动效，用于「标签 | 关键词」、「相关 | 推荐」） */
@Composable
internal fun DetailSegmentedPill(
    firstLabel: String,
    secondLabel: String,
    isSecondSelected: Boolean,
    onSelectSecond: (Boolean) -> Unit,
) {
    LiquidDropletSegmentedPill(
        firstLabel = firstLabel,
        secondLabel = secondLabel,
        isSecondSelected = isSecondSelected,
        onSelectSecond = onSelectSecond,
    )
}

@Composable
internal fun RelatedBookCard(
    book: Book,
    onClick: () -> Unit,
    onRemove: () -> Unit,
) {
    var showConfirmRemove by remember(book.id) { mutableStateOf(false) }
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val pressScale by animateFloatAsState(
        targetValue = if (isPressed) 0.965f else 1f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMedium,
        ),
        label = "related_cover_press",
    )
    Box(modifier = Modifier.width(96.dp)) {
        Column(
            modifier = Modifier
                .width(96.dp)
                .graphicsLayer {
                    scaleX = pressScale
                    scaleY = pressScale
                }
                .clip(RoundedCornerShape(EBookTheme.radius.small))
                .clickable(
                    interactionSource = interactionSource,
                    indication = LocalIndication.current,
                    onClick = onClick,
                ),
        ) {
            BookCover(
                title = book.title,
                author = book.author,
                format = book.format,
                coverModel = book.coverPath,
                elevation = 2.dp,
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(0.72f),
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = book.title,
                style = EBookTheme.typography.bookCardTitle.copy(fontSize = 12.sp),
                color = EBookTheme.colors.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.fillMaxWidth(),
            )
            if (book.author.isNotBlank()) {
                Text(
                    text = book.author,
                    style = EBookTheme.typography.caption,
                    color = EBookTheme.colors.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
        // 右上角柔和半透明移除按钮（外层 32.dp 触控热区，内层 20.dp 视觉圆章）
        Box(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .size(32.dp)
                .clickable { showConfirmRemove = true },
            contentAlignment = Alignment.Center,
        ) {
            Box(
                modifier = Modifier
                    .size(20.dp)
                    .clip(CircleShape)
                    .background(Color.Black.copy(alpha = 0.42f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    ArcaneIcons.CloseCross,
                    contentDescription = "移除关联",
                    modifier = Modifier.size(12.dp),
                    tint = Color.White,
                )
            }
        }
    }
    if (showConfirmRemove) {
        AppConfirmDialog(
            title = "移除关联书籍",
            message = "确定要解除与《${book.title}》的关联关系吗？",
            confirmText = "移除",
            isDanger = true,
            onConfirm = {
                showConfirmRemove = false
                onRemove()
            },
            onDismiss = { showConfirmRemove = false },
        )
    }
}

@Composable
internal fun RecommendationRow(item: RecommendationItem, onClick: () -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(EBookTheme.radius.card),
        colors = CardDefaults.cardColors(containerColor = EBookTheme.colors.surfacePrimary),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable { onClick() }
                .padding(EBookTheme.spacing.md),
        ) {
            BookCover(
                title = item.title,
                author = item.author,
                coverModel = item.cover,
                elevation = 2.dp,
                modifier = Modifier
                    .width(60.dp)
                    .aspectRatio(0.72f),
            )
            Spacer(Modifier.width(EBookTheme.spacing.md))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = item.title,
                        style = EBookTheme.typography.bodyPrimary.copy(fontWeight = FontWeight.SemiBold),
                        color = EBookTheme.colors.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    Box(
                        modifier = Modifier
                            .padding(start = 6.dp)
                            .background(
                                EBookTheme.colors.surfaceElevated,
                                RoundedCornerShape(EBookTheme.radius.small),
                            )
                            .padding(horizontal = 6.dp, vertical = 2.dp),
                    ) {
                        Text(
                            text = if (item.isLocal) "本地" else item.source.ifBlank { "联网" },
                            fontSize = 10.sp,
                            color = EBookTheme.colors.accent,
                        )
                    }
                }
                if (item.author.isNotBlank()) {
                    Text(
                        text = item.author,
                        fontSize = 13.sp,
                        color = EBookTheme.colors.textSecondary,
                        maxLines = 1,
                    )
                }
                if (item.reason.isNotBlank()) {
                    Spacer(Modifier.height(EBookTheme.spacing.xs))
                    Text(
                        text = item.reason,
                        fontSize = 12.sp,
                        color = EBookTheme.colors.accent,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (item.description.isNotBlank()) {
                    Spacer(Modifier.height(EBookTheme.spacing.xs))
                    Text(
                        text = item.description,
                        fontSize = 12.sp,
                        color = EBookTheme.colors.textSecondary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

internal fun formatDetailFileSize(bytes: Long): String = when {
    bytes >= 1_048_576 -> "${"%.1f".format(bytes / 1_048_576.0)} MB"
    bytes >= 1024 -> "${bytes / 1024} KB"
    else -> "$bytes B"
}

internal fun formatDetailReadingTime(seconds: Long): String {
    val h = seconds / 3600
    val m = (seconds % 3600) / 60
    return if (h > 0) "${h}小时${m}分钟" else "${m}分钟"
}
