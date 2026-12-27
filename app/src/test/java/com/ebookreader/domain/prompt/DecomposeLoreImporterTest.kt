package com.ebookreader.domain.prompt

import com.ebookreader.data.local.entity.BookDecompositionEntity
import com.ebookreader.domain.model.LoreTriggerMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DecomposeLoreImporterTest {

    @Test
    fun extractFromDecomposition_importsWorldAsConstantAndCharactersAsKeywordIdempotently() {
        val entity = BookDecompositionEntity(
            bookId = 42L,
            bookType = "webnovel",
            tier = "deep",
            outlineJson = "",
            chapterSummariesJson = "[]",
            bookSummary = "总结",
            charactersJson = "",
            timelineJson = "",
            quotesJson = "",
            worldSettingJson = "灵气复苏背景下的现代修仙体系。",
            characterBiosJson = """
                - **韩立**：谨慎稳健，善于隐忍谋划。
                - 厉飞雨（挚友）：性格刚烈，重情重义。
                - 南宫婉：掩月宗结丹修士。
            """.trimIndent(),
            chapterOverviewJson = "",
            extendedReadingJson = "",
            status = "done",
            updatedAt = 0L,
        )

        val firstPass = DecomposeLoreImporter.extractFromDecomposition(
            bookId = 42L,
            entity = entity,
            existingTitles = emptySet(),
        )
        assertEquals(4, firstPass.size)
        assertEquals("世界观与核心设定", firstPass[0].title)
        assertEquals(LoreTriggerMode.CONSTANT, firstPass[0].triggerMode)

        val chars = firstPass.drop(1)
        assertTrue(chars.all { it.triggerMode == LoreTriggerMode.KEYWORD })
        assertEquals(listOf("韩立", "厉飞雨", "南宫婉"), chars.map { it.title })

        // 幂等校验：传入已导入标题后再次提取应返回空列表
        val secondPass = DecomposeLoreImporter.extractFromDecomposition(
            bookId = 42L,
            entity = entity,
            existingTitles = firstPass.map { it.title }.toSet(),
        )
        assertTrue(secondPass.isEmpty())
    }
}
