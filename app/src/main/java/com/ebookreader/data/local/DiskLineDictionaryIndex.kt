package com.ebookreader.data.local

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.RandomAccessFile

/**
 * 纯 Kotlin 磁盘行偏移索引引擎（面向大型 `.jsonl` 离线词典）。
 *
 * 设计目标：
 * 1. **几乎零堆内存常驻**：不再将 45MB 萌典 / 6MB ECDICT 全量读入 `HashMap<String, String>`；
 *    仅在磁盘构建一次紧凑二进制排序偏移索引（`.idx`），单次查词通过 [RandomAccessFile]
 *    二分查找 + 精确 `seek(offset)` 读取单行，常驻堆内存从 ~100MB 降至几乎 0MB，查词 <5ms。
 * 2. **并发安全与版本自愈**：构建过程受 [Mutex] 保护避免并发重复构建；索引头携带
 *    `MAGIC + FORMAT_VERSION + dataSize + entryCount`，当数据文件更新、格式升级或索引损坏时自动重建。
 * 3. **原子落盘**：所有写文件先写 `.tmp` 再 `renameTo`，避免进程被杀留下半截文件。
 *
 * 索引文件二进制结构：
 * - Header (20 bytes):
 *   `magic: Int` (`0x44494354`) | `version: Int` | `dataSize: Long` | `entryCount: Int`
 * - Offset Table (`entryCount * 4` bytes):
 *   按 UTF-8 无符号字节序排序后的第 `i` 条记录在 `.idx` 文件中的起始偏移（`Int`）。
 * - Records (`entryCount` 条):
 *   `keyLen: Short (unsigned 0..65535)` | `keyBytes (UTF-8)` | `dataOffset: Long` | `dataLen: Int`
 */
class DiskLineDictionaryIndex(
    private val dataFile: File,
    private val indexFile: File,
    private val openAsset: () -> InputStream,
    private val extractKeys: (line: String) -> List<String>,
) {
    private val buildMutex = Mutex()

    @Volatile
    private var readyHeader: IndexHeader? = null

    private data class IndexHeader(
        val dataSize: Long,
        val entryCount: Int,
    )

    companion object {
        internal const val MAGIC = 0x44494354 // "DICT"
        internal const val FORMAT_VERSION = 1
        private const val HEADER_SIZE = 20
        private const val COPY_BUFFER_SIZE = 32 * 1024
        private const val MAX_KEY_BYTES = 1024
    }

    /** 精确查找 [key] 对应的原始数据行（不含换行符）；未命中返回 null。 */
    suspend fun lookupLine(key: String): String? {
        if (key.isEmpty()) return null
        return withContext(Dispatchers.IO) {
            val header = ensureReady(forceRebuild = false) ?: return@withContext null
            try {
                searchInDiskIndex(key.toByteArray(Charsets.UTF_8), header.entryCount)
            } catch (_: IOException) {
                // 磁盘索引异常/损坏时自动自愈重建一次
                readyHeader = null
                val rebuilt = ensureReady(forceRebuild = true) ?: return@withContext null
                try {
                    searchInDiskIndex(key.toByteArray(Charsets.UTF_8), rebuilt.entryCount)
                } catch (_: IOException) {
                    null
                }
            }
        }
    }

    /** 按候选 key 顺序依次查找，返回首个命中的 `(matchedKey, line)`。 */
    suspend fun lookupFirstLine(keys: List<String>): Pair<String, String>? {
        if (keys.isEmpty()) return null
        return withContext(Dispatchers.IO) {
            val header = ensureReady(forceRebuild = false) ?: return@withContext null
            try {
                searchFirstInDiskIndex(keys, header.entryCount)
            } catch (_: IOException) {
                readyHeader = null
                val rebuilt = ensureReady(forceRebuild = true) ?: return@withContext null
                try {
                    searchFirstInDiskIndex(keys, rebuilt.entryCount)
                } catch (_: IOException) {
                    null
                }
            }
        }
    }

    private suspend fun ensureReady(forceRebuild: Boolean): IndexHeader? {
        if (!forceRebuild) {
            readyHeader?.let { cached ->
                if (dataFile.isFile && indexFile.isFile && dataFile.length() == cached.dataSize) {
                    return cached
                }
            }
        }
        return buildMutex.withLock {
            if (!forceRebuild) {
                readyHeader?.let { cached ->
                    if (dataFile.isFile && indexFile.isFile && dataFile.length() == cached.dataSize) {
                        return@withLock cached
                    }
                }
                val validated = readValidHeader()
                if (validated != null) {
                    readyHeader = validated
                    return@withLock validated
                }
            }
            val built = materializeAndBuildIndex(forceRecopyData = forceRebuild && !dataFile.isFile)
            readyHeader = built
            built
        }
    }

    private fun readValidHeader(): IndexHeader? {
        if (!dataFile.isFile || !indexFile.isFile) return null
        val actualDataSize = dataFile.length()
        if (actualDataSize <= 0L || indexFile.length() < HEADER_SIZE) return null
        return try {
            RandomAccessFile(indexFile, "r").use { raf ->
                val magic = raf.readInt()
                val version = raf.readInt()
                val recordedDataSize = raf.readLong()
                val entryCount = raf.readInt()
                if (magic != MAGIC || version != FORMAT_VERSION || recordedDataSize != actualDataSize || entryCount < 0) {
                    return null
                }
                val minExpectedSize = HEADER_SIZE.toLong() + entryCount.toLong() * 4L
                if (indexFile.length() < minExpectedSize) return null
                IndexHeader(dataSize = recordedDataSize, entryCount = entryCount)
            }
        } catch (_: IOException) {
            null
        }
    }

    private fun materializeAndBuildIndex(forceRecopyData: Boolean): IndexHeader? {
        val parent = dataFile.parentFile ?: indexFile.parentFile
        if (parent != null && !parent.exists()) {
            parent.mkdirs()
        }
        if (forceRecopyData || !dataFile.isFile || dataFile.length() <= 0L) {
            val tmpData = File(dataFile.parentFile, "${dataFile.name}.tmp")
            try {
                openAsset().use { input ->
                    BufferedOutputStream(FileOutputStream(tmpData), COPY_BUFFER_SIZE).use { output ->
                        input.copyTo(output, COPY_BUFFER_SIZE)
                    }
                }
                atomicReplace(tmpData, dataFile)
            } catch (e: Exception) {
                tmpData.delete()
                return null
            }
        }

        val dataSize = dataFile.length()
        if (dataSize <= 0L) return null

        // 1. 顺序扫描 dataFile，记录每个 key 对应的 (dataOffset, dataLen)
        val entries = ArrayList<RawIndexEntry>(65_536)
        BufferedInputStream(FileInputStream(dataFile), COPY_BUFFER_SIZE).use { bis ->
            val lineBuf = ByteArrayOutputStream(512)
            var filePos = 0L
            var lineStart = 0L
            while (true) {
                val b = bis.read()
                if (b == -1) {
                    if (lineBuf.size() > 0) {
                        val rawBytes = lineBuf.toByteArray()
                        val trimmedLen = trimCrLength(rawBytes)
                        if (trimmedLen > 0) {
                            collectLineKeys(rawBytes, trimmedLen, lineStart, entries)
                        }
                    }
                    break
                }
                if (b == '\n'.code) {
                    val rawBytes = lineBuf.toByteArray()
                    val trimmedLen = trimCrLength(rawBytes)
                    if (trimmedLen > 0) {
                        collectLineKeys(rawBytes, trimmedLen, lineStart, entries)
                    }
                    lineBuf.reset()
                    filePos++
                    lineStart = filePos
                } else {
                    lineBuf.write(b)
                    filePos++
                }
            }
        }

        // 2. 按 UTF-8 无符号字节序排序并去重（同 key 保留首次出现）
        entries.sortWith { a, b -> compareUnsignedBytes(a.keyBytes, b.keyBytes) }
        val unique = ArrayList<RawIndexEntry>(entries.size)
        var prevKey: ByteArray? = null
        for (e in entries) {
            if (prevKey == null || compareUnsignedBytes(prevKey, e.keyBytes) != 0) {
                unique.add(e)
                prevKey = e.keyBytes
            }
        }

        // 3. 写入紧凑二进制偏移索引文件
        val count = unique.size
        val tableSize = count * 4
        var recordOffset = HEADER_SIZE + tableSize
        val recordOffsets = IntArray(count)
        for (i in 0 until count) {
            recordOffsets[i] = recordOffset
            recordOffset += 2 + unique[i].keyBytes.size + 8 + 4
        }

        val tmpIdx = File(indexFile.parentFile, "${indexFile.name}.tmp")
        try {
            DataOutputStream(BufferedOutputStream(FileOutputStream(tmpIdx), COPY_BUFFER_SIZE)).use { out ->
                out.writeInt(MAGIC)
                out.writeInt(FORMAT_VERSION)
                out.writeLong(dataSize)
                out.writeInt(count)
                for (i in 0 until count) {
                    out.writeInt(recordOffsets[i])
                }
                for (i in 0 until count) {
                    val e = unique[i]
                    out.writeShort(e.keyBytes.size)
                    out.write(e.keyBytes)
                    out.writeLong(e.dataOffset)
                    out.writeInt(e.dataLen)
                }
            }
            atomicReplace(tmpIdx, indexFile)
        } catch (e: Exception) {
            tmpIdx.delete()
            return null
        }
        return IndexHeader(dataSize = dataSize, entryCount = count)
    }

    private fun collectLineKeys(
        rawBytes: ByteArray,
        trimmedLen: Int,
        lineStart: Long,
        out: MutableList<RawIndexEntry>,
    ) {
        val lineStr = String(rawBytes, 0, trimmedLen, Charsets.UTF_8)
        val keys = extractKeys(lineStr)
        for (k in keys) {
            if (k.isEmpty()) continue
            val kb = k.toByteArray(Charsets.UTF_8)
            if (kb.isNotEmpty() && kb.size <= MAX_KEY_BYTES) {
                out.add(RawIndexEntry(kb, lineStart, trimmedLen))
            }
        }
    }

    private fun searchInDiskIndex(targetKey: ByteArray, entryCount: Int): String? {
        if (entryCount <= 0) return null
        val match = RandomAccessFile(indexFile, "r").use { idxRaf ->
            binarySearchRecord(idxRaf, targetKey, entryCount)
        } ?: return null
        return readDataLine(match.first, match.second)
    }

    private fun searchFirstInDiskIndex(keys: List<String>, entryCount: Int): Pair<String, String>? {
        if (entryCount <= 0) return null
        val matched: Triple<String, Long, Int> = RandomAccessFile(indexFile, "r").use { idxRaf ->
            for (k in keys) {
                if (k.isEmpty()) continue
                val loc = binarySearchRecord(idxRaf, k.toByteArray(Charsets.UTF_8), entryCount)
                if (loc != null) return@use Triple(k, loc.first, loc.second)
            }
            null
        } ?: return null
        val line = readDataLine(matched.second, matched.third) ?: return null
        return matched.first to line
    }

    private fun binarySearchRecord(
        idxRaf: RandomAccessFile,
        targetKey: ByteArray,
        entryCount: Int,
    ): Pair<Long, Int>? {
        var lo = 0
        var hi = entryCount - 1
        while (lo <= hi) {
            val mid = (lo + hi) ushr 1
            idxRaf.seek(HEADER_SIZE.toLong() + mid.toLong() * 4L)
            val recPos = idxRaf.readInt().toLong() and 0xFFFFFFFFL
            idxRaf.seek(recPos)
            val keyLen = idxRaf.readUnsignedShort()
            if (keyLen <= 0 || keyLen > MAX_KEY_BYTES) {
                throw IOException("Corrupt dictionary index keyLen=$keyLen")
            }
            val keyBytes = ByteArray(keyLen)
            idxRaf.readFully(keyBytes)
            val cmp = compareUnsignedBytes(keyBytes, targetKey)
            when {
                cmp < 0 -> lo = mid + 1
                cmp > 0 -> hi = mid - 1
                else -> {
                    val dataOffset = idxRaf.readLong()
                    val dataLen = idxRaf.readInt()
                    if (dataOffset < 0L || dataLen <= 0) {
                        throw IOException("Corrupt dictionary index dataOffset=$dataOffset dataLen=$dataLen")
                    }
                    return dataOffset to dataLen
                }
            }
        }
        return null
    }

    private fun readDataLine(offset: Long, length: Int): String? {
        if (offset < 0L || length <= 0) return null
        return RandomAccessFile(dataFile, "r").use { raf ->
            if (offset + length > raf.length()) {
                throw IOException("Dictionary data offset out of range: $offset+$length > ${raf.length()}")
            }
            raf.seek(offset)
            val buf = ByteArray(length)
            raf.readFully(buf)
            String(buf, Charsets.UTF_8)
        }
    }

    private fun trimCrLength(bytes: ByteArray): Int {
        var len = bytes.size
        while (len > 0 && bytes[len - 1] == '\r'.code.toByte()) {
            len--
        }
        return len
    }

    private fun atomicReplace(tmp: File, dest: File) {
        if (dest.exists() && !dest.delete()) {
            // Windows / 部分文件系统在覆盖 renameTo 前需要先删旧文件
        }
        if (!tmp.renameTo(dest)) {
            tmp.copyTo(dest, overwrite = true)
            tmp.delete()
        }
    }

    private fun compareUnsignedBytes(a: ByteArray, b: ByteArray): Int {
        val minLen = minOf(a.size, b.size)
        for (i in 0 until minLen) {
            val ai = a[i].toInt() and 0xFF
            val bi = b[i].toInt() and 0xFF
            if (ai != bi) return ai - bi
        }
        return a.size - b.size
    }

    private class RawIndexEntry(
        val keyBytes: ByteArray,
        val dataOffset: Long,
        val dataLen: Int,
    )
}
