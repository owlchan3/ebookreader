package com.ebookreader.domain.decompose

import com.ebookreader.domain.model.ChapterEntityLedger
import com.ebookreader.domain.model.DecomposedChapter
import com.ebookreader.domain.model.EntityNetwork
import com.ebookreader.domain.model.EntityNode
import com.ebookreader.domain.model.EntityRelation
import com.ebookreader.domain.model.RelationKind
import com.ebookreader.domain.model.TopicTrack
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * 纯 Kotlin 实体关系图构建、聚类、章节进度切片与力导向无重叠布局计算器。
 */
object EntityGraphEngine {

    data class PlacedEntityNode(
        val node: EntityNode,
        val x: Float,
        val y: Float,
        val radius: Float,
    )

    data class MergedRelationEdge(
        val sourceId: String,
        val targetId: String,
        val latestLabel: String,
        val historyText: String,
        val kind: RelationKind,
        val totalWeight: Int,
        val firstChapterIndex: Int,
        val lastChapterIndex: Int,
        val lastChapterTitle: String,
        val changedAcrossChapters: Boolean,
    )

    data class ForceGraphLayout(
        val nodes: List<PlacedEntityNode>,
        val edges: List<MergedRelationEdge>,
        val canvasSize: Float,
    ) {
        private val byId = nodes.associateBy { it.node.id }

        fun positionOf(id: String): PlacedEntityNode? = byId[id]

        fun hitTest(x: Float, y: Float, padding: Float = 14f): PlacedEntityNode? =
            nodes.minByOrNull { hypot(x - it.x, y - it.y) }
                ?.takeIf { hypot(x - it.x, y - it.y) <= it.radius + padding }
    }

    data class PresenceHistogram(
        val buckets: FloatArray,
        val peakBucket: Int,
        val peakChapterIndex: Int,
        val peakChapterTitle: String,
    )

    fun buildNetwork(
        ledger: List<ChapterEntityLedger>,
        explicitRelations: List<EntityRelation>,
        aliases: Map<String, List<String>> = emptyMap(),
        maxNodes: Int = 46,
    ): EntityNetwork {
        if (ledger.isEmpty() && explicitRelations.isEmpty()) return EntityNetwork()

        val aliasLookup = buildAliasLookup(ledger, aliases)
        fun canonical(raw: String): String {
            val clean = StructureLayoutEngine.stripMarkup(raw).trim()
            return aliasLookup[clean.lowercase()] ?: clean
        }

        val aliasesByCanonical = HashMap<String, LinkedHashSet<String>>()
        for ((main, list) in aliases) {
            val c = canonical(main)
            list.map { StructureLayoutEngine.stripMarkup(it).trim() }
                .filter { it.length >= 2 && !it.equals(c, ignoreCase = true) }
                .forEach { aliasesByCanonical.getOrPut(c) { LinkedHashSet() }.add(it) }
        }
        for ((akaLower, canon) in aliasLookup) {
            if (!akaLower.equals(canon, ignoreCase = true)) {
                val surface = ledger.firstOrNull { it.entityName.trim().lowercase() == akaLower }?.entityName?.trim()
                if (!surface.isNullOrBlank() && surface != canon) {
                    aliasesByCanonical.getOrPut(canon) { LinkedHashSet() }.add(surface)
                }
            }
        }

        val normLedger = ledger.mapNotNull { row ->
            val name = canonical(row.entityName)
            if (name.length < 2) null else row.copy(entityName = name)
        }
        val normExplicit = explicitRelations.mapNotNull { rel ->
            val s = canonical(rel.source)
            val t = canonical(rel.target)
            if (s.length < 2 || t.length < 2 || s.equals(t, ignoreCase = true)) null
            else rel.copy(source = s, target = t)
        }

        val allRelations = if (normExplicit.size >= 6) {
            normExplicit
        } else {
            normExplicit + synthesizeCoOccurrenceRelations(normLedger, normExplicit)
        }

        val byEntity = normLedger.groupBy { it.entityName }
        val candidates = LinkedHashSet<String>().apply {
            addAll(byEntity.keys)
            allRelations.forEach { add(it.source); add(it.target) }
        }
        if (candidates.isEmpty()) return EntityNetwork()

        val degree = HashMap<String, Int>()
        for (r in allRelations) {
            degree[r.source] = (degree[r.source] ?: 0) + r.weight
            degree[r.target] = (degree[r.target] ?: 0) + r.weight
        }

        val kept = candidates
            .sortedByDescending { name ->
                val chs = byEntity[name]?.map { it.chapterIndex }?.distinct()?.size ?: 1
                chs * 3 + (degree[name] ?: 0) * 4
            }
            .take(maxNodes.coerceAtLeast(8))
            .toSet()

        val filteredRelations = allRelations.filter { it.source in kept && it.target in kept }
        val importance = computeCentrality(kept, filteredRelations, byEntity)
        val groups = clusterGroups(kept, filteredRelations, importance)

        val nodes = kept.map { name ->
            val rows = byEntity[name].orEmpty().sortedBy { it.chapterIndex }
            val cat = rows.groupingBy { it.entityType.trim().lowercase() }
                .eachCount()
                .maxByOrNull { it.value }?.key ?: "character"
            val chIndices = rows.map { it.chapterIndex }.distinct()
            val firstIdx = chIndices.minOrNull()
                ?: filteredRelations.filter { it.source == name || it.target == name }.minOfOrNull { it.chapterIndex }
                ?: 0
            val lastIdx = chIndices.maxOrNull()
                ?: filteredRelations.filter { it.source == name || it.target == name }.maxOfOrNull { it.chapterIndex }
                ?: firstIdx
            val brief = if (rows.isNotEmpty()) {
                val firstRole = rows.first().roleOrAction
                val lastRole = rows.last().roleOrAction
                if (chIndices.size > 1 && firstRole != lastRole) {
                    "${DecomposeJsonCodec.smartClip(firstRole, 40)} → ${DecomposeJsonCodec.smartClip(lastRole, 40)}"
                } else {
                    DecomposeJsonCodec.smartClip(firstRole, 80)
                }
            } else ""

            EntityNode(
                id = name,
                name = name,
                aliases = aliasesByCanonical[name]?.take(6)?.toList().orEmpty(),
                category = cat,
                groupId = groups[name] ?: 0,
                importance = importance[name] ?: 0.35f,
                chapterCount = chIndices.size.coerceAtLeast(1),
                firstChapterIndex = firstIdx,
                lastChapterIndex = lastIdx,
                summary = brief,
            )
        }.sortedByDescending { it.importance }

        return EntityNetwork(nodes = nodes, relations = filteredRelations)
    }

    fun sliceUpToChapter(
        network: EntityNetwork,
        maxChapterIndex: Int = Int.MAX_VALUE,
    ): Pair<List<EntityNode>, List<MergedRelationEdge>> {
        val activeRels = network.relations.filter { it.chapterIndex <= maxChapterIndex }
        val activeNodes = network.nodes.filter { n ->
            n.firstChapterIndex <= maxChapterIndex ||
                activeRels.any { it.source == n.id || it.target == n.id }
        }
        val activeIds = activeNodes.mapTo(HashSet()) { it.id }

        val byPair = activeRels
            .filter { it.source in activeIds && it.target in activeIds }
            .groupBy { unorderedKey(it.source, it.target) }

        val merged = byPair.values.map { list ->
            val ordered = list.sortedBy { it.chapterIndex }
            val first = ordered.first()
            val last = ordered.last()
            val labels = ordered.map { it.label }.distinct()
            val nonNeutralKinds = ordered.map { it.kind }.filter { it != RelationKind.ASSOCIATION }.toSet()
            val polarityChanged = (RelationKind.COOPERATION in nonNeutralKinds && RelationKind.OPPOSITION in nonNeutralKinds) ||
                labels.size >= 2
            val history = if (labels.size >= 2) {
                labels.take(3).joinToString(" → ")
            } else {
                last.note.ifBlank { last.label }
            }
            MergedRelationEdge(
                sourceId = last.source,
                targetId = last.target,
                latestLabel = last.label,
                historyText = history,
                kind = last.kind,
                totalWeight = ordered.sumOf { it.weight },
                firstChapterIndex = first.chapterIndex,
                lastChapterIndex = last.chapterIndex,
                lastChapterTitle = last.chapterTitle,
                changedAcrossChapters = polarityChanged,
            )
        }
        return activeNodes to merged
    }

    fun layoutForceGraph(
        network: EntityNetwork,
        maxChapterIndex: Int = Int.MAX_VALUE,
        canvasSize: Float = 1040f,
    ): ForceGraphLayout {
        val (nodes, edges) = sliceUpToChapter(network, maxChapterIndex)
        if (nodes.isEmpty()) return ForceGraphLayout(emptyList(), emptyList(), canvasSize)

        val n = nodes.size
        val center = canvasSize / 2f
        val margin = 88f
        val px = FloatArray(n)
        val py = FloatArray(n)
        val radii = FloatArray(n) { i -> 16f + nodes[i].importance * 20f }

        val groupIds = nodes.map { it.groupId }.distinct().sorted()
        val groupCount = groupIds.size.coerceAtLeast(1)
        val angleByGroup = groupIds.withIndex().associate { (idx, gid) ->
            gid to (2.0 * Math.PI * idx / groupCount)
        }

        nodes.forEachIndexed { i, node ->
            if (i == 0) {
                px[i] = center
                py[i] = center
            } else {
                val base = angleByGroup[node.groupId] ?: 0.0
                val ang = base + ((i % 7) - 3) * 0.21
                val dist = 135f + (1f - node.importance) * 255f + (i % 4) * 30f
                px[i] = (center + cos(ang) * dist).toFloat()
                py[i] = (center + sin(ang) * dist).toFloat()
            }
        }

        if (n > 1) {
            val idxOf = nodes.withIndex().associate { it.value.id to it.index }
            val k = sqrt((canvasSize * canvasSize) / (n * 1.35f)).coerceIn(92f, 235f)
            val dxArr = FloatArray(n)
            val dyArr = FloatArray(n)
            val steps = 80

            for (step in 0 until steps) {
                val temp = (canvasSize * 0.15f) * (1f - step.toFloat() / steps).coerceAtLeast(0.03f)
                dxArr.fill(0f)
                dyArr.fill(0f)

                for (i in 0 until n) {
                    for (j in i + 1 until n) {
                        var dx = px[i] - px[j]
                        var dy = py[i] - py[j]
                        if (dx == 0f && dy == 0f) {
                            dx = 0.5f * (i + 1)
                            dy = -0.5f * (j + 1)
                        }
                        val d = hypot(dx, dy).coerceAtLeast(1f)
                        val minGap = radii[i] + radii[j] + 42f
                        val boost = if (d < minGap) 2.1f else 1.0f
                        val f = (k * k / d) * boost
                        val fx = (dx / d) * f
                        val fy = (dy / d) * f
                        dxArr[i] += fx; dyArr[i] += fy
                        dxArr[j] -= fx; dyArr[j] -= fy
                    }
                }

                for (e in edges) {
                    val u = idxOf[e.sourceId] ?: continue
                    val v = idxOf[e.targetId] ?: continue
                    val dx = px[u] - px[v]
                    val dy = py[u] - py[v]
                    val d = hypot(dx, dy).coerceAtLeast(1f)
                    val wf = 0.75f + min(e.totalWeight, 5) * 0.12f
                    val f = ((d * d) / k) * wf
                    val fx = (dx / d) * f
                    val fy = (dy / d) * f
                    dxArr[u] -= fx; dyArr[u] -= fy
                    dxArr[v] += fx; dyArr[v] += fy
                }

                for (i in 0 until n) {
                    val gAng = angleByGroup[nodes[i].groupId] ?: 0.0
                    val anchorDist = if (i == 0) 0f else 180f
                    val tx = center + (cos(gAng) * anchorDist).toFloat()
                    val ty = center + (sin(gAng) * anchorDist).toFloat()
                    dxArr[i] += (tx - px[i]) * 0.08f
                    dyArr[i] += (ty - py[i]) * 0.08f
                }

                for (i in 0 until n) {
                    if (i == 0 && nodes[0].importance >= 0.92f) {
                        px[0] = center + (px[0] - center) * 0.5f
                        py[0] = center + (py[0] - center) * 0.5f
                        continue
                    }
                    val d = hypot(dxArr[i], dyArr[i]).coerceAtLeast(1e-4f)
                    val move = min(d, temp)
                    px[i] = (px[i] + (dxArr[i] / d) * move).coerceIn(margin, canvasSize - margin)
                    py[i] = (py[i] + (dyArr[i] / d) * move).coerceIn(margin, canvasSize - margin)
                }
            }

            // 几何防重叠消解
            repeat(8) {
                for (i in 0 until n) {
                    for (j in i + 1 until n) {
                        val dx = px[i] - px[j]
                        val dy = py[i] - py[j]
                        val d = hypot(dx, dy).coerceAtLeast(0.1f)
                        val minGap = radii[i] + radii[j] + 34f
                        if (d < minGap) {
                            val push = (minGap - d) * 0.52f
                            val ux = dx / d
                            val uy = dy / d
                            px[i] = (px[i] + ux * push).coerceIn(margin, canvasSize - margin)
                            py[i] = (py[i] + uy * push).coerceIn(margin, canvasSize - margin)
                            px[j] = (px[j] - ux * push).coerceIn(margin, canvasSize - margin)
                            py[j] = (py[j] - uy * push).coerceIn(margin, canvasSize - margin)
                        }
                    }
                }
            }
        }

        val placed = nodes.mapIndexed { i, node -> PlacedEntityNode(node, px[i], py[i], radii[i]) }
        return ForceGraphLayout(placed, edges, canvasSize)
    }

    fun buildTopicTracks(chapters: List<DecomposedChapter>, maxTopics: Int = 4): List<TopicTrack> {
        if (chapters.isEmpty()) return emptyList()
        val freq = HashMap<String, Int>()
        for (ch in chapters) {
            for (raw in ch.topics) {
                val t = StructureLayoutEngine.stripMarkup(raw).trim()
                if (t.length in 2..14) freq[t] = (freq[t] ?: 0) + 1
            }
        }
        return freq.entries.sortedByDescending { it.value }.take(maxTopics).map { (topic, _) ->
            val map = LinkedHashMap<Int, Int>()
            chapters.forEachIndexed { pos, ch ->
                val idx = if (ch.chapterIndex >= 0) ch.chapterIndex else pos
                if (ch.topics.any { it.contains(topic) || topic.contains(it) }) {
                    map[idx] = ch.weight.coerceIn(2, 5)
                }
            }
            TopicTrack(topic, map)
        }
    }

    fun computePresence(
        occurrences: List<ChapterEntityLedger>,
        totalChapters: Int,
        bucketCount: Int = 28,
    ): PresenceHistogram {
        val bCount = bucketCount.coerceIn(8, 64)
        val total = max(totalChapters, (occurrences.maxOfOrNull { it.chapterIndex } ?: 0) + 1).coerceAtLeast(1)
        val rawCounts = IntArray(bCount)
        val byChapter = HashMap<Int, Pair<Int, String>>()

        for (occ in occurrences) {
            val chIdx = occ.chapterIndex.coerceIn(0, total - 1)
            val b = ((chIdx.toLong() * bCount) / total).toInt().coerceIn(0, bCount - 1)
            rawCounts[b]++
            val prev = byChapter[chIdx]
            byChapter[chIdx] = ((prev?.first ?: 0) + 1) to occ.chapterTitle
        }

        val maxVal = rawCounts.maxOrNull()?.coerceAtLeast(1) ?: 1
        var peakB = 0
        val normalized = FloatArray(bCount) { b ->
            if (rawCounts[b] > rawCounts[peakB]) peakB = b
            if (rawCounts[b] == 0) 0f else (0.26f + 0.74f * (rawCounts[b].toFloat() / maxVal)).coerceIn(0f, 1f)
        }
        val peakCh = byChapter.entries.maxByOrNull { it.value.first }
        return PresenceHistogram(
            buckets = normalized,
            peakBucket = peakB,
            peakChapterIndex = peakCh?.key ?: 0,
            peakChapterTitle = peakCh?.value?.second.orEmpty(),
        )
    }

    private fun buildAliasLookup(
        ledger: List<ChapterEntityLedger>,
        aliases: Map<String, List<String>>,
    ): Map<String, String> {
        val out = HashMap<String, String>()
        val freq = ledger.groupingBy { StructureLayoutEngine.stripMarkup(it.entityName).trim() }.eachCount()
        for ((rawMain, list) in aliases) {
            val main = StructureLayoutEngine.stripMarkup(rawMain).trim()
            if (main.length < 2) continue
            out[main.lowercase()] = main
            val mainCount = freq[main] ?: 1
            for (rawAka in list) {
                val aka = StructureLayoutEngine.stripMarkup(rawAka).trim()
                if (aka.length < 2) continue
                if ((freq[aka] ?: 0) <= mainCount * 2) {
                    out.putIfAbsent(aka.lowercase(), main)
                }
            }
        }
        return out
    }

    private fun synthesizeCoOccurrenceRelations(
        ledger: List<ChapterEntityLedger>,
        existing: List<EntityRelation>,
    ): List<EntityRelation> {
        if (ledger.isEmpty()) return emptyList()
        val existingKeys = existing.mapTo(HashSet()) { unorderedKey(it.source, it.target) }
        val byChapter = ledger.groupBy { it.chapterIndex }

        data class CoAcc(val a: String, val b: String, var count: Int = 0, var chIdx: Int = 0, var chTitle: String = "")
        val map = HashMap<String, CoAcc>()

        for ((chIdx, rows) in byChapter) {
            val distinct = rows.distinctBy { it.entityName }.take(8)
            for (i in distinct.indices) {
                for (j in i + 1 until distinct.size) {
                    val a = distinct[i].entityName
                    val b = distinct[j].entityName
                    val k = unorderedKey(a, b)
                    if (k in existingKeys) continue
                    val acc = map.getOrPut(k) { CoAcc(a, b, 0, chIdx, distinct[i].chapterTitle) }
                    acc.count++
                    acc.chIdx = chIdx
                    acc.chTitle = distinct[i].chapterTitle
                }
            }
        }

        return map.values
            .filter { it.count >= 2 || (byChapter.size <= 5 && it.count >= 1) }
            .sortedByDescending { it.count }
            .take(44)
            .map { acc ->
                EntityRelation(
                    source = acc.a,
                    target = acc.b,
                    label = "同章关联 (${acc.count}章)",
                    kind = RelationKind.ASSOCIATION,
                    weight = acc.count.coerceIn(1, 5),
                    chapterIndex = acc.chIdx,
                    chapterTitle = acc.chTitle,
                )
            }
    }

    private fun computeCentrality(
        nodes: Set<String>,
        relations: List<EntityRelation>,
        byEntity: Map<String, List<ChapterEntityLedger>>,
    ): Map<String, Float> {
        val list = nodes.toList()
        val n = list.size
        if (n == 0) return emptyMap()
        val idxOf = list.withIndex().associate { it.value to it.index }

        val prior = DoubleArray(n) { i ->
            (byEntity[list[i]]?.map { it.chapterIndex }?.distinct()?.size ?: 1).toDouble().coerceAtLeast(1.0)
        }
        val pSum = prior.sum().coerceAtLeast(1e-6)
        for (i in 0 until n) prior[i] /= pSum

        val weights = Array(n) { DoubleArray(n) }
        val rowSum = DoubleArray(n)
        for (r in relations) {
            val u = idxOf[r.source] ?: continue
            val v = idxOf[r.target] ?: continue
            val w = r.weight.toDouble().coerceAtLeast(1.0)
            weights[u][v] += w
            weights[v][u] += w
            rowSum[u] += w
            rowSum[v] += w
        }

        var rank = prior.copyOf()
        val d = 0.82
        repeat(20) {
            val next = DoubleArray(n) { i -> (1.0 - d) * prior[i] }
            var dangling = 0.0
            for (u in 0 until n) {
                if (rowSum[u] <= 1e-9) {
                    dangling += d * rank[u]
                } else {
                    val f = d * rank[u] / rowSum[u]
                    for (v in 0 until n) {
                        if (weights[u][v] > 0.0) next[v] += f * weights[u][v]
                    }
                }
            }
            if (dangling > 0.0) {
                for (i in 0 until n) next[i] += dangling * prior[i]
            }
            rank = next
        }

        val maxR = rank.maxOrNull()?.coerceAtLeast(1e-9) ?: 1.0
        val minR = rank.minOrNull() ?: 0.0
        val span = (maxR - minR).coerceAtLeast(1e-9)
        return list.withIndex().associate { (i, name) ->
            val v = if (maxR == minR) 0.6f else (0.24 + 0.76 * sqrt((rank[i] - minR) / span)).toFloat()
            name to v.coerceIn(0.22f, 1.0f)
        }
    }

    private fun clusterGroups(
        nodes: Set<String>,
        relations: List<EntityRelation>,
        importance: Map<String, Float>,
    ): Map<String, Int> {
        val ordered = nodes.sortedByDescending { importance[it] ?: 0f }
        val labels = HashMap<String, Int>()
        ordered.forEachIndexed { idx, name -> labels[name] = idx }

        val adj = HashMap<String, MutableList<Pair<String, Int>>>()
        // 历史关系仍供时间轴展示，当前阵营不应继续沿用已经破裂的同盟。
        val latest = relations.groupBy { unorderedKey(it.source, it.target) }
            .mapValues { (_, history) -> history.maxBy { it.chapterIndex }.kind }
        for (r in relations) {
            if (latest[unorderedKey(r.source, r.target)] == RelationKind.OPPOSITION) continue
            val affinity = when (r.kind) {
                RelationKind.COOPERATION, RelationKind.BELONGING -> r.weight * 3
                RelationKind.CAUSATION -> r.weight * 2
                RelationKind.ASSOCIATION -> r.weight
                RelationKind.OPPOSITION -> 0
            }
            if (affinity > 0) {
                adj.getOrPut(r.source) { mutableListOf() }.add(r.target to affinity)
                adj.getOrPut(r.target) { mutableListOf() }.add(r.source to affinity)
            }
        }

        for (pass in 0 until 10) {
            var changed = false
            for (node in ordered.asReversed()) {
                val nbrs = adj[node] ?: continue
                if (nbrs.isEmpty()) continue
                val scores = HashMap<Int, Int>()
                for ((peer, w) in nbrs) {
                    val l = labels[peer] ?: continue
                    scores[l] = (scores[l] ?: 0) + w
                }
                val best = scores.entries
                    .sortedWith(compareByDescending<Map.Entry<Int, Int>> { it.value }.thenBy { it.key })
                    .firstOrNull()?.key
                if (best != null && best != labels[node]) {
                    labels[node] = best
                    changed = true
                }
            }
            if (!changed) break
        }

        val remap = labels.values.groupingBy { it }.eachCount()
            .entries.sortedByDescending { it.value }
            .mapIndexed { newIdx, entry -> entry.key to newIdx }
            .toMap()
        return labels.mapValues { (_, old) -> remap[old] ?: 0 }
    }

    private fun unorderedKey(a: String, b: String): String =
        if (a <= b) "$a||$b" else "$b||$a"
}
