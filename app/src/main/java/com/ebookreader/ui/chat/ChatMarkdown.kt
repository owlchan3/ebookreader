package com.ebookreader.ui.chat

import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withStyle
import com.ebookreader.ui.decompose.EditorialMarkdownParser

/** Parses stored message content to separate reasoning from answer body. */
internal data class ParsedMessage(val reasoning: String, val answer: String)

internal fun parseStoredMessage(content: String): ParsedMessage {
    val reasoningMarker = "[思考过程]"
    val answerMarker = "[正文]"
    val rStart = content.indexOf(reasoningMarker)
    val aStart = content.indexOf(answerMarker)
    if (rStart >= 0 && aStart > rStart) {
        val reasoning = content.substring(rStart + reasoningMarker.length, aStart).trim()
        val answer = content.substring(aStart + answerMarker.length).trim()
        return ParsedMessage(reasoning, answer)
    }
    return ParsedMessage("", content)
}

private val CHAT_HEADING_REGEX = Regex("""^\s*(#{1,6})\s+(.+?)\s*#*\s*$""")
private val CHAT_ORDERED_REGEX = Regex("""^(\s*\d{1,3}[.、)])\s+(.+)$""")

internal fun parseMarkdown(text: String): AnnotatedString = buildAnnotatedString {
    val lines = text.split('\n')
    for ((idx, rawLine) in lines.withIndex()) {
        if (idx > 0) append('\n')
        val t = rawLine.trim()
        val heading = CHAT_HEADING_REGEX.find(rawLine)
        val ordered = if (heading == null) CHAT_ORDERED_REGEX.find(t) else null
        when {
            heading != null -> withStyle(SpanStyle(fontWeight = FontWeight.Bold)) {
                appendInlineTokens(EditorialMarkdownParser.parseInline(heading.groupValues[2].trim()))
            }
            t.startsWith("- ") || t.startsWith("* ") || t.startsWith("+ ") -> {
                append("• ")
                appendInlineTokens(EditorialMarkdownParser.parseInline(t.drop(2)))
            }
            ordered != null -> {
                withStyle(SpanStyle(fontWeight = FontWeight.SemiBold)) {
                    append("${ordered.groupValues[1].trim()} ")
                }
                appendInlineTokens(EditorialMarkdownParser.parseInline(ordered.groupValues[2]))
            }
            t.startsWith("> ") || t == ">" -> withStyle(SpanStyle(fontStyle = FontStyle.Italic)) {
                append("▎ ")
                appendInlineTokens(EditorialMarkdownParser.parseInline(t.removePrefix(">").trimStart()))
            }
            else -> appendInlineTokens(EditorialMarkdownParser.parseInline(rawLine))
        }
    }
}

private fun AnnotatedString.Builder.appendInlineTokens(tokens: List<EditorialMarkdownParser.Inline>) {
    for (token in tokens) {
        when (token) {
            is EditorialMarkdownParser.Inline.Text -> append(token.value)
            is EditorialMarkdownParser.Inline.Bold -> withStyle(SpanStyle(fontWeight = FontWeight.Bold)) {
                appendInlineTokens(token.children)
            }
            is EditorialMarkdownParser.Inline.Italic -> withStyle(SpanStyle(fontStyle = FontStyle.Italic)) {
                appendInlineTokens(token.children)
            }
            is EditorialMarkdownParser.Inline.BoldItalic -> withStyle(
                SpanStyle(fontWeight = FontWeight.Bold, fontStyle = FontStyle.Italic)
            ) {
                appendInlineTokens(token.children)
            }
            is EditorialMarkdownParser.Inline.Code -> withStyle(SpanStyle(fontFamily = FontFamily.Monospace)) {
                append(token.value)
            }
            is EditorialMarkdownParser.Inline.Strike -> withStyle(
                SpanStyle(textDecoration = TextDecoration.LineThrough)
            ) {
                appendInlineTokens(token.children)
            }
            is EditorialMarkdownParser.Inline.Citation -> withStyle(SpanStyle(fontWeight = FontWeight.SemiBold)) {
                append("〔${token.label}〕")
            }
        }
    }
}
