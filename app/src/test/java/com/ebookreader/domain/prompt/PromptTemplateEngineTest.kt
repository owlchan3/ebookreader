package com.ebookreader.domain.prompt

import org.junit.Assert.assertEquals
import org.junit.Test

class PromptTemplateEngineTest {

    @Test
    fun render_replacesStandardVariablesAndAllowsWhitespaceInsideBraces() {
        val template = "《{{book_title}}》（{{ author }}）第{{chapter_title}}章：{{selected_text}}"
        val rendered = PromptTemplateEngine.render(
            template,
            mapOf(
                "book_title" to "史记",
                "author" to "司马迁",
                "chapter_title" to "项羽本纪",
                "selected_text" to "力拔山兮气盖世",
            ),
        )
        assertEquals("《史记》（司马迁）第项羽本纪章：力拔山兮气盖世", rendered)
    }

    @Test
    fun render_isSinglePassAndDoesNotReExpandInjectedPlaceholders() {
        val template = "书名：{{book_title}}，作者：{{author}}"
        val rendered = PromptTemplateEngine.render(
            template,
            mapOf(
                "book_title" to "{{author}}的笔记",
                "author" to "张三",
            ),
        )
        assertEquals("书名：{{author}}的笔记，作者：张三", rendered)
    }

    @Test
    fun render_keepsUnknownPlaceholdersIntact() {
        val template = "已知={{book_title}}，未知={{unknown_var}}"
        val rendered = PromptTemplateEngine.render(
            template,
            mapOf("book_title" to "三体"),
        )
        assertEquals("已知=三体，未知={{unknown_var}}", rendered)
    }

    @Test
    fun extractPlaceholders_preservesFirstSeenOrderAndDeduplicates() {
        val template = "{{book_title}} - {{ author }} - {{book_title}} - {{user_goal}}"
        assertEquals(
            listOf("book_title", "author", "user_goal"),
            PromptTemplateEngine.extractPlaceholders(template),
        )
    }
}
