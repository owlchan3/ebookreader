package com.ebookreader.domain.prompt

import com.ebookreader.domain.model.LoreScopeType
import com.ebookreader.domain.model.LoreTriggerMode
import com.ebookreader.domain.model.LorebookEntry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LorebookMatcherTest {

    @Test
    fun parseKeys_splitsMultipleSeparatorsAndDeduplicates() {
        val parsed = LorebookMatcher.parseKeys("韩立，韩老魔; 厉飞雨、韩立\nHanLi,  ")
        assertEquals(listOf("韩立", "韩老魔", "厉飞雨", "HanLi"), parsed)
        assertEquals("韩立，韩老魔，厉飞雨，HanLi", LorebookMatcher.formatKeys(parsed))
    }

    @Test
    fun match_respectsPriorityBudgetDisabledAndBuildsAliasMap() {
        val entries = listOf(
            LorebookEntry(
                id = 1L,
                scopeType = LoreScopeType.BOOK,
                scopeId = "7",
                title = "世界铁律",
                keys = emptyList(),
                content = "修仙界弱肉强食，境界压制明显。",
                triggerMode = LoreTriggerMode.CONSTANT,
                priority = 90,
            ),
            LorebookEntry(
                id = 2L,
                scopeType = LoreScopeType.BOOK,
                scopeId = "7",
                title = "超预算常驻",
                keys = emptyList(),
                content = "甲".repeat(200),
                triggerMode = LoreTriggerMode.CONSTANT,
                priority = 10,
            ),
            LorebookEntry(
                id = 3L,
                scopeType = LoreScopeType.BOOK,
                scopeId = "7",
                title = "韩立",
                keys = listOf("韩立", "韩老魔", "厉飞雨"),
                content = "行事谨慎，持有掌天瓶。",
                triggerMode = LoreTriggerMode.KEYWORD,
                priority = 80,
            ),
            LorebookEntry(
                id = 4L,
                scopeType = LoreScopeType.BOOK,
                scopeId = "7",
                title = "已禁用人物",
                keys = listOf("韩老魔"),
                content = "不应出现",
                triggerMode = LoreTriggerMode.KEYWORD,
                priority = 100,
                isEnabled = false,
            ),
            LorebookEntry(
                id = 5L,
                scopeType = LoreScopeType.BOOK,
                scopeId = "7",
                title = "未提及角色",
                keys = listOf("南宫婉"),
                content = "掩月宗弟子。",
                triggerMode = LoreTriggerMode.KEYWORD,
                priority = 70,
            ),
        )

        val matched = LorebookMatcher.match(
            entries = entries,
            scanText = "这一段韩老魔祭出青竹蜂云剑。",
            constantBudgetChars = 60,
            triggeredBudgetChars = 200,
        )

        assertEquals(listOf("世界铁律"), matched.constantEntries.map { it.title })
        assertEquals(listOf("韩立"), matched.triggeredEntries.map { it.title })
        assertTrue(matched.constantBlock.contains("弱肉强食"))
        assertTrue(matched.triggeredBlock.contains("掌天瓶"))
        assertFalse(matched.triggeredBlock.contains("不应出现"))
        assertEquals(listOf("韩立", "韩老魔", "厉飞雨"), matched.aliasMap["韩立"])
    }
}
