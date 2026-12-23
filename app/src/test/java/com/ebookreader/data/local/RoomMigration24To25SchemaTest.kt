package com.ebookreader.data.local

import com.ebookreader.domain.decompose.DecomposeJsonCodec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 校验 Room 24.json -> 25.json Schema 导出与多报告/实体账本设计契约一致，
 * 防止后续改动表结构时遗漏导出 Schema 或破坏索引/外键名称。
 */
class RoomMigration24To25SchemaTest {

    private fun loadSchema(version: Int): Map<*, *> {
        val candidates = listOf(
            File("schemas/com.ebookreader.data.local.AppDatabase/$version.json"),
            File("app/schemas/com.ebookreader.data.local.AppDatabase/$version.json"),
        )
        val file = candidates.firstOrNull { it.exists() }
            ?: error("Schema $version.json not found in ${candidates.map { it.absolutePath }}")
        val parsed = DecomposeJsonCodec.tryParseJson(file.readText(Charsets.UTF_8))
        return parsed as? Map<*, *> ?: error("Invalid schema JSON for v$version")
    }

    @Suppress("UNCHECKED_CAST")
    private fun findTable(schema: Map<*, *>, tableName: String): Map<String, Any?> {
        val db = schema["database"] as Map<String, Any?>
        val entities = db["entities"] as List<Map<String, Any?>>
        return entities.firstOrNull { it["tableName"] == tableName }
            ?: error("Table $tableName missing from schema")
    }

    @Test
    @Suppress("UNCHECKED_CAST")
    fun schema25_bookDecompositionSupportsMultiReportAndChapterEntitiesHasCascadeFk() {
        val v24 = loadSchema(24)
        val v25 = loadSchema(25)

        // v24: book_decomposition 主键是 bookId
        val oldDecomp = findTable(v24, "book_decomposition")
        val oldPk = (oldDecomp["primaryKey"] as Map<String, Any?>)["columnNames"] as List<String>
        assertEquals(listOf("bookId"), oldPk)

        // v25: book_decomposition 主键演进为自增 id，并新增多报告/模态/原句池/校验列与双索引
        val newDecomp = findTable(v25, "book_decomposition")
        val newPk = newDecomp["primaryKey"] as Map<String, Any?>
        assertEquals(true, newPk["autoGenerate"])
        assertEquals(listOf("id"), newPk["columnNames"])

        val decompCols = (newDecomp["fields"] as List<Map<String, Any?>>).map { it["columnName"] as String }.toSet()
        assertTrue(
            decompCols.containsAll(
                listOf(
                    "id", "bookId", "bookType", "modality", "tier",
                    "reportTitle", "focusPrompt", "focusPresetId",
                    "outlineJson", "chapterSummariesJson", "bookSummary",
                    "quotePoolJson", "verificationJson", "status", "updatedAt",
                )
            )
        )
        val decompIndices = (newDecomp["indices"] as List<Map<String, Any?>>).map { it["name"] as String }.toSet()
        assertTrue("index_book_decomposition_bookId" in decompIndices)
        assertTrue("index_book_decomposition_bookId_status_updatedAt" in decompIndices)

        // v25: 新增 chapter_entities 表，带 ON DELETE CASCADE 外键指向 book_decomposition(id)
        val ledger = findTable(v25, "chapter_entities")
        val ledgerCols = (ledger["fields"] as List<Map<String, Any?>>).map { it["columnName"] as String }.toSet()
        assertEquals(
            setOf("id", "decompositionId", "bookId", "chapterIndex", "chapterTitle", "entityName", "entityType", "roleOrAction", "quoteSnippet"),
            ledgerCols,
        )
        val fks = ledger["foreignKeys"] as List<Map<String, Any?>>
        assertEquals(1, fks.size)
        assertEquals("book_decomposition", fks[0]["table"])
        assertEquals("CASCADE", fks[0]["onDelete"])
        assertEquals(listOf("decompositionId"), fks[0]["columns"])
        assertEquals(listOf("id"), fks[0]["referencedColumns"])

        val ledgerIndices = (ledger["indices"] as List<Map<String, Any?>>).map { it["name"] as String }.toSet()
        assertNotNull(ledgerIndices)
        assertEquals(
            setOf(
                "index_chapter_entities_bookId",
                "index_chapter_entities_decompositionId",
                "index_chapter_entities_bookId_entityName",
                "index_chapter_entities_decompositionId_chapterIndex",
            ),
            ledgerIndices,
        )
    }
}
