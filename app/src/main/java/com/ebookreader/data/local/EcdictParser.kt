package com.ebookreader.data.local

import android.content.Context
import com.ebookreader.domain.model.DictionaryDefinition
import com.ebookreader.domain.model.DictionaryEntry
import org.json.JSONObject
import java.io.File
import java.io.InputStream

/**
 * 离线英汉词典（ECDICT 常用词子集）。
 * 数据为 `assets/dictionaries/ecdict.jsonl`（每行一条词条）。
 *
 * 每行格式：`小写词头 \t {"w":"原始词头","p":"音标","t":"中文翻译(多行)"}`。
 *
 * 通过 [DiskLineDictionaryIndex] 在 `filesDir/dictionaries/` 构建紧凑磁盘偏移索引，
 * 支持大小写无关精确查询及常见英文屈折词形还原回退（-s/-es/-ies/-ed/-ied/-ing）。
 */
class EcdictParser internal constructor(
    private val diskIndex: DiskLineDictionaryIndex,
) {
    constructor(context: Context) : this(
        createDiskIndex(
            dictDir = File(context.applicationContext.filesDir, "dictionaries"),
            openAsset = { context.applicationContext.assets.open(ASSET_PATH) },
        )
    )

    companion object {
        private const val ASSET_PATH = "dictionaries/ecdict.jsonl"
        private const val DATA_FILE_NAME = "ecdict.jsonl"
        private const val INDEX_FILE_NAME = "ecdict.idx"
        private const val SOURCE_LABEL = "ECDICT 英汉词典"

        internal fun createDiskIndex(
            dictDir: File,
            openAsset: () -> InputStream,
        ): DiskLineDictionaryIndex = DiskLineDictionaryIndex(
            dataFile = File(dictDir, DATA_FILE_NAME),
            indexFile = File(dictDir, INDEX_FILE_NAME),
            openAsset = openAsset,
            extractKeys = ::extractEcdictKeys,
        )

        internal fun extractEcdictKeys(line: String): List<String> {
            val t = line.indexOf('\t')
            if (t <= 0) return emptyList()
            return listOf(line.substring(0, t))
        }

        /**
         * 生成有序查词候选：首项为精确小写词形，后续为常见英文屈折词形还原候选。
         */
        internal fun buildLookupCandidates(rawQuery: String): List<String> {
            val lower = rawQuery.trim().lowercase()
            if (lower.isEmpty()) return emptyList()
            val out = LinkedHashSet<String>(8)
            out.add(lower)
            if (lower.length <= 3 || !lower.all { it in 'a'..'z' || it == '-' || it == '\'' }) {
                return out.toList()
            }
            if (lower.endsWith("'s")) {
                out.add(lower.dropLast(2))
            }
            if (lower.endsWith("ies") && lower.length > 4) {
                out.add(lower.dropLast(3) + "y")
            }
            if (lower.endsWith("ves") && lower.length > 4) {
                out.add(lower.dropLast(3) + "f")
                out.add(lower.dropLast(3) + "fe")
            }
            if (lower.endsWith("es") && lower.length > 3) {
                out.add(lower.dropLast(2))
            }
            if (lower.endsWith("s") && !lower.endsWith("ss") && lower.length > 3) {
                out.add(lower.dropLast(1))
            }
            if (lower.endsWith("ied") && lower.length > 4) {
                out.add(lower.dropLast(3) + "y")
            }
            if (lower.endsWith("ed") && lower.length > 4) {
                val stem = lower.dropLast(2)
                out.add(stem)
                out.add(stem + "e")
                if (stem.length >= 2 && stem[stem.length - 1] == stem[stem.length - 2]) {
                    out.add(stem.dropLast(1))
                }
            }
            if (lower.endsWith("ing") && lower.length > 5) {
                val stem = lower.dropLast(3)
                out.add(stem)
                out.add(stem + "e")
                if (stem.length >= 2 && stem[stem.length - 1] == stem[stem.length - 2]) {
                    out.add(stem.dropLast(1))
                }
            }
            if (lower.endsWith("er") && lower.length > 4) {
                val stem = lower.dropLast(2)
                out.add(stem)
                out.add(stem + "e")
            }
            if (lower.endsWith("est") && lower.length > 5) {
                val stem = lower.dropLast(3)
                out.add(stem)
                out.add(stem + "e")
            }
            return out.toList()
        }
    }

    /** 小写精确匹配，未命中时按常见词形还原回退。未命中返回 null。 */
    suspend fun lookup(query: String): DictionaryEntry? {
        val candidates = buildLookupCandidates(query)
        if (candidates.isEmpty()) return null
        val (_, line) = diskIndex.lookupFirstLine(candidates) ?: return null
        return parseEntry(line)
    }

    internal fun parseEntry(line: String): DictionaryEntry? {
        val t = line.indexOf('\t')
        if (t < 0) return null
        return try {
            val o = JSONObject(line.substring(t + 1))
            val word = o.optString("w", "").trim()
            val phonetic = o.optString("p", "").trim().ifEmpty { null }
            val translation = o.optString("t", "").trim()
            if (word.isEmpty() || translation.isEmpty()) return null
            val defs = translation.split("\n")
                .map { it.trim() }
                .filter { it.isNotEmpty() }
                .map { DictionaryDefinition(it) }
            if (defs.isEmpty()) return null
            DictionaryEntry(
                word = word,
                phonetic = phonetic,
                definitions = defs,
                source = SOURCE_LABEL,
            )
        } catch (_: Exception) {
            null
        }
    }
}
