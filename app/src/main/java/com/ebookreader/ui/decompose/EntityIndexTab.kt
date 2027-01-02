package com.ebookreader.ui.decompose

import androidx.compose.foundation.Canvas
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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ebookreader.domain.decompose.EntityGraphEngine
import com.ebookreader.domain.model.BookDecomposition
import com.ebookreader.domain.model.ChapterEntityLedger
import com.ebookreader.domain.model.EntityNetwork
import com.ebookreader.ui.common.AppTextField
import com.ebookreader.ui.common.ArcaneDivider
import com.ebookreader.ui.common.ArcaneIcons
import com.ebookreader.ui.common.LiquidFillChip
import com.ebookreader.ui.common.VerticalScrollbar
import com.ebookreader.ui.common.computeLazyListScrollFraction
import com.ebookreader.ui.common.scrollLazyListToFraction
import com.ebookreader.ui.theme.EBookTheme
import kotlinx.coroutines.launch

@Immutable
private data class IndexedEntityItem(
    val name: String,
    val aliases: List<String>,
    val category: String,
    val categoryLabel: String,
    val summary: String,
    val chapterCount: Int,
    val importance: Float,
    val presence: EntityGraphEngine.PresenceHistogram,
    val relations: List<Pair<String, EntityGraphEngine.MergedRelationEdge>>,
    val occurrences: List<ChapterEntityLedger>,
)

/**
 * 「索引」视图：
 * 汇总全书人物、组织、核心概念与定理机制，自动归并别称，附全书章节出场分布条、直接关系标签与逐章行动/原文记录。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun EntityIndexTab(
    decomposition: BookDecomposition,
    entityLedger: List<ChapterEntityLedger>,
    initialQuery: String = "",
    onConsumedInitialQuery: () -> Unit = {},
    onJumpToChapter: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = EBookTheme.colors
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()

    var searchQuery by remember(decomposition.id) { mutableStateOf("") }
    var selectedCategory by remember(decomposition.id) { mutableStateOf("all") }
    var expandedNames by remember(decomposition.id) { mutableStateOf(emptySet<String>()) }

    LaunchedEffect(initialQuery) {
        if (initialQuery.isNotBlank()) {
            searchQuery = initialQuery
            selectedCategory = "all"
            expandedNames = expandedNames + initialQuery
            onConsumedInitialQuery()
        }
    }

    val allItems: List<IndexedEntityItem> = remember(decomposition, entityLedger) {
        buildIndexedEntities(decomposition, entityLedger)
    }

    val categoryOptions = remember(allItems) {
        val counts = allItems.groupingBy { it.category }.eachCount()
        val ordered = listOf("character", "faction", "concept", "formula", "event", "location")
        ordered.filter { (counts[it] ?: 0) > 0 }.map { cat ->
            Triple(cat, AnalysisThemePalette.entityCategoryLabel(cat), counts[cat] ?: 0)
        }
    }

    val filteredItems = remember(allItems, searchQuery, selectedCategory) {
        val q = searchQuery.trim()
        allItems.filter { item ->
            val catOk = selectedCategory == "all" || item.category == selectedCategory
            val qOk = q.isEmpty() ||
                item.name.contains(q, ignoreCase = true) ||
                item.aliases.any { it.contains(q, ignoreCase = true) } ||
                item.summary.contains(q, ignoreCase = true) ||
                item.occurrences.any {
                    it.roleOrAction.contains(q, ignoreCase = true) ||
                        it.quoteSnippet.contains(q, ignoreCase = true) ||
                        it.chapterTitle.contains(q, ignoreCase = true)
                }
            catOk && qOk
        }
    }

    if (allItems.isEmpty()) {
        Box(
            modifier = modifier
                .fillMaxSize()
                .padding(horizontal = 32.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = "当前为快速概览记录，未逐章建立人物与术语索引。可在右上角新建「通读」或「细读」分析。",
                fontSize = 14.sp,
                lineHeight = 22.sp,
                color = colors.textSecondary,
            )
        }
        return
    }

    Column(modifier = modifier.fillMaxSize()) {
        AppTextField(
            value = searchQuery,
            onValueChange = { searchQuery = it },
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = EBookTheme.spacing.lg, vertical = 6.dp),
            placeholder = { Text("查找人物、别称、概念或章节记录…", fontSize = 13.sp) },
            leadingIcon = { Icon(ArcaneIcons.SearchLens, null, Modifier.size(18.dp)) },
            trailingIcon = if (searchQuery.isNotEmpty()) {
                {
                    Icon(
                        imageVector = ArcaneIcons.CloseCross,
                        contentDescription = "清除",
                        modifier = Modifier
                            .size(17.dp)
                            .clickable { searchQuery = "" },
                    )
                }
            } else null,
            singleLine = true,
        )

        if (categoryOptions.size > 1) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = EBookTheme.spacing.lg, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                LiquidFillChip(
                    label = "全部 (${allItems.size})",
                    selected = selectedCategory == "all",
                    onClick = { selectedCategory = "all" },
                    unselectedContainerColor = colors.surfacePrimary,
                    selectedContainerColor = colors.accentContainer,
                    unselectedLabelColor = colors.textSecondary,
                    selectedLabelColor = colors.onAccentContainer,
                    minHeight = 28.dp,
                    horizontalPadding = 11.dp,
                )
                categoryOptions.forEach { (cat, label, count) ->
                    LiquidFillChip(
                        label = "$label ($count)",
                        selected = selectedCategory == cat,
                        onClick = { selectedCategory = cat },
                        unselectedContainerColor = colors.surfacePrimary,
                        selectedContainerColor = colors.accentContainer,
                        unselectedLabelColor = colors.textSecondary,
                        selectedLabelColor = colors.onAccentContainer,
                        minHeight = 28.dp,
                        horizontalPadding = 11.dp,
                    )
                }
            }
        }

        Spacer(Modifier.height(4.dp))
        ArcaneDivider()

        Box(Modifier.weight(1f).fillMaxWidth()) {
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(
                    start = EBookTheme.spacing.lg,
                    end = EBookTheme.spacing.lg + 6.dp,
                    top = 12.dp,
                    bottom = 60.dp,
                ),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                itemsIndexed(filteredItems, key = { _, it -> it.name }) { idx, item ->
                    val expanded = item.name in expandedNames
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(7.dp),
                    ) {
                        if (idx > 0) {
                            ArcaneDivider()
                            Spacer(Modifier.height(6.dp))
                        }

                        // 1. 名称、别称与出场章数
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    expandedNames = if (expanded) expandedNames - item.name else expandedNames + item.name
                                },
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = item.name,
                                fontFamily = EBookTheme.typography.bookTitleFamily,
                                fontSize = 16.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = colors.textPrimary,
                            )
                            if (item.aliases.isNotEmpty()) {
                                Text(
                                    text = "（又名：${item.aliases.take(3).joinToString("、")}）",
                                    fontSize = 12.sp,
                                    color = colors.textTertiary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f),
                                )
                            } else {
                                Spacer(Modifier.weight(1f))
                            }
                            Text(
                                text = "${item.categoryLabel} · ${item.chapterCount} 章",
                                style = EBookTheme.typography.numericCaption,
                                color = colors.textSecondary,
                            )
                        }

                        // 2. 全书章节分布频谱条（28 段）
                        if (decomposition.chapters.size >= 3) {
                            PresenceSparkline(
                                buckets = item.presence.buckets,
                                activeColor = colors.accent,
                                inactiveColor = colors.divider,
                            )
                        }

                        // 3. 概括说明
                        if (item.summary.isNotBlank()) {
                            Text(
                                text = item.summary,
                                fontSize = 13.5.sp,
                                lineHeight = 20.sp,
                                color = colors.textSecondary,
                            )
                        }

                        // 4. 关联人物/概念胶囊（点击可直达对方词条）
                        if (item.relations.isNotEmpty()) {
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                item.relations.take(5).forEach { (otherName, edge) ->
                                    val relColor = AnalysisThemePalette.relationColor(edge.kind, colors)
                                    val tagText = "$otherName · ${edge.latestLabel}" +
                                        if (edge.changedAcrossChapters) " ↻" else ""
                                    Text(
                                        text = tagText,
                                        fontSize = 11.5.sp,
                                        color = relColor,
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(EBookTheme.radius.small))
                                            .background(colors.surfacePrimary)
                                            .clickable {
                                                searchQuery = otherName
                                                selectedCategory = "all"
                                            }
                                            .padding(horizontal = 8.dp, vertical = 3.dp),
                                    )
                                }
                            }
                        }

                        // 5. 逐章记录展开/收起
                        if (item.occurrences.isNotEmpty()) {
                            Text(
                                text = if (expanded) "收起各章记录" else "查看各章记录（${item.occurrences.size} 条）",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium,
                                color = colors.accent,
                                modifier = Modifier.clickable {
                                    expandedNames = if (expanded) expandedNames - item.name else expandedNames + item.name
                                },
                            )

                            if (expanded) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(top = 4.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    item.occurrences.forEach { occ ->
                                        val cleanCh = occ.chapterTitle.replace(Regex("""（#\d+）$"""), "")
                                        Column(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clip(RoundedCornerShape(EBookTheme.radius.small))
                                                .background(colors.surfacePrimary)
                                                .padding(horizontal = 12.dp, vertical = 8.dp),
                                            verticalArrangement = Arrangement.spacedBy(3.dp),
                                        ) {
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.SpaceBetween,
                                                verticalAlignment = Alignment.CenterVertically,
                                            ) {
                                                Text(
                                                    text = "《$cleanCh》",
                                                    fontSize = 12.5.sp,
                                                    fontWeight = FontWeight.Medium,
                                                    color = colors.accent,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                    modifier = Modifier
                                                        .weight(1f)
                                                        .clickable { onJumpToChapter(cleanCh) },
                                                )
                                                Text(
                                                    text = "阅读",
                                                    fontSize = 11.5.sp,
                                                    color = colors.textTertiary,
                                                    modifier = Modifier.clickable { onJumpToChapter(cleanCh) },
                                                )
                                            }
                                            if (occ.roleOrAction.isNotBlank()) {
                                                Text(
                                                    text = occ.roleOrAction,
                                                    fontSize = 13.sp,
                                                    lineHeight = 19.sp,
                                                    color = colors.textPrimary,
                                                )
                                            }
                                            if (occ.quoteSnippet.isNotBlank()) {
                                                Text(
                                                    text = "「${occ.quoteSnippet}」",
                                                    fontSize = 12.sp,
                                                    lineHeight = 18.sp,
                                                    color = colors.textSecondary,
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

            val fraction = computeLazyListScrollFraction(listState)
            VerticalScrollbar(
                fraction = fraction,
                onScrollFraction = { f -> scope.launch { scrollLazyListToFraction(listState, f) } },
                modifier = Modifier.align(Alignment.CenterEnd),
            )
        }
    }
}

@Composable
private fun PresenceSparkline(
    buckets: FloatArray,
    activeColor: androidx.compose.ui.graphics.Color,
    inactiveColor: androidx.compose.ui.graphics.Color,
) {
    Canvas(
        modifier = Modifier
            .fillMaxWidth()
            .height(13.dp),
    ) {
        if (buckets.isEmpty()) return@Canvas
        val gap = 2.dp.toPx()
        val barW = ((size.width - gap * (buckets.size - 1)) / buckets.size).coerceAtLeast(2f)
        for (i in buckets.indices) {
            val v = buckets[i]
            val x = i * (barW + gap)
            if (v > 0.01f) {
                val h = (size.height * v).coerceAtLeast(3.dp.toPx())
                drawRoundRect(
                    color = activeColor.copy(alpha = (0.45f + 0.55f * v).coerceIn(0.4f, 1f)),
                    topLeft = Offset(x, size.height - h),
                    size = Size(barW, h),
                    cornerRadius = CornerRadius(2f, 2f),
                )
            } else {
                val baseH = 2.dp.toPx()
                drawRoundRect(
                    color = inactiveColor,
                    topLeft = Offset(x, size.height - baseH),
                    size = Size(barW, baseH),
                    cornerRadius = CornerRadius(1f, 1f),
                )
            }
        }
    }
}

private fun buildIndexedEntities(
    decomposition: BookDecomposition,
    ledger: List<ChapterEntityLedger>,
): List<IndexedEntityItem> {
    val network: EntityNetwork = if (decomposition.extra.network.nodes.isNotEmpty()) {
        decomposition.extra.network
    } else {
        EntityGraphEngine.buildNetwork(ledger, emptyList(), maxNodes = 80)
    }
    if (network.nodes.isEmpty() && ledger.isEmpty()) return emptyList()

    val (_, mergedEdges) = EntityGraphEngine.sliceUpToChapter(network)
    val aliasToCanonical = HashMap<String, String>()
    for (node in network.nodes) {
        aliasToCanonical[node.name.lowercase()] = node.name
        node.aliases.forEach { aka -> aliasToCanonical[aka.lowercase()] = node.name }
    }

    val ledgerByCanonical = ledger.groupBy { row ->
        val raw = row.entityName.trim()
        aliasToCanonical[raw.lowercase()] ?: raw
    }
    val nodeByName = network.nodes.associateBy { it.name }
    val allNames = LinkedHashSet<String>().apply {
        network.nodes.forEach { add(it.name) }
        ledgerByCanonical.keys.filter { it.length >= 2 }.forEach { add(it) }
    }
    val totalChapters = decomposition.chapters.size.coerceAtLeast(1)

    return allNames.mapNotNull { name ->
        val node = nodeByName[name]
        val occs = ledgerByCanonical[name].orEmpty().sortedBy { it.chapterIndex }
        if (node == null && occs.isEmpty()) return@mapNotNull null

        val cat = node?.category
            ?: occs.groupingBy { it.entityType.trim().lowercase() }.eachCount().maxByOrNull { it.value }?.key
            ?: "character"
        val chCount = occs.map { it.chapterIndex }.distinct().size.takeIf { it > 0 }
            ?: node?.chapterCount ?: 1
        val summary = node?.summary?.takeIf { it.isNotBlank() }
            ?: occs.firstOrNull()?.roleOrAction.orEmpty()

        val rels = mergedEdges
            .filter { it.sourceId == name || it.targetId == name }
            .sortedByDescending { (if (it.changedAcrossChapters) 10 else 0) + it.totalWeight }
            .map { e -> (if (e.sourceId == name) e.targetId else e.sourceId) to e }

        val hist = EntityGraphEngine.computePresence(occs, totalChapters = totalChapters, bucketCount = 28)
        IndexedEntityItem(
            name = name,
            aliases = node?.aliases.orEmpty(),
            category = cat,
            categoryLabel = AnalysisThemePalette.entityCategoryLabel(cat),
            summary = summary,
            chapterCount = chCount,
            importance = node?.importance ?: (chCount.toFloat() / totalChapters).coerceIn(0.05f, 0.7f),
            presence = hist,
            relations = rels,
            occurrences = occs,
        )
    }.sortedWith(
        compareByDescending<IndexedEntityItem> { it.importance }
            .thenByDescending { it.chapterCount },
    )
}
