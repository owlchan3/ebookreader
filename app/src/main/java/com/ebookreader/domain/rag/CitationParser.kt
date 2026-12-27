package com.ebookreader.domain.rag

import com.ebookreader.domain.model.BookChunk

data class CitationRef(
    val chapterTitle: String,
    val excerpt: String,
    val chunkIndex: Int,
    val bookId: Long,
)

data class CitationTarget(
    val label: String,
    val chapterTitle: String,
    val excerpt: String,
    val chunkIndex: Int? = null,
)

/**
 * 纯 Kotlin AI 引用解析、目录匹配与回答转批注格式化工具（无 Android / org.json 依赖）。
 */
object CitationParser {

    private val MARKDOWN_STRIP_REGEX = Regex("""[*`#>]+""")
    private val WHITESPACE_REGEX = Regex("""\s+""")
    private val SENTENCE_SPLIT_REGEX = Regex("""[。！？；\r\n]+""")
    private val EXPLICIT_REF_REGEX = Regex("""\[引用[:：]\s*([^\]]{1,40})\]""")
    private val BRACKET_TITLE_REGEX = Regex("""【([^】]{2,36})】""")
    private val CHAPTER_NUM_REGEX = Regex("""第([一二三四五六七八九十百千万零两0-9]+)([章节回卷篇])""")
    private val PUNCT_CLEAN_REGEX = Regex("""[·•:：,，。.、；;—\-_\s]+""")
    private val HEADING_PREFIX_REGEX = Regex("""(?m)^\s*#{1,6}\s+""")

    private val CHINESE_DIGITS = mapOf(
        '零' to 0, '〇' to 0,
        '一' to 1, '壹' to 1,
        '二' to 2, '两' to 2, '貳' to 2, '贰' to 2,
        '三' to 3, '叁' to 3,
        '四' to 4, '肆' to 4,
        '五' to 5, '伍' to 5,
        '六' to 6, '陆' to 6,
        '七' to 7, '柒' to 7,
        '八' to 8, '捌' to 8,
        '九' to 9, '玖' to 9,
    )

    private val CHINESE_UNITS = mapOf(
        '十' to 10, '拾' to 10,
        '百' to 100, '佰' to 100,
        '千' to 1000, '仟' to 1000,
        '万' to 10000,
    )

    /**
     * 从当前轮检索命中的分块提取主书可跳转引用列表，按 (chapterTitle, chunkIndex/2) 去重。
     */
    fun fromChunks(
        chunks: List<BookChunk>,
        primaryBookId: Long,
        maxRefs: Int = 8,
    ): List<CitationRef> {
        if (chunks.isEmpty() || maxRefs <= 0) return emptyList()
        val seen = HashSet<Pair<String, Int>>()
        val refs = mutableListOf<CitationRef>()
        for (chunk in chunks) {
            if (chunk.bookId != primaryBookId) continue
            val ch = chunk.chapterTitle.trim()
            val key = ch to (chunk.chunkIndex / 2)
            if (!seen.add(key)) continue
            val excerpt = extractSearchNeedle(chunk.content)
            if (ch.isBlank() && excerpt.isBlank()) continue
            refs.add(
                CitationRef(
                    chapterTitle = ch,
                    excerpt = excerpt,
                    chunkIndex = chunk.chunkIndex,
                    bookId = chunk.bookId,
                )
            )
            if (refs.size >= maxRefs) break
        }
        return refs
    }

    /**
     * 提取用于 Readium `publication.search(...)` 精准定位的干净短句。
     */
    fun extractSearchNeedle(text: String, maxLen: Int = 24): String {
        if (maxLen <= 0 || text.isBlank()) return ""
        val cleaned = text
            .replace(MARKDOWN_STRIP_REGEX, "")
            .replace(WHITESPACE_REGEX, " ")
            .trim()
        if (cleaned.isEmpty()) return ""

        val clauses = cleaned.split(SENTENCE_SPLIT_REGEX)
            .map { it.trim().trim('「', '」', '『', '』', '“', '”', '"', '(', ')', '（', '）') }
            .filter { it.isNotEmpty() }

        val preferred = clauses.firstOrNull { it.length >= 8 }
        if (preferred != null) {
            return preferred.take(maxLen).trim()
        }
        return cleaned.take(maxLen).trim()
    }

    /**
     * 从 AI 回答文本 + 目录标题 + 检索来源块中提取可点击的原文跳转胶囊。
     */
    fun extractCitations(
        answerText: String,
        tocTitles: List<String>,
        retrievedRefs: List<CitationRef> = emptyList(),
        maxTargets: Int = 6,
    ): List<CitationTarget> {
        if (maxTargets <= 0) return emptyList()
        val tocPairs = tocTitles.map { it to it }
        val targets = LinkedHashMap<String, CitationTarget>()

        fun findMatchingRef(chapterTitle: String): CitationRef? {
            if (retrievedRefs.isEmpty()) return null
            val targetKey = extractCanonicalChapterKey(chapterTitle)
            val normTarget = normalize(chapterTitle)
            return retrievedRefs.firstOrNull { ref ->
                ref.chapterTitle.isNotBlank() && (
                    ref.chapterTitle.trim() == chapterTitle.trim() ||
                        normalize(ref.chapterTitle) == normTarget ||
                        (targetKey != null && extractCanonicalChapterKey(ref.chapterTitle) == targetKey) ||
                        ref.chapterTitle.contains(chapterTitle) ||
                        chapterTitle.contains(ref.chapterTitle)
                    )
            }
        }

        fun addCandidate(rawTitle: String, fallbackExcerpt: String = "", fallbackChunkIdx: Int? = null) {
            val cleaned = rawTitle.trim().trim('《', '》', '「', '」', '【', '】', ' ')
            if (cleaned.length < 2) return
            val matchedToc = matchTocTitle(cleaned, tocPairs) ?: cleaned
            val dedupKey = extractCanonicalChapterKey(matchedToc) ?: normalize(matchedToc)
            val matchedRef = findMatchingRef(matchedToc)
            val excerpt = matchedRef?.excerpt?.ifBlank { fallbackExcerpt } ?: fallbackExcerpt
            val chunkIdx = matchedRef?.chunkIndex ?: fallbackChunkIdx
            val label = matchedToc.take(14).let { if (matchedToc.length > 14) "$it…" else it }

            val existing = targets[dedupKey]
            if (existing == null) {
                if (targets.size < maxTargets) {
                    targets[dedupKey] = CitationTarget(
                        label = label,
                        chapterTitle = matchedToc,
                        excerpt = excerpt,
                        chunkIndex = chunkIdx,
                    )
                }
            } else if (existing.excerpt.isBlank() && excerpt.isNotBlank()) {
                targets[dedupKey] = existing.copy(excerpt = excerpt, chunkIndex = chunkIdx ?: existing.chunkIndex)
            }
        }

        // 1. 显式 [引用: xxx]
        EXPLICIT_REF_REGEX.findAll(answerText).forEach { m ->
            addCandidate(m.groupValues[1])
        }

        // 2. 【xxx】中符合章节号或真实目录的引用
        BRACKET_TITLE_REGEX.findAll(answerText).forEach { m ->
            val inner = m.groupValues[1].trim()
            if (CHAPTER_NUM_REGEX.containsMatchIn(inner) || matchTocTitle(inner, tocPairs) != null) {
                addCandidate(inner)
            }
        }

        // 3. 正文中的中文/数字章节号（第X章/回/节/卷/篇）
        CHAPTER_NUM_REGEX.findAll(answerText).forEach { m ->
            addCandidate(m.value)
        }

        // 4. 古籍/非虚构目录标题直匹配（例如「项羽本纪」「官渡之战」）
        if (targets.size < maxTargets) {
            for (title in tocTitles) {
                if (targets.size >= maxTargets) break
                val t = title.trim()
                if (t.length >= 3 && answerText.contains(t)) {
                    addCandidate(t)
                }
            }
        }

        // 5. 兜底补入检索来源块（即使 AI 改述未写章号也能一键跳回原文依据）
        if (targets.size < maxTargets) {
            for (ref in retrievedRefs) {
                if (targets.size >= maxTargets) break
                val labelSource = ref.chapterTitle.ifBlank { "原文片段 #${ref.chunkIndex + 1}" }
                addCandidate(labelSource, fallbackExcerpt = ref.excerpt, fallbackChunkIdx = ref.chunkIndex)
            }
        }

        return targets.values.toList()
    }

    /**
     * 将引用章节标题匹配到真实目录项 href（支持精确、归一化、中英文数字章节号等价、子串）。
     */
    fun matchTocHref(
        targetChapterTitle: String,
        tocEntries: List<Pair<String, String>>,
    ): String? {
        val idx = matchTocIndex(targetChapterTitle, tocEntries.map { it.first }) ?: return null
        return tocEntries[idx].second
    }

    private fun matchTocTitle(
        targetChapterTitle: String,
        tocEntries: List<Pair<String, String>>,
    ): String? {
        val idx = matchTocIndex(targetChapterTitle, tocEntries.map { it.first }) ?: return null
        return tocEntries[idx].first
    }

    private fun matchTocIndex(targetChapterTitle: String, tocTitles: List<String>): Int? {
        val target = targetChapterTitle.trim()
        if (target.isEmpty() || tocTitles.isEmpty()) return null

        // 1. 精确匹配
        val exact = tocTitles.indexOfFirst { it.trim() == target }
        if (exact >= 0) return exact

        // 2. 归一化空白与标点后匹配
        val normTarget = normalize(target)
        val normIdx = tocTitles.indexOfFirst { normalize(it) == normTarget }
        if (normIdx >= 0) return normIdx

        // 3. 中/阿拉伯数字章节号等价匹配（如 "第15章" ↔ "第十五章 血色试炼"）
        val targetKey = extractCanonicalChapterKey(target)
        if (targetKey != null) {
            val keyIdx = tocTitles.indexOfFirst { extractCanonicalChapterKey(it) == targetKey }
            if (keyIdx >= 0) return keyIdx
        }

        // 4. 子串包含匹配（优先长度最接近的条目）
        return tocTitles.withIndex()
            .filter { (_, title) ->
                val t = title.trim()
                t.length >= 2 && (t.contains(target) || target.contains(t))
            }
            .minByOrNull { (_, title) -> kotlin.math.abs(title.length - target.length) }
            ?.index
    }

    internal fun extractCanonicalChapterKey(title: String): String? {
        val match = CHAPTER_NUM_REGEX.find(title) ?: return null
        val numToken = match.groupValues[1]
        val unit = match.groupValues[2]
        val num = numToken.toIntOrNull() ?: parseChineseNumeral(numToken) ?: return null
        return "第$num$unit"
    }

    private fun parseChineseNumeral(raw: String): Int? {
        if (raw.isEmpty()) return null
        var total = 0
        var section = 0
        var current = 0
        var seenAny = false

        for (ch in raw) {
            val digit = CHINESE_DIGITS[ch]
            if (digit != null) {
                current = digit
                seenAny = true
                continue
            }
            val unit = CHINESE_UNITS[ch]
            if (unit != null) {
                seenAny = true
                if (unit == 10000) {
                    section = (section + current).coerceAtLeast(1)
                    total += section * unit
                    section = 0
                    current = 0
                } else {
                    val mult = if (current == 0 && unit == 10) 1 else current
                    section += mult * unit
                    current = 0
                }
                continue
            }
            return null
        }
        if (!seenAny) return null
        val value = total + section + current
        return value.takeIf { it > 0 }
    }

    /**
     * 将 AI 回答格式化为适合写入 `AnnotationEntity.note` 的批注文本：
     * 剥离 `[思考过程]...[正文]` 包裹与多余 Markdown 井号，幂等添加 `【AI 陪读】` 前缀并限制长度。
     */
    fun formatAiAnnotationNote(answerText: String, maxChars: Int = 1500): String {
        val reasoningMarker = "[思考过程]"
        val answerMarker = "[正文]"
        val body = run {
            val rStart = answerText.indexOf(reasoningMarker)
            val aStart = answerText.indexOf(answerMarker)
            if (rStart >= 0 && aStart > rStart) {
                answerText.substring(aStart + answerMarker.length)
            } else {
                answerText
            }
        }
            .replace(HEADING_PREFIX_REGEX, "")
            .trim()

        if (body.isEmpty()) return ""
        val prefix = "【AI 陪读】"
        val combined = if (body.startsWith(prefix)) body else "$prefix\n$body"
        if (maxChars <= 0) return ""
        return if (combined.length <= maxChars) combined else combined.take(maxChars).trimEnd() + "…"
    }

    private fun normalize(s: String): String =
        s.trim().replace(PUNCT_CLEAN_REGEX, "").lowercase()
}
