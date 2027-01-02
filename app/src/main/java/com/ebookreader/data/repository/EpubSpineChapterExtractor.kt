package com.ebookreader.data.repository

import org.jsoup.Jsoup
import org.jsoup.parser.Parser
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipFile

/**
 * EPUB 章节正文抽取器（按 Spine 阅读顺序遍历 + TOC 目录标题归属）：
 *
 * 解决混排 EPUB（如时報文化 / HyRead 出版物）常见的「目录仅指向 SVG/图片扉页（`part_01.xhtml`、`02-01.xhtml`）
 * 与版权页，真正正文在紧随其后的未入目录 Spine 文件（`001.xhtml`..`010.xhtml`）里」导致正文整段丢失、
 * 仅索引到版权页与 `<head><title>` 书名的问题：
 * 1. 按 OPF `<spine>` 完整遍历所有正文资源（跳过 `properties="nav"` 的导航页），不漏掉任何未直接入 TOC 的正文文件；
 * 2. 将每个 Spine 资源归属到其本身或前方最近的 TOC 条目标题下，既保留全书 100% 正文又保留准确章节标题；
 * 3. 仅抽取 `<body>` 可见文本（排除 `<head><title>` / `<script>` / `<style>`），避免 SVG 扉页的 `<title>` 污染词频与分块。
 */
internal object EpubSpineChapterExtractor {

    private data class ManifestItem(
        val id: String,
        val href: String,
        val mediaType: String,
        val properties: Set<String>,
    )

    /** 内容嗅探：判断无 `.epub` 扩展名的文件是否为 EPUB ZIP 容器（含 `META-INF/container.xml` 或 `mimetype`）。 */
    fun isEpubZip(file: File): Boolean {
        if (!file.isFile || file.length() < 30L) return false
        return try {
            ZipFile(file).use { zip ->
                zip.getEntry("META-INF/container.xml") != null ||
                    zip.getEntry("mimetype")?.let { entry ->
                        readEntryUtf8(zip, entry).trim().equals("application/epub+zip", ignoreCase = true)
                    } == true
            }
        } catch (_: Exception) {
            false
        }
    }

    /** 按 Spine 顺序抽取 `(章节标题, 章节正文)` 列表；仅返回非空正文章节。 */
    fun extractChapters(epubFile: File): List<Pair<String, String>> {
        return try {
            ZipFile(epubFile).use { zip ->
                val lookup = buildEntryLookup(zip)
                val opfPath = findOpfPath(zip, lookup) ?: return extractAllHtmlFallback(zip)
                val opfEntry = resolveEntry(lookup, opfPath) ?: return extractAllHtmlFallback(zip)
                val opfXml = readEntryUtf8(zip, opfEntry)
                val opfDir = parentDir(opfPath)

                val opfDoc = Jsoup.parse(opfXml, "", Parser.xmlParser())
                val manifest = parseManifest(opfDoc)
                val spineIdRefs = parseSpine(opfDoc)
                if (spineIdRefs.isEmpty()) return extractAllHtmlFallback(zip)

                val tocTitleByPath = parseTocTitlesByPath(zip, lookup, opfDoc, opfDir, manifest)

                val chapters = mutableListOf<Pair<String, String>>()
                var currentTitle = ""
                val currentBody = StringBuilder()

                fun flushChapter() {
                    val text = currentBody.toString().trim()
                    if (text.isNotEmpty()) {
                        chapters.add(currentTitle to text)
                    }
                    currentBody.setLength(0)
                }

                for (idref in spineIdRefs) {
                    val item = manifest[idref] ?: continue
                    // 跳过 EPUB3 导航文档（nav.xhtml），避免目录列表重复污染正文与关键词
                    if ("nav" in item.properties) continue
                    val resolvedPath = resolveRelativePath(opfDir, item.href)
                    val tocTitle = tocTitleByPath[resolvedPath] ?: tocTitleByPath[resolvedPath.lowercase()]
                    if (tocTitle != null) {
                        flushChapter()
                        currentTitle = tocTitle
                    }
                    val entry = resolveEntry(lookup, resolvedPath) ?: continue
                    val bodyText = extractBodyText(readEntryUtf8(zip, entry))
                    if (bodyText.isNotEmpty()) {
                        if (currentBody.isNotEmpty()) currentBody.append("\n\n")
                        currentBody.append(bodyText)
                    }
                }
                flushChapter()

                if (chapters.isNotEmpty()) chapters else extractAllHtmlFallback(zip)
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    /** 抽取全书纯文本（按 Spine 顺序拼接，排除 nav 与 `<head><title>`）。 */
    fun extractFullText(epubFile: File): String {
        val chapters = extractChapters(epubFile)
        if (chapters.isEmpty()) return ""
        return chapters.joinToString("\n\n") { it.second }
    }

    /** 仅提取 HTML `<body>` 正文文本，剔除 `<head><title>` / `<script>` / `<style>` 噪声。 */
    internal fun extractBodyText(html: String): String {
        val doc = Jsoup.parse(html)
        doc.select("script, style").remove()
        return doc.body().text().trim()
    }

    /** POSIX 路径规范化拼接：处理 `../`、`./`、反斜杠、fragment/query 与百分号解码。 */
    internal fun resolveRelativePath(baseDir: String, rawHref: String): String {
        val clean = percentDecode(rawHref.substringBefore('#').substringBefore('?').trim())
            .replace('\\', '/')
        val combined = when {
            clean.isEmpty() -> return ""
            clean.startsWith("/") -> clean.trimStart('/')
            baseDir.isEmpty() -> clean
            else -> "$baseDir/$clean"
        }
        val stack = ArrayDeque<String>()
        for (segment in combined.split('/')) {
            when (segment) {
                "", "." -> Unit
                ".." -> if (stack.isNotEmpty()) stack.removeLast()
                else -> stack.addLast(segment)
            }
        }
        return stack.joinToString("/")
    }

    private fun buildEntryLookup(zip: ZipFile): Pair<Map<String, ZipEntry>, Map<String, ZipEntry>> {
        val exact = HashMap<String, ZipEntry>()
        val lower = HashMap<String, ZipEntry>()
        val entries = zip.entries()
        while (entries.hasMoreElements()) {
            val e = entries.nextElement()
            if (e.isDirectory) continue
            val norm = e.name.replace('\\', '/').trimStart('/')
            exact[norm] = e
            lower.putIfAbsent(norm.lowercase(), e)
        }
        return exact to lower
    }

    private fun resolveEntry(
        lookup: Pair<Map<String, ZipEntry>, Map<String, ZipEntry>>,
        path: String,
    ): ZipEntry? {
        val norm = path.replace('\\', '/').trimStart('/')
        return lookup.first[norm] ?: lookup.second[norm.lowercase()]
    }

    private fun findOpfPath(
        zip: ZipFile,
        lookup: Pair<Map<String, ZipEntry>, Map<String, ZipEntry>>,
    ): String? {
        val containerEntry = resolveEntry(lookup, "META-INF/container.xml")
        if (containerEntry != null) {
            val xml = readEntryUtf8(zip, containerEntry)
            val m = Regex("""full-path\s*=\s*"([^"]+)"""").find(xml)
                ?: Regex("""full-path\s*=\s*'([^']+)'""").find(xml)
            val fullPath = m?.groupValues?.get(1)?.trim()
            if (!fullPath.isNullOrEmpty()) {
                return resolveRelativePath("", fullPath)
            }
        }
        return lookup.first.keys.firstOrNull { it.endsWith(".opf", ignoreCase = true) }
    }

    private fun parseManifest(opfDoc: org.jsoup.nodes.Document): Map<String, ManifestItem> {
        val map = LinkedHashMap<String, ManifestItem>()
        for (el in opfDoc.select("manifest > item, item")) {
            val id = el.attr("id").trim()
            val href = el.attr("href").trim()
            if (id.isEmpty() || href.isEmpty()) continue
            val mediaType = el.attr("media-type").trim().lowercase()
            val props = el.attr("properties")
                .split(Regex("""\s+"""))
                .map { it.trim().lowercase() }
                .filter { it.isNotEmpty() }
                .toSet()
            map.putIfAbsent(id, ManifestItem(id, href, mediaType, props))
        }
        return map
    }

    private fun parseSpine(opfDoc: org.jsoup.nodes.Document): List<String> {
        val spine = opfDoc.selectFirst("spine") ?: return emptyList()
        return spine.select("itemref")
            .map { it.attr("idref").trim() }
            .filter { it.isNotEmpty() }
    }

    private fun parseTocTitlesByPath(
        zip: ZipFile,
        lookup: Pair<Map<String, ZipEntry>, Map<String, ZipEntry>>,
        opfDoc: org.jsoup.nodes.Document,
        opfDir: String,
        manifest: Map<String, ManifestItem>,
    ): Map<String, String> {
        // 1. 优先 EPUB3 nav.xhtml（properties 包含 nav）
        val navItem = manifest.values.firstOrNull { "nav" in it.properties }
        if (navItem != null) {
            val navPath = resolveRelativePath(opfDir, navItem.href)
            val navEntry = resolveEntry(lookup, navPath)
            if (navEntry != null) {
                val navMap = parseNavXhtml(readEntryUtf8(zip, navEntry), parentDir(navPath))
                if (navMap.isNotEmpty()) return navMap
            }
        }
        // 2. 回退 EPUB2 NCX（spine toc 属性或 manifest media-type）
        val ncxId = opfDoc.selectFirst("spine")?.attr("toc")?.trim().orEmpty()
        val ncxItem = manifest[ncxId]
            ?: manifest.values.firstOrNull { it.mediaType == "application/x-dtbncx+xml" }
        if (ncxItem != null) {
            val ncxPath = resolveRelativePath(opfDir, ncxItem.href)
            val ncxEntry = resolveEntry(lookup, ncxPath)
            if (ncxEntry != null) {
                val ncxMap = parseNcx(readEntryUtf8(zip, ncxEntry), parentDir(ncxPath))
                if (ncxMap.isNotEmpty()) return ncxMap
            }
        }
        return emptyMap()
    }

    private fun parseNavXhtml(html: String, navDir: String): Map<String, String> {
        val doc = Jsoup.parse(html)
        val nav = doc.selectFirst("nav[epub\\:type=toc]")
            ?: doc.selectFirst("nav[role=doc-toc]")
            ?: doc.selectFirst("nav")
            ?: return emptyMap()
        val map = LinkedHashMap<String, String>()
        for (a in nav.select("a[href]")) {
            val title = a.text().trim()
            val href = a.attr("href").trim()
            if (title.isEmpty() || href.isEmpty()) continue
            val resolved = resolveRelativePath(navDir, href)
            if (resolved.isNotEmpty()) {
                map.putIfAbsent(resolved, title)
                map.putIfAbsent(resolved.lowercase(), title)
            }
        }
        return map
    }

    private fun parseNcx(xml: String, ncxDir: String): Map<String, String> {
        val doc = Jsoup.parse(xml, "", Parser.xmlParser())
        val map = LinkedHashMap<String, String>()
        for (np in doc.select("navPoint")) {
            val title = np.selectFirst("> navLabel > text")?.text()?.trim()
                ?: np.selectFirst("navLabel > text")?.text()?.trim()
                ?: ""
            val src = np.selectFirst("> content")?.attr("src")?.trim()
                ?: np.selectFirst("content")?.attr("src")?.trim()
                ?: ""
            if (title.isEmpty() || src.isEmpty()) continue
            val resolved = resolveRelativePath(ncxDir, src)
            if (resolved.isNotEmpty()) {
                map.putIfAbsent(resolved, title)
                map.putIfAbsent(resolved.lowercase(), title)
            }
        }
        return map
    }

    private fun extractAllHtmlFallback(zip: ZipFile): List<Pair<String, String>> {
        val htmlEntries = mutableListOf<ZipEntry>()
        val entries = zip.entries()
        while (entries.hasMoreElements()) {
            val e = entries.nextElement()
            if (e.isDirectory) continue
            val lower = e.name.lowercase()
            if (lower.endsWith(".xhtml") || lower.endsWith(".html") || lower.endsWith(".htm")) {
                htmlEntries.add(e)
            }
        }
        val sb = StringBuilder()
        for (e in htmlEntries.sortedBy { it.name }) {
            val text = extractBodyText(readEntryUtf8(zip, e))
            if (text.isNotEmpty()) {
                if (sb.isNotEmpty()) sb.append("\n\n")
                sb.append(text)
            }
        }
        val full = sb.toString().trim()
        return if (full.isNotEmpty()) listOf("" to full) else emptyList()
    }

    private fun readEntryUtf8(zip: ZipFile, entry: ZipEntry): String =
        zip.getInputStream(entry).use { String(it.readBytes(), Charsets.UTF_8) }

    private fun parentDir(path: String): String {
        val norm = path.replace('\\', '/').trimStart('/')
        val idx = norm.lastIndexOf('/')
        return if (idx >= 0) norm.substring(0, idx) else ""
    }

    private fun percentDecode(s: String): String {
        if ('%' !in s) return s
        val bytes = ByteArray(s.length)
        var outIdx = 0
        var i = 0
        while (i < s.length) {
            if (s[i] == '%' && i + 2 < s.length) {
                val v = s.substring(i + 1, i + 3).toIntOrNull(16)
                if (v != null) {
                    bytes[outIdx++] = v.toByte()
                    i += 3
                    continue
                }
            }
            val utf8 = s[i].toString().toByteArray(Charsets.UTF_8)
            val nextLen = outIdx + utf8.size
            if (nextLen <= bytes.size) {
                System.arraycopy(utf8, 0, bytes, outIdx, utf8.size)
                outIdx = nextLen
            } else {
                return runCatching { java.net.URLDecoder.decode(s.replace("+", "%2B"), "UTF-8") }
                    .getOrDefault(s)
            }
            i++
        }
        return String(bytes, 0, outIdx, Charsets.UTF_8)
    }
}
