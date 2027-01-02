package com.ebookreader.domain.decompose

import com.ebookreader.domain.model.AnalysisDepth
import com.ebookreader.domain.model.AnalysisSection
import com.ebookreader.domain.model.BookDecomposition
import com.ebookreader.domain.model.BookModality
import com.ebookreader.domain.model.ChapterEntityLedger
import com.ebookreader.domain.model.DecomposedChapter
import com.ebookreader.domain.model.OutlineNode
import com.ebookreader.domain.model.SalvagedQuote
import com.ebookreader.domain.model.StructureView
import com.ebookreader.domain.model.TreeDirection
import com.ebookreader.domain.model.VerificationSummary

/**
 * 书籍分析结果导出（Markdown / OPML 2.0）、导读章节装配、章节跳转定位与本地事实核对器。
 */
object AnalysisExporter {

    private val UNSAFE_FILE_CHARS = Regex("""[\\/:*?"<>|\r\n\t]+""")
    private val DISAMBIG_SUFFIX = Regex("""（#\d+）$""")
    private val CHAPTER_NUM_REF = Regex("""第\s*(\d{1,4})\s*[章回节]""")
    private val PUNCT_STRIP = Regex("""[\s\p{P}\p{S}]+""")

    fun safeFileName(bookTitle: String, suffixTitle: String, ext: String): String {
        val book = UNSAFE_FILE_CHARS.replace(bookTitle.trim(), "_").take(30).ifBlank { "book" }
        val sub = UNSAFE_FILE_CHARS.replace(suffixTitle.trim(), "_").take(18)
        val cleanExt = ext.trimStart('.')
        val stem = if (sub.isNotBlank()) "${book}_$sub" else book
        return "${stem}_analysis.$cleanExt"
    }

    /** 统一提取当前报告的导读章节列表（优先使用动态生成的 sections，旧记录自动按体裁标题映射）。 */
    fun resolveReadingSections(d: BookDecomposition): List<AnalysisSection> {
        if (d.extra.sections.isNotEmpty()) return d.extra.sections
        val modality = BookModality.fromKey(d.modality)
        val specs = BookGenreProfile.configFor(modality, d.bookType).sectionSpecs.associateBy { it.key }
        val pairs = listOf(
            "bookSummary" to d.bookSummary,
            "worldSetting" to d.worldSetting,
            "characters" to d.characters,
            "characterBios" to d.characterBios,
            "timeline" to d.timeline,
            "chapterOverview" to d.chapterOverview,
            "quotes" to d.quotes,
            "extendedReading" to d.extendedReading,
        )
        return pairs.mapNotNull { (key, body) ->
            val trimmed = body.trim()
            if (trimmed.isEmpty()) return@mapNotNull null
            if (key == "chapterOverview" && d.tier == "compact") return@mapNotNull null
            val title = if (key == "chapterOverview") "分阶段脉络" else (specs[key]?.title ?: key)
            AnalysisSection(key, title, trimmed)
        }
    }

    /** 组装可用的全部结构图视图（主题/因果视图 + 实体分类视图 + 原书章节结构对照）。 */
    fun resolveStructureViews(
        d: BookDecomposition,
        bookTitle: String = "",
        ledger: List<ChapterEntityLedger> = emptyList(),
    ): List<StructureView> {
        val out = ArrayList<StructureView>()
        val chapterSet = d.chapters.mapTo(HashSet()) { it.title }

        fun bindAnchors(n: OutlineNode): OutlineNode {
            val anchor = when {
                n.anchorChapter.isNotBlank() && n.anchorChapter in chapterSet -> n.anchorChapter
                n.title in chapterSet -> n.title
                n.anchorChapter.isNotBlank() -> d.chapters.firstOrNull {
                    it.title.contains(n.anchorChapter) || n.anchorChapter.contains(it.title)
                }?.title.orEmpty()
                else -> ""
            }
            return n.copy(
                title = n.title.trim(),
                summary = n.summary.trim(),
                tag = n.tag.trim(),
                anchorChapter = anchor,
                children = n.children.map(::bindAnchors),
            )
        }

        for (v in d.structureViews) {
            if (v.root.children.isNotEmpty()) {
                out.add(v.copy(root = bindAnchors(v.root)))
            }
        }

        if (out.isEmpty() && d.outline != null && d.outline.children.isNotEmpty()) {
            out.add(
                StructureView(
                    key = "main",
                    label = "主题脉络",
                    subtitle = "核心主题与分支关系",
                    defaultDirection = TreeDirection.BILATERAL,
                    root = bindAnchors(d.outline),
                )
            )
        }

        if (ledger.size >= 6 && out.none { it.key == "entities" }) {
            buildEntityTreeFromLedger(bookTitle, ledger)?.let(out::add)
        }

        if (d.chapters.isNotEmpty() && out.none { it.key == "chapters" }) {
            out.add(buildChapterStructureView(bookTitle, d.bookSummary, d.chapters))
        }

        if (out.isEmpty()) {
            out.add(
                StructureView(
                    key = "main",
                    label = "全书结构",
                    defaultDirection = TreeDirection.BILATERAL,
                    root = OutlineNode(bookTitle.ifBlank { "全书结构" }, DecomposeJsonCodec.smartClip(d.bookSummary, 220)),
                )
            )
        }
        return out
    }

    private fun buildEntityTreeFromLedger(bookTitle: String, ledger: List<ChapterEntityLedger>): StructureView? {
        val labels = linkedMapOf(
            "character" to "主要人物",
            "faction" to "组织与流派",
            "concept" to "核心概念",
            "formula" to "定理与机制",
            "event" to "关键事件",
            "location" to "地点与空间",
        )
        val grouped = ledger.groupBy {
            val t = it.entityType.trim().lowercase()
            if (t in labels) t else "concept"
        }
        val branches = labels.mapNotNull { (key, title) ->
            val rows = grouped[key].orEmpty()
            val top = rows.groupBy { it.entityName.trim() }
                .entries.filter { it.key.length >= 2 }
                .sortedByDescending { it.value.size }
                .take(10)
            if (top.isEmpty()) return@mapNotNull null
            OutlineNode(
                title = title,
                summary = "收录 ${top.size} 项",
                children = top.map { (name, occs) ->
                    val sorted = occs.sortedBy { it.chapterIndex }
                    val chCount = sorted.map { it.chapterIndex }.distinct().size
                    val desc = if (chCount <= 1) {
                        "${sorted.first().chapterTitle}：${sorted.first().roleOrAction}"
                    } else {
                        "见于 $chCount 章（${sorted.first().chapterTitle} ～ ${sorted.last().chapterTitle}）"
                    }
                    OutlineNode(
                        title = name,
                        summary = desc,
                        anchorChapter = sorted.first().chapterTitle,
                    )
                },
            )
        }
        if (branches.isEmpty()) return null
        return StructureView(
            key = "entities",
            label = "人物与概念",
            subtitle = "按类别归纳高频人物、组织与核心术语",
            defaultDirection = TreeDirection.BILATERAL,
            root = OutlineNode(
                title = if (bookTitle.isNotBlank()) "《$bookTitle》人物与概念" else "人物与概念",
                children = branches,
            ),
        )
    }

    private fun buildChapterStructureView(
        bookTitle: String,
        summary: String,
        chapters: List<DecomposedChapter>,
    ): StructureView {
        val rootTitle = if (bookTitle.isNotBlank()) "《$bookTitle》章节脉络" else "章节脉络"
        val children = if (chapters.size > 14) {
            val groupSize = (chapters.size / 5).coerceIn(8, 18)
            chapters.chunked(groupSize).mapIndexed { idx, slice ->
                OutlineNode(
                    title = "第 ${idx + 1} 部分（${slice.first().title} ～ ${slice.last().title}）",
                    tag = "${slice.size} 章",
                    anchorChapter = slice.first().title,
                    children = slice.map { ch ->
                        OutlineNode(ch.title, ch.summary, anchorChapter = ch.title)
                    },
                )
            }
        } else {
            chapters.map { ch -> OutlineNode(ch.title, ch.summary, anchorChapter = ch.title) }
        }
        return StructureView(
            key = "chapters",
            label = "章节结构",
            subtitle = "按原书章节顺序排列，支持查看单章细部结构与跳转原文",
            defaultDirection = TreeDirection.RIGHT,
            root = OutlineNode(rootTitle, DecomposeJsonCodec.smartClip(summary, 200), children = children),
        )
    }

    /** 解析节点可跳转的真实章节名。 */
    fun resolveJumpChapter(node: OutlineNode, chapters: List<DecomposedChapter>): String? {
        if (chapters.isEmpty()) return node.anchorChapter.trim().takeIf { it.isNotEmpty() }
        val realTitles = chapters.map { DISAMBIG_SUFFIX.replace(it.title.trim(), "") }
            .filter { it.isNotEmpty() && it != "全文" && !it.startsWith("正文（第 ") }
        if (realTitles.isEmpty()) return null
        val realSet = realTitles.toSet()

        fun findMatch(raw: String): String? {
            val c = DISAMBIG_SUFFIX.replace(raw.trim(), "")
            if (c.isEmpty()) return null
            if (c in realSet) return c
            return realTitles.firstOrNull { r ->
                r.equals(c, ignoreCase = true) || (c.length >= 3 && (r.contains(c) || c.contains(r)))
            }
        }

        findMatch(node.anchorChapter)?.let { return it }
        findMatch(node.title)?.let { return it }
        for (child in node.children) {
            resolveJumpChapter(child, chapters)?.let { return it }
        }
        return null
    }

    /** 本地零成本核对原文摘录与章节引用边界。 */
    fun verifyAnalysis(
        totalBookChapters: Int,
        decomposedChapters: List<DecomposedChapter>,
        generatedTexts: List<String>,
        ledger: List<ChapterEntityLedger>,
        quotes: List<SalvagedQuote>,
        chapterTexts: Map<Int, String>,
    ): Pair<List<SalvagedQuote>, VerificationSummary> {
        val compactByChapter = chapterTexts.mapValues { (_, t) -> PUNCT_STRIP.replace(t, "") }
        val allCompact = lazy { compactByChapter.values.joinToString("") }

        val checkedQuotes = quotes.map { q ->
            val probe = PUNCT_STRIP.replace(q.text, "")
            val ok = if (probe.length < 6) {
                false
            } else {
                val seg = if (probe.length <= 24) probe else probe.substring(0, 22)
                val inChapter = compactByChapter[q.chapterIndex]?.contains(seg) == true
                inChapter || allCompact.value.contains(seg)
            }
            q.copy(verified = ok)
        }

        val combined = generatedTexts.joinToString("\n")
        val outOfBounds = CHAPTER_NUM_REF.findAll(combined)
            .mapNotNull { m ->
                val num = m.groupValues[1].toIntOrNull() ?: return@mapNotNull null
                if (totalBookChapters > 0 && num > totalBookChapters) "第${num}章" else null
            }
            .distinct()
            .take(6)
            .toList()

        val corpusText = chapterTexts.values.asSequence().take(40).joinToString("\n")
        val unverifiedEntities = if (corpusText.length >= 200) {
            ledger.map { it.entityName.trim() }
                .distinct()
                .filter { name -> name.length in 2..10 && !corpusText.contains(name) && chapterTexts.values.none { it.contains(name) } }
                .take(8)
        } else {
            emptyList()
        }

        val notes = buildList {
            if (outOfBounds.isNotEmpty()) {
                add("部分编号超出本书章节总数（${outOfBounds.joinToString("、")}），阅读时请以原书目录为准。")
            }
            if (unverifiedEntities.isNotEmpty()) {
                add("以下名称在原文中未精确检出，可能为概括性称呼：${unverifiedEntities.joinToString("、")}。")
            }
        }

        val summary = VerificationSummary(
            totalChapters = totalBookChapters,
            coveredChapters = decomposedChapters.size.coerceAtMost(totalBookChapters.coerceAtLeast(decomposedChapters.size)),
            entityEntryCount = ledger.size,
            totalQuotes = checkedQuotes.size,
            verifiedQuotes = checkedQuotes.count { it.verified },
            invalidChapterRefs = outOfBounds,
            unverifiedEntities = unverifiedEntities,
            notes = notes,
        )
        return checkedQuotes to summary
    }

    /** 导出为干净、平实的 Markdown 文档。 */
    fun toMarkdown(
        d: BookDecomposition,
        bookTitle: String = "",
        author: String = "",
        fullContent: Boolean = true,
        outlineOverride: OutlineNode? = null,
    ): String = buildString {
        val title = bookTitle.trim().ifBlank { d.outline?.title.orEmpty().ifBlank { "书籍内容分析" } }
        val depthLabel = AnalysisDepth.fromKey(d.tier).label
        val genreLabel = BookGenreProfile.bookTypeLabel(d.bookType)

        appendLine("# $title")
        appendLine()
        val meta = buildList {
            if (author.isNotBlank()) add("作者：$author")
            add("类型：$genreLabel")
            add("深度：$depthLabel")
            if (d.extra.cutoffLabel.isNotBlank()) add("范围：截至 ${d.extra.cutoffLabel}")
        }
        appendLine("> ${meta.joinToString(" · ")}")
        if (d.focusPrompt.isNotBlank()) {
            appendLine("> 关注重点：${d.focusPrompt}")
        }
        appendLine()

        if (fullContent) {
            d.extra.overview?.let { ov ->
                appendLine("## 要点速览")
                appendLine()
                if (ov.thesis.isNotBlank()) appendLine("- **核心主旨**：${ov.thesis}")
                if (ov.context.isNotBlank()) appendLine("- **背景与定位**：${ov.context}")
                if (ov.outcome.isNotBlank()) appendLine("- **结局与结论**：${ov.outcome}")
                ov.takeaways.forEach { item -> appendLine("- $item") }
                appendLine()
            }

            for (sec in resolveReadingSections(d)) {
                appendLine("## ${sec.title}")
                appendLine()
                appendLine(sec.content.trim())
                appendLine()
            }
        }

        val activeTree = outlineOverride ?: d.outline ?: resolveStructureViews(d, title).firstOrNull()?.root
        if (activeTree != null && activeTree.children.isNotEmpty()) {
            appendLine("## 结构脉络")
            appendLine()
            activeTree.children.forEach { appendNodeMd(this, it, 0) }
            appendLine()
        }

        if (fullContent) {
            if (d.extra.threads.isNotEmpty()) {
                appendLine("## 前后呼应")
                appendLine()
                for (th in d.extra.threads) {
                    appendLine("### ${th.title}")
                    appendLine("- **前文（${th.earlyChapter}）**：${th.earlyNote}")
                    appendLine("- **后文（${th.laterChapter}）**：${th.laterNote}")
                    if (th.explanation.isNotBlank()) appendLine("- **说明**：${th.explanation}")
                    appendLine()
                }
            }

            if (d.extra.passageNotes.isNotEmpty()) {
                appendLine("## 原文细读")
                appendLine()
                for (pn in d.extra.passageNotes) {
                    appendLine("> 「${pn.quote}」 —— ${pn.chapterTitle}")
                    if (pn.context.isNotBlank()) appendLine("- **语境**：${pn.context}")
                    appendLine("- **细读**：${pn.note}")
                    appendLine()
                }
            }

            if (d.extra.limitations.isNotEmpty()) {
                appendLine("## 局限与争议")
                appendLine()
                for (lm in d.extra.limitations) {
                    appendLine("### ${lm.topic}")
                    if (lm.claim.isNotBlank()) appendLine("- **书中观点/设定**：${lm.claim}")
                    appendLine("- **讨论与反例**：${lm.counterpoint}")
                    if (lm.boundary.isNotBlank()) appendLine("- **适用边界**：${lm.boundary}")
                    appendLine()
                }
            }

            if (d.extra.questions.isNotEmpty()) {
                appendLine("## 重点自测")
                appendLine()
                d.extra.questions.forEachIndexed { idx, q ->
                    appendLine("### ${idx + 1}. ${q.question}")
                    appendLine(q.answer.trim())
                    appendLine()
                }
            }

            if (d.chapters.isNotEmpty()) {
                appendLine("## 逐章记录")
                appendLine()
                for (ch in d.chapters) {
                    appendLine("### ${ch.title}")
                    appendLine(ch.summary.trim())
                    if (ch.events.isNotBlank()) appendLine("- **要点**：${ch.events}")
                    if (ch.characters.isNotBlank()) appendLine("- **涉及人物/概念**：${ch.characters}")
                    appendLine()
                }
            }
        }
    }.trimEnd() + "\n"

    private fun appendNodeMd(sb: StringBuilder, node: OutlineNode, depth: Int) {
        val indent = "  ".repeat(depth)
        val tag = if (node.tag.isNotBlank()) "[${node.tag}] " else ""
        val summary = node.summary.trim().replace('\n', ' ')
        if (summary.isNotBlank()) {
            sb.appendLine("$indent- **$tag${node.title}**：$summary")
        } else {
            sb.appendLine("$indent- **$tag${node.title}**")
        }
        node.children.forEach { appendNodeMd(sb, it, depth + 1) }
    }

    /** 导出为标准 OPML 2.0 XML（兼容 XMind / 幕布 / MindNode）。 */
    fun toOpml(outline: OutlineNode, bookTitle: String = "", author: String = ""): String = buildString {
        val title = bookTitle.trim().ifBlank { outline.title.ifBlank { "结构图" } }
        appendLine("""<?xml version="1.0" encoding="UTF-8"?>""")
        appendLine("""<opml version="2.0">""")
        appendLine("  <head>")
        appendLine("    <title>${escapeXml(title)}</title>")
        if (author.isNotBlank()) appendLine("    <ownerName>${escapeXml(author.trim())}</ownerName>")
        appendLine("  </head>")
        appendLine("  <body>")
        appendOpmlNode(this, outline, 2)
        appendLine("  </body>")
        appendLine("</opml>")
    }

    private fun appendOpmlNode(sb: StringBuilder, node: OutlineNode, level: Int) {
        val pad = "  ".repeat(level)
        val text = escapeXml(StructureLayoutEngine.stripMarkup(node.title).ifBlank { "未命名" })
        val note = listOfNotNull(
            StructureLayoutEngine.stripMarkup(node.summary).takeIf { it.isNotEmpty() },
            node.anchorChapter.takeIf { it.isNotBlank() }?.let { "章节：$it" },
        ).joinToString("\n")
        val noteAttr = if (note.isNotEmpty()) """ _note="${escapeXml(note)}"""" else ""
        if (node.children.isEmpty()) {
            sb.appendLine("""$pad<outline text="$text"$noteAttr />""")
        } else {
            sb.appendLine("""$pad<outline text="$text"$noteAttr>""")
            node.children.forEach { appendOpmlNode(sb, it, level + 1) }
            sb.appendLine("$pad</outline>")
        }
    }

    internal fun escapeXml(s: String): String = buildString(s.length + 8) {
        for (c in s) {
            when (c) {
                '&' -> append("&amp;")
                '<' -> append("&lt;")
                '>' -> append("&gt;")
                '"' -> append("&quot;")
                '\'' -> append("&apos;")
                '\n' -> append("&#10;")
                '\r' -> Unit
                else -> append(c)
            }
        }
    }
}
