package com.ebookreader.domain.decompose

import com.ebookreader.domain.model.ChapterEntityLedger
import com.ebookreader.domain.model.DecomposedChapter
import com.ebookreader.domain.model.OutlineNode
import com.ebookreader.domain.model.SalvagedQuote

/**
 * 卷级树状 Reduce（RAPTOR 思想）与 DeepSeek Prefix Caching 前缀对齐规划器（纯 Kotlin）。
 *
 * 核心职责：
 * 1. 修复历史坑点：Reduce 输入完整保留 Map 产出的 `events` 与 `characters`（不再只拼 `summary`）；
 * 2. 章节数 > [VOLUME_TREE_THRESHOLD]（32 章）时自动划分为卷/篇组，生成卷级归纳材料，防爆窗并天然产出三级大纲树；
 * 3. 构建完全恒定的共享缓存前缀 `[System + 模态指引 + 书目与定向焦点 + L0/L2 实体表 + 章节/卷级摘要 + 原句池]`；
 * 4. 将原本 7 次独立 Reduce 请求合并为 **2–3 次（1 预热 + 并发）**，吃满 DeepSeek 1 折前缀缓存。
 */
object VolumeTreeReducer {

    const val VOLUME_TREE_THRESHOLD = 32
    const val TARGET_CHAPTERS_PER_VOLUME = 14

    private val VOLUME_HEADER_REGEX = Regex("""^(?:第[一二三四五六七八九十百0-9]+[卷部篇册]|卷[一二三四五六七八九十百0-9]+|Part\s*\d+|Book\s*[0-9IVX]+)""", RegexOption.IGNORE_CASE)

    data class VolumeBucket(
        val volumeIndex: Int,
        val suggestedTitle: String,
        val chapters: List<DecomposedChapter>,
    )

    data class VolumeDigest(
        val volumeIndex: Int,
        val title: String,
        val summary: String,
        val keyEvents: String,
        val keyEntities: String,
        val chapters: List<DecomposedChapter>,
    )

    data class MergedReduceBatch(
        val batchName: String,
        val moduleKeys: List<String>,
        val userPrompt: String,
    )

    /** 判断是否需要启用卷级树状 Reduce 中间层。 */
    fun shouldUseVolumeTree(chapterCount: Int): Boolean = chapterCount > VOLUME_TREE_THRESHOLD

    /**
     * 将长书章节划分为若干卷/篇组（优先识别章节标题中的卷号切换，否则按每卷 ~14 章均分为 3–12 卷）。
     */
    fun partitionIntoVolumes(
        chapters: List<DecomposedChapter>,
        targetPerVolume: Int = TARGET_CHAPTERS_PER_VOLUME,
    ): List<VolumeBucket> {
        if (chapters.isEmpty()) return emptyList()
        if (chapters.size <= targetPerVolume) {
            return listOf(VolumeBucket(0, "第一部分", chapters))
        }

        // 优先尝试按章节标题中的显式卷前缀（如「第一卷 第1章」）分组
        val volumePrefixBuckets = mutableListOf<Pair<String, MutableList<DecomposedChapter>>>()
        var explicitMatches = 0
        for (ch in chapters) {
            val match = VOLUME_HEADER_REGEX.find(ch.title.trim())?.value
            if (match != null) explicitMatches++
            val label = match ?: volumePrefixBuckets.lastOrNull()?.first
            if (label != null && (volumePrefixBuckets.isEmpty() || volumePrefixBuckets.last().first != label)) {
                volumePrefixBuckets.add(label to mutableListOf(ch))
            } else if (volumePrefixBuckets.isNotEmpty()) {
                volumePrefixBuckets.last().second.add(ch)
            } else {
                volumePrefixBuckets.add("序卷" to mutableListOf(ch))
            }
        }
        // 仅当显式卷数合理（2..16 卷且每卷平均 >= 4 章）时采用自然卷划分
        if (explicitMatches >= 2 && volumePrefixBuckets.size in 2..16 && chapters.size / volumePrefixBuckets.size >= 4) {
            return volumePrefixBuckets.mapIndexed { idx, (label, list) ->
                VolumeBucket(idx, label, list)
            }
        }

        // 否则按均衡章数切分（每卷约 targetPerVolume 章，总卷数控制在 3..12 之间）
        val desiredVolumes = ((chapters.size + targetPerVolume - 1) / targetPerVolume).coerceIn(3, 12)
        val perVol = (chapters.size + desiredVolumes - 1) / desiredVolumes
        val buckets = mutableListOf<VolumeBucket>()
        var idx = 0
        var vIdx = 0
        while (idx < chapters.size) {
            val end = (idx + perVol).coerceAtMost(chapters.size)
            val slice = chapters.subList(idx, end)
            val rangeHint = if (slice.size > 1) "${slice.first().title} ～ ${slice.last().title}" else slice.first().title
            buckets.add(VolumeBucket(vIdx, "第 ${vIdx + 1} 卷（$rangeHint）", slice))
            idx = end
            vIdx++
        }
        return buckets
    }

    /**
     * 格式化单批/全书章节摘要供 Reduce 消费——完整保留 `summary`、`events`、`characters`！
     */
    fun formatChaptersForReduce(
        chapters: List<DecomposedChapter>,
        maxTotalChars: Int = 45_000,
    ): String = buildString {
        var used = 0
        for ((idx, ch) in chapters.withIndex()) {
            val line = buildString {
                val displayIdx = if (ch.chapterIndex >= 0) ch.chapterIndex + 1 else idx + 1
                append("[#$displayIdx 【${ch.title}】] ")
                append(ch.summary.trim())
                if (ch.events.isNotBlank()) {
                    append(" | 关键事件：").append(ch.events.trim())
                }
                if (ch.characters.isNotBlank()) {
                    append(" | 实体/概念：").append(ch.characters.trim())
                }
            }
            if (used + line.length + 1 > maxTotalChars && used > 0) {
                append("\n…（后续章节已由卷级汇总承载）")
                break
            }
            if (isNotEmpty()) append('\n')
            append(line)
            used += line.length + 1
        }
    }

    /** 格式化卷级归纳摘要供顶层 Reduce 消费。 */
    fun formatVolumesForTopReduce(volumes: List<VolumeDigest>): String = buildString {
        for (v in volumes) {
            append("【${v.title}】（含 ${v.chapters.size} 章：${v.chapters.firstOrNull()?.title.orEmpty()} ～ ${v.chapters.lastOrNull()?.title.orEmpty()}）\n")
            append("卷综述：").append(v.summary.trim()).append('\n')
            if (v.keyEvents.isNotBlank()) append("核心事件/论点：").append(v.keyEvents.trim()).append('\n')
            if (v.keyEntities.isNotBlank()) append("核心实体/概念：").append(v.keyEntities.trim()).append('\n')
            append('\n')
        }
    }.trim()

    /** 基于卷级归纳直接构建确定性的「全书 → 卷 → 章」三级 JSON 大纲树（无需额外浪费大纲 Token）。 */
    fun buildThreeLevelOutline(
        bookTitle: String,
        bookSummary: String,
        volumes: List<VolumeDigest>,
    ): OutlineNode {
        val rootTitle = if (bookTitle.isNotBlank()) "《$bookTitle》全书结构" else "全书大纲"
        return OutlineNode(
            title = rootTitle,
            summary = bookSummary.take(180),
            children = volumes.map { v ->
                OutlineNode(
                    title = v.title,
                    summary = v.summary.take(160),
                    children = v.chapters.map { ch ->
                        OutlineNode(
                            title = ch.title,
                            summary = ch.summary.take(120),
                        )
                    },
                )
            },
        )
    }

    /** 格式化已校验的真实原句池，注入 Reduce 共享前缀以彻底根治金句/公式/史料编造。 */
    fun formatQuotePool(quotes: List<SalvagedQuote>, maxQuotes: Int = 36): String {
        val verified = quotes.filter { it.verified && it.text.isNotBlank() }
        val pool = (if (verified.isNotEmpty()) verified else quotes.filter { it.text.isNotBlank() })
            .distinctBy { it.text }
            .take(maxQuotes)
        if (pool.isEmpty()) return ""
        return buildString {
            appendLine("以下是 Map 阶段从原书正文直接打捞的真实原句/公式/史料池（生成「金句/公式/史料」模块时必须优先从此池精选，严禁凭空编造）：")
            for (q in pool) {
                appendLine("- 【${q.chapterTitle}】「${q.text}」")
            }
        }.trim()
    }

    /** 汇总 L2 实体账本的高频实体摘要，作为共享前缀供 Reduce 保持跨批次称呼统一。 */
    fun formatEntityLedgerSummary(
        ledger: List<ChapterEntityLedger>,
        topN: Int = 25,
    ): String {
        if (ledger.isEmpty()) return ""
        val grouped = ledger.groupBy { it.entityName }
            .entries
            .sortedByDescending { it.value.size }
            .take(topN)
        return buildString {
            appendLine("全书高频实体/概念出场频次统计（按 L2 账本）：")
            for ((name, rows) in grouped) {
                val type = rows.firstOrNull()?.entityType ?: "entity"
                val firstCh = rows.minByOrNull { it.chapterIndex }?.chapterTitle.orEmpty()
                val lastCh = rows.maxByOrNull { it.chapterIndex }?.chapterTitle.orEmpty()
                appendLine("- $name（$type，出场 ${rows.size} 章：$firstCh ～ $lastCh）")
            }
        }.trim()
    }

    /**
     * 组装完全恒定的 Reduce 公共前缀（放进 `systemPrompt`，吃满 DeepSeek Prefix Caching 1 折缓存）。
     */
    fun buildCachedReduceSystemPrefix(
        baseSystemPrompt: String,
        strategy: BookModalityRouter.ModalityStrategy,
        bookTitle: String,
        author: String,
        focusPrompt: String,
        digestMaterial: String,
        entityLedgerSummary: String,
        quotePoolText: String,
    ): String = buildString {
        appendLine(baseSystemPrompt.trim())
        appendLine()
        appendLine(strategy.modalityGuidance)
        appendLine("书名：《$bookTitle》${if (author.isNotBlank()) " · 作者：$author" else ""}")
        if (focusPrompt.isNotBlank()) {
            appendLine("读者本次定向关注视角：$focusPrompt（请在各分析模块中优先回应并紧扣该视角）。")
        }
        if (entityLedgerSummary.isNotBlank()) {
            appendLine()
            appendLine(entityLedgerSummary)
        }
        if (quotePoolText.isNotBlank()) {
            appendLine()
            appendLine(quotePoolText)
        }
        appendLine()
        appendLine("以下是本书的完整结构化摘要材料：")
        append(digestMaterial)
    }

    /**
     * 构建合并后的 Reduce 请求批次（将原 7 次调用压至 2–3 次：第 1 批预热前缀缓存，后续并发命中缓存）。
     *
     * - `standard` 档：2 次请求（1 预热：全书总结 + 框架 + 大纲；1 并发：人物/概念 + 时间线/依赖 + 精选原句）
     * - `deep` 档：3 次请求（1 预热：全书总结 + 世界观/知识框架 + 大纲；2 并发：[人物关系/概念索引 + 人物小传/机制速查] & [时间线/前置依赖 + 原句池精选 + 拓展阅读]）
     */
    fun buildMergedReduceBatches(
        strategy: BookModalityRouter.ModalityStrategy,
        bookType: String,
        tier: String,
        bookSummaryGoal: String,
        bookSummaryLen: Int,
        needOutlineJson: Boolean,
        focusPrompt: String,
    ): List<MergedReduceBatch> {
        val t = strategy.moduleTitles
        val focusNote = if (focusPrompt.isNotBlank()) "\n特别注意：读者本次重点关注「$focusPrompt」，请围绕该视角展开深入分析并标注章节出处。" else ""

        // Batch 1（预热缓存，单独先发）：核心总览 + 世界观/知识框架 (+ 可选 JSON 大纲)
        val batch1Keys = buildList {
            add("bookSummary")
            add("worldSetting")
            if (needOutlineJson) add("outlineJson")
        }
        val batch1Prompt = buildString {
            appendLine("请基于系统消息中提供的全书摘要材料，严格按下列分隔符一次性输出多个模块（不要额外解释）：")
            appendLine()
            appendLine("===MODULE:bookSummary===")
            appendLine("$bookSummaryGoal 控制在 $bookSummaryLen 字以内，结论先行、结构清晰。$focusNote")
            appendLine()
            appendLine("===MODULE:worldSetting===")
            appendLine("生成「${t["worldSetting"] ?: "世界观与框架"}」：系统梳理本书的底层背景设定/理论范式/学科框架/时代制度（300–600 字，忠实原文）。")
            if (needOutlineJson) {
                appendLine()
                appendLine("===MODULE:outlineJson===")
                appendLine("输出本书 3–8 个宏观部分（卷/阶段/主题）的结构大纲严格 JSON（无代码块标记）：")
                appendLine("""{"title":"全书大纲","summary":"一句话全书主旨","children":[{"title":"第一部分：…","summary":"本部分主线","children":[{"title":"真实章节名","summary":"一句话要点"}]}]}""")
            }
        }

        if (tier == "standard") {
            // Standard 档：仅需 2 次请求（1 预热 + 1 缓存命中）
            val batch2Prompt = buildString {
                appendLine("请继续基于系统消息中的同一份材料，严格按下列分隔符输出（忠实原文，不编造）：")
                appendLine()
                appendLine("===MODULE:characters===")
                appendLine("生成「${t["characters"] ?: "核心人物/概念"}」：梳理核心人物/概念及其关系与关键作用。")
                appendLine()
                appendLine("===MODULE:timeline===")
                appendLine("生成「${t["timeline"] ?: "时间线/脉络"}」：按真实时序或逻辑依赖顺序梳理关键节点并标注章节。")
                appendLine()
                appendLine("===MODULE:quotes===")
                appendLine("生成「${t["quotes"] ?: "精选原句"}」：从系统消息提供的「真实原句/公式/史料池」中精选 3–5 条最具代表性的条目并附简短点评与出处；严禁凭空编造未出现的原句或公式。")
            }
            return listOf(
                MergedReduceBatch("核心总览与框架", batch1Keys, batch1Prompt),
                MergedReduceBatch("人物脉络与原句精选", listOf("characters", "timeline", "quotes"), batch2Prompt),
            )
        }

        // Deep 档：3 次请求（1 预热 + 2 并发缓存命中）
        val batch2Prompt = buildString {
            appendLine("请继续基于系统消息中的同一份材料，严格按下列分隔符输出（忠实原文，每条尽量标注章节出处）：")
            appendLine()
            appendLine("===MODULE:characters===")
            if (strategy.stemZeroHallucinationMode) {
                appendLine("生成「${t["characters"]}」：列出核心概念、定理、公式与机制的结构化索引表（名称、核心定义/表达式、适用边界、出处章节）；原文未载的数值或边界直接注明缺失。")
            } else {
                appendLine("生成「${t["characters"]}」：梳理主要人物/思想家/历史人物之间的核心关系、阵营立场、利益或思想交锋。")
            }
            appendLine()
            appendLine("===MODULE:characterBios===")
            if (strategy.stemZeroHallucinationMode) {
                appendLine("生成「${t["characterBios"]}」：逐条拆解关键机制/推导方法/核心实验或临床操作要点（每条以「- **名称**：说明」格式输出，便于速查与导入笔记）。")
            } else {
                appendLine("生成「${t["characterBios"]}」：为 6–12 位核心人物/学者撰写简明档案，每条采用「- **名称（身份/别称）**：性格/主张、动机与跨章关键经历」格式，便于一键导入世界书。")
            }
        }

        val batch3Prompt = buildString {
            appendLine("请继续基于系统消息中的同一份材料，严格按下列分隔符输出（忠实原文，严禁编造）：")
            appendLine()
            appendLine("===MODULE:timeline===")
            if (strategy.stemZeroHallucinationMode) {
                appendLine("生成「${t["timeline"]}」：梳理概念/定理之间的「前置知识 → 核心推导 → 进阶应用」依赖图与推荐学习顺序，标注章节号。")
            } else {
                appendLine("生成「${t["timeline"]}」：还原真实时间顺序或论证递进结构（剥离倒叙/插叙），列出关键转折事件、因果链与伏笔呼应，标注章节。")
            }
            appendLine()
            appendLine("===MODULE:quotes===")
            appendLine("生成「${t["quotes"]}」：优先从系统消息的「真实原句/公式/史料池」中挑选 4–6 条最有价值的原文条目，保留原文原句与出处章节，并附一句精炼解说；如原句池不足则据实标注，严禁编造。")
            appendLine()
            appendLine("===MODULE:extendedReading===")
            appendLine("生成「${t["extendedReading"] ?: "拓展阅读"}」：推荐 3–5 本真实存在、与本书主题高度相关的书籍或权威资料（注明作者与一句话理由，严禁编造书名；若类型=$bookType 为同人/小众题材请推荐相关经典原作或背景读物）。")
        }

        return listOf(
            MergedReduceBatch("核心总览与大纲", batch1Keys, batch1Prompt),
            MergedReduceBatch("人物关系与小传", listOf("characters", "characterBios"), batch2Prompt),
            MergedReduceBatch("脉络原句与拓展", listOf("timeline", "quotes", "extendedReading"), batch3Prompt),
        )
    }
}
