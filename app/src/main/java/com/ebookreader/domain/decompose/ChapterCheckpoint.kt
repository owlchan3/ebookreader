package com.ebookreader.domain.decompose

import com.ebookreader.domain.decompose.DecomposeJsonCodec.BatchChapterExtraction
import com.ebookreader.domain.model.AnalysisExtraPayload
import com.ebookreader.domain.model.ChapterEntityLedger
import com.ebookreader.domain.model.DecomposedChapter
import com.ebookreader.domain.model.EntityNetwork
import com.ebookreader.domain.model.EntityNode
import com.ebookreader.domain.model.OutlineNode
import com.ebookreader.domain.model.SalvagedQuote

/** 由流水线在保存锁内调用。分片按原文顺序合并，未收齐的章不写入断点。 */
internal class ChapterCheckpoint(
    private val key: String,
    previous: AnalysisExtraPayload?,
    existing: List<DecomposedChapter>,
    previousQuotes: List<SalvagedQuote>,
) {
    private val pending = mutableMapOf<Int, MutableMap<Int, DecomposedChapter>>()
    private val complete = existing.associateByTo(sortedMapOf()) { it.chapterIndex }
    private val entities = mutableListOf<ChapterEntityLedger>()
    private val quotes = previousQuotes.toMutableList()
    private val relations = previous?.network?.relations.orEmpty().toMutableList()
    private val aliases = previous?.network?.nodes.orEmpty().associateTo(mutableMapOf()) {
        it.name to it.aliases.toMutableSet()
    }

    fun add(batch: ChapterSourceLoader.ChapterBatch, parsed: BatchChapterExtraction) {
        require(batch.slices.size == parsed.chapters.size)
        batch.slices.zip(parsed.chapters).forEach { (slice, chapter) ->
            val parts = pending.getOrPut(slice.chapterIndex) { sortedMapOf() }
            parts[slice.partIndex] = chapter
            if (parts.size == slice.partCount) {
                complete[slice.chapterIndex] = ChapterSourceLoader.mergeChapterSlices(parts.values.toList()).single()
                pending.remove(slice.chapterIndex)
            }
        }
        entities.addAll(parsed.entities)
        quotes.addAll(parsed.quotes)
        relations.addAll(parsed.relations)
        parsed.aliases.forEach { (name, names) -> aliases.getOrPut(name) { mutableSetOf() }.addAll(names) }
    }

    val completedCount get() = complete.size
    fun chapters() = complete.values.toList()
    fun quotes() = quotes.filter { it.chapterIndex in complete }
    fun newEntities() = entities.filter { it.chapterIndex in complete }
    fun committed() { entities.removeAll { it.chapterIndex in complete } }

    fun network() = EntityNetwork(
        nodes = aliases.map { (name, names) -> EntityNode(name, name, names.toList()) },
        relations = relations.filter { it.chapterIndex in complete },
    )

    fun encode() = DecomposeJsonCodec.encodeStructureBundle(
        OutlineNode("分析进度"), emptyList(), AnalysisExtraPayload(network = network(), checkpointKey = key),
    )
}
