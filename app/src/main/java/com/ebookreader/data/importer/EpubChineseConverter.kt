package com.ebookreader.data.importer

import com.github.houbb.opencc4j.util.ZhConverterUtil
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import org.jsoup.nodes.Node
import org.jsoup.nodes.TextNode
import org.jsoup.parser.Parser
import org.jsoup.select.NodeVisitor
import java.io.File
import java.io.FileOutputStream
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

/**
 * EPUB 繁简转换器（生成独立缓存副本，不修改原始 EPUB）：
 * 1. 转换 XHTML/HTML 文本节点与 EPUB2 NCX 目录文本，完整保留换行与空白；
 * 2. 同步改写 OPF `<dc:language>` 与 HTML `lang`/`xml:lang`（繁→简改为 `zh-CN`，简→繁改为 `zh-TW`），
 *    避免 Android WebView 继续按原语言（如 `zh-TW`）选型导致简体字退化为宋体/黑体混排与台标居中标点；
 * 3. 剥离转换副本内的 `@font-face`（子集化内嵌字体或繁体优先本地字体栈如 `hyfont.css`）及对立字形的显式字体名，
 *    让正文统一平滑回退至目标语言的系统字族，同时保留字号、行距、缩进、颜色等全部原有排版样式。
 */
internal object EpubChineseConverter {

    /** 转换副本缓存版本号：改动转换逻辑时递增，使旧副本自动失效。 */
    const val CACHE_VERSION = 3

    private val ALL_CACHE_SUFFIXES = listOf("t2s2", "s2t2", "t2s3", "s2t3")

    private val CHINESE_LANG_REGEX = Regex("""^zh(?:[-_][a-zA-Z0-9]+)*$""", RegexOption.IGNORE_CASE)

    private val OPF_LANGUAGE_REGEX = Regex(
        """(<(?:[a-zA-Z0-9_.-]+:)?language\b[^>]*>)([^<]*)(</(?:[a-zA-Z0-9_.-]+:)?language\s*>)""",
        RegexOption.IGNORE_CASE,
    )

    private val FONT_FAMILY_DECL_REGEX = Regex(
        """(font-family\s*:\s*)([^;{}]+)(;?)""",
        RegexOption.IGNORE_CASE,
    )

    /** 繁体专属/强倾向字体关键词（繁→简时移除，避免缺简体字形或触发台标字形混排）。 */
    private val TC_FONT_TOKENS = setOf(
        "pingfang tc", "pingfang hk", "heiti tc", "songti tc", "kaiti tc",
        "noto sans cjk tc", "noto serif cjk tc", "noto sans tc", "noto serif tc",
        "noto sans cjk hk", "noto serif cjk hk",
        "source han sans tc", "source han serif tc", "source han sans tw", "source han serif tw",
        "pmingliu", "mingliu", "mingliu_hkscs", "dfkai-sb", "biaukai",
        "lisong pro", "lihei pro", "apple ligothic", "apple lisung",
        "microsoft jhenghei", "microsoft jhenghei ui",
        "新細明體", "細明體", "標楷體", "微軟正黑體", "蘋方-繁", "黑體-繁", "宋體-繁", "楷體-繁", "方體",
    )

    /** 简体专属/强倾向字体关键词（简→繁时移除，避免缺繁体字形混排）。 */
    private val SC_FONT_TOKENS = setOf(
        "pingfang sc", "heiti sc", "songti sc", "kaiti sc",
        "noto sans cjk sc", "noto serif cjk sc", "noto sans sc", "noto serif sc",
        "source han sans sc", "source han serif sc", "source han sans cn", "source han serif cn",
        "simsun", "nsimsun", "simhei", "fangsong", "kaiti",
        "stsong", "stheiti", "stkaiti", "stfangsong",
        "microsoft yahei", "microsoft yahei ui",
        "宋体", "新宋体", "黑体", "楷体", "仿宋", "微软雅黑", "苹方-简", "黑体-简", "宋体-简", "楷体-简", "方体",
    )

    private val SERIF_HINT_TOKENS = listOf("serif", "ming", "song", "kai", "明", "宋", "楷", "仿宋")

    fun cacheSuffix(toSimplified: Boolean): String =
        if (toSimplified) "t2s$CACHE_VERSION" else "s2t$CACHE_VERSION"

    fun cacheFileFor(epubFile: File, toSimplified: Boolean): File =
        File(epubFile.parentFile, "${epubFile.nameWithoutExtension}.${cacheSuffix(toSimplified)}.epub")

    /** 清理该书所有新旧版本的繁简转换缓存副本（拆章/合并章后调用）。 */
    fun deleteCaches(epubFile: File) {
        val parent = epubFile.parentFile ?: return
        val base = epubFile.nameWithoutExtension
        for (suffix in ALL_CACHE_SUFFIXES) {
            File(parent, "$base.$suffix.epub").delete()
        }
    }

    fun convertEpub(epubFile: File, toSimplified: Boolean): File {
        val outFile = cacheFileFor(epubFile, toSimplified)
        if (outFile.exists() && outFile.lastModified() >= epubFile.lastModified()) {
            return outFile
        }
        // 清理同方向旧版缓存，避免磁盘残留双份副本
        val legacySuffix = if (toSimplified) "t2s2" else "s2t2"
        File(epubFile.parentFile, "${epubFile.nameWithoutExtension}.$legacySuffix.epub").delete()

        val tmp = File(outFile.parentFile, "${outFile.name}.tmp")
        try {
            ZipFile(epubFile).use { zin ->
                ZipOutputStream(FileOutputStream(tmp)).use { zout ->
                    val entries = zin.entries()
                    while (entries.hasMoreElements()) {
                        val entry = entries.nextElement()
                        var data = zin.getInputStream(entry).readBytes()
                        if (!entry.isDirectory) {
                            val lower = entry.name.lowercase()
                            data = when {
                                isHtmlEntry(lower) -> {
                                    val text = String(data, Charsets.UTF_8)
                                    val converted = convertXhtml(text, toSimplified)
                                    if (converted != text) converted.toByteArray(Charsets.UTF_8) else data
                                }
                                lower.endsWith(".opf") -> {
                                    val xml = String(data, Charsets.UTF_8)
                                    val converted = convertOpfLanguage(xml, toSimplified)
                                    if (converted != xml) converted.toByteArray(Charsets.UTF_8) else data
                                }
                                lower.endsWith(".ncx") -> {
                                    val xml = String(data, Charsets.UTF_8)
                                    val converted = convertNcx(xml, toSimplified)
                                    if (converted != xml) converted.toByteArray(Charsets.UTF_8) else data
                                }
                                lower.endsWith(".css") -> {
                                    val css = String(data, Charsets.UTF_8)
                                    val normalized = normalizeCssForScript(css, toSimplified)
                                    if (normalized != css) normalized.toByteArray(Charsets.UTF_8) else data
                                }
                                else -> data
                            }
                        }

                        val newEntry = ZipEntry(entry.name)
                        if (entry.time >= 0) newEntry.time = entry.time
                        newEntry.comment = entry.comment
                        newEntry.extra = entry.extra
                        if (entry.method == ZipEntry.STORED) {
                            newEntry.method = ZipEntry.STORED
                            newEntry.size = data.size.toLong()
                            newEntry.compressedSize = data.size.toLong()
                            newEntry.crc = CRC32().also { it.update(data) }.value
                        }
                        zout.putNextEntry(newEntry)
                        zout.write(data)
                        zout.closeEntry()
                    }
                }
            }
            if (!tmp.renameTo(outFile)) {
                tmp.copyTo(outFile, overwrite = true)
                tmp.delete()
            }
            return outFile
        } catch (e: Exception) {
            tmp.delete()
            throw Exception("繁简转换失败: ${e.message}", e)
        }
    }

    internal fun isChineseLangTag(lang: String): Boolean =
        CHINESE_LANG_REGEX.matches(lang.trim())

    internal fun targetLangTag(toSimplified: Boolean): String =
        if (toSimplified) "zh-CN" else "zh-TW"

    /** 更新 OPF 中的中文 `<dc:language>` 标签，使 Readium 与 WebView 采用目标字形语言。 */
    internal fun convertOpfLanguage(opfXml: String, toSimplified: Boolean): String {
        val targetLang = targetLangTag(toSimplified)
        return OPF_LANGUAGE_REGEX.replace(opfXml) { m ->
            val current = m.groupValues[2].trim()
            if (isChineseLangTag(current)) {
                "${m.groupValues[1]}$targetLang${m.groupValues[3]}"
            } else {
                m.value
            }
        }
    }

    /** 转换 EPUB2 `toc.ncx` 中的 `<text>` 标题文本。 */
    internal fun convertNcx(ncxXml: String, toSimplified: Boolean): String {
        val doc = Jsoup.parse(ncxXml, "", Parser.xmlParser())
        doc.outputSettings().prettyPrint(false).syntax(Document.OutputSettings.Syntax.xml)
        for (textEl in doc.select("text")) {
            for (node in textEl.textNodes()) {
                val original = node.wholeText
                val converted = convertChinese(original, toSimplified)
                if (converted != original) node.text(converted)
            }
        }
        var out = doc.outerHtml()
        if (ncxXml.trimStart().startsWith("<?xml") && !out.trimStart().startsWith("<?xml")) {
            out = "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n" + out
        }
        return out
    }

    /**
     * 转换单个 XHTML/HTML 文档：
     * - 文本节点做繁简转换（保留 `wholeText` 换行与缩进，跳过 `script`）；
     * - `<style>` 与行内 `style` 清洗字体声明；
     * - 同步改写中文 `lang` / `xml:lang`，并在根 `<html>` 无显式外语声明时写入目标语言标签。
     */
    internal fun convertXhtml(html: String, toSimplified: Boolean): String {
        val targetLang = targetLangTag(toSimplified)
        val doc = Jsoup.parse(html, "", Parser.xmlParser())
        doc.outputSettings().prettyPrint(false).syntax(Document.OutputSettings.Syntax.xml)

        doc.traverse(object : NodeVisitor {
            override fun head(node: Node, depth: Int) {
                when (node) {
                    is TextNode -> {
                        val parentName = node.parent()?.nodeName()?.lowercase()
                        when (parentName) {
                            "script" -> Unit
                            "style" -> {
                                val original = node.wholeText
                                val normalized = normalizeCssForScript(original, toSimplified)
                                if (normalized != original) node.text(normalized)
                            }
                            else -> {
                                val original = node.wholeText
                                val converted = convertChinese(original, toSimplified)
                                if (converted != original) node.text(converted)
                            }
                        }
                    }
                    is Element -> {
                        updateLangAttrIfChinese(node, "lang", targetLang)
                        updateLangAttrIfChinese(node, "xml:lang", targetLang)
                        if (node.hasAttr("style")) {
                            val rawStyle = node.attr("style")
                            if (rawStyle.contains("font-family", ignoreCase = true)) {
                                val cleaned = normalizeCssForScript(rawStyle, toSimplified)
                                if (cleaned != rawStyle) node.attr("style", cleaned)
                            }
                        }
                    }
                }
            }

            override fun tail(node: Node, depth: Int) {}
        })

        // 根 <html> 若未声明语言或声明为中文，显式补齐 lang + xml:lang，确保 WebView 使用目标语言系统字形。
        val htmlEl = doc.selectFirst("html")
        if (htmlEl != null) {
            val existingLang = htmlEl.attr("lang").trim()
            val existingXmlLang = htmlEl.attr("xml:lang").trim()
            val hasForeignLang = (existingLang.isNotEmpty() && !isChineseLangTag(existingLang)) ||
                (existingXmlLang.isNotEmpty() && !isChineseLangTag(existingXmlLang))
            if (!hasForeignLang) {
                htmlEl.attr("lang", targetLang)
                htmlEl.attr("xml:lang", targetLang)
            }
        }

        var out = doc.outerHtml()
        if (html.trimStart().startsWith("<?xml") && !out.trimStart().startsWith("<?xml")) {
            out = "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n" + out
        }
        return out
    }

    /**
     * 规范化转换副本中的 CSS 字体声明：
     * 1. 移除所有 `@font-face { ... }`（避免原书子集化繁体字体缺简体字形，或如 `hyfont.css` 的
     *    TC 优先 `local(...)` + `unicode-range` 规则导致正文与标点拼凑混排）；
     * 2. 移除 `font-family` 中与目标字形对立的显式字体名（如繁→简移除 `標楷體`/`PingFang TC`/`PMingLiU` 等）。
     */
    internal fun normalizeCssForScript(css: String, toSimplified: Boolean): String {
        val withoutFontFace = stripAtFontFace(css)
        if (!withoutFontFace.contains("font-family", ignoreCase = true)) return withoutFontFace
        val blocked = if (toSimplified) TC_FONT_TOKENS else SC_FONT_TOKENS

        return FONT_FAMILY_DECL_REGEX.replace(withoutFontFace) { m ->
            val prefix = m.groupValues[1]
            val rawValue = m.groupValues[2]
            val semi = m.groupValues[3]
            val hasImportant = rawValue.contains("!important", ignoreCase = true)
            val valueBody = if (hasImportant) {
                rawValue.replace(Regex("""!important\s*$""", RegexOption.IGNORE_CASE), "").trim()
            } else {
                rawValue.trim()
            }

            val parts = splitFontFamilyList(valueBody)
            var removedAny = false
            var removedSerifLike = false
            val kept = mutableListOf<String>()
            for (part in parts) {
                val unquoted = part.trim().trim('"', '\'').trim()
                val lower = unquoted.lowercase()
                val isOppositeScript = lower in blocked ||
                    (toSimplified && (lower.startsWith("cwtex") || lower.startsWith("hanwang")))
                if (isOppositeScript) {
                    removedAny = true
                    if (SERIF_HINT_TOKENS.any { lower.contains(it) }) removedSerifLike = true
                } else if (part.trim().isNotEmpty()) {
                    kept.add(part.trim())
                }
            }
            if (!removedAny) return@replace m.value
            if (kept.isEmpty()) {
                kept.add(if (removedSerifLike) "serif" else "sans-serif")
            }
            val rebuilt = kept.joinToString(", ") + if (hasImportant) " !important" else ""
            "$prefix$rebuilt$semi"
        }
    }

    /** 括号配平剥离 `@font-face { ... }` 块，正确跳过注释与引号内字符。 */
    internal fun stripAtFontFace(css: String): String {
        if (!css.contains("@font-face", ignoreCase = true)) return css
        val sb = StringBuilder(css.length)
        var i = 0
        val n = css.length
        while (i < n) {
            // 保留 /* ... */ 注释原样，避免误匹配注释内的 @font-face
            if (i + 1 < n && css[i] == '/' && css[i + 1] == '*') {
                val end = css.indexOf("*/", i + 2)
                if (end < 0) {
                    sb.append(css, i, n)
                    break
                }
                sb.append(css, i, end + 2)
                i = end + 2
                continue
            }
            if (css.regionMatches(i, "@font-face", 0, 10, ignoreCase = true)) {
                val afterKeyword = i + 10
                val boundaryOk = afterKeyword >= n || css[afterKeyword].isWhitespace() || css[afterKeyword] == '{'
                if (boundaryOk) {
                    var j = afterKeyword
                    while (j < n && css[j] != '{' && css[j] != ';') j++
                    if (j < n && css[j] == '{') {
                        var depth = 0
                        var quote: Char? = null
                        while (j < n) {
                            val ch = css[j]
                            if (quote != null) {
                                if (ch == '\\' && j + 1 < n) {
                                    j += 2
                                    continue
                                }
                                if (ch == quote) quote = null
                            } else {
                                when {
                                    ch == '"' || ch == '\'' -> quote = ch
                                    ch == '/' && j + 1 < n && css[j + 1] == '*' -> {
                                        val cEnd = css.indexOf("*/", j + 2)
                                        j = if (cEnd < 0) n else cEnd + 2
                                        continue
                                    }
                                    ch == '{' -> depth++
                                    ch == '}' -> {
                                        depth--
                                        if (depth == 0) {
                                            j++
                                            break
                                        }
                                    }
                                }
                            }
                            j++
                        }
                        i = j
                        continue
                    }
                }
            }
            sb.append(css[i])
            i++
        }
        return sb.toString()
    }

    private fun splitFontFamilyList(value: String): List<String> {
        val result = mutableListOf<String>()
        val cur = StringBuilder()
        var quote: Char? = null
        for (ch in value) {
            if (quote != null) {
                cur.append(ch)
                if (ch == quote) quote = null
            } else {
                when (ch) {
                    '"', '\'' -> {
                        quote = ch
                        cur.append(ch)
                    }
                    ',' -> {
                        result.add(cur.toString())
                        cur.setLength(0)
                    }
                    else -> cur.append(ch)
                }
            }
        }
        if (cur.isNotEmpty()) result.add(cur.toString())
        return result
    }

    private fun updateLangAttrIfChinese(el: Element, attrName: String, targetLang: String) {
        if (!el.hasAttr(attrName)) return
        val current = el.attr(attrName).trim()
        if (isChineseLangTag(current) && !current.equals(targetLang, ignoreCase = true)) {
            el.attr(attrName, targetLang)
        }
    }

    private fun isHtmlEntry(lowerName: String): Boolean =
        lowerName.endsWith(".xhtml") || lowerName.endsWith(".html") || lowerName.endsWith(".htm")

    private fun convertChinese(text: String, toSimplified: Boolean): String {
        if (text.isBlank()) return text
        return try {
            if (toSimplified) ZhConverterUtil.toSimple(text) else ZhConverterUtil.toTraditional(text)
        } catch (_: Exception) {
            text
        }
    }
}
