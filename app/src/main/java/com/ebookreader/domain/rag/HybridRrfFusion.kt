package com.ebookreader.domain.rag

/**
 * 纯 Kotlin RRF（Reciprocal Rank Fusion）多路排名融合器。
 *
 * 对向量语义通道与 BM25 词法通道分别取 Top-N 排序（1-based 排名），按
 * `score = vectorWeight / (k + rank_vec) + bm25Weight / (k + rank_bm25)` 融合，
 * 既避免不同打分尺度直接相加的量纲冲突，也保留专名/公式/古文词汇的精确命中。
 */
object HybridRrfFusion {

    const val DEFAULT_K = 60

    fun fuse(
        vectorScores: Map<Long, Double>,
        bm25Scores: Map<Long, Double>,
        k: Int = DEFAULT_K,
        vectorTopN: Int = 120,
        bm25TopN: Int = 120,
        vectorWeight: Double = 1.0,
        bm25Weight: Double = 1.0,
    ): Map<Long, Double> {
        val safeK = k.coerceAtLeast(1)
        val fused = HashMap<Long, Double>()

        if (vectorWeight > 0.0 && vectorTopN > 0 && vectorScores.isNotEmpty()) {
            val rankedVector = vectorScores.entries
                .asSequence()
                .filter { it.value > 0.0 && it.value.isFinite() }
                .sortedWith(
                    compareByDescending<Map.Entry<Long, Double>> { it.value }
                        .thenBy { it.key }
                )
                .take(vectorTopN)
            var rank = 1
            for (entry in rankedVector) {
                val contribution = vectorWeight / (safeK + rank)
                fused[entry.key] = (fused[entry.key] ?: 0.0) + contribution
                rank++
            }
        }

        if (bm25Weight > 0.0 && bm25TopN > 0 && bm25Scores.isNotEmpty()) {
            val rankedBm25 = bm25Scores.entries
                .asSequence()
                .filter { it.value > 0.0 && it.value.isFinite() }
                .sortedWith(
                    compareByDescending<Map.Entry<Long, Double>> { it.value }
                        .thenBy { it.key }
                )
                .take(bm25TopN)
            var rank = 1
            for (entry in rankedBm25) {
                val contribution = bm25Weight / (safeK + rank)
                fused[entry.key] = (fused[entry.key] ?: 0.0) + contribution
                rank++
            }
        }

        if (fused.isEmpty()) return emptyMap()

        val ordered = LinkedHashMap<Long, Double>(fused.size)
        fused.entries
            .sortedWith(
                compareByDescending<Map.Entry<Long, Double>> { it.value }
                    .thenBy { it.key }
            )
            .forEach { ordered[it.key] = it.value }
        return ordered
    }
}
