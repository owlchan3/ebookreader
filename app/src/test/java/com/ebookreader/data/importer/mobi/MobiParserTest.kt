package com.ebookreader.data.importer.mobi

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

class MobiParserTest {

    // ── Helper: build minimal PDB container from records ──
    private fun buildPdb(name: String, records: List<ByteArray>): ByteArray {
        val headerSize = 78 + records.size * 8
        val totalSize = headerSize + records.sumOf { it.size }
        val buf = ByteBuffer.allocate(totalSize).order(ByteOrder.BIG_ENDIAN)
        val nameBytes = name.toByteArray(Charsets.US_ASCII)
        buf.position(0)
        buf.put(nameBytes, 0, minOf(nameBytes.size, 32))
        buf.position(60)
        buf.put("BOOK".toByteArray(Charsets.US_ASCII))
        buf.put("MOBI".toByteArray(Charsets.US_ASCII))
        buf.putShort(76, records.size.toShort())

        var offset = headerSize
        for (i in records.indices) {
            buf.putInt(78 + i * 8, offset)
            offset += records[i].size
        }
        buf.position(headerSize)
        for (rec in records) buf.put(rec)
        return buf.array()
    }

    private fun buildMobiRecord0(
        compression: Int = 1,
        textRecordCount: Int = 1,
        cryptoType: Int = 0,
        codepage: Int = 65001,
        version: Int = 6,
        title: String = "测试电子书",
        exthBytes: ByteArray? = null,
        huffRecordOffset: Int = 0,
        huffRecordCount: Int = 0,
        fdst: Int = 0,
        skelidx: Int = 0,
        fragidx: Int = 0,
    ): ByteArray {
        val headerLen = 0x100 // 256 bytes -> mobiEnd = 0x110 (> 0x108), safely past KF8 fields
        val mobiEnd = 16 + headerLen
        val exthLen = exthBytes?.size ?: 0
        val titleBytes = title.toByteArray(Charsets.UTF_8)
        val titleOffset = mobiEnd + exthLen
        val total = titleOffset + titleBytes.size
        val buf = ByteBuffer.allocate(total).order(ByteOrder.BIG_ENDIAN)

        // PalmDOC 16-byte header
        buf.putShort(0x00, compression.toShort())
        buf.putShort(0x08, textRecordCount.toShort())
        buf.putShort(0x0C, cryptoType.toShort())

        // MOBI header
        buf.position(0x10)
        buf.put("MOBI".toByteArray(Charsets.US_ASCII))
        buf.putInt(0x14, headerLen)
        buf.putInt(0x1C, codepage)
        buf.putInt(0x24, version)
        buf.putInt(0x54, titleOffset)
        buf.putInt(0x58, titleBytes.size)
        buf.putInt(0x68, version) // minVersion
        buf.putInt(0x6C, textRecordCount + 1) // firstResource
        if (huffRecordOffset > 0) buf.putInt(0x70, huffRecordOffset)
        if (huffRecordCount > 0) buf.putInt(0x74, huffRecordCount)
        if (exthBytes != null) {
            buf.putInt(0x80, 0x40) // hasExth flag
        }
        if (fdst > 0) buf.putInt(0xC0, fdst)
        if (fragidx > 0) buf.putInt(0xF8, fragidx)
        if (skelidx > 0) buf.putInt(0xFC, skelidx)

        if (exthBytes != null) {
            buf.position(mobiEnd)
            buf.put(exthBytes)
        }
        buf.position(titleOffset)
        buf.put(titleBytes)
        return buf.array()
    }

    private fun buildExth(vararg items: Pair<Int, ByteArray>): ByteArray {
        val body = ByteArrayOutputStream()
        for ((id, payload) in items) {
            val itemLen = 8 + payload.size
            val b = ByteBuffer.allocate(itemLen).order(ByteOrder.BIG_ENDIAN)
            b.putInt(id)
            b.putInt(itemLen)
            b.put(payload)
            body.write(b.array())
        }
        val bodyBytes = body.toByteArray()
        val total = 12 + bodyBytes.size
        val out = ByteBuffer.allocate(total).order(ByteOrder.BIG_ENDIAN)
        out.put("EXTH".toByteArray(Charsets.US_ASCII))
        out.putInt(total)
        out.putInt(items.size)
        out.put(bodyBytes)
        return out.array()
    }

    // ── PdbHeader tests ──

    @Test(expected = MobiException::class)
    fun pdbHeader_rejectsTooShortInput() {
        PdbHeader.parse(ByteArray(40))
    }

    @Test
    fun pdbHeader_clampsTruncatedRecordTable_andHandlesOutOfBoundsLoadRecord() {
        val bytes = ByteArray(78 + 8) // claims 5 records, only room for 1
        ByteBuffer.wrap(bytes).order(ByteOrder.BIG_ENDIAN).apply {
            putShort(76, 5)
            putInt(78, 86)
        }
        val pdb = PdbHeader.parse(bytes)
        assertEquals(1, pdb.recordCount)
        assertEquals(0, pdb.loadRecord(bytes, -1).size)
        assertEquals(0, pdb.loadRecord(bytes, 99).size)
        assertEquals(0, pdb.loadRecord(bytes, 0).size) // start == fileLength -> empty
    }

    // ── MobiHeader tests ──

    @Test
    fun mobiHeader_fallsBackToPalmDocWhenRecordTooShort() {
        val shortRec = ByteArray(24)
        ByteBuffer.wrap(shortRec).order(ByteOrder.BIG_ENDIAN).apply {
            putShort(0, 2) // LZ77
            putShort(8, 3)
            position(16)
            put("MOBI".toByteArray(Charsets.US_ASCII))
        }
        val header = MobiHeader.parse(shortRec, "FallbackBook")
        assertFalse(header.isMobi)
        assertEquals("FallbackBook", header.title)
        assertEquals(2, header.compression)
        assertEquals(3, header.textRecordCount)
    }

    @Test
    fun mobiHeader_guardsTitleOffsetOverflow() {
        val rec0 = buildMobiRecord0(title = "正常书名")
        ByteBuffer.wrap(rec0).order(ByteOrder.BIG_ENDIAN).apply {
            putInt(0x54, Int.MAX_VALUE - 4)
            putInt(0x58, 100) // int32 overflow -> negative if not widened to Long
        }
        val header = MobiHeader.parse(rec0, "安全兜底书名")
        assertEquals("安全兜底书名", header.title)
    }

    // ── ExthMetadata tests ──

    @Test
    fun exth_parsesMetadataAndGuardsIntegerOverflow() {
        val coverIdx = ByteBuffer.allocate(4).order(ByteOrder.BIG_ENDIAN).putInt(2).array()
        val exth = buildExth(
            100 to "鲁迅".toByteArray(Charsets.UTF_8),
            103 to "短篇小说集".toByteArray(Charsets.UTF_8),
            503 to "呐喊".toByteArray(Charsets.UTF_8),
            201 to coverIdx,
        )
        val parsed = ExthMetadata.parse(exth, 0, exth.size, 65001)
        assertNotNull(parsed)
        assertEquals("鲁迅", parsed!!.author)
        assertEquals("短篇小说集", parsed.description)
        assertEquals("呐喊", parsed.updatedTitle)
        assertEquals(2, parsed.coverRecordIndex)

        // Malicious offset + length overflow returns null instead of crashing
        assertNull(ExthMetadata.parse(exth, Int.MAX_VALUE - 2, 100, 65001))
    }

    // ── PalmDocLz77 tests ──

    @Test
    fun palmDocLz77_decompressesLiteralsSpaceRunsAndBackReferences() {
        // "A" + verbatim 2 ("BC") + space+'d' (0xC0 | 'd' -> 0xE4) + back-ref (dist=1, len=3 -> "ddd")
        // back-ref pair: 0x8000 | (dist << 3) | (len - 3) = 0x8008 -> [0x80, 0x08]
        val input = byteArrayOf(
            'A'.code.toByte(),
            0x02, 'B'.code.toByte(), 'C'.code.toByte(),
            ('d'.code or 0x80).toByte(),
            0x80.toByte(), 0x08,
        )
        val out = PalmDocLz77.decompress(input)
        assertArrayEquals("ABC dddd".toByteArray(Charsets.US_ASCII), out)
    }

    @Test
    fun palmDocLz77_ignoresOutOfBoundsBackReferenceWithoutThrowing() {
        // Back-reference with distance=50 when output is only 1 byte long
        val pair = 0x8000 or (50 shl 3) or 0
        val input = byteArrayOf('X'.code.toByte(), (pair shr 8).toByte(), (pair and 0xFF).toByte())
        val out = PalmDocLz77.decompress(input)
        assertArrayEquals("X".toByteArray(Charsets.US_ASCII), out)
    }

    // ── HuffCdic decompression & StackOverflow depth guard tests ──

    @Test
    fun huffCdic_decompressesPhraseAndGuardsDeepRecursion() {
        // Build an 8-bit fixed-width HUFF table where byte (255 - r) maps to dictionary[r]
        val off1 = 24
        val off2 = off1 + 256 * 4
        val huff = ByteBuffer.allocate(off2 + 32 * 8).order(ByteOrder.BIG_ENDIAN).apply {
            put("HUFF".toByteArray(Charsets.US_ASCII))
            putInt(0x18)
            putInt(off1)
            putInt(off2)
            position(off1)
            val entry = (255 shl 8) or 0x80 or 8
            repeat(256) { putInt(entry) }
        }.array()

        // Build CDIC with 35 phrases: 0 -> 1 -> ... -> 33 -> 34 ("OK")
        val phraseCount = 35
        val offsetsTableSize = phraseCount * 2
        val body = ByteArrayOutputStream()
        val relOffsets = IntArray(phraseCount)
        for (r in 0 until phraseCount) {
            relOffsets[r] = offsetsTableSize + body.size()
            if (r < phraseCount - 1) {
                // Compressed phrase referencing (r + 1)
                body.write(0x00)
                body.write(0x01) // decompressed=false, len=1
                body.write(255 - (r + 1))
            } else {
                // Terminal decompressed phrase "OK"
                body.write(0x80)
                body.write(0x02) // decompressed=true, len=2
                body.write("OK".toByteArray(Charsets.US_ASCII))
            }
        }
        val cdicPayload = body.toByteArray()
        val cdic = ByteBuffer.allocate(16 + offsetsTableSize + cdicPayload.size).order(ByteOrder.BIG_ENDIAN).apply {
            put("CDIC".toByteArray(Charsets.US_ASCII))
            putInt(0x10)
            putInt(phraseCount)
            putInt(8) // bits -> capacity 256
            for (o in relOffsets) putShort(o.toShort())
            put(cdicPayload)
        }.array()

        val rec0 = buildMobiRecord0(
            compression = 0x4448,
            textRecordCount = 1,
            huffRecordOffset = 2,
            huffRecordCount = 2,
        )
        val pdbBytes = buildPdb("huff_test", listOf(rec0, ByteArray(1), huff, cdic))
        val pdb = PdbHeader.parse(pdbBytes)
        val header = MobiHeader.parse(pdb.loadRecord(pdbBytes, 0), "huff_test")
        val decoder = HuffCdic(pdb, pdbBytes, header)

        // Direct terminal phrase 34 succeeds
        assertArrayEquals("OK".toByteArray(Charsets.US_ASCII), decoder.unpack(byteArrayOf((255 - 34).toByte())))

        // 34-level nested chain exceeds MAX_PHRASE_DEPTH (32) -> MobiException instead of StackOverflowError
        try {
            decoder.unpack(byteArrayOf((255 - 0).toByte()))
            fail("Expected MobiException for deeply nested HUFF/CDIC phrases")
        } catch (e: MobiException) {
            assertTrue(e.message.orEmpty().contains("嵌套过深"))
        }
    }

    // ── Kf8Processor OOM / bounds guard tests ──

    @Test
    fun kf8Processor_rejectsMaliciousFdstFlowCountBeforeAllocating() {
        // Construct an FDST record claiming 100_000_000 flows in a 20-byte buffer
        val fdstRec = ByteBuffer.allocate(20).order(ByteOrder.BIG_ENDIAN).apply {
            put("FDST".toByteArray(Charsets.US_ASCII))
            putInt(12)
            putInt(100_000_000)
        }.array()
        val rec0 = buildMobiRecord0(version = 8, textRecordCount = 1, fdst = 2, skelidx = 3, fragidx = 4)
        val pdbBytes = buildPdb("bad_kf8", listOf(rec0, "<html></html>".toByteArray(), fdstRec))
        val pdb = PdbHeader.parse(pdbBytes)
        val header = MobiHeader.parse(pdb.loadRecord(pdbBytes, 0), "bad_kf8")

        try {
            Kf8Processor.parse(pdb, pdbBytes, "<html></html>".toByteArray(), header, emptyList())
            fail("Expected MobiException for malicious FDST numFlows")
        } catch (e: MobiException) {
            assertTrue(e.message.orEmpty().contains("FDST"))
        }
    }

    // ── MobiHtml & HtmlToText tests ──

    @Test
    fun mobiHtml_rejectsDeepDomNestingInsteadOfStackOverflow() {
        val depth = 270
        val sb = StringBuilder()
        sb.append("<html><body>")
        repeat(depth) { sb.append("<div>") }
        sb.append("<h1>第一章</h1><p>正文内容一</p><h1>第二章</h1><p>正文内容二</p>")
        repeat(depth) { sb.append("</div>") }
        sb.append("</body></html>")

        try {
            splitMobiHtml(sb.toString(), emptyList())
            fail("Expected MobiException for deeply nested DOM")
        } catch (e: MobiException) {
            assertTrue(e.message.orEmpty().contains("嵌套"))
        }
    }

    @Test
    fun htmlToPlainText_normalizesBlocksAndBlankLines() {
        val html = "<h1>标题</h1><p>第一段</p><br/><br/><br/><p>第二段</p>"
        val text = htmlToPlainText(html)
        assertEquals("标题\n\n第一段\n\n第二段", text)
    }

    // ── End-to-end synthetic MOBI7 & DRM test ──

    @Test
    fun parseMobi_parsesMinimalMobi7AndRejectsDrm() {
        val bodyHtml = (
            "<html><body>" +
                "<p>第一章 开始</p><p>${"这是第一章正文内容。".repeat(20)}</p>" +
                "<mbp:pagebreak/>" +
                "<p>第二章 发展</p><p>${"这是第二章正文内容。".repeat(20)}</p>" +
                "</body></html>"
            ).toByteArray(Charsets.UTF_8)
        val exth = buildExth(
            100 to "测试作者".toByteArray(Charsets.UTF_8),
            503 to "合成测试书".toByteArray(Charsets.UTF_8),
        )
        val rec0 = buildMobiRecord0(compression = 1, textRecordCount = 1, title = "旧标题", exthBytes = exth)
        val pdbBytes = buildPdb("fallback", listOf(rec0, bodyHtml))

        val tmp = File.createTempFile("ebookreader_test_", ".mobi")
        try {
            tmp.writeBytes(pdbBytes)
            val doc = parseMobi(tmp)
            assertFalse(doc.isKf8)
            assertEquals("合成测试书", doc.title)
            assertEquals("测试作者", doc.author)
            assertEquals(2, doc.chapters.size)
        } finally {
            tmp.delete()
        }

        // DRM file must be rejected cleanly
        val drmRec0 = buildMobiRecord0(compression = 1, textRecordCount = 1, cryptoType = 2)
        val drmTmp = File.createTempFile("ebookreader_drm_", ".mobi")
        try {
            drmTmp.writeBytes(buildPdb("drm", listOf(drmRec0, bodyHtml)))
            try {
                parseMobi(drmTmp)
                fail("Expected MobiException for DRM file")
            } catch (e: MobiException) {
                assertTrue(e.message.orEmpty().contains("DRM"))
            }
        } finally {
            drmTmp.delete()
        }
    }
}
