package com.ebookreader.ui.recommend

import com.ebookreader.data.network.OnlineBook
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
import kotlin.random.Random

class RecommendationRankerTest {

    @Test
    fun mergeOnlineBooks_deduplicatesCrossSourceAndCombinesRichestMetadata() {
        val douban = OnlineBook(
            key = "db:1001",
            title = "三体（全三册）",
            author = "刘慈欣",
            coverUrl = null,
            description = "出版 重庆出版社 · 2008",
            rating = "9.4",
            link = "https://book.douban.com/subject/1001/",
            source = "豆瓣",
            popularity = 5.0,
            tags = emptyList(),
        )
        val weread = OnlineBook(
            key = "wr:9001",
            title = "三体",
            author = "刘慈欣",
            coverUrl = "https://cdn.weread.qq.com/santi.jpg",
            description = "文化大革命如火如荼进行的同时，军方探寻外星文明的绝秘计划红岸工程取得了突破性进展。",
            rating = null,
            link = "https://weread.qq.com/book/9001",
            source = "微信读书",
            popularity = 4.2,
            tags = listOf("硬科幻", "宇宙"),
        )
        val merged = RecommendationRanker.mergeOnlineBooks(listOf(douban to 0.0, weread to 0.0))
        assertEquals(1, merged.size)
        val book = merged.first().first
        assertEquals("9.4", book.rating)
        assertEquals("https://cdn.weread.qq.com/santi.jpg", book.coverUrl)
        assertTrue("Should prefer real intro over meta-only publisher text", book.description!!.contains("红岸工程"))
        assertTrue("硬科幻" in book.tags)
    }

    @Test
    fun generateSearchQueries_excludesSystemTagsAndHeavyNegativeFeedback() {
        val now = 1_800_000_000_000L
        val books = listOf(
            Book(1, "三体", "刘慈欣", filePath = "/a", format = "epub", totalReadingTime = 7200, lastReadTimestamp = now),
        )
        val built = UserPreferenceProfileBuilder.build(
            books = books,
            allKeywords = mapOf(1L to listOf(Keyword("宇宙", 0.9f, 0), Keyword("劝退词", 0.9f, 1))),
            allBookTags = mapOf(1L to listOf(Tag(1, READ_TAG_NAME), Tag(2, PIN_TAG_NAME), Tag(3, "硬科幻"))),
            preferredGenres = listOf(PreferredGenre("赛博朋克", 1.5)),
            cooccurrenceIndex = emptyMap(),
            rawTagPenalties = mapOf("劝退词" to PenaltyEntry(-0.9, now)),
            nowMs = now,
        )
        val queries = RecommendationRanker.generateSearchQueries(built, count = 4, random = Random(42))
        assertFalse(READ_TAG_NAME in queries)
        assertFalse(PIN_TAG_NAME in queries)
        assertFalse("Heavy negative tag must be excluded from search queries", "劝退词" in queries)
        assertTrue("Expected positive preference or custom tag in queries: $queries", "赛博朋克" in queries || "硬科幻" in queries)
    }

    @Test
    fun rerankWithMmr_enforcesAuthorSourceCapsAndInterleavesLocalOnline() {
        val candidates = listOf(
            RecommendationItem(false, 0, "书1", "同一作者", null, "", "「科幻」题材推荐", "起点", null, "qd:1", 0.95, matchedGenres = listOf("科幻")),
            RecommendationItem(false, 0, "书2", "同一作者", null, "", "「科幻」题材推荐", "豆瓣", null, "db:2", 0.92, matchedGenres = listOf("科幻")),
            RecommendationItem(false, 0, "书3", "作者B", null, "", "「科幻」题材推荐", "起点", null, "qd:3", 0.90, matchedGenres = listOf("科幻")),
            RecommendationItem(false, 0, "书4", "作者C", null, "", "「科幻」题材推荐", "起点", null, "qd:4", 0.88, matchedGenres = listOf("科幻")),
            RecommendationItem(false, 0, "书5", "作者D", null, "", "「历史」题材推荐", "微信读书", null, "wr:5", 0.85, matchedGenres = listOf("历史")),
            RecommendationItem(false, 0, "书6", "作者E", null, "", "「推理」题材推荐", "Bangumi", null, "bgm:6", 0.80, matchedGenres = listOf("推理")),
        )
        val reranked = RecommendationRanker.rerankWithMmr(
            candidates = candidates,
            targetCount = 5,
            maxPerAuthor = 1,
            maxPerSource = 2,
            explorationSlots = 1,
            random = Random(7),
        )
        assertEquals(5, reranked.size)
        // 同作者硬上限为 1
        assertEquals(1, reranked.count { it.author == "同一作者" })
        // 源多样性（起点在主选阶段不超 2 本）
        assertTrue(reranked.map { it.source }.toSet().size >= 3)

        // 本地与联网交错混排保持高分书靠前
        val locals = listOf(
            RecommendationItem(true, 1, "本地1", "L1", null, "", "本地", "", null, "book:1", 0.9),
            RecommendationItem(true, 2, "本地2", "L2", null, "", "本地", "", null, "book:2", 0.8),
        )
        val interleaved = RecommendationRanker.interleaveLocalAndOnline(locals, reranked)
        assertTrue(interleaved[0].isLocal)
        assertFalse(interleaved[1].isLocal)
        assertFalse(interleaved[2].isLocal)
        assertTrue(interleaved[3].isLocal)
    }

    @Test
    fun exposureRecoveryFactor_dropsImmediatelyAndRecoversGraduallyOverHours() {
        val now = 1_800_000_000_000L
        val hour = 3_600_000L

        assertEquals(1.0, RecommendationRanker.exposureRecoveryFactor(null, now), 1e-6)
        val f0 = RecommendationRanker.exposureRecoveryFactor(now, now)
        val f6 = RecommendationRanker.exposureRecoveryFactor(now - 6 * hour, now)
        val f12 = RecommendationRanker.exposureRecoveryFactor(now - 12 * hour, now)
        val f24 = RecommendationRanker.exposureRecoveryFactor(now - 24 * hour, now)
        val f48 = RecommendationRanker.exposureRecoveryFactor(now - 48 * hour, now)
        val f72 = RecommendationRanker.exposureRecoveryFactor(now - 72 * hour, now)
        val f168 = RecommendationRanker.exposureRecoveryFactor(now - 168 * hour, now)

        assertEquals(RecommendationRanker.EXPOSURE_FLOOR, f0, 1e-6)
        assertTrue("Expected monotonic recovery: $f0 < $f6 < $f12 < $f24 < $f48 < $f72 < $f168",
            f0 < f6 && f6 < f12 && f12 < f24 && f24 < f48 && f48 < f72 && f72 < f168)
        assertEquals(0.56, f24, 0.02)
        assertTrue("After 72h should mostly recover (> 0.90), got $f72", f72 > 0.90)
        assertTrue("After 7d should almost fully recover (> 0.97), got $f168", f168 > 0.97)

        // 纯 Kotlin 曝光历史编解码往返校验
        val history = mapOf("book:1" to now, "三体|刘慈欣" to (now - 12 * hour))
        val decoded = RecommendationRanker.decodeExposureHistory(RecommendationRanker.encodeExposureHistory(history))
        assertEquals(history, decoded)
    }

    @Test
    fun rerankWithMmr_fillsLarge20To30BatchAndRotatesAfterExposurePenalty() {
        val now = 1_800_000_000_000L
        val rawPool = (1..36).map { i ->
            RecommendationItem(
                isLocal = false,
                title = "精选书籍$i",
                author = "作者$i",
                cover = null,
                description = "简介$i",
                reason = "「科幻」题材推荐",
                source = listOf("豆瓣", "微信读书", "Bangumi", "Apple Books", "起点", "晋江")[i % 6],
                link = null,
                dismissKey = "src:$i",
                score = 1.0 - i * 0.015,
                matchedGenres = listOf("科幻"),
            )
        }
        val batch1 = RecommendationRanker.rerankWithMmr(
            candidates = rawPool,
            targetCount = 18,
            maxPerAuthor = 2,
            maxPerSource = 5,
            explorationSlots = 3,
            random = Random(11),
        )
        assertEquals(18, batch1.size)

        // 记录第 1 批曝光后立即刷新，第 1 批的书权重降为 0.12，第 2 批应自然切换到剩余新书
        val shownKeys = batch1.map { RecommendationRanker.dedupeKey(it.title, it.author) }.toSet()
        val penalizedPool = rawPool.map { item ->
            val dk = RecommendationRanker.dedupeKey(item.title, item.author)
            val mul = RecommendationRanker.exposureRecoveryFactor(if (dk in shownKeys) now else null, now)
            item.copy(score = item.score * mul)
        }
        val batch2 = RecommendationRanker.rerankWithMmr(
            candidates = penalizedPool,
            targetCount = 18,
            maxPerAuthor = 2,
            maxPerSource = 5,
            explorationSlots = 3,
            random = Random(12),
        )
        assertEquals(18, batch2.size)
        val overlap = batch1.map { it.dismissKey }.toSet().intersect(batch2.map { it.dismissKey }.toSet()).size
        assertTrue("Immediate refresh should rotate away from batch1 (overlap=$overlap)", overlap <= 2)
    }
}
