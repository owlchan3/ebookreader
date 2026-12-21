package com.ebookreader.data.importer.mobi

import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Palm Database (PDB) 容器：.mobi/.azw/.azw3 都是 PDB 文件。
 *
 * 结构：78 字节固定头 + `recordCount` 条 8 字节记录信息（4 字节偏移 + 4 字节属性）。
 * 各记录实际字节区间由相邻偏移相减得出。
 */
class PdbHeader private constructor(
    val name: String,
    val type: String,
    val creator: String,
    val recordOffsets: IntArray,
    val fileLength: Int,
) {
    val recordCount: Int get() = recordOffsets.size

    /** 第 [index] 条记录在整文件里的字节区间 [start, end)（end 为开区间）。 */
    fun recordRange(index: Int): IntRange {
        if (index !in recordOffsets.indices) return IntRange.EMPTY
        val start = recordOffsets[index]
        val end = if (index + 1 < recordCount) recordOffsets[index + 1] else fileLength
        return start until end
    }

    /**
     * 从整文件字节里截取第 [index] 条记录（完整字节，含最后一个字节）。
     *
     * 下标来自文件内字段（首个资源记录号、KF8 各索引指针等），越界时返回空数组而不是抛异常：
     * 调用方都会检查记录长度，拿到空数组会走「缺少 XX 结构，无法解析」的兜底分支。
     */
    fun loadRecord(bytes: ByteArray, index: Int): ByteArray {
        if (index !in recordOffsets.indices) return ByteArray(0)
        val start = recordOffsets[index]
        val end = if (index + 1 < recordCount) recordOffsets[index + 1] else fileLength
        if (start < 0 || end > bytes.size || start >= end) return ByteArray(0)
        return bytes.copyOfRange(start, end)
    }

    companion object {
        fun parse(bytes: ByteArray): PdbHeader {
            if (bytes.size < 78) throw MobiException("文件过小，不是有效的 MOBI/PDB 文件")
            val buf = ByteBuffer.wrap(bytes).order(ByteOrder.BIG_ENDIAN)
            val name = buf.asciiAt(0, 32)
            val type = buf.asciiAt(60, 4)
            val creator = buf.asciiAt(64, 4)
            val recordCount = buf.u16At(76)
            // 记录信息表本身也可能被截断：按实际能读到的条数收窄，
            // 否则后面会按「名义条数」访问一段并不存在的偏移表。
            val available = ((bytes.size - 78) / 8).coerceAtLeast(0)
            val n = minOf(recordCount, available)
            val offsets = IntArray(n)
            for (i in 0 until n) {
                offsets[i] = buf.getInt(78 + i * 8)
            }
            return PdbHeader(name, type, creator, offsets, bytes.size)
        }
    }
}
