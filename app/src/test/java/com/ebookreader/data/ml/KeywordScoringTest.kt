package com.ebookreader.data.ml

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class KeywordScoringTest {

    @Test
    fun sublinearTf_compressesExtremeFrequencyDominance() {
        val protagonist = KeywordScoring.sublinearTf(2000)
        val theme = KeywordScoring.sublinearTf(50)
        // 原始频次比 40:1，亚线性压缩后显著收窄（约 11:1）
        val ratio = protagonist / theme
        assertTrue("Expected ratio < 15, got $ratio", ratio < 15.0)
        assertTrue("Expected protagonist > theme", protagonist > theme)
    }

    @Test
    fun dispersionFactor_penalizesSingleChunkBurstAndPreservesBookWideThemes() {
        val localBurst = KeywordScoring.dispersionFactor(chunkDf = 1, totalChunks = 200)
        val wideTheme = KeywordScoring.dispersionFactor(chunkDf = 80, totalChunks = 200)
        assertTrue("Expected wideTheme ($wideTheme) significantly > localBurst ($localBurst)", wideTheme > localBurst * 1.8)
        assertEquals(1.0, KeywordScoring.dispersionFactor(chunkDf = 1, totalChunks = 2), 1e-6)
    }

    @Test
    fun mmrSelect_proportionalPenaltyActuallyDemotesRedundantHighScaleTerms() {
        // 模拟真实大尺度 TF-IDF（数千量级）：旧版 `score - 0.6` 几乎无效，新版比例惩罚会把冗余词降到独立词之后
        val scored = listOf(
            "星际联邦" to 5000.0,
            "联邦" to 4800.0,       // 是「星际联邦」的子串，受 65% 比例惩罚 → 1680
            "曲率引擎" to 3200.0,   // 独立高价值主题词 → 3200
        )
        val selected = KeywordScoring.mmrSelect(scored, topN = 3)
        assertEquals(listOf("星际联邦", "曲率引擎", "联邦"), selected.map { it.first })
    }

    @Test
    fun normalizeWeights_preservesHierarchyWithoutCrushingMidTier() {
        val normalized = KeywordScoring.normalizeWeights(
            listOf(
                "主角" to 800.0,
                "修仙" to 350.0,
                "宗门" to 200.0,
                "炼丹" to 120.0,
                "剑道" to 30.0,
            )
        ).toMap()
        assertEquals(1.0, normalized.getValue("主角"), 1e-6)
        assertEquals(0.15, normalized.getValue("剑道"), 1e-6)
        assertTrue("Mid-tier '修仙' should stay clearly visible (> 0.55)", normalized.getValue("修仙") > 0.55)
        assertTrue("Mid-tier '宗门' should not be crushed (< 0.40)", normalized.getValue("宗门") > 0.40)
        assertTrue(normalized.getValue("主角") > normalized.getValue("修仙"))
        assertTrue(normalized.getValue("修仙") > normalized.getValue("宗门"))
    }
}
