package com.ebookreader.domain.decompose

import com.ebookreader.domain.model.BookChunk
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder

class MmrRepresentativeSamplerTest {

    private fun makeChunk(id: Long, idx: Int, title: String, content: String) = BookChunk(
        id = id,
        bookId = 1L,
        chunkIndex = idx,
        chapterTitle = title,
        content = content,
        charOffset = idx * 1000,
    )

    @Test
    fun sampleWithVectors_usesMmrDiversityAndPreservesReadingOrder() {
        val chunks = (0 until 10).map { i ->
            makeChunk(
                id = i + 1L,
                idx = i,
                title = "第${i + 1}章",
                content = "这是第${i + 1}章的正文内容。".repeat(12),
            )
        }
        // Chunks 0..4 cluster around [1, 0, 0]; chunks 5..9 represent diverse orthogonal themes
        val embeddings = mapOf(
            1L to floatArrayOf(1f, 0f, 0f),
            2L to floatArrayOf(0.99f, 0.05f, 0f),
            3L to floatArrayOf(0.98f, 0.02f, 0.01f),
            4L to floatArrayOf(0.97f, 0.01f, 0f),
            5L to floatArrayOf(0.5f, 0.86f, 0f),
            6L to floatArrayOf(0.5f, 0f, 0.86f),
            7L to floatArrayOf(0.4f, 0.6f, 0.6f),
            8L to floatArrayOf(0.3f, 0.9f, 0.1f),
            9L to floatArrayOf(0.3f, 0.1f, 0.9f),
            10L to floatArrayOf(0.6f, 0.6f, 0.5f),
        )

        val sampled = MmrRepresentativeSampler.sample(
            chunks = chunks,
            embeddingsByChunkId = embeddings,
            maxSamples = 5,
            maxCharsPerSample = 100,
            lambda = 0.6,
        )

        assertEquals(5, sampled.size)
        assertTrue(sampled.all { it.usedVectors })
        // 必须按原书阅读顺序递增
        assertEquals(sampled.map { it.chunkIndex }.sorted(), sampled.map { it.chunkIndex })
        // 应包含尾声锚点（后 15%）与多样主题分块，而不是全部挤在 0..4
        assertTrue(sampled.any { it.chunkIndex >= 5 })
        assertTrue(sampled.any { it.chunkIndex == 9 })
    }

    @Test
    fun sampleWithoutVectors_fallsBackToStratifiedKeywordDensitySampling() {
        val chunks = (0 until 12).map { i ->
            val body = if (i % 3 == 1) {
                "韩立在天南修仙界突破筑基期，获得掌天瓶。".repeat(10)
            } else {
                "普通日常过渡描写，微风吹过山谷。".repeat(10)
            }
            makeChunk(id = i + 1L, idx = i, title = "第${i + 1}章", content = body)
        }

        val sampled = MmrRepresentativeSampler.sample(
            chunks = chunks,
            embeddingsByChunkId = emptyMap(),
            coreKeywords = listOf("韩立", "掌天瓶", "筑基期"),
            maxSamples = 4,
            maxCharsPerSample = 120,
        )

        assertEquals(4, sampled.size)
        assertTrue(sampled.none { it.usedVectors })
        // 每个分桶应优先挑中含核心关键词的 chunk (1, 4, 7, 10)
        assertEquals(listOf(1, 4, 7, 10), sampled.map { it.chunkIndex })
    }

    @Test
    fun bytesToFloatArray_decodesLittleEndianFloat32Correctly() {
        val expected = floatArrayOf(0.25f, -0.5f, 1.0f, 0.125f)
        val buf = ByteBuffer.allocate(expected.size * 4).order(ByteOrder.LITTLE_ENDIAN)
        expected.forEach { buf.putFloat(it) }
        val decoded = MmrRepresentativeSampler.bytesToFloatArray(buf.array())
        assertEquals(expected.size, decoded.size)
        for (i in expected.indices) {
            assertEquals(expected[i], decoded[i], 1e-6f)
        }
        assertFalse(MmrRepresentativeSampler.bytesToFloatArray(ByteArray(0)).isNotEmpty())
    }
}
