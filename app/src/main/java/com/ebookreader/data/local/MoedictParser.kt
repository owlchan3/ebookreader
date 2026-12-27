package com.ebookreader.data.local

import android.content.Context
import com.ebookreader.domain.model.DictionaryDefinition
import com.ebookreader.domain.model.DictionaryEntry
import org.json.JSONArray
import java.io.File
import java.io.InputStream

/**
 * 离线中文-中文词典（教育部《重編國語辭典修訂本》，萌典整理版）。
 * 数据为 `assets/dictionaries/moedict.jsonl`（每行一条词条，简体已转换）。
 *
 * 每行格式：`简体 \t 繁体 \t <异读JSON数组>`，其中 JSON 数组形如
 * `[{"p":"拼音","d":[{"d":"释义","t":"词性","q":["例句","典故"]}]}]`。
 *
 * 通过 [DiskLineDictionaryIndex] 在 `filesDir/dictionaries/` 构建紧凑磁盘偏移索引，
 * 单次查词直接 `RandomAccessFile.seek` 读取目标行（<5ms），常驻堆内存接近 0MB。
 */
class MoedictParser internal constructor(
    private val diskIndex: DiskLineDictionaryIndex,
) {
    constructor(context: Context) : this(
        createDiskIndex(
            dictDir = File(context.applicationContext.filesDir, "dictionaries"),
            openAsset = { context.applicationContext.assets.open(ASSET_PATH) },
        )
    )

    companion object {
        private const val ASSET_PATH = "dictionaries/moedict.jsonl"
        private const val DATA_FILE_NAME = "moedict.jsonl"
        private const val INDEX_FILE_NAME = "moedict.idx"
        private const val SOURCE_LABEL = "教育部《重編國語辭典修訂本》"

        internal fun createDiskIndex(
            dictDir: File,
            openAsset: () -> InputStream,
        ): DiskLineDictionaryIndex = DiskLineDictionaryIndex(
            dataFile = File(dictDir, DATA_FILE_NAME),
            indexFile = File(dictDir, INDEX_FILE_NAME),
            openAsset = openAsset,
            extractKeys = ::extractMoedictKeys,
        )

        internal fun extractMoedictKeys(line: String): List<String> {
            val t1 = line.indexOf('\t')
            if (t1 <= 0) return emptyList()
            val t2 = line.indexOf('\t', t1 + 1)
            if (t2 <= t1) return emptyList()
            val simp = line.substring(0, t1)
            val trad = line.substring(t1 + 1, t2)
            return if (trad != simp && trad.isNotEmpty()) listOf(simp, trad) else listOf(simp)
        }
    }

    /** 精确匹配（简体 / 繁体均可）。未命中返回 null。 */
    suspend fun lookup(query: String): DictionaryEntry? {
        val key = query.trim()
        if (key.isEmpty()) return null
        val line = diskIndex.lookupLine(key) ?: return null
        return parseEntry(key, line)
    }

    internal fun parseEntry(matchedWord: String, line: String): DictionaryEntry? {
        val t1 = line.indexOf('\t')
        if (t1 < 0) return null
        val t2 = line.indexOf('\t', t1 + 1)
        if (t2 < 0) return null
        val hJson = line.substring(t2 + 1)
        return try {
            val hArr = JSONArray(hJson)
            val phonetics = mutableListOf<String>()
            val defs = mutableListOf<DictionaryDefinition>()
            for (i in 0 until hArr.length()) {
                val h = hArr.optJSONObject(i) ?: continue
                val pinyin = h.optString("p", "").trim()
                if (pinyin.isNotEmpty() && pinyin !in phonetics) phonetics.add(pinyin)
                val dArr = h.optJSONArray("d") ?: continue
                for (j in 0 until dArr.length()) {
                    val d = dArr.optJSONObject(j) ?: continue
                    val defText = d.optString("d", "").trim()
                    if (defText.isEmpty()) continue
                    val type = d.optString("t", "").trim().ifEmpty { null }
                    val qArr = d.optJSONArray("q")
                    val examples = mutableListOf<String>()
                    if (qArr != null) {
                        for (k in 0 until qArr.length()) {
                            val ex = qArr.optString(k, "").trim()
                            if (ex.isNotEmpty()) examples.add(ex)
                        }
                    }
                    defs.add(DictionaryDefinition(defText, type, examples))
                }
            }
            if (defs.isEmpty()) return null
            DictionaryEntry(
                word = matchedWord,
                phonetic = phonetics.joinToString(" / ").ifEmpty { null },
                definitions = defs,
                source = SOURCE_LABEL,
            )
        } catch (_: Exception) {
            null
        }
    }
}
