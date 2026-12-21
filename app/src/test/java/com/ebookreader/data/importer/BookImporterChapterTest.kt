package com.ebookreader.data.importer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BookImporterChapterTest {

    private fun pad(seed: String = "这是一段足够长的正文内容用于超过一百字的章节过滤门槛。"): String =
        seed.repeat(6) // > 140 chars

    @Test
    fun detectChapters_recognizesChineseAndEnglishHeadings_andSkipsShortTocEntries() {
        val text = buildString {
            // Short inline TOC entries (< 100 chars gap) should be ignored,
            // while real chapters with the same title should be retained.
            appendLine("序章")
            appendLine("第一章 初遇")
            appendLine("第二章 离别")
            appendLine()
            appendLine("序章")
            appendLine(pad())
            appendLine("第一章 初遇")
            appendLine("今天上了第一节课，内容非常有趣。") // must NOT be detected as a chapter
            appendLine(pad())
            appendLine("第二章 离别")
            appendLine(pad())
            appendLine("Chapter 3 Finale")
            appendLine(pad())
        }

        val chapters = BookImporter.detectChapters(text)
        assertEquals(listOf("序章", "第一章 初遇", "第二章 离别", "Chapter 3 Finale"), chapters.map { it.title })
    }

    @Test
    fun detectChapters_supportsCustomPatterns_andIgnoresInvalidRegex() {
        val text = buildString {
            appendLine("【卷一】山海")
            appendLine(pad())
            appendLine("【卷二】沧溟")
            appendLine(pad())
        }

        val chapters = BookImporter.detectChapters(
            text = text,
            extraPatterns = listOf("[invalid(regex", """^【卷[一二三四五六七八九十]+】.*$"""),
        )
        assertEquals(listOf("【卷一】山海", "【卷二】沧溟"), chapters.map { it.title })
    }

    @Test
    fun detectChapters_appliesWhitelistWhenOverThirtyMatches() {
        val text = buildString {
            for (i in 1..20) {
                appendLine("第${i}章 正文")
                appendLine(pad())
                appendLine("Part $i Noise")
                appendLine(pad())
            }
        }

        val chapters = BookImporter.detectChapters(text)
        assertEquals(20, chapters.size)
        assertTrue(chapters.all { it.title.startsWith("第") })
    }

    @Test
    fun detectChapters_preservesUserCustomPatternsEvenWhenOverThirtyChapters() {
        val text = buildString {
            for (i in 1..35) {
                appendLine("=== 场景 $i ===")
                appendLine(pad())
            }
        }

        val chapters = BookImporter.detectChapters(
            text = text,
            extraPatterns = listOf("""^=== 场景 \d+ ===$"""),
        )
        assertEquals(35, chapters.size)
        assertEquals("=== 场景 1 ===", chapters.first().title)
        assertEquals("=== 场景 35 ===", chapters.last().title)
    }
}
