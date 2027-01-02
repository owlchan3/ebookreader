package com.ebookreader.domain.decompose

import com.ebookreader.domain.model.AnalysisExtraPayload
import com.ebookreader.domain.model.AnalysisSection
import com.ebookreader.domain.model.ChapterEntityLedger
import com.ebookreader.domain.model.DecomposedChapter
import com.ebookreader.domain.model.DialogueTurn
import com.ebookreader.domain.model.EntityNetwork
import com.ebookreader.domain.model.EntityNode
import com.ebookreader.domain.model.EntityRelation
import com.ebookreader.domain.model.LimitationNote
import com.ebookreader.domain.model.OutlineNode
import com.ebookreader.domain.model.PassageNote
import com.ebookreader.domain.model.ReadingOverview
import com.ebookreader.domain.model.RelationKind
import com.ebookreader.domain.model.SalvagedQuote
import com.ebookreader.domain.model.SourcePassage
import com.ebookreader.domain.model.StructureView
import com.ebookreader.domain.model.StudyQuestion
import com.ebookreader.domain.model.ThreadLink
import com.ebookreader.domain.model.TopicTrack
import com.ebookreader.domain.model.TreeDirection
import com.ebookreader.domain.model.VerificationSummary

/**
 * 纯 Kotlin 容错 JSON 解析与分析档案编解码器（零 Android / `org.json` 依赖）。
 */
object DecomposeJsonCodec {

    data class BatchChapterExtraction(
        val chapters: List<DecomposedChapter>,
        val entities: List<ChapterEntityLedger>,
        val relations: List<EntityRelation>,
        val aliases: Map<String, List<String>>,
        val quotes: List<SalvagedQuote>,
        val complete: Boolean = true,
    )

    data class DecodedStructureBundle(
        val primaryRoot: OutlineNode,
        val views: List<StructureView>,
        val extra: AnalysisExtraPayload,
    )

    data class VerificationQuery(
        val question: String,
        val keywords: List<String>,
    )

    private val SENTENCE_END_CHARS = charArrayOf('。', '！', '？', '；', '\n', '.', '!', '?')
    private val FENCE_START_REGEX = Regex("""^\s*```[A-Za-z0-9_-]*\s*\n?""")
    private val FENCE_END_REGEX = Regex("""\n?\s*```\s*$""")
    private val SECTION_TAG_REGEX = Regex(
        """^\s*(?:[#*> \-`]*|\*\*)*<<<\s*SECTION\s*[:：]\s*([A-Za-z0-9_-]+)(?:\s*\|\s*([^>]+?))?\s*>>>(?:\*\*|[` ]*).*$""",
        RegexOption.IGNORE_CASE,
    )

    /** 按完整句界安全截断文本，避免在句子中间硬切。 */
    fun smartClip(text: String, maxChars: Int): String {
        val clean = text.trim()
        if (maxChars <= 0) return ""
        if (clean.length <= maxChars) return clean
        val floor = (maxChars * 0.72).toInt().coerceAtLeast(1)
        for (i in (maxChars - 1) downTo floor) {
            if (clean[i] in SENTENCE_END_CHARS) {
                return clean.substring(0, i + 1).trimEnd()
            }
        }
        return clean.substring(0, (maxChars - 1).coerceAtLeast(1)).trimEnd() + "…"
    }

    fun stripFences(raw: String): String {
        var s = raw.trim()
        if (s.startsWith("```")) {
            s = FENCE_START_REGEX.replaceFirst(s, "")
            s = FENCE_END_REGEX.replaceFirst(s, "")
        }
        return s.trim()
    }

    // ── 1. 容错 JSON 解析核心 ───────────────────────────────────────────────

    fun tryParseJson(raw: String): Any? {
        val stripped = stripFences(raw)
        if (stripped.isEmpty()) return null
        parseStrictOrHealed(stripped)?.let { return it }

        val firstBrace = stripped.indexOf('{')
        val firstBracket = stripped.indexOf('[')
        val start = when {
            firstBrace >= 0 && firstBracket >= 0 -> minOf(firstBrace, firstBracket)
            firstBrace >= 0 -> firstBrace
            firstBracket >= 0 -> firstBracket
            else -> return null
        }
        val endChar = if (stripped[start] == '{') '}' else ']'
        val end = stripped.lastIndexOf(endChar)
        if (end > start) {
            parseStrictOrHealed(stripped.substring(start, end + 1))?.let { return it }
        }
        return null
    }

    private fun parseStrictOrHealed(candidate: String): Any? {
        runCatching { JsonReader(candidate).readValue() }.getOrNull()?.let { return it }
        val healed = healInnerUnescapedQuotes(candidate)
        return runCatching { JsonReader(healed).readValue() }.getOrNull()
    }

    /** 修复大模型在中文文本内误写的未转义英文双引号。 */
    private fun healInnerUnescapedQuotes(src: String): String {
        val sb = StringBuilder(src.length + 16)
        var inStr = false
        var i = 0
        while (i < src.length) {
            val c = src[i]
            if (inStr && c == '\\') {
                sb.append(c)
                if (i + 1 < src.length) {
                    sb.append(src[i + 1])
                    i += 2
                    continue
                }
            }
            if (c == '"') {
                if (!inStr) {
                    inStr = true
                    sb.append(c)
                } else {
                    var look = i + 1
                    while (look < src.length && src[look].isWhitespace()) look++
                    val next = if (look < src.length) src[look] else '\u0000'
                    val isStructuralEnd = next == ',' || next == '}' || next == ']' || next == ':' || next == '\u0000'
                    if (isStructuralEnd) {
                        inStr = false
                        sb.append(c)
                    } else {
                        sb.append('「')
                    }
                }
            } else {
                sb.append(if (inStr && c == '\n') ' ' else c)
            }
            i++
        }
        return sb.toString()
    }

    /** 从被意外截断的 JSON 文本中逐个抢救已闭合的顶层对象。 */
    @Suppress("UNCHECKED_CAST")
    private fun salvageObjectsFromBrokenArray(src: String): List<Map<String, Any?>> {
        val out = ArrayList<Map<String, Any?>>()
        var depth = 0
        var inStr = false
        var objStart = -1
        // 从章节数组开始，不把外层对象或内层的实体、关系列表误当成章节。
        val arrayStart = Regex("""(?:"chapters"|"items")\s*:\s*\[""").find(src)?.range?.last
            ?: src.indexOf('[')
        if (arrayStart < 0) return emptyList()
        var i = arrayStart + 1
        while (i < src.length) {
            val c = src[i]
            if (inStr && c == '\\') {
                i += 2
                continue
            }
            if (c == '"') {
                inStr = !inStr
            } else if (!inStr) {
                if (depth == 0 && c == ']') break
                if (c == '{') {
                    if (depth == 0) objStart = i
                    depth++
                } else if (c == '}') {
                    depth = (depth - 1).coerceAtLeast(0)
                    if (objStart >= 0 && depth == 0) {
                        val slice = src.substring(objStart, i + 1)
                        val parsed = parseStrictOrHealed(slice) as? Map<String, Any?>
                        if (parsed != null) out.add(parsed)
                        objStart = -1
                    }
                }
            }
            i++
        }
        return out
    }

    // ── 2. 逐批章节提取解析 ────────────────────────────────────────────────

    @Suppress("UNCHECKED_CAST")
    fun parseChapterBatch(
        raw: String,
        segments: List<ChapterSourceLoader.ChapterSlice>,
        bookId: Long,
        decompositionId: Long,
    ): BatchChapterExtraction {
        val stripped = stripFences(raw)
        val root = tryParseJson(stripped)
        val aliasAcc = LinkedHashMap<String, MutableSet<String>>()

        if (root is Map<*, *>) {
            collectAliases(root["aliases"], aliasAcc)
        }

        var rawItems: List<Map<String, Any?>> = when (root) {
            is Map<*, *> -> ((root["chapters"] ?: root["items"]) as? List<*>)
                ?.filterIsInstance<Map<String, Any?>>().orEmpty()
            is List<*> -> root.filterIsInstance<Map<String, Any?>>()
            else -> emptyList()
        }

        if (rawItems.isEmpty() && stripped.contains("\"summary\"")) {
            rawItems = salvageObjectsFromBrokenArray(stripped)
                .filter { it.containsKey("summary") || it.containsKey("title") }
        }

        val chapters = ArrayList<DecomposedChapter>(segments.size)
        val entities = ArrayList<ChapterEntityLedger>()
        val relations = ArrayList<EntityRelation>()
        val quotes = ArrayList<SalvagedQuote>()

        var complete = true
        segments.forEachIndexed { pos, seg ->
            val matched = rawItems.firstOrNull { item ->
                val idx = (item["chapterIndex"] as? Number)?.toInt()
                val part = (item["partIndex"] as? Number)?.toInt()
                idx == seg.chapterIndex && (part == seg.partIndex || (part == null && seg.partCount == 1))
            } ?: rawItems.getOrNull(pos)?.takeIf { item ->
                val index = item["chapterIndex"]?.toString()?.toIntOrNull()
                val part = item["partIndex"]?.toString()?.toIntOrNull()
                (index == null || index == seg.chapterIndex) && (part == null || part == seg.partIndex)
            }

            if (matched == null) {
                complete = false
                chapters.add(
                    DecomposedChapter(
                        title = seg.title,
                        summary = if (rawItems.isEmpty() && segments.size == 1 && stripped.isNotBlank()) {
                            smartClip(stripped, 360)
                        } else {
                            "（本段未返回有效摘要）"
                        },
                        charCount = seg.originalCharCount,
                        chapterIndex = seg.chapterIndex,
                    )
                )
                return@forEachIndexed
            }

            val summary = str(matched["summary"]).ifBlank { complete = false; "（未提取到摘要）" }
            val eventList = strList(matched["events"])
            val weight = ((matched["weight"] ?: matched["tension"]) as? Number)?.toInt()?.coerceIn(1, 5) ?: 3
            val topics = strList(matched["topics"] ?: matched["themes"]).take(4)

            val chapterEntityNames = ArrayList<String>()
            val entList = (matched["entities"] as? List<*>).orEmpty()
            for (eRaw in entList) {
                when (eRaw) {
                    is Map<*, *> -> {
                        val name = str(eRaw["name"]).trim()
                        if (name.length < 2) continue
                        val type = str(eRaw["type"]).ifBlank { "concept" }
                        val role = str(eRaw["role"] ?: eRaw["action"])
                        val akas = strList(eRaw["aliases"]).filter { it.length in 2..20 && it != name }
                        if (akas.isNotEmpty()) {
                            aliasAcc.getOrPut(name) { LinkedHashSet() }.addAll(akas)
                        }
                        chapterEntityNames.add(name)
                        entities.add(
                            ChapterEntityLedger(
                                decompositionId = decompositionId,
                                bookId = bookId,
                                chapterIndex = seg.chapterIndex,
                                chapterTitle = seg.title,
                                entityName = name,
                                entityType = type,
                                roleOrAction = role,
                            )
                        )
                    }
                    is String -> {
                        val clean = eRaw.trim()
                        if (clean.length >= 2) chapterEntityNames.add(clean)
                    }
                }
            }

            val relList = (matched["relations"] as? List<*>).orEmpty()
            for (rRaw in relList) {
                val rm = rRaw as? Map<*, *> ?: continue
                val src = str(rm["src"] ?: rm["source"])
                val dst = str(rm["dst"] ?: rm["target"])
                val lbl = str(rm["rel"] ?: rm["label"])
                if (src.length < 2 || dst.length < 2 || lbl.isEmpty() || src.equals(dst, ignoreCase = true)) continue
                relations.add(
                    EntityRelation(
                        source = src,
                        target = dst,
                        label = lbl,
                        kind = RelationKind.fromRaw(str(rm["kind"] ?: rm["polarity"]) + " " + lbl),
                        weight = ((rm["weight"] as? Number)?.toInt() ?: 1).coerceIn(1, 5),
                        chapterIndex = seg.chapterIndex,
                        chapterTitle = seg.title,
                        note = str(rm["note"]),
                    )
                )
            }

            val quote = str(matched["quote"]).trim().trim('「', '」', '“', '”', '"')
            if (quote.length >= 8) {
                quotes.add(
                    SalvagedQuote(
                        chapterIndex = seg.chapterIndex,
                        chapterTitle = seg.title,
                        text = quote,
                    )
                )
            }

            chapters.add(
                DecomposedChapter(
                    title = seg.title,
                    summary = summary,
                    events = eventList.joinToString("；"),
                    characters = chapterEntityNames.distinct().joinToString("、"),
                    charCount = seg.originalCharCount,
                    chapterIndex = seg.chapterIndex,
                    weight = weight,
                    topics = topics,
                )
            )
        }

        return BatchChapterExtraction(
            chapters = chapters,
            entities = entities,
            relations = relations,
            aliases = aliasAcc.mapValues { it.value.toList() },
            quotes = quotes,
            complete = complete,
        )
    }

    private fun collectAliases(raw: Any?, dest: MutableMap<String, MutableSet<String>>) {
        val m = raw as? Map<*, *> ?: return
        for ((k, v) in m) {
            val main = (k as? String)?.trim().orEmpty()
            if (main.length < 2) continue
            val list = strList(v).filter { it.length in 2..20 && it != main }
            if (list.isNotEmpty()) dest.getOrPut(main) { LinkedHashSet() }.addAll(list)
        }
    }

    // ── 3. 动态导读分段与核查问题解析 ──────────────────────────────────────

    fun parseTaggedSections(
        raw: String,
        expectedBlueprints: List<Pair<String, String>>,
    ): List<AnalysisSection> {
        if (raw.isBlank()) return emptyList()
        val titleByKey = expectedBlueprints.toMap()
        val canonicalByLower = expectedBlueprints.associate { it.first.lowercase() to it.first }

        data class MutableSec(val key: String, var title: String, val buf: StringBuilder = StringBuilder())
        val collected = ArrayList<MutableSec>()
        var current: MutableSec? = null

        for (line in raw.trim().lines()) {
            val m = SECTION_TAG_REGEX.find(line)
            if (m != null) {
                val rawKey = m.groupValues[1].trim()
                val customTitle = m.groupValues.getOrNull(2)?.trim().orEmpty()
                val key = canonicalByLower[rawKey.lowercase()] ?: rawKey
                val title = customTitle.ifBlank { titleByKey[key] ?: key }
                current = MutableSec(key, title).also { collected.add(it) }
                continue
            }
            if (current != null) {
                if (current.buf.isNotEmpty()) current.buf.append('\n')
                current.buf.append(line)
            }
        }

        if (collected.isNotEmpty()) {
            return collected.mapNotNull { sec ->
                val body = stripFences(sec.buf.toString()).trim()
                if (body.isEmpty()) null else AnalysisSection(sec.key, sec.title, body)
            }
        }

        // 若模型未输出分隔标签而只有单节，归入首个预期节
        val first = expectedBlueprints.firstOrNull() ?: return emptyList()
        val clean = stripFences(raw)
        return if (clean.isNotEmpty()) listOf(AnalysisSection(first.first, first.second, clean)) else emptyList()
    }

    fun parseVerificationQueries(raw: String): List<VerificationQuery> {
        val parsed = tryParseJson(raw)
        val arr: List<*>? = when (parsed) {
            is Map<*, *> -> (parsed["queries"] ?: parsed["questions"]) as? List<*>
            is List<*> -> parsed
            else -> null
        }
        if (arr != null) {
            val out = arr.mapNotNull { item ->
                when (item) {
                    is Map<*, *> -> {
                        val q = str(item["question"] ?: item["q"])
                        val kws = strList(item["keywords"] ?: item["terms"])
                        if (q.isNotEmpty()) VerificationQuery(q, kws.ifEmpty { listOf(q) }) else null
                    }
                    is String -> item.trim().takeIf { it.length >= 4 }?.let { VerificationQuery(it, listOf(it)) }
                    else -> null
                }
            }
            if (out.isNotEmpty()) return out.take(8)
        }
        return emptyList()
    }

    @Suppress("UNCHECKED_CAST")
    fun parseStructureViewsFromLlm(raw: String): List<StructureView> {
        val parsed = tryParseJson(raw) ?: return emptyList()
        val list: List<*>? = when (parsed) {
            is Map<*, *> -> (parsed["views"] ?: parsed["perspectives"]) as? List<*>
            is List<*> -> parsed
            else -> null
        }
        if (list != null) {
            return list.mapNotNull { item ->
                val m = item as? Map<String, Any?> ?: return@mapNotNull null
                val rootMap = (m["root"] as? Map<String, Any?>) ?: m
                val root = parseOutlineNodeMap(rootMap)
                if (root.children.isEmpty()) return@mapNotNull null
                val key = str(m["key"]).ifBlank { "view_${m.hashCode()}" }
                val label = str(m["label"]).ifBlank { root.title.take(10) }
                StructureView(
                    key = key,
                    label = label,
                    subtitle = str(m["subtitle"]),
                    defaultDirection = TreeDirection.fromKey(str(m["direction"] ?: m["defaultLayout"])),
                    root = root,
                )
            }
        }
        if (parsed is Map<*, *>) {
            val single = parseOutlineNodeMap(parsed as Map<String, Any?>)
            if (single.children.isNotEmpty()) {
                return listOf(StructureView("main", "主题脉络", "", TreeDirection.BILATERAL, single))
            }
        }
        return emptyList()
    }

    @Suppress("UNCHECKED_CAST")
    fun parseSingleOutlineNode(raw: String): OutlineNode? {
        val map = tryParseJson(raw) as? Map<String, Any?> ?: return null
        return parseOutlineNodeMap(map).takeIf { it.children.isNotEmpty() }
    }

    @Suppress("UNCHECKED_CAST")
    fun parseExtraNotesFromLlm(
        raw: String,
        chapters: List<DecomposedChapter> = emptyList(),
    ): AnalysisExtraPayload {
        val map = tryParseJson(raw) as? Map<String, Any?> ?: return AnalysisExtraPayload()
        return decodeExtraMap(map, chapters)
    }

    // ── 4. 数据库存储编解码（outlineJson / chapters / quotes / verification） ─

    fun encodeStructureBundle(
        primaryRoot: OutlineNode,
        views: List<StructureView>,
        extra: AnalysisExtraPayload,
    ): String {
        val rootMap = LinkedHashMap<String, Any?>()
        putOutlineNodeInto(rootMap, primaryRoot)
        if (views.isNotEmpty()) {
            rootMap["views"] = views.map { v ->
                linkedMapOf(
                    "key" to v.key,
                    "label" to v.label,
                    "subtitle" to v.subtitle,
                    "direction" to v.defaultDirection.key,
                    "root" to outlineNodeToMap(v.root),
                )
            }
        }
        rootMap["extra"] = encodeExtraToMap(extra)
        return JsonWriter.stringify(rootMap)
    }

    @Suppress("UNCHECKED_CAST")
    fun decodeStructureBundle(
        json: String,
        chapters: List<DecomposedChapter> = emptyList(),
    ): DecodedStructureBundle {
        val fallbackRoot = OutlineNode(
            title = "全书结构",
            children = chapters.map { OutlineNode(it.title, it.summary, anchorChapter = it.title) },
        )
        if (json.isBlank()) {
            return DecodedStructureBundle(fallbackRoot, emptyList(), AnalysisExtraPayload())
        }
        val map = tryParseJson(json) as? Map<String, Any?>
            ?: return DecodedStructureBundle(fallbackRoot, emptyList(), AnalysisExtraPayload())

        val primary = parseOutlineNodeMap(map).let {
            if (it.children.isEmpty() && chapters.isNotEmpty()) fallbackRoot else it
        }
        val rawViews = ((map["views"] ?: map["perspectives"]) as? List<*>).orEmpty()
        val views = rawViews.mapNotNull { item ->
            val vm = item as? Map<String, Any?> ?: return@mapNotNull null
            val rm = (vm["root"] as? Map<String, Any?>) ?: return@mapNotNull null
            val r = parseOutlineNodeMap(rm)
            if (r.children.isEmpty()) return@mapNotNull null
            StructureView(
                key = str(vm["key"]).ifBlank { "main" },
                label = str(vm["label"]).ifBlank { "结构视图" },
                subtitle = str(vm["subtitle"]),
                defaultDirection = TreeDirection.fromKey(str(vm["direction"] ?: vm["defaultLayout"])),
                root = r,
            )
        }
        val extraMap = ((map["extra"] ?: map["v4Atlas"]) as? Map<String, Any?>).orEmpty()
        val extra = if (extraMap.isNotEmpty()) decodeExtraMap(extraMap, chapters) else AnalysisExtraPayload()
        return DecodedStructureBundle(primary, views, extra)
    }

    fun encodeChapters(chapters: List<DecomposedChapter>): String =
        JsonWriter.stringify(
            chapters.map { ch ->
                linkedMapOf(
                    "title" to ch.title,
                    "summary" to ch.summary,
                    "events" to ch.events,
                    "characters" to ch.characters,
                    "charCount" to ch.charCount,
                    "chapterIndex" to ch.chapterIndex,
                    "weight" to ch.weight,
                    "topics" to ch.topics,
                )
            }
        )

    @Suppress("UNCHECKED_CAST")
    fun decodeChapters(json: String): List<DecomposedChapter> {
        val list = tryParseJson(json) as? List<*> ?: return emptyList()
        return list.mapIndexedNotNull { idx, item ->
            val m = item as? Map<String, Any?> ?: return@mapIndexedNotNull null
            val title = str(m["title"]).ifBlank { return@mapIndexedNotNull null }
            DecomposedChapter(
                title = title,
                summary = str(m["summary"]),
                events = str(m["events"]),
                characters = str(m["characters"]),
                charCount = (m["charCount"] as? Number)?.toInt() ?: 0,
                chapterIndex = (m["chapterIndex"] as? Number)?.toInt() ?: idx,
                weight = ((m["weight"] ?: m["tensionScore"]) as? Number)?.toInt()?.coerceIn(1, 5) ?: 3,
                topics = strList(m["topics"] ?: m["themeTags"]),
            )
        }
    }

    fun encodeQuotes(quotes: List<SalvagedQuote>): String =
        JsonWriter.stringify(
            quotes.map { q ->
                linkedMapOf(
                    "chapterIndex" to q.chapterIndex,
                    "chapterTitle" to q.chapterTitle,
                    "text" to q.text,
                    "category" to q.category,
                    "verified" to q.verified,
                )
            }
        )

    @Suppress("UNCHECKED_CAST")
    fun decodeQuotes(json: String): List<SalvagedQuote> {
        val list = tryParseJson(json) as? List<*> ?: return emptyList()
        return list.mapNotNull { item ->
            val m = item as? Map<String, Any?> ?: return@mapNotNull null
            val text = str(m["text"]).ifBlank { return@mapNotNull null }
            SalvagedQuote(
                chapterIndex = (m["chapterIndex"] as? Number)?.toInt() ?: 0,
                chapterTitle = str(m["chapterTitle"]),
                text = text,
                category = str(m["category"]).ifBlank { "quote" },
                verified = (m["verified"] as? Boolean) ?: true,
            )
        }
    }

    fun encodeVerification(v: VerificationSummary?): String {
        if (v == null) return ""
        return JsonWriter.stringify(
            linkedMapOf(
                "totalChapters" to v.totalChapters,
                "coveredChapters" to v.coveredChapters,
                "entityEntryCount" to v.entityEntryCount,
                "totalQuotes" to v.totalQuotes,
                "verifiedQuotes" to v.verifiedQuotes,
                "invalidChapterRefs" to v.invalidChapterRefs,
                "unverifiedEntities" to v.unverifiedEntities,
                "notes" to v.notes,
            )
        )
    }

    @Suppress("UNCHECKED_CAST")
    fun decodeVerification(json: String): VerificationSummary? {
        if (json.isBlank()) return null
        val m = tryParseJson(json) as? Map<String, Any?> ?: return null
        return VerificationSummary(
            totalChapters = (m["totalChapters"] as? Number)?.toInt() ?: 0,
            coveredChapters = (m["coveredChapters"] as? Number)?.toInt() ?: 0,
            entityEntryCount = ((m["entityEntryCount"] ?: m["ledgerEntityCount"]) as? Number)?.toInt() ?: 0,
            totalQuotes = ((m["totalQuotes"] ?: m["totalQuotesSalvaged"]) as? Number)?.toInt() ?: 0,
            verifiedQuotes = ((m["verifiedQuotes"] ?: m["verifiedQuoteCount"]) as? Number)?.toInt() ?: 0,
            invalidChapterRefs = strList(m["invalidChapterRefs"]),
            unverifiedEntities = strList(m["unverifiedEntities"] ?: m["ungroundedEntities"]),
            notes = strList(m["notes"] ?: m["warnings"]),
        )
    }

    // ── 内部对象转换辅助 ───────────────────────────────────────────────────

    private fun outlineNodeToMap(node: OutlineNode): Map<String, Any?> {
        val m = LinkedHashMap<String, Any?>()
        putOutlineNodeInto(m, node)
        return m
    }

    private fun putOutlineNodeInto(dest: MutableMap<String, Any?>, node: OutlineNode) {
        dest["title"] = node.title
        if (node.summary.isNotEmpty()) dest["summary"] = node.summary
        if (node.tag.isNotEmpty()) dest["tag"] = node.tag
        if (node.anchorChapter.isNotEmpty()) dest["anchorChapter"] = node.anchorChapter
        dest["children"] = node.children.map(::outlineNodeToMap)
    }

    @Suppress("UNCHECKED_CAST")
    private fun parseOutlineNodeMap(map: Map<String, Any?>): OutlineNode {
        val title = str(map["title"] ?: map["name"]).ifBlank { "未命名" }
        val children = ((map["children"] ?: map["nodes"]) as? List<*>).orEmpty().mapNotNull { c ->
            when (c) {
                is Map<*, *> -> parseOutlineNodeMap(c as Map<String, Any?>)
                is String -> c.trim().takeIf { it.isNotEmpty() }?.let { OutlineNode(it) }
                else -> null
            }
        }
        return OutlineNode(
            title = title,
            summary = str(map["summary"] ?: map["desc"]),
            children = children,
            tag = str(map["tag"]),
            anchorChapter = str(map["anchorChapter"] ?: map["chapter"]),
        )
    }

    private fun encodeExtraToMap(extra: AnalysisExtraPayload): Map<String, Any?> = linkedMapOf(
        "overview" to extra.overview?.let { ov ->
            linkedMapOf(
                "thesis" to ov.thesis,
                "context" to ov.context,
                "outcome" to ov.outcome,
                "takeaways" to ov.takeaways,
            )
        },
        "sections" to extra.sections.map { s ->
            linkedMapOf("key" to s.key, "title" to s.title, "content" to s.content)
        },
        "network" to linkedMapOf(
            "nodes" to extra.network.nodes.map { n ->
                linkedMapOf(
                    "id" to n.id,
                    "name" to n.name,
                    "aliases" to n.aliases,
                    "category" to n.category,
                    "groupId" to n.groupId,
                    "importance" to n.importance,
                    "chapterCount" to n.chapterCount,
                    "firstChapterIndex" to n.firstChapterIndex,
                    "lastChapterIndex" to n.lastChapterIndex,
                    "summary" to n.summary,
                )
            },
            "relations" to extra.network.relations.map { r ->
                linkedMapOf(
                    "source" to r.source,
                    "target" to r.target,
                    "label" to r.label,
                    "kind" to r.kind.key,
                    "weight" to r.weight,
                    "chapterIndex" to r.chapterIndex,
                    "chapterTitle" to r.chapterTitle,
                    "note" to r.note,
                )
            },
        ),
        "topicTracks" to extra.topicTracks.map { t ->
            linkedMapOf(
                "name" to t.name,
                "chapterWeights" to t.chapterWeights.entries.associate { it.key.toString() to it.value },
            )
        },
        "threads" to extra.threads.map { th ->
            linkedMapOf(
                "title" to th.title,
                "kind" to th.kind,
                "earlyChapterIndex" to th.earlyChapterIndex,
                "earlyChapter" to th.earlyChapter,
                "earlyNote" to th.earlyNote,
                "laterChapterIndex" to th.laterChapterIndex,
                "laterChapter" to th.laterChapter,
                "laterNote" to th.laterNote,
                "explanation" to th.explanation,
            )
        },
        "passageNotes" to extra.passageNotes.map { pn ->
            linkedMapOf(
                "quote" to pn.quote,
                "chapterTitle" to pn.chapterTitle,
                "chapterIndex" to pn.chapterIndex,
                "context" to pn.context,
                "note" to pn.note,
            )
        },
        "limitations" to extra.limitations.map { lm ->
            linkedMapOf(
                "topic" to lm.topic,
                "claim" to lm.claim,
                "counterpoint" to lm.counterpoint,
                "boundary" to lm.boundary,
                "chapterTitle" to lm.chapterTitle,
            )
        },
        "dialogue" to extra.dialogue.map { d ->
            linkedMapOf(
                "role" to d.role,
                "speaker" to d.speaker,
                "topic" to d.topic,
                "text" to d.text,
                "chapterTitle" to d.chapterTitle,
            )
        },
        "questions" to extra.questions.map { q ->
            linkedMapOf(
                "question" to q.question,
                "hint" to q.hint,
                "answer" to q.answer,
                "chapterTitle" to q.chapterTitle,
            )
        },
        "sourcePassages" to extra.sourcePassages.map { sp ->
            linkedMapOf(
                "chapterIndex" to sp.chapterIndex,
                "chapterTitle" to sp.chapterTitle,
                "text" to sp.text,
                "query" to sp.query,
            )
        },
        "chapterStructures" to extra.chapterStructures.entries.associate { (idx, node) ->
            idx.toString() to outlineNodeToMap(node)
        },
        "cutoffChapterIndex" to extra.cutoffChapterIndex,
        "cutoffLabel" to extra.cutoffLabel,
        "cutoffChunkIndex" to extra.cutoffChunkIndex,
        "checkpointKey" to extra.checkpointKey,
    )

    @Suppress("UNCHECKED_CAST")
    private fun decodeExtraMap(
        map: Map<String, Any?>,
        chapters: List<DecomposedChapter>,
    ): AnalysisExtraPayload {
        fun matchChapter(titleHint: String, idxHint: Int?): Pair<Int, String> {
            if (idxHint != null && idxHint >= 0) {
                val found = chapters.firstOrNull { it.chapterIndex == idxHint } ?: chapters.getOrNull(idxHint)
                if (found != null) return found.chapterIndex.coerceAtLeast(0) to found.title
            }
            val clean = titleHint.trim()
            if (clean.isNotEmpty() && chapters.isNotEmpty()) {
                val found = chapters.firstOrNull {
                    it.title.equals(clean, ignoreCase = true) || it.title.contains(clean) || clean.contains(it.title)
                }
                if (found != null) return found.chapterIndex.coerceAtLeast(0) to found.title
            }
            return (idxHint ?: -1) to clean
        }

        val ovMap = (map["overview"] ?: map["blueprint"]) as? Map<String, Any?>
        val overview = ovMap?.let {
            ReadingOverview(
                thesis = str(it["thesis"] ?: it["oneSentenceCore"]),
                context = str(it["context"] ?: it["domainCoordinate"]),
                outcome = str(it["outcome"] ?: it["ultimateBottomCard"]),
                takeaways = strList(it["takeaways"] ?: it["masteryTakeaways"]),
            )
        }?.takeIf { it.thesis.isNotBlank() || it.outcome.isNotBlank() || it.takeaways.isNotEmpty() }

        val sections = ((map["sections"]) as? List<*>).orEmpty().mapNotNull { item ->
            val m = item as? Map<String, Any?> ?: return@mapNotNull null
            val title = str(m["title"])
            val content = str(m["content"])
            if (title.isBlank() || content.isBlank()) null
            else AnalysisSection(str(m["key"]).ifBlank { title }, title, content)
        }

        val netMap = (map["network"] ?: map["knowledgeGraph"]) as? Map<String, Any?>
        val nodes = ((netMap?.get("nodes")) as? List<*>).orEmpty().mapNotNull { item ->
            val m = item as? Map<String, Any?> ?: return@mapNotNull null
            val name = str(m["name"]).ifBlank { return@mapNotNull null }
            EntityNode(
                id = str(m["id"]).ifBlank { name },
                name = name,
                aliases = strList(m["aliases"]),
                category = str(m["category"]).ifBlank { "character" },
                groupId = ((m["groupId"] ?: m["communityId"]) as? Number)?.toInt() ?: 0,
                importance = ((m["importance"] ?: m["centrality"]) as? Number)?.toFloat() ?: 0.5f,
                chapterCount = (m["chapterCount"] as? Number)?.toInt() ?: 1,
                firstChapterIndex = (m["firstChapterIndex"] as? Number)?.toInt() ?: 0,
                lastChapterIndex = (m["lastChapterIndex"] as? Number)?.toInt() ?: 0,
                summary = str(m["summary"]),
            )
        }
        val relations = ((netMap?.get("relations") ?: netMap?.get("edges")) as? List<*>).orEmpty().mapNotNull { item ->
            val m = item as? Map<String, Any?> ?: return@mapNotNull null
            val src = str(m["source"] ?: m["src"])
            val dst = str(m["target"] ?: m["dst"])
            val lbl = str(m["label"] ?: m["relationLabel"])
            if (src.isBlank() || dst.isBlank() || lbl.isBlank()) return@mapNotNull null
            EntityRelation(
                source = src,
                target = dst,
                label = lbl,
                kind = RelationKind.fromRaw(str(m["kind"] ?: m["polarity"]) + " " + lbl),
                weight = (m["weight"] as? Number)?.toInt() ?: 1,
                chapterIndex = (m["chapterIndex"] as? Number)?.toInt() ?: 0,
                chapterTitle = str(m["chapterTitle"]),
                note = str(m["note"] ?: m["evidenceNote"]),
            )
        }

        val topicTracks = ((map["topicTracks"] ?: map["themeTracks"]) as? List<*>).orEmpty().mapNotNull { item ->
            val m = item as? Map<String, Any?> ?: return@mapNotNull null
            val name = str(m["name"]).ifBlank { return@mapNotNull null }
            val weights = LinkedHashMap<Int, Int>()
            ((m["chapterWeights"] ?: m["chapterIntensities"]) as? Map<*, *>)?.forEach { (k, v) ->
                val idx = k?.toString()?.toIntOrNull()
                val w = (v as? Number)?.toInt()?.coerceIn(0, 5)
                if (idx != null && w != null) weights[idx] = w
            }
            TopicTrack(name, weights)
        }

        val threads = ((map["threads"] ?: map["foreshadowingArcs"]) as? List<*>).orEmpty().mapNotNull { item ->
            val m = item as? Map<String, Any?> ?: return@mapNotNull null
            val title = str(m["title"]).ifBlank { return@mapNotNull null }
            val (earlyIdx, earlyTitle) = matchChapter(
                str(m["earlyChapter"] ?: m["setupChapterTitle"]),
                (m["earlyChapterIndex"] as? Number)?.toInt(),
            )
            val (laterIdx, laterTitle) = matchChapter(
                str(m["laterChapter"] ?: m["payoffChapterTitle"]),
                (m["laterChapterIndex"] as? Number)?.toInt(),
            )
            ThreadLink(
                title = title,
                kind = str(m["kind"] ?: m["track"]).ifBlank { "thread" },
                earlyChapterIndex = earlyIdx.coerceAtLeast(0),
                earlyChapter = earlyTitle,
                earlyNote = str(m["earlyNote"] ?: m["setupSurface"]),
                laterChapterIndex = laterIdx.coerceAtLeast(earlyIdx.coerceAtLeast(0)),
                laterChapter = laterTitle,
                laterNote = str(m["laterNote"] ?: m["payoffTruth"]),
                explanation = str(m["explanation"] ?: m["significance"]),
            )
        }

        val passageNotes = ((map["passageNotes"] ?: map["quoteCards"]) as? List<*>).orEmpty().mapNotNull { item ->
            val m = item as? Map<String, Any?> ?: return@mapNotNull null
            val quote = str(m["quote"]).trim().trim('「', '」', '“', '”')
            if (quote.isBlank()) return@mapNotNull null
            val (chIdx, chTitle) = matchChapter(
                str(m["chapterTitle"]),
                (m["chapterIndex"] as? Number)?.toInt(),
            )
            PassageNote(
                quote = quote,
                chapterTitle = chTitle,
                chapterIndex = chIdx,
                context = str(m["context"] ?: m["contextScene"]),
                note = str(m["note"] ?: m["deepSubtext"]),
            )
        }

        val limitations = ((map["limitations"] ?: map["criticalLens"]) as? List<*>).orEmpty().mapNotNull { item ->
            val m = item as? Map<String, Any?> ?: return@mapNotNull null
            val topic = str(m["topic"] ?: m["title"]).ifBlank { return@mapNotNull null }
            val counterpoint = str(m["counterpoint"] ?: m["critiqueOrBlindSpot"]).ifBlank { return@mapNotNull null }
            LimitationNote(
                topic = topic,
                claim = str(m["claim"] ?: m["authorClaimOrDesign"]),
                counterpoint = counterpoint,
                boundary = str(m["boundary"] ?: m["boundaryCondition"]),
                chapterTitle = str(m["chapterTitle"] ?: m["anchorChapter"]),
            )
        }

        val dialogue = ((map["dialogue"] ?: map["roundtable"]) as? List<*>).orEmpty().mapNotNull { item ->
            val m = item as? Map<String, Any?> ?: return@mapNotNull null
            val text = str(m["text"] ?: m["content"]).ifBlank { return@mapNotNull null }
            val rawRole = str(m["role"] ?: m["speakerRole"]).lowercase()
            val isB = rawRole.contains("b")
            DialogueTurn(
                role = if (isB) "b" else "a",
                speaker = str(m["speaker"] ?: m["speakerName"]).ifBlank { if (isB) "追问" else "梳理" },
                topic = str(m["topic"] ?: m["topicTag"]),
                text = text,
                chapterTitle = str(m["chapterTitle"] ?: m["anchorChapter"]),
            )
        }

        val questions = ((map["questions"] ?: map["flashcards"]) as? List<*>).orEmpty().mapNotNull { item ->
            val m = item as? Map<String, Any?> ?: return@mapNotNull null
            val q = str(m["question"]).ifBlank { return@mapNotNull null }
            val a = str(m["answer"] ?: m["expertAnswer"]).ifBlank { return@mapNotNull null }
            StudyQuestion(
                question = q,
                hint = str(m["hint"] ?: m["scenarioHint"]),
                answer = a,
                chapterTitle = str(m["chapterTitle"] ?: m["anchorChapter"]),
            )
        }

        val sourcePassages = ((map["sourcePassages"] ?: map["evidenceSnippets"]) as? List<*>).orEmpty().mapNotNull { item ->
            val m = item as? Map<String, Any?> ?: return@mapNotNull null
            val text = str(m["text"] ?: m["verbatimExcerpt"]).ifBlank { return@mapNotNull null }
            SourcePassage(
                chapterIndex = (m["chapterIndex"] as? Number)?.toInt() ?: 0,
                chapterTitle = str(m["chapterTitle"]),
                text = text,
                query = str(m["query"] ?: m["topicQuery"]),
            )
        }

        val chapterStructures = LinkedHashMap<Int, OutlineNode>()
        ((map["chapterStructures"] ?: map["chapterMicroMindmaps"]) as? Map<*, *>)?.forEach { (k, v) ->
            val idx = k?.toString()?.toIntOrNull() ?: return@forEach
            val nm = v as? Map<String, Any?> ?: return@forEach
            val node = parseOutlineNodeMap(nm)
            if (node.children.isNotEmpty()) chapterStructures[idx] = node
        }

        return AnalysisExtraPayload(
            overview = overview,
            sections = sections,
            network = EntityNetwork(nodes, relations),
            topicTracks = topicTracks,
            threads = threads,
            passageNotes = passageNotes,
            limitations = limitations,
            dialogue = dialogue,
            questions = questions,
            sourcePassages = sourcePassages,
            chapterStructures = chapterStructures,
            cutoffChapterIndex = ((map["cutoffChapterIndex"] ?: map["horizonMaxChapterIndex"]) as? Number)?.toInt() ?: -1,
            cutoffLabel = str(map["cutoffLabel"] ?: map["horizonChapterLabel"]),
            cutoffChunkIndex = (map["cutoffChunkIndex"] as? Number)?.toInt() ?: -1,
            checkpointKey = str(map["checkpointKey"]),
        )
    }

    private fun str(v: Any?): String = when (v) {
        is String -> v.trim()
        is Number, is Boolean -> v.toString()
        else -> ""
    }

    private fun strList(v: Any?): List<String> = when (v) {
        is List<*> -> v.mapNotNull { (it as? String)?.trim()?.takeIf { s -> s.isNotEmpty() } }
        is String -> v.split('、', '，', ',', '；', ';')
            .map { it.trim() }
            .filter { it.isNotEmpty() }
        else -> emptyList()
    }
}

/** 轻量级纯 Kotlin JSON 递归下降读取器。 */
private class JsonReader(private val s: String) {
    private var pos = 0

    fun readValue(): Any? {
        skipWs()
        if (pos >= s.length) error("Unexpected EOF")
        return when (val c = s[pos]) {
            '{' -> readObject()
            '[' -> readArray()
            '"' -> readString()
            't', 'f' -> readBoolean()
            'n' -> readNull()
            else -> if (c == '-' || c.isDigit()) readNumber() else error("Unexpected char '$c' at $pos")
        }
    }

    private fun readObject(): Map<String, Any?> {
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
                return map
            }
            val key = readString()
            skipWs()
            if (pos >= s.length || s[pos] != ':') error("Expected ':' at $pos")
            pos++
            val value = readValue()
            map[key] = value
            skipWs()
            if (pos < s.length && s[pos] == ',') {
                pos++
                skipWs()
                if (pos < s.length && s[pos] == '}') {
                    pos++
                    return map
                }
            } else if (pos < s.length && s[pos] == '}') {
                pos++
                return map
            } else {
                error("Expected ',' or '}' at $pos")
            }
        }
        error("Unterminated object")
    }

    private fun readArray(): List<Any?> {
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
                return list
            }
            list.add(readValue())
            skipWs()
            if (pos < s.length && s[pos] == ',') {
                pos++
                skipWs()
                if (pos < s.length && s[pos] == ']') {
                    pos++
                    return list
                }
            } else if (pos < s.length && s[pos] == ']') {
                pos++
                return list
            } else {
                error("Expected ',' or ']' at $pos")
            }
        }
        error("Unterminated array")
    }

    private fun readString(): String {
        if (s[pos] != '"') error("Expected '\"' at $pos")
        pos++
        val sb = StringBuilder()
        while (pos < s.length) {
            val c = s[pos++]
            if (c == '"') return sb.toString()
            if (c == '\\') {
                if (pos >= s.length) error("EOF in escape")
                when (val esc = s[pos++]) {
                    '"', '\\', '/' -> sb.append(esc)
                    'b' -> sb.append('\b')
                    'f' -> sb.append('\u000C')
                    'n' -> sb.append('\n')
                    'r' -> sb.append('\r')
                    't' -> sb.append('\t')
                    'u' -> {
                        if (pos + 4 > s.length) error("Bad unicode escape")
                        sb.append(s.substring(pos, pos + 4).toInt(16).toChar())
                        pos += 4
                    }
                    else -> sb.append(esc)
                }
            } else {
                sb.append(c)
            }
        }
        error("Unterminated string")
    }

    private fun readBoolean(): Boolean {
        return if (s.startsWith("true", pos)) {
            pos += 4
            true
        } else if (s.startsWith("false", pos)) {
            pos += 5
            false
        } else {
            error("Invalid boolean at $pos")
        }
    }

    private fun readNull(): Any? {
        if (s.startsWith("null", pos)) {
            pos += 4
            return null
        }
        error("Invalid null at $pos")
    }

    private fun readNumber(): Number {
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
        return if (isFloat) token.toDouble() else (token.toLongOrNull() ?: token.toDouble())
    }

    private fun skipWs() {
        while (pos < s.length && s[pos].isWhitespace()) pos++
    }
}

/** 轻量级纯 Kotlin JSON 序列化器。 */
private object JsonWriter {
    fun stringify(value: Any?): String {
        val sb = StringBuilder()
        write(sb, value)
        return sb.toString()
    }

    private fun write(sb: StringBuilder, v: Any?) {
        when (v) {
            null -> sb.append("null")
            is Boolean -> sb.append(v)
            is Number -> {
                val d = v.toDouble()
                if (d.isNaN() || d.isInfinite()) sb.append("0") else sb.append(v)
            }
            is String -> writeString(sb, v)
            is Map<*, *> -> {
                sb.append('{')
                var first = true
                for ((k, item) in v) {
                    if (k == null) continue
                    if (!first) sb.append(',')
                    first = false
                    writeString(sb, k.toString())
                    sb.append(':')
                    write(sb, item)
                }
                sb.append('}')
            }
            is Iterable<*> -> {
                sb.append('[')
                var first = true
                for (item in v) {
                    if (!first) sb.append(',')
                    first = false
                    write(sb, item)
                }
                sb.append(']')
            }
            else -> writeString(sb, v.toString())
        }
    }

    private fun writeString(sb: StringBuilder, s: String) {
        sb.append('"')
        for (c in s) {
            when (c) {
                '"' -> sb.append("\\\"")
                '\\' -> sb.append("\\\\")
                '\b' -> sb.append("\\b")
                '\u000C' -> sb.append("\\f")
                '\n' -> sb.append("\\n")
                '\r' -> sb.append("\\r")
                '\t' -> sb.append("\\t")
                else -> if (c.code < 0x20) {
                    sb.append("\\u").append(c.code.toString(16).padStart(4, '0'))
                } else {
                    sb.append(c)
                }
            }
        }
        sb.append('"')
    }
}
