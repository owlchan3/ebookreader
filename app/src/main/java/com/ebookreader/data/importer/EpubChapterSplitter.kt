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
import java.net.URLEncoder
import java.nio.charset.Charset
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream
import kotlin.math.abs

/** 手动拆分或重命名章节结果。 */
data class SplitChapterResult(
    /** 新章节（或重命名后的当前章节）在 EPUB 包内的解码后相对路径（调用 Readium 时请使用 Url.fromDecodedPath）。 */
    val newChapterHref: String,
    /** 章节标题。 */
    val newTitle: String,
    /** 为 true 表示选中位置位于本章开头，直接更新了当前章节标题而未拆出空章。 */
    val renamedOnly: Boolean = false,
)

/** 手动合并章节结果。 */
data class MergeChapterResult(
    /** 合并目标（上一章）在 EPUB 包内的解码后相对路径。 */
    val mergedIntoHref: String,
    /** 被合并移除的原章节标题。 */
    val removedTitle: String,
)

/** 只读阶段准备好的待写入拆分/重命名数据；校验通过后再关闭 Publication 并原子落盘。 */
class PreparedChapterSplit internal constructor(
    internal val epubFile: File,
    internal val replacements: Map<String, ByteArray>,
    internal val additions: Map<String, ByteArray>,
    val result: SplitChapterResult,
)

/** 只读阶段准备好的待写入合并数据；校验通过后再关闭 Publication 并原子落盘。 */
class PreparedChapterMerge internal constructor(
    internal val epubFile: File,
    internal val replacements: Map<String, ByteArray>,
    internal val removals: Set<String>,
    val result: MergeChapterResult,
)

/**
 * 在 EPUB 指定章节中，按用户选中的文字位置「结束本章并将剩余内容新建为新章节」。
 *
 * 适用于所有流式 EPUB（含原生 EPUB、TXT/DOCX/DOC/MOBI 转换生成的 EPUB）：
 * 1. 两阶段提交：`prepareSplit()` 只读解析与校验（失败不关闭阅读器、不丢当前位置），
 *    `commitSplit()` 原子写回 ZIP（保留 mimetype 无压缩 STORED，失败自动回滚）；
 * 2. 支持精确匹配 → 空白折叠匹配 → 紧凑无空白匹配（兼容跨段落 `<p>` / `<br/>` 选区）；
 * 3. 更新 OPF（manifest + spine）、EPUB3 `nav.xhtml` 与 EPUB2 `toc.ncx`（自动按路径段 percent-encode）。
 */
object EpubChapterSplitter {

    private data class TextSegment(
        val path: List<Int>,
        val docStart: Int,
        val rawText: String,
    )

    private data class IndexedText(
        val text: String,
        val indexToRaw: IntArray,
    )

    private data class SplitLocation(
        val segment: TextSegment,
        val offsetInSegment: Int,
    )

    /** 便捷一步调用（主要用于单测或离线批处理）。 */
    fun splitChapterAtSelection(
        epubFile: File,
        chapterHref: String,
        selectedText: String,
        newTitle: String,
        progression: Double? = null,
        fallbackSelectedTexts: List<String> = emptyList(),
        uniqueSuffix: String = System.currentTimeMillis().toString(),
    ): SplitChapterResult {
        val prepared = prepareSplit(
            epubFile = epubFile,
            chapterHref = chapterHref,
            selectedText = selectedText,
            newTitle = newTitle,
            progression = progression,
            fallbackSelectedTexts = fallbackSelectedTexts,
            uniqueSuffix = uniqueSuffix,
        )
        return commitSplit(prepared)
    }

    /** 阶段 1（只读）：校验选区并生成所有待更新的 ZIP 条目字节，不修改磁盘文件。 */
    fun prepareSplit(
        epubFile: File,
        chapterHref: String,
        selectedText: String,
        newTitle: String,
        progression: Double? = null,
        fallbackSelectedTexts: List<String> = emptyList(),
        uniqueSuffix: String = System.currentTimeMillis().toString(),
    ): PreparedChapterSplit {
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
        var renamedOnly = false

        ZipFile(epubFile).use { zip ->
            val allEntryNames = zip.entries().asSequence().map { it.name }.toSet()

            // 1. 定位 OPF
            val opfPath = findOpfPath(zip, allEntryNames)
                ?: throw IllegalStateException("无法定位 EPUB 的 OPF 清单文件")
            val opfDir = parentDir(opfPath)
            val opfRaw = readEntryText(zip, opfPath)
            val opfDoc = parseXml(opfRaw)
            val manifestItems = opfDoc.select("manifest > item")
            val spine = opfDoc.selectFirst("spine")
                ?: throw IllegalStateException("OPF 中缺少 spine 节点")

            // 2. 定位当前章节 ZIP 条目
            val targetZipPath = resolveChapterEntry(chapterHref, opfDir, allEntryNames)
                ?: throw IllegalArgumentException("无法定位当前章节文件：$chapterHref")
            val chapterRaw = readEntryText(zip, targetZipPath)

            // 3. 切分章节 XHTML DOM（若拆分点在本章开头，则直接转为重命名当前章节标题）
            val splitOutcome = splitChapterHtmlOrRename(
                rawHtml = chapterRaw,
                selectedCandidates = candidates,
                newTitle = cleanTitle,
                progression = progression,
            )

            if (splitOutcome.renamedOnly) {
                renamedOnly = true
                newChapterZipPath = targetZipPath
                replacements[targetZipPath] = splitOutcome.beforeHtml.toByteArray(Charsets.UTF_8)

                // 更新 EPUB3 nav.xhtml 中当前章节的标题
                val navItem = manifestItems.firstOrNull { item ->
                    item.attr("properties").split(Regex("""\s+""")).contains("nav")
                }
                if (navItem != null) {
                    val navZipPath = resolvePath(opfDir, percentDecode(navItem.attr("href")))
                    if (navZipPath in allEntryNames) {
                        val navRaw = readEntryText(zip, navZipPath)
                        val updatedNav = renameInEpub3Nav(navRaw, parentDir(navZipPath), targetZipPath, cleanTitle)
                        if (updatedNav != null) replacements[navZipPath] = updatedNav.toByteArray(Charsets.UTF_8)
                    }
                }

                // 更新 EPUB2 toc.ncx 中当前章节的标题
                val ncxId = spine.attr("toc")
                val ncxItem = (if (ncxId.isNotBlank()) manifestItems.firstOrNull { it.attr("id") == ncxId } else null)
                    ?: manifestItems.firstOrNull { it.attr("media-type").equals("application/x-dtbncx+xml", ignoreCase = true) }
                if (ncxItem != null) {
                    val ncxZipPath = resolvePath(opfDir, percentDecode(ncxItem.attr("href")))
                    if (ncxZipPath in allEntryNames) {
                        val ncxRaw = readEntryText(zip, ncxZipPath)
                        val updatedNcx = renameInEpub2Ncx(ncxRaw, parentDir(ncxZipPath), targetZipPath, cleanTitle)
                        if (updatedNcx != null) replacements[ncxZipPath] = updatedNcx.toByteArray(Charsets.UTF_8)
                    }
                }
            } else {
                // 4. 计算新章节路径（放在原章节同目录，保证相对 CSS 与图片路径有效）
                val chapterDir = parentDir(targetZipPath)
                val fileNameOnly = targetZipPath.substringAfterLast('/')
                val dotIdx = fileNameOnly.lastIndexOf('.')
                val origBaseName = if (dotIdx > 0) fileNameOnly.substring(0, dotIdx) else fileNameOnly
                val origExt = if (dotIdx > 0 && dotIdx < fileNameOnly.lastIndex) {
                    fileNameOnly.substring(dotIdx + 1)
                } else "xhtml"
                val safeBase = origBaseName.replace(Regex("""[^A-Za-z0-9_\-]"""), "_").ifBlank { "ch" }
                var newName = "${safeBase}_s${uniqueSuffix}.$origExt"
                var candidatePath = if (chapterDir.isEmpty()) newName else "$chapterDir/$newName"
                var seq = 1
                while (candidatePath in allEntryNames) {
                    newName = "${safeBase}_s${uniqueSuffix}_${seq++}.$origExt"
                    candidatePath = if (chapterDir.isEmpty()) newName else "$chapterDir/$newName"
                }
                newChapterZipPath = candidatePath

                replacements[targetZipPath] = splitOutcome.beforeHtml.toByteArray(Charsets.UTF_8)
                additions[newChapterZipPath] = splitOutcome.afterHtml!!.toByteArray(Charsets.UTF_8)

                // 5. 更新 OPF (manifest + spine)
                val existingIds = manifestItems.map { it.attr("id") }.toMutableSet()
                var newItemId = "split_$uniqueSuffix"
                var idSeq = 1
                while (newItemId in existingIds) {
                    newItemId = "split_${uniqueSuffix}_${idSeq++}"
                }

                val origItem = findManifestItemByZipPath(manifestItems, opfDir, targetZipPath)
                    ?: throw IllegalStateException("OPF 清单中未找到当前章节项")
                val origItemId = origItem.attr("id")
                val newHrefRelToOpf = percentEncodePath(relativePath(opfDir, newChapterZipPath))

                val newItem = Element(org.jsoup.parser.Tag.valueOf("item"), "").apply {
                    attr("id", newItemId)
                    attr("href", newHrefRelToOpf)
                    attr("media-type", "application/xhtml+xml")
                }
                origItem.after(newItem)

                val origItemRef = spine.children().firstOrNull {
                    it.tagName().equals("itemref", ignoreCase = true) && it.attr("idref") == origItemId
                }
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
                val navItem = manifestItems.firstOrNull { item ->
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
                val ncxItem = (if (ncxId.isNotBlank()) manifestItems.firstOrNull { it.attr("id") == ncxId } else null)
                    ?: manifestItems.firstOrNull { it.attr("media-type").equals("application/x-dtbncx+xml", ignoreCase = true) }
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
        }

        return PreparedChapterSplit(
            epubFile = epubFile,
            replacements = replacements,
            additions = additions,
            result = SplitChapterResult(
                newChapterHref = newChapterZipPath,
                newTitle = cleanTitle,
                renamedOnly = renamedOnly,
            ),
        )
    }

    /** 阶段 2（写入）：将 [prepareSplit] 准备好的结果原子写回磁盘（调用前应先关闭 Publication 句柄）。 */
    fun commitSplit(prepared: PreparedChapterSplit): SplitChapterResult {
        rewriteEpubAtomically(prepared.epubFile, prepared.replacements, prepared.additions, emptySet())
        return prepared.result
    }

    /** 便捷一步合并调用（用于单测或离线批处理）。 */
    fun mergeChapterWithPrevious(
        epubFile: File,
        targetChapterHref: String,
        targetTitle: String,
    ): MergeChapterResult {
        val prepared = prepareMergeWithPrevious(epubFile, targetChapterHref, targetTitle)
        return commitMerge(prepared)
    }

    /**
     * 阶段 1（只读）：准备将指定章节直接合并到 EPUB 中的上一章末尾，
     * 不依赖源 `.txt` 重建，因此不会抹掉用户此前手动新建的章节，且适用于所有流式 EPUB。
     */
    fun prepareMergeWithPrevious(
        epubFile: File,
        targetChapterHref: String,
        targetTitle: String,
    ): PreparedChapterMerge {
        if (!epubFile.exists()) throw IllegalArgumentException("书籍文件不存在")

        val replacements = linkedMapOf<String, ByteArray>()
        val removals = linkedSetOf<String>()
        val prevZipPath: String

        ZipFile(epubFile).use { zip ->
            val allEntryNames = zip.entries().asSequence().map { it.name }.toSet()
            val opfPath = findOpfPath(zip, allEntryNames)
                ?: throw IllegalStateException("无法定位 EPUB 的 OPF 清单文件")
            val opfDir = parentDir(opfPath)
            val opfRaw = readEntryText(zip, opfPath)
            val opfDoc = parseXml(opfRaw)
            val manifestItems = opfDoc.select("manifest > item")
            val spine = opfDoc.selectFirst("spine")
                ?: throw IllegalStateException("OPF 中缺少 spine 节点")

            val targetZipPath = resolveChapterEntry(targetChapterHref, opfDir, allEntryNames)
                ?: throw IllegalArgumentException("无法定位待合并章节：$targetTitle")
            val targetItem = findManifestItemByZipPath(manifestItems, opfDir, targetZipPath)
                ?: throw IllegalStateException("OPF 清单中未找到章节：$targetTitle")
            val targetItemId = targetItem.attr("id")

            val spineRefs = spine.children().filter { it.tagName().equals("itemref", ignoreCase = true) }
            val targetIdx = spineRefs.indexOfFirst { it.attr("idref") == targetItemId }
            if (targetIdx <= 0) {
                throw IllegalArgumentException("第一章无法合并到上一章")
            }

            val prevItemId = spineRefs[targetIdx - 1].attr("idref")
            val prevItem = manifestItems.firstOrNull { it.attr("id") == prevItemId }
                ?: throw IllegalStateException("OPF 清单中未找到上一章")
            prevZipPath = resolvePath(opfDir, percentDecode(prevItem.attr("href")))
            if (prevZipPath !in allEntryNames) {
                throw IllegalStateException("上一章文件缺失")
            }
            // 保护封面页：不要把第一章正文并到纯图片封面上
            if (prevZipPath.substringAfterLast('/').equals("cover.xhtml", ignoreCase = true)) {
                throw IllegalArgumentException("当前已是第一章，无法合并到封面")
            }

            // 1. 将目标章 body 子节点无损追加到上一章 body 末尾
            val prevRaw = readEntryText(zip, prevZipPath)
            val targetRaw = readEntryText(zip, targetZipPath)
            val mergedPrevHtml = appendChapterBody(prevRaw, targetRaw)
            replacements[prevZipPath] = mergedPrevHtml.toByteArray(Charsets.UTF_8)

            // 2. 从 OPF spine 与 manifest 移除目标章
            spineRefs[targetIdx].remove()
            targetItem.remove()
            replacements[opfPath] = serializeXml(opfDoc, hasXmlDecl = hasXmlDeclaration(opfRaw))
                .toByteArray(Charsets.UTF_8)
            removals.add(targetZipPath)

            // 3. 从 EPUB3 nav.xhtml 移除目标章目录项（保留其子目录项）
            val navItem = manifestItems.firstOrNull { item ->
                item.attr("properties").split(Regex("""\s+""")).contains("nav")
            }
            if (navItem != null) {
                val navZipPath = resolvePath(opfDir, percentDecode(navItem.attr("href")))
                if (navZipPath in allEntryNames) {
                    val navRaw = readEntryText(zip, navZipPath)
                    val updatedNav = removeFromEpub3Nav(navRaw, parentDir(navZipPath), targetZipPath)
                    if (updatedNav != null) replacements[navZipPath] = updatedNav.toByteArray(Charsets.UTF_8)
                }
            }

            // 4. 从 EPUB2 toc.ncx 移除目标章目录项并重排 playOrder
            val ncxId = spine.attr("toc")
            val ncxItem = (if (ncxId.isNotBlank()) manifestItems.firstOrNull { it.attr("id") == ncxId } else null)
                ?: manifestItems.firstOrNull { it.attr("media-type").equals("application/x-dtbncx+xml", ignoreCase = true) }
            if (ncxItem != null) {
                val ncxZipPath = resolvePath(opfDir, percentDecode(ncxItem.attr("href")))
                if (ncxZipPath in allEntryNames) {
                    val ncxRaw = readEntryText(zip, ncxZipPath)
                    val updatedNcx = removeFromEpub2Ncx(ncxRaw, parentDir(ncxZipPath), targetZipPath)
                    if (updatedNcx != null) replacements[ncxZipPath] = updatedNcx.toByteArray(Charsets.UTF_8)
                }
            }
        }

        return PreparedChapterMerge(
            epubFile = epubFile,
            replacements = replacements,
            removals = removals,
            result = MergeChapterResult(mergedIntoHref = prevZipPath, removedTitle = targetTitle),
        )
    }

    /** 阶段 2（写入）：将 [prepareMergeWithPrevious] 准备好的结果原子写回磁盘。 */
    fun commitMerge(prepared: PreparedChapterMerge): MergeChapterResult {
        rewriteEpubAtomically(prepared.epubFile, prepared.replacements, emptyMap(), prepared.removals)
        return prepared.result
    }

    // ── 核心 DOM 切分与合并算法 ─────────────────────────────────────────

    private data class SplitHtmlOutcome(
        val beforeHtml: String,
        val afterHtml: String?,
        val renamedOnly: Boolean,
    )

    private fun splitChapterHtmlOrRename(
        rawHtml: String,
        selectedCandidates: List<String>,
        newTitle: String,
        progression: Double?,
    ): SplitHtmlOutcome {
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

        val isAtStart = loc.segment.docStart + loc.offsetInSegment == 0
        if (!isAtStart) {
            val docBefore = doc.clone()
            val docAfter = doc.clone()
            val bodyBefore = docBefore.selectFirst("body")!!
            val bodyAfter = docAfter.selectFirst("body")!!

            trimAfter(bodyBefore, loc.segment.path, loc.offsetInSegment)
            trimBefore(bodyAfter, loc.segment.path, loc.offsetInSegment)

            val beforeHasContent = bodyBefore.text().isNotBlank() || bodyBefore.selectFirst("img,svg,image") != null
            val afterHasContent = bodyAfter.text().isNotBlank() || bodyAfter.selectFirst("img,svg,image") != null
            if (beforeHasContent && afterHasContent) {
                setHeadTitle(docAfter, newTitle)
                return SplitHtmlOutcome(
                    beforeHtml = serializeXml(docBefore, hasXmlDecl = hasDecl),
                    afterHtml = serializeXml(docAfter, hasXmlDecl = hasDecl),
                    renamedOnly = false,
                )
            }
            if (!afterHasContent) {
                throw IllegalArgumentException("拆分点之后没有剩余内容，无法新建章节")
            }
        }

        // 选中位置在本章开头（前面没有正文或图片）：直接更新当前章节标题，不拆出空章
        setHeadTitle(doc, newTitle)
        return SplitHtmlOutcome(
            beforeHtml = serializeXml(doc, hasXmlDecl = hasDecl),
            afterHtml = null,
            renamedOnly = true,
        )
    }

    private fun setHeadTitle(doc: Document, newTitle: String) {
        val head = doc.selectFirst("head") ?: return
        val titleEl = head.selectFirst("title")
        if (titleEl != null) {
            titleEl.text(newTitle)
        } else {
            head.appendElement("title").text(newTitle)
        }
    }

    private fun appendChapterBody(prevRaw: String, targetRaw: String): String {
        val hasDecl = hasXmlDeclaration(prevRaw)
        var prevDoc = parseXml(prevRaw)
        if (prevDoc.selectFirst("body") == null) prevDoc = Jsoup.parse(prevRaw)
        var targetDoc = parseXml(targetRaw)
        if (targetDoc.selectFirst("body") == null) targetDoc = Jsoup.parse(targetRaw)

        val prevBody = prevDoc.selectFirst("body")
            ?: throw IllegalStateException("上一章 HTML 中缺少 body 节点")
        val targetBody = targetDoc.selectFirst("body")
            ?: throw IllegalStateException("待合并章节 HTML 中缺少 body 节点")

        // 若上一章末尾是裸文本节点，补一个换行分隔避免两章文字粘连
        if (prevBody.childNodeSize() > 0 && prevBody.childNode(prevBody.childNodeSize() - 1) is TextNode) {
            prevBody.appendChild(TextNode("\n\n"))
        }
        for (i in 0 until targetBody.childNodeSize()) {
            prevBody.appendChild(targetBody.childNode(i).clone())
        }
        return serializeXml(prevDoc, hasXmlDecl = hasDecl)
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
            // 策略 B：空白折叠规范化匹配（兼容多空格/NBSP）
            val normDoc = buildNormalizedIndex(fullText)
            val normSel = normalizeWhitespace(selectedText)
            val normMatches = if (normSel.isNotEmpty()) findAllOccurrences(normDoc.text, normSel) else emptyList()
            if (normMatches.isNotEmpty()) {
                val rawCandidates = normMatches.map { normDoc.indexToRaw[it] }
                pickClosestMatch(rawCandidates, fullText.length, progression)
            } else {
                // 策略 C：去全部空白的紧凑匹配（兼容 WebView 跨 <p>/<br/> 选区插入换行导致不匹配）
                val compactDoc = buildCompactIndex(fullText)
                val compactSel = stripAllWhitespace(selectedText)
                if (compactSel.isEmpty()) return null
                val compactMatches = findAllOccurrences(compactDoc.text, compactSel)
                if (compactMatches.isEmpty()) return null
                val rawCandidates = compactMatches.map { compactDoc.indexToRaw[it] }
                pickClosestMatch(rawCandidates, fullText.length, progression)
            }
        }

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

    private fun buildNormalizedIndex(raw: String): IndexedText {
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
        return IndexedText(sb.toString(), map.copyOf(outLen))
    }

    private fun stripAllWhitespace(s: String): String {
        val sb = StringBuilder(s.length)
        for (c in s) {
            if (!c.isWhitespace() && c != '\u00A0') sb.append(c)
        }
        return sb.toString()
    }

    private fun buildCompactIndex(raw: String): IndexedText {
        val sb = StringBuilder(raw.length)
        val map = IntArray(raw.length)
        var outLen = 0
        for (i in raw.indices) {
            val c = raw[i]
            if (!c.isWhitespace() && c != '\u00A0') {
                sb.append(c)
                map[outLen++] = i
            }
        }
        return IndexedText(sb.toString(), map.copyOf(outLen))
    }

    /** 保留 (path, offset) 之前的内容，删除其后所有兄弟节点并自底向上清理空壳祖先。 */
    private fun trimAfter(root: Element, path: List<Int>, splitOffset: Int) {
        val ancestors = ArrayList<Element>(path.size)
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
                if (next is Element) ancestors.add(next)
                curr = next
            }
        }
        for (i in ancestors.lastIndex downTo 0) {
            val el = ancestors[i]
            if (el.text().isEmpty() && el.selectFirst("img,svg,image,hr,br") == null) {
                el.remove()
            } else break
        }
    }

    /** 保留 (path, offset) 及之后的内容，删除其前所有兄弟节点并自底向上清理空壳祖先。 */
    private fun trimBefore(root: Element, path: List<Int>, splitOffset: Int) {
        val ancestors = ArrayList<Element>(path.size)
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
                if (next is Element) ancestors.add(next)
                curr = next
            }
        }
        for (i in ancestors.lastIndex downTo 0) {
            val el = ancestors[i]
            if (el.text().isEmpty() && el.selectFirst("img,svg,image,hr,br") == null) {
                el.remove()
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

        val newHrefRel = percentEncodePath(relativePath(navDir, newChapterZipPath))
        val newLi = Element(org.jsoup.parser.Tag.valueOf("li"), "").apply {
            appendElement("a").attr("href", newHrefRel).text(newTitle)
        }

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

        val newHrefRel = percentEncodePath(relativePath(ncxDir, newChapterZipPath))
        val newNavPoint = Element(org.jsoup.parser.Tag.valueOf("navPoint"), "").apply {
            attr("id", "nav_$newItemId")
            attr("playOrder", "0")
            appendElement("navLabel").appendElement("text").text(newTitle)
            appendElement("content").attr("src", newHrefRel)
        }

        val matchingNavPoint = navMap.select("navPoint").lastOrNull { np ->
            val src = np.children().firstOrNull { it.tagName().equals("content", ignoreCase = true) }?.attr("src")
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

        navMap.select("navPoint").forEachIndexed { idx, np ->
            np.attr("playOrder", (idx + 1).toString())
        }
        return serializeXml(ncxDoc, hasXmlDecl = hasXmlDeclaration(ncxRaw))
    }

    private fun renameInEpub3Nav(
        navRaw: String,
        navDir: String,
        targetChapterZipPath: String,
        newTitle: String,
    ): String? {
        val navDoc = parseXml(navRaw)
        val tocNav = navDoc.select("nav").firstOrNull { nav ->
            nav.attr("epub:type").split(Regex("""\s+""")).contains("toc")
        } ?: navDoc.selectFirst("nav") ?: return null

        val matchingAnchor = tocNav.select("a[href]").firstOrNull { a ->
            val cleanHref = percentDecode(a.attr("href").substringBefore('#').substringBefore('?'))
            resolvePath(navDir, cleanHref) == targetChapterZipPath
        }
        if (matchingAnchor != null) {
            matchingAnchor.text(newTitle)
        } else {
            val ol = tocNav.selectFirst("ol") ?: tocNav.appendElement("ol")
            val relHref = percentEncodePath(relativePath(navDir, targetChapterZipPath))
            ol.appendElement("li").appendElement("a").attr("href", relHref).text(newTitle)
        }
        return serializeXml(navDoc, hasXmlDecl = hasXmlDeclaration(navRaw))
    }

    private fun renameInEpub2Ncx(
        ncxRaw: String,
        ncxDir: String,
        targetChapterZipPath: String,
        newTitle: String,
    ): String? {
        val ncxDoc = parseXml(ncxRaw)
        val navMap = ncxDoc.selectFirst("navMap") ?: return null

        val matchingNavPoint = navMap.select("navPoint").firstOrNull { np ->
            val src = np.children().firstOrNull { it.tagName().equals("content", ignoreCase = true) }?.attr("src")
                ?: np.selectFirst("content")?.attr("src")
                ?: ""
            val cleanSrc = percentDecode(src.substringBefore('#').substringBefore('?'))
            resolvePath(ncxDir, cleanSrc) == targetChapterZipPath
        } ?: return null

        val textEl = matchingNavPoint.selectFirst("navLabel > text")
        if (textEl != null) {
            textEl.text(newTitle)
        }
        return serializeXml(ncxDoc, hasXmlDecl = hasXmlDeclaration(ncxRaw))
    }

    private fun removeFromEpub3Nav(
        navRaw: String,
        navDir: String,
        targetChapterZipPath: String,
    ): String? {
        val navDoc = parseXml(navRaw)
        val tocNav = navDoc.select("nav").firstOrNull { nav ->
            nav.attr("epub:type").split(Regex("""\s+""")).contains("toc")
        } ?: navDoc.selectFirst("nav") ?: return null

        var removed = false
        val matchingAnchors = tocNav.select("a[href]").filter { a ->
            val cleanHref = percentDecode(a.attr("href").substringBefore('#').substringBefore('?'))
            resolvePath(navDir, cleanHref) == targetChapterZipPath
        }
        for (a in matchingAnchors) {
            val li = a.parents().firstOrNull { it.tagName().equals("li", ignoreCase = true) } ?: continue
            // 若该目录项下还有嵌套子章节，先把子 <li> 提升到同级避免丢失
            val nestedOl = li.children().firstOrNull { it.tagName().equals("ol", ignoreCase = true) }
            if (nestedOl != null) {
                for (childLi in nestedOl.children().filter { it.tagName().equals("li", ignoreCase = true) }) {
                    li.before(childLi.clone())
                }
            }
            li.remove()
            removed = true
        }
        return if (removed) serializeXml(navDoc, hasXmlDecl = hasXmlDeclaration(navRaw)) else null
    }

    private fun removeFromEpub2Ncx(
        ncxRaw: String,
        ncxDir: String,
        targetChapterZipPath: String,
    ): String? {
        val ncxDoc = parseXml(ncxRaw)
        val navMap = ncxDoc.selectFirst("navMap") ?: return null

        var removed = false
        val matching = navMap.select("navPoint").filter { np ->
            val src = np.children().firstOrNull { it.tagName().equals("content", ignoreCase = true) }?.attr("src")
                ?: np.selectFirst("content")?.attr("src")
                ?: ""
            val cleanSrc = percentDecode(src.substringBefore('#').substringBefore('?'))
            resolvePath(ncxDir, cleanSrc) == targetChapterZipPath
        }
        for (np in matching) {
            val childPoints = np.children().filter { it.tagName().equals("navPoint", ignoreCase = true) }
            for (child in childPoints) {
                np.before(child.clone())
            }
            np.remove()
            removed = true
        }
        if (!removed) return null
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
        removals: Set<String> = emptySet(),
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
                        if (name in removals) continue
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
                        if (name !in written && name !in removals) {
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

    private fun findManifestItemByZipPath(manifestItems: List<Element>, opfDir: String, targetZipPath: String): Element? {
        return manifestItems.firstOrNull { item ->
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

    private fun percentEncodePath(path: String): String =
        path.split('/').joinToString("/") { seg ->
            if (seg == ".." || seg == "." || seg.isEmpty()) seg
            else URLEncoder.encode(seg, "UTF-8").replace("+", "%20")
        }
}
