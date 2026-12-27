package com.ebookreader.ui.chat

import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle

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

/**
 * 轻量 markdown 渲染：把 AI 答案里的 `**加粗**`、`*斜体*`、`` `代码` ``、
 * `# / ## / ### 标题`、`- 列表` 转成 AnnotatedString，其余按原样输出。
 * 刻意只做最常见标记，避免引入完整 markdown 库；未闭合的标记按普通文本处理（流式截断容错）。
 */
internal fun parseMarkdown(text: String): AnnotatedString = buildAnnotatedString {
    val lines = text.split('\n')
    for ((idx, rawLine) in lines.withIndex()) {
        if (idx > 0) append('\n')
        val t = rawLine.trim()
        when {
            t.startsWith("### ") -> withStyle(SpanStyle(fontWeight = FontWeight.Bold)) {
                appendInlineMarkdown(t.removePrefix("### "))
            }
            t.startsWith("## ") -> withStyle(SpanStyle(fontWeight = FontWeight.Bold)) {
                appendInlineMarkdown(t.removePrefix("## "))
            }
            t.startsWith("# ") -> withStyle(SpanStyle(fontWeight = FontWeight.Bold)) {
                appendInlineMarkdown(t.removePrefix("# "))
            }
            t.startsWith("- ") || t.startsWith("* ") -> {
                append("• ")
                appendInlineMarkdown(t.drop(2))
            }
            else -> appendInlineMarkdown(rawLine)
        }
    }
}

private fun AnnotatedString.Builder.appendInlineMarkdown(s: String) {
    var i = 0
    while (i < s.length) {
        when {
            s.startsWith("**", i) -> {
                val end = s.indexOf("**", i + 2)
                if (end > i + 2) {
                    withStyle(SpanStyle(fontWeight = FontWeight.Bold)) {
                        append(s.substring(i + 2, end))
                    }
                    i = end + 2
                } else {
                    append("**"); i += 2
                }
            }
            s[i] == '`' -> {
                val end = s.indexOf('`', i + 1)
                if (end > i + 1) {
                    withStyle(SpanStyle(fontFamily = FontFamily.Monospace)) {
                        append(s.substring(i + 1, end))
                    }
                    i = end + 1
                } else {
                    append('`'); i++
                }
            }
            s[i] == '*' -> {
                val end = s.indexOf('*', i + 1)
                if (end > i + 1) {
                    withStyle(SpanStyle(fontStyle = FontStyle.Italic)) {
                        append(s.substring(i + 1, end))
                    }
                    i = end + 1
                } else {
                    append('*'); i++
                }
            }
            else -> { append(s[i]); i++ }
        }
    }
}
