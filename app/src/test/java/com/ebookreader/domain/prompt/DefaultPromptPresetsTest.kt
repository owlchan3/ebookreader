package com.ebookreader.domain.prompt

import com.ebookreader.domain.model.BookModality
import com.ebookreader.domain.model.PromptCategory
import com.ebookreader.ui.decompose.DecomposePrompts
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DefaultPromptPresetsTest {

    @Test
    fun allBuiltInPresets_haveUniqueIdsAndCoverAllCategoriesAndModalities() {
        val all = DefaultPromptPresets.ALL
        assertEquals(all.size, all.map { it.id }.toSet().size)
        assertTrue(all.all { it.isBuiltIn && it.name.isNotBlank() })

        val categories = all.map { it.category }.toSet()
        assertEquals(PromptCategory.entries.toSet(), categories)

        val decomposeModalities = all
            .filter { it.category == PromptCategory.DECOMPOSE_TEMPLATE }
            .map { it.modality }
            .toSet()
        assertEquals(BookModality.entries.toSet(), decomposeModalities)

        // 验证 5 套内置方案包均存在且首位默认开启全局前置立场（可自由关闭与调序）
        assertEquals(5, DefaultPromptProfiles.ALL.size)
        assertTrue(DefaultPromptProfiles.ALL.all { it.enabledBlockIds.firstOrNull() == PromptKeys.STACK_GLOBAL_STANCE })
        assertNotNull(DefaultPromptPresets.findById(PromptKeys.STACK_GLOBAL_STANCE))

        // 验证 10 块内置积木均具备高可执行密度（无空洞过短草稿）
        val stackBlocks = all.filter { it.category == PromptCategory.STACK_BLOCK }
        assertEquals(10, stackBlocks.size)
        assertTrue(stackBlocks.all { it.systemPrompt.length >= 80 })
    }

    @Test
    fun coreTemplates_renderWithPlainGenreParameters() {
        val mapDeep = DecomposePrompts.mapPrompt("webnovel", "deep")
        assertTrue(mapDeep.contains("具体情节推进与因果"))
        assertTrue(mapDeep.contains("伏笔细节"))
        assertTrue(mapDeep.contains("【梗概】控制在 360 字以内"))
        assertTrue(mapDeep.contains("【关键事件】"))
        assertTrue(mapDeep.contains("【人物】"))

        val mapCompact = DecomposePrompts.mapPrompt("webnovel", "compact")
        assertEquals(
            "请根据以下这一章的开头内容，用中文写一句话粗纲（大致概括本章内容）。控制在 100 字以内，直接输出。",
            mapCompact,
        )

        val summary = DecomposePrompts.bookSummaryPrompt("stem", "standard")
        assertTrue(summary.contains("问题域与知识框架（理工与医学）"))
        assertTrue(summary.contains("2400"))

        val expand = DefaultPromptPresets.findById(PromptKeys.CHAT_RAG_EXPAND_QUERY)
        assertNotNull(expand)
        assertEquals(
            "请扩展以下问题为3个搜索查询：\n韩立怎么筑基",
            PromptTemplateEngine.render(expand!!.userPrompt, mapOf("query" to "韩立怎么筑基")),
        )

        val desc = DefaultPromptPresets.findById(PromptKeys.BOOK_DESCRIPTION_GENERATE)
        assertNotNull(desc)
        assertEquals(
            "以下是一本书前1000字的内容：\n\n正文样本",
            PromptTemplateEngine.render(desc!!.userPrompt, mapOf("sample" to "正文样本")),
        )
    }
}
