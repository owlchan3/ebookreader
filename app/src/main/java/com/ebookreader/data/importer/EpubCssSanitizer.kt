package com.ebookreader.data.importer

/**
 * EPUB 排版 CSS 兼容性修复器（纯 JVM，无 Android 依赖）：
 *
 * 修复在 Readium CSS 下常见的一类封面/卷首扉页显示异常（例如多看/Sigil 排版的《李贺诗集》卷首页）：
 * - 原书通过外联 CSS 或内联 `<style>` 给 `body` / `body.head` 设置全屏 `background-image` + `background-size: cover`，
 *   但未显式给 `body` 设高度，且内部标题带有较大 `margin-top`（如 `h1.head { margin: 45% 11% auto auto; }`）；
 * - 在 Readium 分页容器下，`body` 高度塌陷为仅包裹标题文字的高度，同时子元素 `margin-top` 向上外边距塌陷出 `body`，
 *   导致整页水墨背景图被截断成细条或被顶出第一页。
 *
 * 修复策略（通用、幂等，不影响多页正文与普通章节）：
 * - 对含 `background-image`/`background: ... url(...)` 且未显式声明 `height`/`min-height` 的 `body` 规则，
 *   补齐 `min-height: 100%; display: flow-root; box-sizing: border-box;`（防高度塌陷 + 建立 BFC 阻止子元素 `margin-top` 塌陷，
 *   同时用 `min-height` 而非固定 `height` 避免截断多页正文）；
 * - 同步补充滚动模式兜底规则 `:root[style*="readium-scroll-on"] <selector> { min-height: 100vh; }`。
 */
internal object EpubCssSanitizer {

    private const val SCROLL_MODE_PREFIX = """:root[style*="readium-scroll-on"]"""

    private const val INLINE_BODY_BG_MARKER = "/*ebr-body-bg-fix*/"

    private val BG_URL_REGEX = Regex(
        """background(?:-image)?\s*:[^;]*url\s*\(""",
        RegexOption.IGNORE_CASE,
    )

    private val EXPLICIT_HEIGHT_REGEX = Regex(
        """(?:^|[;\s])(?:min-)?height\s*:""",
        RegexOption.IGNORE_CASE,
    )

    private val BODY_SUBJECT_SELECTOR_REGEX = Regex(
        """(?:^|[\s>+~])body(?:[.#:\[][^\s>+~]*)?$""",
        RegexOption.IGNORE_CASE,
    )

    private val INLINE_BODY_BG_TAG_REGEX = Regex(
        """<body\b[^>]*\bstyle\s*=\s*["'][^"']*background(?:-image)?\s*:[^"']*url\s*\([^"']*["'][^>]*>""",
        RegexOption.IGNORE_CASE,
    )

    private val STYLE_BLOCK_REGEX = Regex(
        """(<style\b[^>]*>)([\s\S]*?)(</style\s*>)""",
        RegexOption.IGNORE_CASE,
    )

    /** 修复 CSS 文本中所有带背景图但未定高的 `body` 选择器规则；幂等。 */
    fun fixBodyBackgroundImageCss(css: String): String {
        if (!BG_URL_REGEX.containsMatchIn(css)) return css
        if (!css.contains("body", ignoreCase = true)) return css

        val out = StringBuilder(css.length + 128)
        val scrollFallbackSelectors = LinkedHashSet<String>()
        var changed = false

        var i = 0
        val n = css.length
        while (i < n) {
            // 原样保留注释
            if (i + 1 < n && css[i] == '/' && css[i + 1] == '*') {
                val end = css.indexOf("*/", i + 2)
                if (end < 0) {
                    out.append(css, i, n)
                    break
                }
                out.append(css, i, end + 2)
                i = end + 2
                continue
            }

            // 跳过顶层空白
            if (css[i].isWhitespace()) {
                out.append(css[i])
                i++
                continue
            }

            // 读取选择器或 at-rule 头部，直到 `{` 或 `;`
            val headerStart = i
            var quote: Char? = null
            while (i < n) {
                val ch = css[i]
                if (quote != null) {
                    if (ch == '\\' && i + 1 < n) {
                        i += 2
                        continue
                    }
                    if (ch == quote) quote = null
                } else {
                    if (ch == '"' || ch == '\'') {
                        quote = ch
                    } else if (ch == '/' && i + 1 < n && css[i + 1] == '*') {
                        val end = css.indexOf("*/", i + 2)
                        i = if (end < 0) n else end + 2
                        continue
                    } else if (ch == '{' || ch == ';') {
                        break
                    }
                }
                i++
            }
            if (i >= n) {
                out.append(css, headerStart, n)
                break
            }
            if (css[i] == ';') {
                out.append(css, headerStart, i + 1)
                i++
                continue
            }

            // 此时 css[i] == '{'，配平读取完整块体
            val header = css.substring(headerStart, i)
            val bodyStart = i + 1
            val blockEnd = findMatchingBrace(css, i)
            if (blockEnd < 0) {
                out.append(css, headerStart, n)
                break
            }
            val blockContent = css.substring(bodyStart, blockEnd)
            val trimmedHeader = stripCssComments(header).trim()

            if (trimmedHeader.startsWith("@")) {
                // @media / @supports 内部递归处理；@font-face / @keyframes 原样保留
                val isConditionalGroup = trimmedHeader.startsWith("@media", ignoreCase = true) ||
                    trimmedHeader.startsWith("@supports", ignoreCase = true)
                if (isConditionalGroup) {
                    val fixedInner = fixBodyBackgroundImageCss(blockContent)
                    if (fixedInner != blockContent) changed = true
                    out.append(header).append('{').append(fixedInner).append('}')
                } else {
                    out.append(css, headerStart, blockEnd + 1)
                }
            } else {
                val matchingBodySelectors = extractMatchingBodySelectors(trimmedHeader)
                val needsFix = matchingBodySelectors.isNotEmpty() &&
                    BG_URL_REGEX.containsMatchIn(blockContent) &&
                    !EXPLICIT_HEIGHT_REGEX.containsMatchIn(blockContent)

                if (needsFix) {
                    val trimmedBody = blockContent.trimEnd()
                    val needsSemicolon = trimmedBody.isNotEmpty() && !trimmedBody.endsWith(';')
                    val trailingWs = blockContent.substring(trimmedBody.length)
                    out.append(header).append('{')
                        .append(trimmedBody)
                        .append(if (needsSemicolon) ";" else "")
                        .append("\n  min-height: 100%;\n  display: flow-root;\n  box-sizing: border-box;")
                        .append(trailingWs)
                        .append('}')
                    changed = true
                    for (sel in matchingBodySelectors) {
                        if (!sel.contains("readium-scroll-on", ignoreCase = true)) {
                            scrollFallbackSelectors.add(sel)
                        }
                    }
                } else {
                    out.append(css, headerStart, blockEnd + 1)
                }
            }
            i = blockEnd + 1
        }

        if (scrollFallbackSelectors.isNotEmpty()) {
            val extra = StringBuilder()
            for (sel in scrollFallbackSelectors) {
                val rule = "$SCROLL_MODE_PREFIX $sel { min-height: 100vh; }"
                if (!css.contains(rule)) {
                    extra.append('\n').append(rule)
                }
            }
            if (extra.isNotEmpty()) {
                out.append(extra)
                changed = true
            }
        }

        return if (changed) out.toString() else css
    }

    /** 修复单个 XHTML/HTML 内的 `<style>` 与行内 `<body style="background-image: ...">`。 */
    fun fixInlineBodyBackgroundHtml(html: String): String {
        var result = html
        if (result.contains("<style", ignoreCase = true)) {
            result = STYLE_BLOCK_REGEX.replace(result) { m ->
                val fixed = fixBodyBackgroundImageCss(m.groupValues[2])
                if (fixed == m.groupValues[2]) m.value else "${m.groupValues[1]}$fixed${m.groupValues[3]}"
            }
        }
        if (INLINE_BODY_BG_TAG_REGEX.containsMatchIn(result) && !result.contains(INLINE_BODY_BG_MARKER)) {
            val headTag = Regex("""<head[^>]*>""", RegexOption.IGNORE_CASE).find(result)
            if (headTag != null) {
                val css = "$INLINE_BODY_BG_MARKER html{height:100%}body{min-height:100%;display:flow-root;box-sizing:border-box;margin:0;padding:0}$SCROLL_MODE_PREFIX body{min-height:100vh}"
                val insertAt = headTag.range.last + 1
                result = result.substring(0, insertAt) + "<style>$css</style>" + result.substring(insertAt)
            }
        }
        return result
    }

    private fun extractMatchingBodySelectors(selectorList: String): List<String> {
        if (selectorList.isEmpty()) return emptyList()
        return selectorList.split(',')
            .map { it.trim() }
            .filter { sel -> sel.isNotEmpty() && BODY_SUBJECT_SELECTOR_REGEX.containsMatchIn(sel) }
    }

    private fun findMatchingBrace(css: String, openBraceIdx: Int): Int {
        var depth = 0
        var quote: Char? = null
        var i = openBraceIdx
        val n = css.length
        while (i < n) {
            val ch = css[i]
            if (quote != null) {
                if (ch == '\\' && i + 1 < n) {
                    i += 2
                    continue
                }
                if (ch == quote) quote = null
            } else {
                when {
                    ch == '"' || ch == '\'' -> quote = ch
                    ch == '/' && i + 1 < n && css[i + 1] == '*' -> {
                        val end = css.indexOf("*/", i + 2)
                        i = if (end < 0) n else end + 2
                        continue
                    }
                    ch == '{' -> depth++
                    ch == '}' -> {
                        depth--
                        if (depth == 0) return i
                    }
                }
            }
            i++
        }
        return -1
    }

    private fun stripCssComments(s: String): String {
        if (!s.contains("/*")) return s
        return s.replace(Regex("""/\*[\s\S]*?\*/"""), " ")
    }
}
