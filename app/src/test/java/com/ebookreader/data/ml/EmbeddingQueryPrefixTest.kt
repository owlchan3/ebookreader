package com.ebookreader.data.ml

import org.junit.Assert.assertEquals
import org.junit.Test

class EmbeddingQueryPrefixTest {

    @Test
    fun formatQueryForRetrieval_prependsOfficialBgePrefixIdempotently() {
        assertEquals(
            "为这个句子生成表示以用于检索相关文章：",
            EmbeddingModel.QUERY_INSTRUCTION_PREFIX,
        )
        val formatted = EmbeddingModel.formatQueryForRetrieval("  韩立怎么筑基？  ")
        assertEquals("为这个句子生成表示以用于检索相关文章：韩立怎么筑基？", formatted)

        // 幂等：重复调用不会叠加两次前缀
        assertEquals(formatted, EmbeddingModel.formatQueryForRetrieval(formatted))
        assertEquals("", EmbeddingModel.formatQueryForRetrieval("   "))
    }
}
