package com.ebookreader.data.repository

import org.junit.Assert.assertEquals
import org.junit.Test

class TagQueryRewriteTest {

    @Test
    fun rewriteTagNameInQuery_renamesExactTokensOnly() {
        val rewritten = TagRepositoryImpl.rewriteTagNameInQuery(
            query = "(科幻 AND 经典) OR NO 科幻小说",
            oldName = "科幻",
            newName = "硬科幻",
        )
        assertEquals("(硬科幻 AND 经典) OR NO 科幻小说", rewritten)
    }

    @Test
    fun rewriteTagNameInQuery_preservesOperatorsAndMatchesCaseInsensitively() {
        val rewritten = TagRepositoryImpl.rewriteTagNameInQuery(
            query = "scifi AND (NO History OR SCIFI)",
            oldName = "SciFi",
            newName = "科幻",
        )
        assertEquals("科幻 AND (NO History OR 科幻)", rewritten)
    }
}
