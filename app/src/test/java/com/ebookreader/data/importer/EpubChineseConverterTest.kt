package com.ebookreader.data.importer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.FileOutputStream
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

class EpubChineseConverterTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun convertOpfLanguage_rewritesChineseTagsAndPreservesForeignLanguages() {
        val opf = """
            <?xml version="1.0" encoding="UTF-8"?>
            <package xmlns="http://www.idpf.org/2007/opf" version="3.0">
              <metadata xmlns:dc="http://purl.org/dc/elements/1.1/">
                <dc:language>zh-TW</dc:language>
                <dc:language>fr</dc:language>
                <dc:title>性史：第一卷 知識的意志</dc:title>
              </metadata>
            </package>
        """.trimIndent()

        val simplified = EpubChineseConverter.convertOpfLanguage(opf, toSimplified = true)
        assertTrue(simplified.contains("<dc:language>zh-CN</dc:language>"))
        assertTrue(simplified.contains("<dc:language>fr</dc:language>"))
        assertFalse(simplified.contains("zh-TW"))

        val traditional = EpubChineseConverter.convertOpfLanguage(simplified, toSimplified = false)
        assertTrue(traditional.contains("<dc:language>zh-TW</dc:language>"))
        assertTrue(traditional.contains("<dc:language>fr</dc:language>"))
    }

    @Test
    fun convertXhtml_updatesLangAndXmlLang_convertsText_preservesWhitespaceAndSkipsScript() {
        val xhtml = """<?xml version="1.0" encoding="utf-8"?>
<!DOCTYPE html>
<html xmlns="http://www.w3.org/1999/xhtml">
<head>
<title>知識的意志</title>
<style>
@font-face { font-family: "SubsetTC"; src: url("../Fonts/tc.ttf"); }
p { font-family: "PMingLiU", serif; color: #333; }
</style>
<script>var label = "知識的意志";</script>
</head>
<body>
<p lang="zh-Hant" style="font-family: 'PingFang TC', sans-serif; line-height: 1.5em;">  第一行壓抑假說
  第二行論述權力</p>
</body>
</html>"""

        val out = EpubChineseConverter.convertXhtml(xhtml, toSimplified = true)

        assertTrue("XML declaration should be preserved", out.trimStart().startsWith("<?xml"))
        assertTrue("Root html must declare zh-CN lang", out.contains("""lang="zh-CN""""))
        assertTrue("Root html must declare zh-CN xml:lang", out.contains("""xml:lang="zh-CN""""))
        assertFalse("Old zh-Hant lang must be replaced", out.contains("zh-Hant"))
        assertTrue("Body text must be converted to simplified", out.contains("第一行压抑假说"))
        assertTrue("Newlines and indentation inside text node must be preserved", out.contains("第一行压抑假说\n  第二行论述权力"))
        assertTrue("Script text must remain untouched", out.contains("""var label = "知識的意志";"""))
        assertFalse("Inline @font-face must be stripped", out.contains("@font-face"))
        assertFalse("TC-only font PMingLiU must be removed", out.contains("PMingLiU"))
        assertFalse("TC-only font PingFang TC must be removed", out.contains("PingFang TC"))
        assertTrue("Non-font CSS rules must remain intact", out.contains("color: #333"))
        assertTrue("Inline non-font styles must remain intact", out.contains("line-height: 1.5em"))
    }

    @Test
    fun normalizeCssForScript_stripsHyfontAndEmbeddedFontFace_keepsLayoutStyles() {
        val hyfontCss = """
            @charset "UTF-8";
            /* 明體 */
            @font-face {
                font-family: hy-mfont;
                src: local("LiSong Pro"),local("新細明體"),local("PMingLiU"),local("Serif");
            }
            @font-face {
                font-family: hy-mfont;
                unicode-range: u+2014;
                src: local("Songti TC"),local("Songti SC"),local("Sans-Serif");
            }
            p {
                font-family: hy-mfont, serif;
                text-indent: 2em;
                line-height: 1.5em;
            }
            .nav {
                font-family: serif, 標楷體;
            }
            .only-tc {
                font-family: "新細明體", "PMingLiU" !important;
            }
        """.trimIndent()

        val normalized = EpubChineseConverter.normalizeCssForScript(hyfontCss, toSimplified = true)
        assertFalse("All @font-face blocks must be stripped", normalized.contains("@font-face"))
        assertFalse("TC font 標楷體 must be stripped", normalized.contains("標楷體"))
        assertFalse("TC font 新細明體 must be stripped", normalized.contains("新細明體"))
        assertTrue("Layout rules must remain intact", normalized.contains("text-indent: 2em;"))
        assertTrue("Fallback serif must remain", normalized.contains("font-family: hy-mfont, serif;"))
        assertTrue("Emptied TC serif stack falls back to serif with !important", normalized.contains("font-family: serif !important;"))
    }

    @Test
    fun convertEpub_rewritesOpfCssXhtmlNcx_preservesStoredMimetype_andCleansLegacyCache() {
        val epub = createSampleTraditionalEpub()
        val legacyCache = File(epub.parentFile, "${epub.nameWithoutExtension}.t2s2.epub").apply {
            writeText("stale-v2-cache")
        }

        val converted = EpubChineseConverter.convertEpub(epub, toSimplified = true)
        assertTrue(converted.exists())
        assertEquals("${epub.nameWithoutExtension}.t2s3.epub", converted.name)
        assertFalse("Legacy t2s2 cache should be removed on v3 generation", legacyCache.exists())

        ZipFile(converted).use { zip ->
            val mimetypeEntry = zip.getEntry("mimetype")
            assertEquals(ZipEntry.STORED, mimetypeEntry.method)

            val opf = zip.getInputStream(zip.getEntry("OEBPS/content.opf")).readBytes().toString(Charsets.UTF_8)
            assertTrue(opf.contains("<dc:language>zh-CN</dc:language>"))
            assertFalse(opf.contains("zh-TW"))

            val css = zip.getInputStream(zip.getEntry("OEBPS/Styles/hyfont.css")).readBytes().toString(Charsets.UTF_8)
            assertFalse(css.contains("@font-face"))

            val nav = zip.getInputStream(zip.getEntry("OEBPS/Text/nav.xhtml")).readBytes().toString(Charsets.UTF_8)
            assertTrue(nav.contains("""lang="zh-CN""""))
            assertTrue(nav.contains("知识的意志"))

            val body = zip.getInputStream(zip.getEntry("OEBPS/Text/001.xhtml")).readBytes().toString(Charsets.UTF_8)
            assertTrue(body.contains("""xml:lang="zh-CN""""))
            assertTrue(body.contains("维多利亚"))
            assertTrue(body.contains("压抑"))

            val ncx = zip.getInputStream(zip.getEntry("OEBPS/toc.ncx")).readBytes().toString(Charsets.UTF_8)
            assertTrue(ncx.contains("压抑假说"))
        }

        // Cross-feature cache cleanup (split/merge chapter invalidation)
        EpubChineseConverter.deleteCaches(epub)
        assertFalse("deleteCaches must clear v3 cache file", converted.exists())
    }

    private fun createSampleTraditionalEpub(): File {
        val file = tempFolder.newFile("foucault.epub")
        ZipOutputStream(FileOutputStream(file)).use { zout ->
            val mimeBytes = "application/epub+zip".toByteArray(Charsets.UTF_8)
            val mimeEntry = ZipEntry("mimetype").apply {
                method = ZipEntry.STORED
                size = mimeBytes.size.toLong()
                compressedSize = mimeBytes.size.toLong()
                crc = CRC32().also { it.update(mimeBytes) }.value
            }
            zout.putNextEntry(mimeEntry)
            zout.write(mimeBytes)
            zout.closeEntry()

            fun addText(name: String, content: String) {
                zout.putNextEntry(ZipEntry(name))
                zout.write(content.toByteArray(Charsets.UTF_8))
                zout.closeEntry()
            }

            addText(
                "META-INF/container.xml",
                """<?xml version="1.0" encoding="UTF-8"?>
                <container version="1.0" xmlns="urn:oasis:names:tc:opendocument:xmlns:container">
                  <rootfiles><rootfile full-path="OEBPS/content.opf" media-type="application/oebps-package+xml"/></rootfiles>
                </container>""".trimIndent(),
            )
            addText(
                "OEBPS/content.opf",
                """<?xml version="1.0" encoding="UTF-8"?>
                <package xmlns="http://www.idpf.org/2007/opf" version="3.0">
                  <metadata xmlns:dc="http://purl.org/dc/elements/1.1/">
                    <dc:language>zh-TW</dc:language>
                    <dc:title>性史：第一卷 知識的意志</dc:title>
                  </metadata>
                  <manifest>
                    <item id="ncx" href="toc.ncx" media-type="application/x-dtbncx+xml"/>
                    <item id="nav" href="Text/nav.xhtml" media-type="application/xhtml+xml" properties="nav"/>
                    <item id="hyfont" href="Styles/hyfont.css" media-type="text/css"/>
                    <item id="ch1" href="Text/001.xhtml" media-type="application/xhtml+xml"/>
                  </manifest>
                  <spine toc="ncx">
                    <itemref idref="ch1"/>
                  </spine>
                </package>""".trimIndent(),
            )
            addText(
                "OEBPS/Styles/hyfont.css",
                """@font-face { font-family: hy-mfont; src: local("LiSong Pro"), local("新細明體"), local("Serif"); }""",
            )
            addText(
                "OEBPS/Text/nav.xhtml",
                """<?xml version="1.0" encoding="utf-8"?>
                <html xmlns="http://www.w3.org/1999/xhtml" xmlns:epub="http://www.idpf.org/2007/ops" lang="zh-TW" xml:lang="zh-TW">
                <head><title>目錄</title></head>
                <body><nav epub:type="toc"><ol><li><a href="../Text/001.xhtml">知識的意志</a></li></ol></nav></body>
                </html>""".trimIndent(),
            )
            addText(
                "OEBPS/toc.ncx",
                """<?xml version="1.0" encoding="utf-8"?>
                <ncx xmlns="http://www.daisy.org/z3986/2005/ncx/" version="2005-1">
                  <navMap><navPoint id="p1"><navLabel><text>壓抑假說</text></navLabel><content src="Text/001.xhtml"/></navPoint></navMap>
                </ncx>""".trimIndent(),
            )
            addText(
                "OEBPS/Text/001.xhtml",
                """<?xml version="1.0" encoding="utf-8"?>
                <html xmlns="http://www.w3.org/1999/xhtml">
                <head><title>性史：第一卷 知識的意志</title></head>
                <body><p>一個維多利亞式的體制與現代壓抑假說。</p></body>
                </html>""".trimIndent(),
            )
        }
        return file
    }
}
