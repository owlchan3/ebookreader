package com.ebookreader.domain.decompose

import com.ebookreader.domain.model.DecomposedChapter

/**
 * L2 动态打包 Map 规划器 + 超长章反向拆分器（纯 Kotlin）。
 *
 * 解决旧版两大致命缺陷：
 * 1. 旧版 1 章发 1 次请求，对 300–1000 章网文/史书极慢极贵 → 改为按 `12,000–16,000` 字动态打包相邻 4–6 短章；
 * 2. 旧版 `text.take(20000)` 硬截断丢弃超长章后半段正文 → 改为超长章沿自然段/句边界反向拆分为多段，
 *    Map 完成后自动合并回单章 `DecomposedChapter`，确保零正文丢失。
 */
object DynamicMapPacker {

    const val DEFAULT_MIN_PACK_CHARS = 12_000
    const val DEFAULT_MAX_PACK_CHARS = 16_000
    const val DEFAULT_MAX_CHAPTERS_PER_PACK = 6
    const val DEFAULT_SPLIT_PART_CHARS = 14_000

    data class RawChapterInput(
        val chapterIndex: Int,
        val title: String,
        val content: String,
    ) {
        val charCount: Int get() = content.length
    }

    /** 放入某个 Map 包的单个章节（或超长章的一个分段）。 */
    data class ChapterSegment(
        val chapterIndex: Int,
        val title: String,
        val partIndex: Int,      // 1-based，未拆分时为 1
        val partCount: Int,      // 总分段数，未拆分时为 1
        val content: String,
        val totalChapterChars: Int,
    ) {
        val isSplitPart: Boolean get() = partCount > 1
        val displayTag: String
            get() = if (isSplitPart) "$title（第 $partIndex/$partCount 段）" else title
    }

    /** 一次 LLM Map 调用对应的打包批次。 */
    data class MapPack(
        val packIndex: Int,
        val segments: List<ChapterSegment>,
        val totalChars: Int,
    ) {
        val label: String
            get() = when {
                segments.isEmpty() -> "空包"
                segments.size == 1 -> segments.first().displayTag
                else -> "${segments.first().title} … ${segments.last().title}（共${segments.size}章）"
            }
    }

    /**
     * 将全书章节序列规划为动态 Map 批次列表。
     *
     * 规则：
     * - 任意章节 `content.length > maxPackChars` 时，先按自然段/句界反向拆分为若干 `<= splitPartChars` 的分段，
     *   每个分段独立成包（或极短尾段可单独成包以保证清晰边界），绝不截断丢弃正文；
     * - 普通章节贪心装入当前包：只要加入后 `totalChars <= maxPackChars` 且 `segments.size < maxChaptersPerPack` 即合包；
     * - 若当前包已达到 `minPackChars` 或再加下一章会超出 `maxPackChars`，则封包开新包。
     */
    fun pack(
        chapters: List<RawChapterInput>,
        minPackChars: Int = DEFAULT_MIN_PACK_CHARS,
        maxPackChars: Int = DEFAULT_MAX_PACK_CHARS,
        maxChaptersPerPack: Int = DEFAULT_MAX_CHAPTERS_PER_PACK,
        splitPartChars: Int = DEFAULT_SPLIT_PART_CHARS,
    ): List<MapPack> {
        if (chapters.isEmpty()) return emptyList()
        val safeMax = maxPackChars.coerceAtLeast(1_000)
        val safeMin = minPackChars.coerceIn(500, safeMax)
        val safeMaxChapters = maxChaptersPerPack.coerceAtLeast(1)
        val safeSplitTarget = splitPartChars.coerceIn(1_000, safeMax)

        val packs = mutableListOf<MapPack>()
        val current = mutableListOf<ChapterSegment>()
        var currentChars = 0

        fun flushCurrent() {
            if (current.isNotEmpty()) {
                packs.add(MapPack(packs.size, current.toList(), currentChars))
                current.clear()
                currentChars = 0
            }
        }

        for (ch in chapters) {
            val normalizedContent = ch.content.trim()
            if (normalizedContent.length > safeMax) {
                // 超长章先结算前面的短章包，再反向拆分
                flushCurrent()
                val parts = splitLongChapter(normalizedContent, safeSplitTarget, safeMax)
                parts.forEachIndexed { idx, partText ->
                    val seg = ChapterSegment(
                        chapterIndex = ch.chapterIndex,
                        title = ch.title,
                        partIndex = idx + 1,
                        partCount = parts.size,
                        content = partText,
                        totalChapterChars = ch.charCount,
                    )
                    packs.add(MapPack(packs.size, listOf(seg), partText.length))
                }
            } else {
                val seg = ChapterSegment(
                    chapterIndex = ch.chapterIndex,
                    title = ch.title,
                    partIndex = 1,
                    partCount = 1,
                    content = normalizedContent,
                    totalChapterChars = ch.charCount,
                )
                val wouldExceedChars = current.isNotEmpty() && (currentChars + seg.content.length > safeMax)
                val wouldExceedCount = current.size >= safeMaxChapters
                val reachedSweetSpot = currentChars >= safeMin && (currentChars + seg.content.length > safeMax)
                if (wouldExceedChars || wouldExceedCount || reachedSweetSpot) {
                    flushCurrent()
                }
                current.add(seg)
                currentChars += seg.content.length
            }
        }
        flushCurrent()
        return packs
    }

    /**
     * 将超长正文沿段落换行或中文/英文句号边界拆分为多个完整片段，保证拼回后无正文丢失。
     */
    internal fun splitLongChapter(
        text: String,
        targetPartChars: Int = DEFAULT_SPLIT_PART_CHARS,
        hardMaxChars: Int = DEFAULT_MAX_PACK_CHARS,
    ): List<String> {
        if (text.length <= hardMaxChars) return listOf(text)
        val result = mutableListOf<String>()
        var pos = 0
        val len = text.length
        while (pos < len) {
            val remaining = len - pos
            if (remaining <= hardMaxChars) {
                val tail = text.substring(pos).trim()
                if (tail.isNotEmpty()) result.add(tail)
                break
            }
            val idealEnd = (pos + targetPartChars).coerceAtMost(len)
            val maxEnd = (pos + hardMaxChars).coerceAtMost(len)
            val minBreak = (pos + targetPartChars * 2 / 3).coerceAtMost(idealEnd)

            // 优先在 [minBreak, maxEnd] 内找段落换行，其次找句末标点
            var splitAt = findLastCharInRange(text, '\n', minBreak, maxEnd)
            if (splitAt < 0) {
                splitAt = findLastSentenceBreak(text, minBreak, maxEnd)
            }
            val cutEnd = if (splitAt >= minBreak) splitAt + 1 else idealEnd
            val piece = text.substring(pos, cutEnd).trim()
            if (piece.isNotEmpty()) result.add(piece)
            pos = cutEnd
        }
        return result
    }

    private fun findLastCharInRange(text: String, target: Char, from: Int, toExclusive: Int): Int {
        for (i in (toExclusive - 1) downTo from) {
            if (text[i] == target) return i
        }
        return -1
    }

    private fun findLastSentenceBreak(text: String, from: Int, toExclusive: Int): Int {
        for (i in (toExclusive - 1) downTo from) {
            val ch = text[i]
            if (ch == '。' || ch == '！' || ch == '？' || ch == '.' || ch == '!' || ch == '?') {
                return i
            }
        }
        return -1
    }

    /**
     * 将可能含超长章多段结果的 Map 输出合并回「每章一条」且按原书章节顺序排列的列表。
     */
    fun mergeSplitChapterResults(parts: List<DecomposedChapter>): List<DecomposedChapter> {
        if (parts.isEmpty()) return emptyList()
        val grouped = LinkedHashMap<Pair<Int, String>, MutableList<DecomposedChapter>>()
        for (p in parts) {
            val key = p.chapterIndex to p.title
            grouped.getOrPut(key) { mutableListOf() }.add(p)
        }
        return grouped.values.map { list ->
            if (list.size == 1) {
                list.first()
            } else {
                val first = list.first()
                val mergedSummary = list.mapNotNull { it.summary.trim().takeIf { s -> s.isNotEmpty() && s != "（生成失败）" } }
                    .joinToString("\n")
                    .ifBlank { "（生成失败）" }
                val mergedEvents = list.flatMap { splitSemicolonOrLines(it.events) }
                    .distinct()
                    .joinToString("；")
                val mergedChars = list.flatMap { splitEntityList(it.characters) }
                    .distinct()
                    .joinToString("、")
                DecomposedChapter(
                    title = first.title,
                    summary = mergedSummary,
                    events = mergedEvents,
                    characters = mergedChars,
                    charCount = list.maxOf { it.charCount },
                    chapterIndex = first.chapterIndex,
                )
            }
        }.sortedWith(compareBy<DecomposedChapter> { if (it.chapterIndex >= 0) it.chapterIndex else Int.MAX_VALUE })
    }

    private fun splitSemicolonOrLines(raw: String): List<String> =
        raw.split('\n', '；', ';')
            .map { it.trim().removePrefix("-").removePrefix("•").trim() }
            .filter { it.isNotEmpty() }

    private fun splitEntityList(raw: String): List<String> =
        raw.split('、', ',', '，', '\n', '；', ';')
            .map { it.trim().removePrefix("-").trim() }
            .filter { it.isNotEmpty() }
}
