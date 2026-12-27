package com.ebookreader.data.network

import android.content.Context
import com.ebookreader.ui.recommend.RecommendationScorer
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withTimeoutOrNull

/** 单条联网召回结果（附带触发该条结果的查询上下文与严格匹配标记）。 */
data class FetchedOnlineBook(
    val book: OnlineBook,
    val searchTag: String?,
    val fallbackReason: String,
    val requireStrictMatch: Boolean,
)

/**
 * 三层多源并行召回枢纽（单源独立超时熔断，互不阻塞）：
 * - Tier 1（公开稳定 API）：豆瓣、Google Books、Open Library、Bangumi、Apple Books、微信读书、Gutendex、Pixiv；
 * - Tier 2（中文网文官方站并行独立配额）：起点、晋江、菠萝包、纵横、刺猬猫、红袖、塔读；
 * - Tier 3（扩展兜底源）：`xiu2_shuyuan.json` 抽样 3 站 + 用户自定义 `WebNovelClient`（低质量基线不抢主位）。
 */
class OnlineSourceHub(
    context: Context,
    apiKeyManager: ApiKeyManager,
) {
    private val bookClient = BookRecommendClient(apiKeyManager.getGoogleBooksApiKey())
    private val pixivClient = PixivClient(
        apiKeyManager.getPixivRefreshToken(),
        apiKeyManager.getPixivClientId(),
        apiKeyManager.getPixivClientSecret(),
    )
    private val officialNovelClient = Xiu2BookSourceClient(context, "official_sources.json")
    private val fallbackNovelClient = Xiu2BookSourceClient(context, "xiu2_shuyuan.json")
    private val customWebClient = WebNovelClient(apiKeyManager.getCustomSearchUrls())

    companion object {
        private const val SOURCE_TIMEOUT_MS = 2_400L
        /** 返回元数据缺乏标签或完整内容简介的源（如豆瓣搜索/网文列表）：信任搜索相关性，不因字面缺词而一刀切误杀。 */
        private val RELAXED_MATCH_SOURCES = setOf(
            "豆瓣", "起点", "晋江", "菠萝包", "纵横", "刺猬猫", "红袖", "塔读", "网文", "微信读书", "Bangumi",
        )
    }

    /** 主推荐页并行多源召回：按高质量题材词 + 高喜爱度作者 + Pixiv 推荐并行拉取。 */
    suspend fun fetchForQueries(
        queries: List<String>,
        topAuthor: String?,
    ): List<FetchedOnlineBook> {
        data class Pending(
            val deferred: Deferred<List<OnlineBook>>,
            val tag: String?,
            val reason: String,
            val allowRelaxed: Boolean,
        )

        val pending = mutableListOf<Pending>()
        val nowMs = System.currentTimeMillis()
        coroutineScope {
            fun fire(
                sourceKey: String,
                block: suspend () -> List<OnlineBook>,
                tag: String?,
                reason: String,
                allowRelaxed: Boolean = false,
            ) {
                if (SourceCircuitBreaker.isCoolingDown(sourceKey, nowMs)) return
                pending.add(
                    Pending(
                        deferred = async {
                            val res = withTimeoutOrNull(SOURCE_TIMEOUT_MS) {
                                runCatching { block() }.getOrNull()
                            }
                            if (res == null) {
                                SourceCircuitBreaker.recordFailure(sourceKey, nowMs)
                                emptyList()
                            } else {
                                if (res.isNotEmpty()) SourceCircuitBreaker.clearFailure(sourceKey)
                                res
                            }
                        },
                        tag = tag,
                        reason = reason,
                        allowRelaxed = allowRelaxed,
                    )
                )
            }

            for ((idx, q) in queries.withIndex()) {
                val hasEnglish = GenreTranslations.hasEnglishQuery(q)
                val enQuery = RecommendationScorer.englishSearchTag(q)

                // Tier 1：中文及双语高稳公开 API（带全源熔断 + 可取消 2.4s 硬超时，不可达源次轮 0ms 跳过）
                fire("api:douban", { bookClient.searchDouban(q, 15) }, q, "题材「$q」", allowRelaxed = true)
                fire("api:weread", { bookClient.searchWeRead(q, 12) }, q, "题材「$q」", allowRelaxed = true)
                fire("api:bangumi", { bookClient.searchBangumi(q, 10) }, q, "题材「$q」", allowRelaxed = true)
                fire("api:apple", { bookClient.searchAppleBooks(q, 10) }, q, "题材「$q」", allowRelaxed = false)
                fire("api:google", { bookClient.searchGoogleBooks(q, 10) }, q, "题材「$q」", allowRelaxed = false)
                fire("api:pixiv", { pixivClient.searchNovels(q, 8) }, q, "Pixiv 题材「$q」", allowRelaxed = false)

                // 仅当存在英文映射或本身是英文词时请求纯英文源，省掉无效 HTTP 耗时
                if (hasEnglish) {
                    fire("api:openlibrary", { bookClient.searchOpenLibrary(enQuery, 10) }, q, "题材「$q」", allowRelaxed = false)
                    fire("api:gutendex", { bookClient.searchGutendex(enQuery, 6) }, q, "经典「$q」", allowRelaxed = false)
                }

                // Tier 2：官方网文多站并行（起点/晋江/菠萝包/纵横/刺猬猫/红袖/塔读，每站独立配额 + 2.4s 熔断）
                fire("tier2:official", { officialNovelClient.searchAllParallel(q, perSourceMax = 4, timeoutPerSourceMs = SOURCE_TIMEOUT_MS) }, q, "网文「$q」", allowRelaxed = true)

                // Tier 3：仅对第 1 个核心词轻量触发扩展兜底源（抽 2 站 + 用户自定义 URL，严格受限于 2.4s 超时）
                if (idx == 0) {
                    fire(
                        "tier3:xiu2",
                        { fallbackNovelClient.searchAllParallel(q, perSourceMax = 2, sourceLimit = 2, timeoutPerSourceMs = SOURCE_TIMEOUT_MS) },
                        q,
                        "扩展书源「$q」",
                        allowRelaxed = true,
                    )
                    fire("tier3:custom", { customWebClient.search(q, 3) }, q, "自定义书源「$q」", allowRelaxed = true)
                }
            }

            // 高喜爱度纯汉字作者定向检索
            if (!topAuthor.isNullOrBlank() && RecommendationScorer.isSafeSearchAuthor(topAuthor)) {
                fire("api:douban", { bookClient.searchDouban(topAuthor, 12) }, null, "作者：$topAuthor", allowRelaxed = true)
                fire("api:weread", { bookClient.searchWeRead(topAuthor, 8) }, null, "作者：$topAuthor", allowRelaxed = true)
                fire("api:apple", { bookClient.searchAppleBooks(topAuthor, 8) }, null, "作者：$topAuthor", allowRelaxed = true)
                fire("api:google", { bookClient.searchGoogleBooks(topAuthor, 10) }, null, "作者：$topAuthor", allowRelaxed = true)
                fire("tier2:official", { officialNovelClient.searchAllParallel(topAuthor, perSourceMax = 2, timeoutPerSourceMs = SOURCE_TIMEOUT_MS) }, null, "作者：$topAuthor", allowRelaxed = true)
            }

            // Pixiv 账号官方推荐
            fire("api:pixiv", { pixivClient.recommendedNovels(10) }, null, "Pixiv 推荐", allowRelaxed = true)
        }

        val out = mutableListOf<FetchedOnlineBook>()
        for (p in pending) {
            for (book in p.deferred.await()) {
                val relaxed = p.allowRelaxed || (book.source in RELAXED_MATCH_SOURCES)
                out.add(
                    FetchedOnlineBook(
                        book = book,
                        searchTag = p.tag,
                        fallbackReason = p.reason,
                        requireStrictMatch = !relaxed,
                    )
                )
            }
        }
        return out
    }

    /** 供书籍详情页单本书推荐复用新接入的高稳书源（微信读书/Bangumi/Apple Books/并行网文源）。 */
    suspend fun searchSupplementalForBook(query: String, maxPerSource: Int = 6): List<OnlineBook> = coroutineScope {
        val jobs = listOf(
            async { withTimeoutOrNull(SOURCE_TIMEOUT_MS) { runCatching { bookClient.searchWeRead(query, maxPerSource) }.getOrDefault(emptyList()) }.orEmpty() },
            async { withTimeoutOrNull(SOURCE_TIMEOUT_MS) { runCatching { bookClient.searchBangumi(query, maxPerSource) }.getOrDefault(emptyList()) }.orEmpty() },
            async { withTimeoutOrNull(SOURCE_TIMEOUT_MS) { runCatching { bookClient.searchAppleBooks(query, maxPerSource) }.getOrDefault(emptyList()) }.orEmpty() },
        )
        jobs.flatMap { it.await() }
    }
}
