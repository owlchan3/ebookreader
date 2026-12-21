package com.ebookreader.data.importer

import org.jsoup.Jsoup
import org.jsoup.parser.Parser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.File
import java.io.FileOutputStream
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

class EpubChapterSplitterTest {

    private fun createSyntheticEpub(
        chapterBody: String,
        includeNcx: Boolean = false,
    ): File {
        val file = File.createTempFile("ebookreader_split_", ".epub")
        ZipOutputStream(FileOutputStream(file)).use { zos ->
            // STORED mimetype
            val mimeBytes = "application/epub+zip".toByteArray(Charsets.US_ASCII)
            val crc = CRC32().apply { update(mimeBytes) }.value
            zos.putNextEntry(ZipEntry("mimetype").apply {
                method = ZipEntry.STORED
                size = mimeBytes.size.toLong()
                compressedSize = mimeBytes.size.toLong()
                this.crc = crc
            })
            zos.write(mimeBytes)
            zos.closeEntry()

            fun addText(name: String, content: String) {
                zos.putNextEntry(ZipEntry(name))
                zos.write(content.toByteArray(Charsets.UTF_8))
                zos.closeEntry()
            }

            addText(
                "META-INF/container.xml",
                """<?xml version="1.0" encoding="UTF-8"?>
                <container version="1.0" xmlns="urn:oasis:names:tc:opendocument:xmlns:container">
                  <rootfiles>
                    <rootfile full-path="OEBPS/content.opf" media-type="application/oebps-package+xml"/>
                  </rootfiles>
                </container>""".trimIndent(),
            )

            val ncxManifest = if (includeNcx) {
                """<item id="ncx" href="toc.ncx" media-type="application/x-dtbncx+xml"/>"""
            } else ""
            val spineTocAttr = if (includeNcx) """ toc="ncx"""" else ""

            addText(
                "OEBPS/content.opf",
                """<?xml version="1.0" encoding="UTF-8"?>
                <package xmlns="http://www.idpf.org/2007/opf" version="3.0">
                  <metadata xmlns:dc="http://purl.org/dc/elements/1.1/">
                    <dc:title>测试书</dc:title>
                  </metadata>
                  <manifest>
                    <item id="nav" href="nav.xhtml" media-type="application/xhtml+xml" properties="nav"/>
                    $ncxManifest
                    <item id="c0" href="c0.xhtml" media-type="application/xhtml+xml"/>
                    <item id="c1" href="c1.xhtml" media-type="application/xhtml+xml"/>
                  </manifest>
                  <spine$spineTocAttr>
                    <itemref idref="c0"/>
                    <itemref idref="c1"/>
                  </spine>
                </package>""".trimIndent(),
            )

            addText(
                "OEBPS/nav.xhtml",
                """<?xml version="1.0" encoding="UTF-8"?>
                <html xmlns="http://www.w3.org/1999/xhtml" xmlns:epub="http://www.idpf.org/2007/ops">
                <head><title>目录</title></head>
                <body>
                  <nav epub:type="toc">
                    <ol>
                      <li><a href="c0.xhtml">第一章</a></li>
                      <li><a href="c1.xhtml">第二章</a></li>
                    </ol>
                  </nav>
                </body>
                </html>""".trimIndent(),
            )

            if (includeNcx) {
                addText(
                    "OEBPS/toc.ncx",
                    """<?xml version="1.0" encoding="UTF-8"?>
                    <ncx xmlns="http://www.daisy.org/z3986/2005/ncx/" version="2005-1">
                      <navMap>
                        <navPoint id="np1" playOrder="1"><navLabel><text>第一章</text></navLabel><content src="c0.xhtml"/></navPoint>
                        <navPoint id="np2" playOrder="2"><navLabel><text>第二章</text></navLabel><content src="c1.xhtml"/></navPoint>
                      </navMap>
                    </ncx>""".trimIndent(),
                )
            }

            addText(
                "OEBPS/c0.xhtml",
                """<?xml version="1.0" encoding="UTF-8"?>
                <html xmlns="http://www.w3.org/1999/xhtml">
                <head><title>第一章</title><style>body{white-space:pre-wrap;}</style></head>
                <body>$chapterBody</body>
                </html>""".trimIndent(),
            )

            addText(
                "OEBPS/c1.xhtml",
                """<?xml version="1.0" encoding="UTF-8"?>
                <html xmlns="http://www.w3.org/1999/xhtml">
                <head><title>第二章</title></head>
                <body><p>第二章原有正文。</p></body>
                </html>""".trimIndent(),
            )
        }
        return file
    }

    @Test
    fun splitChapterAtSelection_splitsHtmlUpdatesOpfNavAndNcx() {
        val body = "<p>前半段正文内容。</p><div><p>引子 <b>新的分节标题</b> 后半段正文内容。</p></div><p>章末收尾。</p>"
        val epub = createSyntheticEpub(body, includeNcx = true)
        try {
            val res = EpubChapterSplitter.splitChapterAtSelection(
                epubFile = epub,
                chapterHref = "OEBPS/c0.xhtml",
                selectedText = "新的分节标题",
                newTitle = "新的分节标题",
                progression = 0.5,
                uniqueSuffix = "t1",
            )
            assertEquals("OEBPS/c0_st1.xhtml", res.newChapterHref)
            assertEquals("新的分节标题", res.newTitle)

            ZipFile(epub).use { zip ->
                // mimetype remains STORED
                assertEquals(ZipEntry.STORED, zip.getEntry("mimetype").method)

                // Original chapter ends cleanly before selected text
                val beforeHtml = zip.getInputStream(zip.getEntry("OEBPS/c0.xhtml")).bufferedReader().readText()
                assertTrue(beforeHtml.contains("前半段正文内容。"))
                assertTrue(beforeHtml.contains("引子"))
                assertFalse(beforeHtml.contains("新的分节标题"))
                assertFalse(beforeHtml.contains("章末收尾。"))

                // New chapter starts from selected text and retains remainder + head style
                val newEntry = zip.getEntry("OEBPS/c0_st1.xhtml")
                assertNotNull(newEntry)
                val afterHtml = zip.getInputStream(newEntry).bufferedReader().readText()
                assertFalse(afterHtml.contains("前半段正文内容。"))
                assertTrue(afterHtml.contains("新的分节标题"))
                assertTrue(afterHtml.contains("后半段正文内容。"))
                assertTrue(afterHtml.contains("章末收尾。"))
                assertTrue(afterHtml.contains("white-space:pre-wrap"))
                assertTrue(afterHtml.contains("<title>新的分节标题</title>"))

                // OPF spine order: c0 -> split_t1 -> c1
                val opf = Jsoup.parse(
                    zip.getInputStream(zip.getEntry("OEBPS/content.opf")).bufferedReader().readText(),
                    "",
                    Parser.xmlParser(),
                )
                val spineIds = opf.select("spine > itemref").map { it.attr("idref") }
                assertEquals(listOf("c0", "split_t1", "c1"), spineIds)

                // EPUB3 nav.xhtml order: 第一章 -> 新的分节标题 -> 第二章
                val nav = Jsoup.parse(
                    zip.getInputStream(zip.getEntry("OEBPS/nav.xhtml")).bufferedReader().readText(),
                    "",
                    Parser.xmlParser(),
                )
                val navTitles = nav.select("nav a").map { it.text() }
                assertEquals(listOf("第一章", "新的分节标题", "第二章"), navTitles)

                // EPUB2 toc.ncx order & playOrder renumbered 1..3
                val ncx = Jsoup.parse(
                    zip.getInputStream(zip.getEntry("OEBPS/toc.ncx")).bufferedReader().readText(),
                    "",
                    Parser.xmlParser(),
                )
                val ncxTitles = ncx.select("navPoint > navLabel > text").map { it.text() }
                val ncxOrders = ncx.select("navPoint").map { it.attr("playOrder") }
                assertEquals(listOf("第一章", "新的分节标题", "第二章"), ncxTitles)
                assertEquals(listOf("1", "2", "3"), ncxOrders)
            }
        } finally {
            epub.delete()
        }
    }

    @Test
    fun splitChapterAtSelection_disambiguatesDuplicateHeadingUsingProgression() {
        val body = "<p>序言提到 特别章节 但这只是预告。${"填充正文。".repeat(30)}特别章节 真正的正文从这里开始。</p>"
        val epub = createSyntheticEpub(body)
        try {
            val res = EpubChapterSplitter.splitChapterAtSelection(
                epubFile = epub,
                chapterHref = "OEBPS/c0.xhtml",
                selectedText = "特别章节",
                newTitle = "特别章节",
                progression = 0.85,
                uniqueSuffix = "t2",
            )
            ZipFile(epub).use { zip ->
                val beforeHtml = zip.getInputStream(zip.getEntry("OEBPS/c0.xhtml")).bufferedReader().readText()
                val afterHtml = zip.getInputStream(zip.getEntry(res.newChapterHref)).bufferedReader().readText()
                // First occurrence stays in before; second occurrence starts after
                assertTrue(beforeHtml.contains("序言提到 特别章节"))
                assertTrue(afterHtml.contains("特别章节 真正的正文从这里开始。"))
                assertFalse(afterHtml.contains("预告"))
            }
        } finally {
            epub.delete()
        }
    }

    @Test
    fun splitChapterAtSelection_atChapterStart_renamesCurrentChapterTitleInsteadOfSplitting() {
        val epub = createSyntheticEpub("<p>第一章 命运的转折</p><p>后面还有更多内容。</p>", includeNcx = true)
        try {
            val res = EpubChapterSplitter.splitChapterAtSelection(
                epubFile = epub,
                chapterHref = "OEBPS/c0.xhtml",
                selectedText = "第一章 命运的转折",
                newTitle = "第一章 命运的转折",
                progression = 0.0,
            )
            assertTrue(res.renamedOnly)
            assertEquals("OEBPS/c0.xhtml", res.newChapterHref)
            assertEquals("第一章 命运的转折", res.newTitle)

            ZipFile(epub).use { zip ->
                val opf = Jsoup.parse(
                    zip.getInputStream(zip.getEntry("OEBPS/content.opf")).bufferedReader().readText(),
                    "",
                    Parser.xmlParser(),
                )
                // Chapter count unchanged (no empty chapter created)
                assertEquals(listOf("c0", "c1"), opf.select("spine > itemref").map { it.attr("idref") })

                val nav = Jsoup.parse(
                    zip.getInputStream(zip.getEntry("OEBPS/nav.xhtml")).bufferedReader().readText(),
                    "",
                    Parser.xmlParser(),
                )
                assertEquals(listOf("第一章 命运的转折", "第二章"), nav.select("nav a").map { it.text() })

                val ncx = Jsoup.parse(
                    zip.getInputStream(zip.getEntry("OEBPS/toc.ncx")).bufferedReader().readText(),
                    "",
                    Parser.xmlParser(),
                )
                assertEquals(listOf("第一章 命运的转折", "第二章"), ncx.select("navPoint > navLabel > text").map { it.text() })
            }
        } finally {
            epub.delete()
        }
    }

    @Test
    fun splitThenMergeAnotherChapter_preservesManuallySplitChapter() {
        val body = "<p>第一章前半部分。</p><p>手动新建分章</p><p>手动新建分章正文。</p>"
        val epub = createSyntheticEpub(body, includeNcx = true)
        try {
            // 1. Manually split Chapter 1 -> [c0("第一章"), c0_sm1("手动新建分章"), c1("第二章")]
            val splitRes = EpubChapterSplitter.splitChapterAtSelection(
                epubFile = epub,
                chapterHref = "OEBPS/c0.xhtml",
                selectedText = "手动新建分章",
                newTitle = "手动新建分章",
                progression = 0.5,
                uniqueSuffix = "m1",
            )

            // 2. Merge Chapter 2 ("第二章") into the previous chapter ("手动新建分章")
            val mergeRes = EpubChapterSplitter.mergeChapterWithPrevious(
                epubFile = epub,
                targetChapterHref = "OEBPS/c1.xhtml",
                targetTitle = "第二章",
            )
            assertEquals(splitRes.newChapterHref, mergeRes.mergedIntoHref)

            // 3. Verify manually split chapter is STILL intact AND now contains merged Chapter 2 text
            ZipFile(epub).use { zip ->
                val opf = Jsoup.parse(
                    zip.getInputStream(zip.getEntry("OEBPS/content.opf")).bufferedReader().readText(),
                    "",
                    Parser.xmlParser(),
                )
                assertEquals(listOf("c0", "split_m1"), opf.select("spine > itemref").map { it.attr("idref") })
                assertEquals(null, zip.getEntry("OEBPS/c1.xhtml"))

                val nav = Jsoup.parse(
                    zip.getInputStream(zip.getEntry("OEBPS/nav.xhtml")).bufferedReader().readText(),
                    "",
                    Parser.xmlParser(),
                )
                assertEquals(listOf("第一章", "手动新建分章"), nav.select("nav a").map { it.text() })

                val ncx = Jsoup.parse(
                    zip.getInputStream(zip.getEntry("OEBPS/toc.ncx")).bufferedReader().readText(),
                    "",
                    Parser.xmlParser(),
                )
                assertEquals(listOf("第一章", "手动新建分章"), ncx.select("navPoint > navLabel > text").map { it.text() })
                assertEquals(listOf("1", "2"), ncx.select("navPoint").map { it.attr("playOrder") })

                val mergedHtml = zip.getInputStream(zip.getEntry(splitRes.newChapterHref)).bufferedReader().readText()
                assertTrue(mergedHtml.contains("手动新建分章正文。"))
                assertTrue(mergedHtml.contains("第二章原有正文。"))
            }

            // 4. Attempting to merge the very first chapter is cleanly rejected
            try {
                EpubChapterSplitter.mergeChapterWithPrevious(epub, "OEBPS/c0.xhtml", "第一章")
                fail("Expected IllegalArgumentException when merging first chapter")
            } catch (e: IllegalArgumentException) {
                assertTrue(e.message.orEmpty().contains("第一章"))
            }
        } finally {
            epub.delete()
        }
    }

    @Test
    fun splitChapterAtSelection_handlesCrossBlockLineBreakSelectionAndNoEmptyWrappers() {
        val body = "<p>上一段正文。</p><div><p><b>跨行标题</b><br/>副标题</p></div><p>新章节剩余正文。</p>"
        val epub = createSyntheticEpub(body)
        try {
            // WebView Selection.toString() inserts '\n' at <br/> / block boundaries
            val res = EpubChapterSplitter.splitChapterAtSelection(
                epubFile = epub,
                chapterHref = "OEBPS/c0.xhtml",
                selectedText = "跨行标题\n副标题",
                newTitle = "跨行标题 副标题",
                progression = 0.5,
                uniqueSuffix = "t3",
            )
            ZipFile(epub).use { zip ->
                val beforeHtml = zip.getInputStream(zip.getEntry("OEBPS/c0.xhtml")).bufferedReader().readText()
                val afterHtml = zip.getInputStream(zip.getEntry(res.newChapterHref)).bufferedReader().readText()
                assertTrue(beforeHtml.contains("上一段正文。"))
                assertFalse(beforeHtml.contains("<div>"))
                assertTrue(afterHtml.contains("跨行标题"))
                assertTrue(afterHtml.contains("副标题"))
                assertTrue(afterHtml.contains("新章节剩余正文。"))
            }
        } finally {
            epub.delete()
        }
    }

    @Test
    fun splitChapterAtSelection_handlesChineseDirectoryPathAndPercentEncodesOpfNav() {
        val file = File.createTempFile("ebookreader_cjk_dir_", ".epub")
        try {
            ZipOutputStream(FileOutputStream(file)).use { zos ->
                fun addText(name: String, content: String) {
                    zos.putNextEntry(ZipEntry(name))
                    zos.write(content.toByteArray(Charsets.UTF_8))
                    zos.closeEntry()
                }
                addText(
                    "META-INF/container.xml",
                    """<container version="1.0" xmlns="urn:oasis:names:tc:opendocument:xmlns:container"><rootfiles><rootfile full-path="OEBPS/content.opf" media-type="application/oebps-package+xml"/></rootfiles></container>""",
                )
                addText(
                    "OEBPS/content.opf",
                    """<package xmlns="http://www.idpf.org/2007/opf" version="3.0"><manifest><item id="nav" href="nav.xhtml" media-type="application/xhtml+xml" properties="nav"/><item id="c0" href="%E7%AC%AC%E4%B8%80%E5%8D%B7/ch1.xhtml" media-type="application/xhtml+xml"/></manifest><spine><itemref idref="c0"/></spine></package>""",
                )
                addText(
                    "OEBPS/nav.xhtml",
                    """<html xmlns="http://www.w3.org/1999/xhtml" xmlns:epub="http://www.idpf.org/2007/ops"><body><nav epub:type="toc"><ol><li><a href="%E7%AC%AC%E4%B8%80%E5%8D%B7/ch1.xhtml">第一章</a></li></ol></nav></body></html>""",
                )
                addText(
                    "OEBPS/第一卷/ch1.xhtml",
                    """<html xmlns="http://www.w3.org/1999/xhtml"><head><title>第一章</title></head><body><p>前半部分内容。</p><p>第二小节</p><p>后半部分内容。</p></body></html>""",
                )
            }

            val res = EpubChapterSplitter.splitChapterAtSelection(
                epubFile = file,
                chapterHref = "OEBPS/%E7%AC%AC%E4%B8%80%E5%8D%B7/ch1.xhtml",
                selectedText = "第二小节",
                newTitle = "第二小节",
                progression = 0.5,
                uniqueSuffix = "cjk",
            )
            assertEquals("OEBPS/第一卷/ch1_scjk.xhtml", res.newChapterHref)
            ZipFile(file).use { zip ->
                assertNotNull(zip.getEntry("OEBPS/第一卷/ch1_scjk.xhtml"))
                val opfRaw = zip.getInputStream(zip.getEntry("OEBPS/content.opf")).bufferedReader().readText()
                assertTrue(opfRaw.contains("%E7%AC%AC%E4%B8%80%E5%8D%B7/ch1_scjk.xhtml"))
            }
        } finally {
            file.delete()
        }
    }
}
