package com.ebookreader.ui.decompose

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EditorialMarkdownTest {

    @Test
    fun parseInline_rendersCjkAdjacentBoldCodeAndCitations() {
        val line = "作者指出**“包税制”**在运行中会产生**代理损耗**（见 `cost_ratio ** 2`）[§第三章 税制]。"
        val tokens = EditorialMarkdownParser.parseInline(line)

        val boldTexts = tokens.filterIsInstance<EditorialMarkdownParser.Inline.Bold>()
            .map { b -> b.children.filterIsInstance<EditorialMarkdownParser.Inline.Text>().joinToString("") { it.value } }
        assertEquals(listOf("“包税制”", "代理损耗"), boldTexts)

        val code = tokens.filterIsInstance<EditorialMarkdownParser.Inline.Code>().single()
        assertEquals("cost_ratio ** 2", code.value)

        val citation = tokens.filterIsInstance<EditorialMarkdownParser.Inline.Citation>().single()
        assertEquals("第三章 税制", citation.rawRef)
        assertEquals("§第三章 税制", citation.label)
    }

    @Test
    fun parseBlocks_parsesHeadingsListsQuotesAndTables() {
        val md = """
            ### 核心对比

            > 引用原书的一段关键判断。

            - **甲方案**：前期成本低
            - **乙方案**：长期损耗小

            | 维度 | 甲方案 | 乙方案 |
            | --- | --- | --- |
            | 周期 | 短期 | 长期 |
        """.trimIndent()

        val blocks = EditorialMarkdownParser.parseBlocks(md)
        assertEquals(4, blocks.size)
        assertTrue(blocks[0] is EditorialMarkdownParser.Block.Heading)
        assertTrue(blocks[1] is EditorialMarkdownParser.Block.Quote)
        val list = blocks[2] as EditorialMarkdownParser.Block.BulletList
        assertEquals(2, list.items.size)
        val table = blocks[3] as EditorialMarkdownParser.Block.Table
        assertEquals(listOf("维度", "甲方案", "乙方案"), table.headers)
        assertEquals(listOf("周期", "短期", "长期"), table.rows.single())
    }

    @Test
    fun stripForSpeech_removesMarkdownSyntaxAndCitationBrackets() {
        val raw = "在**第四章**中，主角作出了决断 [§第四章 夜渡]，改变了全局。"
        val speech = EditorialMarkdownParser.stripForSpeech(raw)
        assertFalse(speech.contains("**"))
        assertFalse(speech.contains("§"))
        assertTrue(speech.contains("在第四章中，主角作出了决断"))
    }
}
