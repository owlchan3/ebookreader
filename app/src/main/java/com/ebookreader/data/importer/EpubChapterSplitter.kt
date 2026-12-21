package com.ebookreader.data.importer

import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import org.jsoup.nodes.Node
import org.jsoup.nodes.TextNode
import org.jsoup.parser.Parser
import java.io.File
import java.io.FileOutputStream
import java.net.URLDecoder
import java.nio.charset.Charset
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream
import kotlin.math.abs

/** 手动拆分章节结果。 */
data class SplitChapterResult(
    /** 新章节在 EPUB 包内的相对路径（与 Readium Locator href 一致，无前导斜杠）。 */
    val newChapterHref: String,
    /** 新章节标题。 */
    val newTitle: String,
)

/**
 * 在 EPUB 指定章节中，按用户选中的文字位置「结束本章并将剩余内容新建为新章节」。
 *
 * 适用于所有流式 EPUB（含原生 EPUB、TXT/DOCX/DOC/MOBI 转换生成的 EPUB）：
 * 1. 按 DOM 路径把原章节 XHTML 安全切分为前后两份合法 XML 文档（保留样式、图片引用与 pre-wrap 换行）；
 * 2. 更新 OPF 的 manifest 与 spine，将新章节插在原章节正后方；
 * 3. 同步更新 EPUB3 nav.xhtml 和/或 EPUB2 toc.ncx 目录；
 * 4. 原子写回 ZIP（保留 mimetype 无压缩 STORED），失败时自动回滚不损坏原书。
 */
object EpubChapterSplitter {

    private data class TextSegment(
        val path: List<Int>,
        val docStart: Int,
        val rawText: String,
    )

    private data class NormalizedIndex(
        val text: String,
        val normToRaw: IntArray,
    )

    private data class SplitLocation(
        val segment: TextSegment,
        val offsetInSegment: Int,
    )

    fun splitChapterAtSelection(
        epubFile: File,
        chapterHref: String,
        selectedText: String,
        newTitle: String,
        progression: Double? = null,
        fallbackSelectedTexts: List<String> = emptyList(),
        uniqueSuffix: String = System.currentTimeMillis().toString(),
    ): SplitChapterResult {
        val cleanTitle = newTitle.trim().replace(Regex("""\s+"""), " ")
        if (cleanTitle.isEmpty()) throw IllegalArgumentException("章节标题不能为空")
        if (!epubFile.exists()) throw IllegalArgumentException("书籍文件不存在")

        val candidates = buildList {
            val primary = selectedText.trim()
            if (primary.isNotEmpty()) add(primary)
            for (fb in fallbackSelectedTexts) {
                val t = fb.trim()
                if (t.isNotEmpty() && t !in this) add(t)
            }
        }
        if (candidates.isEmpty()) throw IllegalArgumentException("未选中有效文字")

        val replacements = linkedMapOf<String, ByteArray>()
        val additions = linkedMapOf<String, ByteArray>()
        val newChapterZipPath: String

        ZipFile(epubFile).use { zip ->
            val allEntryNames = zip.entries().asSequence().map { it.name }.toSet()

            // 1. 定位 OPF
            val opfPath = findOpfPath(zip, allEntryNames)
                ?: throw IllegalStateException("无法定位 EPUB 的 OPF 清单文件")
            val opfDir = parentDir(opfPath)
            val opfRaw = readEntryText(zip, opfPath)
            val opfDoc = parseXml(opfRaw)

            // 2. 定位当前章节 ZIP 条目
            val targetZipPath = resolveChapterEntry(chapterHref, opfDir, allEntryNames)
                ?: throw IllegalArgumentException("无法定位当前章节文件：$chapterHref")
            val chapterRaw = readEntryText(zip, targetZipPath)

            // 3. 切分章节 XHTML DOM
            val (beforeHtml, afterHtml) = splitChapterHtml(
                rawHtml = chapterRaw,
                selectedCandidates = candidates,
                newTitle = cleanTitle,
                progression = progression,
            )

            // 4. 计算新章节路径（放在原章节同目录，保证相对 CSS 与图片路径完全有效）
            val chapterDir = parentDir(targetZipPath)
            val origBaseName = targetZipPath.substringAfterLast('/').substringBeforeLast('.')
            val origExt = targetZipPath.substringAfterLast('.', "xhtml").ifBlank { "xhtml" }
            val safeBase = origBaseName.replace(Regex("""[^A-Za-z0-9_\-]"""), "_").ifBlank { "ch" }
            var newName = "${safeBase}_s${uniqueSuffix}.$origExt"
            var candidatePath = if (chapterDir.isEmpty()) newName else "$chapterDir/$newName"
            var seq = 1
            while (candidatePath in allEntryNames) {
                newName = "${safeBase}_s${uniqueSuffix}_${seq++}.$origExt"
                candidatePath = if (chapterDir.isEmpty()) newName else "$chapterDir/$newName"
            }
            newChapterZipPath = candidatePath

            replacements[targetZipPath] = beforeHtml.toByteArray(Charsets.UTF_8)
            additions[newChapterZipPath] = afterHtml.toByteArray(Charsets.UTF_8)

            // 5. 更新 OPF (manifest + spine)
            val existingIds = opfDoc.select("manifest > item").map { it.attr("id") }.toMutableSet()
            var newItemId = "split_$uniqueSuffix"
            var idSeq = 1
            while (newItemId in existingIds) {
                newItemId = "split_${uniqueSuffix}_${idSeq++}"
            }

            val origItem = findManifestItemByZipPath(opfDoc, opfDir, targetZipPath)
                ?: throw IllegalStateException("OPF 清单中未找到当前章节项")
            val origItemId = origItem.attr("id")
            val newHrefRelToOpf = relativePath(opfDir, newChapterZipPath)

            val newItem = Element(org.jsoup.parser.Tag.valueOf("item"), "").apply {
                attr("id", newItemId)
                attr("href", newHrefRelToOpf)
                attr("media-type", "application/xhtml+xml")
            }
            origItem.after(newItem)

            val spine = opfDoc.selectFirst("spine")
                ?: throw IllegalStateException("OPF 中缺少 spine 节点")
            val origItemRef = spine.selectFirst("itemref[idref=$origItemId]")
            val newItemRef = Element(org.jsoup.parser.Tag.valueOf("itemref"), "").apply {
                attr("idref", newItemId)
            }
            if (origItemRef != null) {
                origItemRef.after(newItemRef)
            } else {
                spine.appendChild(newItemRef)
            }
            replacements[opfPath] = serializeXml(opfDoc, hasXmlDecl = hasXmlDeclaration(opfRaw))
                .toByteArray(Charsets.UTF_8)

            // 6. 更新 EPUB3 nav.xhtml 目录（若存在）
            val navItem = opfDoc.select("manifest > item").firstOrNull { item ->
                item.attr("properties").split(Regex("""\s+""")).contains("nav")
            }
            if (navItem != null) {
                val navZipPath = resolvePath(opfDir, percentDecode(navItem.attr("href")))
                if (navZipPath in allEntryNames) {
                    val navRaw = readEntryText(zip, navZipPath)
                    val updatedNav = insertIntoEpub3Nav(
                        navRaw = navRaw,
                        navDir = parentDir(navZipPath),
                        origChapterZipPath = targetZipPath,
                        newChapterZipPath = newChapterZipPath,
                        newTitle = cleanTitle,
                    )
                    if (updatedNav != null) {
                        replacements[navZipPath] = updatedNav.toByteArray(Charsets.UTF_8)
                    }
                }
            }

            // 7. 更新 EPUB2 toc.ncx 目录（若存在）
            val ncxId = spine.attr("toc")
            val ncxItem = (if (ncxId.isNotBlank()) opfDoc.selectFirst("manifest > item[id=$ncxId]") else null)
                ?: opfDoc.selectFirst("manifest > item[media-type=application/x-dtbncx+xml]")
            if (ncxItem != null) {
                val ncxZipPath = resolvePath(opfDir, percentDecode(ncxItem.attr("href")))
                if (ncxZipPath in allEntryNames) {
                    val ncxRaw = readEntryText(zip, ncxZipPath)
                    val updatedNcx = insertIntoEpub2Ncx(
                        ncxRaw = ncxRaw,
                        ncxDir = parentDir(ncxZipPath),
                        origChapterZipPath = targetZipPath,
                        newChapterZipPath = newChapterZipPath,
                        newItemId = newItemId,
                        newTitle = cleanTitle,
                    )
                    if (updatedNcx != null) {
                        replacements[ncxZipPath] = updatedNcx.toByteArray(Charsets.UTF_8)
                    }
                }
            }
        }

        // 8. 原子写回 ZIP
        rewriteEpubAtomically(epubFile, replacements, additions)

        return SplitChapterResult(
            newChapterHref = newChapterZipPath,
            newTitle = cleanTitle,
        )
    }

    // ── 核心 DOM 切分算法 ──────────────────────────────────────────────

    internal fun splitChapterHtml(
        rawHtml: String,
        selectedCandidates: List<String>,
        newTitle: String,
        progression: Double?,
    ): Pair<String, String> {
        val hasDecl = hasXmlDeclaration(rawHtml)
        var doc = parseXml(rawHtml)
        if (doc.selectFirst("body") == null) {
            doc = Jsoup.parse(rawHtml)
        }
        val body = doc.selectFirst("body")
            ?: throw IllegalStateException("章节 HTML 中缺少 body 节点")

        val segments = mutableListOf<TextSegment>()
        val fullTextBuilder = StringBuilder()
        collectTextSegments(body, emptyList(), segments, fullTextBuilder)
        val fullText = fullTextBuilder.toString()
        if (fullText.isBlank()) throw IllegalArgumentException("当前章节无可用正文")

        var splitLoc: SplitLocation? = null
        for (candidate in selectedCandidates) {
            splitLoc = findSplitLocation(fullText, segments, candidate, progression)
            if (splitLoc != null) break
        }
        val loc = splitLoc ?: throw IllegalArgumentException("未在当前章节正文中定位到选中文字")

        if (loc.segment.docStart + loc.offsetInSegment == 0) {
            throw IllegalArgumentException("选中文字已在本章开头，无需拆分")
        }

        val docBefore = doc.clone()
        val docAfter = doc.clone()
        val bodyBefore = docBefore.selectFirst("body")!!
        val bodyAfter = docAfter.selectFirst("body")!!

        trimAfter(bodyBefore, loc.segment.path, loc.offsetInSegment)
        trimBefore(bodyAfter, loc.segment.path, loc.offsetInSegment)

        val beforeHasContent = bodyBefore.text().isNotBlank() || bodyBefore.selectFirst("img,svg,image") != null
        val afterHasContent = bodyAfter.text().isNotBlank() || bodyAfter.selectFirst("img,svg,image") != null
        if (!beforeHasContent) {
            throw IllegalArgumentException("拆分点之前没有正文内容，无法结束当前章节")
        }
        if (!afterHasContent) {
            throw IllegalArgumentException("拆分点之后没有剩余内容，无法新建章节")
        }

        val headAfter = docAfter.selectFirst("head")
        val titleEl = headAfter?.selectFirst("title")
        if (titleEl != null) {
            titleEl.text(newTitle)
        } else if (headAfter != null) {
            headAfter.appendElement("title").text(newTitle)
        }

        return serializeXml(docBefore, hasXmlDecl = hasDecl) to
            serializeXml(docAfter, hasXmlDecl = hasDecl)
    }

    private fun collectTextSegments(
        node: Node,
        path: List<Int>,
        out: MutableList<TextSegment>,
        fullText: StringBuilder,
    ) {
        for (i in 0 until node.childNodeSize()) {
            val child = node.childNode(i)
            val childPath = path + i
            when (child) {
                is TextNode -> {
                    val raw = child.wholeText
                    if (raw.isNotEmpty()) {
                        out.add(TextSegment(childPath, fullText.length, raw))
                        fullText.append(raw)
                    }
                }
                is Element -> {
                    val tag = child.tagName().lowercase()
                    if (tag != "script" && tag != "style") {
                        collectTextSegments(child, childPath, out, fullText)
                    }
                }
            }
        }
    }

    private fun findSplitLocation(
        fullText: String,
        segments: List<TextSegment>,
        selectedText: String,
        progression: Double?,
    ): SplitLocation? {
        // 策略 A：原文精确匹配
        val exactMatches = findAllOccurrences(fullText, selectedText)
        val rawMatchPos = if (exactMatches.isNotEmpty()) {
            pickClosestMatch(exactMatches, fullText.length, progression)
        } else {
            // 策略 B：空白折叠规范化匹配（兼容跨行/NBSP/多空格选区）
            val normDoc = buildNormalizedIndex(fullText)
            val normSel = normalizeWhitespace(selectedText)
            if (normSel.isEmpty()) return null
            val normMatches = findAllOccurrences(normDoc.text, normSel)
            if (normMatches.isEmpty()) return null
            val rawCandidates = normMatches.map { normDoc.normToRaw[it] }
            pickClosestMatch(rawCandidates, fullText.length, progression)
        }

        // 将全文偏移映射到具体 TextSegment 与段内偏移
        for (seg in segments) {
            val segEnd = seg.docStart + seg.rawText.length
            if (rawMatchPos in seg.docStart until segEnd) {
                return SplitLocation(seg, rawMatchPos - seg.docStart)
            }
        }
        return null
    }

    private fun findAllOccurrences(haystack: String, needle: String): List<Int> {
        if (needle.isEmpty()) return emptyList()
        val result = mutableListOf<Int>()
        var idx = haystack.indexOf(needle, 0)
        while (idx >= 0) {
            result.add(idx)
            idx = haystack.indexOf(needle, idx + 1)
        }
        return result
    }

    private fun pickClosestMatch(matches: List<Int>, totalLen: Int, progression: Double?): Int {
        if (matches.size == 1 || progression == null || totalLen <= 0) return matches.first()
        val target = progression.coerceIn(0.0, 1.0)
        return matches.minByOrNull { pos -> abs(pos.toDouble() / totalLen - target) } ?: matches.first()
    }

    private fun normalizeWhitespace(s: String): String {
        val sb = StringBuilder(s.length)
        var lastWasSpace = false
        for (c in s) {
            if (c.isWhitespace() || c == '\u00A0') {
                if (!lastWasSpace && sb.isNotEmpty()) {
                    sb.append(' ')
                    lastWasSpace = true
                }
            } else {
                sb.append(c)
                lastWasSpace = false
            }
        }
        return sb.toString().trimEnd()
    }

    private fun buildNormalizedIndex(raw: String): NormalizedIndex {
        val sb = StringBuilder(raw.length)
        val map = IntArray(raw.length)
        var outLen = 0
        var lastWasSpace = false
        for (i in raw.indices) {
            val c = raw[i]
            if (c.isWhitespace() || c == '\u00A0') {
                if (!lastWasSpace && outLen > 0) {
                    sb.append(' ')
                    map[outLen++] = i
                    lastWasSpace = true
                }
            } else {
                sb.append(c)
                map[outLen++] = i
                lastWasSpace = false
            }
        }
        while (outLen > 0 && sb[outLen - 1] == ' ') {
            outLen--
            sb.setLength(outLen)
        }
        return NormalizedIndex(sb.toString(), map.copyOf(outLen))
    }

    /** 保留 (path, offset) 之前的内容，删除其后所有兄弟节点。 */
    private fun trimAfter(root: Element, path: List<Int>, splitOffset: Int) {
        var curr: Node = root
        for (depth in path.indices) {
            val childIdx = path[depth]
            for (i in curr.childNodeSize() - 1 downTo childIdx + 1) {
                curr.childNode(i).remove()
            }
            val next = curr.childNode(childIdx)
            if (depth == path.lastIndex) {
                val tn = next as TextNode
                val kept = tn.wholeText.substring(0, splitOffset)
                if (kept.isEmpty()) tn.remove() else tn.text(kept)
            } else {
                curr = next
            }
        }
        pruneEmptyTrailingWrappers(root)
    }

    /** 保留 (path, offset) 及之后的内容，删除其前所有兄弟节点。 */
    private fun trimBefore(root: Element, path: List<Int>, splitOffset: Int) {
        var curr: Node = root
        for (depth in path.indices) {
            val childIdx = path[depth]
            for (i in childIdx - 1 downTo 0) {
                curr.childNode(i).remove()
            }
            val next = curr.childNode(0)
            if (depth == path.lastIndex) {
                val tn = next as TextNode
                val kept = tn.wholeText.substring(splitOffset)
                if (kept.isEmpty()) tn.remove() else tn.text(kept)
            } else {
                curr = next
            }
        }
        pruneEmptyLeadingWrappers(root)
    }

    private fun pruneEmptyTrailingWrappers(root: Element) {
        while (root.childNodeSize() > 0) {
            val last = root.childNode(root.childNodeSize() - 1)
            if (last is Element && last.text().isEmpty() && last.selectFirst("img,svg,image,hr,br") == null) {
                last.remove()
            } else break
        }
    }

    private fun pruneEmptyLeadingWrappers(root: Element) {
        while (root.childNodeSize() > 0) {
            val first = root.childNode(0)
            if (first is Element && first.text().isEmpty() && first.selectFirst("img,svg,image,hr,br") == null) {
                first.remove()
            } else break
        }
    }

    // ── TOC 更新（EPUB3 nav & EPUB2 ncx）───────────────────────────────

    private fun insertIntoEpub3Nav(
        navRaw: String,
        navDir: String,
        origChapterZipPath: String,
        newChapterZipPath: String,
        newTitle: String,
    ): String? {
        val navDoc = parseXml(navRaw)
        val tocNav = navDoc.select("nav").firstOrNull { nav ->
            nav.attr("epub:type").split(Regex("""\s+""")).contains("toc")
        } ?: navDoc.selectFirst("nav") ?: return null

        val newHrefRel = relativePath(navDir, newChapterZipPath)
        val newLi = Element(org.jsoup.parser.Tag.valueOf("li"), "").apply {
            appendElement("a").attr("href", newHrefRel).text(newTitle)
        }

        // 查找指向原章节的最后一个 <li>，把新章节插在其正后方
        val matchingAnchor = tocNav.select("a[href]").lastOrNull { a ->
            val cleanHref = percentDecode(a.attr("href").substringBefore('#').substringBefore('?'))
            resolvePath(navDir, cleanHref) == origChapterZipPath
        }
        val parentLi = matchingAnchor?.parents()?.firstOrNull { it.tagName().equals("li", ignoreCase = true) }
        if (parentLi != null) {
            parentLi.after(newLi)
        } else {
            val ol = tocNav.selectFirst("ol") ?: tocNav.appendElement("ol")
            ol.appendChild(newLi)
        }
        return serializeXml(navDoc, hasXmlDecl = hasXmlDeclaration(navRaw))
    }

    private fun insertIntoEpub2Ncx(
        ncxRaw: String,
        ncxDir: String,
        origChapterZipPath: String,
        newChapterZipPath: String,
        newItemId: String,
        newTitle: String,
    ): String? {
        val ncxDoc = parseXml(ncxRaw)
        val navMap = ncxDoc.selectFirst("navMap") ?: return null

        val newHrefRel = relativePath(ncxDir, newChapterZipPath)
        val newNavPoint = Element(org.jsoup.parser.Tag.valueOf("navPoint"), "").apply {
            attr("id", "nav_$newItemId")
            attr("playOrder", "0")
            appendElement("navLabel").appendElement("text").text(newTitle)
            appendElement("content").attr("src", newHrefRel)
        }

        val matchingNavPoint = navMap.select("navPoint").lastOrNull { np ->
            val src = np.selectFirst("> content")?.attr("src")
                ?: np.selectFirst("content")?.attr("src")
                ?: ""
            val cleanSrc = percentDecode(src.substringBefore('#').substringBefore('?'))
            resolvePath(ncxDir, cleanSrc) == origChapterZipPath
        }
        if (matchingNavPoint != null) {
            matchingNavPoint.after(newNavPoint)
        } else {
            navMap.appendChild(newNavPoint)
        }

        // 顺次重排 playOrder
        navMap.select("navPoint").forEachIndexed { idx, np ->
            np.attr("playOrder", (idx + 1).toString())
        }
        return serializeXml(ncxDoc, hasXmlDecl = hasXmlDeclaration(ncxRaw))
    }

    // ── ZIP 与路径工具 ─────────────────────────────────────────────────

    private fun rewriteEpubAtomically(
        epubFile: File,
        replacements: Map<String, ByteArray>,
        additions: Map<String, ByteArray>,
    ) {
        val tmpFile = File(epubFile.parentFile, "${epubFile.name}.split.tmp")
        val bakFile = File(epubFile.parentFile, "${epubFile.name}.split.bak")
        try {
            ZipFile(epubFile).use { srcZip ->
                ZipOutputStream(FileOutputStream(tmpFile)).use { zos ->
                    val written = HashSet<String>()
                    val entries = srcZip.entries()
                    while (entries.hasMoreElements()) {
                        val entry = entries.nextElement()
                        val name = entry.name
                        written.add(name)
                        val bytes = replacements[name] ?: srcZip.getInputStream(entry).use { it.readBytes() }
                        if (entry.method == ZipEntry.STORED && !entry.isDirectory) {
                            writeStoredEntry(zos, name, bytes)
                        } else if (entry.isDirectory) {
                            zos.putNextEntry(ZipEntry(name))
                            zos.closeEntry()
                        } else {
                            zos.putNextEntry(ZipEntry(name))
                            zos.write(bytes)
                            zos.closeEntry()
                        }
                    }
                    for ((name, bytes) in additions) {
                        if (name !in written) {
                            zos.putNextEntry(ZipEntry(name))
                            zos.write(bytes)
                            zos.closeEntry()
                        }
                    }
                }
            }
            if (bakFile.exists()) bakFile.delete()
            if (!epubFile.renameTo(bakFile)) {
                throw IllegalStateException("无法备份原 EPUB 文件")
            }
            if (!tmpFile.renameTo(epubFile)) {
                bakFile.renameTo(epubFile)
                throw IllegalStateException("无法替换更新后的 EPUB 文件")
            }
            bakFile.delete()
        } catch (e: Exception) {
            tmpFile.delete()
            if (!epubFile.exists() && bakFile.exists()) {
                bakFile.renameTo(epubFile)
            }
            throw e
        }
    }

    private fun writeStoredEntry(zos: ZipOutputStream, name: String, bytes: ByteArray) {
        val crc = CRC32().apply { update(bytes) }.value
        val entry = ZipEntry(name).apply {
            method = ZipEntry.STORED
            size = bytes.size.toLong()
            compressedSize = bytes.size.toLong()
            this.crc = crc
        }
        zos.putNextEntry(entry)
        zos.write(bytes)
        zos.closeEntry()
    }

    private fun findOpfPath(zip: ZipFile, allEntries: Set<String>): String? {
        if ("META-INF/container.xml" in allEntries) {
            val xml = readEntryText(zip, "META-INF/container.xml")
            val m = Regex("""full-path\s*=\s*["']([^"']+)["']""").find(xml)
            val path = m?.groupValues?.get(1)?.trimStart('/')
            if (path != null && path in allEntries) return path
        }
        return allEntries.firstOrNull { it.endsWith(".opf", ignoreCase = true) }
    }

    private fun resolveChapterEntry(
        chapterHref: String,
        opfDir: String,
        allEntries: Set<String>,
    ): String? {
        val clean = percentDecode(chapterHref.substringBefore('#').substringBefore('?')).trimStart('/')
        if (clean in allEntries) return clean
        val joined = resolvePath(opfDir, clean)
        if (joined in allEntries) return joined
        return allEntries.firstOrNull { it.equals(clean, ignoreCase = true) || it.equals(joined, ignoreCase = true) }
    }

    private fun findManifestItemByZipPath(opfDoc: Document, opfDir: String, targetZipPath: String): Element? {
        return opfDoc.select("manifest > item").firstOrNull { item ->
            val href = percentDecode(item.attr("href").substringBefore('#'))
            resolvePath(opfDir, href) == targetZipPath
        }
    }

    private fun readEntryText(zip: ZipFile, path: String): String {
        val entry = zip.getEntry(path) ?: throw IllegalArgumentException("ZIP 条目缺失：$path")
        val bytes = zip.getInputStream(entry).use { it.readBytes() }
        val headAscii = String(bytes, 0, minOf(bytes.size, 512), Charsets.ISO_8859_1)
        val encMatch = Regex("""encoding\s*=\s*["']([^"']+)["']""", RegexOption.IGNORE_CASE).find(headAscii)
            ?: Regex("""charset\s*=\s*["']?([A-Za-z0-9_\-]+)""", RegexOption.IGNORE_CASE).find(headAscii)
        val charset = encMatch?.groupValues?.get(1)?.let {
            runCatching { Charset.forName(it) }.getOrNull()
        } ?: Charsets.UTF_8
        return String(bytes, charset)
    }

    private fun parseXml(raw: String): Document =
        Jsoup.parse(raw, "", Parser.xmlParser()).apply {
            outputSettings()
                .syntax(Document.OutputSettings.Syntax.xml)
                .prettyPrint(false)
                .charset(Charsets.UTF_8)
        }

    private fun hasXmlDeclaration(raw: String): Boolean =
        raw.trimStart('\uFEFF', ' ', '\t', '\r', '\n').startsWith("<?xml")

    private fun serializeXml(doc: Document, hasXmlDecl: Boolean): String {
        doc.outputSettings()
            .syntax(Document.OutputSettings.Syntax.xml)
            .prettyPrint(false)
            .charset(Charsets.UTF_8)
        val out = doc.outerHtml()
        return if (hasXmlDecl && !out.trimStart().startsWith("<?xml")) {
            "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n$out"
        } else {
            out
        }
    }

    private fun parentDir(path: String): String {
        val idx = path.lastIndexOf('/')
        return if (idx < 0) "" else path.substring(0, idx)
    }

    private fun resolvePath(baseDir: String, href: String): String {
        val clean = href.trimStart('/')
        val combined = if (baseDir.isEmpty()) clean else "$baseDir/$clean"
        val parts = ArrayDeque<String>()
        for (p in combined.split('/')) {
            when (p) {
                "", "." -> Unit
                ".." -> if (parts.isNotEmpty()) parts.removeLast()
                else -> parts.addLast(p)
            }
        }
        return parts.joinToString("/")
    }

    private fun relativePath(fromDir: String, toFile: String): String {
        val fromParts = if (fromDir.isEmpty()) emptyList() else fromDir.split('/').filter { it.isNotEmpty() }
        val toParts = toFile.split('/').filter { it.isNotEmpty() }
        var common = 0
        while (common < fromParts.size && common < toParts.size - 1 && fromParts[common] == toParts[common]) {
            common++
        }
        val ups = List(fromParts.size - common) { ".." }
        val downs = toParts.subList(common, toParts.size)
        return (ups + downs).joinToString("/")
    }

    private fun percentDecode(s: String): String =
        runCatching { URLDecoder.decode(s.replace("+", "%2B"), "UTF-8") }.getOrDefault(s)
}
