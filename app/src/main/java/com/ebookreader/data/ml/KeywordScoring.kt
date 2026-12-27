package com.ebookreader.data.ml

import kotlin.math.exp
import kotlin.math.pow

/**
 * 关键词提取的纯计算核心（无 Android 依赖，供 JVM 单测直接验证）：
 * - 亚线性 TF（缓解主角名/高频词垄断）；
 * - 分块分布度 Dispersion（压低仅在单章扎堆的局部龙套/事件词）；
 * - 比例缩放 MMR（修复原始 `score - 0.6` 在大 TF-IDF 尺度下失效的问题）；
 * - 幂次平滑 + `[0.15, 1.0]` 区间映射（兼顾头部区分度与腰部题材词梯队）。
 */
internal object KeywordScoring {

    const val DEFAULT_MMR_LAMBDA = 0.65
    const val NORMALIZED_MIN = 0.15
    const val NORMALIZED_MAX = 1.0

    /** 亚线性词频：`f^0.65`，压缩超长篇里单一超高频词的绝对垄断。 */
    fun sublinearTf(freq: Int): Double {
        if (freq <= 0) return 0.0
        return freq.toDouble().pow(0.65)
    }

    /**
     * 跨分块分布度系数（0.45 ~ 1.0）：
     * - 短书（`totalChunks <= 3`）不做惩罚，直接返回 `1.0`；
     * - 长书中只出现在个别分块的局部词降至 ~0.47，贯穿全书的主题词平滑趋近 1.0。
     */
    fun dispersionFactor(chunkDf: Int, totalChunks: Int): Double {
        if (totalChunks <= 3) return 1.0
        if (chunkDf <= 0) return 0.75 // 兜底（未统计分块分布时给中性系数）
        val ratio = (chunkDf.toDouble() / totalChunks.toDouble()).coerceIn(0.0, 1.0)
        return 0.45 + 0.55 * (1.0 - exp(-ratio / 0.12))
    }

    /** 单候选综合原始分 = 亚线性 TF × IDF × 词性权重 × 全书分布度。 */
    fun scoreCandidate(
        freq: Int,
        idf: Double,
        posWeight: Double,
        chunkDf: Int,
        totalChunks: Int,
    ): Double = sublinearTf(freq) * idf * posWeight * dispersionFactor(chunkDf, totalChunks)

    /** 词项间字面/子串相似度（0 ~ 1），供 MMR 去重使用。 */
    fun termSimilarity(
        term: String,
        selected: String,
        isZhiName: (String) -> Boolean = { false },
    ): Double {
        if (term == selected) return 1.0
        if (selected.contains(term)) return 1.0
        if (!isZhiName(term) && term.contains(selected)) return 1.0
        // 非子串但字符高度重叠（如「宇宙舰队」vs「星际舰队」）：按字集 Jaccard 给温和相似惩罚
        val a = term.toSet()
        val b = selected.toSet()
        val inter = a.intersect(b).size
        if (inter == 0) return 0.0
        val union = a.size + b.size - inter
        val jaccard = inter.toDouble() / union.toDouble()
        return if (jaccard >= 0.5) jaccard * 0.7 else 0.0
    }

    /**
     * 比例缩放 MMR 去近义：
     * `mmrScore = score * (1 - lambda * maxSim)`，不受原始 TF-IDF 量纲影响。
     */
    fun mmrSelect(
        scored: List<Pair<String, Double>>,
        topN: Int,
        lambda: Double = DEFAULT_MMR_LAMBDA,
        isZhiName: (String) -> Boolean = { false },
    ): List<Pair<String, Double>> {
        if (scored.isEmpty() || topN <= 0) return emptyList()
        val remaining = scored.toMutableList()
        val selected = mutableListOf<String>()
        val result = mutableListOf<Pair<String, Double>>()

        while (remaining.isNotEmpty() && result.size < topN) {
            var bestIdx = -1
            var bestMmr = Double.NEGATIVE_INFINITY
            for ((i, entry) in remaining.withIndex()) {
                val (term, score) = entry
                var maxSim = 0.0
                for (sel in selected) {
                    val sim = termSimilarity(term, sel, isZhiName)
                    if (sim > maxSim) maxSim = sim
                    if (maxSim >= 1.0) break
                }
                val mmrScore = score * (1.0 - lambda * maxSim)
                if (mmrScore > bestMmr) {
                    bestMmr = mmrScore
                    bestIdx = i
                }
            }
            val (term, score) = remaining.removeAt(bestIdx)
            selected.add(term)
            result.add(term to score)
        }
        return result
    }

    /**
     * 幂次平滑 + 区间归一（[0.15, 1.0]）：
     * 保留头部区分度，同时避免中腰部题材词全部被压扁在 0.05。
     */
    fun normalizeWeights(scored: List<Pair<String, Double>>): List<Pair<String, Double>> {
        if (scored.isEmpty()) return emptyList()
        val sorted = scored.sortedByDescending { it.second }
        if (sorted.size == 1) return listOf(sorted.first().first to NORMALIZED_MAX)

        val compressed = sorted.map { (t, s) -> t to s.coerceAtLeast(0.0).pow(0.55) }
        val maxC = compressed.first().second
        val minC = compressed.last().second
        val span = maxC - minC
        if (span < 1e-9) {
            return compressed.map { (t, _) -> t to NORMALIZED_MAX }
        }
        val range = NORMALIZED_MAX - NORMALIZED_MIN
        return compressed.map { (t, c) ->
            val mapped = NORMALIZED_MIN + range * ((c - minC) / span)
            t to mapped.coerceIn(NORMALIZED_MIN, NORMALIZED_MAX)
        }
    }
}
