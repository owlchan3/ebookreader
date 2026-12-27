package com.ebookreader.data.network

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class Xiu2BookSourceSanitizerTest {

    @Test
    fun sanitizeDescription_rejectsRawJsonObjectAndArray() {
        val rawJinjiangJson = """{"novelid":"123456","authorid":"987","authorname":"测试作者","novelname":"测试小说"}"""
        assertNull(Xiu2BookSourceClient.sanitizeDescription(rawJinjiangJson))
        assertNull(Xiu2BookSourceClient.sanitizeDescription("""[{"a":1}]"""))
        assertNull(Xiu2BookSourceClient.sanitizeDescription("   "))
        assertNull(Xiu2BookSourceClient.sanitizeDescription(null))
    }

    @Test
    fun sanitizeDescription_stripsHtmlAndNormalizesWhitespace() {
        val raw = "  <p>一段精彩的<b>修真</b>故事。</p>\n  主角逆天改命。  "
        assertEquals("一段精彩的 修真 故事。 主角逆天改命。", Xiu2BookSourceClient.sanitizeDescription(raw))
    }
}
