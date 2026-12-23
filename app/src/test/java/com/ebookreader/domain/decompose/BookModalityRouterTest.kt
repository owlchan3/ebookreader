package com.ebookreader.domain.decompose

import com.ebookreader.domain.model.BookModality
import com.ebookreader.domain.prompt.PromptKeys
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BookModalityRouterTest {

    @Test
    fun modalityForBookType_routesAllFiveModalities() {
        assertEquals(BookModality.NARRATIVE, BookModalityRouter.modalityForBookType("webnovel"))
        assertEquals(BookModality.NARRATIVE, BookModalityRouter.modalityForBookType("classic"))
        assertEquals(BookModality.ARGUMENT, BookModalityRouter.modalityForBookType("humanities"))
        assertEquals(BookModality.ARGUMENT, BookModalityRouter.modalityForBookType("history_academic"))
        assertEquals(BookModality.CONCEPT_STEM, BookModalityRouter.modalityForBookType("stem"))
        assertEquals(BookModality.DISCRETE_REF, BookModalityRouter.modalityForBookType("poetry"))
        assertEquals(BookModality.DISCRETE_REF, BookModalityRouter.modalityForBookType("dictionary"))
        assertEquals(BookModality.DISCRETE_REF, BookModalityRouter.modalityForBookType("collection"))
        assertEquals(BookModality.CLASSICAL_HISTORY, BookModalityRouter.modalityForBookType("history"))
    }

    @Test
    fun discreteRefStrategy_disablesFullMapByDefault_andStemEnablesZeroHallucination() {
        val discrete = BookModalityRouter.strategyFor(BookModality.DISCRETE_REF)
        assertTrue(discrete.defaultDisableFullMap)
        assertFalse(discrete.stemZeroHallucinationMode)
        assertEquals(PromptKeys.DECOMPOSE_MODALITY_DISCRETE_REF, discrete.presetId)

        val stem = BookModalityRouter.strategyFor(BookModality.CONCEPT_STEM)
        assertFalse(stem.defaultDisableFullMap)
        assertTrue(stem.stemZeroHallucinationMode)
        assertEquals(PromptKeys.DECOMPOSE_MODALITY_CONCEPT_STEM, stem.presetId)
        assertTrue(stem.moduleTitles["characters"]!!.contains("公式"))
        assertTrue(stem.moduleTitles["timeline"]!!.contains("前置依赖"))
    }

    @Test
    fun inferModalityHeuristically_detectsPoetryDictionaryStemClassicalAndShortEntries() {
        assertEquals(
            BookModality.DISCRETE_REF,
            BookModalityRouter.inferModalityHeuristically("auto", "唐诗三百首"),
        )
        assertEquals(
            BookModality.DISCRETE_REF,
            BookModalityRouter.inferModalityHeuristically("auto", "现代汉语词典"),
        )
        assertEquals(
            BookModality.CONCEPT_STEM,
            BookModalityRouter.inferModalityHeuristically("auto", "内科学（第9版）教材"),
        )
        assertEquals(
            BookModality.CLASSICAL_HISTORY,
            BookModalityRouter.inferModalityHeuristically("auto", "史记"),
        )
        assertEquals(
            BookModality.CLASSICAL_HISTORY,
            BookModalityRouter.inferModalityHeuristically(
                bookType = "auto",
                bookTitle = "未知古籍",
                chapterTitles = listOf("本纪第一", "本纪第二", "世家第一", "列传第一", "列传第二"),
            ),
        )
        assertEquals(
            BookModality.ARGUMENT,
            BookModalityRouter.inferModalityHeuristically("auto", "政治经济学批判"),
        )
        assertEquals(
            BookModality.DISCRETE_REF,
            BookModalityRouter.inferModalityHeuristically(
                bookType = "auto",
                bookTitle = "杂录",
                chapterTitles = (1..50).map { "篇$it" },
                avgChapterChars = 400,
            ),
        )
    }

    @Test
    fun mapTypeLabel_supportsNewDiscreteAndStemLabels() {
        assertEquals("poetry", BookModalityRouter.mapTypeLabel("诗歌集"))
        assertEquals("dictionary", BookModalityRouter.mapTypeLabel("词典/工具书"))
        assertEquals("stem", BookModalityRouter.mapTypeLabel("医学教材"))
        assertEquals("history", BookModalityRouter.mapTypeLabel("纪传体史书"))
        assertEquals("webnovel", BookModalityRouter.mapTypeLabel("长篇网文"))
    }
}
