package com.ebookreader.ui.recommend

import kotlin.math.sqrt

/** 用户的一个语义兴趣簇（L2 归一化中心向量 + 归一化簇权重 `[0, 1]`）。 */
data class InterestCluster(
    val center: FloatArray,
    val weight: Double,
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is InterestCluster) return false
        return weight == other.weight && center.contentEquals(other.center)
    }

    override fun hashCode(): Int = 31 * center.contentHashCode() + weight.hashCode()
}

/**
 * 端侧书籍语义向量纯算法层（无 Android/ONNX 依赖，供 JVM 单测与离线评测直接验证）：
 * - 合成轻量书籍画像文本与稳定 FNV-1a 64-bit `contentHash`（元数据变化自动感知重算）；
 * - 针对「同时爱看科幻与历史」的多口味读者，用确定性最远点初始化 + 喜爱度加权 K-Means（1~3 簇）
 *   避免单一均值向量把多兴趣平均成“四不像”；
 * - 对 BGE-small-zh 对称余弦区间（无关 ~0.45 → 高度同题材 ~0.85+）做平滑标定到 `[0, 1]`。
 */
object SemanticInterestClusterer {

    /** 合成单本书的轻量语义画像文本（对称编码用，不加检索指令前缀）。 */
    fun buildBookProfileText(
        title: String,
        author: String,
        customTags: Collection<String>,
        description: String,
        topKeywords: Collection<String>,
    ): String {
        val parts = mutableListOf<String>()
        val t = title.trim()
        if (t.isNotEmpty()) parts.add("《$t》")
        val a = author.trim()
        if (a.isNotEmpty() && a != "未知作者") parts.add("作者：$a")
        val cleanTags = customTags.map { it.trim() }
            .filter { it.isNotEmpty() && !UserPreferenceProfileBuilder.isSystemTagName(it) }
            .distinct()
            .take(8)
        if (cleanTags.isNotEmpty()) parts.add("标签：${cleanTags.joinToString(" ")}")
        val kws = topKeywords.map { it.trim() }.filter { it.isNotEmpty() }.distinct().take(15)
        if (kws.isNotEmpty()) parts.add("关键词：${kws.joinToString(" ")}")
        val desc = description.trim().replace(Regex("\\s+"), " ").take(200)
        if (desc.isNotEmpty()) parts.add("简介：$desc")
        return parts.joinToString(" | ")
    }

    /** 合成联网候选书的轻量语义文本。 */
    fun buildOnlineItemText(item: RecommendationItem): String =
        buildBookProfileText(
            title = item.title,
            author = item.author,
            customTags = (item.tags + item.matchedGenres).distinct(),
            description = item.description.take(180),
            topKeywords = emptyList(),
        )

    /** 确定性 64-bit FNV-1a 内容哈希，用于检测书名/标签/简介/关键词变更并增量重算向量。 */
    fun contentHash64(text: String): Long {
        var hash = -3750763034362895579L // 0xcbf29ce484222325
        for (ch in text) {
            hash = (hash xor ch.code.toLong()) * 1099511628211L
        }
        return hash
    }

    /** 两个等长向量的余弦相似度（输入已 L2 归一化，仍做安全归一兜底）。 */
    fun cosine(a: FloatArray, b: FloatArray): Double {
        if (a.isEmpty() || a.size != b.size) return 0.0
        var dot = 0.0
        var na = 0.0
        var nb = 0.0
        for (i in a.indices) {
            val av = a[i].toDouble()
            val bv = b[i].toDouble()
            dot += av * bv
            na += av * av
            nb += bv * bv
        }
        val denom = sqrt(na * nb)
        return if (denom < 1e-9) 0.0 else (dot / denom).coerceIn(-1.0, 1.0)
    }

    /**
     * 将 BGE 余弦相似度平滑映射到 `[0, 1]` 区分区间：
     * 中文 BGE-small-zh 中任意两段不相关中文的基线余弦常在 ~0.40 左右，
     * 通过 `(cos - baseline) / (1 - baseline)` 拉开真实题材相似与无关文本的区分度。
     */
    fun calibrateCosine(rawCosine: Double, baseline: Double = 0.40): Double {
        if (rawCosine <= baseline) return 0.0
        return ((rawCosine - baseline) / (1.0 - baseline)).coerceIn(0.0, 1.0)
    }

    /**
     * 基于用户高喜爱度书籍构建 1~3 个语义兴趣簇（确定性最远点初始化 + 喜爱度加权球面 K-Means）。
     */
    fun buildInterestClusters(
        weightedVectors: List<Pair<FloatArray, Double>>,
        maxClusters: Int = 3,
        iterations: Int = 6,
    ): List<InterestCluster> {
        val valid = weightedVectors.filter { it.first.isNotEmpty() && it.second > 0.0 }
            .sortedByDescending { it.second }
        if (valid.isEmpty()) return emptyList()
        val dim = valid.first().first.size
        val sameDim = valid.filter { it.first.size == dim }
        if (sameDim.isEmpty()) return emptyList()

        val k = when {
            sameDim.size < 4 -> 1
            sameDim.size < 10 -> minOf(2, maxClusters)
            else -> minOf(3, maxClusters)
        }.coerceIn(1, sameDim.size)

        if (k == 1) {
            return listOf(InterestCluster(weightedMean(sameDim, dim), 1.0))
        }

        // 确定性最远点初始化：第 0 个选最高喜爱度书籍，后续每次选与已有中心最大相似度最低（最远）的书籍
        val centers = ArrayList<FloatArray>(k)
        centers.add(normalize(sameDim.first().first))
        val usedIndices = HashSet<Int>().apply { add(0) }
        while (centers.size < k) {
            var bestIdx = -1
            var lowestMaxSim = Double.POSITIVE_INFINITY
            for (i in sameDim.indices) {
                if (i in usedIndices) continue
                val vec = sameDim[i].first
                val maxSim = centers.maxOf { cosine(vec, it) }
                if (maxSim < lowestMaxSim) {
                    lowestMaxSim = maxSim
                    bestIdx = i
                }
            }
            if (bestIdx < 0) break
            usedIndices.add(bestIdx)
            centers.add(normalize(sameDim[bestIdx].first))
        }

        val assignments = IntArray(sameDim.size)
        repeat(iterations) {
            // 分配步
            for (i in sameDim.indices) {
                val vec = sameDim[i].first
                var bestC = 0
                var bestSim = Double.NEGATIVE_INFINITY
                for (c in centers.indices) {
                    val sim = cosine(vec, centers[c])
                    if (sim > bestSim) {
                        bestSim = sim
                        bestC = c
                    }
                }
                assignments[i] = bestC
            }
            // 更新步（喜爱度加权球面均值）
            for (c in centers.indices) {
                val members = sameDim.indices.filter { assignments[it] == c }.map { sameDim[it] }
                if (members.isNotEmpty()) {
                    centers[c] = weightedMean(members, dim)
                }
            }
        }

        // 统计各簇总喜爱度并过滤空簇，按簇权重降序返回
        val clusterList = centers.indices.mapNotNull { c ->
            val totalW = sameDim.indices.filter { assignments[it] == c }.sumOf { sameDim[it].second }
            if (totalW <= 0.0) null else InterestCluster(centers[c], totalW)
        }.sortedByDescending { it.weight }

        val maxW = clusterList.maxOfOrNull { it.weight }?.coerceAtLeast(1e-9) ?: 1.0
        return clusterList.map { it.copy(weight = (it.weight / maxW).coerceIn(0.2, 1.0)) }
    }

    /** 计算候选向量与多兴趣簇的最佳语义匹配分（0 ~ 1）。 */
    fun scoreAgainstClusters(
        candidateVec: FloatArray,
        clusters: List<InterestCluster>,
        baseline: Double = 0.40,
    ): Double {
        if (candidateVec.isEmpty() || clusters.isEmpty()) return 0.0
        var best = 0.0
        for (cluster in clusters) {
            val raw = cosine(candidateVec, cluster.center)
            val calibrated = calibrateCosine(raw, baseline)
            val weighted = calibrated * (0.75 + 0.25 * cluster.weight)
            if (weighted > best) best = weighted
        }
        return best.coerceIn(0.0, 1.0)
    }

    private fun weightedMean(items: List<Pair<FloatArray, Double>>, dim: Int): FloatArray {
        val acc = DoubleArray(dim)
        for ((vec, w) in items) {
            for (i in 0 until dim) acc[i] += vec[i] * w
        }
        return normalize(FloatArray(dim) { acc[it].toFloat() })
    }

    fun normalize(v: FloatArray): FloatArray {
        var norm = 0.0
        for (x in v) norm += x.toDouble() * x.toDouble()
        val denom = sqrt(norm)
        if (denom < 1e-9) return v.copyOf()
        return FloatArray(v.size) { (v[it] / denom).toFloat() }
    }
}
