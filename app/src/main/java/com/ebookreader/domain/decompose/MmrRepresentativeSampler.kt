package com.ebookreader.domain.decompose

import com.ebookreader.domain.model.BookChunk
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.sqrt

/**
 * L1 极速导读档：语义 / MMR（Maximal Marginal Relevance）代表段抽样器（纯 Kotlin）。
 *
 * 替代旧版「盲目截每章前 800 字」的粗糙做法：
 * - 当本书已有本地 `chunk_embeddings` 时，计算全书语料质心并执行 MMR 迭代抽样
 *   `score(i) = lambda * cos(v_i, centroid) - (1 - lambda) * max_{s in S} cos(v_i, v_s)`，
 *   同时保留首/中/尾锚点以兼顾全书跨度与主题多样性；
 * - 当本书尚未完成向量化时，自动退化为「分桶跨度 + 信息密度/核心词覆盖」启发式代表段抽样，0 Token 即可秒级执行。
 */
object MmrRepresentativeSampler {

    data class SampledPassage(
        val chunkId: Long,
        val chunkIndex: Int,
        val chapterTitle: String,
        val snippet: String,
        val score: Double,
        val usedVectors: Boolean,
    )

    /** 将 Room 中 little-endian float32 BLOB 解码为 FloatArray。 */
    fun bytesToFloatArray(bytes: ByteArray): FloatArray {
        if (bytes.size < 4) return FloatArray(0)
        val buf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        val out = FloatArray(bytes.size / 4)
        for (i in out.indices) out[i] = buf.getFloat()
        return out
    }

    /**
     * 从全书分块中抽取最具代表性且覆盖首尾的 [maxSamples] 个代表段。
     *
     * @param chunks 全书分块（任意顺序，内部会按 chunkIndex 排序）
     * @param embeddingsByChunkId `chunkId -> L2 归一化向量`（可为空，空时自动走启发式兜底）
     * @param coreKeywords L0 本地关键词/实体列表（用于无向量时的信息密度打分）
     * @param maxSamples 目标抽样段数（离散条目推荐 10–15，常规极速导读推荐 12–16）
     * @param maxCharsPerSample 每段截取字符上限
     * @param lambda MMR 相关性权重（默认 0.65，平衡核心代表性与多样性）
     */
    fun sample(
        chunks: List<BookChunk>,
        embeddingsByChunkId: Map<Long, FloatArray> = emptyMap(),
        coreKeywords: List<String> = emptyList(),
        maxSamples: Int = 14,
        maxCharsPerSample: Int = 600,
        lambda: Double = 0.65,
    ): List<SampledPassage> {
        if (chunks.isEmpty() || maxSamples <= 0) return emptyList()
        val sorted = chunks.sortedBy { it.chunkIndex }
        val targetCount = maxSamples.coerceAtMost(sorted.size)

        // 过滤极短/版权/纯空白噪声分块（但确保不把全部都过滤光）
        val meaningful = sorted.filter { it.content.trim().length >= 80 }.ifEmpty { sorted }

        val candidatesWithVec = meaningful.mapNotNull { chunk ->
            val vec = embeddingsByChunkId[chunk.id]?.takeIf { it.isNotEmpty() } ?: return@mapNotNull null
            chunk to normalize(vec)
        }

        // 若向量覆盖率 >= 40% 且样本足够，走真正的语义 MMR 抽样
        return if (candidatesWithVec.size >= targetCount && candidatesWithVec.size * 5 >= meaningful.size * 2) {
            sampleWithMmr(candidatesWithVec, targetCount, maxCharsPerSample, lambda)
        } else {
            sampleStratifiedHeuristic(meaningful, coreKeywords, targetCount, maxCharsPerSample)
        }
    }

    private fun sampleWithMmr(
        candidates: List<Pair<BookChunk, FloatArray>>,
        targetCount: Int,
        maxCharsPerSample: Int,
        lambda: Double,
    ): List<SampledPassage> {
        val dim = candidates.first().second.size
        val centroid = FloatArray(dim)
        var validCount = 0
        for ((_, vec) in candidates) {
            if (vec.size == dim) {
                for (d in 0 until dim) centroid[d] += vec[d]
                validCount++
            }
        }
        if (validCount == 0) return emptyList()
        val normCentroid = normalize(centroid)

        // 预计算各分块与全书质心的余弦相似度
        val relevance = DoubleArray(candidates.size) { i ->
            dot(candidates[i].second, normCentroid).toDouble()
        }

        val selectedIndices = mutableListOf<Int>()
        val selectedSet = HashSet<Int>()

        // 先放一个「开头代表锚点」（前 12% 中与质心最相关的块），防止导读漏掉开篇定调
        val headLimit = (candidates.size * 0.12).toInt().coerceAtLeast(1).coerceAtMost(candidates.size)
        var bestHead = 0
        var bestHeadScore = Double.NEGATIVE_INFINITY
        for (i in 0 until headLimit) {
            if (relevance[i] > bestHeadScore) {
                bestHeadScore = relevance[i]
                bestHead = i
            }
        }
        selectedIndices.add(bestHead)
        selectedSet.add(bestHead)

        // 若目标数 >= 3，再固定一个「尾声代表锚点」（后 15% 中与质心最相关的块）
        if (targetCount >= 3 && candidates.size >= 4) {
            val tailStart = (candidates.size * 0.85).toInt().coerceIn(1, candidates.size - 1)
            var bestTail = tailStart
            var bestTailScore = Double.NEGATIVE_INFINITY
            for (i in tailStart until candidates.size) {
                if (i !in selectedSet && relevance[i] > bestTailScore) {
                    bestTailScore = relevance[i]
                    bestTail = i
                }
            }
            if (selectedSet.add(bestTail)) {
                selectedIndices.add(bestTail)
            }
        }

        // MMR 迭代补齐剩余名额：最大化 lambda * relevance - (1 - lambda) * maxSimToSelected
        val usedChapters = selectedIndices.map { candidates[it].first.chapterTitle }.toMutableSet()
        while (selectedIndices.size < targetCount) {
            var bestIdx = -1
            var bestMmr = Double.NEGATIVE_INFINITY
            for (i in candidates.indices) {
                if (i in selectedSet) continue
                val vec = candidates[i].second
                var maxSim = 0.0
                for (selIdx in selectedIndices) {
                    val sim = dot(vec, candidates[selIdx].second).toDouble()
                    if (sim > maxSim) maxSim = sim
                }
                // 同一章节轻微惩罚，鼓励跨章节多样性覆盖
                val sameChapterPenalty = if (candidates[i].first.chapterTitle.isNotBlank() &&
                    candidates[i].first.chapterTitle in usedChapters &&
                    candidates.size > targetCount * 2
                ) 0.08 else 0.0
                val mmr = lambda * relevance[i] - (1.0 - lambda) * maxSim - sameChapterPenalty
                if (mmr > bestMmr) {
                    bestMmr = mmr
                    bestIdx = i
                }
            }
            if (bestIdx < 0) break
            selectedIndices.add(bestIdx)
            selectedSet.add(bestIdx)
            candidates[bestIdx].first.chapterTitle.takeIf { it.isNotBlank() }?.let { usedChapters.add(it) }
        }

        // 按原书阅读顺序（chunkIndex ASC）排好返回，便于 LLM 把握起承转合
        return selectedIndices
            .sortedBy { candidates[it].first.chunkIndex }
            .map { idx ->
                val chunk = candidates[idx].first
                SampledPassage(
                    chunkId = chunk.id,
                    chunkIndex = chunk.chunkIndex,
                    chapterTitle = chunk.chapterTitle.ifBlank { "片段 #${chunk.chunkIndex + 1}" },
                    snippet = cleanSnippet(chunk.content, maxCharsPerSample),
                    score = relevance[idx],
                    usedVectors = true,
                )
            }
    }

    private fun sampleStratifiedHeuristic(
        candidates: List<BookChunk>,
        coreKeywords: List<String>,
        targetCount: Int,
        maxCharsPerSample: Int,
    ): List<SampledPassage> {
        val kwLower = coreKeywords.map { it.trim().lowercase() }.filter { it.length >= 2 }.distinct().take(30)
        val picked = mutableListOf<SampledPassage>()
        val n = candidates.size

        for (bucket in 0 until targetCount) {
            val start = (bucket * n) / targetCount
            val end = (((bucket + 1) * n) / targetCount).coerceAtLeast(start + 1).coerceAtMost(n)
            var bestChunk = candidates[start]
            var bestScore = Double.NEGATIVE_INFINITY
            for (i in start until end) {
                val c = candidates[i]
                val score = heuristicDensityScore(c.content, kwLower)
                if (score > bestScore) {
                    bestScore = score
                    bestChunk = c
                }
            }
            picked.add(
                SampledPassage(
                    chunkId = bestChunk.id,
                    chunkIndex = bestChunk.chunkIndex,
                    chapterTitle = bestChunk.chapterTitle.ifBlank { "片段 #${bestChunk.chunkIndex + 1}" },
                    snippet = cleanSnippet(bestChunk.content, maxCharsPerSample),
                    score = bestScore,
                    usedVectors = false,
                )
            )
        }
        return picked.distinctBy { it.chunkIndex }.sortedBy { it.chunkIndex }
    }

    private fun heuristicDensityScore(content: String, keywordsLower: List<String>): Double {
        val trimmed = content.trim()
        if (trimmed.isEmpty()) return 0.0
        val lengthScore = (trimmed.length.coerceAtMost(1200) / 1200.0) * 0.5
        if (keywordsLower.isEmpty()) {
            // 无关键词时以文本有效字符多样性估分
            val uniqueChars = trimmed.take(600).toSet().size
            return lengthScore + (uniqueChars / 300.0).coerceAtMost(1.0) * 0.5
        }
        val lower = trimmed.lowercase()
        var kwHits = 0
        for (kw in keywordsLower) {
            if (lower.contains(kw)) kwHits++
        }
        val kwScore = (kwHits.toDouble() / keywordsLower.size.coerceAtMost(10)) * 1.0
        return lengthScore + kwScore
    }

    private fun cleanSnippet(content: String, maxChars: Int): String {
        val compact = content.trim().replace(Regex("""\n{3,}"""), "\n\n")
        if (compact.length <= maxChars) return compact
        // 尽量在句末截断，避免半截句子
        val cut = compact.take(maxChars)
        val lastBreak = maxOf(cut.lastIndexOf('。'), cut.lastIndexOf('\n'), cut.lastIndexOf('！'), cut.lastIndexOf('？'))
        return if (lastBreak >= maxChars * 2 / 3) {
            cut.substring(0, lastBreak + 1)
        } else {
            "$cut…"
        }
    }

    private fun normalize(v: FloatArray): FloatArray {
        var normSq = 0.0
        for (x in v) normSq += x * x
        if (normSq <= 1e-12) return v.copyOf()
        val inv = (1.0 / sqrt(normSq)).toFloat()
        return FloatArray(v.size) { v[it] * inv }
    }

    private fun dot(a: FloatArray, b: FloatArray): Float {
        var sum = 0f
        val n = minOf(a.size, b.size)
        for (i in 0 until n) sum += a[i] * b[i]
        return sum
    }
}
