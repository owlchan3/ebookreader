package com.ebookreader.domain.decompose

import com.ebookreader.domain.model.ChapterEntityLedger
import com.ebookreader.domain.model.DecomposedChapter
import com.ebookreader.domain.model.FactVerificationReport
import com.ebookreader.domain.model.OutlineNode
import com.ebookreader.domain.model.SalvagedQuote

/**
 * 拆书引擎纯 Kotlin JSON 编解码与容错解析器（零 `org.json` / Android 依赖）。
 *
 * 遵循 `docs/lessons-learned.md` #15：避免调用 Android stub 中的 `org.json`，
 * 确保全部解析/序列化逻辑可在 JVM 单元测试中秒级直跑，并能兼容 LLM 输出的
 * Markdown 代码块包裹、尾逗号、JSON 数组直出及旧版 `【梗概】` 文本回退。
 */
object DecomposeJsonCodec {

    data class PackedMapResult(
        val chapters: List<DecomposedChapter>,
        val entities: List<ChapterEntityLedger>,
        val quotes: List<SalvagedQuote>,
    )

    // ── 1. Map 打包结果解析（支持 JSON 优先 + 旧版【梗概】兜底） ──────────

    fun parsePackedMapResponse(
        raw: String,
        segments: List<DynamicMapPacker.ChapterSegment>,
        bookId: Long,
        decompositionId: Long,
        quoteCategory: String = "quote",
    ): PackedMapResult {
        val stripped = stripCodeFences(raw)
        val parsed = tryParseJson(stripped)
        val chapterObjs: List<Map<String, Any?>> = when (parsed) {
            is Map<*, *> -> {
                @Suppress("UNCHECKED_CAST")
                val arr = (parsed["chapters"] ?: parsed["items"] ?: parsed["results"]) as? List<*>
                arr?.mapNotNull { it as? Map<String, Any?> } ?: listOf(parsed as Map<String, Any?>)
            }
            is List<*> -> parsed.mapNotNull { @Suppress("UNCHECKED_CAST") (it as? Map<String, Any?>) }
            else -> emptyList()
        }

        if (chapterObjs.isNotEmpty()) {
            return mapJsonObjectsToResults(chapterObjs, segments, bookId, decompositionId, quoteCategory)
        }

        // Fallback：LLM 未返回合法 JSON（如用户自定义了旧版【梗概】提示词）
        return parseLegacySectionsFallback(raw, segments, bookId, decompositionId)
    }

    private fun mapJsonObjectsToResults(
        objs: List<Map<String, Any?>>,
        segments: List<DynamicMapPacker.ChapterSegment>,
        bookId: Long,
        decompositionId: Long,
        quoteCategory: String,
    ): PackedMapResult {
        val chapters = mutableListOf<DecomposedChapter>()
        val entities = mutableListOf<ChapterEntityLedger>()
        val quotes = mutableListOf<SalvagedQuote>()

        val segmentByIndex = segments.associateBy { it.chapterIndex }
        val usedSegments = HashSet<Int>()

        for ((pos, obj) in objs.withIndex()) {
            val rawIdx = (obj["chapterIndex"] as? Number)?.toInt()
                ?: (obj["index"] as? Number)?.toInt()
            val rawTitle = (obj["title"] as? String)?.trim().orEmpty()

            val seg = when {
                rawIdx != null && segmentByIndex.containsKey(rawIdx) -> segmentByIndex[rawIdx]
                rawTitle.isNotEmpty() -> segments.firstOrNull {
                    it.title.equals(rawTitle, ignoreCase = true) ||
                        it.displayTag.equals(rawTitle, ignoreCase = true) ||
                        rawTitle.contains(it.title) ||
                        it.title.contains(rawTitle)
                }
                pos < segments.size -> segments[pos]
                else -> segments.lastOrNull()
            }
            val effectiveIndex = seg?.chapterIndex ?: rawIdx ?: pos
            val effectiveTitle = seg?.title ?: rawTitle.ifBlank { "第 ${effectiveIndex + 1} 章" }
            val effectiveChars = seg?.totalChapterChars ?: 0
            if (seg != null) usedSegments.add(seg.chapterIndex)

            val summary = (obj["summary"] as? String)?.trim().orEmpty()
            val eventsList = extractStringList(obj["events"])
            val eventsStr = eventsList.joinToString("；")

            val entityNames = LinkedHashSet<String>()
            val rawEntities = obj["entities"] ?: obj["characters"]
            when (rawEntities) {
                is List<*> -> {
                    for (item in rawEntities) {
                        when (item) {
                            is Map<*, *> -> {
                                val name = (item["name"] as? String)?.trim().orEmpty()
                                val type = (item["type"] as? String)?.trim()?.ifBlank { "character" } ?: "character"
                                val role = ((item["role"] ?: item["action"] ?: item["desc"]) as? String)?.trim().orEmpty()
                                val snippet = (item["quote"] as? String)?.trim().orEmpty()
                                if (name.length >= 2) {
                                    entityNames.add(name)
                                    entities.add(
                                        ChapterEntityLedger(
                                            decompositionId = decompositionId,
                                            bookId = bookId,
                                            chapterIndex = effectiveIndex,
                                            chapterTitle = effectiveTitle,
                                            entityName = name,
                                            entityType = type,
                                            roleOrAction = role.ifBlank { summary.take(80) },
                                            quoteSnippet = snippet,
                                        )
                                    )
                                }
                            }
                            is String -> {
                                val cleaned = item.trim()
                                if (cleaned.length >= 2) {
                                    entityNames.add(cleaned)
                                    entities.add(
                                        ChapterEntityLedger(
                                            decompositionId = decompositionId,
                                            bookId = bookId,
                                            chapterIndex = effectiveIndex,
                                            chapterTitle = effectiveTitle,
                                            entityName = cleaned,
                                            entityType = "character",
                                            roleOrAction = eventsStr.ifBlank { summary.take(80) },
                                            quoteSnippet = "",
                                        )
                                    )
                                }
                            }
                        }
                    }
                }
                is String -> {
                    rawEntities.split('、', ',', '，', '；', ';', '\n')
                        .map { it.trim() }
                        .filter { it.length >= 2 }
                        .forEach { name ->
                            entityNames.add(name)
                            entities.add(
                                ChapterEntityLedger(
                                    decompositionId = decompositionId,
                                    bookId = bookId,
                                    chapterIndex = effectiveIndex,
                                    chapterTitle = effectiveTitle,
                                    entityName = name,
                                    entityType = "character",
                                    roleOrAction = eventsStr.ifBlank { summary.take(80) },
                                    quoteSnippet = "",
                                )
                            )
                        }
                }
            }

            // 原句池打捞（单条 quote 字符串或 quotes 数组）
            val quoteCandidates = buildList {
                (obj["quote"] as? String)?.trim()?.takeIf { it.length >= 6 }?.let { add(it) }
                addAll(extractStringList(obj["quotes"]).filter { it.length >= 6 })
            }.distinct()
            for (q in quoteCandidates) {
                quotes.add(
                    SalvagedQuote(
                        chapterIndex = effectiveIndex,
                        chapterTitle = effectiveTitle,
                        text = q,
                        category = quoteCategory,
                        verified = false, // 留待 FactVerifier 与源正文核验
                    )
                )
            }

            chapters.add(
                DecomposedChapter(
                    title = effectiveTitle,
                    summary = summary.ifBlank { "（生成失败）" },
                    events = eventsStr,
                    characters = entityNames.joinToString("、"),
                    charCount = effectiveChars,
                    chapterIndex = effectiveIndex,
                )
            )
        }

        // 若包中有章节被 LLM 遗漏，补齐占位以防漏章
        for (seg in segments) {
            if (seg.chapterIndex !in usedSegments && chapters.none { it.chapterIndex == seg.chapterIndex }) {
                chapters.add(
                    DecomposedChapter(
                        title = seg.title,
                        summary = "（本包未返回该章摘要）",
                        charCount = seg.totalChapterChars,
                        chapterIndex = seg.chapterIndex,
                    )
                )
            }
        }

        return PackedMapResult(chapters, entities, quotes)
    }

    private fun parseLegacySectionsFallback(
        raw: String,
        segments: List<DynamicMapPacker.ChapterSegment>,
        bookId: Long,
        decompositionId: Long,
    ): PackedMapResult {
        val seg = segments.firstOrNull() ?: return PackedMapResult(emptyList(), emptyList(), emptyList())
        val secs = parseLegacyBracketSections(raw, listOf("梗概", "关键事件", "人物"))
        val summary = secs["梗概"]?.takeIf { it.isNotBlank() } ?: raw.trim().take(400).ifBlank { "（生成失败）" }
        val events = secs["关键事件"].orEmpty()
        val characters = secs["人物"].orEmpty()
        val entities = characters.split('、', ',', '，', '；', ';', '\n')
            .map { it.trim().removePrefix("-").trim() }
            .filter { it.length in 2..16 }
            .distinct()
            .map { name ->
                ChapterEntityLedger(
                    decompositionId = decompositionId,
                    bookId = bookId,
                    chapterIndex = seg.chapterIndex,
                    chapterTitle = seg.title,
                    entityName = name,
                    entityType = "character",
                    roleOrAction = events.ifBlank { summary.take(80) },
                )
            }
        val chapters = segments.mapIndexed { idx, s ->
            DecomposedChapter(
                title = s.title,
                summary = if (idx == 0) summary else "（合并批次文本输出，见同批首章）",
                events = if (idx == 0) events else "",
                characters = if (idx == 0) characters else "",
                charCount = s.totalChapterChars,
                chapterIndex = s.chapterIndex,
            )
        }
        return PackedMapResult(chapters, entities, emptyList())
    }

    fun parseLegacyBracketSections(raw: String, labels: List<String>): Map<String, String> {
        val result = linkedMapOf<String, String>()
        var current: String? = null
        val buffer = StringBuilder()
        fun flush() {
            if (current != null) result[current!!] = buffer.toString().trim()
            buffer.setLength(0)
        }
        val regex = Regex("""^\s*【(.{1,12}?)】\s*(.*)$""")
        for (line in raw.lines()) {
            val m = regex.find(line)
            if (m != null && m.groupValues[1] in labels) {
                flush()
                current = m.groupValues[1]
                if (m.groupValues[2].isNotBlank()) buffer.append(m.groupValues[2])
            } else if (current != null) {
                if (buffer.isNotEmpty()) buffer.append('\n')
                buffer.append(line.trim())
            }
        }
        flush()
        return result
    }

    // ── 2. 合并 Reduce 批次输出解析（===MODULE:key=== 协议 + JSON 回退） ─────

    /**
     * 解析单次合并 Reduce 调用返回的多模块文本。
     * 支持：
     * 1. `===MODULE:<key>===` 分段标记（推荐，对长 Markdown 文本最稳健，不会因引号转义破坏 JSON）；
     * 2. JSON 对象 `{"key": "content", ...}`；
     * 3. 当仅请求 1 个 key 时，整段直接归入该 key。
     */
    fun parseMergedModuleResponse(raw: String, expectedKeys: List<String>): Map<String, String> {
        if (raw.isBlank() || expectedKeys.isEmpty()) return emptyMap()
        val trimmed = raw.trim()

        // 优先尝试 ===MODULE:key=== 协议
        val markerRegex = Regex("""^\s*===MODULE:([A-Za-z0-9_]+)===\s*$""")
        val sections = linkedMapOf<String, StringBuilder>()
        var activeKey: String? = null
        var foundAnyMarker = false
        for (line in trimmed.lines()) {
            val m = markerRegex.find(line)
            if (m != null) {
                val key = m.groupValues[1]
                if (key in expectedKeys) {
                    activeKey = key
                    foundAnyMarker = true
                    sections.getOrPut(key) { StringBuilder() }
                    continue
                }
            }
            if (activeKey != null) {
                val sb = sections.getValue(activeKey!!)
                if (sb.isNotEmpty()) sb.append('\n')
                sb.append(line)
            }
        }
        if (foundAnyMarker) {
            return sections.mapValues { it.value.toString().trim() }
        }

        // 其次尝试 JSON 对象解析
        val json = tryParseJson(stripCodeFences(trimmed))
        if (json is Map<*, *>) {
            val out = linkedMapOf<String, String>()
            for (k in expectedKeys) {
                val v = json[k] ?: continue
                out[k] = when (v) {
                    is String -> v.trim()
                    else -> encodeAny(v)
                }
            }
            if (out.isNotEmpty()) return out
        }

        // 兜底：若只有一个模块，整段返回
        if (expectedKeys.size == 1) {
            return mapOf(expectedKeys.first() to trimmed)
        }
        return mapOf(expectedKeys.first() to trimmed)
    }

    // ── 3. OutlineNode 树解析与序列化 ──────────────────────────────────────

    fun parseOutline(raw: String, fallbackChapters: List<DecomposedChapter> = emptyList()): OutlineNode {
        val stripped = stripCodeFences(raw)
        val parsed = tryParseJson(stripped)
        if (parsed is Map<*, *>) {
            @Suppress("UNCHECKED_CAST")
            val node = mapToOutlineNode(parsed as Map<String, Any?>)
            if (node.title.isNotBlank() && (node.children.isNotEmpty() || node.summary.isNotBlank())) {
                return node
            }
        }
        return OutlineNode(
            title = "全书大纲",
            summary = "",
            children = fallbackChapters.map { OutlineNode(it.title, it.summary.take(120)) },
        )
    }

    private fun mapToOutlineNode(map: Map<String, Any?>): OutlineNode {
        val title = (map["title"] as? String)?.trim().orEmpty().ifBlank { "未命名" }
        val summary = (map["summary"] as? String)?.trim().orEmpty()
        val childrenRaw = map["children"] as? List<*>
        val children = childrenRaw?.mapNotNull { child ->
            @Suppress("UNCHECKED_CAST")
            (child as? Map<String, Any?>)?.let { mapToOutlineNode(it) }
        }.orEmpty()
        return OutlineNode(title = title, summary = summary, children = children)
    }

    fun encodeOutline(node: OutlineNode): String = buildString {
        appendOutlineNode(this, node)
    }

    private fun appendOutlineNode(sb: StringBuilder, node: OutlineNode) {
        sb.append('{')
        sb.append("\"title\":").append(quoteString(node.title))
        if (node.summary.isNotEmpty()) {
            sb.append(",\"summary\":").append(quoteString(node.summary))
        }
        if (node.children.isNotEmpty()) {
            sb.append(",\"children\":[")
            node.children.forEachIndexed { idx, child ->
                if (idx > 0) sb.append(',')
                appendOutlineNode(sb, child)
            }
            sb.append(']')
        }
        sb.append('}')
    }

    // ── 4. DecomposedChapter / SalvagedQuote / FactVerificationReport 编解码 ─

    fun encodeChapters(chapters: List<DecomposedChapter>): String = buildString {
        append('[')
        chapters.forEachIndexed { idx, c ->
            if (idx > 0) append(',')
            append('{')
            append("\"title\":").append(quoteString(c.title))
            append(",\"summary\":").append(quoteString(c.summary))
            append(",\"events\":").append(quoteString(c.events))
            append(",\"characters\":").append(quoteString(c.characters))
            append(",\"charCount\":").append(c.charCount)
            append(",\"chapterIndex\":").append(c.chapterIndex)
            append('}')
        }
        append(']')
    }

    fun decodeChapters(json: String): List<DecomposedChapter> {
        val parsed = tryParseJson(json) as? List<*> ?: return emptyList()
        return parsed.mapIndexedNotNull { idx, item ->
            val obj = item as? Map<*, *> ?: return@mapIndexedNotNull null
            val title = (obj["title"] as? String).orEmpty()
            val summary = (obj["summary"] as? String).orEmpty()
            DecomposedChapter(
                title = title,
                summary = summary,
                events = (obj["events"] as? String).orEmpty(),
                characters = (obj["characters"] as? String).orEmpty(),
                charCount = (obj["charCount"] as? Number)?.toInt() ?: 0,
                chapterIndex = (obj["chapterIndex"] as? Number)?.toInt() ?: idx,
            )
        }
    }

    fun encodeQuotePool(quotes: List<SalvagedQuote>): String = buildString {
        append('[')
        quotes.forEachIndexed { idx, q ->
            if (idx > 0) append(',')
            append('{')
            append("\"chapterIndex\":").append(q.chapterIndex)
            append(",\"chapterTitle\":").append(quoteString(q.chapterTitle))
            append(",\"text\":").append(quoteString(q.text))
            append(",\"category\":").append(quoteString(q.category))
            append(",\"verified\":").append(q.verified)
            append('}')
        }
        append(']')
    }

    fun decodeQuotePool(json: String): List<SalvagedQuote> {
        val parsed = tryParseJson(json) as? List<*> ?: return emptyList()
        return parsed.mapNotNull { item ->
            val obj = item as? Map<*, *> ?: return@mapNotNull null
            val text = (obj["text"] as? String)?.trim().orEmpty()
            if (text.isEmpty()) return@mapNotNull null
            SalvagedQuote(
                chapterIndex = (obj["chapterIndex"] as? Number)?.toInt() ?: -1,
                chapterTitle = (obj["chapterTitle"] as? String).orEmpty(),
                text = text,
                category = (obj["category"] as? String).orEmpty().ifBlank { "quote" },
                verified = (obj["verified"] as? Boolean) ?: true,
            )
        }
    }

    fun encodeVerification(report: FactVerificationReport?): String {
        if (report == null) return ""
        return buildString {
            append('{')
            append("\"totalChapters\":").append(report.totalChapters)
            append(",\"coveredChapters\":").append(report.coveredChapters)
            append(",\"ledgerEntityCount\":").append(report.ledgerEntityCount)
            append(",\"totalQuotesSalvaged\":").append(report.totalQuotesSalvaged)
            append(",\"verifiedQuoteCount\":").append(report.verifiedQuoteCount)
            append(",\"invalidChapterRefs\":").append(encodeStringArray(report.invalidChapterRefs))
            append(",\"ungroundedEntities\":").append(encodeStringArray(report.ungroundedEntities))
            append(",\"warnings\":").append(encodeStringArray(report.warnings))
            append('}')
        }
    }

    fun decodeVerification(json: String): FactVerificationReport? {
        if (json.isBlank()) return null
        val obj = tryParseJson(json) as? Map<*, *> ?: return null
        return FactVerificationReport(
            totalChapters = (obj["totalChapters"] as? Number)?.toInt() ?: 0,
            coveredChapters = (obj["coveredChapters"] as? Number)?.toInt() ?: 0,
            ledgerEntityCount = (obj["ledgerEntityCount"] as? Number)?.toInt() ?: 0,
            totalQuotesSalvaged = (obj["totalQuotesSalvaged"] as? Number)?.toInt() ?: 0,
            verifiedQuoteCount = (obj["verifiedQuoteCount"] as? Number)?.toInt() ?: 0,
            invalidChapterRefs = extractStringList(obj["invalidChapterRefs"]),
            ungroundedEntities = extractStringList(obj["ungroundedEntities"]),
            warnings = extractStringList(obj["warnings"]),
        )
    }

    // ── 轻量级纯 Kotlin JSON Parser / Serializer ──────────────────────────

    internal fun stripCodeFences(raw: String): String {
        var s = raw.trim()
        val fenceRegex = Regex("""```(?:json)?\s*([\s\S]*?)\s*```""", RegexOption.IGNORE_CASE)
        val match = fenceRegex.find(s)
        if (match != null) {
            s = match.groupValues[1].trim()
        }
        // 提取首尾大括号或方括号区间，过滤 LLM 前后废话
        val firstObj = s.indexOf('{')
        val firstArr = s.indexOf('[')
        val start = when {
            firstObj < 0 -> firstArr
            firstArr < 0 -> firstObj
            else -> minOf(firstObj, firstArr)
        }
        if (start < 0) return s
        val openChar = s[start]
        val closeChar = if (openChar == '{') '}' else ']'
        val end = s.lastIndexOf(closeChar)
        return if (end > start) s.substring(start, end + 1) else s.substring(start)
    }

    private fun extractStringList(value: Any?): List<String> = when (value) {
        is List<*> -> value.mapNotNull { it?.toString()?.trim()?.takeIf { s -> s.isNotEmpty() } }
        is String -> value.split('\n', '；', ';')
            .map { it.trim().removePrefix("-").trim() }
            .filter { it.isNotEmpty() }
        else -> emptyList()
    }

    private fun encodeStringArray(list: List<String>): String =
        list.joinToString(prefix = "[", postfix = "]", separator = ",") { quoteString(it) }

    private fun encodeAny(value: Any?): String = when (value) {
        null -> "null"
        is String -> quoteString(value)
        is Number, is Boolean -> value.toString()
        is List<*> -> value.joinToString(prefix = "[", postfix = "]", separator = ",") { encodeAny(it) }
        is Map<*, *> -> value.entries.joinToString(prefix = "{", postfix = "}", separator = ",") { (k, v) ->
            "${quoteString(k.toString())}:${encodeAny(v)}"
        }
        else -> quoteString(value.toString())
    }

    internal fun quoteString(s: String): String = buildString(s.length + 2) {
        append('"')
        for (ch in s) {
            when (ch) {
                '"' -> append("\\\"")
                '\\' -> append("\\\\")
                '\b' -> append("\\b")
                '\u000C' -> append("\\f")
                '\n' -> append("\\n")
                '\r' -> append("\\r")
                '\t' -> append("\\t")
                else -> if (ch.code < 0x20) {
                    append("\\u").append(ch.code.toString(16).padStart(4, '0'))
                } else {
                    append(ch)
                }
            }
        }
        append('"')
    }

    internal fun tryParseJson(src: String): Any? {
        if (src.isBlank()) return null
        return try {
            JsonScanner(src).parseValue()
        } catch (_: Exception) {
            null
        }
    }

    private class JsonScanner(private val s: String) {
        private var pos = 0

        fun parseValue(): Any? {
            skipWs()
            if (pos >= s.length) return null
            return when (s[pos]) {
                '{' -> parseObject()
                '[' -> parseArray()
                '"' -> parseString()
                't' -> { expectLiteral("true"); true }
                'f' -> { expectLiteral("false"); false }
                'n' -> { expectLiteral("null"); null }
                '-', in '0'..'9' -> parseNumber()
                else -> throw IllegalArgumentException("Unexpected char '${s[pos]}' at $pos")
            }
        }

        private fun parseObject(): Map<String, Any?> {
            pos++ // '{'
            val map = LinkedHashMap<String, Any?>()
            skipWs()
            if (pos < s.length && s[pos] == '}') {
                pos++
                return map
            }
            while (pos < s.length) {
                skipWs()
                if (pos < s.length && s[pos] == '}') {
                    pos++
                    break // 容忍尾逗号
                }
                val key = parseString()
                skipWs()
                if (pos >= s.length || s[pos] != ':') throw IllegalArgumentException("Expected ':'")
                pos++
                val value = parseValue()
                map[key] = value
                skipWs()
                if (pos < s.length && s[pos] == ',') {
                    pos++
                } else if (pos < s.length && s[pos] == '}') {
                    pos++
                    break
                } else {
                    throw IllegalArgumentException("Expected ',' or '}'")
                }
            }
            return map
        }

        private fun parseArray(): List<Any?> {
            pos++ // '['
            val list = ArrayList<Any?>()
            skipWs()
            if (pos < s.length && s[pos] == ']') {
                pos++
                return list
            }
            while (pos < s.length) {
                skipWs()
                if (pos < s.length && s[pos] == ']') {
                    pos++
                    break // 容忍尾逗号
                }
                list.add(parseValue())
                skipWs()
                if (pos < s.length && s[pos] == ',') {
                    pos++
                } else if (pos < s.length && s[pos] == ']') {
                    pos++
                    break
                } else {
                    throw IllegalArgumentException("Expected ',' or ']'")
                }
            }
            return list
        }

        private fun parseString(): String {
            if (pos >= s.length || s[pos] != '"') throw IllegalArgumentException("Expected '\"'")
            pos++
            val sb = StringBuilder()
            while (pos < s.length) {
                val ch = s[pos++]
                when (ch) {
                    '"' -> return sb.toString()
                    '\\' -> {
                        if (pos >= s.length) break
                        when (val esc = s[pos++]) {
                            '"' -> sb.append('"')
                            '\\' -> sb.append('\\')
                            '/' -> sb.append('/')
                            'b' -> sb.append('\b')
                            'f' -> sb.append('\u000C')
                            'n' -> sb.append('\n')
                            'r' -> sb.append('\r')
                            't' -> sb.append('\t')
                            'u' -> {
                                if (pos + 4 <= s.length) {
                                    val hex = s.substring(pos, pos + 4)
                                    hex.toIntOrNull(16)?.let { sb.append(it.toChar()) }
                                    pos += 4
                                }
                            }
                            else -> sb.append(esc)
                        }
                    }
                    else -> sb.append(ch)
                }
            }
            throw IllegalArgumentException("Unterminated string")
        }

        private fun parseNumber(): Number {
            val start = pos
            if (s[pos] == '-') pos++
            while (pos < s.length && s[pos].isDigit()) pos++
            var isFloat = false
            if (pos < s.length && s[pos] == '.') {
                isFloat = true
                pos++
                while (pos < s.length && s[pos].isDigit()) pos++
            }
            if (pos < s.length && (s[pos] == 'e' || s[pos] == 'E')) {
                isFloat = true
                pos++
                if (pos < s.length && (s[pos] == '+' || s[pos] == '-')) pos++
                while (pos < s.length && s[pos].isDigit()) pos++
            }
            val token = s.substring(start, pos)
            return if (isFloat) token.toDouble() else token.toLongOrNull() ?: token.toDouble()
        }

        private fun expectLiteral(lit: String) {
            if (!s.startsWith(lit, pos)) throw IllegalArgumentException("Expected $lit")
            pos += lit.length
        }

        private fun skipWs() {
            while (pos < s.length && s[pos].isWhitespace()) pos++
        }
    }
}
