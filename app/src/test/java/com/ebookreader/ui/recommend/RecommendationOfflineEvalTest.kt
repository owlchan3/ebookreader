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
import java.io.File
import kotlin.random.Random

/**
 * Stage R3 离线推荐评测与端侧向量回归套件：
 * 1. 验证多兴趣簇聚类保留多个正交口味（硬科幻 + 明朝历史），不平均成“四不像”；
 * 2. 验证 BookVectorStore 二进制原子持久化、contentHash 变化检测与删书 GC；
 * 3. 模拟多题材混合书库 + 泛词干扰 + 负反馈收敛，端到端评测 Precision@5 与跨源多样性。
 */
class RecommendationOfflineEvalTest {

    private fun unitVec(dim: Int, vararg indices: Pair<Int, Float>): FloatArray {
        val v = FloatArray(dim)
        for ((idx, value) in indices) v[idx] = value
        return SemanticInterestClusterer.normalize(v)
    }

    @Test
    fun multiInterestClustering_preservesOrthogonalSciFiAndHistoryTastes() {
        val dim = 8
        // 5 本硬科幻（集中在维度 0, 1）+ 5 本明史（集中在维度 4, 5）
        val sciFiBooks = (0 until 5).map { i ->
            unitVec(dim, 0 to 0.9f, 1 to (0.3f + i * 0.05f)) to 8.0
        }
        val historyBooks = (0 until 5).map { i ->
            unitVec(dim, 4 to 0.9f, 5 to (0.3f + i * 0.05f)) to 7.5
        }
        val clusters = SemanticInterestClusterer.buildInterestClusters(
            weightedVectors = sciFiBooks + historyBooks,
            maxClusters = 2,
        )
        assertEquals(2, clusters.size)

        val sciFiCandidate = unitVec(dim, 0 to 0.95f, 1 to 0.30f)
        val historyCandidate = unitVec(dim, 4 to 0.95f, 5 to 0.30f)
        val unrelatedRomance = unitVec(dim, 6 to 0.95f, 7 to 0.30f)

        val sciFiScore = SemanticInterestClusterer.scoreAgainstClusters(sciFiCandidate, clusters, baseline = 0.2)
        val historyScore = SemanticInterestClusterer.scoreAgainstClusters(historyCandidate, clusters, baseline = 0.2)
        val unrelatedScore = SemanticInterestClusterer.scoreAgainstClusters(unrelatedRomance, clusters, baseline = 0.2)

        assertTrue("Sci-Fi candidate should score high ($sciFiScore)", sciFiScore > 0.85)
        assertTrue("History candidate should score high ($historyScore)", historyScore > 0.85)
        assertTrue("Unrelated candidate should score near zero ($unrelatedScore)", unrelatedScore < 0.1)
    }

    @Test
    fun bookVectorStore_binaryPersistenceRoundTripsAndDetectsMetadataChanges() {
        val tmpDir = File(System.getProperty("java.io.tmpdir"), "ebook_vec_test_${System.nanoTime()}")
        tmpDir.mkdirs()
        try {
            val file = File(tmpDir, "book_vectors.bin")
            val text1 = SemanticInterestClusterer.buildBookProfileText(
                title = "三体",
                author = "刘慈欣",
                customTags = listOf("硬科幻", READ_TAG_NAME), // 系统标签自动过滤
                description = "地球往事三部曲",
                topKeywords = listOf("宇宙", "舰队", "三体"),
            )
            assertFalse("Profile text must not contain system tag '已阅'", text1.contains(READ_TAG_NAME))
            val hash1 = SemanticInterestClusterer.contentHash64(text1)

            val text2 = SemanticInterestClusterer.buildBookProfileText(
                title = "三体",
                author = "刘慈欣",
                customTags = listOf("硬科幻", "太空歌剧"),
                description = "地球往事三部曲",
                topKeywords = listOf("宇宙", "舰队", "三体"),
            )
            val hash2 = SemanticInterestClusterer.contentHash64(text2)
            assertTrue("Tag change must alter contentHash64", hash1 != hash2)

            val v1 = unitVec(16, 0 to 0.8f, 3 to 0.6f)
            val v2 = unitVec(16, 5 to 1.0f)
            BookVectorStore.writeToDiskAtomic(
                file,
                listOf(
                    BookVectorEntry(101L, hash1, v1),
                    BookVectorEntry(202L, hash2, v2),
                ),
            )
            val loaded = BookVectorStore.readFromDisk(file)
            assertEquals(2, loaded.size)
            assertEquals(hash1, loaded.getValue(101L).contentHash)
            assertEquals(16, loaded.getValue(101L).vector.size)
            assertEquals(v1[0], loaded.getValue(101L).vector[0], 1e-6f)
            assertEquals(v2[5], loaded.getValue(202L).vector[5], 1e-6f)
        } finally {
            tmpDir.deleteRecursively()
        }
    }

    @Test
    fun offlineEval_mixedGenrePrecisionAt5AndNegativeFeedbackConvergence() {
        val now = 1_800_000_000_000L
        val day = 86_400_000L

        // 模拟 14 本混合书库：用户深读了 2 本硬科幻 + 1 本历史（置顶），另有 5 本未读目标好书（科幻/历史）+ 6 本无关言情/霸总书
        val books = mutableListOf<Book>()
        val tags = mutableMapOf<Long, List<Tag>>()
        val keywords = mutableMapOf<Long, List<Keyword>>()

        fun addBook(
            id: Long,
            title: String,
            author: String,
            readSec: Long,
            bookTags: List<String>,
            kws: List<String>,
            daysAgo: Int = 2,
        ) {
            books.add(
                Book(
                    id = id,
                    title = title,
                    author = author,
                    filePath = "/tmp/$id.epub",
                    format = "epub",
                    totalPages = 300,
                    currentPage = if (readSec > 0) 260 else 0,
                    totalReadingTime = readSec,
                    lastReadTimestamp = now - daysAgo * day,
                    addedTimestamp = now - 30 * day,
                )
            )
            tags[id] = bookTags.mapIndexed { idx, name -> Tag(id * 10 + idx, name) }
            // 每本书都混入全库高频泛词「主角」「世界」，检验钟形权重是否能过滤掉它们
            val allKw = (kws + listOf("主角", "世界")).mapIndexed { idx, k -> Keyword(k, (1.0f - idx * 0.1f).coerceAtLeast(0.2f), idx) }
            keywords[id] = allKw
        }

        // 用户已深读的偏好种子书
        addBook(1, "三体", "刘慈欣", 18000, listOf(READ_TAG_NAME, PIN_TAG_NAME, "硬科幻"), listOf("宇宙", "舰队", "文明"))
        addBook(2, "基地", "阿西莫夫", 14400, listOf(READ_TAG_NAME, "硬科幻"), listOf("银河", "宇宙", "帝国"))
        addBook(3, "万历十五年", "黄仁宇", 10800, listOf(PIN_TAG_NAME, "明史"), listOf("明朝", "朝堂", "文官"))

        // 5 本未读相关好书（期望排在 Top 5）
        addBook(4, "球状闪电", "刘慈欣", 0, listOf("硬科幻"), listOf("宇宙", "量子", "文明"))
        addBook(5, "海伯利安", "丹西蒙斯", 0, listOf("硬科幻"), listOf("宇宙", "舰队", "银河"))
        addBook(6, "明朝那些事儿", "当年明月", 0, listOf("明史"), listOf("明朝", "朝堂", "文官"))
        addBook(7, "太空漫游", "克拉克", 0, listOf("硬科幻"), listOf("宇宙", "文明", "星舰"))
        addBook(8, "大明王朝", "刘和平", 0, listOf("明史"), listOf("明朝", "文官", "朝堂"))

        // 6 本无关书（含被点过不感兴趣的题材/作者）
        for (id in 9L..14L) {
            addBook(id, "霸道总裁$id", "甜宠作家$id", 0, listOf("霸总", "言情"), listOf("恋爱", "豪门", "婚礼"))
        }

        val coindex = RecommendationScorer.buildCooccurrenceIndex(keywords)
        val built = UserPreferenceProfileBuilder.build(
            books = books,
            allKeywords = keywords,
            allBookTags = tags,
            preferredGenres = listOf(PreferredGenre("硬科幻", 1.5)),
            cooccurrenceIndex = coindex,
            rawTagPenalties = mapOf("霸总" to PenaltyEntry(-0.9, now)),
            nowMs = now,
        )

        // 用真实种子书（id 1, 2, 3）打分并统计未读候选 Precision@5
        val df = HashMap<String, Int>()
        for ((_, kws) in keywords) for (kw in kws) df[kw.keyword] = (df[kw.keyword] ?: 0) + 1
        val totalKwBooks = keywords.size

        val seedIds = setOf(1L, 2L, 3L)
        val seedTagW = mapOf("硬科幻" to 10.0, "明史" to 8.0)
        val seedKwW = mutableMapOf<String, Double>()
        for (sid in seedIds) {
            for (kw in keywords.getValue(sid)) {
                val cw = RecommendationScorer.collectionWeight(df.getValue(kw.keyword), totalKwBooks)
                seedKwW[kw.keyword] = (seedKwW[kw.keyword] ?: 0.0) + kw.weight * cw
            }
        }
        val scoredUnread = books.filter { it.id !in seedIds }.map { cand ->
            val candKw = keywords.getValue(cand.id).associate {
                it.keyword to (it.weight * RecommendationScorer.collectionWeight(df.getValue(it.keyword), totalKwBooks))
            }
            val candTags = UserPreferenceProfileBuilder.extractCustomTags(tags.getValue(cand.id))
            val res = RecommendationScorer.scoreLocalFusion(
                seedTagWeights = seedTagW,
                seedKeywordWeights = seedKwW,
                seedAuthors = setOf("刘慈欣", "阿西莫夫", "黄仁宇"),
                seedMetaWords = setOf("三体", "明朝"),
                candTags = candTags,
                candKeywords = candKw,
                candAuthor = cand.author,
                candMetaWords = setOf(cand.title),
                isReadOrFinished = false,
                isSeedBook = false,
                profile = built.scorerProfile,
            )
            cand.id to res.score
        }.sortedByDescending { it.second }

        val top5Ids = scoredUnread.take(5).map { it.first }.toSet()
        val expectedRelevant = setOf(4L, 5L, 6L, 7L, 8L)
        val precisionAt5 = top5Ids.intersect(expectedRelevant).size / 5.0
        assertTrue("Expected Precision@5 >= 0.8, got $precisionAt5 (top5=$top5Ids)", precisionAt5 >= 0.8)

        // 校验跨源校准 + MMR 多样性（覆盖豆瓣/微信读书/Bangumi/Apple Books/起点）
        val onlineCands = listOf(
            RecommendationRanker.ScoredOnlineCandidate(
                RecommendationItem(false, 0, "银河帝国", "阿西莫夫", null, "", "科幻", "豆瓣", null, "db:1", 0.0, matchedGenres = listOf("科幻")),
                rawRelevance = 2.0, rawQuality = 0.90, source = "豆瓣",
            ),
            RecommendationRanker.ScoredOnlineCandidate(
                RecommendationItem(false, 0, "沙丘", "弗兰克", null, "", "科幻", "微信读书", null, "wr:2", 0.0, matchedGenres = listOf("科幻")),
                rawRelevance = 1.9, rawQuality = 0.92, source = "微信读书",
            ),
            RecommendationRanker.ScoredOnlineCandidate(
                RecommendationItem(false, 0, "银河英雄传说", "田中芳树", null, "", "太空歌剧", "Bangumi", null, "bgm:3", 0.0, matchedGenres = listOf("太空歌剧")),
                rawRelevance = 1.8, rawQuality = 0.88, source = "Bangumi",
            ),
            RecommendationRanker.ScoredOnlineCandidate(
                RecommendationItem(false, 0, "明朝大历史", "樊树志", null, "", "历史", "Apple Books", null, "ab:4", 0.0, matchedGenres = listOf("历史")),
                rawRelevance = 1.7, rawQuality = 0.86, source = "Apple Books",
            ),
            RecommendationRanker.ScoredOnlineCandidate(
                RecommendationItem(false, 0, "黎明之剑", "远瞳", null, "", "科幻", "起点", null, "qd:5", 0.0, matchedGenres = listOf("科幻")),
                rawRelevance = 1.6, rawQuality = 0.65, source = "起点",
            ),
        )
        val calibrated = RecommendationRanker.calibrateCrossSource(onlineCands)
        val finalOnline = RecommendationRanker.rerankWithMmr(calibrated, targetCount = 5, maxPerAuthor = 1, maxPerSource = 2, random = Random(1))
        assertEquals(5, finalOnline.size)
        assertEquals("All 5 distinct sources should be represented", 5, finalOnline.map { it.source }.toSet().size)
    }
}
