package com.ebookreader.ui.recommend

import com.ebookreader.data.network.GenreTranslations
import com.ebookreader.data.network.OnlineBook
import com.ebookreader.data.network.PreferredGenre
import com.ebookreader.domain.model.Keyword
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.pow

/**
 * 推荐打分纯逻辑（主推荐页与单本书推荐共用）。
 * 全部为无状态纯函数，避免两处 ViewModel 各自维护一份易漂移的评分实现。
 */
object RecommendationScorer {

    /** 推荐画像（供联网题材/关键词/标签/作者命中打分与负反馈衰减）。 */
    data class Profile(
        val preferredGenres: List<PreferredGenre>,   // 用户手动输入的偏好题材（带权重）
        val topKeywords: List<Pair<String, Double>>, // 自动提取的题材 -> 权重，降序
        val topAuthors: List<String>,
        val topTags: List<Pair<String, Double>> = emptyList(), // 用户高喜爱度自定义标签 -> 权重
        val topAuthorWeights: Map<String, Double> = emptyMap(),
        val authorPenalties: Map<String, Double> = emptyMap(), // 负反馈作者惩罚（<= 0）
        val tagPenalties: Map<String, Double> = emptyMap(),    // 负反馈题材/标签惩罚（<= 0）
    )

    /** 命中题材得分 + 返回命中的最高分题材名（用于推荐理由），并加热度分、语言优先与负反馈衰减。 */
    fun scoreCandidate(
        title: String,
        description: String,
        tags: List<String>,
        popularity: Double,
        profile: Profile,
        searchTag: String?,
        author: String = "",
    ): Pair<Double, String?> {
        val text = "$title $description ${tags.joinToString(" ")}"
        // 语言优先：简体 > 繁体 > 其他语言
        var score = languageBoost(title + description)
        var topGenre: String? = null
        var topContribution = 0.0
        for (g in profile.preferredGenres) {
            if (genreMatches(text, g.name, g.englishTags)) {
                score += g.weight
                if (g.weight > topContribution) { topContribution = g.weight; topGenre = g.name }
            }
        }
        val maxTag = profile.topTags.maxOfOrNull { it.second } ?: 1.0
        for ((tag, w) in profile.topTags) {
            if (genreMatches(text, tag)) {
                val c = (w / maxTag) * 0.75
                score += c
                if (c > topContribution) { topContribution = c; topGenre = tag }
            }
        }
        val maxAuto = profile.topKeywords.maxOfOrNull { it.second } ?: 1.0
        for ((kw, w) in profile.topKeywords) {
            if (genreMatches(text, kw)) {
                val c = (w / maxAuto) * 0.5
                score += c
                if (c > topContribution) { topContribution = c; topGenre = kw }
            }
        }
        // 同热门作者加成
        val cleanAuthor = author.trim()
        if (cleanAuthor.isNotBlank() && cleanAuthor != "未知作者") {
            val authorWeight = profile.topAuthorWeights[cleanAuthor]
                ?: if (cleanAuthor in profile.topAuthors) 0.7 else 0.0
            if (authorWeight > 0.0) {
                score += 0.55 * authorWeight
            }
        }
        // 搜索 tag 命中：直接视为命中（题材搜索据此过滤），并作为推荐理由
        if (searchTag != null && genreMatches(text, searchTag)) {
            score += 0.9
            if (topGenre == null) topGenre = searchTag
        }
        // 负反馈衰减（作者 + 命中标签/搜索词）
        score += computeNegativePenalty(cleanAuthor, tags, searchTag, text, profile)
        // 热度加分（温和封顶，防单源靠热度碾压相关度）
        score += (popularity.coerceIn(0.0, 5.0)) * 0.12
        return score to topGenre
    }

    /** 计算候选书命中的负反馈惩罚总分（<= 0，封顶 -2.0）。 */
    fun computeNegativePenalty(
        author: String,
        tags: Collection<String>,
        searchTag: String?,
        text: String,
        profile: Profile,
    ): Double {
        var penalty = 0.0
        val cleanAuthor = author.trim()
        if (cleanAuthor.isNotBlank()) {
            penalty += profile.authorPenalties[cleanAuthor] ?: 0.0
        }
        var tagPenaltySum = 0.0
        var tagPenaltyHits = 0
        for ((negTag, negScore) in profile.tagPenalties) {
            val hit = (searchTag != null && searchTag == negTag) ||
                tags.any { it.equals(negTag, ignoreCase = true) || genreMatches(it, negTag) } ||
                genreMatches(text, negTag)
            if (hit) {
                tagPenaltySum += negScore
                tagPenaltyHits++
            }
        }
        if (tagPenaltyHits > 0) {
            // 多个负面标签同时命中时温和封顶，避免单书断崖掉分
            penalty += tagPenaltySum.coerceAtLeast(-1.2)
        }
        return penalty.coerceIn(-2.0, 0.0)
    }

    // ── 来源信誉 + 评分可信度（软排序）+ 低质硬门控 ──

    /** 来源信誉基线（无评分的源靠它兜底）。 */
    fun sourceBaseline(source: String): Double = when (source) {
        "微信读书" -> 0.62
        "Google Books" -> 0.60
        "Bangumi" -> 0.60
        "Apple Books" -> 0.60
        "豆瓣" -> 0.58
        "Gutenberg" -> 0.55
        "Pixiv" -> 0.55
        "起点" -> 0.55
        "晋江" -> 0.55
        "菠萝包" -> 0.55
        "纵横", "刺猬猫", "红袖", "塔读" -> 0.52
        "Open Library" -> 0.50
        else -> 0.30
    }

    /** 书籍质量分（0~1）：来源基线 + 评分可信度 + 元数据加成，封顶 1.0。 */
    fun qualityScore(b: OnlineBook): Double {
        var q = sourceBaseline(b.source)
        val rating = b.rating?.toDoubleOrNull()
        when (b.source) {
            // 5 分制（Google Books / Apple Books），按评分人数对数置信度加权
            "Google Books", "Apple Books" -> {
                if (rating != null && rating > 0) {
                    val count = Math.pow(10.0, b.popularity) - 1.0
                    val conf = (Math.log10(count + 1.0) / Math.log10(50.0)).coerceIn(0.25, 1.0)
                    q += 0.35 * (rating / 5.0) * conf
                }
            }
            // 10 分制（豆瓣 / Bangumi / 微信读书）
            "豆瓣", "Bangumi", "微信读书" -> {
                if (rating != null && rating > 0) q += 0.35 * (rating / 10.0)
            }
        }
        if (!b.description.isNullOrBlank() && b.description.length >= 15) q += 0.05
        if (!b.coverUrl.isNullOrBlank()) q += 0.03
        return q.coerceIn(0.0, 1.0)
    }

    /** 质量硬门控：仅 Pixiv 保留「收藏 ≥100」门槛，其余源不再排除低质量书。 */
    fun qualityGatePass(b: OnlineBook): Boolean = when (b.source) {
        "Pixiv" -> b.popularity >= Math.log10(101.0)
        else -> true
    }

    /** Open Library 搜索用：中文题材词转首个英文标签（绕过 q≥3 字符下限 + 命中英文 subject）。
     *  无映射时原样返回（英文词直接可用）。 */
    fun englishSearchTag(zh: String): String =
        GenreTranslations.CHINESE_TO_ENGLISH[zh]
            ?.split(Regex("[|,，、;；]"))
            ?.firstOrNull { it.trim().length >= 3 }
            ?.trim()
            ?: zh

    /** 判断题材是否命中：中文名或英文标签任一命中即可。多个英文标签用 | 或逗号分隔，标签内部可含空格。 */
    fun genreMatches(text: String, name: String, extraEnglish: String = ""): Boolean {
        if (text.contains(name)) return true
        val builtin = GenreTranslations.CHINESE_TO_ENGLISH[name] ?: ""
        val english = (builtin + "|" + extraEnglish)
            .split(Regex("[|,，、;；]"))
            .map { it.trim() }
            .filter { it.length >= 3 }
        return english.any { text.contains(it, ignoreCase = true) }
    }

    /** 是否可安全用于联网作者搜索：整名须为纯汉字（0x4E00..0x9FFF）。
     *  排除英文/日文假名/韩文及含「·」的音译名，避免外文作者名多义导致误匹配不相干外文书。 */
    fun isSafeSearchAuthor(name: String): Boolean =
        name.isNotBlank() && name.all { it.code in 0x4E00..0x9FFF }

    /** 语言优先：简体 +1.0、繁体 +0.5、其他语言 -0.4。 */
    fun languageBoost(text: String): Double {
        if (text.isEmpty()) return 0.0
        val hasCjk = text.any { it.code in 0x4E00..0x9FFF }
        if (!hasCjk) return -0.4
        val traditionalChars = "這們麼語書說見開關東車馬門時間會來個那為應該覺得讓對還樣種點現過進從長問聞間風飛飯飲魚鳥龍龜體齊齒齋舊國與學愛爾邊頭實際續"
        val hasTraditional = text.any { it in traditionalChars }
        return if (hasTraditional) 0.5 else 1.0
    }

    // ── 单本书推荐 & 本地四路融合：钟形词频 + 共现扩展 ──

    /**
     * 中频优先钟形跨书库词频权重（修复旧版 `ln(1 + df)` 偏向全库高频泛词的问题）：
     * - 极小书库（`totalBooks <= 3`）：返回平坦权重 `1.0`，避免少量书共享题材词被误杀；
     * - `df <= 1`（孤立专名/主角名）：压低至 `0.15`；
     * - `df >= 2` 且 `df / totalBooks <= 0.35`（中频细分题材词甜蜜区）：平滑 IDF × 上升沿，权重最高；
     * - `df / totalBooks > 0.35`（跨书泛词如「主角/世界/时候」）：强二次衰减压至 `0.05` 附近。
     */
    fun collectionWeight(df: Int, totalBooks: Int = 0): Double {
        if (totalBooks <= 3) return 1.0
        if (df <= 1) return 0.15
        val clampedDf = df.coerceAtMost(totalBooks)
        val ratio = (clampedDf.toDouble() / totalBooks.toDouble()).coerceIn(0.0, 1.0)
        val idf = ln(1.0 + (totalBooks - clampedDf + 0.5) / (clampedDf + 0.5))
        val rise = 1.0 - exp(-clampedDf.toDouble() / 2.0)
        val highFreqDecay = if (ratio <= 0.35) {
            1.0
        } else {
            ((1.0 - ratio) / 0.65).coerceAtLeast(0.0).pow(2.5)
        }
        return (idf * rise * highFreqDecay).coerceIn(0.05, 3.5)
    }

    /** 书名互相包含（归一化、长度≥2）：同人书名通常含原作书名，是强相关信号。 */
    fun titleContainment(a: String, b: String): Boolean {
        val x = a.trim()
        val y = b.trim()
        return x.length >= 2 && y.length >= 2 && (x.contains(y) || y.contains(x))
    }

    /**
     * 零词典依赖的超快书名/简介轻量切词（< 2ms 覆盖 500 本书）：
     * 避免在推荐刷新主路径为每本书加载 35 万词 jieba 词典并跑数百次 DAG 分词。
     * 提取：标点分隔的 2~6 字完整短语 + 连续汉字 2-gram（去除常见虚字）+ 长度≥3 的英文词。
     */
    fun extractLightweightMetaTokens(text: String, maxTokens: Int = 24): Set<String> {
        if (text.isBlank()) return emptySet()
        val out = LinkedHashSet<String>(maxTokens)
        val stopChars = "的了得着过被把们吗呢吧啊这那我你他她它没只但在里中上下和与及或是到个些种"
        var i = 0
        val n = text.length
        while (i < n && out.size < maxTokens) {
            val ch = text[i]
            if (ch.code in 0x4E00..0x9FFF) {
                val start = i
                while (i < n && text[i].code in 0x4E00..0x9FFF) i++
                val seg = text.substring(start, i)
                if (seg.length in 2..6 && seg.none { it in stopChars }) {
                    out.add(seg)
                }
                if (seg.length >= 2) {
                    for (k in 0 until seg.length - 1) {
                        if (out.size >= maxTokens) break
                        val bi = seg.substring(k, k + 2)
                        if (bi[0] !in stopChars && bi[1] !in stopChars) out.add(bi)
                    }
                }
            } else if (ch in 'a'..'z' || ch in 'A'..'Z' || ch in '0'..'9') {
                val start = i
                while (i < n && (text[i] in 'a'..'z' || text[i] in 'A'..'Z' || text[i] in '0'..'9')) i++
                if (i - start >= 3) out.add(text.substring(start, i).lowercase())
            } else {
                i++
            }
        }
        return out
    }

    // ── 书库共现嵌入（语义迁移 / 查询扩展，路线 B） ──

    /** 词 → 含该词的书 id 集合（共现向量基础：两词在同一批书里共现，题材往往相近）。 */
    fun buildCooccurrenceIndex(allKeywords: Map<Long, List<Keyword>>): Map<String, Set<Long>> {
        val index = HashMap<String, MutableSet<Long>>()
        for ((bookId, kws) in allKeywords) {
            for (kw in kws) index.getOrPut(kw.keyword) { HashSet() }.add(bookId)
        }
        return index
    }

    /** 对高权重关键词做共现扩展（查询扩展）：
     *  权重 ≥ maxWeight×minWeightFraction 的词 K，找「含 K 的书集」Jaccard 相似 ≥ jaccardMin 的近邻，
     *  按 K 权重 × 相似度 × decay 注入近邻权重（取 topM）。近邻不覆盖原词、不替换已有词。
     *  当 `totalBooks > 3` 时自动跳过 `df / totalBooks > 0.35` 的全库高频泛词，杜绝泛词污染。 */
    fun expandByCooccurrence(
        seed: Map<String, Double>,
        index: Map<String, Set<Long>>,
        minWeightFraction: Double = 0.5,
        jaccardMin: Double = 0.25,
        topM: Int = 5,
        decay: Double = 0.4,
        totalBooks: Int = 0,
    ): Map<String, Double> {
        if (seed.isEmpty() || index.isEmpty()) return seed
        val maxW = seed.values.maxOrNull() ?: return seed
        if (maxW <= 0.0) return seed
        val threshold = maxW * minWeightFraction
        val maxAllowedDf = if (totalBooks > 3) (totalBooks * 0.35).toInt().coerceAtLeast(2) else Int.MAX_VALUE
        val out = seed.toMutableMap()
        for ((kw, w) in seed) {
            if (w < threshold) continue
            val books = index[kw] ?: continue
            if (books.size <= 1 || books.size > maxAllowedDf) continue
            val neighbors = ArrayList<Pair<String, Double>>()
            for ((other, otherBooks) in index) {
                if (other == kw || other in out) continue
                if (otherBooks.size > maxAllowedDf) continue
                val inter = books.intersect(otherBooks).size
                if (inter == 0) continue
                val union = books.size + otherBooks.size - inter
                val j = inter.toDouble() / union.toDouble()
                if (j >= jaccardMin) neighbors.add(other to j)
            }
            neighbors.sortByDescending { it.second }
            for ((nb, j) in neighbors.take(topM)) {
                out[nb] = maxOf(out[nb] ?: 0.0, w * j * decay)
            }
        }
        return out
    }

    /** 本地推荐四路融合结果（附可读推荐理由与命中题材列表，供负反馈记录使用）。 */
    data class LocalFusionScore(
        val score: Double,
        val reason: String,
        val matchedTags: List<String>,
    )

    /**
     * 主推荐页本地四路融合评分：
     * - 自定义标签相似度（0.35）
     * - 正文关键词加权余弦（0.30）
     * - 同作者匹配（0.20）
     * - 书名 + 简介题材词重叠（0.15）
     * 当种子池无标签或无简介词时自动对可用通道重归一化；未读/在读给 1.25× 加成，已阅/读完降权 0.35×（保留老书重温机会）。
     */
    fun scoreLocalFusion(
        seedTagWeights: Map<String, Double>,
        seedKeywordWeights: Map<String, Double>,
        seedAuthors: Set<String>,
        seedMetaWords: Set<String>,
        candTags: Set<String>,
        candKeywords: Map<String, Double>,
        candAuthor: String,
        candMetaWords: Set<String>,
        isReadOrFinished: Boolean,
        isSeedBook: Boolean,
        profile: Profile,
    ): LocalFusionScore {
        val tagSim = if (seedTagWeights.isNotEmpty() && candTags.isNotEmpty()) {
            val total = seedTagWeights.values.sum().coerceAtLeast(1e-9)
            val hit = candTags.sumOf { seedTagWeights[it] ?: 0.0 }
            (hit / total).coerceIn(0.0, 1.0)
        } else 0.0

        val kwSim = weightedCosine(seedKeywordWeights, candKeywords)

        val cleanAuthor = candAuthor.trim()
        val authorMatch = cleanAuthor.isNotBlank() && cleanAuthor != "未知作者" &&
            (seedAuthors.any { sameAuthor(it, cleanAuthor) } || profile.topAuthors.any { sameAuthor(it, cleanAuthor) })
        val authorSim = if (authorMatch) 1.0 else 0.0

        val metaSim = jaccard(seedMetaWords, candMetaWords)

        // 按种子侧实际可用的信号通道动态重归一化权重，避免无标签书库整体分值坍塌
        var activeWeight = 0.0
        var weightedSum = 0.0
        if (seedTagWeights.isNotEmpty()) { activeWeight += 0.35; weightedSum += 0.35 * tagSim }
        if (seedKeywordWeights.isNotEmpty()) { activeWeight += 0.30; weightedSum += 0.30 * kwSim }
        activeWeight += 0.20; weightedSum += 0.20 * authorSim
        if (seedMetaWords.isNotEmpty()) { activeWeight += 0.15; weightedSum += 0.15 * metaSim }

        var score = if (activeWeight > 0.0) weightedSum / activeWeight else 0.0

        // 未读/在读优先，已阅保留重温机会（降权但不硬过滤）
        score *= if (isReadOrFinished) 0.35 else 1.25
        // 种子书自身打折，让相似但未当过种子的书上浮
        if (isSeedBook) score *= 0.2

        // 施加负反馈惩罚（按比例衰减，避免压成负数）
        val negPenalty = computeNegativePenalty(
            author = cleanAuthor,
            tags = candTags,
            searchTag = null,
            text = candMetaWords.joinToString(" "),
            profile = profile,
        )
        if (negPenalty < 0.0) {
            score = (score + negPenalty * 0.25).coerceAtLeast(0.0)
        }

        // 生成可读推荐理由 + 记录关联题材（供后续负反馈学习）
        val matchedTagList = candTags.filter { it in seedTagWeights }
            .sortedByDescending { seedTagWeights[it] ?: 0.0 }
        val matchedKwList = candKeywords.entries.mapNotNull { (k, w) ->
            seedKeywordWeights[k]?.let { sw -> k to (sw * w) }
        }.sortedByDescending { it.second }.take(2).map { it.first }

        val reasons = mutableListOf<String>()
        if (matchedTagList.isNotEmpty()) {
            reasons.add("标签 ${matchedTagList.take(2).joinToString("、") { "「$it」" }}")
        }
        if (matchedKwList.isNotEmpty()) {
            reasons.add("关键词 ${matchedKwList.joinToString("、") { "「$it」" }}")
        }
        if (authorMatch) reasons.add("同作者")
        if (reasons.isEmpty() && metaSim > 0.0) {
            val shared = seedMetaWords.intersect(candMetaWords).take(2)
            if (shared.isNotEmpty()) reasons.add("题材 ${shared.joinToString("、") { "「$it」" }}")
        }
        val reason = if (reasons.isEmpty()) "偏好匹配" else reasons.joinToString(" · ")
        val genresForFeedback = (matchedTagList + matchedKwList).distinct().take(4)

        return LocalFusionScore(score = score, reason = reason, matchedTags = genresForFeedback)
    }

    /** 加权余弦相似度（0 ~ 1），比简单点积更抗关键词数量差异。 */
    fun weightedCosine(a: Map<String, Double>, b: Map<String, Double>): Double {
        if (a.isEmpty() || b.isEmpty()) return 0.0
        var dot = 0.0
        var normA = 0.0
        var normB = 0.0
        for ((k, v) in a) {
            normA += v * v
            b[k]?.let { bv -> dot += v * bv }
        }
        for (v in b.values) normB += v * v
        val denom = kotlin.math.sqrt(normA * normB)
        return if (denom < 1e-9) 0.0 else (dot / denom).coerceIn(0.0, 1.0)
    }

    /** 五路信号相关性（0~1）：标签 0.35 / 作者 0.20 / 书名题材 0.10 / 简介关键词 0.20 / 正文关键词 0.15。 */
    fun relevance(
        seedTags: Set<String>,
        seedAuthor: String,
        seedTitleKw: Set<String>,
        seedDescKw: Set<String>,
        seedContentKw: Map<String, Double>,
        candTags: Set<String>,
        candAuthor: String,
        candTitleKw: Set<String>,
        candDescKw: Set<String>,
        candContentKw: Map<String, Double>,
    ): Double {
        val tagSim = jaccard(seedTags, candTags)
        val authorSim = if (sameAuthor(seedAuthor, candAuthor)) 1.0 else 0.0
        val titleSim = jaccard(seedTitleKw, candTitleKw)
        val descSim = jaccard(seedDescKw, candDescKw)
        val contentSim = weightedOverlap(seedContentKw, candContentKw)
        return 0.35 * tagSim + 0.20 * authorSim + 0.10 * titleSim + 0.20 * descSim + 0.15 * contentSim
    }

    /** Jaccard 相似度；两集合皆空视为 0（无信号不产生相关性）。 */
    fun jaccard(a: Set<String>, b: Set<String>): Double {
        if (a.isEmpty() || b.isEmpty()) return 0.0
        val inter = a.intersect(b).size.toDouble()
        val union = a.union(b).size.toDouble()
        return if (union == 0.0) 0.0 else inter / union
    }

    /** 是否同作者（忽略大小写，排除空与「未知作者」）。 */
    fun sameAuthor(a: String, b: String): Boolean {
        val x = a.trim()
        val y = b.trim()
        return x.isNotBlank() && x != "未知作者" && x.equals(y, ignoreCase = true)
    }

    /** 正文关键词加权重叠：Σ(种子词权重 × 候选词权重) / 种子总权重，范围 0~1。 */
    fun weightedOverlap(seed: Map<String, Double>, cand: Map<String, Double>): Double {
        if (seed.isEmpty()) return 0.0
        val totalSeed = seed.values.sum().coerceAtLeast(1e-9)
        var acc = 0.0
        for ((kw, w) in seed) {
            val cw = cand[kw] ?: continue
            acc += w * cw
        }
        return (acc / totalSeed).coerceIn(0.0, 1.0)
    }

    /** 单本书联网相关性：同一组权重映射到联网书可用的信号。
     *  作者严格只比作者；其余四路都尽量利用联网书抓回的 tags(关键词) + description(简介)：
     *  tags 被标签/书名题材/简介/正文四路命中，description 被简介/正文两路命中。 */
    fun onlineRelevance(
        seedTags: Set<String>,
        seedAuthor: String,
        seedTitleKw: Set<String>,
        seedDescKw: Set<String>,
        seedContentKw: Map<String, Double>,
        candTags: Set<String>,
        candAuthor: String,
        candTitle: String,
        candDescription: String,
    ): Double {
        val candTagsText = candTags.joinToString(" ")
        val tagSim = jaccard(seedTags, candTags)                                // 标签 vs 关键词
        val authorSim = if (sameAuthor(seedAuthor, candAuthor)) 1.0 else 0.0    // 作者 vs 作者（严格）
        val titleSim = keywordHit(seedTitleKw, "$candTitle $candTagsText")      // 书名题材 → 书名 + 关键词
        val descSim = keywordHit(seedDescKw, "$candDescription $candTagsText")  // 简介 → 简介 + 关键词
        val contentSim = weightedKeywordHit(seedContentKw, candTags, candDescription) // 正文 → 关键词 + 简介
        return 0.35 * tagSim + 0.20 * authorSim + 0.10 * titleSim + 0.20 * descSim + 0.15 * contentSim
    }

    /** 种子词命中比例：命中文本的词数 / 总词数，范围 0~1（中文子串或题材英译命中）。 */
    fun keywordHit(words: Set<String>, text: String): Double {
        if (words.isEmpty() || text.isBlank()) return 0.0
        val hit = words.count { w -> genreMatches(text, w) }
        return hit.toDouble() / words.size
    }

    /** 正文关键词加权命中：Σ命中词权重 / 种子总权重，范围 0~1。
     *  命中 = 出现在联网标签（含子串/反向包含/英译）或标题/简介文本。 */
    fun weightedKeywordHit(seedKw: Map<String, Double>, candTags: Set<String>, candText: String): Double {
        if (seedKw.isEmpty()) return 0.0
        val total = seedKw.values.sum().coerceAtLeast(1e-9)
        var acc = 0.0
        for ((kw, w) in seedKw) {
            val hitTag = candTags.any { t -> genreMatches(t, kw) || kw.contains(t) }
            val hitText = genreMatches(candText, kw)
            if (hitTag || hitText) acc += w
        }
        return (acc / total).coerceIn(0.0, 1.0)
    }
}
