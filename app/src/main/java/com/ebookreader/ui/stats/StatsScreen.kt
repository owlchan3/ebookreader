package com.ebookreader.ui.stats

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.ebookreader.data.local.entity.DailyReadingSessionEntity
import com.ebookreader.domain.model.Book
import com.ebookreader.ui.common.ArcaneIcons
import com.ebookreader.ui.common.EditorialTopBar
import com.ebookreader.ui.common.PaperSkeletonBox
import com.ebookreader.ui.common.archivalPaperBackground
import com.ebookreader.ui.theme.EBookTheme
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StatsScreen(
    onBack: () -> Unit,
    viewModel: StatsViewModel = viewModel(),
) {
    val books by viewModel.books.collectAsState()
    val dailySessions by viewModel.dailySessions.collectAsState()
    val totalReadingSeconds by viewModel.totalReadingSeconds.collectAsState()
    val selectedDay by viewModel.selectedDay.collectAsState()
    val selectedDayTopBooks by viewModel.selectedDayTopBooks.collectAsState()
    val loading by viewModel.loading.collectAsState()
    val readBookIds by viewModel.readBookIds.collectAsState()

    Scaffold(
        modifier = Modifier.archivalPaperBackground(EBookTheme.colors.background),
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        containerColor = Color.Transparent,
        topBar = {
            EditorialTopBar(
                title = "书籍统计",
                archiveCode = "Chronicle",
                showBottomRule = true,
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(ArcaneIcons.ArrowBack, "返回", Modifier.size(21.dp))
                    }
                },
            )
        },
    ) { padding ->
        if (loading) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding)
                    .padding(horizontal = EBookTheme.spacing.lg, vertical = EBookTheme.spacing.md),
                verticalArrangement = Arrangement.spacedBy(EBookTheme.spacing.lg),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(EBookTheme.spacing.sm),
                ) {
                    repeat(3) {
                        PaperSkeletonBox(
                            modifier = Modifier.weight(1f).height(84.dp),
                            cornerRadius = EBookTheme.radius.card,
                        )
                    }
                }
                PaperSkeletonBox(
                    modifier = Modifier.fillMaxWidth().height(190.dp),
                    cornerRadius = EBookTheme.radius.card,
                )
                PaperSkeletonBox(
                    modifier = Modifier.fillMaxWidth().height(120.dp),
                    cornerRadius = EBookTheme.radius.card,
                )
                PaperSkeletonBox(
                    modifier = Modifier.fillMaxWidth().height(140.dp),
                    cornerRadius = EBookTheme.radius.card,
                )
            }
        } else {
            Column(
                Modifier
                    .fillMaxSize()
                    .padding(padding)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = EBookTheme.spacing.lg, vertical = EBookTheme.spacing.md),
            ) {
                StatsOverview(books, totalReadingSeconds, readBookIds)
                Spacer(Modifier.height(EBookTheme.spacing.xl))
                DailyReadingChart(
                    sessions = dailySessions,
                    selectedDay = selectedDay,
                    topBooks = selectedDayTopBooks,
                    onSelectDay = viewModel::selectDay,
                )
                Spacer(Modifier.height(EBookTheme.spacing.xl))
                FormatDistribution(books)
                Spacer(Modifier.height(EBookTheme.spacing.xl))
                TopAuthors(books)
                Spacer(Modifier.height(EBookTheme.spacing.xl))
                RecentlyAdded(books)
                Spacer(Modifier.height(EBookTheme.spacing.xl))
            }
        }
    }
}

@Composable
private fun StatsGroupHeader(title: String, indexCode: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 4.dp)
            .padding(bottom = 8.dp),
        verticalAlignment = Alignment.Bottom,
    ) {
        Text(
            text = title,
            fontFamily = EBookTheme.typography.bookTitleFamily,
            fontSize = 14.sp,
            fontWeight = FontWeight.SemiBold,
            letterSpacing = 0.5.sp,
            color = EBookTheme.colors.accent,
            modifier = Modifier.weight(1f),
        )
        Text(
            text = indexCode,
            style = EBookTheme.typography.numericCaption,
            letterSpacing = 1.4.sp,
            color = EBookTheme.colors.textTertiary,
        )
    }
}

@Composable
private fun StatsPaperCard(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    Card(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(EBookTheme.radius.card),
        colors = CardDefaults.cardColors(containerColor = EBookTheme.colors.surfacePrimary),
        border = BorderStroke(0.6.dp, EBookTheme.colors.divider),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
    ) {
        Column(modifier = Modifier.fillMaxWidth(), content = content)
    }
}

@Composable
private fun DailyReadingChart(
    sessions: List<DailyReadingSessionEntity>,
    selectedDay: String?,
    topBooks: List<TopBookInfo>,
    onSelectDay: (String?) -> Unit,
) {
    val haptic = LocalHapticFeedback.current
    val revealProgress = remember { Animatable(0f) }
    LaunchedEffect(sessions) {
        revealProgress.snapTo(0f)
        revealProgress.animateTo(
            targetValue = 1f,
            animationSpec = tween(durationMillis = 520, easing = FastOutSlowInEasing),
        )
    }

    StatsGroupHeader("近七天阅读时长", "02")
    StatsPaperCard {
        Column(Modifier.padding(16.dp)) {
            val dateFormat = remember { SimpleDateFormat("yyyy-MM-dd", Locale.getDefault()) }
            val labelFormat = remember { SimpleDateFormat("MM/dd", Locale.getDefault()) }
            val today = remember(sessions) { dateFormat.format(Calendar.getInstance().time) }

            val days = remember(sessions, today) {
                val sessionByDate = sessions.associateBy { it.date }
                (6 downTo 0).map { offset ->
                    val c = Calendar.getInstance()
                    c.add(Calendar.DAY_OF_YEAR, -offset)
                    val dateStr = dateFormat.format(c.time)
                    val seconds = sessionByDate[dateStr]?.seconds ?: 0L
                    val label = labelFormat.format(c.time)
                    Triple(dateStr, seconds, label)
                }
            }

            val maxSeconds = remember(days) { days.maxOf { it.second }.coerceAtLeast(1L) }
            val primaryColor = EBookTheme.colors.accent
            val gridColor = EBookTheme.colors.divider
            val pointSurfaceColor = EBookTheme.colors.surfacePrimary

            Canvas(
                Modifier
                    .fillMaxWidth()
                    .height(160.dp)
                    .padding(horizontal = 12.dp, vertical = 6.dp)
                    .pointerInput(days) {
                        detectTapGestures { offset ->
                            val w = size.width.toFloat()
                            val stepX = if (days.size > 1) w / (days.size - 1) else w
                            val idx = (offset.x / stepX).roundToInt().coerceIn(0, days.size - 1)
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onSelectDay(days[idx].first)
                        }
                    },
            ) {
                val width = size.width
                val height = size.height
                val paddingBottom = 16f
                val chartH = (height - paddingBottom).coerceAtLeast(1f)
                val stepX = if (days.size > 1) width / (days.size - 1) else width
                val dashEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 6f), 0f)

                // 水平虚线参考线与实线基线
                for (i in 0..4) {
                    val y = chartH * i / 4
                    drawLine(
                        color = gridColor,
                        start = Offset(0f, y),
                        end = Offset(width, y),
                        strokeWidth = if (i == 4) 1.2f else 0.8f,
                        pathEffect = if (i == 4) null else dashEffect,
                    )
                }

                val points = days.mapIndexed { index, (_, seconds, _) ->
                    val x = stepX * index
                    val y = chartH - (seconds.toFloat() / maxSeconds * (chartH - 10f))
                    Offset(x, y)
                }

                // 选中日期的垂直虚线引导
                selectedDay?.let { sel ->
                    val selIdx = days.indexOfFirst { it.first == sel }
                    if (selIdx >= 0) {
                        val sx = points[selIdx].x
                        drawLine(
                            color = primaryColor.copy(alpha = 0.45f),
                            start = Offset(sx, 0f),
                            end = Offset(sx, chartH),
                            strokeWidth = 1.2f,
                            pathEffect = dashEffect,
                        )
                    }
                }

                // 柔和渐进面积填充与平滑曲线
                if (points.size >= 2) {
                    val linePath = Path().apply {
                        moveTo(points.first().x, points.first().y)
                        for (i in 1 until points.size) {
                            val midX = (points[i - 1].x + points[i].x) / 2f
                            cubicTo(midX, points[i - 1].y, midX, points[i].y, points[i].x, points[i].y)
                        }
                    }
                    val fillPath = Path().apply {
                        addPath(linePath)
                        lineTo(points.last().x, chartH)
                        lineTo(points.first().x, chartH)
                        close()
                    }
                    clipRect(right = width * revealProgress.value) {
                        drawPath(
                            path = fillPath,
                            brush = Brush.verticalGradient(
                                colors = listOf(
                                    primaryColor.copy(alpha = 0.22f),
                                    primaryColor.copy(alpha = 0.02f),
                                ),
                                startY = 0f,
                                endY = chartH,
                            ),
                        )
                        drawPath(
                            path = linePath,
                            color = primaryColor,
                            style = Stroke(width = 3.2f, cap = StrokeCap.Round),
                        )
                    }
                }

                // 数据点圆环
                points.forEachIndexed { index, point ->
                    val isSelected = days[index].first == selectedDay
                    if (point.x <= width * revealProgress.value + 4f) {
                        if (isSelected) {
                            drawCircle(primaryColor.copy(alpha = 0.22f), radius = 12f, center = point)
                        }
                        drawCircle(
                            color = if (isSelected) primaryColor else pointSurfaceColor,
                            radius = if (isSelected) 7.5f else 5.5f,
                            center = point,
                        )
                        drawCircle(
                            color = if (isSelected) pointSurfaceColor else primaryColor,
                            radius = if (isSelected) 3.8f else 3.2f,
                            center = point,
                        )
                    }
                }
            }

            // X 轴日期标签（等宽数字、可点击切换当日明细）
            Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp)) {
                days.forEach { (dateStr, _, label) ->
                    val isSel = dateStr == selectedDay
                    Text(
                        text = label,
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(EBookTheme.radius.small))
                            .clickable {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onSelectDay(dateStr)
                            }
                            .padding(vertical = 4.dp),
                        style = EBookTheme.typography.numericCaption,
                        color = if (isSel) primaryColor else EBookTheme.colors.textSecondary,
                        fontWeight = if (isSel) FontWeight.Bold else FontWeight.Normal,
                        textAlign = TextAlign.Center,
                    )
                }
            }

            Spacer(Modifier.height(10.dp))
            HorizontalDivider(thickness = 0.5.dp, color = EBookTheme.colors.divider)
            Spacer(Modifier.height(10.dp))

            val todaySeconds = sessions.find { it.date == today }?.seconds ?: 0L
            val todayMinutes = todaySeconds / 60
            val weekTotal = days.sumOf { it.second }
            val weekHours = weekTotal / 3600
            val weekMins = (weekTotal % 3600) / 60
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                Text(
                    "今日 ${todayMinutes} 分钟",
                    style = EBookTheme.typography.numericCaption.copy(fontSize = 12.sp),
                    color = EBookTheme.colors.textSecondary,
                )
                Text(
                    "本周 ${weekHours} 小时 ${weekMins} 分钟",
                    style = EBookTheme.typography.numericCaption.copy(fontSize = 12.sp),
                    color = EBookTheme.colors.textSecondary,
                )
            }

            // 选中某天的详情（平滑展开/收起）
            val selectedDayEntry = selectedDay?.let { sel -> days.find { it.first == sel } }
            AnimatedVisibility(
                visible = selectedDayEntry != null,
                enter = expandVertically() + fadeIn(),
                exit = shrinkVertically() + fadeOut(),
            ) {
                selectedDayEntry?.let { day ->
                    Column(Modifier.fillMaxWidth()) {
                        Spacer(Modifier.height(10.dp))
                        HorizontalDivider(thickness = 0.5.dp, color = EBookTheme.colors.divider)
                        Spacer(Modifier.height(10.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                day.first,
                                style = EBookTheme.typography.numericCaption.copy(
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.SemiBold,
                                ),
                                color = primaryColor,
                                modifier = Modifier.weight(1f),
                            )
                            Text(
                                formatDuration(day.second),
                                style = EBookTheme.typography.numericCaption.copy(fontSize = 12.sp),
                                color = EBookTheme.colors.textSecondary,
                            )
                        }
                        Spacer(Modifier.height(6.dp))
                        if (topBooks.isEmpty()) {
                            Text(
                                "当日暂无阅读记录",
                                fontSize = 12.sp,
                                color = EBookTheme.colors.textTertiary,
                            )
                        } else {
                            topBooks.forEachIndexed { i, b ->
                                Row(
                                    modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        "0${i + 1}",
                                        style = EBookTheme.typography.numericCaption,
                                        color = primaryColor,
                                        modifier = Modifier.width(24.dp),
                                    )
                                    Text(
                                        b.title,
                                        fontSize = 12.sp,
                                        color = EBookTheme.colors.textPrimary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f),
                                    )
                                    Spacer(Modifier.width(8.dp))
                                    Text(
                                        formatDuration(b.seconds),
                                        style = EBookTheme.typography.numericCaption,
                                        color = EBookTheme.colors.textSecondary,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun formatDuration(seconds: Long): String {
    val h = seconds / 3600
    val m = (seconds % 3600) / 60
    return when {
        h > 0 -> "${h}小时${m}分钟"
        m > 0 -> "${m}分钟"
        else -> "${seconds}秒"
    }
}

@Composable
private fun StatsOverview(books: List<Book>, totalReadingSeconds: Long, readBookIds: Set<Long>) {
    val totalBooks = books.size
    val (totalChars, charsRead, progressPercent) = remember(books, readBookIds) {
        val total = books.sumOf { it.totalCharacters }
        val read = books.sumOf { book ->
            when {
                book.id in readBookIds -> book.totalCharacters
                book.totalCharacters <= 0L -> 0L
                book.totalPages > 0 -> book.totalCharacters * book.currentPage / book.totalPages
                else -> 0L
            }
        }
        val pct = if (total > 0) (read * 100 / total).toInt().coerceIn(0, 100) else 0
        Triple(total, read, pct)
    }
    val animatedProgress by animateFloatAsState(
        targetValue = progressPercent / 100f,
        animationSpec = tween(durationMillis = 520, easing = FastOutSlowInEasing),
        label = "overall_progress",
    )
    val readingHours = totalReadingSeconds / 3600
    val readingMinutes = (totalReadingSeconds % 3600) / 60

    StatsGroupHeader("阅读概览", "01")
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        StatCard("藏书", "$totalBooks 本", Modifier.weight(1f))
        StatCard("总字数", formatNumber(totalChars), Modifier.weight(1f))
    }
    Spacer(Modifier.height(12.dp))
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        StatCard("已读字数", formatNumber(charsRead), Modifier.weight(1f))
        StatCard("阅读进度", "$progressPercent%", Modifier.weight(1f))
    }
    Spacer(Modifier.height(12.dp))
    StatsPaperCard {
        Column(Modifier.padding(16.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom) {
                Text(
                    "总阅读时长",
                    fontSize = 13.sp,
                    color = EBookTheme.colors.textSecondary,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    "已读 $progressPercent%",
                    style = EBookTheme.typography.numericCaption,
                    color = EBookTheme.colors.textTertiary,
                )
            }
            Spacer(Modifier.height(4.dp))
            Text(
                "${readingHours}小时${readingMinutes}分钟",
                style = EBookTheme.typography.numericStat.copy(fontSize = 24.sp),
                color = EBookTheme.colors.accent,
            )
            Spacer(Modifier.height(10.dp))
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(6.dp)
                    .clip(RoundedCornerShape(3.dp))
                    .background(EBookTheme.colors.surfaceElevated),
            ) {
                if (animatedProgress > 0f) {
                    Box(
                        modifier = Modifier
                            .fillMaxHeight()
                            .fillMaxWidth(animatedProgress.coerceIn(0.02f, 1f))
                            .clip(RoundedCornerShape(3.dp))
                            .background(EBookTheme.colors.accent),
                    )
                }
            }
        }
    }
}

@Composable
private fun FormatDistribution(books: List<Book>) {
    StatsGroupHeader("格式分布", "03")
    StatsPaperCard {
        Column(Modifier.padding(16.dp)) {
            val formatCounts = remember(books) {
                books.groupBy { it.format.uppercase() }
                    .mapValues { it.value.size }
                    .entries.sortedByDescending { it.value }
            }
            if (formatCounts.isEmpty()) {
                Text("暂无数据", fontSize = 14.sp, color = EBookTheme.colors.textTertiary)
            } else {
                val barPalette = listOf(
                    EBookTheme.colors.accent,
                    EBookTheme.colors.success,
                    EBookTheme.colors.accent.copy(alpha = 0.62f),
                    EBookTheme.colors.textSecondary,
                    EBookTheme.colors.textTertiary,
                )
                val total = books.size.toFloat()
                formatCounts.forEachIndexed { index, (format, count) ->
                    val percent = if (total > 0f) (count / total * 100).roundToInt() else 0
                    val targetFraction = if (total > 0f) (count / total).coerceIn(0.03f, 1f) else 0f
                    val animatedFraction by animateFloatAsState(
                        targetValue = targetFraction,
                        animationSpec = tween(durationMillis = 480, easing = FastOutSlowInEasing),
                        label = "format_bar_$format",
                    )
                    val barColor = barPalette[index % barPalette.size]

                    Row(
                        Modifier.fillMaxWidth().padding(vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            format,
                            Modifier.width(56.dp),
                            style = EBookTheme.typography.numericCaption.copy(
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                            ),
                            color = EBookTheme.colors.textPrimary,
                        )
                        Box(
                            Modifier
                                .weight(1f)
                                .padding(horizontal = 8.dp)
                                .height(8.dp)
                                .clip(RoundedCornerShape(4.dp))
                                .background(EBookTheme.colors.surfaceElevated),
                        ) {
                            Box(
                                Modifier
                                    .fillMaxHeight()
                                    .fillMaxWidth(animatedFraction)
                                    .clip(RoundedCornerShape(4.dp))
                                    .background(barColor),
                            )
                        }
                        Text(
                            "$count 本 · $percent%",
                            style = EBookTheme.typography.numericCaption.copy(fontSize = 12.sp),
                            color = EBookTheme.colors.textSecondary,
                            textAlign = TextAlign.End,
                            modifier = Modifier.width(72.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun TopAuthors(books: List<Book>) {
    StatsGroupHeader("热门作者 TOP 5", "04")
    StatsPaperCard {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 10.dp)) {
            val authorCounts = remember(books) {
                books
                    .filter { it.author.isNotBlank() && it.author != "未知作者" && it.author != "佚名" && it.author != "Unknown" }
                    .groupBy { it.author }
                    .mapValues { it.value.size }
                    .entries.sortedByDescending { it.value }.take(5)
            }
            if (authorCounts.isEmpty()) {
                Text("暂无数据", fontSize = 14.sp, color = EBookTheme.colors.textTertiary, modifier = Modifier.padding(vertical = 6.dp))
            } else {
                authorCounts.forEachIndexed { index, (author, count) ->
                    Row(
                        Modifier.fillMaxWidth().padding(vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            "0${index + 1}",
                            style = EBookTheme.typography.numericCaption.copy(
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Bold,
                            ),
                            color = EBookTheme.colors.accent,
                            modifier = Modifier.width(28.dp),
                        )
                        Text(
                            author,
                            Modifier.weight(1f),
                            fontSize = 14.sp,
                            color = EBookTheme.colors.textPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            "$count 本",
                            style = EBookTheme.typography.numericCaption.copy(fontSize = 12.sp),
                            color = EBookTheme.colors.textSecondary,
                        )
                    }
                    if (index < authorCounts.lastIndex) {
                        HorizontalDivider(thickness = 0.5.dp, color = EBookTheme.colors.divider)
                    }
                }
            }
        }
    }
}

@Composable
private fun RecentlyAdded(books: List<Book>) {
    val dateFormat = remember { SimpleDateFormat("yyyy-MM-dd", Locale.getDefault()) }
    StatsGroupHeader("最近添加", "05")
    StatsPaperCard {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 10.dp)) {
            val recent = remember(books) { books.sortedByDescending { it.addedTimestamp }.take(5) }
            if (recent.isEmpty()) {
                Text("暂无数据", fontSize = 14.sp, color = EBookTheme.colors.textTertiary, modifier = Modifier.padding(vertical = 6.dp))
            } else {
                recent.forEachIndexed { index, book ->
                    Row(
                        Modifier.fillMaxWidth().padding(vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                book.title,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Medium,
                                color = EBookTheme.colors.textPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Spacer(Modifier.height(2.dp))
                            Text(
                                book.author.ifEmpty { "未知作者" },
                                fontSize = 12.sp,
                                color = EBookTheme.colors.textSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        Spacer(Modifier.width(8.dp))
                        Text(
                            dateFormat.format(Date(book.addedTimestamp)),
                            style = EBookTheme.typography.numericCaption.copy(fontSize = 12.sp),
                            color = EBookTheme.colors.textTertiary,
                        )
                    }
                    if (index < recent.lastIndex) {
                        HorizontalDivider(thickness = 0.5.dp, color = EBookTheme.colors.divider)
                    }
                }
            }
        }
    }
}

@Composable
internal fun StatCard(label: String, value: String, modifier: Modifier = Modifier) {
    Card(
        modifier = modifier,
        shape = RoundedCornerShape(EBookTheme.radius.card),
        colors = CardDefaults.cardColors(containerColor = EBookTheme.colors.surfacePrimary),
        border = BorderStroke(0.6.dp, EBookTheme.colors.divider),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
    ) {
        Column(
            Modifier.fillMaxWidth().padding(EBookTheme.spacing.lg),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                value,
                style = EBookTheme.typography.numericStat,
                color = EBookTheme.colors.accent,
            )
            Spacer(Modifier.height(EBookTheme.spacing.xs))
            Text(label, fontSize = 13.sp, color = EBookTheme.colors.textSecondary)
        }
    }
}

private fun formatNumber(n: Long): String = when {
    // ≥8000 万改用「亿」作单位，精确到三位小数
    n >= 80_000_000 -> String.format(Locale.US, "%.3f亿", n / 100_000_000.0)
    n >= 10_000 -> "${n / 10_000}.${(n % 10_000) / 1_000}万"
    else -> "$n"
}
