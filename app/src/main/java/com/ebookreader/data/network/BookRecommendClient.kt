package com.ebookreader.data.network

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.net.URLEncoder
import java.util.concurrent.TimeUnit
import kotlin.math.log10

/** 联网获取的真实出版书（推荐用）。 */
data class OnlineBook(
    val key: String,        // 唯一标识，用于「不感兴趣」去重
    val title: String,
    val author: String,
    val coverUrl: String?,
    val description: String?,
    val rating: String?,    // 评分（如 "4.5"），可能为 null
    val link: String?,      // 详情页链接
    val source: String,     // "Google Books" / "Open Library" / "Pixiv" / "网文"
    val popularity: Double = 0.0,  // 热度（log 缩放，用于「优先热门/经典」）
    val tags: List<String> = emptyList(),  // 分类/题材标签（参与推荐匹配）
)

/**
 * 出版书推荐客户端：Google Books + Open Library，两者都是免费、无需登录/密钥的官方接口。
 * 均返回真实存在的出版书（书名/作者/封面/简介），避免 AI 幻觉。
 */
class BookRecommendClient(private val googleBooksApiKey: String = "") {

    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .build()

    /** Google Books 全文搜索，`query` 支持 `subject:` / `inauthor:` 等限定；中文词优先加 `langRestrict=zh`。 */
    suspend fun searchGoogleBooks(query: String, maxResults: Int = 5): List<OnlineBook> =
        withContext(Dispatchers.IO) {
            try {
                val keyParam = if (googleBooksApiKey.isNotBlank()) "&key=$googleBooksApiKey" else ""
                val hasCjk = query.any { it.code in 0x4E00..0x9FFF }
                val langParam = if (hasCjk) "&langRestrict=zh" else ""
                val url = "https://www.googleapis.com/books/v1/volumes?q=" +
                    URLEncoder.encode(query, "UTF-8") + "&maxResults=$maxResults$langParam$keyParam"
                val response = client.newCall(Request.Builder().url(url).build()).execute()
                if (!response.isSuccessful) return@withContext emptyList()
                val json = JSONObject(response.body?.string() ?: "")
                val items = json.optJSONArray("items") ?: return@withContext emptyList()
                buildList {
                    for (i in 0 until items.length()) {
                        val item = items.optJSONObject(i) ?: continue
                        val vi = item.optJSONObject("volumeInfo") ?: continue
                        val id = item.optString("id", "")
                        val title = vi.optString("title", "")
                        if (title.isBlank()) continue
                        val authors = vi.optJSONArray("authors")
                        val author = authors?.takeIf { it.length() > 0 }?.getString(0).orEmpty()
                        val cover = vi.optJSONObject("imageLinks")?.optString("thumbnail").orEmpty()
                        val rating = vi.optDouble("averageRating", -1.0)
                        val ratingsCount = vi.optInt("ratingsCount", 0)
                        // 优先用 canonicalVolumeLink（官方规范链接），避免 infoLink 跳「我的书库」/ 搜索结果页
                        val link = vi.optString("canonicalVolumeLink", "")
                            .ifBlank { "https://books.google.com/books?id=$id" }
                        val categories = vi.optJSONArray("categories")
                        val tags = if (categories != null) {
                            (0 until categories.length()).mapNotNull { categories.optString(it).takeIf { it.isNotBlank() } }
                        } else emptyList()
                        add(
                            OnlineBook(
                                key = "gb:$id",
                                title = title,
                                author = author.ifBlank { "未知作者" },
                                coverUrl = cover.takeIf { it.isNotBlank() },
                                description = vi.optString("description", "").takeIf { it.isNotBlank() },
                                rating = if (rating > 0) String.format("%.1f", rating) else null,
                                link = link.takeIf { it.isNotBlank() },
                                source = "Google Books",
                                popularity = Math.log10(ratingsCount + 1.0),
                                tags = tags,
                            )
                        )
                    }
                }
            } catch (_: Exception) {
                emptyList()
            }
        }

    /** 抓取单卷完整信息（含完整分类 categories），用于「确认本书在该平台存在」后做定向关联。 */
    suspend fun fetchGoogleBookDetail(id: String): OnlineBook? = withContext(Dispatchers.IO) {
        try {
            val keyParam = if (googleBooksApiKey.isNotBlank()) "&key=$googleBooksApiKey" else ""
            val url = "https://www.googleapis.com/books/v1/volumes/$id$keyParam"
            val response = client.newCall(Request.Builder().url(url).build()).execute()
            if (!response.isSuccessful) return@withContext null
            val vi = JSONObject(response.body?.string() ?: "").optJSONObject("volumeInfo") ?: return@withContext null
            val title = vi.optString("title", "")
            if (title.isBlank()) return@withContext null
            val authors = vi.optJSONArray("authors")
            val author = authors?.takeIf { it.length() > 0 }?.getString(0).orEmpty()
            val cover = vi.optJSONObject("imageLinks")?.optString("thumbnail").orEmpty()
            val rating = vi.optDouble("averageRating", -1.0)
            val ratingsCount = vi.optInt("ratingsCount", 0)
            val link = vi.optString("canonicalVolumeLink", "").ifBlank { "https://books.google.com/books?id=$id" }
            val categories = vi.optJSONArray("categories")
            val tags = if (categories != null) {
                (0 until categories.length()).mapNotNull { categories.optString(it).takeIf { it.isNotBlank() } }
            } else emptyList()
            OnlineBook(
                key = "gb:$id",
                title = title,
                author = author.ifBlank { "未知作者" },
                coverUrl = cover.takeIf { it.isNotBlank() },
                description = vi.optString("description", "").takeIf { it.isNotBlank() },
                rating = if (rating > 0) String.format("%.1f", rating) else null,
                link = link.takeIf { it.isNotBlank() },
                source = "Google Books",
                popularity = Math.log10(ratingsCount + 1.0),
                tags = tags,
            )
        } catch (_: Exception) {
            null
        }
    }

    /** Open Library 搜索（完全免费无认证）。 */
    suspend fun searchOpenLibrary(query: String, maxResults: Int = 5): List<OnlineBook> =
        withContext(Dispatchers.IO) {
            try {
                val url = "https://openlibrary.org/search.json?q=" +
                    URLEncoder.encode(query, "UTF-8") +
                    "&limit=$maxResults&fields=title,author_name,cover_i,first_publish_year,key,edition_count,subject"
                val response = client.newCall(Request.Builder().url(url).build()).execute()
                if (!response.isSuccessful) return@withContext emptyList()
                val json = JSONObject(response.body?.string() ?: "")
                val docs = json.optJSONArray("docs") ?: return@withContext emptyList()
                buildList {
                    for (i in 0 until docs.length()) {
                        val doc = docs.optJSONObject(i) ?: continue
                        val title = doc.optString("title", "")
                        if (title.isBlank()) continue
                        val authors = doc.optJSONArray("author_name")
                        val author = authors?.takeIf { it.length() > 0 }?.getString(0).orEmpty()
                        val coverId = doc.optInt("cover_i", -1)
                        val key = doc.optString("key", "")
                        val year = doc.optInt("first_publish_year", 0)
                        val editionCount = doc.optInt("edition_count", 0)
                        val subjects = doc.optJSONArray("subject")
                        val tags = if (subjects != null) {
                            (0 until subjects.length()).mapNotNull { subjects.optString(it).takeIf { it.isNotBlank() } }
                        } else emptyList()
                        add(
                            OnlineBook(
                                key = "ol:$key",
                                title = title,
                                author = author.ifBlank { "未知作者" },
                                coverUrl = if (coverId > 0) "https://covers.openlibrary.org/b/id/$coverId-M.jpg" else null,
                                description = if (year > 0) "首版 $year" else null,
                                rating = null,
                                link = if (key.isNotBlank()) "https://openlibrary.org$key" else null,
                                source = "Open Library",
                                popularity = Math.log10(editionCount + 1.0),
                                tags = tags,
                            )
                        )
                    }
                }
            } catch (_: Exception) {
                emptyList()
            }
        }

    /**
     * SaltyLeo 图书元数据库（个人免费 API，豆瓣数据，无需密钥）。
     * GET https://book-db-v1.saltyleo.com/?keyword=书名/作者，返回相关图书。
     * 字段名在不同版本间略有差异，这里做了宽容解析以兼容 title/author/cover/简介/出版社/评分等。
     */
    suspend fun searchSaltyLeo(query: String, maxResults: Int = 10): List<OnlineBook> =
        withContext(Dispatchers.IO) {
            try {
                val url = "https://book-db-v1.saltyleo.com/?keyword=" + URLEncoder.encode(query, "UTF-8")
                val request = Request.Builder().url(url)
                    .header("Accept", "application/json")
                    .header("User-Agent", "Mozilla/5.0 (Linux; Android 13)")
                    .build()
                val response = client.newCall(request).execute()
                if (!response.isSuccessful) return@withContext emptyList()
                val body = response.body?.string() ?: return@withContext emptyList()

                // 顶层可能是数组，也可能是 {data|results|books|list: [...]}
                val arr = parseResultArray(body) ?: return@withContext emptyList()

                buildList {
                    for (i in 0 until minOf(arr.length(), maxResults)) {
                        val o = arr.optJSONObject(i) ?: continue
                        val title = firstNonBlank(o.optString("title"), o.optString("name")).ifBlank { continue }
                        val author = firstNonBlank(
                            o.optString("author"),
                            o.optString("author_name"),
                            optArrayFirst(o, "authors"),
                            optArrayFirst(o, "author_list"),
                        ).ifBlank { "未知作者" }
                        val cover = firstNonBlank(
                            o.optString("cover"),
                            o.optString("cover_url"),
                            o.optString("image"),
                            o.optString("img"),
                            o.optString("pic"),
                        ).takeIf { it.startsWith("http") }?.let { if (it.startsWith("http://")) "https://" + it.removePrefix("http://") else it }

                        val publisher = firstNonBlank(o.optString("publisher"), o.optString("press")).ifBlank { null }
                        val price = o.optString("price", "").takeIf { it.isNotBlank() && it != "0" }
                        val intro = firstNonBlank(
                            o.optString("intro"),
                            o.optString("summary"),
                            o.optString("description"),
                            o.optString("content"),
                        ).ifBlank { null }
                        val rating = extractRating(o)?.let { String.format("%.1f", it) }

                        val description = listOfNotNull(
                            publisher?.let { "出版 $it" },
                            price?.let { "¥$it" },
                            intro,
                        ).joinToString(" · ").takeIf { it.isNotBlank() }

                        add(
                            OnlineBook(
                                key = "sl:${title}|${author}",
                                title = title,
                                author = author,
                                coverUrl = cover,
                                description = description,
                                rating = rating,
                                link = firstNonBlank(o.optString("url"), o.optString("link")).ifBlank { null },
                                source = "SaltyLeo",
                                popularity = 0.0,
                                tags = emptyList(),
                            )
                        )
                    }
                }
            } catch (_: Exception) {
                emptyList()
            }
        }

    /**
     * 豆瓣图书搜索（官方网页搜索接口，无需密钥/Cookie）。SaltyLeo 已失效，用此作为豆瓣评分数据源。
     * GET https://search.douban.com/book/subject_search?search_text=书名/作者，返回内嵌 JSON `window.__DATA__`。
     * 每个结果含 title（可能带「 : 副标题」）、abstract（作者 / 出版社 / 年月 / 价格）、cover_url、
     * rating.value（豆瓣 10 分制评分）、rating.count（评分人数）、url（详情页）。
     */
    suspend fun searchDouban(query: String, maxResults: Int = 10): List<OnlineBook> =
        withContext(Dispatchers.IO) {
            try {
                val url = "https://search.douban.com/book/subject_search?search_text=" +
                    URLEncoder.encode(query, "UTF-8")
                val request = Request.Builder().url(url)
                    .header("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 Chrome/120.0 Safari/537.36")
                    .header("Referer", "https://book.douban.com/")
                    .build()
                val response = client.newCall(request).execute()
                if (!response.isSuccessful) return@withContext emptyList()
                val html = response.body?.string() ?: return@withContext emptyList()
                val dataJson = extractDataJson(html) ?: return@withContext emptyList()
                val root = JSONObject(dataJson)
                val items = root.optJSONArray("items") ?: return@withContext emptyList()

                buildList {
                    for (i in 0 until minOf(items.length(), maxResults)) {
                        val o = items.optJSONObject(i) ?: continue
                        val title = o.optString("title", "").trim().substringBefore(" :").trim()
                        if (title.isBlank()) continue
                        val abstract = o.optString("abstract", "").trim()
                        val parts = abstract.split("/").map { it.trim() }
                        val author = parts.getOrNull(0)?.takeIf { it.isNotBlank() } ?: "未知作者"
                        val publisher = parts.getOrNull(1)?.takeIf { it.isNotBlank() }
                        val year = parts.getOrNull(2)?.takeIf { it.isNotBlank() && it != "0" }
                        val price = parts.getOrNull(3)?.takeIf { it.isNotBlank() && it != "0" }
                        val cover = o.optString("cover_url", "").takeIf { it.startsWith("http") }
                            ?.let { if (it.startsWith("http://")) "https://" + it.removePrefix("http://") else it }
                        val ratingObj = o.optJSONObject("rating")
                        val rating = ratingObj?.optDouble("value", -1.0)?.takeIf { it > 0 }
                        val ratingCount = ratingObj?.optInt("count", 0) ?: 0
                        val link = o.optString("url", "").takeIf { it.isNotBlank() }
                        val id = o.optLong("id", 0L)

                        val description = listOfNotNull(
                            publisher?.let { "出版 $it" },
                            year,
                            price?.let { "¥$it" },
                        ).joinToString(" · ").takeIf { it.isNotBlank() }

                        add(
                            OnlineBook(
                                key = "db:$id",
                                title = title,
                                author = author,
                                coverUrl = cover,
                                description = description,
                                rating = rating?.let { String.format("%.1f", it) },
                                link = link,
                                source = "豆瓣",
                                popularity = Math.log10(ratingCount + 1.0),
                                tags = emptyList(),
                            )
                        )
                    }
                }
            } catch (_: Exception) {
                emptyList()
            }
        }

    /** 从豆瓣搜索页 HTML 中提取 `window.__DATA__ = {...}` 的 JSON 文本（括号配对，兼容内部嵌套）。 */
    private fun extractDataJson(html: String): String? {
        val marker = "window.__DATA__ = "
        val start = html.indexOf(marker)
        if (start < 0) return null
        var i = start + marker.length
        while (i < html.length && html[i] != '{') i++
        if (i >= html.length) return null
        var depth = 0
        var inStr = false
        var escape = false
        for (j in i until html.length) {
            val c = html[j]
            if (inStr) {
                if (escape) escape = false
                else if (c == '\\') escape = true
                else if (c == '"') inStr = false
            } else {
                when (c) {
                    '"' -> inStr = true
                    '{' -> depth++
                    '}' -> {
                        depth--
                        if (depth == 0) return html.substring(i, j + 1)
                    }
                }
            }
        }
        return null
    }

    private fun parseResultArray(body: String): org.json.JSONArray? {
        try {
            return org.json.JSONArray(body)
        } catch (_: Exception) {}
        return try {
            val obj = org.json.JSONObject(body)
            obj.optJSONArray("data")
                ?: obj.optJSONArray("results")
                ?: obj.optJSONArray("books")
                ?: obj.optJSONArray("list")
        } catch (_: Exception) { null }
    }

    private fun optArrayFirst(obj: JSONObject, key: String): String {
        val arr = obj.optJSONArray(key) ?: return ""
        return if (arr.length() > 0) arr.optString(0, "") else ""
    }

    private fun extractRating(o: JSONObject): Double? {
        // 评分可能是数字、"9.4" 字符串，或 {average|value: ...} 对象
        val raw = o.opt("rating")
        when (raw) {
            is Number -> return raw.toDouble().takeIf { it > 0 }
            is String -> return raw.toDoubleOrNull()?.takeIf { it > 0 }
            is JSONObject -> {
                val v = raw.opt("average") ?: raw.opt("value") ?: raw.opt("score")
                return when (v) {
                    is Number -> v.toDouble().takeIf { it > 0 }
                    is String -> v.toDoubleOrNull()?.takeIf { it > 0 }
                    else -> null
                }
            }
        }
        val score = o.optDouble("score", -1.0)
        val average = o.optDouble("average", -1.0)
        return listOf(score, average).firstOrNull { it > 0 }
    }

    /**
     * Bangumi（bgm.tv）书籍搜索（公开免费 API，免 Key，覆盖轻小说/日系文学/社科/漫画/中文出版书）。
     */
    suspend fun searchBangumi(query: String, maxResults: Int = 10): List<OnlineBook> =
        withContext(Dispatchers.IO) {
            try {
                val enc = URLEncoder.encode(query.trim(), "UTF-8")
                val url = "https://api.bgm.tv/search/subject/$enc?type=1&responseGroup=large&max_results=$maxResults"
                val request = Request.Builder()
                    .url(url)
                    .header("User-Agent", "EBookReader/Android (BookRecommendation)")
                    .header("Accept", "application/json")
                    .build()
                val response = client.newCall(request).execute()
                if (!response.isSuccessful) return@withContext emptyList()
                val body = response.body?.string() ?: return@withContext emptyList()
                parseBangumiResponse(body, maxResults)
            } catch (_: Exception) {
                emptyList()
            }
        }

    /**
     * Apple Books（iTunes Search API，官方稳定 JSON，中文电子书覆盖广，带高清封面、完整简介、分类与评分）。
     */
    suspend fun searchAppleBooks(query: String, maxResults: Int = 10): List<OnlineBook> =
        withContext(Dispatchers.IO) {
            try {
                val hasCjk = query.any { it.code in 0x4E00..0x9FFF }
                val country = if (hasCjk) "cn" else "us"
                val url = "https://itunes.apple.com/search?term=" +
                    URLEncoder.encode(query.trim(), "UTF-8") +
                    "&media=ebook&country=$country&limit=$maxResults"
                val request = Request.Builder()
                    .url(url)
                    .header("Accept", "application/json")
                    .build()
                val response = client.newCall(request).execute()
                if (!response.isSuccessful) return@withContext emptyList()
                val body = response.body?.string() ?: return@withContext emptyList()
                parseAppleBooksResponse(body, maxResults)
            } catch (_: Exception) {
                emptyList()
            }
        }

    /**
     * 微信读书公开搜索接口（免登录，中文出版书与精品网文覆盖极全、自带完整简介与推荐值）。
     */
    suspend fun searchWeRead(query: String, maxResults: Int = 10): List<OnlineBook> =
        withContext(Dispatchers.IO) {
            try {
                val url = "https://weread.qq.com/web/search/global?keyword=" +
                    URLEncoder.encode(query.trim(), "UTF-8") +
                    "&maxIdx=0&count=$maxResults&fragmentSize=120"
                val request = Request.Builder()
                    .url(url)
                    .header("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 Chrome/120.0 Safari/537.36")
                    .header("Referer", "https://weread.qq.com/")
                    .header("Accept", "application/json")
                    .build()
                val response = client.newCall(request).execute()
                if (!response.isSuccessful) return@withContext emptyList()
                val body = response.body?.string() ?: return@withContext emptyList()
                parseWeReadResponse(body, maxResults)
            } catch (_: Exception) {
                emptyList()
            }
        }

    /**
     * Gutendex（Project Gutenberg 官方公开 JSON API，公版世界名著与经典文献，仅对英文查询触发）。
     */
    suspend fun searchGutendex(query: String, maxResults: Int = 8): List<OnlineBook> =
        withContext(Dispatchers.IO) {
            try {
                val url = "https://gutendex.com/books/?search=" + URLEncoder.encode(query.trim(), "UTF-8")
                val request = Request.Builder()
                    .url(url)
                    .header("Accept", "application/json")
                    .build()
                val response = client.newCall(request).execute()
                if (!response.isSuccessful) return@withContext emptyList()
                val body = response.body?.string() ?: return@withContext emptyList()
                parseGutendexResponse(body, maxResults)
            } catch (_: Exception) {
                emptyList()
            }
        }

    private fun firstNonBlank(vararg values: String): String =
        values.firstOrNull { it.isNotBlank() }.orEmpty()

    companion object {
        private val lenientJson = Json { ignoreUnknownKeys = true; isLenient = true }

        /** 纯 Kotlin 解析 Bangumi 搜索 JSON（供生产与 JVM 单测共用）。 */
        fun parseBangumiResponse(body: String, maxResults: Int = 10): List<OnlineBook> {
            val root = runCatching { lenientJson.parseToJsonElement(body).jsonObject }.getOrNull() ?: return emptyList()
            val list = root["list"] as? JsonArray ?: return emptyList()
            return buildList {
                for (el in list.take(maxResults)) {
                    val o = el as? JsonObject ?: continue
                    val id = o.str("id").ifBlank { continue }
                    val title = o.str("name_cn").ifBlank { o.str("name") }.ifBlank { continue }
                    val summary = Xiu2BookSourceClient.sanitizeDescription(o.str("summary"))
                    val images = o["images"] as? JsonObject
                    val cover = listOfNotNull(
                        images?.str("large")?.takeIf { it.startsWith("http") },
                        images?.str("common")?.takeIf { it.startsWith("http") },
                        images?.str("medium")?.takeIf { it.startsWith("http") },
                    ).firstOrNull()?.toHttps()
                    val ratingObj = o["rating"] as? JsonObject
                    val score = ratingObj?.dbl("score")?.takeIf { it > 0.0 }
                    val total = ratingObj?.intVal("total") ?: 0
                    val url = o.str("url").ifBlank { "https://bgm.tv/subject/$id" }.toHttps()
                    val tags = (o["tags"] as? JsonArray)?.mapNotNull { t ->
                        (t as? JsonObject)?.str("name")?.takeIf { it.isNotBlank() }
                    }?.take(8).orEmpty()
                    add(
                        OnlineBook(
                            key = "bgm:$id",
                            title = title,
                            author = "未知作者",
                            coverUrl = cover,
                            description = summary,
                            rating = score?.let { String.format(java.util.Locale.US, "%.1f", it) },
                            link = url,
                            source = "Bangumi",
                            popularity = log10(total + 1.0),
                            tags = tags,
                        )
                    )
                }
            }
        }

        /** 纯 Kotlin 解析 Apple Books (iTunes Search) JSON。 */
        fun parseAppleBooksResponse(body: String, maxResults: Int = 10): List<OnlineBook> {
            val root = runCatching { lenientJson.parseToJsonElement(body).jsonObject }.getOrNull() ?: return emptyList()
            val results = root["results"] as? JsonArray ?: return emptyList()
            return buildList {
                for (el in results.take(maxResults)) {
                    val o = el as? JsonObject ?: continue
                    val trackId = o.str("trackId").ifBlank { continue }
                    val title = o.str("trackName").ifBlank { continue }
                    val author = o.str("artistName").ifBlank { "未知作者" }
                    val rawCover = o.str("artworkUrl100").ifBlank { o.str("artworkUrl60") }
                    val cover = rawCover.takeIf { it.startsWith("http") }
                        ?.replace("100x100bb", "300x300bb")
                        ?.toHttps()
                    val desc = Xiu2BookSourceClient.sanitizeDescription(o.str("description"))?.take(220)
                    val rating = o.dbl("averageUserRating")?.takeIf { it > 0.0 }
                    val ratingCount = o.intVal("userRatingCount") ?: 0
                    val genres = (o["genres"] as? JsonArray)?.mapNotNull { g ->
                        (g as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }
                    }?.take(8).orEmpty()
                    val link = o.str("trackViewUrl").takeIf { it.startsWith("http") }?.toHttps()
                    add(
                        OnlineBook(
                            key = "ab:$trackId",
                            title = title,
                            author = author,
                            coverUrl = cover,
                            description = desc,
                            rating = rating?.let { String.format(java.util.Locale.US, "%.1f", it) },
                            link = link,
                            source = "Apple Books",
                            popularity = log10(ratingCount + 1.0),
                            tags = genres,
                        )
                    )
                }
            }
        }

        /** 纯 Kotlin 解析微信读书公开搜索 JSON。 */
        fun parseWeReadResponse(body: String, maxResults: Int = 10): List<OnlineBook> {
            val root = runCatching { lenientJson.parseToJsonElement(body).jsonObject }.getOrNull() ?: return emptyList()
            val books = root["books"] as? JsonArray ?: return emptyList()
            return buildList {
                for (el in books.take(maxResults)) {
                    val wrapper = el as? JsonObject ?: continue
                    val info = wrapper["bookInfo"] as? JsonObject ?: wrapper
                    val bookId = info.str("bookId").ifBlank { continue }
                    val title = info.str("title").ifBlank { continue }
                    val author = info.str("author").ifBlank { "未知作者" }
                    val cover = info.str("cover").takeIf { it.startsWith("http") }?.toHttps()
                    val intro = Xiu2BookSourceClient.sanitizeDescription(info.str("intro"))?.take(220)
                    val category = info.str("category")
                    val newRating = info.dbl("newRating")?.takeIf { it > 0.0 }
                    // 微信读书 newRating 为千分制（如 920 -> 9.2）
                    val ratingStr = newRating?.let {
                        val normalized = if (it > 10.0) it / 100.0 else it
                        String.format(java.util.Locale.US, "%.1f", normalized.coerceIn(0.0, 10.0))
                    }
                    val readingCount = wrapper.intVal("readingCount")
                        ?: info.intVal("newRatingCount")
                        ?: 0
                    val tags = category.split(Regex("[-/、,，\\s]+"))
                        .map { it.trim() }
                        .filter { it.length >= 2 }
                        .distinct()
                    val searchLink = "https://weread.qq.com/web/search/books?keyword=" +
                        URLEncoder.encode(title, "UTF-8")
                    add(
                        OnlineBook(
                            key = "wr:$bookId",
                            title = title,
                            author = author,
                            coverUrl = cover,
                            description = intro,
                            rating = ratingStr,
                            link = searchLink,
                            source = "微信读书",
                            popularity = log10(readingCount + 1.0),
                            tags = tags,
                        )
                    )
                }
            }
        }

        /** 纯 Kotlin 解析 Gutendex (Project Gutenberg) JSON。 */
        fun parseGutendexResponse(body: String, maxResults: Int = 8): List<OnlineBook> {
            val root = runCatching { lenientJson.parseToJsonElement(body).jsonObject }.getOrNull() ?: return emptyList()
            val results = root["results"] as? JsonArray ?: return emptyList()
            return buildList {
                for (el in results.take(maxResults)) {
                    val o = el as? JsonObject ?: continue
                    val id = o.str("id").ifBlank { continue }
                    val title = o.str("title").ifBlank { continue }
                    val authors = o["authors"] as? JsonArray
                    val author = (authors?.firstOrNull() as? JsonObject)?.str("name")?.ifBlank { "未知作者" } ?: "未知作者"
                    val formats = o["formats"] as? JsonObject
                    val cover = formats?.str("image/jpeg")?.takeIf { it.startsWith("http") }?.toHttps()
                    val subjects = (o["subjects"] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }.orEmpty()
                    val shelves = (o["bookshelves"] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }.orEmpty()
                    val tags = (shelves + subjects).map { it.replace("Browsing:", "").trim() }
                        .filter { it.isNotBlank() }.distinct().take(8)
                    val downloads = o.intVal("download_count") ?: 0
                    val desc = tags.take(3).joinToString(" · ").takeIf { it.isNotBlank() }
                    add(
                        OnlineBook(
                            key = "pg:$id",
                            title = title,
                            author = author,
                            coverUrl = cover,
                            description = desc,
                            rating = null,
                            link = "https://www.gutenberg.org/ebooks/$id",
                            source = "Gutenberg",
                            popularity = log10(downloads + 1.0),
                            tags = tags,
                        )
                    )
                }
            }
        }

        private fun JsonObject.str(key: String): String {
            val el: JsonElement = this[key] ?: return ""
            return (el as? JsonPrimitive)?.contentOrNull?.trim() ?: ""
        }

        private fun JsonObject.dbl(key: String): Double? =
            (this[key] as? JsonPrimitive)?.doubleOrNull

        private fun JsonObject.intVal(key: String): Int? =
            (this[key] as? JsonPrimitive)?.intOrNull

        private fun String.toHttps(): String =
            if (startsWith("http://")) "https://" + removePrefix("http://") else this
    }
}
