package com.ebookreader.data.network

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BookRecommendClientParserTest {

    @Test
    fun parseBangumiResponse_extractsChineseTitleCoverRatingAndTags() {
        val json = """
            {
              "list": [
                {
                  "id": 12345,
                  "name": "銀河英雄伝説",
                  "name_cn": "银河英雄传说",
                  "summary": "<p>浩瀚银河中的帝国与同盟史诗。</p>",
                  "url": "http://bgm.tv/subject/12345",
                  "images": { "large": "http://lain.bgm.tv/pic/cover/l/test.jpg" },
                  "rating": { "score": 9.1, "total": 2500 },
                  "tags": [{ "name": "科幻" }, { "name": "太空歌剧" }]
                }
              ]
            }
        """.trimIndent()
        val books = BookRecommendClient.parseBangumiResponse(json)
        assertEquals(1, books.size)
        val b = books.first()
        assertEquals("bgm:12345", b.key)
        assertEquals("银河英雄传说", b.title)
        assertEquals("9.1", b.rating)
        assertEquals("https://lain.bgm.tv/pic/cover/l/test.jpg", b.coverUrl)
        assertEquals("https://bgm.tv/subject/12345", b.link)
        assertEquals(listOf("科幻", "太空歌剧"), b.tags)
        val desc = b.description!!
        assertTrue(desc.contains("浩瀚银河"))
        assertFalse(desc.contains("<p>"))
    }

    @Test
    fun parseAppleBooksResponse_upgradesCoverResolutionAndExtractsGenres() {
        val json = """
            {
              "results": [
                {
                  "trackId": 987654,
                  "trackName": "三体",
                  "artistName": "刘慈欣",
                  "artworkUrl100": "https://is1-ssl.mzstatic.com/image/thumb/100x100bb.jpg",
                  "description": "<b>雨果奖</b>获奖硬科幻巨著。",
                  "averageUserRating": 4.8,
                  "userRatingCount": 1200,
                  "genres": ["科幻", "小说"],
                  "trackViewUrl": "https://books.apple.com/cn/book/id987654"
                }
              ]
            }
        """.trimIndent()
        val books = BookRecommendClient.parseAppleBooksResponse(json)
        assertEquals(1, books.size)
        val b = books.first()
        assertEquals("ab:987654", b.key)
        assertEquals("三体", b.title)
        assertEquals("刘慈欣", b.author)
        assertEquals("4.8", b.rating)
        assertTrue(b.coverUrl!!.contains("300x300bb"))
        assertEquals(listOf("科幻", "小说"), b.tags)
    }

    @Test
    fun parseWeReadResponse_normalizesThousandScaleRatingAndCategoryTags() {
        val json = """
            {
              "books": [
                {
                  "readingCount": 52000,
                  "bookInfo": {
                    "bookId": "33000123",
                    "title": "长安的荔枝",
                    "author": "马伯庸",
                    "cover": "http://cdn.weread.qq.com/cover.jpg",
                    "intro": "大唐天宝十四年，长安城的小吏李善德突然接到一个不可能完成的任务。",
                    "category": "历史-古代史",
                    "newRating": 940
                  }
                }
              ]
            }
        """.trimIndent()
        val books = BookRecommendClient.parseWeReadResponse(json)
        assertEquals(1, books.size)
        val b = books.first()
        assertEquals("wr:33000123", b.key)
        assertEquals("长安的荔枝", b.title)
        assertEquals("马伯庸", b.author)
        assertEquals("9.4", b.rating)
        assertEquals("https://cdn.weread.qq.com/cover.jpg", b.coverUrl)
        assertEquals(listOf("历史", "古代史"), b.tags)
        assertTrue(b.popularity > 4.0)
    }

    @Test
    fun parseGutendexResponse_extractsClassicMetadata() {
        val json = """
            {
              "results": [
                {
                  "id": 1342,
                  "title": "Pride and Prejudice",
                  "authors": [{ "name": "Austen, Jane" }],
                  "subjects": ["England -- Fiction"],
                  "bookshelves": ["Browsing: Literature"],
                  "formats": { "image/jpeg": "https://www.gutenberg.org/cache/epub/1342/pg1342.cover.medium.jpg" },
                  "download_count": 48000
                }
              ]
            }
        """.trimIndent()
        val books = BookRecommendClient.parseGutendexResponse(json)
        assertEquals(1, books.size)
        val b = books.first()
        assertEquals("pg:1342", b.key)
        assertEquals("Pride and Prejudice", b.title)
        assertEquals("Austen, Jane", b.author)
        assertEquals("Gutenberg", b.source)
        assertTrue("Literature" in b.tags)
    }

    @Test
    fun circuitBreaker_coolsDownAfterConsecutiveFailuresAndRecoversOnClear() {
        val src = "test_unstable_source_xyz"
        val t0 = 1_000_000L
        Xiu2BookSourceClient.clearFailure(src)
        assertFalse(Xiu2BookSourceClient.isCoolingDown(src, t0))
        Xiu2BookSourceClient.recordFailure(src, t0)
        assertFalse("1 failure should not trigger cooldown yet", Xiu2BookSourceClient.isCoolingDown(src, t0))
        Xiu2BookSourceClient.recordFailure(src, t0 + 1000L)
        assertTrue("2 consecutive failures must activate cooldown", Xiu2BookSourceClient.isCoolingDown(src, t0 + 2000L))
        // 31 分钟后自动恢复
        assertFalse(Xiu2BookSourceClient.isCoolingDown(src, t0 + 31L * 60 * 1000))
    }
}
