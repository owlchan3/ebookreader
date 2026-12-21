package com.ebookreader.ui.recommend

import com.ebookreader.data.network.OnlineBook
import com.ebookreader.data.network.PreferredGenre
import com.ebookreader.domain.model.Keyword
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RecommendationScorerTest {

    @Test
    fun sameAuthor_jaccard_andTitleContainmentWorkAsExpected() {
        assertTrue(RecommendationScorer.sameAuthor("刘慈欣", "刘慈欣 "))
        assertFalse(RecommendationScorer.sameAuthor("刘慈欣", "阿西莫夫"))

        assertEquals(1.0 / 3.0, RecommendationScorer.jaccard(setOf("a", "b"), setOf("b", "c")), 1e-6)
        assertEquals(0.0, RecommendationScorer.jaccard(emptySet(), setOf("a")), 1e-6)

        assertTrue(RecommendationScorer.titleContainment("三体", "三体全集"))
        assertFalse(RecommendationScorer.titleContainment("三体", "沙丘"))
    }

    @Test
    fun qualityGateAndScore_enforcesPixivGateAndRanksMetadataHigher() {
        val pixivPass = OnlineBook(
            key = "p1",
            title = "高收藏同人",
            author = "作者A",
            coverUrl = null,
            description = "完整简介",
            rating = null,
            link = null,
            source = "Pixiv",
            popularity = Math.log10(200.0),
        )
        val pixivLow = pixivPass.copy(key = "p2", popularity = Math.log10(10.0))
        assertTrue(RecommendationScorer.qualityGatePass(pixivPass))
        assertFalse(RecommendationScorer.qualityGatePass(pixivLow))

        val doubanGood = OnlineBook(
            key = "1",
            title = "三体",
            author = "刘慈欣",
            coverUrl = "https://example.com/c.jpg",
            description = "硬科幻史诗。",
            rating = "9.0",
            link = null,
            source = "豆瓣",
            popularity = 3.0,
        )
        val unknownPoor = doubanGood.copy(key = "2", source = "unknown", rating = null, description = null)
        assertTrue(RecommendationScorer.qualityScore(doubanGood) > RecommendationScorer.qualityScore(unknownPoor))
    }

    @Test
    fun scoreCandidate_boostsPreferredGenreAndPenalizesExcludedGenre() {
        val profile = RecommendationScorer.Profile(
            preferredGenres = listOf(
                PreferredGenre(name = "科幻", weight = 2.0),
                PreferredGenre(name = "言情", weight = -2.0),
            ),
            topKeywords = listOf("宇宙" to 1.0, "舰队" to 0.8),
            topAuthors = listOf("刘慈欣"),
        )
        val (sciFiScore, _) = RecommendationScorer.scoreCandidate(
            title = "银河舰队",
            description = "探索宇宙深处的硬核科幻故事",
            tags = listOf("科幻"),
            popularity = 100.0,
            profile = profile,
            searchTag = "科幻",
        )
        val (romanceScore, _) = RecommendationScorer.scoreCandidate(
            title = "都市言情",
            description = "纯粹的现代言情甜宠故事",
            tags = listOf("言情"),
            popularity = 100.0,
            profile = profile,
            searchTag = null,
        )
        assertTrue("Expected preferred sci-fi ($sciFiScore) > excluded romance ($romanceScore)", sciFiScore > romanceScore)
    }

    @Test
    fun cooccurrenceExpansion_discoversCooccurringKeywords() {
        val index = RecommendationScorer.buildCooccurrenceIndex(
            mapOf(
                1L to listOf(Keyword("宇宙", 1.0f, 1), Keyword("星舰", 0.9f, 2)),
                2L to listOf(Keyword("宇宙", 1.0f, 1), Keyword("星舰", 0.8f, 2)),
                3L to listOf(Keyword("古代", 1.0f, 1), Keyword("朝堂", 0.8f, 2)),
            )
        )
        val expanded = RecommendationScorer.expandByCooccurrence(
            seed = mapOf("宇宙" to 1.0),
            index = index,
        )
        assertTrue(expanded.containsKey("星舰"))
        assertFalse(expanded.containsKey("朝堂"))
    }
}
