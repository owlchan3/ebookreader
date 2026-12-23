package com.ebookreader.domain.rag

import com.ebookreader.domain.model.BookChunk
import com.ebookreader.domain.model.DecomposedChapter

data class ResolvedEntity(
    val canonicalName: String,
    val aliases: List<String>,
)

data class ChapterAppearance(
    val chapterTitle: String,
    val firstChunkIndex: Int,
    val lastChunkIndex: Int,
    val mentionCount: Int,
    val matchedAliases: Set<String>,
)

data class ArcWindow(
    val chunk: BookChunk,
    val snippet: String,
    val mentionCount: Int,
    val bucketIndex: Int,
)

data class LongArcResult(
    val entities: List<ResolvedEntity>,
    val totalMentions: Int,
    val matchedChunkCount: Int,
    val chapterAppearances: List<ChapterAppearance>,
    val windows: List<ArcWindow>,
    val appearanceMapText: String,
)

/**
 * L0 本地零成本实体出场扫描与跨度分桶长线追踪器（纯 Kotlin，无 Android 依赖）。
 *
 * 复用世界书 `aliasMap` 做别名归并，扫描本地分块生成 100% 不漏章的出场地图，
 * 并按时间跨度分桶抽取实体最密集的原文窗口，避免纯 RAG 高潮扎堆遗漏首尾。
 */
object EntityArcTracker {

    private val LONG_ARC_KEYWORDS = listOf(
        "经历", "一生", "生平", "轨迹", "成长", "演变", "蜕变", "命运",
        "结局", "下场", "后来怎么样", "最后怎么样", "从头到尾", "全过程",
        "发展历程", "来龙去脉", "前因后果", "时间线", "人物线", "感情线",
        "伏笔", "沿革", "变迁", "兴衰", "发展史", "流变",
    )

    private val LONG_ARC_PATTERNS = listOf(
        Regex("""(全书|整本书|所有|全部).{0,6}(出场|戏份|表现|历程|经过|事件|经历)"""),
        Regex("""(完整|详细|系统|全面).{0,6}(经历|故事|历程|脉络|发展|经过|变化|成长)"""),
        Regex("""(梳理|总结|盘点|追踪).{0,8}(经历|生平|一生|脉络|线索|发展|成长|变化|关系|表现|历程|戏份)"""),
        Regex("""(如何|怎么).{0,4}一步步"""),
        Regex("""从.{1,10}到.{1,10}(变化|演变|发展|成长|堕落|崛起)"""),
    )

    private val QUOTED_ENTITY_REGEX = Regex("""[《「『“"【]([^》」』”"】]{2,12})[》」』”"】]""")

    private val LEADING_PREFIXES = listOf(
        "能不能", "帮我梳理一下", "帮我总结一下", "帮我分析一下", "帮我查一下", "帮我盘点一下",
        "帮我追踪一下", "帮我介绍一下", "帮我讲讲", "帮我说说", "梳理一下", "总结一下",
        "分析一下", "盘点一下", "追踪一下", "介绍一下", "查一下", "查查", "帮我", "帮忙",
        "请", "可以", "梳理", "总结", "分析", "盘点", "追踪", "介绍", "讲讲", "说说",
        "这本书里", "这本书中", "本书中", "整本书里", "整本书中", "全书里", "全书中",
        "书中", "关于", "详细", "完整", "全书", "整本书",
    )

    private val TRAILING_SUFFIXES = listOf(
        Regex("""[？?！!。，,]+$"""),
        Regex("""(怎么|如何)一步步.*$"""),
        Regex("""的(完整经历|全书经历|所有经历|全部经历|发展历程|来龙去脉|前因后果|完整故事|经历|一生|生平|成长|变化|演变|命运|结局|下场|伏笔|脉络|时间线|人物线|感情线|兴衰|沿革|变迁|发展史|流变|过程|全过程|轨迹|蜕变|故事|戏份|出场|表现)$"""),
        Regex("""(所有出场|全部戏份|从头到尾|后来怎么样|最后怎么样|经历了什么|发生了什么|有哪些.*|是谁|怎么样)$"""),
        Regex("""(完整经历|全书经历|发展历程|来龙去脉|前因后果|经历|一生|生平|成长|变化|演变|命运|结局|下场|伏笔|脉络|时间线|兴衰|沿革|变迁|发展史|流变|全过程|轨迹|蜕变)$"""),
    )

    private val ROLE_PREFIXES = listOf(
        "主角", "男主", "女主", "反派", "配角", "人物", "角色", "概念", "制度", "定理",
    )

    private val STOPWORDS = setOf(
        "全书", "本书", "这本书", "故事", "剧情", "主线", "支线", "时间线", "人物", "角色",
        "主角", "配角", "反派", "作者", "什么", "怎么", "为什么", "如何", "问题", "内容",
        "背景", "世界观", "伏笔", "关系", "结局", "经历", "一生", "生平", "脉络", "发展",
        "变化", "历史", "社会", "制度", "概念", "自己", "他们", "她们", "我们", "这个",
        "那个", "哪些", "时候", "事情", "所有", "全部", "完整", "详细", "一下", "梳理",
    )

    private val SPLIT_ENTITY_REGEX = Regex("""[和与跟及、，,/]""")

    private val FLASHBACK_PATTERNS = listOf(
        "回忆", "想起", "记得", "那时候", "当时", "那年", "曾经",
        "回想", "往事", "从前", "以前", "脑海里浮现", "记忆",
    )

    fun isLongArcQuery(query: String): Boolean {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return false
        if (LONG_ARC_KEYWORDS.any { trimmed.contains(it) }) return true
        return LONG_ARC_PATTERNS.any { it.containsMatchIn(trimmed) }
    }

    fun resolveTargetEntities(
        query: String,
        aliasMap: Map<String, List<String>>,
    ): List<ResolvedEntity> {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return emptyList()
        val loweredQuery = trimmed.lowercase()

        val resolved = LinkedHashMap<String, ResolvedEntity>()

        // Step A: 优先复用世界书 aliasMap 做精确别名归并
        for ((rawCanonical, rawKeys) in aliasMap) {
            val canonical = rawCanonical.trim()
            if (canonical.isEmpty()) continue
            val allTerms = (listOf(canonical) + rawKeys)
                .map { it.trim() }
                .filter { it.length >= 2 }
                .distinct()
            if (allTerms.isEmpty()) continue

            val hit = allTerms.any { term -> loweredQuery.contains(term.lowercase()) }
            if (hit && canonical !in resolved) {
                resolved[canonical] = ResolvedEntity(canonicalName = canonical, aliases = allTerms)
            }
        }

        if (resolved.size >= 3) return resolved.values.take(3)

        // Step B: 零 Token 实体名提取兜底（未命中世界书或仅命中部分时补充）
        val existingTermsLower = resolved.values
            .flatMap { it.aliases }
            .map { it.lowercase() }
            .toSet()

        fun addCandidate(raw: String) {
            if (resolved.size >= 3) return
            val cleaned = cleanEntityCandidate(raw) ?: return
            val lower = cleaned.lowercase()
            if (lower in existingTermsLower || resolved.keys.any { it.equals(cleaned, ignoreCase = true) }) {
                return
            }
            resolved[cleaned] = ResolvedEntity(canonicalName = cleaned, aliases = listOf(cleaned))
        }

        // B1: 优先提取书名号/引号/方括号中的专名
        QUOTED_ENTITY_REGEX.findAll(trimmed).forEach { m ->
            addCandidate(m.groupValues[1])
        }

        // B2: 若仍为空，剥离常见指令前缀与长线提问后缀后切分候选实体
        if (resolved.isEmpty()) {
            var core = trimmed
            var changed = true
            while (changed) {
                changed = false
                for (prefix in LEADING_PREFIXES) {
                    if (core.startsWith(prefix)) {
                        core = core.removePrefix(prefix).trim()
                        changed = true
                    }
                }
            }
            changed = true
            while (changed) {
                changed = false
                for (pattern in TRAILING_SUFFIXES) {
                    val next = pattern.replace(core, "").trim()
                    if (next != core) {
                        core = next
                        changed = true
                    }
                }
            }
            // 移除残余的“的”或“在……中”
            core = core.removePrefix("在").trim()
            if (core.contains("的") && core.length > 5) {
                val afterDe = core.substringAfterLast("的").trim()
                if (afterDe.length in 2..10 && afterDe !in STOPWORDS) {
                    core = afterDe
                } else {
                    core = core.substringBefore("的").trim()
                }
            }
            core = core.removeSuffix("的").trim()

            for (part in core.split(SPLIT_ENTITY_REGEX)) {
                addCandidate(part)
            }
        }

        return resolved.values.take(3)
    }

    private fun cleanEntityCandidate(raw: String): String? {
        var s = raw.trim().trim('的', '了', '吗', '呢', '吧', '啊', ' ', '　', '：', ':')
        for (prefix in ROLE_PREFIXES) {
            if (s.startsWith(prefix) && s.length - prefix.length >= 2) {
                s = s.removePrefix(prefix).trim()
            }
        }
        if (s.length !in 2..12) return null
        if (s in STOPWORDS) return null
        if (s.all { it.isDigit() || it.isWhitespace() }) return null
        return s
    }

    fun analyze(
        query: String,
        chunks: List<BookChunk>,
        aliasMap: Map<String, List<String>>,
        bucketCount: Int = 12,
        maxWindows: Int = 18,
        maxWindowChars: Int = 1000,
    ): LongArcResult? {
        if (chunks.isEmpty()) return null
        val entities = resolveTargetEntities(query, aliasMap)
        if (entities.isEmpty()) return null

        val searchTerms = entities
            .flatMap { it.aliases }
            .map { it.trim() }
            .filter { it.length >= 2 }
            .distinctBy { it.lowercase() }
            .sortedByDescending { it.length }
        if (searchTerms.isEmpty()) return null

        val sortedChunks = chunks.sortedWith(compareBy<BookChunk> { it.bookId }.thenBy { it.chunkIndex })

        data class MatchedChunk(
            val chunk: BookChunk,
            val mentionCount: Int,
            val matchedAliases: Set<String>,
            val effectiveScore: Double,
        )

        val matched = mutableListOf<MatchedChunk>()
        var totalMentions = 0

        for (chunk in sortedChunks) {
            val scanResult = countNonOverlappingMentions(
                text = if (chunk.chapterTitle.isNotBlank()) "${chunk.chapterTitle}\n${chunk.content}" else chunk.content,
                terms = searchTerms,
            )
            if (scanResult.first > 0) {
                totalMentions += scanResult.first
                val isFlashback = hasFlashbackMarker(chunk)
                val effScore = scanResult.first * if (isFlashback) 0.6 else 1.0
                matched.add(
                    MatchedChunk(
                        chunk = chunk,
                        mentionCount = scanResult.first,
                        matchedAliases = scanResult.second,
                        effectiveScore = effScore,
                    )
                )
            }
        }

        if (matched.isEmpty()) return null

        // 生成 100% 不漏章的出场地图（保持原书时序）
        val chapterOrder = LinkedHashMap<String, MutableList<MatchedChunk>>()
        for (m in matched) {
            val title = m.chunk.chapterTitle.ifBlank { "片段 #${m.chunk.chunkIndex + 1}" }
            val key = "${m.chunk.bookId}::$title"
            chapterOrder.getOrPut(key) { mutableListOf() }.add(m)
        }
        val chapterAppearances = chapterOrder.values.map { group ->
            val first = group.first().chunk
            val last = group.last().chunk
            ChapterAppearance(
                chapterTitle = first.chapterTitle.ifBlank { "片段 #${first.chunkIndex + 1}" },
                firstChunkIndex = first.chunkIndex,
                lastChunkIndex = last.chunkIndex,
                mentionCount = group.sumOf { it.mentionCount },
                matchedAliases = group.flatMapTo(LinkedHashSet()) { it.matchedAliases },
            )
        }

        // 跨度分桶抽样
        val safeMaxWindows = maxWindows.coerceAtLeast(1)
        val selectedWithBucket: List<Pair<MatchedChunk, Int>> = if (matched.size <= safeMaxWindows) {
            matched.mapIndexed { idx, item -> item to idx }
        } else {
            val minIdx = matched.first().chunk.chunkIndex
            val maxIdx = matched.last().chunk.chunkIndex
            val span = (maxIdx - minIdx).coerceAtLeast(1)
            val kBuckets = bucketCount.coerceIn(1, safeMaxWindows)

            val buckets = Array(kBuckets) { mutableListOf<MatchedChunk>() }
            for (item in matched) {
                val bucket = (((item.chunk.chunkIndex - minIdx).toLong() * kBuckets) / (span + 1L))
                    .toInt()
                    .coerceIn(0, kBuckets - 1)
                buckets[bucket].add(item)
            }

            // 为每个非空桶按 effectiveScore DESC, chunkIndex ASC 排好序
            val sortedBuckets = buckets.map { list ->
                list.sortedWith(
                    compareByDescending<MatchedChunk> { it.effectiveScore }
                        .thenBy { it.chunk.chunkIndex }
                ).toMutableList()
            }

            val picked = mutableListOf<Pair<MatchedChunk, Int>>()
            val pickedIds = HashSet<String>()

            // Pass 1: 每个非空桶先选出 1 个最密集片段，保证首尾全跨度覆盖
            for (b in 0 until kBuckets) {
                val head = sortedBuckets[b].firstOrNull() ?: continue
                sortedBuckets[b].removeAt(0)
                val key = "${head.chunk.bookId}:${head.chunk.chunkIndex}"
                if (pickedIds.add(key)) {
                    picked.add(head to b)
                }
            }

            // Pass 2: 若仍有配额，按桶轮询补齐次高密度片段
            var addedInRound = true
            while (picked.size < safeMaxWindows && addedInRound) {
                addedInRound = false
                // 按剩余候选最高分顺序轮询，优先补内容最丰富的阶段
                val candidateBuckets = (0 until kBuckets)
                    .filter { sortedBuckets[it].isNotEmpty() }
                    .sortedByDescending { sortedBuckets[it].first().effectiveScore }
                for (b in candidateBuckets) {
                    if (picked.size >= safeMaxWindows) break
                    val next = sortedBuckets[b].removeAt(0)
                    val key = "${next.chunk.bookId}:${next.chunk.chunkIndex}"
                    if (pickedIds.add(key)) {
                        picked.add(next to b)
                        addedInRound = true
                    }
                }
            }

            picked.sortedWith(
                compareBy<Pair<MatchedChunk, Int>> { it.first.chunk.bookId }
                    .thenBy { it.first.chunk.chunkIndex }
            )
        }

        val windows = selectedWithBucket.map { (m, bucketIdx) ->
            ArcWindow(
                chunk = m.chunk,
                snippet = extractDenseWindow(m.chunk.content, searchTerms, maxWindowChars),
                mentionCount = m.mentionCount,
                bucketIndex = bucketIdx,
            )
        }

        val effectiveBuckets = if (matched.size <= safeMaxWindows) windows.size else bucketCount.coerceIn(1, safeMaxWindows)
        val mapText = buildAppearanceMapText(
            entities = entities,
            totalMentions = totalMentions,
            appearances = chapterAppearances,
            bucketCount = effectiveBuckets,
            windowCount = windows.size,
        )

        return LongArcResult(
            entities = entities,
            totalMentions = totalMentions,
            matchedChunkCount = matched.size,
            chapterAppearances = chapterAppearances,
            windows = windows,
            appearanceMapText = mapText,
        )
    }

    /**
     * 已拆书（L2 账本）过滤：筛选标题、梗概、关键事件或人物字段命中目标实体（含别名）的章节。
     */
    fun filterDecomposedChaptersForEntities(
        chapters: List<DecomposedChapter>,
        entities: List<ResolvedEntity>,
    ): List<DecomposedChapter> {
        if (chapters.isEmpty() || entities.isEmpty()) return emptyList()
        val terms = entities
            .flatMap { it.aliases }
            .map { it.trim().lowercase() }
            .filter { it.length >= 2 }
            .distinct()
        if (terms.isEmpty()) return emptyList()

        return chapters.filter { ch ->
            val combined = "${ch.title}\n${ch.summary}\n${ch.events}\n${ch.characters}".lowercase()
            terms.any { combined.contains(it) }
        }
    }

    internal fun extractDenseWindow(
        content: String,
        terms: List<String>,
        maxChars: Int,
    ): String {
        if (maxChars <= 0) return ""
        if (content.length <= maxChars) return content

        val lowered = content.lowercase()
        val matchOffsets = mutableListOf<Int>()
        val loweredTerms = terms.map { it.lowercase() }.filter { it.isNotEmpty() }

        for (term in loweredTerms) {
            var idx = lowered.indexOf(term)
            while (idx >= 0) {
                matchOffsets.add(idx)
                idx = lowered.indexOf(term, idx + term.length)
            }
        }
        if (matchOffsets.isEmpty()) {
            return content.take(maxChars) + "…"
        }
        matchOffsets.sort()

        // 滑动窗口找出命中最密集的位置
        var bestStart = 0
        var bestCount = 0
        var right = 0
        for (left in matchOffsets.indices) {
            while (right < matchOffsets.size && matchOffsets[right] - matchOffsets[left] <= maxChars) {
                right++
            }
            val count = right - left
            if (count > bestCount) {
                bestCount = count
                val windowCenter = (matchOffsets[left] + matchOffsets[right - 1]) / 2
                bestStart = (windowCenter - maxChars / 2).coerceIn(0, (content.length - maxChars).coerceAtLeast(0))
            }
        }

        val end = (bestStart + maxChars).coerceAtMost(content.length)
        val prefix = if (bestStart > 0) "…" else ""
        val suffix = if (end < content.length) "…" else ""
        return prefix + content.substring(bestStart, end) + suffix
    }

    private fun countNonOverlappingMentions(
        text: String,
        terms: List<String>,
    ): Pair<Int, Set<String>> {
        if (text.isEmpty() || terms.isEmpty()) return 0 to emptySet()
        val lowered = text.lowercase()
        val occupied = BooleanArray(lowered.length)
        val matchedAliases = LinkedHashSet<String>()
        var count = 0

        // terms 已按长度降序排列，避免短词与长词重复计数
        for (term in terms) {
            val t = term.lowercase()
            if (t.isEmpty()) continue
            var from = 0
            while (from <= lowered.length - t.length) {
                val idx = lowered.indexOf(t, from)
                if (idx < 0) break
                val end = idx + t.length
                var overlaps = false
                for (i in idx until end) {
                    if (occupied[i]) {
                        overlaps = true
                        break
                    }
                }
                if (!overlaps) {
                    for (i in idx until end) occupied[i] = true
                    count++
                    matchedAliases.add(term)
                    from = end
                } else {
                    from = idx + 1
                }
            }
        }
        return count to matchedAliases
    }

    private fun hasFlashbackMarker(chunk: BookChunk): Boolean {
        val sample = chunk.eventSummary.ifBlank { chunk.content.take(200) }
        return FLASHBACK_PATTERNS.any { sample.contains(it) }
    }

    private fun buildAppearanceMapText(
        entities: List<ResolvedEntity>,
        totalMentions: Int,
        appearances: List<ChapterAppearance>,
        bucketCount: Int,
        windowCount: Int,
    ): String = buildString {
        val entityDesc = entities.joinToString("、") { e ->
            if (e.aliases.size > 1) {
                "「${e.canonicalName}」（归并别名：${e.aliases.joinToString(" / ")}）"
            } else {
                "「${e.canonicalName}」"
            }
        }
        appendLine("实体追踪：$entityDesc")
        appendLine("全书共命中 $totalMentions 次，分布在 ${appearances.size} 个章节（覆盖首尾全跨度，分 $bucketCount 阶段抽样 $windowCount 段按时序排列）：")
        append("出场地图：")
        if (appearances.size <= 36) {
            append(appearances.joinToString(" → ") { "${it.chapterTitle}(${it.mentionCount})" })
        } else {
            val head = appearances.take(18).joinToString(" → ") { "${it.chapterTitle}(${it.mentionCount})" }
            val tail = appearances.takeLast(18).joinToString(" → ") { "${it.chapterTitle}(${it.mentionCount})" }
            val omitted = appearances.size - 36
            append("$head → …（中略 $omitted 章）… → $tail")
        }
    }
}
