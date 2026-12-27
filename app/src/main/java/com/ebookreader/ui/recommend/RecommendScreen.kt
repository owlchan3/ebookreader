package com.ebookreader.ui.recommend

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.ebookreader.ui.common.ArcaneIcons
import com.ebookreader.ui.common.BookCover
import com.ebookreader.ui.common.EditorialTopBar
import com.ebookreader.ui.common.PaperSkeletonBox
import com.ebookreader.ui.common.archivalPaperBackground
import com.ebookreader.ui.theme.EBookTheme

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RecommendScreen(
    onBookClick: (Long) -> Unit,
    viewModel: RecommendViewModel = viewModel(),
) {
    val uiState by viewModel.uiState.collectAsState()
    val isRefreshing by viewModel.isRefreshing.collectAsState()
    val context = LocalContext.current

    Scaffold(
        modifier = Modifier.archivalPaperBackground(EBookTheme.colors.background),
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        containerColor = androidx.compose.ui.graphics.Color.Transparent,
        topBar = {
            EditorialTopBar(
                title = "推荐",
                archiveCode = "CURATION",
                actions = {
                    IconButton(onClick = { viewModel.refresh() }) {
                        Icon(ArcaneIcons.RefreshCycle, "刷新", Modifier.size(20.dp))
                    }
                },
            )
        },
    ) { padding ->
        PullToRefreshBox(
            isRefreshing = isRefreshing,
            onRefresh = { viewModel.refresh() },
            modifier = Modifier.fillMaxSize().padding(padding),
        ) {
            when (val state = uiState) {
                is RecommendViewModel.UiState.Loading -> {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        items(4) {
                            Card(
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(EBookTheme.radius.card),
                                colors = CardDefaults.cardColors(containerColor = EBookTheme.colors.surfacePrimary),
                                border = BorderStroke(0.6.dp, EBookTheme.colors.divider),
                                elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
                            ) {
                                Row(Modifier.fillMaxWidth().padding(EBookTheme.spacing.md)) {
                                    PaperSkeletonBox(
                                        modifier = Modifier.width(68.dp).aspectRatio(0.72f),
                                        cornerRadius = EBookTheme.radius.bookCover,
                                    )
                                    Spacer(Modifier.width(EBookTheme.spacing.md))
                                    Column(
                                        modifier = Modifier.weight(1f),
                                        verticalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        PaperSkeletonBox(Modifier.fillMaxWidth(0.65f).height(16.dp), cornerRadius = 4.dp)
                                        PaperSkeletonBox(Modifier.fillMaxWidth(0.38f).height(12.dp), cornerRadius = 4.dp)
                                        PaperSkeletonBox(Modifier.fillMaxWidth(0.88f).height(12.dp), cornerRadius = 4.dp)
                                        PaperSkeletonBox(Modifier.fillMaxWidth(0.72f).height(12.dp), cornerRadius = 4.dp)
                                    }
                                }
                            }
                        }
                    }
                }
                is RecommendViewModel.UiState.Error -> {
                    Box(Modifier.fillMaxSize()) {
                        Column(
                            Modifier.align(Alignment.Center),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Text("加载失败", color = EBookTheme.colors.textSecondary)
                            Spacer(Modifier.height(8.dp))
                            TextButton(onClick = { viewModel.refresh() }) { Text("重试") }
                        }
                    }
                }
                is RecommendViewModel.UiState.Loaded -> {
                    if (state.items.isEmpty()) {
                        Box(Modifier.fillMaxSize()) {
                            Column(
                                Modifier.align(Alignment.Center),
                                horizontalAlignment = Alignment.CenterHorizontally,
                            ) {
                                Icon(ArcaneIcons.AstrolabeCompass, null, Modifier.size(52.dp),
                                    tint = EBookTheme.colors.accent.copy(alpha = 0.5f))
                                Spacer(Modifier.height(12.dp))
                                Text("暂无推荐", style = EBookTheme.typography.sectionTitle, color = EBookTheme.colors.textSecondary)
                                Text("多读几本书或添加标签后，推荐会更准",
                                    fontSize = 12.sp, color = EBookTheme.colors.textTertiary)
                            }
                        }
                    } else {
                        LazyColumn(
                            Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(16.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            items(state.items, key = { it.dismissKey }) { item ->
                                RecommendCard(
                                    item = item,
                                    onDismiss = { viewModel.dismiss(item.dismissKey) },
                                    onClick = {
                                        if (item.isLocal) {
                                            onBookClick(item.bookId)
                                        } else {
                                            item.link?.let { url ->
                                                try {
                                                    context.startActivity(
                                                        Intent(Intent.ACTION_VIEW, Uri.parse(url))
                                                    )
                                                } catch (_: Exception) { }
                                            }
                                        }
                                    },
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun RecommendCard(
    item: RecommendationItem,
    onDismiss: () -> Unit,
    onClick: () -> Unit,
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(EBookTheme.radius.card),
        colors = CardDefaults.cardColors(containerColor = EBookTheme.colors.surfacePrimary),
        border = BorderStroke(0.6.dp, EBookTheme.colors.divider),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
    ) {
        Row(Modifier.fillMaxWidth().clickable { onClick() }.padding(EBookTheme.spacing.md)) {
            BookCover(
                title = item.title,
                author = item.author,
                coverModel = item.cover,
                elevation = 2.dp,
                modifier = Modifier.width(68.dp).aspectRatio(0.72f),
            )
            Spacer(Modifier.width(EBookTheme.spacing.md))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.Top) {
                    Text(
                        item.title,
                        fontWeight = FontWeight.SemiBold,
                        color = EBookTheme.colors.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        if (item.isLocal) "本地" else item.source.ifBlank { "联网" },
                        fontSize = 11.sp,
                        color = EBookTheme.colors.accent,
                        modifier = Modifier.padding(start = 6.dp),
                    )
                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier.size(28.dp),
                    ) {
                        Icon(ArcaneIcons.CloseCross, "不感兴趣", Modifier.size(15.dp),
                            tint = EBookTheme.colors.textTertiary)
                    }
                }
                if (item.author.isNotBlank()) {
                    Text(item.author, fontSize = 13.sp,
                        color = EBookTheme.colors.textSecondary, maxLines = 1)
                }
                if (item.reason.isNotBlank()) {
                    Spacer(Modifier.height(4.dp))
                    Text(item.reason, fontSize = 12.sp,
                        color = EBookTheme.colors.accent, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                if (item.description.isNotBlank()) {
                    Spacer(Modifier.height(4.dp))
                    Text(item.description, fontSize = 12.sp,
                        color = EBookTheme.colors.textTertiary,
                        maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}
