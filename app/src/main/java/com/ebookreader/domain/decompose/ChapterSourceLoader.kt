package com.ebookreader.domain.decompose

import com.ebookreader.domain.model.BookChunk
import com.ebookreader.domain.model.DecomposedChapter
import kotlin.math.sqrt

/**
 * 书籍原文与章节批处理器（纯 Kotlin，单次遍历 `BookChunk`，零循环查库）。
 *
 * 负责：
 * 1. 按连续 `chunkIndex` 聚合出完整章节列表（自动为跨卷同名章节附加序号消歧，对无目录纯文本自动按字数切分阅读节）；
 * 2. 将短章节合并打包、对超长单章按自然段切分，避免碎片请求或单章超上下文；
 * 3. 为「概览」模式挑选跨全书均匀分布且语义不重复的代表性原文段落。
 */
object ChapterSourceLoader {

    data class SourceChapter(
        val index: Int,
        val rawTitle: String,
        val displayTitle: String,
        val content: String,
    )

    data class ChapterSlice(
        val chapterIndex: Int,
        val title: String,
        val partIndex: Int,
        val partCount: Int,
        val content: String,
        val originalCharCount: Int,
    )

    data class ChapterBatch(
        val batchIndex: Int,
        val slices: List<ChapterSlice>,
    ) {
        val totalChars: Int get() = slices.sumOf { it.content.length }
        val label: String
            get() = if (slices.size == 1) slices.first().title else "${slices.first().title} ～ ${slices.last().title}"
    }

    data class SampledExcerpt(
        val chapterTitle: String,
        val chunkIndex: Int,
        val text: String,
    )

    private const val UNCHAPTERED_GROUP_CHUNKS = 8

    fun buildChaptersFromChunks(chunks: List<BookChunk>): List<SourceChapter> {
        if (chunks.isEmpty()) return emptyList()
        val sorted = chunks.sortedBy { it.chunkIndex }
        val hasNamedChapters = sorted.any { it.chapterTitle.trim().isNotEmpty() }

        data class RawGroup(val title: String, val parts: MutableList<String> = mutableListOf())
        val groups = ArrayList<RawGroup>()

        if (hasNamedChapters) {
            var currentTitle = ""
            var active: RawGroup? = null
            var previous: BookChunk? = null
            for (c in sorted) {
                val t = c.chapterTitle.trim().ifEmpty { currentTitle.ifEmpty { "序言与开篇" } }
                // 连续段落间只有一个分隔符。偏移断开且没有滑窗重叠时，同名标题另起一章。
                val prev = previous
                val separated = prev != null && c.charOffset > prev.charOffset + prev.content.length + 1 &&
                    overlapLength(prev.content.trim(), c.content.trim()) == 0
                previous = c
                if (active == null || t != currentTitle || separated) {
                    currentTitle = t
                    active = RawGroup(t).also { groups.add(it) }
                }
                if (c.content.isNotBlank()) active.parts.add(c.content.trim())
            }
        } else {
            sorted.chunked(UNCHAPTERED_GROUP_CHUNKS).forEachIndexed { idx, slice ->
                val g = RawGroup("正文（第 ${idx + 1} 节）")
                slice.mapNotNull { it.content.trim().takeIf { s -> s.isNotEmpty() } }.forEach(g.parts::add)
                if (g.parts.isNotEmpty()) groups.add(g)
            }
        }

        val nonEmpty = groups.filter { it.parts.isNotEmpty() }
        val titleTotals = nonEmpty.groupingBy { it.title }.eachCount()
        val seenCounts = HashMap<String, Int>()

        return nonEmpty.mapIndexed { idx, g ->
            val totalForTitle = titleTotals[g.title] ?: 1
            val display = if (totalForTitle > 1) {
                val seq = (seenCounts[g.title] ?: 0) + 1
                seenCounts[g.title] = seq
                "${g.title}（#$seq）"
            } else {
                g.title
            }
            SourceChapter(
                index = idx,
                rawTitle = g.title,
                displayTitle = display,
                content = stitchChunkTexts(g.parts),
            )
        }
    }

    /** 去除相邻分块的滑动窗口重叠文本（200 字滑窗）。 */
    private fun overlapLength(previous: CharSequence, next: String): Int {
        for (len in minOf(260, previous.length, next.length) downTo 24) {
            if (previous.regionMatches(previous.length - len, next, 0, len)) return len
        }
        return 0
    }

    private fun stitchChunkTexts(parts: List<String>): String {
        if (parts.isEmpty()) return ""
        if (parts.size == 1) return parts[0]
        val sb = StringBuilder(parts.sumOf { it.length })
        sb.append(parts[0])
        for (i in 1 until parts.size) {
            val next = parts[i]
            val overlap = overlapLength(sb, next)
            if (overlap > 0) {
                sb.append(next, overlap, next.length)
            } else {
                sb.append('\n').append(next)
            }
        }
        return sb.toString()
    }

    fun packIntoBatches(
        chapters: List<SourceChapter>,
        maxBatchChars: Int = 15_500,
        maxChaptersPerBatch: Int = 5,
    ): List<ChapterBatch> {
        if (chapters.isEmpty()) return emptyList()
        val allSlices = ArrayList<ChapterSlice>(chapters.size)
        val singleSliceLimit = (maxBatchChars * 0.92).toInt().coerceAtLeast(4_000)

        for (ch in chapters) {
            val len = ch.content.length
            if (len <= singleSliceLimit) {
                allSlices.add(ChapterSlice(ch.index, ch.displayTitle, 1, 1, ch.content, len))
            } else {
                val segments = splitAtParagraphs(ch.content, singleSliceLimit)
                segments.forEachIndexed { sIdx, partText ->
                    allSlices.add(
                        ChapterSlice(
                            chapterIndex = ch.index,
                            title = ch.displayTitle,
                            partIndex = sIdx + 1,
                            partCount = segments.size,
                            content = partText,
                            originalCharCount = len,
                        )
                    )
                }
            }
        }

        val batches = ArrayList<ChapterBatch>()
        val buf = ArrayList<ChapterSlice>()
        var bufChars = 0

        fun flush() {
            if (buf.isNotEmpty()) {
                batches.add(ChapterBatch(batches.size, buf.toList()))
                buf.clear()
                bufChars = 0
            }
        }

        for (slice in allSlices) {
            val wouldExceedChars = buf.isNotEmpty() && (bufChars + slice.content.length > maxBatchChars)
            val wouldExceedCount = buf.size >= maxChaptersPerBatch
            if (wouldExceedChars || wouldExceedCount) {
                flush()
            }
            buf.add(slice)
            bufChars += slice.content.length
        }
        flush()
        return batches
    }

    private fun splitAtParagraphs(text: String, maxPartChars: Int): List<String> {
        val out = ArrayList<String>()
        var start = 0
        while (start < text.length) {
            val remaining = text.length - start
            if (remaining <= maxPartChars) {
                out.add(text.substring(start).trim())
                break
            }
            var end = start + maxPartChars
            val floor = start + (maxPartChars * 0.7).toInt()
            val nl = text.lastIndexOf('\n', end)
            if (nl >= floor) {
                end = nl + 1
            } else {
                val period = text.lastIndexOf('。', end)
                if (period >= floor) end = period + 1
            }
            val piece = text.substring(start, end).trim()
            if (piece.isNotEmpty()) out.add(piece)
            start = end
        }
        return out
    }

    /** 将超长章节的多分段结果合并回单章记录。 */
    fun mergeChapterSlices(rawParts: List<DecomposedChapter>): List<DecomposedChapter> {
        if (rawParts.isEmpty()) return emptyList()
        val grouped = LinkedHashMap<Pair<Int, String>, MutableList<DecomposedChapter>>()
        for (p in rawParts) {
            grouped.getOrPut(p.chapterIndex to p.title) { mutableListOf() }.add(p)
        }
        return grouped.values.map { list ->
            if (list.size == 1) {
                list.first()
            } else {
                val first = list.first()
                val summary = list.mapNotNull { it.summary.trim().takeIf { s -> s.isNotEmpty() } }
                    .joinToString("\n")
                val events = list.flatMap { it.events.split('；', ';', '\n').map(String::trim) }
                    .filter { it.isNotEmpty() }
                    .distinct()
                    .joinToString("；")
                val chars = list.flatMap { it.characters.split('、', ',', '，').map(String::trim) }
                    .filter { it.isNotEmpty() }
                    .distinct()
                    .joinToString("、")
                DecomposedChapter(
                    title = first.title,
                    summary = summary,
                    events = events,
                    characters = chars,
                    charCount = list.maxOf { it.charCount },
                    chapterIndex = first.chapterIndex,
                    weight = list.maxOf { it.weight },
                    topics = list.flatMap { it.topics }.distinct().take(5),
                )
            }
        }.sortedBy { if (it.chapterIndex >= 0) it.chapterIndex else Int.MAX_VALUE }
    }

    /** 为概览模式跨全书抽样有代表性且低冗余的原文片段。 */
    fun sampleRepresentativeExcerpts(
        chunks: List<BookChunk>,
        vectorsByChunkId: Map<Long, FloatArray> = emptyMap(),
        targetCount: Int = 18,
        snippetChars: Int = 850,
    ): List<SampledExcerpt> {
        if (targetCount <= 0 || snippetChars <= 0) return emptyList()
        // 诗集与词典的正文可能全部短于 80 字，不能只把目录发给模型。
        val substantial = chunks.filter { it.content.trim().length >= 80 }
        val candidates = (if (substantial.size >= targetCount) substantial else chunks.filter { it.content.isNotBlank() })
            .sortedBy { it.chunkIndex }
        if (candidates.isEmpty()) return emptyList()
        if (candidates.size <= targetCount) {
            return candidates.map {
                SampledExcerpt(
                    chapterTitle = it.chapterTitle.ifBlank { "片段 #${it.chunkIndex + 1}" },
                    chunkIndex = it.chunkIndex,
                    text = DecomposeJsonCodec.smartClip(it.content, snippetChars),
                )
            }
        }

        // 分桶保证全书前、中、后各阶段均被覆盖，桶内优先挑选信息量饱满且与已选向量余弦相似度低的段落
        val buckets = targetCount
        val picked = ArrayList<BookChunk>(buckets)
        for (b in 0 until buckets) {
            val from = (b * candidates.size) / buckets
            val to = (((b + 1) * candidates.size) / buckets).coerceAtLeast(from + 1)
            val slice = candidates.subList(from, to.coerceAtMost(candidates.size))
            val best = slice.maxByOrNull { cand ->
                val densityScore = cand.content.trim().length.coerceAtMost(1200) / 1200f
                val vec = vectorsByChunkId[cand.id]
                val maxSim = if (vec != null && picked.isNotEmpty()) {
                    picked.mapNotNull { p -> vectorsByChunkId[p.id]?.let { cosine(vec, it) } }.maxOrNull() ?: 0f
                } else 0f
                0.65f * densityScore - 0.35f * maxSim
            } ?: slice.first()
            picked.add(best)
        }

        return picked.distinctBy { it.chunkIndex }.sortedBy { it.chunkIndex }.map {
            SampledExcerpt(
                chapterTitle = it.chapterTitle.ifBlank { "片段 #${it.chunkIndex + 1}" },
                chunkIndex = it.chunkIndex,
                text = DecomposeJsonCodec.smartClip(it.content, snippetChars),
            )
        }
    }

    private fun cosine(a: FloatArray, b: FloatArray): Float {
        val len = minOf(a.size, b.size)
        if (len == 0) return 0f
        var dot = 0f
        var na = 0f
        var nb = 0f
        for (i in 0 until len) {
            dot += a[i] * b[i]
            na += a[i] * a[i]
            nb += b[i] * b[i]
        }
        val denom = sqrt(na) * sqrt(nb)
        return if (denom <= 1e-8f) 0f else dot / denom
    }
}
