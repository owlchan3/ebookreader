package com.ebookreader.domain.rag

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HybridRrfFusionTest {

    @Test
    fun fuse_computesExactRrfScoresAndBoostsDualChannelHits() {
        val vectorScores = mapOf(
            10L to 0.92, // rank 1
            20L to 0.85, // rank 2
            30L to 0.70, // rank 3
        )
        val bm25Scores = mapOf(
            20L to 8.4,  // rank 1
            40L to 7.1,  // rank 2
            10L to 6.5,  // rank 3
        )

        val fused = HybridRrfFusion.fuse(vectorScores, bm25Scores, k = 60)

        val expected10 = 1.0 / 61.0 + 1.0 / 63.0
        val expected20 = 1.0 / 62.0 + 1.0 / 61.0
        val expected30 = 1.0 / 63.0
        val expected40 = 1.0 / 62.0

        assertEquals(expected10, fused.getValue(10L), 1e-9)
        assertEquals(expected20, fused.getValue(20L), 1e-9)
        assertEquals(expected30, fused.getValue(30L), 1e-9)
        assertEquals(expected40, fused.getValue(40L), 1e-9)

        // 双路命中的 10、20 均排在单路命中的 40、30 前面；且 rank 1+2 > rank 1+3
        assertEquals(listOf(20L, 10L, 40L, 30L), fused.keys.toList())
    }

    @Test
    fun fuse_handlesSingleChannelFallbackGracefully() {
        val bm25Only = HybridRrfFusion.fuse(
            vectorScores = emptyMap(),
            bm25Scores = mapOf(2L to 3.0, 1L to 5.0, 3L to 0.0, 4L to Double.NaN),
        )
        assertEquals(listOf(1L, 2L), bm25Only.keys.toList())

        val vectorOnly = HybridRrfFusion.fuse(
            vectorScores = mapOf(5L to 0.6, 6L to 0.9),
            bm25Scores = emptyMap(),
        )
        assertEquals(listOf(6L, 5L), vectorOnly.keys.toList())

        assertTrue(HybridRrfFusion.fuse(emptyMap(), emptyMap()).isEmpty())
    }

    @Test
    fun fuse_respectsWeightsAndTopNAndDeterministicTieBreak() {
        // 史料模式：BM25 权重 1.4，向量权重 0.8
        val classical = HybridRrfFusion.fuse(
            vectorScores = mapOf(1L to 0.9),
            bm25Scores = mapOf(2L to 5.0),
            k = 60,
            vectorWeight = 0.8,
            bm25Weight = 1.4,
        )
        assertEquals(listOf(2L, 1L), classical.keys.toList())

        val limited = HybridRrfFusion.fuse(
            vectorScores = mapOf(10L to 0.9, 20L to 0.8, 30L to 0.7),
            bm25Scores = emptyMap(),
            vectorTopN = 2,
        )
        assertEquals(listOf(10L, 20L), limited.keys.toList())

        // 分数完全相同时按 chunkId 升序稳定排序
        val tied = HybridRrfFusion.fuse(
            vectorScores = mapOf(99L to 0.5),
            bm25Scores = mapOf(12L to 5.0),
        )
        assertEquals(listOf(12L, 99L), tied.keys.toList())
    }
}
