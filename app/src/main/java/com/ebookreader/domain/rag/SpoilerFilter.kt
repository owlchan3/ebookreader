package com.ebookreader.domain.rag

import com.ebookreader.domain.model.BookChunk
import kotlin.math.ceil

data class ChunkPosition(
    val chunkIndex: Int,
    val chapterTitle: String,
)

data class SpoilerCutoff(
    val maxChunkIndex: Int,
    val totalChunks: Int,
    val chapterLabel: String = "",
    val progressPercent: Int = 0,
)

/**
 * 轻量级防剧透进度换算与过滤工具（纯 Kotlin，无 `org.json` / Android 依赖）。
 *
 * 将阅读器落库的 `currentLocator` JSON（优先匹配章节标题 + 章内 `progression`，
 * 其次 `totalProgression`）或 `currentPage / totalPages` 映射为 `maxChunkIndex`。
 */
object SpoilerFilter {

    private val WHITESPACE_REGEX = Regex("""\s+""")
    private val TITLE_FIELD_REGEX = Regex(""""title"\s*:\s*"((?:\\.|[^"\\])*)"""")
    private val TOTAL_PROGRESSION_REGEX = Regex(""""totalProgression"\s*:\s*(-?\d+(?:\.\d+)?(?:[eE][+-]?\d+)?)""")
    private val PROGRESSION_REGEX = Regex("""(?<!total)"progression"\s*:\s*(-?\d+(?:\.\d+)?(?:[eE][+-]?\d+)?)""")
    private val UNICODE_ESCAPE_REGEX = Regex("""\\u([0-9a-fA-F]{4})""")

    fun resolveCutoff(
        locatorJson: String?,
        currentPage: Int,
        totalPages: Int,
        chunks: List<ChunkPosition>,
    ): SpoilerCutoff? {
        if (chunks.isEmpty()) return null
        val sorted = chunks.sortedBy { it.chunkIndex }
        val maxIdx = sorted.last().chunkIndex
        val total = sorted.size

        val title = extractJsonString(locatorJson, TITLE_FIELD_REGEX)?.trim().orEmpty()
        val totalProgression = extractJsonDouble(locatorJson, TOTAL_PROGRESSION_REGEX)
        val progression = extractJsonDouble(locatorJson, PROGRESSION_REGEX)

        // 优先级 1：按 Locator 的章节 title + 章内 progression 定位
        if (title.isNotEmpty()) {
            val normalizedTitle = normalize(title)
            val chapterChunks = sorted.filter { pos ->
                pos.chapterTitle.isNotBlank() && (
                    pos.chapterTitle.trim() == title ||
                        normalize(pos.chapterTitle) == normalizedTitle
                    )
            }
            if (chapterChunks.isNotEmpty()) {
                val firstIdx = chapterChunks.first().chunkIndex
                val lastIdx = chapterChunks.last().chunkIndex
                val cutoffIdx = if (progression != null) {
                    val offset = ceil(progression.coerceIn(0.0, 1.0) * (chapterChunks.size - 1)).toInt()
                    (firstIdx + offset).coerceIn(firstIdx, lastIdx)
                } else {
                    lastIdx
                }
                val percent = (((cutoffIdx + 1).toDouble() / total) * 100.0).toInt().coerceIn(1, 100)
                return SpoilerCutoff(
                    maxChunkIndex = cutoffIdx,
                    totalChunks = total,
                    chapterLabel = chapterChunks.first().chapterTitle,
                    progressPercent = percent,
                )
            }
        }

        // 优先级 2：按 Locator 的 totalProgression 换算
        if (totalProgression != null && (totalProgression > 0.0 || currentPage > 0)) {
            val clamped = totalProgression.coerceIn(0.0, 1.0)
            val cutoffIdx = ceil(clamped * maxIdx).toInt().coerceIn(0, maxIdx)
            val chapterLabel = findNearestChapterLabel(sorted, cutoffIdx)
            val percent = (clamped * 100.0).toInt().coerceIn(1, 100)
            return SpoilerCutoff(
                maxChunkIndex = cutoffIdx,
                totalChunks = total,
                chapterLabel = chapterLabel,
                progressPercent = percent,
            )
        }

        // 优先级 3：按页码比例回退（PDF 或缺失 Locator 字段）
        if (totalPages > 0 && currentPage > 0) {
            val ratio = (currentPage.toDouble() / totalPages.toDouble()).coerceIn(0.0, 1.0)
            val cutoffIdx = ceil(ratio * maxIdx).toInt().coerceIn(0, maxIdx)
            val chapterLabel = findNearestChapterLabel(sorted, cutoffIdx)
            val percent = (ratio * 100.0).toInt().coerceIn(1, 100)
            return SpoilerCutoff(
                maxChunkIndex = cutoffIdx,
                totalChunks = total,
                chapterLabel = chapterLabel,
                progressPercent = percent,
            )
        }

        // 尚未开始阅读
        return null
    }

    /** 仅过滤出现在 [maxChunkIndexByBook] 中的书籍分块，其他参考书不受影响。 */
    fun filterChunks(
        chunks: List<BookChunk>,
        maxChunkIndexByBook: Map<Long, Int>,
    ): List<BookChunk> {
        if (maxChunkIndexByBook.isEmpty()) return chunks
        return chunks.filter { chunk ->
            val limit = maxChunkIndexByBook[chunk.bookId]
            limit == null || chunk.chunkIndex <= limit
        }
    }

    /** 过滤章节目录，仅保留已读章节标题，防止后续标题剧透转折。 */
    fun filterChapterDirectory(
        chapters: List<String>,
        allowedChapterTitles: Set<String>,
    ): List<String> {
        if (allowedChapterTitles.isEmpty()) return emptyList()
        return chapters.filter { it in allowedChapterTitles }
    }

    private fun findNearestChapterLabel(sorted: List<ChunkPosition>, targetIdx: Int): String {
        val exactOrBefore = sorted.lastOrNull { it.chunkIndex <= targetIdx && it.chapterTitle.isNotBlank() }
        return exactOrBefore?.chapterTitle
            ?: sorted.firstOrNull { it.chunkIndex >= targetIdx && it.chapterTitle.isNotBlank() }?.chapterTitle
            ?: ""
    }

    private fun normalize(s: String): String =
        s.trim().replace(WHITESPACE_REGEX, " ")

    private fun extractJsonString(json: String?, regex: Regex): String? {
        if (json.isNullOrBlank()) return null
        val raw = regex.find(json)?.groupValues?.getOrNull(1) ?: return null
        return unescapeJsonString(raw)
    }

    private fun extractJsonDouble(json: String?, regex: Regex): Double? {
        if (json.isNullOrBlank()) return null
        val raw = regex.find(json)?.groupValues?.getOrNull(1) ?: return null
        return raw.toDoubleOrNull()
    }

    private fun unescapeJsonString(s: String): String {
        var out = s
            .replace("\\\"", "\"")
            .replace("\\\\", "\\")
            .replace("\\/", "/")
            .replace("\\n", "\n")
            .replace("\\r", "\r")
            .replace("\\t", "\t")
        if (out.contains("\\u")) {
            out = UNICODE_ESCAPE_REGEX.replace(out) { m ->
                m.groupValues[1].toInt(16).toChar().toString()
            }
        }
        return out
    }
}
