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

    @Test
    fun collectionWeight_followsBellCurveAndProtectsSmallLibraries() {
        // 极小书库（<=3 本）不误杀共享题材词
        assertEquals(1.0, RecommendationScorer.collectionWeight(df = 2, totalBooks = 2), 1e-6)
        assertEquals(1.0, RecommendationScorer.collectionWeight(df = 3, totalBooks = 3), 1e-6)

        // 100 本书库：孤立专名 (df=1) 低、中频题材词 (df=5) 峰值最高、全库泛词 (df=65) 强衰减
        val wUnique = RecommendationScorer.collectionWeight(df = 1, totalBooks = 100)
        val wSweetSpot = RecommendationScorer.collectionWeight(df = 5, totalBooks = 100)
        val wGeneric = RecommendationScorer.collectionWeight(df = 65, totalBooks = 100)
        assertTrue("Sweet spot ($wSweetSpot) should beat unique proper noun ($wUnique)", wSweetSpot > wUnique * 5)
        assertTrue("Sweet spot ($wSweetSpot) should strongly beat generic filler ($wGeneric)", wSweetSpot > wGeneric * 5)
    }

    @Test
    fun expandByCooccurrence_skipsUbiquitousGenericWords() {
        // 10 本书里有 8 本含「主角」（80% > 35%），不应经由它做共现扩展
        val map = (1L..10L).associateWith { id ->
            val list = mutableListOf<Keyword>()
            if (id <= 8L) list.add(Keyword("主角", 1.0f, 0))
            if (id <= 8L) list.add(Keyword("世界", 0.9f, 1))
            if (id <= 2L) {
                list.add(Keyword("赛博朋克", 1.0f, 2))
                list.add(Keyword("义体", 0.8f, 3))
            }
            list
        }
        val index = RecommendationScorer.buildCooccurrenceIndex(map)
        val expanded = RecommendationScorer.expandByCooccurrence(
            seed = mapOf("主角" to 1.0, "赛博朋克" to 1.0),
            index = index,
            totalBooks = 10,
        )
        assertTrue("Niche cooccurring term '义体' should be expanded", expanded.containsKey("义体"))
        assertFalse("Generic filler '世界' must not be expanded via '主角'", expanded.containsKey("世界"))
    }

    @Test
    fun scoreLocalFusion_prefersUnreadMatchWhileKeepingReadRevisitAndApplyingNegativeFeedback() {
        val profile = RecommendationScorer.Profile(
            preferredGenres = emptyList(),
            topKeywords = listOf("星舰" to 1.0),
            topAuthors = listOf("刘慈欣"),
            authorPenalties = mapOf("不喜作者" to -1.2),
            tagPenalties = mapOf("劝退题材" to -0.9),
        )
        val unread = RecommendationScorer.scoreLocalFusion(
            seedTagWeights = mapOf("硬科幻" to 3.0),
            seedKeywordWeights = mapOf("星舰" to 2.0, "引力" to 1.5),
            seedAuthors = setOf("刘慈欣"),
            seedMetaWords = setOf("宇宙"),
            candTags = setOf("硬科幻"),
            candKeywords = mapOf("星舰" to 1.8, "引力" to 1.2),
            candAuthor = "阿西莫夫",
            candMetaWords = setOf("宇宙"),
            isReadOrFinished = false,
            isSeedBook = false,
            profile = profile,
        )
        val readClassic = RecommendationScorer.scoreLocalFusion(
            seedTagWeights = mapOf("硬科幻" to 3.0),
            seedKeywordWeights = mapOf("星舰" to 2.0, "引力" to 1.5),
            seedAuthors = setOf("刘慈欣"),
            seedMetaWords = setOf("宇宙"),
            candTags = setOf("硬科幻"),
            candKeywords = mapOf("星舰" to 1.8, "引力" to 1.2),
            candAuthor = "阿西莫夫",
            candMetaWords = setOf("宇宙"),
            isReadOrFinished = true,
            isSeedBook = false,
            profile = profile,
        )
        val penalized = RecommendationScorer.scoreLocalFusion(
            seedTagWeights = mapOf("硬科幻" to 3.0),
            seedKeywordWeights = mapOf("星舰" to 2.0),
            seedAuthors = emptySet(),
            seedMetaWords = emptySet(),
            candTags = setOf("硬科幻", "劝退题材"),
            candKeywords = mapOf("星舰" to 1.8),
            candAuthor = "不喜作者",
            candMetaWords = emptySet(),
            isReadOrFinished = false,
            isSeedBook = false,
            profile = profile,
        )
        assertTrue("Unread (${unread.score}) > read revisit (${readClassic.score})", unread.score > readClassic.score)
        assertTrue("Read classic should still remain revisitable (> 0)", readClassic.score > 0.0)
        assertTrue("Negative feedback should reduce score (${penalized.score} < ${unread.score})", penalized.score < unread.score)
    }

    @Test
    fun extractLightweightMetaTokens_extractsCjkAndAsciiFastWithoutDict() {
        val tokens = RecommendationScorer.extractLightweightMetaTokens("三体：黑暗森林 Hard SciFi 科幻史诗")
        assertTrue("三体" in tokens)
        assertTrue("黑暗森林" in tokens)
        assertTrue("科幻" in tokens)
        assertTrue("hard" in tokens)
        assertTrue("scifi" in tokens)
    }
}
