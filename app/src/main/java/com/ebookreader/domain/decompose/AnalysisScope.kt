package com.ebookreader.domain.decompose

import com.ebookreader.domain.model.AnalysisExtraPayload
import com.ebookreader.domain.model.BookChunk
import java.security.MessageDigest

internal object AnalysisScope {
    // 旧报告只记录了章号，无法确定末章读到哪一段，只允许使用已缓存的引文。
    fun forReport(chunks: List<BookChunk>, extra: AnalysisExtraPayload): List<BookChunk> = when {
        extra.cutoffChunkIndex >= 0 -> chunks.filter { it.chunkIndex <= extra.cutoffChunkIndex }
        extra.cutoffChapterIndex >= 0 || extra.cutoffLabel.isNotBlank() -> emptyList()
        else -> chunks
    }

    fun checkpointKey(chapters: List<ChapterSourceLoader.SourceChapter>, vararg settings: String): String {
        val digest = MessageDigest.getInstance("SHA-256")
        fun append(value: String) {
            val bytes = value.toByteArray()
            digest.update((bytes.size.toString() + ":").toByteArray())
            digest.update(bytes)
        }
        settings.forEach(::append)
        chapters.forEach { append(it.displayTitle); append(it.content) }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }
}
