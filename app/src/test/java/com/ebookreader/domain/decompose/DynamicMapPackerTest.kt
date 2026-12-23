package com.ebookreader.domain.decompose

import com.ebookreader.domain.model.DecomposedChapter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DynamicMapPackerTest {

    @Test
    fun pack_groupsAdjacentShortChaptersInto12kTo16kWindowWithMax6Chapters() {
        // 10 章，每章 3,000 字：按 16,000 上限每包可装 5 章（15,000 字）→ 恰好 2 包
        val chapters = (0 until 10).map { i ->
            DynamicMapPacker.RawChapterInput(
                chapterIndex = i,
                title = "第${i + 1}章",
                content = "正".repeat(3_000),
            )
        }

        val packs = DynamicMapPacker.pack(
            chapters = chapters,
            minPackChars = 12_000,
            maxPackChars = 16_000,
            maxChaptersPerPack = 6,
        )

        assertEquals(2, packs.size)
        assertEquals(5, packs[0].segments.size)
        assertEquals(15_000, packs[0].totalChars)
        assertEquals(5, packs[1].segments.size)
        assertEquals(15_000, packs[1].totalChars)
    }

    @Test
    fun pack_respectsMaxChaptersPerPackForVeryShortChapters() {
        val chapters = (0 until 13).map { i ->
            DynamicMapPacker.RawChapterInput(i, "短章$i", "文".repeat(800))
        }
        val packs = DynamicMapPacker.pack(chapters, maxChaptersPerPack = 6)
        assertEquals(3, packs.size)
        assertEquals(listOf(6, 6, 1), packs.map { it.segments.size })
    }

    @Test
    fun pack_reverseSplitsUltraLongChapterWithoutDroppingAnyTailContent() {
        // 构造 35,000 字超长章（远超旧版 take(20000) 截断线），验证首尾完整保留
        val headMarker = "【开篇首句】"
        val tailMarker = "【终章末句绝对不能丢失】"
        val middlePara = ("这是一段很长的正文叙述，包含完整的因果与对话细节。".repeat(20) + "\n")
        val longBody = buildString {
            append(headMarker).append('\n')
            while (length < 34_500) append(middlePara)
            append(tailMarker)
        }

        val packs = DynamicMapPacker.pack(
            chapters = listOf(DynamicMapPacker.RawChapterInput(0, "超长史料卷", longBody)),
            minPackChars = 12_000,
            maxPackChars = 16_000,
            splitPartChars = 14_000,
        )

        assertTrue("35k 章应拆分为至少 3 段", packs.size >= 3)
        assertTrue(packs.all { it.segments.size == 1 && it.segments.first().isSplitPart })
        assertTrue(packs.all { it.totalChars <= 16_000 })

        // 验证拆分后重新拼接完全保留开头与结尾，零正文截断丢失
        val reconstructed = packs.joinToString("") { it.segments.first().content }
        assertTrue(reconstructed.contains(headMarker))
        assertTrue(reconstructed.contains(tailMarker))
        assertEquals(packs.size, packs.first().segments.first().partCount)
    }

    @Test
    fun mergeSplitChapterResults_combinesMultiPartChapterAndDeduplicatesEventsAndEntities() {
        val parts = listOf(
            DecomposedChapter(
                title = "超长卷一",
                summary = "前半段梗概。",
                events = "赤壁合纵；火烧连营",
                characters = "周瑜、诸葛亮",
                charCount = 35_000,
                chapterIndex = 0,
            ),
            DecomposedChapter(
                title = "超长卷一",
                summary = "后半段梗概。",
                events = "火烧连营；曹操败走华容道",
                characters = "诸葛亮、曹操、关羽",
                charCount = 35_000,
                chapterIndex = 0,
            ),
            DecomposedChapter(
                title = "卷二",
                summary = "第二卷梗概。",
                events = "荆州之争",
                characters = "刘备",
                charCount = 8_000,
                chapterIndex = 1,
            ),
        )

        val merged = DynamicMapPacker.mergeSplitChapterResults(parts)
        assertEquals(2, merged.size)
        assertEquals("超长卷一", merged[0].title)
        assertTrue(merged[0].summary.contains("前半段梗概") && merged[0].summary.contains("后半段梗概"))
        assertEquals("赤壁合纵；火烧连营；曹操败走华容道", merged[0].events)
        assertEquals("周瑜、诸葛亮、曹操、关羽", merged[0].characters)
        assertEquals(35_000, merged[0].charCount)
    }
}
