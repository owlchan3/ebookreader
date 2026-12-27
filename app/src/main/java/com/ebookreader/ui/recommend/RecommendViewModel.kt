package com.ebookreader.ui.recommend

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.ebookreader.data.network.ApiKeyManager
import com.ebookreader.data.network.OnlineBook
import com.ebookreader.data.network.OnlineSourceHub
import com.ebookreader.di.Injector
import com.ebookreader.domain.model.Book
import com.ebookreader.domain.repository.BookRepository
import com.ebookreader.domain.repository.KeywordRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlin.random.Random

/** 一条推荐（本地书或联网书，统一卡片展示）。 */
data class RecommendationItem(
    val isLocal: Boolean,
    val bookId: Long = 0,
    val title: String,
    val author: String,
    val cover: String?,        // 本地封面路径 或 联网封面 URL
    val description: String,
    val reason: String,
    val source: String = "",    // 联网推荐来源（豆瓣/起点/…）；本地为空
    val link: String?,         // 联网详情页链接
    val dismissKey: String,
    val score: Double = 0.0,   // 推荐得分
    val tags: List<String> = emptyList(),          // 书目关联标签（供负反馈衰减与多样性重排）
    val matchedGenres: List<String> = emptyList(), // 触发本次推荐的题材/关键词
)

class RecommendViewModel(application: Application) : AndroidViewModel(application) {

    private val bookRepository: BookRepository = Injector.bookRepository()
    private val keywordRepository: KeywordRepository = Injector.keywordRepository()
    private val keywordExtractor = Injector.keywordExtractor()
    private val apiKeyManager: ApiKeyManager = Injector.apiKeyManager()
    private val tagRepository = Injector.tagRepository()
    private val bookVectorStore = Injector.bookVectorStore()

    sealed class UiState {
        object Loading : UiState()
        data class Loaded(val items: List<RecommendationItem>) : UiState()
        object Error : UiState()
    }

    private val _uiState = MutableStateFlow<UiState>(UiState.Loading)
    val uiState: StateFlow<UiState> = _uiState.asStateFlow()

    private val _isRefreshing = MutableStateFlow(false)
    val isRefreshing: StateFlow<Boolean> = _isRefreshing.asStateFlow()

    companion object {
        /** 单批本地目标数（匹配 8 + 未读探索 2），配合联网 18 本合计约 24~28 本。 */
        private const val LOCAL_BATCH_TARGET = 10
        private const val LOCAL_SCORED_TARGET = 8
        private const val ONLINE_BATCH_TARGET = 18
        private const val ONLINE_QUERY_COUNT = 3
    }

    init {
        refresh()
    }

    fun refresh() {
        viewModelScope.launch {
            _isRefreshing.value = true
            val hadContent = _uiState.value is UiState.Loaded
            if (!hadContent) _uiState.value = UiState.Loading
            try {
                // Phase 1（< 150ms）：本地画像 + 已有磁盘缓存向量 + 本地批量，首次进入立即出结果，不干等网络与 ONNX 编码
                val phase1 = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
                    val nowMs = System.currentTimeMillis()
                    val books = bookRepository.getAllBooks().first()
                    val allKeywords = keywordRepository.getAllKeywordsByBook()
                    val allBookTags = runCatching { tagRepository.getAllBookTags() }.getOrDefault(emptyMap())
                    val cooccurrenceIndex = RecommendationScorer.buildCooccurrenceIndex(allKeywords)

                    val preferredGenres = apiKeyManager.getPreferredGenres()
                    val rawNegAuthors = apiKeyManager.getNegativeAuthorPenalties()
                    val rawNegTags = apiKeyManager.getNegativeTagPenalties()
                    val builtProfile = UserPreferenceProfileBuilder.build(
                        books = books,
                        allKeywords = allKeywords,
                        allBookTags = allBookTags,
                        preferredGenres = preferredGenres,
                        cooccurrenceIndex = cooccurrenceIndex,
                        rawAuthorPenalties = rawNegAuthors,
                        rawTagPenalties = rawNegTags,
                        nowMs = nowMs,
                    )
                    val dismissed = apiKeyManager.getDismissedRecommendations()
                    val exposureHistory = apiKeyManager.getRecommendationExposureHistory(nowMs)

                    // 仅瞬时读取已缓存的磁盘向量（< 5ms），绝不在刷新主路径同步跑 ONNX 编码；缺失向量放到后台静默补算
                    val liveIds = books.map { it.id }.toSet()
                    val bookVectors = bookVectorStore.getCachedVectors(liveIds)
                    if (bookVectors.size < books.size) {
                        val affinityScores = builtProfile.bookAffinities.mapValues { it.value.affinity }
                        Injector.ioScope().launch {
                            runCatching {
                                bookVectorStore.ensureVectors(
                                    books = books,
                                    allBookTags = allBookTags,
                                    allKeywords = allKeywords,
                                    affinities = affinityScores,
                                    maxSyncEncode = 32,
                                )
                            }
                        }
                    }

                    val topWeightedVectors = builtProfile.bookAffinities.values
                        .sortedByDescending { it.affinity }
                        .take(25)
                        .mapNotNull { info ->
                            val v = bookVectors[info.book.id] ?: return@mapNotNull null
                            if (info.affinity > 0.0) v to info.affinity else null
                        }
                    val interestClusters = SemanticInterestClusterer.buildInterestClusters(
                        weightedVectors = topWeightedVectors,
                        maxClusters = 3,
                    )

                    val localCandidates = recommendLocal(
                        builtProfile = builtProfile,
                        books = books,
                        allKeywords = allKeywords,
                        cooccurrenceIndex = cooccurrenceIndex,
                        bookVectors = bookVectors,
                        interestClusters = interestClusters,
                        exposureHistory = exposureHistory,
                        nowMs = nowMs,
                    )
                    val randomCandidates = recommendRandom(books, builtProfile, exposureHistory, nowMs)

                    // 本地：MMR 去重取 8 本高分匹配 + 2 本未读探索（合计最多 10 本，曝光过的书自动降权轮换）
                    val localFiltered = localCandidates.filter { it.dismissKey !in dismissed }
                    val localScored = RecommendationRanker.rerankWithMmr(
                        candidates = localFiltered,
                        targetCount = LOCAL_SCORED_TARGET,
                        maxPerAuthor = 2,
                        maxPerSource = LOCAL_SCORED_TARGET,
                        explorationSlots = 1,
                    )
                    val usedLocalKeys = localScored.map { it.dismissKey }.toSet()
                    val localExplore = randomCandidates
                        .filter { it.dismissKey !in dismissed && it.dismissKey !in usedLocalKeys }
                        .take((LOCAL_BATCH_TARGET - localScored.size).coerceAtLeast(0))
                    val local = localScored + localExplore

                    Triple(
                        Pair(local, builtProfile),
                        Triple(books, dismissed, exposureHistory),
                        nowMs,
                    )
                }

                val (local, builtProfile) = phase1.first
                val (books, dismissed, exposureHistory) = phase1.second
                val nowMs = phase1.third

                // 首屏尚无内容时，先秒出本地批次，消除长时间空白骨架屏
                if (!hadContent && local.isNotEmpty()) {
                    _uiState.value = UiState.Loaded(local)
                }

                // Phase 2（单批精简并行 ~1.5~2.8s）：一次只拉取一批，按曝光降权恢复 + MMR 精选 18 本并交错合并至 ~24~28 本
                val finalItems = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
                    val onlineCandidates = recommendOnline(builtProfile, books, local, exposureHistory, nowMs)
                        .filter { it.dismissKey !in dismissed }
                    val online = RecommendationRanker.rerankWithMmr(
                        candidates = onlineCandidates,
                        targetCount = ONLINE_BATCH_TARGET,
                        maxPerAuthor = 2,
                        maxPerSource = 5,
                        explorationSlots = 3,
                    )
                    val result = RecommendationRanker.interleaveLocalAndOnline(local, online)

                    // 统一记录本地 + 联网已展示书目时间戳，被推荐后立即降权并随时间逐渐恢复
                    val shownKeys = buildList(result.size) {
                        for (item in result) {
                            if (item.isLocal) add(item.dismissKey)
                            else add(RecommendationRanker.dedupeKey(item.title, item.author))
                        }
                    }
                    apiKeyManager.recordRecommendationExposures(shownKeys, nowMs)
                    result
                }
                _uiState.value = UiState.Loaded(finalItems)
            } catch (_: Exception) {
                if (!hadContent && _uiState.value !is UiState.Loaded) _uiState.value = UiState.Error
            }
            _isRefreshing.value = false
        }
    }

    fun dismiss(item: RecommendationItem) {
        apiKeyManager.addDismissedRecommendation(item.dismissKey)
        val feedbackTags = (item.matchedGenres + item.tags).distinct()
        apiKeyManager.recordNegativeFeedback(item.author, feedbackTags)
        val current = (_uiState.value as? UiState.Loaded)?.items ?: return
        _uiState.value = UiState.Loaded(current.filter { it.dismissKey != item.dismissKey })
    }

    // ── 本地推荐：按喜爱度加权抽种子 + 钟形词频 + 四路融合 ──────────

    private suspend fun recommendLocal(
        builtProfile: BuiltUserProfile,
        books: List<Book>,
        allKeywords: Map<Long, List<com.ebookreader.domain.model.Keyword>>,
        cooccurrenceIndex: Map<String, Set<Long>>,
        bookVectors: Map<Long, FloatArray> = emptyMap(),
        interestClusters: List<InterestCluster> = emptyList(),
        exposureHistory: Map<String, Long> = emptyMap(),
        nowMs: Long = System.currentTimeMillis(),
    ): List<RecommendationItem> {
        if (books.size <= 1) return emptyList()
        val totalKeywordBooks = allKeywords.size
        val df = HashMap<String, Int>()
        for ((_, kws) in allKeywords) for (kw in kws) {
            df[kw.keyword] = (df[kw.keyword] ?: 0) + 1
        }

        data class Cand(
            val book: Book,
            val affinity: Double,
            val customTags: Set<String>,
            val isReadOrFinished: Boolean,
            val weightedKw: Map<String, Double>,
            val metaWords: Set<String>,
        )
        val all = books.map { b ->
            val info = builtProfile.bookAffinities[b.id]
            val kws = allKeywords[b.id].orEmpty().associate { kw ->
                kw.keyword to (kw.weight.toDouble() * RecommendationScorer.collectionWeight(df[kw.keyword] ?: 1, totalKeywordBooks))
            }
            val metaWords = (keywordExtractor.extractTitleKeywords(b.title) +
                keywordExtractor.extractTitleKeywords(b.description.take(200))).toSet()
            val finished = (info?.isRead == true) || (b.totalPages > 0 && b.currentPage.toDouble() / b.totalPages >= 0.95)
            Cand(
                book = b,
                affinity = info?.affinity ?: 0.0,
                customTags = info?.customTags ?: emptySet(),
                isReadOrFinished = finished,
                weightedKw = kws,
                metaWords = metaWords,
            )
        }
        // 至少有标签、关键词或书名/简介信号的书可作为种子候选
        val seedCandidates = all.filter { it.weightedKw.isNotEmpty() || it.customTags.isNotEmpty() || it.metaWords.isNotEmpty() }
        if (seedCandidates.isEmpty()) return emptyList()

        // 1. 按喜爱度 affinity^0.75 加权抽 5 本作种子书；近 3 天当过种子的书降权至 0.35
        val recentSeeds = apiKeyManager.getRecentSeeds()
        val threeDaysAgo = System.currentTimeMillis() - 3L * 24 * 3600 * 1000
        val seedCount = minOf(seedCandidates.size, 5)
        val seedPool = seedCandidates.map { c ->
            val baseW = if (c.affinity > 0.0) Math.pow(c.affinity, 0.75) else 0.15
            val recencyDecay = if ((recentSeeds[c.book.id] ?: 0L) >= threeDaysAgo) 0.35 else 1.0
            c to (baseW * recencyDecay)
        }
        val seeds = weightedRandomPick(seedPool, seedCount)
        apiKeyManager.recordSeeds(seeds.map { it.book.id })
        val seedIds = seeds.map { it.book.id }.toSet()

        // 2. 聚合种子池（按种子自身 affinity 加权）：标签池 + 关键词池（含共现扩展）+ 作者池 + 书名简介词池
        val seedTagW = mutableMapOf<String, Double>()
        val seedKwW = mutableMapOf<String, Double>()
        val seedAuthors = mutableSetOf<String>()
        val seedMetaWords = mutableSetOf<String>()
        for (s in seeds) {
            val sw = s.affinity.coerceAtLeast(0.5)
            for (tag in s.customTags) {
                seedTagW[tag] = (seedTagW[tag] ?: 0.0) + sw
            }
            for ((kw, w) in s.weightedKw) {
                seedKwW[kw] = (seedKwW[kw] ?: 0.0) + sw * w
            }
            val author = s.book.author.trim()
            if (author.isNotBlank() && author != "未知作者") seedAuthors.add(author)
            seedMetaWords.addAll(s.metaWords)
        }
        val expandedSeedKw = RecommendationScorer.expandByCooccurrence(
            seed = seedKwW,
            index = cooccurrenceIndex,
            totalBooks = totalKeywordBooks,
        )

        // 3. 四路融合打分 + Stage R3 多兴趣簇语义加权（向量不可用时自动零损耗回退）
        val scored = mutableListOf<RecommendationItem>()
        for (c in all) {
            val fused = RecommendationScorer.scoreLocalFusion(
                seedTagWeights = seedTagW,
                seedKeywordWeights = expandedSeedKw,
                seedAuthors = seedAuthors,
                seedMetaWords = seedMetaWords,
                candTags = c.customTags,
                candKeywords = c.weightedKw,
                candAuthor = c.book.author,
                candMetaWords = c.metaWords,
                isReadOrFinished = c.isReadOrFinished,
                isSeedBook = c.book.id in seedIds,
                profile = builtProfile.scorerProfile,
            )
            val candVec = bookVectors[c.book.id]
            val semanticSim = if (candVec != null && interestClusters.isNotEmpty()) {
                SemanticInterestClusterer.scoreAgainstClusters(candVec, interestClusters)
            } else 0.0

            val readMul = if (c.isReadOrFinished) 0.35 else 1.25
            val seedMul = if (c.book.id in seedIds) 0.2 else 1.0
            val semanticTerm = semanticSim * readMul * seedMul

            val baseScore = when {
                interestClusters.isNotEmpty() && candVec != null && fused.score > 0.0 ->
                    0.72 * fused.score + 0.28 * semanticTerm
                interestClusters.isNotEmpty() && semanticSim >= 0.55 ->
                    0.50 * semanticTerm
                else -> fused.score
            }
            // 曝光降权 + 随时间逐渐恢复：刚推荐过的本地书权重降至 0.12，确保连续刷新换新书
            val dismissKey = "book:${c.book.id}"
            val exposureMul = RecommendationRanker.exposureRecoveryFactor(exposureHistory[dismissKey], nowMs)
            val finalScore = baseScore * exposureMul
            if (finalScore <= 0.0) continue
            val finalReason = when {
                fused.score <= 0.0 && semanticSim >= 0.55 -> "语义风格相似"
                semanticSim >= 0.70 && !fused.reason.contains("语义") -> "${fused.reason} · 语义契合"
                else -> fused.reason
            }
            scored.add(
                RecommendationItem(
                    isLocal = true,
                    bookId = c.book.id,
                    title = c.book.title,
                    author = c.book.author,
                    cover = c.book.coverPath,
                    description = c.book.description,
                    reason = finalReason,
                    link = null,
                    dismissKey = dismissKey,
                    score = finalScore,
                    tags = c.customTags.toList(),
                    matchedGenres = fused.matchedTags,
                )
            )
        }
        return scored.sortedByDescending { it.score }.take(24)
    }

    // ── 本地随机探索：从未读完的书里按曝光恢复权重抽样 ──────────

    private fun recommendRandom(
        books: List<Book>,
        builtProfile: BuiltUserProfile,
        exposureHistory: Map<String, Long>,
        nowMs: Long,
    ): List<RecommendationItem> {
        val unread = books.filter { b ->
            val info = builtProfile.bookAffinities[b.id]
            val isRead = info?.isRead == true
            !isRead && !(b.totalPages > 0 && b.currentPage >= b.totalPages)
        }
        val weighted = unread.map { book ->
            val factor = RecommendationRanker.exposureRecoveryFactor(exposureHistory["book:${book.id}"], nowMs)
            book to factor
        }
        return weightedRandomPick(weighted, minOf(12, weighted.size)).map { book ->
            val customTags = builtProfile.bookAffinities[book.id]?.customTags?.toList().orEmpty()
            RecommendationItem(
                isLocal = true,
                bookId = book.id,
                title = book.title,
                author = book.author,
                cover = book.coverPath,
                description = book.description,
                reason = "书库探索",
                link = null,
                dismissKey = "book:${book.id}",
                tags = customTags,
            )
        }
    }

    // ── 联网推荐：一次只拉一批精简并发 + 跨源去重合并 + 源内校准 + 曝光降权恢复 ──────────

    private suspend fun recommendOnline(
        builtProfile: BuiltUserProfile,
        books: List<Book>,
        local: List<RecommendationItem>,
        exposureHistory: Map<String, Long>,
        nowMs: Long,
    ): List<RecommendationItem> {
        val profile = builtProfile.scorerProfile

        // 高喜爱度书名题材词兜底（仅当书库无标签无关键词时生效）
        val fallbackTitleWeights = mutableMapOf<String, Double>()
        val highAffinityBooks = books.sortedByDescending { builtProfile.bookAffinities[it.id]?.affinity ?: 0.0 }.take(20)
        for (book in highAffinityBooks) {
            val aff = (builtProfile.bookAffinities[book.id]?.affinity ?: 1.0).coerceAtLeast(0.5)
            for (kw in keywordExtractor.extractTitleKeywords(book.title)) {
                fallbackTitleWeights[kw] = (fallbackTitleWeights[kw] ?: 0.0) + aff
            }
        }
        val searchQueries = RecommendationRanker.generateSearchQueries(
            builtProfile = builtProfile,
            fallbackTitleKeywords = fallbackTitleWeights.entries.map { it.key to it.value },
            count = ONLINE_QUERY_COUNT,
        )
        val topSafeAuthor = profile.topAuthors.firstOrNull { RecommendationScorer.isSafeSearchAuthor(it) }

        val sourceHub = OnlineSourceHub(getApplication(), apiKeyManager)
        val fetched = sourceHub.fetchForQueries(searchQueries, topSafeAuthor)
        if (fetched.isEmpty()) return emptyList()

        // 按归一化书名+作者跨源合并去重，保留封面/简介/评分最全的版本，同时保留搜索上下文
        val contextByDedupeKey = LinkedHashMap<String, Triple<String?, String, Boolean>>()
        val toMerge = ArrayList<Pair<OnlineBook, Double>>(fetched.size)
        for (f in fetched) {
            if (!RecommendationScorer.qualityGatePass(f.book)) continue
            val dk = RecommendationRanker.dedupeKey(f.book.title, f.book.author)
            val prev = contextByDedupeKey[dk]
            if (prev == null || (prev.first == null && f.searchTag != null)) {
                contextByDedupeKey[dk] = Triple(f.searchTag, f.fallbackReason, f.requireStrictMatch)
            } else if (!f.requireStrictMatch && prev.third) {
                contextByDedupeKey[dk] = prev.copy(third = false)
            }
            toMerge.add(f.book to 0.0)
        }
        val mergedBooks = RecommendationRanker.mergeOnlineBooks(toMerge).map { it.first }

        // 排除书库已有的书（归一化书名+作者，避免把本地已导入书又作为联网书推荐）
        val ownedKeys = (books.map { RecommendationRanker.dedupeKey(it.title, it.author) } +
            local.map { RecommendationRanker.dedupeKey(it.title, it.author) }).toSet()

        val scoredCandidates = mutableListOf<RecommendationRanker.ScoredOnlineCandidate>()
        for (b in mergedBooks) {
            val dk = RecommendationRanker.dedupeKey(b.title, b.author)
            if (dk in ownedKeys) continue
            val (tag, fallbackReason, requireStrictMatch) = contextByDedupeKey[dk]
                ?: Triple(null, "精选推荐", false)
            val (rawRel, topGenre) = RecommendationScorer.scoreCandidate(
                title = b.title,
                description = b.description.orEmpty(),
                tags = b.tags,
                popularity = b.popularity,
                profile = profile,
                searchTag = tag,
                author = b.author,
            )
            // 仅对自带丰富 tags/简介的源强制字面命中；豆瓣/网文等弱元数据搜索源不再因字面缺词被误杀
            if (requireStrictMatch && topGenre == null) continue
            // 极度负面（被用户多次点不感兴趣）直接过滤
            if (rawRel < -1.2) continue

            val quality = RecommendationScorer.qualityScore(b)
            val reason = when {
                topGenre != null -> "「$topGenre」题材推荐"
                else -> fallbackReason
            }
            val descText = listOfNotNull(
                b.rating?.let { "评分 $it" },
                b.description,
            ).joinToString(" · ")
            scoredCandidates.add(
                RecommendationRanker.ScoredOnlineCandidate(
                    item = RecommendationItem(
                        isLocal = false,
                        title = b.title,
                        author = b.author,
                        cover = b.coverUrl,
                        description = descText,
                        reason = reason,
                        source = b.source,
                        link = b.link,
                        dismissKey = b.key,
                        score = rawRel + quality,
                        tags = b.tags,
                        matchedGenres = listOfNotNull(topGenre, tag).distinct(),
                    ),
                    rawRelevance = rawRel,
                    rawQuality = quality,
                    source = b.source,
                )
            )
        }

        // 跨源源内归一化校准 + 曝光降权逐渐恢复（刚推荐过的书乘 0.12，随 24~72h 平滑恢复）
        return RecommendationRanker.calibrateCrossSource(scoredCandidates)
            .map { item ->
                val dk = RecommendationRanker.dedupeKey(item.title, item.author)
                val exposureMul = RecommendationRanker.exposureRecoveryFactor(exposureHistory[dk], nowMs)
                item.copy(score = item.score * exposureMul)
            }
            .sortedByDescending { it.score }
            .take(60)
    }

    /** 按权重加权随机选取 count 个元素（泛型版，供种子书抽样等使用）。 */
    private fun <T> weightedRandomPick(items: List<Pair<T, Double>>, count: Int): List<T> {
        val remaining = items.filter { it.second > 0 }.toMutableList()
        val result = mutableListOf<T>()
        val random = Random
        while (result.size < count && remaining.isNotEmpty()) {
            val total = remaining.sumOf { it.second }
            var r = random.nextDouble() * total
            var idx = remaining.lastIndex
            for ((i, item) in remaining.withIndex()) {
                r -= item.second
                if (r <= 0) { idx = i; break }
            }
            result.add(remaining.removeAt(idx).first)
        }
        return result
    }

}
