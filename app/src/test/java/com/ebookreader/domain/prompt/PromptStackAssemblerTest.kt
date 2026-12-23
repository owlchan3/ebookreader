package com.ebookreader.domain.prompt

import com.ebookreader.domain.model.LoreScopeType
import com.ebookreader.domain.model.LoreTriggerMode
import com.ebookreader.domain.model.LorebookEntry
import com.ebookreader.domain.model.PromptCategory
import com.ebookreader.domain.model.PromptPreset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PromptStackAssemblerTest {

    @Test
    fun assemble_keepsStaticPrefixByteIdenticalAcrossDifferentDynamicTurns() {
        val globalStance = "全局立场：客观分析《{{book_title}}》。"
        val blocks = listOf(
            PromptPreset(
                id = "b1",
                category = PromptCategory.STACK_BLOCK,
                name = "证据分层",
                description = "",
                systemPrompt = "按证据强度分层。",
                userPrompt = "",
                isBuiltIn = true,
            )
        )
        val constantEntry = LorebookEntry(
            id = 1L,
            scopeType = LoreScopeType.BOOK,
            scopeId = "1",
            title = "核心设定",
            keys = emptyList(),
            content = "三体星系有三颗恒星。",
            triggerMode = LoreTriggerMode.CONSTANT,
            priority = 90,
        )
        val triggeredA = LorebookEntry(
            id = 2L,
            scopeType = LoreScopeType.BOOK,
            scopeId = "1",
            title = "叶文洁",
            keys = listOf("叶文洁"),
            content = "红岸基地天体物理学家。",
            triggerMode = LoreTriggerMode.KEYWORD,
        )
        val triggeredB = LorebookEntry(
            id = 3L,
            scopeType = LoreScopeType.BOOK,
            scopeId = "1",
            title = "罗辑",
            keys = listOf("罗辑"),
            content = "面壁者，提出黑暗森林法则。",
            triggerMode = LoreTriggerMode.KEYWORD,
        )

        val turn1 = PromptStackAssembler.assemble(
            globalStance = globalStance,
            activeBlocks = blocks,
            matchedLore = LorebookMatcher.match(listOf(constantEntry, triggeredA, triggeredB), "叶文洁为何按下发射键"),
            staticBookContext = "【章节目录】\n· 第一章\n· 第二章",
            dynamicRagContext = "【第一章】红岸基地往事",
            variables = mapOf("book_title" to "三体"),
        )
        val turn2 = PromptStackAssembler.assemble(
            globalStance = globalStance,
            activeBlocks = blocks,
            matchedLore = LorebookMatcher.match(listOf(constantEntry, triggeredA, triggeredB), "罗辑的威慑纪元"),
            staticBookContext = "【章节目录】\n· 第一章\n· 第二章",
            dynamicRagContext = "【第十二章】黑暗森林",
            variables = mapOf("book_title" to "三体"),
        )

        // DeepSeek Context Caching 核心不变量：静态前缀逐字一致
        assertEquals(turn1.staticSystemPrompt, turn2.staticSystemPrompt)
        assertTrue(turn1.staticSystemPrompt.startsWith("全局立场：客观分析《三体》。"))
        assertTrue(turn1.staticSystemPrompt.contains("三体星系有三颗恒星"))
        assertFalse(turn1.staticSystemPrompt.contains("叶文洁"))
        assertFalse(turn1.staticSystemPrompt.contains("罗辑"))

        // 绿灯词条与动态 RAG 均位于 dynamicUserPrefix（@D 底部注入）
        assertTrue(turn1.dynamicUserPrefix.contains("叶文洁"))
        assertTrue(turn1.dynamicUserPrefix.contains("红岸基地往事"))
        assertTrue(turn2.dynamicUserPrefix.contains("罗辑"))
        assertTrue(turn2.dynamicUserPrefix.contains("黑暗森林"))
    }
}
