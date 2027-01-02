package com.ebookreader.data.repository

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.FileOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class EpubSpineChapterExtractorTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun extractChapters_includesOrphanBodyFilesFollowingSvgTocDividers_andExcludesHeadTitleAndNav() {
        // Reproduces HyRead / 時報文化 mixed EPUB layout (e.g. 性史：第一卷 知識的意志):
        // - TOC points only to SVG image divider pages (part_01.xhtml, 02-01.xhtml) and copyright.xhtml
        // - Every XHTML has <head><title>性史：第一卷 知識的意志</title></head>
        // - Real body text lives in 001.xhtml & 002.xhtml right after the dividers in <spine>
        val copyrightBody = "出版者：時報文化出版企業股份有限公司。郵撥：時報文化出版公司。信箱：台北郵局第99信箱。電子郵件信箱：service@example.com。".repeat(12)
        val ch1Body = "一個維多利亞式的體制，權力與知識的論述在十七世紀開始形成，快感與身體的規訓進入現代社會。".repeat(30)
        val ch2Body = "論述的鼓動與懺悔機制構成了現代性科學的核心，真理的生產依賴持續不斷的言說。".repeat(30)

        val epub = buildEpub(
            "mixed_hyread.epub",
            mapOf(
                "META-INF/container.xml" to containerXml("OEBPS/content.opf"),
                "OEBPS/content.opf" to """
                    <?xml version="1.0" encoding="UTF-8"?>
                    <package xmlns="http://www.idpf.org/2007/opf" version="3.0">
                      <metadata xmlns:dc="http://purl.org/dc/elements/1.1/">
                        <dc:title>性史：第一卷 知識的意志</dc:title>
                      </metadata>
                      <manifest>
                        <item id="nav.xhtml" href="Text/nav.xhtml" media-type="application/xhtml+xml" properties="nav"/>
                        <item id="part_01" href="Text/part_01.xhtml" media-type="application/xhtml+xml" properties="svg"/>
                        <item id="x001" href="Text/001.xhtml" media-type="application/xhtml+xml"/>
                        <item id="part_02" href="Text/part_02.xhtml" media-type="application/xhtml+xml" properties="svg"/>
                        <item id="x02-01" href="Text/02-01.xhtml" media-type="application/xhtml+xml" properties="svg"/>
                        <item id="x002" href="Text/002.xhtml" media-type="application/xhtml+xml"/>
                        <item id="copyright" href="Text/copyright.xhtml" media-type="application/xhtml+xml"/>
                      </manifest>
                      <spine>
                        <itemref idref="nav.xhtml"/>
                        <itemref idref="part_01"/>
                        <itemref idref="x001"/>
                        <itemref idref="part_02"/>
                        <itemref idref="x02-01"/>
                        <itemref idref="x002"/>
                        <itemref idref="copyright"/>
                      </spine>
                    </package>
                """.trimIndent(),
                "OEBPS/Text/nav.xhtml" to """
                    <?xml version="1.0" encoding="utf-8"?>
                    <html xmlns="http://www.w3.org/1999/xhtml" xmlns:epub="http://www.idpf.org/2007/ops">
                    <head><title>性史：第一卷 知識的意志</title></head>
                    <body>
                      <nav epub:type="toc"><ol>
                        <li><a href="../Text/part_01.xhtml">第一部｜我們這些其他的，維多利亞人</a></li>
                        <li><a href="../Text/part_02.xhtml">第二部｜壓抑假說</a>
                          <ol><li><a href="../Text/02-01.xhtml">第一章—論述的鼓動</a></li></ol>
                        </li>
                        <li><a href="../Text/copyright.xhtml">版權</a></li>
                      </ol></nav>
                    </body>
                    </html>
                """.trimIndent(),
                "OEBPS/Text/part_01.xhtml" to svgDividerPage("性史：第一卷 知識的意志"),
                "OEBPS/Text/001.xhtml" to bodyPage("性史：第一卷 知識的意志", ch1Body),
                "OEBPS/Text/part_02.xhtml" to svgDividerPage("性史：第一卷 知識的意志"),
                "OEBPS/Text/02-01.xhtml" to svgDividerPage("性史：第一卷 知識的意志"),
                "OEBPS/Text/002.xhtml" to bodyPage("性史：第一卷 知識的意志", ch2Body),
                "OEBPS/Text/copyright.xhtml" to bodyPage("性史：第一卷 知識的意志", copyrightBody),
            ),
        )

        val chapters = EpubSpineChapterExtractor.extractChapters(epub)

        assertEquals(3, chapters.size)
        assertEquals("第一部｜我們這些其他的，維多利亞人", chapters[0].first)
        assertTrue(chapters[0].second.contains("維多利亞式的體制"))
        assertFalse("<head><title> must not leak into chapter body", chapters[0].second.contains("知識的意志"))

        assertEquals("第一章—論述的鼓動", chapters[1].first)
        assertTrue(chapters[1].second.contains("論述的鼓動與懺悔機制"))

        assertEquals("版權", chapters[2].first)
        assertTrue(chapters[2].second.contains("時報文化出版"))

        val totalBodyChars = chapters.sumOf { it.second.length }
        assertTrue("All orphan spine body chapters must be indexed (got $totalBodyChars)", totalBodyChars > ch1Body.length + ch2Body.length)
    }

    @Test
    fun extractChapters_supportsEpub2NcxAndPercentEncodedChinesePaths_andMergesMultiFileChapters() {
        val epub = buildEpub(
            "epub2_encoded.epub",
            mapOf(
                "META-INF/container.xml" to containerXml("content.opf"),
                "content.opf" to """
                    <?xml version="1.0" encoding="UTF-8"?>
                    <package xmlns="http://www.idpf.org/2007/opf" version="2.0">
                      <manifest>
                        <item id="ncx" href="toc.ncx" media-type="application/x-dtbncx+xml"/>
                        <item id="c1a" href="text/%E7%AC%AC%E4%B8%80%E7%AB%A0_a.xhtml" media-type="application/xhtml+xml"/>
                        <item id="c1b" href="text/%E7%AC%AC%E4%B8%80%E7%AB%A0_b.xhtml" media-type="application/xhtml+xml"/>
                      </manifest>
                      <spine toc="ncx">
                        <itemref idref="c1a"/>
                        <itemref idref="c1b"/>
                      </spine>
                    </package>
                """.trimIndent(),
                "toc.ncx" to """
                    <?xml version="1.0" encoding="UTF-8"?>
                    <ncx xmlns="http://www.daisy.org/z3986/2005/ncx/" version="2005-1">
                      <navMap>
                        <navPoint id="np1">
                          <navLabel><text>第一章 起点</text></navLabel>
                          <content src="text/%E7%AC%AC%E4%B8%80%E7%AB%A0_a.xhtml#top"/>
                        </navPoint>
                      </navMap>
                    </ncx>
                """.trimIndent(),
                "text/第一章_a.xhtml" to bodyPage("书名", "第一部分正文内容"),
                "text/第一章_b.xhtml" to bodyPage("书名", "续接的第二部分正文内容"),
            ),
        )

        val chapters = EpubSpineChapterExtractor.extractChapters(epub)
        assertEquals(1, chapters.size)
        assertEquals("第一章 起点", chapters[0].first)
        assertTrue(chapters[0].second.contains("第一部分正文内容"))
        assertTrue(chapters[0].second.contains("续接的第二部分正文内容"))
    }

    @Test
    fun isEpubZip_detectsEpubWithoutExtension() {
        val noExt = buildEpub(
            "truncated_name.sk)",
            mapOf(
                "mimetype" to "application/epub+zip",
                "META-INF/container.xml" to containerXml("OEBPS/content.opf"),
            ),
        )
        assertTrue(EpubSpineChapterExtractor.isEpubZip(noExt))

        val plainTxt = tempFolder.newFile("notes.txt").apply { writeText("plain text not a zip") }
        assertFalse(EpubSpineChapterExtractor.isEpubZip(plainTxt))
    }

    @Test
    fun resolveRelativePath_normalizesParentSegmentsAndFragments() {
        assertEquals(
            "OEBPS/Text/part_01.xhtml",
            EpubSpineChapterExtractor.resolveRelativePath("OEBPS/Text", "../Text/part_01.xhtml#sec1"),
        )
        assertEquals(
            "OEBPS/Text/001.xhtml",
            EpubSpineChapterExtractor.resolveRelativePath("OEBPS", "Text/001.xhtml?v=1"),
        )
    }

    private fun containerXml(opfPath: String): String = """
        <?xml version="1.0" encoding="UTF-8"?>
        <container version="1.0" xmlns="urn:oasis:names:tc:opendocument:xmlns:container">
          <rootfiles><rootfile full-path="$opfPath" media-type="application/oebps-package+xml"/></rootfiles>
        </container>
    """.trimIndent()

    private fun svgDividerPage(headTitle: String): String = """
        <?xml version="1.0" encoding="utf-8"?>
        <html xmlns="http://www.w3.org/1999/xhtml">
        <head><title>$headTitle</title></head>
        <body><div><svg xmlns="http://www.w3.org/2000/svg"><image href="../Images/01.jpg"/></svg></div></body>
        </html>
    """.trimIndent()

    private fun bodyPage(headTitle: String, body: String): String = """
        <?xml version="1.0" encoding="utf-8"?>
        <html xmlns="http://www.w3.org/1999/xhtml">
        <head><title>$headTitle</title></head>
        <body><p>$body</p></body>
        </html>
    """.trimIndent()

    private fun buildEpub(fileName: String, entries: Map<String, String>): File {
        val file = tempFolder.newFile(fileName)
        ZipOutputStream(FileOutputStream(file)).use { zout ->
            for ((name, content) in entries) {
                zout.putNextEntry(ZipEntry(name))
                zout.write(content.toByteArray(Charsets.UTF_8))
                zout.closeEntry()
            }
        }
        return file
    }
}
