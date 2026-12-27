package com.ebookreader.ui.recommend

import com.ebookreader.data.network.PreferredGenre
import com.ebookreader.domain.model.Book
import com.ebookreader.domain.model.Keyword
import com.ebookreader.domain.model.PIN_TAG_NAME
import com.ebookreader.domain.model.READ_TAG_NAME
import com.ebookreader.domain.model.Tag
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UserPreferenceProfileBuilderTest {

    private val nowMs = 1_800_000_000_000L
    private val dayMs = 86_400_000L

    private fun sampleBook(
        id: Long,
        title: String,
        author: String = "作者$id",
        readingSeconds: Long = 0L,
        totalChars: Long = 0L,
        totalPages: Int = 100,
        currentPage: Int = 0,
        lastReadDaysAgo: Int = 1,
    ) = Book(
        id = id,
        title = title,
        author = author,
        filePath = "/tmp/$id.epub",
        format = "epub",
        totalPages = totalPages,
        currentPage = currentPage,
        totalReadingTime = readingSeconds,
        totalCharacters = totalChars,
        lastReadTimestamp = nowMs - lastReadDaysAgo * dayMs,
        addedTimestamp = nowMs - 30 * dayMs,
    )

    @Test
    fun externalReadBook_estimatesEquivalentMinutesFromCharacters() {
        val shortNovella = sampleBook(1, "短篇集", totalChars = 30_000L)
        val longEpic = sampleBook(2, "长篇史诗", totalChars = 1_800_000L)
        val noCharsFallback = sampleBook(3, "页数估算", totalChars = 0L, totalPages = 500)

        val shortMin = UserPreferenceProfileBuilder.estimateEquivReadMinutes(shortNovella)
        val epicMin = UserPreferenceProfileBuilder.estimateEquivReadMinutes(longEpic)
        val fallbackMin = UserPreferenceProfileBuilder.estimateEquivReadMinutes(noCharsFallback)

        assertTrue("Epic ($epicMin) should exceed short novella ($shortMin)", epicMin > shortMin * 5)
        assertEquals(500 * 600.0 / 450.0, fallbackMin, 1e-4)

        val shortAff = UserPreferenceProfileBuilder.computeBookAffinity(shortNovella, isRead = true, isPinned = false, nowMs = nowMs)
        val epicAff = UserPreferenceProfileBuilder.computeBookAffinity(longEpic, isRead = true, isPinned = false, nowMs = nowMs)
        assertTrue("Epic affinity ($epicAff) > short affinity ($shortAff)", epicAff > shortAff)
        // 对数压缩防止超长书过度霸榜（字数差 60 倍，affinity 差应在 2.5 倍以内）
        assertTrue("Compression ratio should stay reasonable", epicAff / shortAff < 2.5)
    }

    @Test
    fun recencyWeight_followsSlowFastSlowHillCurve() {
        val w0 = UserPreferenceProfileBuilder.recencyWeight(nowMs, nowMs)
        val w15 = UserPreferenceProfileBuilder.recencyWeight(nowMs - 15 * dayMs, nowMs)
        val w30 = UserPreferenceProfileBuilder.recencyWeight(nowMs - 30 * dayMs, nowMs)
        val w90 = UserPreferenceProfileBuilder.recencyWeight(nowMs - 90 * dayMs, nowMs)
        val w180 = UserPreferenceProfileBuilder.recencyWeight(nowMs - 180 * dayMs, nowMs)
        val w365 = UserPreferenceProfileBuilder.recencyWeight(nowMs - 365 * dayMs, nowMs)

        assertEquals(1.0, w0, 1e-6)
        // 慢：0~15 天几乎不降（降幅 < 0.05）
        assertTrue("Expected plateau in 0..15d: w0=$w0, w15=$w15", (w0 - w15) < 0.05)
        // 快：30~90 天明显拉开区分度（降幅 > 0.30）
        assertTrue("Expected steep transition in 30..90d: w30=$w30, w90=$w90", (w30 - w90) > 0.30)
        // 慢：180~365 天平缓贴近长期底薪（降幅 < 0.05 且保留 >= 0.35 底薪）
        assertTrue("Expected slow tail in 180..365d: w180=$w180, w365=$w365", (w180 - w365) < 0.05)
        assertTrue("Expected floor >= 0.35: w365=$w365", w365 >= 0.35)
    }

    @Test
    fun buildProfile_excludesSystemTagsAndRespectsExplicitPositivePreferenceOnNegativeFeedback() {
        val books = listOf(
            sampleBook(1, "三体", author = "刘慈欣", readingSeconds = 7200L, totalPages = 300, currentPage = 300),
            sampleBook(2, "流浪地球", author = "刘慈欣", readingSeconds = 3600L, totalPages = 200, currentPage = 100),
        )
        val allTags = mapOf(
            1L to listOf(Tag(1, READ_TAG_NAME), Tag(2, PIN_TAG_NAME), Tag(3, "硬科幻")),
            2L to listOf(Tag(3, "硬科幻"), Tag(4, "星际")),
        )
        val allKeywords = mapOf(
            1L to listOf(Keyword("宇宙", 0.9f, 0), Keyword("舰队", 0.7f, 1)),
            2L to listOf(Keyword("宇宙", 0.8f, 0), Keyword("行星", 0.6f, 1)),
        )
        val rawTagPenalties = mapOf(
            "硬科幻" to PenaltyEntry(-1.0, nowMs),
            "后宫" to PenaltyEntry(-0.8, nowMs),
        )
        val built = UserPreferenceProfileBuilder.build(
            books = books,
            allKeywords = allKeywords,
            allBookTags = allTags,
            preferredGenres = listOf(PreferredGenre("硬科幻", weight = 1.0)),
            cooccurrenceIndex = RecommendationScorer.buildCooccurrenceIndex(allKeywords),
            rawTagPenalties = rawTagPenalties,
            nowMs = nowMs,
        )

        val tagNames = built.topTags.map { it.first }
        assertFalse("System tag '已阅' must never enter topTags", READ_TAG_NAME in tagNames)
        assertFalse("System tag '置顶' must never enter topTags", PIN_TAG_NAME in tagNames)
        assertTrue("Custom tag '硬科幻' should be present", "硬科幻" in tagNames)

        // 显式正权重偏好题材「硬科幻」(weight=1.0) 受保护：负反馈最多抵消 50%（>= -0.5）
        assertEquals(-0.5, built.negativeTags.getValue("硬科幻"), 1e-6)
        assertEquals(-0.8, built.negativeTags.getValue("后宫"), 1e-6)
    }

    @Test
    fun penaltyCodecAndDecay_roundTripsAndDecaysOverHalfLife() {
        val map = mapOf(
            "某作者" to PenaltyEntry(-0.9, nowMs - 30 * dayMs),
            "某题材" to PenaltyEntry(-0.5, nowMs),
        )
        val encoded = UserPreferenceProfileBuilder.encodePenalties(map)
        val decoded = UserPreferenceProfileBuilder.decodePenalties(encoded)
        assertEquals(2, decoded.size)
        assertEquals(-0.9, decoded.getValue("某作者").score, 1e-6)

        // 30 天半衰期后应衰减至一半 (-0.45)
        val decayed = UserPreferenceProfileBuilder.decayedPenalty(
            decoded.getValue("某作者"),
            nowMs = nowMs,
            cap = UserPreferenceProfileBuilder.AUTHOR_PENALTY_CAP,
        )
        assertEquals(-0.45, decayed, 1e-4)
    }
}
