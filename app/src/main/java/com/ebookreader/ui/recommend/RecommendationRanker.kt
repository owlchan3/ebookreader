package com.ebookreader.ui.recommend

import com.ebookreader.data.network.OnlineBook
import kotlin.random.Random

/**
 * Stage R2 推荐编排纯算法层（无 Android 依赖，供 JVM 单测直接验证）：
 * - 三路高质量 Query 生成（偏好题材 / 高喜爱度自定义标签 / 钟形核心题材词），避开负反馈词与系统标签；
 * - 跨源归一化书名+作者去重与元数据合并（取最优封面/简介/评分/标签）；
 * - 跨源分数校准（源内 Min-Max + 排名百分位归一化，消除单源尺度偏移）；
 * - MMR 多样性重排 + 同作者/同来源/连续题材约束 + 本地/联网交错混排与探索名额。
 */
object RecommendationRanker {

    /** 刚被推荐后的瞬时曝光降权底值（0.12 = 打 1.2 折，确保连续刷新换新书）。 */
    const val EXPOSURE_FLOOR = 0.12
    /** 曝光降权恢复一半所需小时数（24 小时恢复到 ~0.56，48 小时 ~0.82，72 小时 ~0.91）。 */
    const val EXPOSURE_HALF_RECOVERY_HOURS = 24.0
    /** 曝光记录保留上限（14 天后自动清理，此时已恢复至 99.6%+）。 */
    const val EXPOSURE_RETENTION_MS = 14L * 24 * 3600 * 1000

    /**
     * 曝光降权 + 平滑逐渐恢复系数（0.12 ~ 1.0）：
     * - 从未推荐过：返回 `1.0`；
     * - 刚被推荐（0h）：立即降至 `0.12`，压低反复刷出概率；
     * - 随时间按平滑 S 型曲线恢复：`0.12 + 0.88 * (h^2 / (h^2 + 24^2))`。
     */
    fun exposureRecoveryFactor(lastShownMs: Long?, nowMs: Long): Double {
        if (lastShownMs == null || lastShownMs <= 0L) return 1.0
        val hours = ((nowMs - lastShownMs).coerceAtLeast(0L)).toDouble() / 3_600_000.0
        val h2 = hours * hours
        val half2 = EXPOSURE_HALF_RECOVERY_HOURS * EXPOSURE_HALF_RECOVERY_HOURS
        return (EXPOSURE_FLOOR + (1.0 - EXPOSURE_FLOOR) * (h2 / (h2 + half2))).coerceIn(EXPOSURE_FLOOR, 1.0)
    }

    /** 纯 Kotlin 序列化曝光历史（`key\ttimestamp\n`，零 Android/org.json 依赖）。 */
    fun encodeExposureHistory(map: Map<String, Long>): String =
        map.entries.joinToString("\n") { (k, ts) ->
            val safeKey = k.replace("\t", " ").replace("\n", " ").trim()
            "$safeKey\t$ts"
        }

    fun decodeExposureHistory(raw: String?): Map<String, Long> {
        if (raw.isNullOrBlank()) return emptyMap()
        val out = LinkedHashMap<String, Long>()
        for (line in raw.lineSequence()) {
            if (line.isBlank()) continue
            val parts = line.split('\t')
            if (parts.size < 2) continue
            val key = parts[0].trim()
            val ts = parts[1].toLongOrNull() ?: continue
            if (key.isNotEmpty()) out[key] = ts
        }
        return out
    }

    /** 带来源上下文的待校准候选。 */
    data class ScoredOnlineCandidate(
        val item: RecommendationItem,
        val rawRelevance: Double,
        val rawQuality: Double,
        val source: String,
    )

    /** 归一化书名：去除全/半角括号备注、冒号副标题与冗余空白，用于跨源精准去重。 */
    fun normalizeTitle(title: String): String {
        val stripped = title
            .replace(Regex("[（(【\\[][^）)】\\]]*[）)】\\]]"), "")
            .substringBefore("：")
            .substringBefore(" :")
            .replace(Regex("[\\s·•・《》\"'“”‘’\\-—_]+"), "")
            .lowercase()
            .trim()
        return stripped.ifEmpty { title.trim().lowercase() }
    }

    /** 归一化作者名：去国籍前缀（如 `[美]`、`（日）`）与空白。 */
    fun normalizeAuthor(author: String): String {
        val stripped = author
            .replace(Regex("^[\\[【（(][^\\]】）)]+[\\]】）)]\\s*"), "")
            .replace(Regex("\\s+"), "")
            .lowercase()
            .trim()
        return if (stripped == "未知作者") "" else stripped
    }

    /** 跨源合并去重键：若作者有效则用 `normTitle|normAuthor`，否则用 `normTitle`。 */
    fun dedupeKey(title: String, author: String): String {
        val nt = normalizeTitle(title)
        val na = normalizeAuthor(author)
        return if (na.isNotEmpty()) "$nt|$na" else nt
    }

    /**
     * 跨源合并重复书目：保留得分更高的一条作为主卡，并用其他源的封面、简介、评分、标签补全缺失字段。
     */
    fun mergeOnlineBooks(candidates: List<Pair<OnlineBook, Double>>): List<Pair<OnlineBook, Double>> {
        if (candidates.isEmpty()) return emptyList()
        val merged = LinkedHashMap<String, Pair<OnlineBook, Double>>()
        for ((book, bonus) in candidates) {
            val key = dedupeKey(book.title, book.author)
            val existing = merged[key]
            if (existing == null) {
                merged[key] = book to bonus
            } else {
                val (eb, eBonus) = existing
                val eRichness = metadataRichness(eb) + RecommendationScorer.sourceBaseline(eb.source)
                val nRichness = metadataRichness(book) + RecommendationScorer.sourceBaseline(book.source)
                val primary = if (nRichness > eRichness) book else eb
                val secondary = if (nRichness > eRichness) eb else book
                val combined = primary.copy(
                    author = if (primary.author.isBlank() || primary.author == "未知作者") secondary.author else primary.author,
                    coverUrl = primary.coverUrl ?: secondary.coverUrl,
                    description = pickRicherDescription(primary.description, secondary.description),
                    rating = primary.rating ?: secondary.rating,
                    link = primary.link ?: secondary.link,
                    popularity = maxOf(primary.popularity, secondary.popularity),
                    tags = (primary.tags + secondary.tags).distinct().take(12),
                )
                merged[key] = combined to maxOf(eBonus, bonus)
            }
        }
        return merged.values.toList()
    }

    private fun metadataRichness(b: OnlineBook): Double {
        var r = 0.0
        if (!b.coverUrl.isNullOrBlank()) r += 0.25
        if (!b.description.isNullOrBlank() && b.description.length >= 20) r += 0.35
        if (!b.rating.isNullOrBlank()) r += 0.25
        if (b.tags.isNotEmpty()) r += 0.15
        return r
    }

    private fun pickRicherDescription(a: String?, b: String?): String? {
        val ca = a?.trim().orEmpty()
        val cb = b?.trim().orEmpty()
        return when {
            ca.isEmpty() -> cb.ifEmpty { null }
            cb.isEmpty() -> ca
            // 优先选更像真正内容简介的（不是纯「出版 xxx」或「首版 1998」）
            isMetaOnlyDesc(ca) && !isMetaOnlyDesc(cb) -> cb
            !isMetaOnlyDesc(ca) && isMetaOnlyDesc(cb) -> ca
            cb.length > ca.length + 20 -> cb
            else -> ca
        }
    }

    private fun isMetaOnlyDesc(desc: String): Boolean =
        desc.startsWith("出版 ") || desc.startsWith("首版 ")

    /**
     * 三路高质量联网 Query 生成（替代旧版随机抽 40 本书名）：
     * - 约 35% 来自用户手动正权重 `preferredGenres`；
     * - 约 35% 来自高喜爱度自定义标签 `topTags`；
     * - 约 30% 来自经钟形词频筛选的高喜爱度关键词 `topKeywords`（不足时用高喜爱度书名题材词兜底）；
     * - 自动排除系统标签与负反馈过重词（`penalty <= -0.6`）。
     */
    fun generateSearchQueries(
        builtProfile: BuiltUserProfile,
        fallbackTitleKeywords: List<Pair<String, Double>> = emptyList(),
        count: Int = 5,
        random: Random = Random.Default,
    ): List<String> {
        val blocked = builtProfile.negativeTags.filterValues { it <= -0.6 }.keys
        fun isUsable(term: String): Boolean {
            val t = term.trim()
            return t.length >= 2 &&
                !UserPreferenceProfileBuilder.isSystemTagName(t) &&
                t !in blocked
        }

        val prefPool = builtProfile.scorerProfile.preferredGenres
            .filter { it.weight > 0.0 && isUsable(it.name) }
            .map { it.name.trim() to it.weight }
        val tagPool = builtProfile.topTags
            .filter { isUsable(it.first) }
            .map { it.first.trim() to it.second }
        val kwPool = (builtProfile.topKeywords + fallbackTitleKeywords)
            .filter { isUsable(it.first) }
            .groupBy { it.first.trim() }
            .map { (k, v) -> k to v.maxOf { it.second } }
            .sortedByDescending { it.second }
            .take(15)

        val picked = LinkedHashSet<String>()
        fun pickFrom(pool: List<Pair<String, Double>>, target: Int) {
            val avail = pool.filter { it.first !in picked }.toMutableList()
            var added = 0
            while (added < target && picked.size < count && avail.isNotEmpty()) {
                val chosen = weightedPickOne(avail, random) ?: break
                if (picked.add(chosen)) added++
            }
        }

        // 按 35% / 35% / 30% 配额优先从三路各取高质量词
        val prefQuota = (count * 0.35).toInt().coerceAtLeast(1)
        val tagQuota = (count * 0.35).toInt().coerceAtLeast(1)
        val kwQuota = (count - prefQuota - tagQuota).coerceAtLeast(1)

        pickFrom(prefPool, prefQuota)
        pickFrom(tagPool, tagQuota)
        pickFrom(kwPool, kwQuota)

        // 若某路为空导致不足 count，用合并池按原比例补齐
        if (picked.size < count) {
            val merged = (prefPool.map { it.first to it.second * 1.2 } +
                tagPool.map { it.first to it.second * 1.1 } +
                kwPool).filter { it.first !in picked }
            pickFrom(merged, count - picked.size)
        }
        return picked.toList().ifEmpty { listOf("小说") }
    }

    private fun weightedPickOne(pool: MutableList<Pair<String, Double>>, random: Random): String? {
        val total = pool.sumOf { it.second.coerceAtLeast(0.01) }
        if (total <= 0.0 || pool.isEmpty()) return null
        var r = random.nextDouble() * total
        var idx = pool.lastIndex
        for ((i, item) in pool.withIndex()) {
            r -= item.second.coerceAtLeast(0.01)
            if (r <= 0.0) { idx = i; break }
        }
        return pool.removeAt(idx).first
    }

    /**
     * 跨源分数校准：
     * - 同一来源内候选 >= 3 本时，将原始综合分做源内 `0.5 * MinMax + 0.5 * 排名百分位` 归一化到 `[0, 1]`；
     * - 再融合来源质量基线与绝对相关度信号，消除不同书源评分体系与热度量纲差异。
     */
    fun calibrateCrossSource(candidates: List<ScoredOnlineCandidate>): List<RecommendationItem> {
        if (candidates.isEmpty()) return emptyList()
        val bySource = candidates.groupBy { it.source }
        val out = ArrayList<RecommendationItem>(candidates.size)

        for ((source, group) in bySource) {
            val baseline = RecommendationScorer.sourceBaseline(source)
            val combinedRaw = group.map { it to (it.rawRelevance + 0.8 * it.rawQuality) }
                .sortedByDescending { it.second }
            if (combinedRaw.size >= 3) {
                val maxS = combinedRaw.first().second
                val minS = combinedRaw.last().second
                val span = (maxS - minS).coerceAtLeast(1e-6)
                val n = combinedRaw.size
                for ((idx, pair) in combinedRaw.withIndex()) {
                    val (cand, raw) = pair
                    val minMax = ((raw - minS) / span).coerceIn(0.0, 1.0)
                    val percentile = if (n > 1) 1.0 - idx.toDouble() / (n - 1).toDouble() else 1.0
                    val withinSource = 0.5 * minMax + 0.5 * percentile
                    // 绝对相关度保底，防止全是低相关结果的源被归一化抬成 1.0
                    val absRel = sigmoid01(cand.rawRelevance)
                    val calibrated = 0.45 * withinSource + 0.35 * absRel + 0.20 * baseline
                    out.add(cand.item.copy(score = calibrated))
                }
            } else {
                for ((cand, _) in combinedRaw) {
                    val absRel = sigmoid01(cand.rawRelevance)
                    val calibrated = 0.50 * absRel + 0.30 * cand.rawQuality + 0.20 * baseline
                    out.add(cand.item.copy(score = calibrated))
                }
            }
        }
        return out.sortedByDescending { it.score }
    }

    private fun sigmoid01(x: Double): Double = 1.0 / (1.0 + kotlin.math.exp(-x * 0.7))

    /**
     * MMR 多样性重排（带硬约束与探索名额）：
     * - 同作者最多 `maxPerAuthor` 本（默认 1）；
     * - 同来源最多 `maxPerSource` 本（默认 3）；
     * - 同主题不连续超过 2 本；
     * - 末尾保留 `explorationSlots` 个轻探索名额（从未入选高潜冷门源里抽取）。
     */
    fun rerankWithMmr(
        candidates: List<RecommendationItem>,
        targetCount: Int,
        lambda: Double = 0.72,
        maxPerAuthor: Int = 1,
        maxPerSource: Int = 3,
        explorationSlots: Int = 1,
        random: Random = Random.Default,
    ): List<RecommendationItem> {
        if (candidates.isEmpty() || targetCount <= 0) return emptyList()
        val remaining = candidates.sortedByDescending { it.score }.toMutableList()
        val selected = mutableListOf<RecommendationItem>()
        val authorCounts = HashMap<String, Int>()
        val sourceCounts = HashMap<String, Int>()

        val mainTarget = (targetCount - explorationSlots.coerceAtMost(targetCount / 3)).coerceAtLeast(1)

        while (remaining.isNotEmpty() && selected.size < mainTarget) {
            var bestIdx = -1
            var bestMmr = Double.NEGATIVE_INFINITY
            for ((i, cand) in remaining.withIndex()) {
                val na = normalizeAuthor(cand.author)
                if (na.isNotEmpty() && (authorCounts[na] ?: 0) >= maxPerAuthor) continue
                if (!cand.isLocal && cand.source.isNotBlank() && (sourceCounts[cand.source] ?: 0) >= maxPerSource) continue

                val maxSim = if (selected.isEmpty()) 0.0 else selected.maxOf { itemSimilarity(cand, it) }
                // 连续同题材防连排惩罚
                val genreStreakPenalty = if (hasSameGenreStreak(selected, cand)) 0.25 else 0.0
                val mmr = lambda * cand.score - (1.0 - lambda) * maxSim - genreStreakPenalty
                if (mmr > bestMmr) {
                    bestMmr = mmr
                    bestIdx = i
                }
            }
            if (bestIdx < 0) break
            val picked = remaining.removeAt(bestIdx)
            selected.add(picked)
            val na = normalizeAuthor(picked.author)
            if (na.isNotEmpty()) authorCounts[na] = (authorCounts[na] ?: 0) + 1
            if (!picked.isLocal && picked.source.isNotBlank()) {
                sourceCounts[picked.source] = (sourceCounts[picked.source] ?: 0) + 1
            }
        }

        // 探索槽位：优先从未曝光/高分剩余候补中挑选露脸少的来源，避免探索槽把刚推荐过的低分曝光书捞回来
        val exploreNeed = (targetCount - selected.size).coerceAtLeast(0)
        if (exploreNeed > 0 && remaining.isNotEmpty()) {
            val validRemaining = remaining.filter { cand ->
                val na = normalizeAuthor(cand.author)
                na.isEmpty() || (authorCounts[na] ?: 0) < maxPerAuthor
            }
            val topRemainScore = validRemaining.maxOfOrNull { it.score } ?: 0.0
            val healthyThreshold = topRemainScore * 0.45
            val healthyRemaining = validRemaining.filter { it.score >= healthyThreshold }
                .ifEmpty { validRemaining }
            val explorePool = healthyRemaining
                .sortedWith(
                    compareBy<RecommendationItem> { sourceCounts[it.source] ?: 0 }
                        .thenByDescending { it.score }
                )
                .take(maxOf(8, exploreNeed * 3))
                .toMutableList()

            var added = 0
            while (added < exploreNeed && explorePool.isNotEmpty()) {
                val pick = explorePool.removeAt(random.nextInt(explorePool.size))
                remaining.remove(pick)
                selected.add(pick)
                val na = normalizeAuthor(pick.author)
                if (na.isNotEmpty()) authorCounts[na] = (authorCounts[na] ?: 0) + 1
                added++
            }
        }

        // 若因同源上限仍有空缺，按分数放宽来源上限补足目标批量（依然尊重同作者上限）
        if (selected.size < targetCount && remaining.isNotEmpty()) {
            val extras = remaining.filter { cand ->
                val na = normalizeAuthor(cand.author)
                na.isEmpty() || (authorCounts[na] ?: 0) < maxPerAuthor
            }
            for (extra in extras) {
                if (selected.size >= targetCount) break
                selected.add(extra)
                val na = normalizeAuthor(extra.author)
                if (na.isNotEmpty()) authorCounts[na] = (authorCounts[na] ?: 0) + 1
            }
        }
        return selected
    }

    /** 本地 + 联网有序交错混排（替代无脑 `.shuffled()`，兼顾「越靠前越准」与自然节奏）。 */
    fun interleaveLocalAndOnline(
        local: List<RecommendationItem>,
        online: List<RecommendationItem>,
    ): List<RecommendationItem> {
        if (local.isEmpty()) return online
        if (online.isEmpty()) return local
        val result = ArrayList<RecommendationItem>(local.size + online.size)
        var li = 0
        var oi = 0
        // 节奏：先放 1 本高分本地，再放 2 本高分联网，交替展开，保证首屏既有书库好书也有联网发现
        while (li < local.size || oi < online.size) {
            if (li < local.size) result.add(local[li++])
            repeat(2) {
                if (oi < online.size) result.add(online[oi++])
            }
        }
        return result
    }

    private fun itemSimilarity(a: RecommendationItem, b: RecommendationItem): Double {
        if (dedupeKey(a.title, a.author) == dedupeKey(b.title, b.author)) return 1.0
        val na = normalizeAuthor(a.author)
        val nb = normalizeAuthor(b.author)
        if (na.isNotEmpty() && na == nb) return 0.9
        val tagsA = (a.matchedGenres + a.tags).map { it.trim().lowercase() }.filter { it.isNotEmpty() }.toSet()
        val tagsB = (b.matchedGenres + b.tags).map { it.trim().lowercase() }.filter { it.isNotEmpty() }.toSet()
        val tagSim = RecommendationScorer.jaccard(tagsA, tagsB)
        val sameSource = if (!a.isLocal && !b.isLocal && a.source.isNotBlank() && a.source == b.source) 0.2 else 0.0
        return (0.65 * tagSim + sameSource).coerceIn(0.0, 1.0)
    }

    private fun hasSameGenreStreak(selected: List<RecommendationItem>, cand: RecommendationItem): Boolean {
        if (selected.size < 2) return false
        val primary = cand.matchedGenres.firstOrNull()?.trim().orEmpty()
        if (primary.isEmpty()) return false
        val last1 = selected[selected.lastIndex].matchedGenres.firstOrNull()?.trim().orEmpty()
        val last2 = selected[selected.lastIndex - 1].matchedGenres.firstOrNull()?.trim().orEmpty()
        return primary == last1 && primary == last2
    }
}
