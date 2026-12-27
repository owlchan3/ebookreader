package com.ebookreader.ui.recommend

import com.ebookreader.data.network.PreferredGenre
import com.ebookreader.domain.model.Book
import com.ebookreader.domain.model.Keyword
import com.ebookreader.domain.model.PIN_TAG_NAME
import com.ebookreader.domain.model.READ_TAG_NAME
import com.ebookreader.domain.model.Tag
import kotlin.math.ln
import kotlin.math.pow

/** 单条负反馈惩罚记录（带时间戳，用于 30 天半衰期衰减）。 */
data class PenaltyEntry(
    val score: Double,       // 负数，如 -0.45
    val updatedAtMs: Long,
)

/** 单本书在用户画像中的喜爱度与元数据快照。 */
data class UserBookAffinity(
    val book: Book,
    val affinity: Double,
    val customTags: Set<String>,
    val isRead: Boolean,
    val isPinned: Boolean,
)

/** 构建完成的完整用户偏好画像（供本地四路融合、联网 Query 生成与精排共用）。 */
data class BuiltUserProfile(
    val scorerProfile: RecommendationScorer.Profile,
    val bookAffinities: Map<Long, UserBookAffinity>,
    val topTags: List<Pair<String, Double>>,       // 自定义标签 -> 归一化权重 [0, 1]
    val topAuthors: List<Pair<String, Double>>,    // 作者 -> 归一化权重 [0, 1]
    val topKeywords: List<Pair<String, Double>>,   // 经钟形词频 + 共现扩展后的核心题材词 -> 归一化权重 [0, 1]
    val negativeAuthors: Map<String, Double>,      // 衰减后的作者惩罚（<= 0）
    val negativeTags: Map<String, Double>,         // 衰减后的题材/标签惩罚（<= 0）
)

/**
 * 纯 Kotlin 用户偏好画像与负反馈衰减引擎（无 Android 依赖，可直接在 JVM 单测验证）：
 * - 外部「已阅」书按字数（450 字/分钟，缺省按页数×600 估算）换算等效时长，再经对数压缩防超长书霸榜；
 * - 时间衰减采用 Hill 慢-快-慢曲线（0–20 天平台期 → 30–90 天加速区分 → 150 天+ 稳定老书底薪 0.35）；
 * - 严格剥离内置系统标签（「已阅」「置顶」），避免污染题材相似度与联网搜索词；
 * - 负反馈带 30 天半衰期衰减与封顶，且尊重用户显式配置的正权重偏好题材。
 */
object UserPreferenceProfileBuilder {

    const val CHARS_PER_MINUTE = 450.0
    const val FALLBACK_CHARS_PER_PAGE = 600L
    const val DEFAULT_READ_EQUIV_MINUTES = 60.0
    const val MIN_READ_EQUIV_MINUTES = 15.0
    const val MAX_READ_EQUIV_MINUTES = 6000.0
    const val ACCIDENTAL_OPEN_SECONDS = 120L

    const val RECENCY_FLOOR = 0.35
    const val RECENCY_HALF_DAYS = 60.0
    const val RECENCY_HILL_POWER = 2.5

    const val AUTHOR_PENALTY_STEP = -0.45
    const val AUTHOR_PENALTY_CAP = -1.5
    const val TAG_PENALTY_STEP = -0.25
    const val TAG_PENALTY_CAP = -1.0
    const val NEGATIVE_HALF_LIFE_DAYS = 30.0

    const val MAX_AFFINITY_CAP = 14.0

    private const val MS_PER_DAY = 86_400_000.0

    /** 判断标签名是否为系统功能标签（「已阅」或「置顶」），不应作为题材标签使用。 */
    fun isSystemTagName(name: String): Boolean {
        val trimmed = name.trim()
        return trimmed == READ_TAG_NAME || trimmed == PIN_TAG_NAME
    }

    /** 提取一本书的有效自定义标签（排除空白及「已阅」「置顶」）。 */
    fun extractCustomTags(tags: List<Tag>): Set<String> =
        tags.map { it.name.trim() }
            .filter { it.isNotBlank() && !isSystemTagName(it) }
            .toSet()

    /**
     * 按字数换算外部「已阅」书籍的等效阅读时长（分钟）：
     * 优先用 `totalCharacters`，缺省时按 `totalPages * 600` 估算，再缺省回退 60 分钟。
     */
    fun estimateEquivReadMinutes(book: Book): Double {
        val chars = when {
            book.totalCharacters > 0L -> book.totalCharacters
            book.totalPages > 0 -> book.totalPages.toLong() * FALLBACK_CHARS_PER_PAGE
            else -> 0L
        }
        return if (chars > 0L) {
            (chars.toDouble() / CHARS_PER_MINUTE).coerceIn(MIN_READ_EQUIV_MINUTES, MAX_READ_EQUIV_MINUTES)
        } else {
            DEFAULT_READ_EQUIV_MINUTES
        }
    }

    /**
     * Hill「慢-快-慢」时间衰减函数（0.35 ~ 1.0）：
     * `0.35 + 0.65 / (1 + (days / 60)^2.5)`。
     */
    fun recencyWeight(lastReadTimestampMs: Long, nowMs: Long): Double {
        if (lastReadTimestampMs <= 0L) return 0.55
        val elapsedMs = (nowMs - lastReadTimestampMs).coerceAtLeast(0L)
        val days = elapsedMs.toDouble() / MS_PER_DAY
        val ratio = days / RECENCY_HALF_DAYS
        return RECENCY_FLOOR + (1.0 - RECENCY_FLOOR) / (1.0 + ratio.pow(RECENCY_HILL_POWER))
    }

    /** 计算单本书的用户喜爱度 `affinity`（收敛在 `[0.0, MAX_AFFINITY_CAP]`）。 */
    fun computeBookAffinity(
        book: Book,
        isRead: Boolean,
        isPinned: Boolean,
        nowMs: Long,
    ): Double {
        val actualMinutes = book.totalReadingTime.coerceAtLeast(0L).toDouble() / 60.0
        val effectiveMinutes = when {
            isRead -> {
                val equiv = estimateEquivReadMinutes(book)
                if (actualMinutes > 0.0) maxOf(actualMinutes, equiv * 0.6) else equiv
            }
            book.totalReadingTime in 1L until ACCIDENTAL_OPEN_SECONDS -> {
                // 2 分钟以内误点打开：未置顶给极低噪声分，置顶按轻度喜爱兜底
                if (isPinned) maxOf(actualMinutes, 30.0) else 0.25
            }
            book.totalReadingTime <= 0L -> {
                if (isPinned) 30.0 else 0.0
            }
            else -> actualMinutes
        }
        if (effectiveMinutes <= 0.0) return 0.0

        val timeScore = ln(1.0 + effectiveMinutes)
        val progress = if (book.totalPages > 0) {
            (book.currentPage.toDouble() / book.totalPages.toDouble()).coerceIn(0.0, 1.0)
        } else {
            0.0
        }
        val progressFactor = if (isRead || progress >= 0.95) 1.25 else 0.65 + 0.55 * progress
        val pinFactor = if (isPinned) 1.4 else 1.0
        val timestamp = when {
            book.lastReadTimestamp > 0L -> book.lastReadTimestamp
            book.addedTimestamp > 0L -> book.addedTimestamp
            else -> 0L
        }
        val recency = recencyWeight(timestamp, nowMs)
        return (timeScore * progressFactor * pinFactor * recency).coerceIn(0.0, MAX_AFFINITY_CAP)
    }

    /** 负反馈惩罚半衰期衰减（返回 <= 0）。 */
    fun decayedPenalty(entry: PenaltyEntry, nowMs: Long, cap: Double): Double {
        if (entry.score >= 0.0) return 0.0
        val days = ((nowMs - entry.updatedAtMs).coerceAtLeast(0L)).toDouble() / MS_PER_DAY
        val factor = 0.5.pow(days / NEGATIVE_HALF_LIFE_DAYS)
        val decayed = entry.score * factor
        return if (decayed > -0.02) 0.0 else decayed.coerceIn(cap, 0.0)
    }

    /** 累加一次负反馈惩罚（自动先按当前时间衰减旧分，再叠新惩罚并封顶）。 */
    fun accumulatePenalty(
        existing: PenaltyEntry?,
        step: Double,
        cap: Double,
        nowMs: Long,
    ): PenaltyEntry {
        val base = existing?.let { decayedPenalty(it, nowMs, cap) } ?: 0.0
        val updated = (base + step).coerceIn(cap, 0.0)
        return PenaltyEntry(score = updated, updatedAtMs = nowMs)
    }

    /**
     * 尊重用户显式正权重偏好的负反馈清洗：
     * 对手动配置了正权重的 `preferredGenres`，负反馈最多抵消其 50%，不会扣成负数。
     */
    fun resolveTagPenalties(
        rawPenalties: Map<String, PenaltyEntry>,
        preferredGenres: List<PreferredGenre>,
        nowMs: Long,
    ): Map<String, Double> {
        val positivePrefs = preferredGenres.filter { it.weight > 0.0 }
            .associate { it.name.trim() to it.weight }
        val out = mutableMapOf<String, Double>()
        for ((tag, entry) in rawPenalties) {
            val clean = tag.trim()
            if (clean.isBlank() || isSystemTagName(clean)) continue
            var p = decayedPenalty(entry, nowMs, TAG_PENALTY_CAP)
            if (p >= 0.0) continue
            val explicitPos = positivePrefs[clean]
            if (explicitPos != null) {
                p = p.coerceAtLeast(-explicitPos * 0.5)
            }
            if (p < -0.01) out[clean] = p
        }
        return out
    }

    fun resolveAuthorPenalties(
        rawPenalties: Map<String, PenaltyEntry>,
        nowMs: Long,
    ): Map<String, Double> {
        val out = mutableMapOf<String, Double>()
        for ((author, entry) in rawPenalties) {
            val clean = author.trim()
            if (clean.isBlank() || clean == "未知作者") continue
            val p = decayedPenalty(entry, nowMs, AUTHOR_PENALTY_CAP)
            if (p < -0.01) out[clean] = p
        }
        return out
    }

    /**
     * 构建完整用户偏好画像。
     * 所有输出权重均收敛到有区分度、不失衡的标准区间（`[0.15, 1.0]` 或 `[0, 1]`）。
     */
    fun build(
        books: List<Book>,
        allKeywords: Map<Long, List<Keyword>>,
        allBookTags: Map<Long, List<Tag>>,
        preferredGenres: List<PreferredGenre>,
        cooccurrenceIndex: Map<String, Set<Long>>,
        rawAuthorPenalties: Map<String, PenaltyEntry> = emptyMap(),
        rawTagPenalties: Map<String, PenaltyEntry> = emptyMap(),
        nowMs: Long = System.currentTimeMillis(),
    ): BuiltUserProfile {
        val totalKeywordBooks = allKeywords.size
        val df = HashMap<String, Int>()
        for ((_, kws) in allKeywords) {
            for (kw in kws) {
                df[kw.keyword] = (df[kw.keyword] ?: 0) + 1
            }
        }

        val initialAffinities = books.map { book ->
            val tags = allBookTags[book.id].orEmpty()
            val isRead = tags.any { it.isReadTag }
            val isPinned = tags.any { it.isPinTag }
            val customTags = extractCustomTags(tags)
            val affinity = computeBookAffinity(book, isRead, isPinned, nowMs)
            UserBookAffinity(book, affinity, customTags, isRead, isPinned)
        }

        // 冷启动兜底：全库尚无有效阅读记录时，按「置顶 > 有自定义标签 > 其余」给温和基础权重
        val hasReadingSignal = initialAffinities.any { it.affinity > 0.5 }
        val affinities = if (hasReadingSignal) {
            initialAffinities
        } else {
            initialAffinities.map { info ->
                val fallback = when {
                    info.isPinned -> 2.5
                    info.isRead -> 2.0
                    info.customTags.isNotEmpty() -> 1.5
                    else -> 1.0
                }
                info.copy(affinity = fallback)
            }
        }
        val affinityMap = affinities.associateBy { it.book.id }

        val preferredNames = preferredGenres.map { it.name.trim() }.toSet()
        val rawKeywordScores = mutableMapOf<String, Double>()
        val rawTagScores = mutableMapOf<String, Double>()
        val rawAuthorScores = mutableMapOf<String, Double>()

        for (info in affinities) {
            val w = info.affinity
            if (w <= 0.0) continue

            for (tag in info.customTags) {
                rawTagScores[tag] = (rawTagScores[tag] ?: 0.0) + w
            }
            val author = info.book.author.trim()
            if (author.isNotBlank() && author != "未知作者") {
                rawAuthorScores[author] = (rawAuthorScores[author] ?: 0.0) + w
            }
            val keywords = allKeywords[info.book.id] ?: continue
            for (kw in keywords) {
                if (kw.keyword in preferredNames) continue
                val cw = RecommendationScorer.collectionWeight(df[kw.keyword] ?: 1, totalKeywordBooks)
                rawKeywordScores[kw.keyword] = (rawKeywordScores[kw.keyword] ?: 0.0) + w * kw.weight * cw
            }
        }

        val baseTopKw = rawKeywordScores.entries
            .sortedByDescending { it.value }
            .take(18)
            .associate { it.key to it.value }
        val expandedKw = RecommendationScorer.expandByCooccurrence(
            seed = baseTopKw,
            index = cooccurrenceIndex,
            totalBooks = totalKeywordBooks,
        )

        val authorPenalties = resolveAuthorPenalties(rawAuthorPenalties, nowMs)
        val tagPenalties = resolveTagPenalties(rawTagPenalties, preferredGenres, nowMs)

        // 最终平滑归一化到 [0.15, 1.0]（保留区分度同时防止单一项垄断）
        val topKeywords = normalizeWeightEntries(
            expandedKw.entries.sortedByDescending { it.value }.take(15).map { it.key to it.value }
        )
        val topTags = normalizeWeightEntries(
            rawTagScores.entries.sortedByDescending { it.value }.take(15).map { it.key to it.value }
        )
        val topAuthors = normalizeWeightEntries(
            rawAuthorScores.entries.sortedByDescending { it.value }.take(8).map { it.key to it.value }
        )

        val scorerProfile = RecommendationScorer.Profile(
            preferredGenres = preferredGenres,
            topKeywords = topKeywords,
            topAuthors = topAuthors.map { it.first },
            topTags = topTags,
            topAuthorWeights = topAuthors.toMap(),
            authorPenalties = authorPenalties,
            tagPenalties = tagPenalties,
        )

        return BuiltUserProfile(
            scorerProfile = scorerProfile,
            bookAffinities = affinityMap,
            topTags = topTags,
            topAuthors = topAuthors,
            topKeywords = topKeywords,
            negativeAuthors = authorPenalties,
            negativeTags = tagPenalties,
        )
    }

    /** 幂次平滑 + `[0.15, 1.0]` 映射，兼顾区分度与防极端霸榜。 */
    fun normalizeWeightEntries(entries: List<Pair<String, Double>>): List<Pair<String, Double>> {
        val positive = entries.filter { it.second > 0.0 }.sortedByDescending { it.second }
        if (positive.isEmpty()) return emptyList()
        if (positive.size == 1) return listOf(positive.first().first to 1.0)
        val compressed = positive.map { (k, v) -> k to v.pow(0.6) }
        val maxV = compressed.first().second
        val minV = compressed.last().second
        val span = maxV - minV
        if (span < 1e-9) return compressed.map { (k, _) -> k to 1.0 }
        return compressed.map { (k, v) ->
            val mapped = 0.15 + 0.85 * ((v - minV) / span)
            k to mapped.coerceIn(0.15, 1.0)
        }
    }

    /**
     * 纯 Kotlin 序列化/反序列化负反馈表（格式：`key\tscore\ttimestamp\n`，避免 JVM 单测依赖 Android org.json stub）。
     */
    fun encodePenalties(map: Map<String, PenaltyEntry>): String =
        map.entries.joinToString("\n") { (k, v) ->
            val safeKey = k.replace("\t", " ").replace("\n", " ").trim()
            "$safeKey\t${v.score}\t${v.updatedAtMs}"
        }

    fun decodePenalties(raw: String?): Map<String, PenaltyEntry> {
        if (raw.isNullOrBlank()) return emptyMap()
        val out = LinkedHashMap<String, PenaltyEntry>()
        for (line in raw.lineSequence()) {
            if (line.isBlank()) continue
            val parts = line.split('\t')
            if (parts.size < 3) continue
            val key = parts[0].trim()
            val score = parts[1].toDoubleOrNull() ?: continue
            val ts = parts[2].toLongOrNull() ?: continue
            if (key.isNotEmpty()) out[key] = PenaltyEntry(score, ts)
        }
        return out
    }
}
