package com.ebookreader.domain.decompose

import com.ebookreader.domain.model.BookDecomposition
import com.ebookreader.domain.model.BookModality
import com.ebookreader.domain.model.OutlineNode
import com.ebookreader.ui.decompose.DecomposePrompts

/**
 * 拆书大纲与报告多格式导出器（纯 Kotlin，无 Android 依赖）。
 *
 * 支持：
 * 1. **Markdown 大纲**（完整报告 / 仅层级大纲树）；
 * 2. **OPML 2.0 标准 XML**（XMind、幕布、MindNode、WorkFlowy、FreeMind 原生通用格式，
 *    节点标题映射至 `text`，节点摘要映射至 `_note` 属性）。
 */
object OutlineExporter {

    private val UNSAFE_FILENAME_REGEX = Regex("""[\\/:*?"<>|\r\n\t]+""")

    /** 生成跨平台安全文件名（去除非法路径字符并限制长度）。 */
    fun buildSafeFileName(
        bookTitle: String,
        reportTitle: String,
        extension: String,
    ): String {
        val cleanBook = UNSAFE_FILENAME_REGEX.replace(bookTitle.trim(), "_").take(32).ifBlank { "book" }
        val cleanReport = UNSAFE_FILENAME_REGEX.replace(reportTitle.trim(), "_").take(20)
        val ext = extension.trimStart('.')
        val stem = if (cleanReport.isNotBlank()) "${cleanBook}_${cleanReport}" else cleanBook
        return "${stem}_mindmap.$ext"
    }

    /**
     * 导出为结构化 Markdown 文档。
     *
     * @param includeFullSections `true` 导出完整分析报告（含全书总结、模块、大纲树、逐章摘要）；
     *                            `false` 仅导出层级大纲树（便于快速粘贴进笔记工具）。
     */
    fun toMarkdown(
        decomposition: BookDecomposition,
        bookTitle: String = "",
        author: String = "",
        includeFullSections: Boolean = true,
    ): String = buildString {
        val effectiveTitle = bookTitle.trim().ifBlank { decomposition.outline?.title.orEmpty().ifBlank { "AI 拆书大纲" } }
        val modalityLabel = BookModality.fromKey(decomposition.modality).label
        val typeLabel = BookModalityRouter.bookTypeLabel(decomposition.bookType)
        val tierLabel = DecomposePrompts.tierLabel(decomposition.tier)

        appendLine("# $effectiveTitle")
        appendLine()
        val metaParts = buildList {
            if (author.isNotBlank()) add("作者：$author")
            add("模态：$modalityLabel")
            add("书类：$typeLabel")
            add("档位：$tierLabel")
            if (decomposition.reportTitle.isNotBlank()) add("报告：${decomposition.reportTitle}")
        }
        appendLine("> ${metaParts.joinToString(" · ")}")
        if (decomposition.focusPrompt.isNotBlank()) {
            appendLine("> 定向视角：${decomposition.focusPrompt}")
        }
        decomposition.verification?.let { v ->
            appendLine("> 事实校验：覆盖 ${v.coveredChapters}/${v.totalChapters} 章 · 实体账本 ${v.ledgerEntityCount} 条" +
                if (v.totalQuotesSalvaged > 0) " · 实证原句 ${v.verifiedQuoteCount}/${v.totalQuotesSalvaged}" else "")
        }
        appendLine()

        if (includeFullSections && decomposition.bookSummary.isNotBlank()) {
            appendLine("## 全书总结")
            appendLine()
            appendLine(decomposition.bookSummary.trim())
            appendLine()
        }

        // 层级大纲树
        val outline = resolveEffectiveOutline(decomposition, effectiveTitle)
        if (outline.children.isNotEmpty() || outline.summary.isNotBlank()) {
            appendLine("## 结构大纲树")
            appendLine()
            if (outline.summary.isNotBlank()) {
                appendLine("> ${outline.summary.trim()}")
                appendLine()
            }
            outline.children.forEach { child ->
                appendOutlineMarkdown(this, child, depth = 0)
            }
            appendLine()
        }

        if (includeFullSections) {
            val moduleTitles = DecomposePrompts.deepModules(decomposition.bookType, decomposition.modality)
                .associateBy { it.key }
            val sections = listOf(
                "characters" to decomposition.characters,
                "timeline" to decomposition.timeline,
                "quotes" to decomposition.quotes,
                "characterBios" to decomposition.characterBios,
                "worldSetting" to decomposition.worldSetting,
                "extendedReading" to decomposition.extendedReading,
            )
            for ((key, body) in sections) {
                if (body.isBlank()) continue
                val title = moduleTitles[key]?.title ?: key
                appendLine("## $title")
                appendLine()
                appendLine(body.trim())
                appendLine()
            }

            if (decomposition.chapters.isNotEmpty()) {
                appendLine("## 逐章摘要")
                appendLine()
                for (ch in decomposition.chapters) {
                    appendLine("### ${ch.title}")
                    appendLine(ch.summary.trim())
                    if (ch.events.isNotBlank()) appendLine("- **关键事件**：${ch.events.trim()}")
                    if (ch.characters.isNotBlank()) appendLine("- **实体/概念**：${ch.characters.trim()}")
                    appendLine()
                }
            }
        }
    }.trimEnd() + "\n"

    private fun appendOutlineMarkdown(sb: StringBuilder, node: OutlineNode, depth: Int) {
        val indent = "  ".repeat(depth)
        val title = node.title.trim().ifBlank { "未命名节点" }
        val summary = node.summary.trim().replace('\n', ' ')
        if (depth == 0 && node.children.isNotEmpty()) {
            sb.appendLine("### $title")
            if (summary.isNotBlank()) sb.appendLine("> $summary")
            sb.appendLine()
            node.children.forEach { child -> appendOutlineMarkdown(sb, child, depth = 0 + 1) }
            sb.appendLine()
        } else {
            val bulletIndent = if (depth > 0) "  ".repeat(depth - 1) else indent
            if (summary.isNotBlank()) {
                sb.appendLine("$bulletIndent- **$title**：$summary")
            } else {
                sb.appendLine("$bulletIndent- **$title**")
            }
            node.children.forEach { child -> appendOutlineMarkdown(sb, child, depth + 1) }
        }
    }

    /**
     * 导出为 OPML 2.0 XML（XMind / 幕布 / MindNode 通用标准格式）。
     */
    fun toOpml(
        outline: OutlineNode,
        bookTitle: String = "",
        author: String = "",
    ): String = buildString {
        val docTitle = bookTitle.trim().ifBlank { outline.title.ifBlank { "全书思维导图" } }
        appendLine("""<?xml version="1.0" encoding="UTF-8"?>""")
        appendLine("""<opml version="2.0">""")
        appendLine("  <head>")
        appendLine("    <title>${escapeXml(docTitle)}</title>")
        if (author.isNotBlank()) {
            appendLine("    <ownerName>${escapeXml(author.trim())}</ownerName>")
        }
        appendLine("    <docs>https://opml.org/spec2.opml</docs>")
        appendLine("  </head>")
        appendLine("  <body>")
        appendOpmlNode(this, outline, indentLevel = 2)
        appendLine("  </body>")
        appendLine("</opml>")
    }

    private fun appendOpmlNode(sb: StringBuilder, node: OutlineNode, indentLevel: Int) {
        val indent = "  ".repeat(indentLevel)
        val textAttr = escapeXml(node.title.trim().ifBlank { "未命名" })
        val noteTrimmed = node.summary.trim()
        val noteAttr = if (noteTrimmed.isNotEmpty()) """ _note="${escapeXml(noteTrimmed)}"""" else ""
        if (node.children.isEmpty()) {
            sb.appendLine("""$indent<outline text="$textAttr"$noteAttr />""")
        } else {
            sb.appendLine("""$indent<outline text="$textAttr"$noteAttr>""")
            for (child in node.children) {
                appendOpmlNode(sb, child, indentLevel + 1)
            }
            sb.appendLine("$indent</outline>")
        }
    }

    /** 确保无论旧版还是新版拆书数据，都能解析出可用的大纲树根节点。 */
    fun resolveEffectiveOutline(
        decomposition: BookDecomposition,
        bookTitle: String = "",
    ): OutlineNode {
        val existing = decomposition.outline
        if (existing != null && existing.children.isNotEmpty()) {
            return existing
        }
        val rootTitle = bookTitle.trim().takeIf { it.isNotBlank() }?.let { "《$it》全书大纲" } ?: "全书大纲"
        return OutlineNode(
            title = rootTitle,
            summary = decomposition.bookSummary.trim().take(160),
            children = decomposition.chapters.map { ch ->
                OutlineNode(
                    title = ch.title,
                    summary = ch.summary.trim().take(120),
                )
            },
        )
    }

    internal fun escapeXml(raw: String): String = buildString(raw.length + 8) {
        for (ch in raw) {
            when (ch) {
                '&' -> append("&amp;")
                '<' -> append("&lt;")
                '>' -> append("&gt;")
                '"' -> append("&quot;")
                '\'' -> append("&apos;")
                '\n' -> append("&#10;")
                '\r' -> Unit
                else -> append(ch)
            }
        }
    }
}
