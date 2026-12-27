package com.ebookreader.ui.recommend

import com.ebookreader.data.ml.EmbeddingModel
import com.ebookreader.domain.model.Book
import com.ebookreader.domain.model.Keyword
import com.ebookreader.domain.model.Tag
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream

/** 单本书持久化向量条目（含 `contentHash` 以便书名/标签/简介/关键词变更后自动重算）。 */
data class BookVectorEntry(
    val bookId: Long,
    val contentHash: Long,
    val vector: FloatArray,
)

/**
 * 方案 4A：轻量本地二进制书籍画像向量存储（零 Room Schema 变更，零迁移风险）：
 * - 存储路径：`filesDir/recommend/book_vectors.bin`（1000 本书 × 512 维 ≈ 2MB，加载 < 10ms）；
 * - 原子写盘（`.tmp` + rename），删书自动 GC，元数据/标签/关键词变更时按 `contentHash` 增量重算；
 * - 复用进程级单一 `EmbeddingModel` 与 `embedMutex`，绝不重复加载 ONNX 权重，模型不可用时静默降级。
 */
class BookVectorStore(
    private val cacheFile: File,
    private val embeddingModelProvider: () -> EmbeddingModel,
    private val embedMutex: Mutex,
) {
    private val ioLock = Mutex()

    @Volatile
    private var loaded = false
    private val entries = LinkedHashMap<Long, BookVectorEntry>()

    /**
     * 快速只读获取已缓存的书籍向量（纯内存/二进制读盘 < 5ms，零 ONNX 推理阻塞），
     * 供推荐刷新主路径瞬间使用；缺失向量的补算一律放后台异步执行。
     */
    suspend fun getCachedVectors(liveBookIds: Set<Long>): Map<Long, FloatArray> = withContext(Dispatchers.IO) {
        ioLock.withLock {
            if (!loaded) {
                entries.clear()
                entries.putAll(readFromDisk(cacheFile))
                loaded = true
            }
            entries.filterKeys { it in liveBookIds }.mapValues { it.value.vector }
        }
    }

    /**
     * 确保高优先书籍已有最新画像向量，并自动 GC 已删除书籍的残留向量。
     * 单次最多同步编码 `maxSyncEncode` 本书以控制推荐刷新延迟；未编码完的书可由调用方在后台补算。
     */
    suspend fun ensureVectors(
        books: List<Book>,
        allBookTags: Map<Long, List<Tag>>,
        allKeywords: Map<Long, List<Keyword>>,
        affinities: Map<Long, Double> = emptyMap(),
        maxSyncEncode: Int = 24,
    ): Map<Long, FloatArray> = withContext(Dispatchers.IO) {
        val model = runCatching { embeddingModelProvider() }.getOrNull()
        if (model == null || !model.isAvailable()) return@withContext emptyMap()

        ioLock.withLock {
            if (!loaded) {
                entries.clear()
                entries.putAll(readFromDisk(cacheFile))
                loaded = true
            }
        }

        // 1. GC：清除已被用户删除的书籍向量
        val liveIds = books.map { it.id }.toSet()
        var dirty = false
        ioLock.withLock {
            val staleIds = entries.keys.filter { it !in liveIds }
            if (staleIds.isNotEmpty()) {
                staleIds.forEach { entries.remove(it) }
                dirty = true
            }
        }

        // 2. 找出缺失或 contentHash 过期的书籍，按用户喜爱度降序优先编码
        data class PendingEncode(val bookId: Long, val hash: Long, val text: String, val priority: Double)
        val pending = mutableListOf<PendingEncode>()
        for (book in books) {
            val customTags = UserPreferenceProfileBuilder.extractCustomTags(allBookTags[book.id].orEmpty())
            val topKws = allKeywords[book.id].orEmpty().take(15).map { it.keyword }
            val text = SemanticInterestClusterer.buildBookProfileText(
                title = book.title,
                author = book.author,
                customTags = customTags,
                description = book.description,
                topKeywords = topKws,
            )
            if (text.isBlank()) continue
            val hash = SemanticInterestClusterer.contentHash64(text)
            val cached = ioLock.withLock { entries[book.id] }
            if (cached == null || cached.contentHash != hash) {
                pending.add(PendingEncode(book.id, hash, text, affinities[book.id] ?: 0.0))
            }
        }

        if (pending.isNotEmpty()) {
            val batch = pending.sortedByDescending { it.priority }.take(maxSyncEncode)
            val vectors = embedMutex.withLock {
                runCatching { model.embed(batch.map { it.text }) }.getOrDefault(emptyList())
            }
            if (vectors.size == batch.size) {
                ioLock.withLock {
                    for (i in batch.indices) {
                        val p = batch[i]
                        val v = vectors[i]
                        if (v.isNotEmpty()) {
                            entries[p.bookId] = BookVectorEntry(p.bookId, p.hash, v)
                            dirty = true
                        }
                    }
                }
            }
        }

        if (dirty) {
            ioLock.withLock {
                writeToDiskAtomic(cacheFile, entries.values.toList())
            }
        }

        ioLock.withLock {
            entries.mapValues { it.value.vector }
        }
    }

    /** 端侧批量编码联网候选书（对称语义精排用，单次最多编码 40 条短文本）。 */
    suspend fun embedOnlineItems(
        items: List<RecommendationItem>,
        maxCount: Int = 40,
    ): Map<String, FloatArray> = withContext(Dispatchers.Default) {
        if (items.isEmpty()) return@withContext emptyMap()
        val model = runCatching { embeddingModelProvider() }.getOrNull()
        if (model == null || !model.isAvailable()) return@withContext emptyMap()

        val slice = items.take(maxCount)
        val texts = slice.map { SemanticInterestClusterer.buildOnlineItemText(it) }
        val vectors = embedMutex.withLock {
            runCatching { model.embed(texts) }.getOrDefault(emptyList())
        }
        if (vectors.size != slice.size) return@withContext emptyMap()
        val out = LinkedHashMap<String, FloatArray>(slice.size)
        for (i in slice.indices) {
            if (vectors[i].isNotEmpty()) {
                out[slice[i].dismissKey] = vectors[i]
            }
        }
        out
    }

    companion object {
        private const val MAGIC = 0x45425631 // "EBV1"
        private const val VERSION = 1

        /** 纯 JVM 可测试的二进制读盘。格式异常或版本不匹配时返回空表自动重建。 */
        fun readFromDisk(file: File): LinkedHashMap<Long, BookVectorEntry> {
            val out = LinkedHashMap<Long, BookVectorEntry>()
            if (!file.isFile || file.length() < 16L) return out
            return runCatching {
                DataInputStream(BufferedInputStream(FileInputStream(file), 32 * 1024)).use { dis ->
                    val magic = dis.readInt()
                    val version = dis.readInt()
                    val dim = dis.readInt()
                    val count = dis.readInt()
                    if (magic != MAGIC || version != VERSION || dim <= 0 || dim > 4096 || count < 0 || count > 200_000) {
                        return out
                    }
                    repeat(count) {
                        val bookId = dis.readLong()
                        val hash = dis.readLong()
                        val vec = FloatArray(dim) { dis.readFloat() }
                        out[bookId] = BookVectorEntry(bookId, hash, vec)
                    }
                }
                out
            }.getOrDefault(LinkedHashMap())
        }

        /** 原子写盘（先写 `.tmp` 再覆盖替换，防止中途异常损坏缓存）。 */
        fun writeToDiskAtomic(file: File, items: List<BookVectorEntry>) {
            file.parentFile?.mkdirs()
            val valid = items.filter { it.vector.isNotEmpty() }
            if (valid.isEmpty()) {
                if (file.exists()) file.delete()
                return
            }
            val dim = valid.first().vector.size
            val sameDim = valid.filter { it.vector.size == dim }
            val tmp = File(file.parentFile, file.name + ".tmp")
            try {
                DataOutputStream(BufferedOutputStream(FileOutputStream(tmp), 32 * 1024)).use { dos ->
                    dos.writeInt(MAGIC)
                    dos.writeInt(VERSION)
                    dos.writeInt(dim)
                    dos.writeInt(sameDim.size)
                    for (entry in sameDim) {
                        dos.writeLong(entry.bookId)
                        dos.writeLong(entry.contentHash)
                        for (v in entry.vector) dos.writeFloat(v)
                    }
                }
                if (file.exists()) file.delete()
                if (!tmp.renameTo(file)) {
                    tmp.copyTo(file, overwrite = true)
                    tmp.delete()
                }
            } catch (_: Exception) {
                tmp.delete()
            }
        }
    }
}
