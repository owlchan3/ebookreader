package com.ebookreader.ui.decompose

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ebookreader.ui.theme.EBookTheme

internal const val CITATION_TAG = "BOOK_CITATION_REF"

/**
 * 纯 Kotlin 书卷风 Markdown 解析器（兼容中文标点紧邻加粗、行内代码、表格与 `[§章节]` 出处引用）。
 */
object EditorialMarkdownParser {

    @Immutable
    sealed interface Block {
        data class Heading(val level: Int, val text: String) : Block
        data class Paragraph(val text: String) : Block
        data class BulletList(val items: List<ListItem>) : Block
        data class Quote(val lines: List<String>) : Block
        data class Table(val headers: List<String>, val rows: List<List<String>>) : Block
        data class Code(val lang: String, val content: String) : Block
        data object Rule : Block
    }

    @Immutable
    data class ListItem(
        val prefix: String,
        val indent: Int,
        val text: String,
        val numbered: Boolean,
    )

    @Immutable
    sealed interface Inline {
        data class Text(val value: String) : Inline
        data class Bold(val children: List<Inline>) : Inline
        data class Italic(val children: List<Inline>) : Inline
        data class BoldItalic(val children: List<Inline>) : Inline
        data class Code(val value: String) : Inline
        data class Strike(val children: List<Inline>) : Inline
        data class Citation(val rawRef: String, val label: String) : Inline
    }

    private val HEADING_RE = Regex("""^\s*(#{1,6})\s+(.+?)\s*#*\s*$""")
    private val RULE_RE = Regex("""^\s*(?:-\s*-\s*-[-\s]*|\*\s*\*\s*\*[\*\s]*|_\s*_\s*_[_\s]*)$""")
    private val UL_RE = Regex("""^(\s*)([-*+•])\s+(.+)$""")
    private val OL_RE = Regex("""^(\s*)(\d{1,3}[.、)])\s+(.+)$""")
    private val TABLE_SEP_RE = Regex("""^:?-{2,}:?$""")
    private val LINK_RE = Regex("""\[([^\]]+)]\([^)]+\)""")
    private val SPEECH_REF_RE = Regex("""[\[【]§[^\]】]{1,36}[\]】]""")

    fun parseBlocks(markdown: String): List<Block> {
        if (markdown.isBlank()) return emptyList()
        val lines = markdown.replace("\r\n", "\n").lines()
        val out = ArrayList<Block>()
        var i = 0

        while (i < lines.size) {
            val raw = lines[i]
            val t = raw.trim()
            if (t.isEmpty()) {
                i++
                continue
            }

            if (t.startsWith("```")) {
                val lang = t.removePrefix("```").trim()
                val buf = ArrayList<String>()
                i++
                while (i < lines.size && !lines[i].trim().startsWith("```")) {
                    buf.add(lines[i])
                    i++
                }
                if (i < lines.size) i++
                out.add(Block.Code(lang, buf.joinToString("\n").trimEnd()))
                continue
            }

            HEADING_RE.find(raw)?.let { m ->
                out.add(Block.Heading(m.groupValues[1].length.coerceIn(1, 4), m.groupValues[2].trim()))
                i++
                continue
            }

            if (RULE_RE.matches(t)) {
                out.add(Block.Rule)
                i++
                continue
            }

            if (t.contains('|') && i + 1 < lines.size && isTableSep(lines[i + 1])) {
                val headers = splitCells(t)
                if (headers.isNotEmpty()) {
                    i += 2
                    val rows = ArrayList<List<String>>()
                    while (i < lines.size) {
                        val rt = lines[i].trim()
                        if (rt.isEmpty() || !rt.contains('|')) break
                        if (!isTableSep(rt)) {
                            val cells = splitCells(rt)
                            if (cells.isNotEmpty()) {
                                rows.add(List(headers.size) { col -> cells.getOrElse(col) { "" } })
                            }
                        }
                        i++
                    }
                    out.add(Block.Table(headers, rows))
                    continue
                }
            }

            if (t.startsWith(">")) {
                val qLines = ArrayList<String>()
                while (i < lines.size && lines[i].trim().startsWith(">")) {
                    qLines.add(lines[i].trim().removePrefix(">").trimStart())
                    i++
                }
                out.add(Block.Quote(qLines))
                continue
            }

            if (UL_RE.containsMatchIn(raw) || OL_RE.containsMatchIn(raw)) {
                val items = ArrayList<ListItem>()
                while (i < lines.size) {
                    val cur = lines[i]
                    val ct = cur.trim()
                    if (ct.isEmpty()) {
                        val next = lines.getOrNull(i + 1)
                        if (next != null && (UL_RE.containsMatchIn(next) || OL_RE.containsMatchIn(next))) {
                            i++
                            continue
                        }
                        break
                    }
                    if (HEADING_RE.containsMatchIn(cur) || ct.startsWith("```") || ct.startsWith(">") || RULE_RE.matches(ct)) {
                        break
                    }
                    val u = UL_RE.find(cur)
                    val o = if (u == null) OL_RE.find(cur) else null
                    if (u != null) {
                        val ind = (u.groupValues[1].replace("\t", "  ").length / 2).coerceIn(0, 4)
                        items.add(ListItem("·", ind, u.groupValues[3].trim(), numbered = false))
                        i++
                    } else if (o != null) {
                        val ind = (o.groupValues[1].replace("\t", "  ").length / 2).coerceIn(0, 4)
                        items.add(ListItem(o.groupValues[2], ind, o.groupValues[3].trim(), numbered = true))
                        i++
                    } else if (items.isNotEmpty() && (cur.startsWith("  ") || cur.startsWith("\t"))) {
                        val last = items.removeAt(items.lastIndex)
                        items.add(last.copy(text = "${last.text}\n$ct"))
                        i++
                    } else {
                        break
                    }
                }
                if (items.isNotEmpty()) {
                    out.add(Block.BulletList(items))
                    continue
                }
            }

            val pLines = ArrayList<String>()
            while (i < lines.size) {
                val pl = lines[i]
                val pt = pl.trim()
                if (pt.isEmpty() ||
                    pt.startsWith("```") ||
                    pt.startsWith(">") ||
                    HEADING_RE.containsMatchIn(pl) ||
                    RULE_RE.matches(pt) ||
                    UL_RE.containsMatchIn(pl) ||
                    OL_RE.containsMatchIn(pl) ||
                    (pt.contains('|') && i + 1 < lines.size && isTableSep(lines[i + 1]))
                ) break
                pLines.add(pt)
                i++
            }
            if (pLines.isNotEmpty()) out.add(Block.Paragraph(pLines.joinToString("\n"))) else i++
        }
        return out
    }

    fun parseInline(raw: String): List<Inline> {
        if (raw.isEmpty()) return emptyList()
        val s = LINK_RE.replace(raw, "$1")
        val out = ArrayList<Inline>()
        val plain = StringBuilder()

        fun flush() {
            if (plain.isNotEmpty()) {
                out.add(Inline.Text(plain.toString()))
                plain.setLength(0)
            }
        }

        var i = 0
        while (i < s.length) {
            if (s[i] == '\\' && i + 1 < s.length && s[i + 1] in "*`~_\\[") {
                plain.append(s[i + 1])
                i += 2
                continue
            }

            // [§章节] 或 【§章节】
            if ((s[i] == '[' || s[i] == '【') && i + 2 < s.length && s[i + 1] == '§') {
                val endCh = if (s[i] == '[') ']' else '】'
                val close = s.indexOf(endCh, i + 2)
                if (close > i + 2 && close - (i + 2) <= 32) {
                    val ref = s.substring(i + 2, close).trim()
                    if (ref.isNotEmpty() && !ref.contains('\n')) {
                        flush()
                        val display = if (ref.length <= 14) "§$ref" else "§${ref.take(13)}…"
                        out.add(Inline.Citation(ref, display))
                        i = close + 1
                        continue
                    }
                }
            }

            if (s[i] == '`') {
                val close = s.indexOf('`', i + 1)
                if (close > i + 1) {
                    flush()
                    out.add(Inline.Code(s.substring(i + 1, close)))
                    i = close + 1
                    continue
                }
            }

            if (s.startsWith("***", i)) {
                val close = findStars(s, i + 3, 3)
                if (close > i + 3) {
                    val inner = s.substring(i + 3, close).trim()
                    if (inner.isNotEmpty()) {
                        flush()
                        out.add(Inline.BoldItalic(parseInline(inner)))
                        i = close + 3
                        continue
                    }
                }
            }

            if (s.startsWith("**", i)) {
                val close = findStars(s, i + 2, 2)
                if (close > i + 2) {
                    val inner = s.substring(i + 2, close).trim()
                    if (inner.isNotEmpty()) {
                        flush()
                        out.add(Inline.Bold(parseInline(inner)))
                        i = close + 2
                        continue
                    }
                }
            }

            if (s.startsWith("~~", i)) {
                val close = s.indexOf("~~", i + 2)
                if (close > i + 2) {
                    val inner = s.substring(i + 2, close)
                    if (inner.isNotBlank()) {
                        flush()
                        out.add(Inline.Strike(parseInline(inner)))
                        i = close + 2
                        continue
                    }
                }
            }

            if (s[i] == '*' && i + 1 < s.length && s[i + 1] != ' ' && s[i + 1] != '*') {
                val close = findSingleStar(s, i + 1)
                if (close > i + 1 && s[close - 1] != ' ') {
                    val inner = s.substring(i + 1, close)
                    if (inner.isNotBlank() && !inner.contains('\n')) {
                        flush()
                        out.add(Inline.Italic(parseInline(inner)))
                        i = close + 1
                        continue
                    }
                }
            }

            plain.append(s[i])
            i++
        }
        flush()
        return out
    }

    fun stripMarkup(raw: String): String {
        if (raw.isEmpty()) return ""
        val cleaned = raw.lineSequence().joinToString("\n") { line ->
            HEADING_RE.find(line)?.groupValues?.get(2)?.trim()
                ?: line.trimStart().removePrefix("> ").removePrefix(">")
        }
        val sb = StringBuilder(cleaned.length)
        fun walk(list: List<Inline>) {
            for (t in list) {
                when (t) {
                    is Inline.Text -> sb.append(t.value)
                    is Inline.Code -> sb.append(t.value)
                    is Inline.Bold -> walk(t.children)
                    is Inline.Italic -> walk(t.children)
                    is Inline.BoldItalic -> walk(t.children)
                    is Inline.Strike -> walk(t.children)
                    is Inline.Citation -> sb.append("〔").append(t.label).append("〕")
                }
            }
        }
        walk(parseInline(cleaned))
        return sb.toString()
    }

    fun stripForSpeech(raw: String): String =
        stripMarkup(SPEECH_REF_RE.replace(raw, "")).replace(Regex("""\s+"""), " ").trim()

    private fun findStars(s: String, from: Int, count: Int): Int {
        val pat = if (count == 3) "***" else "**"
        val idx = s.indexOf(pat, from)
        if (idx < 0) return -1
        if (count == 2 && idx + 2 < s.length && s[idx + 2] == '*') return idx + 1
        return idx
    }

    private fun findSingleStar(s: String, from: Int): Int {
        var i = from
        while (i < s.length) {
            if (s[i] == '*') {
                if (i + 1 < s.length && s[i + 1] == '*') {
                    val skip = findStars(s, i + 2, 2)
                    if (skip > i + 2) {
                        i = skip + 2
                        continue
                    }
                    return -1
                }
                return i
            }
            i++
        }
        return -1
    }

    private fun isTableSep(line: String): Boolean {
        val cells = splitCells(line.trim())
        return cells.isNotEmpty() && cells.all { TABLE_SEP_RE.matches(it) }
    }

    private fun splitCells(trimmed: String): List<String> {
        val core = trimmed.removePrefix("|").removeSuffix("|")
        return if (core.isBlank()) emptyList() else core.split('|').map { it.trim() }
    }
}

// ── 书卷风 Compose 渲染（严格复用 DesignTokens 颜色与字体梯度） ─────────────

@Composable
internal fun rememberEditorialAnnotatedString(text: String): AnnotatedString {
    val colors = EBookTheme.colors
    val tokens = remember(text) { EditorialMarkdownParser.parseInline(text) }
    val boldColor = colors.textPrimary
    val codeBg = colors.surfaceElevated
    val codeFg = colors.accent
    val refBg = colors.accentContainer.copy(alpha = 0.55f)
    val refFg = colors.accent
    return remember(tokens, boldColor, codeBg, codeFg, refBg, refFg) {
        buildAnnotatedString {
            appendTokens(tokens, boldColor, codeBg, codeFg, refBg, refFg)
        }
    }
}

private fun AnnotatedString.Builder.appendTokens(
    tokens: List<EditorialMarkdownParser.Inline>,
    boldColor: Color,
    codeBg: Color,
    codeFg: Color,
    refBg: Color,
    refFg: Color,
) {
    for (t in tokens) {
        when (t) {
            is EditorialMarkdownParser.Inline.Text -> append(t.value)
            is EditorialMarkdownParser.Inline.Bold -> withStyle(SpanStyle(fontWeight = FontWeight.SemiBold, color = boldColor)) {
                appendTokens(t.children, boldColor, codeBg, codeFg, refBg, refFg)
            }
            is EditorialMarkdownParser.Inline.Italic -> withStyle(SpanStyle(fontStyle = FontStyle.Italic)) {
                appendTokens(t.children, boldColor, codeBg, codeFg, refBg, refFg)
            }
            is EditorialMarkdownParser.Inline.BoldItalic -> withStyle(
                SpanStyle(fontWeight = FontWeight.SemiBold, fontStyle = FontStyle.Italic, color = boldColor)
            ) {
                appendTokens(t.children, boldColor, codeBg, codeFg, refBg, refFg)
            }
            is EditorialMarkdownParser.Inline.Code -> withStyle(
                SpanStyle(fontFamily = FontFamily.Monospace, background = codeBg, color = codeFg)
            ) {
                append(" ${t.value} ")
            }
            is EditorialMarkdownParser.Inline.Strike -> withStyle(SpanStyle(textDecoration = TextDecoration.LineThrough)) {
                appendTokens(t.children, boldColor, codeBg, codeFg, refBg, refFg)
            }
            is EditorialMarkdownParser.Inline.Citation -> {
                pushStringAnnotation(tag = CITATION_TAG, annotation = t.rawRef)
                withStyle(
                    SpanStyle(
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.Medium,
                        background = refBg,
                        color = refFg,
                    )
                ) {
                    append(" ${t.label} ")
                }
                pop()
            }
        }
    }
}

@Composable
private fun CitationAwareText(
    annotated: AnnotatedString,
    rawContext: String,
    fontSize: TextUnit,
    lineHeight: TextUnit,
    color: Color,
    fontFamily: FontFamily? = null,
    fontWeight: FontWeight? = null,
    onCitationTap: ((ref: String, context: String) -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    var layout by remember { mutableStateOf<TextLayoutResult?>(null) }
    val hasRefs = remember(annotated) {
        annotated.getStringAnnotations(CITATION_TAG, 0, annotated.length).isNotEmpty()
    }
    val latestCallback by rememberUpdatedState(onCitationTap)
    val latestAnnotated by rememberUpdatedState(annotated)
    val latestContext by rememberUpdatedState(rawContext)

    val gestureMod = if (onCitationTap != null && hasRefs) {
        Modifier.pointerInput(hasRefs) {
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false)
                val res = layout ?: return@awaitEachGesture
                val p = down.position
                if (p.x < 0f || p.y < 0f || p.x > res.size.width || p.y > res.size.height) return@awaitEachGesture
                val idx = res.getOffsetForPosition(p)
                val hit = latestAnnotated.getStringAnnotations(
                    tag = CITATION_TAG,
                    start = (idx - 1).coerceAtLeast(0),
                    end = (idx + 1).coerceAtMost(latestAnnotated.length),
                ).firstOrNull() ?: return@awaitEachGesture
                val up = waitForUpOrCancellation()
                if (up != null) {
                    up.consume()
                    latestCallback?.invoke(hit.item, latestContext)
                }
            }
        }
    } else Modifier

    Text(
        text = annotated,
        fontSize = fontSize,
        lineHeight = lineHeight,
        color = color,
        fontFamily = fontFamily,
        fontWeight = fontWeight,
        onTextLayout = { layout = it },
        modifier = modifier.then(gestureMod),
    )
}

@Composable
fun EditorialMarkdownView(
    markdown: String,
    modifier: Modifier = Modifier,
    fontSize: TextUnit = 15.sp,
    lineHeight: TextUnit = 24.sp,
    selectable: Boolean = true,
    onCitationTap: ((ref: String, context: String) -> Unit)? = null,
) {
    val blocks = remember(markdown) { EditorialMarkdownParser.parseBlocks(markdown) }
    val content: @Composable () -> Unit = {
        Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            blocks.forEach { block ->
                EditorialBlockItem(block, fontSize, lineHeight, onCitationTap)
            }
        }
    }
    if (selectable) SelectionContainer { content() } else content()
}

@Composable
private fun EditorialBlockItem(
    block: EditorialMarkdownParser.Block,
    fontSize: TextUnit,
    lineHeight: TextUnit,
    onCitationTap: ((String, String) -> Unit)?,
) {
    val colors = EBookTheme.colors
    when (block) {
        is EditorialMarkdownParser.Block.Heading -> {
            val size = when (block.level) {
                1 -> 17.5.sp
                2 -> 16.sp
                else -> 15.sp
            }
            val annotated = rememberEditorialAnnotatedString(block.text)
            CitationAwareText(
                annotated = annotated,
                rawContext = block.text,
                fontSize = size,
                lineHeight = (size.value + 7f).sp,
                color = colors.textPrimary,
                fontFamily = if (block.level <= 2) EBookTheme.typography.bookTitleFamily else EBookTheme.typography.uiFontFamily,
                fontWeight = FontWeight.SemiBold,
                onCitationTap = onCitationTap,
                modifier = Modifier.padding(top = 6.dp),
            )
        }

        is EditorialMarkdownParser.Block.Paragraph -> {
            val annotated = rememberEditorialAnnotatedString(block.text)
            CitationAwareText(
                annotated = annotated,
                rawContext = block.text,
                fontSize = fontSize,
                lineHeight = lineHeight,
                color = colors.textPrimary,
                onCitationTap = onCitationTap,
            )
        }

        is EditorialMarkdownParser.Block.BulletList -> {
            Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
                block.items.forEach { item ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = (item.indent * 14).dp),
                        verticalAlignment = Alignment.Top,
                    ) {
                        Text(
                            text = item.prefix,
                            fontSize = fontSize,
                            lineHeight = lineHeight,
                            color = colors.accent,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.widthIn(min = if (item.numbered) 22.dp else 14.dp),
                        )
                        Spacer(Modifier.width(4.dp))
                        val annotated = rememberEditorialAnnotatedString(item.text)
                        CitationAwareText(
                            annotated = annotated,
                            rawContext = item.text,
                            fontSize = fontSize,
                            lineHeight = lineHeight,
                            color = colors.textPrimary,
                            onCitationTap = onCitationTap,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }
        }

        is EditorialMarkdownParser.Block.Quote -> {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(IntrinsicSize.Min)
                    .padding(vertical = 2.dp),
            ) {
                Box(
                    modifier = Modifier
                        .width(2.5.dp)
                        .fillMaxHeight()
                        .background(colors.accent.copy(alpha = 0.65f)),
                )
                Spacer(Modifier.width(12.dp))
                val joined = block.lines.joinToString("\n")
                val annotated = rememberEditorialAnnotatedString(joined)
                CitationAwareText(
                    annotated = annotated,
                    rawContext = joined,
                    fontSize = (fontSize.value - 0.5f).sp,
                    lineHeight = (lineHeight.value - 1f).sp,
                    color = colors.textSecondary,
                    onCitationTap = onCitationTap,
                    modifier = Modifier.padding(vertical = 2.dp),
                )
            }
        }

        is EditorialMarkdownParser.Block.Table -> {
            EditorialTableView(block, onCitationTap)
        }

        is EditorialMarkdownParser.Block.Code -> {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(EBookTheme.radius.small))
                    .background(colors.surfaceElevated.copy(alpha = 0.55f))
                    .horizontalScroll(rememberScrollState())
                    .padding(12.dp),
            ) {
                Text(
                    text = block.content,
                    fontSize = 13.sp,
                    lineHeight = 19.5.sp,
                    fontFamily = FontFamily.Monospace,
                    color = colors.textPrimary,
                )
            }
        }

        EditorialMarkdownParser.Block.Rule -> {
            HorizontalDivider(
                thickness = 0.5.dp,
                color = colors.divider,
                modifier = Modifier.padding(vertical = 6.dp),
            )
        }
    }
}

@Composable
private fun EditorialTableView(
    table: EditorialMarkdownParser.Block.Table,
    onCitationTap: ((String, String) -> Unit)?,
) {
    val colors = EBookTheme.colors
    val cols = table.headers.size
    if (cols == 0) return

    val widths = remember(table) {
        List(cols) { c ->
            val len = maxOf(
                EditorialMarkdownParser.stripMarkup(table.headers[c]).length,
                table.rows.maxOfOrNull { r -> EditorialMarkdownParser.stripMarkup(r.getOrElse(c) { "" }).length } ?: 0,
            )
            when {
                len <= 6 -> 90.dp
                len <= 12 -> 136.dp
                len <= 24 -> 190.dp
                else -> 244.dp
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .clip(RoundedCornerShape(EBookTheme.radius.small))
            .border(0.6.dp, colors.divider, RoundedCornerShape(EBookTheme.radius.small)),
    ) {
        Row(modifier = Modifier.background(colors.surfaceElevated.copy(alpha = 0.65f))) {
            table.headers.forEachIndexed { i, h ->
                Text(
                    text = rememberEditorialAnnotatedString(h),
                    fontSize = 12.8.sp,
                    lineHeight = 18.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = colors.textPrimary,
                    modifier = Modifier.width(widths[i]).padding(horizontal = 10.dp, vertical = 8.dp),
                )
            }
        }
        HorizontalDivider(thickness = 0.6.dp, color = colors.divider)
        table.rows.forEachIndexed { rIdx, row ->
            Row(
                modifier = Modifier.background(
                    if (rIdx % 2 == 0) Color.Transparent else colors.surfacePrimary.copy(alpha = 0.65f)
                )
            ) {
                for (c in 0 until cols) {
                    val cell = row.getOrElse(c) { "" }
                    CitationAwareText(
                        annotated = rememberEditorialAnnotatedString(cell),
                        rawContext = cell,
                        fontSize = 12.8.sp,
                        lineHeight = 19.sp,
                        color = colors.textPrimary,
                        onCitationTap = onCitationTap,
                        modifier = Modifier.width(widths[c]).padding(horizontal = 10.dp, vertical = 7.dp),
                    )
                }
            }
            if (rIdx < table.rows.lastIndex) {
                HorizontalDivider(thickness = 0.5.dp, color = colors.divider)
            }
        }
    }
}
