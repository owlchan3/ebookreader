package com.ebookreader.data.importer.mobi

/**
 * PalmDOC LZ77 解压（compression = 2）。
 * 精确移植 KindleUnpack 的 `PalmdocReader.unpack` 算法。
 */
object PalmDocLz77 {

    /**
     * 单条记录解压后的字节上限。
     *
     * LZ77 的压缩比理论上是无界的：一串回引就能让 1 KB 输入产出上 GB 输出，
     * 而这里的缓冲区是按 `size + extra` 不断翻倍扩容的，一旦命中「解压炸弹」
     * 就是一次注定失败的巨额分配（OutOfMemoryError，会直接闪退）。
     * 正常电子书的单条正文记录解压后是几百 KB 量级，64MB 已是非常宽松的上限。
     */
    private const val MAX_OUTPUT_BYTES = 64 * 1024 * 1024

    fun decompress(input: ByteArray): ByteArray {
        // 起始容量按输入体积估算，但设 1MB 上限：畸形文件的「单条正文记录」可能横跨
        // 大半个文件，直接按 input.size*2 预分配等于先来一次巨额分配。
        // 真正的输出容量由下面的 ensure() 按需翻倍。
        var buf = ByteArray(minOf(maxOf(4096, input.size * 2), 1 shl 20))
        var size = 0

        fun ensure(extra: Int) {
            if (size + extra > MAX_OUTPUT_BYTES) {
                throw MobiException("PalmDOC 解压数据异常膨胀，文件可能已损坏")
            }
            if (size + extra > buf.size) {
                val nb = ByteArray(maxOf(buf.size * 2, size + extra))
                System.arraycopy(buf, 0, nb, 0, size)
                buf = nb
            }
        }
        fun write(b: Int) { ensure(1); buf[size++] = b.toByte() }
        fun writeBytes(src: ByteArray, off: Int, len: Int) {
            ensure(len); System.arraycopy(src, off, buf, size, len); size += len
        }

        var p = 0
        val n = input.size
        while (p < n) {
            var c = input[p].toInt() and 0xFF
            p++
            if (c in 1..8) {
                val len = (p + c).coerceAtMost(n) - p
                writeBytes(input, p, len)
                p += len
            } else if (c < 128) {
                // 0x00 或 0x09..0x7F：单字面量
                write(c)
            } else if (c >= 192) {
                // 空格 + 字面量字节（c ^ 0x80）
                write(' '.code)
                write(c xor 128)
            } else {
                // 0x80..0xBF：回引（长度-距离对）
                if (p < n) {
                    c = (c shl 8) or (input[p].toInt() and 0xFF)
                    p++
                    val m = (c shr 3) and 0x07FF   // 距离（11 位）
                    val len = (c and 7) + 3        // 长度 3..10
                    // m 是文件里读出来的回引距离，畸形文件可以给出「比已解压内容还远」的值。
                    // 此时 size - m 为负，arraycopy 会抛 AIOOBE；这里两个分支都要求 m <= size，
                    // 越界的那 2 个字节直接丢弃 —— 让这一条记录降级成残缺内容，而不是中断整本书。
                    if (m > len && m <= size) {
                        // 非重叠：整体复制 len 字节（源区间在已写区间内，不与目标重叠）
                        writeBytes(buf, size - m, len)
                    } else if (m <= size) {
                        // 重叠：逐字节复制，边写边从增长的输出里取
                        val base = size
                        for (k in 0 until len) {
                            val idx = when (m) {
                                0 -> 0
                                1 -> base - 1
                                else -> base - m + k
                            }
                            if (idx >= 0 && idx < size) write(buf[idx].toInt() and 0xFF)
                        }
                    }
                }
            }
        }
        return buf.copyOf(size)
    }
}
