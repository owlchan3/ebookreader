package com.ebookreader.data.importer.mobi

import java.io.File

/** MOBI/AZW3 转换过程中的专用异常，消息会直接展示给用户。 */
class MobiException(message: String) : Exception(message)

/**
 * 单个 MOBI/AZW3 文件的体积上限。
 *
 * 解析要把整个文件读进堆（`readBytes()`），且每条图片记录还会被 `loadRecord` 再复制一份，
 * 因此实际峰值约为文件体积的两倍。超过这个量级的多半不是正常电子书：与其让 `readBytes()`
 * 抛 OutOfMemoryError（Error，会直接闪退），不如提前拒绝并给出可读的提示。
 */
private const val MAX_MOBI_FILE_BYTES = 150L * 1024 * 1024

/**
 * 正文记录解压后的总字节上限。
 *
 * PalmDOC/HUFF-CDIC 都是压缩格式，一个几百 KB 的畸形文件可以解压出几十 GB（「解压炸弹」），
 * 之后的 `ByteArray(total)` 就是一次注定失败的巨额分配。
 * 限额取得比图片预算小得多：正文记录里只有文字，一本大部头中文书解压后也就几 MB。
 */
private const val MAX_DECOMPRESSED_BYTES = 64L * 1024 * 1024

/** 一张内联/封面图片（来自图片资源记录）。 */
data class MobiImage(
    val recordIndex: Int,     // PDB 记录绝对下标
    val resourceIndex: Int,   // 相对 firstResource 的 0-based 序号（== recindex - 1）
    val fileName: String,     // EPUB 内文件名，如 image00012.jpg
    val bytes: ByteArray,
    val mime: String,
)

/**
 * 解析后的 MOBI/AZW3 文档：mobi7 原始 HTML + 元数据 + 图片资源（含封面）。
 */
data class MobiDocument(
    val chapters: List<MobiChapter>, // 切分后的章节（标题 + 正文 HTML）
    val title: String,
    val author: String?,
    val description: String?,
    val cover: MobiImage?,          // 封面图片（EXTH 201）
    val images: List<MobiImage>,    // 全部内联图片（按 record index 升序）
    val isKf8: Boolean,             // 是否为组合 mobi7+mobi8（后续阶段用）
)

/** 每条记录尾「trailer」数据项的大小：读末尾 4 字节的变长 7bit 整数。 */
private fun trailingDataEntrySize(data: ByteArray): Int {
    var num = 0
    val start = (data.size - 4).coerceAtLeast(0)
    for (i in start until data.size) {
        val v = data[i].toInt() and 0xFF
        if (v and 0x80 != 0) num = 0
        num = (num shl 7) or (v and 0x7F)
    }
    return num
}

/** 去掉每条正文记录末尾的额外数据（trailers + multibyte）。 */
private fun trimTrailingData(data: ByteArray, header: MobiHeader): ByteArray {
    var out = data
    repeat(header.trailers) {
        val num = trailingDataEntrySize(out)
        if (num in 1..out.size) out = out.copyOf(out.size - num)
    }
    if (header.multibyte && out.isNotEmpty()) {
        val num = (out[out.size - 1].toInt() and 3) + 1
        if (num in 1..out.size) out = out.copyOf(out.size - num)
    }
    return out
}

/** 识别图片资源类型（JPEG/GIF/PNG），非图片返回 null。 */
private fun detectImageType(data: ByteArray): Pair<String, String>? {
    if (data.size < 4) return null
    return when {
        data[0] == 0xFF.toByte() && data[1] == 0xD8.toByte() -> "image/jpeg" to "jpg"
        data[0] == 0x47.toByte() && data[1] == 0x49.toByte() && data[2] == 0x46.toByte() ->
            "image/gif" to "gif"
        data[0] == 0x89.toByte() && data[1] == 0x50.toByte() && data[2] == 0x4E.toByte() &&
            data[3] == 0x47.toByte() -> "image/png" to "png"
        else -> null
    }
}

/**
 * 解析 .mobi / .azw / .azw3 文件，返回 mobi7 正文、元数据与图片资源（含封面）。
 * 阶段范围：不支持纯 KF8（version>=8）、DRM。
 */
fun parseMobi(file: File): MobiDocument {
    if (file.length() > MAX_MOBI_FILE_BYTES) {
        val mb = file.length() / 1024 / 1024
        throw MobiException("文件体积过大（${mb}MB），超出可转换范围")
    }
    val bytes = file.readBytes()
    val pdb = PdbHeader.parse(bytes)
    val record0 = pdb.loadRecord(bytes, 0)
    if (record0.isEmpty()) throw MobiException("文件结构异常，无法解析")

    val fallbackTitle = pdb.name.ifBlank { file.nameWithoutExtension }
    val header = MobiHeader.parse(record0, fallbackTitle)

    if (header.cryptoType == 2) {
        throw MobiException("该文件受 DRM 保护，无法转换")
    }

    val exth = if (header.hasExth) {
        ExthMetadata.parse(record0, header.exthOffset, header.exthLength, header.codepage)
    } else null

    val isPureKf8 = header.version >= 8
    val isKf8 = isPureKf8 || exth?.kf8BoundaryRecord != null
    if (isPureKf8) {
        return parseKf8(pdb, bytes, header, exth, fallbackTitle)
    }

    // 解压正文记录（mobi7）
    val raw = decompressTextRecords(pdb, bytes, header)

    // 提取图片资源（含封面）
    val images = ArrayList<MobiImage>()
    var cover: MobiImage? = null
    val coverOffset = exth?.coverRecordIndex?.takeIf { it >= 0 }
    if (header.firstResource in 1 until pdb.recordCount) {
        for (i in header.firstResource until pdb.recordCount) {
            val rec = pdb.loadRecord(bytes, i)
            val info = detectImageType(rec) ?: continue
            val img = MobiImage(
                recordIndex = i,
                resourceIndex = i - header.firstResource,
                fileName = "image${i.toString().padStart(5, '0')}.${info.second}",
                bytes = rec,
                mime = info.first,
            )
            images.add(img)
            if (coverOffset != null && img.resourceIndex == coverOffset) cover = img
        }
    }

    // 按内联目录（filepos 字节偏移）/ 标题切分章节
    val chapters = splitMobiBytes(raw, header.codepage, images)

    val title = (exth?.updatedTitle?.takeIf { it.isNotBlank() } ?: header.title).ifBlank { fallbackTitle }
    return MobiDocument(chapters, title, exth?.author, exth?.description, cover, images, isKf8)
}

/** 解压并拼接正文记录（mobi7 / KF8 共用）。 */
private fun decompressTextRecords(pdb: PdbHeader, bytes: ByteArray, header: MobiHeader): ByteArray {
    // HUFF/CDIC：每条正文记录是一段独立 Huffman 编码，共用同一套 HUFF 码表 + CDIC 短语字典
    val huffcdic = if (header.compression == 0x4448) HuffCdic(pdb, bytes, header) else null

    val decompressed = ArrayList<ByteArray>(header.textRecordCount)
    for (i in 1..header.textRecordCount) {
        if (i >= pdb.recordCount) break
        val rec = pdb.loadRecord(bytes, i)
        val trimmed = trimTrailingData(rec, header)
        val out = when (header.compression) {
            1 -> trimmed
            2 -> PalmDocLz77.decompress(trimmed)
            0x4448 -> huffcdic!!.unpack(trimmed)
            else -> throw MobiException("不支持的压缩类型：${header.compression}")
        }
        decompressed.add(out)
    }
    // 必须用 Long 累加：单条记录的 size 是 Int，多条相加会溢出成负数，
    // 接着 ByteArray(total) 要么抛 NegativeArraySizeException，要么是一次巨额分配直接 OOM。
    var total = 0L
    for (d in decompressed) total += d.size
    if (total > MAX_DECOMPRESSED_BYTES) {
        throw MobiException("该文件解压后体积异常（${total / 1024 / 1024}MB），无法转换")
    }
    val raw = ByteArray(total.toInt())
    var off = 0
    for (d in decompressed) {
        System.arraycopy(d, 0, raw, off, d.size)
        off += d.size
    }
    return raw
}

/** 解析纯 KF8（AZW3）：碎片重建 + 图片 + 封面，输出完整 XHTML 章节。 */
private fun parseKf8(
    pdb: PdbHeader,
    bytes: ByteArray,
    header: MobiHeader,
    exth: ExthMetadata?,
    fallbackTitle: String,
): MobiDocument {
    if (header.fdst == 0 || header.skelidx == 0 || header.fragidx == 0) {
        throw MobiException("该 AZW3 缺少 KF8 结构信息，无法解析")
    }
    val rawMl = decompressTextRecords(pdb, bytes, header)

    // 提取图片（资源范围 [firstResource, fdst)），跳过字体等非图片记录
    val images = ArrayList<MobiImage>()
    var cover: MobiImage? = null
    val coverOffset = exth?.coverRecordIndex?.takeIf { it >= 0 }
    if (header.firstResource in 1 until header.fdst && header.fdst <= pdb.recordCount) {
        for (i in header.firstResource until header.fdst) {
            val rec = pdb.loadRecord(bytes, i)
            val info = detectImageType(rec) ?: continue
            val img = MobiImage(
                recordIndex = i,
                resourceIndex = i - header.firstResource,
                fileName = "image${i.toString().padStart(5, '0')}.${info.second}",
                bytes = rec,
                mime = info.first,
            )
            images.add(img)
            if (coverOffset != null && img.resourceIndex == coverOffset) cover = img
        }
    }

    val chapters = Kf8Processor.parse(pdb, bytes, rawMl, header, images)
    if (chapters.isEmpty()) throw MobiException("无法从该文件重建章节内容")

    val title = (exth?.updatedTitle?.takeIf { it.isNotBlank() } ?: header.title).ifBlank { fallbackTitle }
    return MobiDocument(chapters, title, exth?.author, exth?.description, cover, images, isKf8 = true)
}
