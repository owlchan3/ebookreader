package com.ebookreader.data.network

import org.junit.Assert.assertEquals
import org.junit.Test

class DeepSeekClientRerankTest {

    @Test
    fun parseRerankIndices_maps1BasedLabelsTo0BasedIndicesAndDeduplicates() {
        val modelOutput = """
            1
            段落 3
            1
            10
            0
            2. 最相关
            999
        """.trimIndent()

        // 1 -> 0, 3 -> 2, 10 -> 9 (out of range for count=5), 0 -> -1 (filtered), 2 -> 1
        val indices = DeepSeekClient.parseRerankIndices(modelOutput, chunkCount = 5, topK = 4)
        assertEquals(listOf(0, 2, 1), indices)
    }

    @Test
    fun parseRerankIndices_respectsTopKAndEmptyBounds() {
        val indices = DeepSeekClient.parseRerankIndices("4\n2\n1\n3", chunkCount = 4, topK = 2)
        assertEquals(listOf(3, 1), indices)
        assertEquals(emptyList<Int>(), DeepSeekClient.parseRerankIndices("1\n2", chunkCount = 0, topK = 2))
    }
}
