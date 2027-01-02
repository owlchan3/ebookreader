package com.ebookreader.ui.decompose

import com.ebookreader.domain.decompose.BookGenreProfile
import com.ebookreader.domain.decompose.ChapterSourceLoader
import com.ebookreader.domain.decompose.DecomposeJsonCodec
import com.ebookreader.domain.decompose.EntityGraphEngine
import com.ebookreader.domain.model.AnalysisDepth
import com.ebookreader.domain.model.BookModality
import com.ebookreader.domain.model.ChapterEntityLedger
import com.ebookreader.domain.model.DecomposedChapter
import com.ebookreader.domain.model.EntityNetwork
import com.ebookreader.domain.model.SalvagedQuote
import com.ebookreader.domain.model.SourcePassage
import com.ebookreader.domain.prompt.DefaultPromptPresets
import com.ebookreader.domain.prompt.PromptKeys
import com.ebookreader.domain.prompt.PromptTemplateEngine

/**
 * 书籍内容分析提示词构造器。
 *
 * 写作原则：准确、平实、具体、有据可查；禁用夸张头衔、空洞套话与「不是…而是…」伪对比句式。
 */
object DecomposePrompts {

    const val WRITING_RULES = """
写作与事实要求：
1. 具体直陈：写叙事作品须指明具体人物、行动、动机、筹码与结果；写论著或教材须写清准确定义、前提条件、推理步骤与反例，不用空泛比喻替代具体机制。
2. 平实文风：禁用「总而言之」「综上所述」「值得注意的是」「毫无疑问」「引人深思」「在某种程度上」等套话；禁用「底层逻辑」「闭环」「赋能」「矩阵」「抓手」「破局」「高能」「张力拉满」「史诗」等口号词；避免无实质转折的「不是…而是…」句式。
3. 标注出处：关键事实、转折、论据或定理后附章节标记，格式统一为 `[§章节名]`（例如 `[§第四章]`），以便读者点击核对原文。原文未提及的内容直接写「原文未交待」，不臆测补全。
4. 按体裁取舍。诗词可分析意象、用字与节奏，短篇可分析叙事视角和细节，工具书可说明条目释义与用法。只讨论有原文依据的内容，不强求伏笔、争议、反例或明确结局。
"""

    data class DepthParams(
        val batchMaxChars: Int,
        val batchMaxChapters: Int,
        val chapterSummaryLen: Int,
        val mainSummaryLen: Int,
    )

    data class SynthesisTask(
        val label: String,
        val sectionSpecs: List<BookGenreProfile.SectionSpec>,
        val kind: TaskKind,
        val userPrompt: String,
    )

    enum class TaskKind {
        SECTIONS,
        STRUCTURE_VIEWS,
        EXTRA_NOTES,
    }

    data class DeepModule(
        val key: String,
        val title: String,
        val instruction: String = "",
    )

    fun paramsFor(tier: String): DepthParams = when (AnalysisDepth.fromKey(tier)) {
        AnalysisDepth.OVERVIEW -> DepthParams(
            batchMaxChars = 20_000,
            batchMaxChapters = 8,
            chapterSummaryLen = 100,
            mainSummaryLen = 1500,
        )
        AnalysisDepth.STANDARD -> DepthParams(
            batchMaxChars = 16_000,
            batchMaxChapters = 5,
            chapterSummaryLen = 220,
            mainSummaryLen = 2400,
        )
        AnalysisDepth.DETAILED -> DepthParams(
            batchMaxChars = 14_500,
            batchMaxChapters = 4,
            chapterSummaryLen = 360,
            mainSummaryLen = 3400,
        )
    }

    fun tierLabel(tier: String): String = AnalysisDepth.fromKey(tier).label

    fun deepModules(bookType: String, modalityKey: String? = null): List<DeepModule> {
        val mod = modalityKey?.takeIf { it.isNotBlank() }
            ?.let { BookModality.fromKey(it) }
            ?.takeIf { it != BookModality.ALL }
            ?: BookGenreProfile.modalityFromType(bookType)
        return BookGenreProfile.configFor(mod, bookType).sectionSpecs
            .filter { it.key != "bookSummary" }
            .map { DeepModule(it.key, it.title, it.guidance) }
    }

    // ── 兼容内置预设模板渲染 ────────────────────────────────────────────────

    fun mapPrompt(bookType: String, tier: String, templateOverride: String? = null): String {
        val p = paramsFor(tier)
        val key = when (AnalysisDepth.fromKey(tier)) {
            AnalysisDepth.OVERVIEW -> PromptKeys.DECOMPOSE_MAP_COMPACT
            AnalysisDepth.DETAILED -> PromptKeys.DECOMPOSE_MAP_DEEP
            AnalysisDepth.STANDARD -> PromptKeys.DECOMPOSE_MAP_STANDARD
        }
        val tpl = templateOverride?.takeIf { it.isNotBlank() }
            ?: DefaultPromptPresets.findById(key)?.userPrompt.orEmpty()
        val focus = BookGenreProfile.configFor(BookGenreProfile.modalityFromType(bookType), bookType).chapterExtractFocus
        return PromptTemplateEngine.render(
            tpl,
            mapOf("focus" to focus, "summary_len" to p.chapterSummaryLen.toString()),
        )
    }

    fun bookSummaryPrompt(bookType: String, tier: String, templateOverride: String? = null): String {
        val p = paramsFor(tier)
        val tpl = templateOverride?.takeIf { it.isNotBlank() }
            ?: DefaultPromptPresets.findById(PromptKeys.DECOMPOSE_REDUCE_SUMMARY)?.userPrompt.orEmpty()
        val mod = BookGenreProfile.modalityFromType(bookType)
        val spec = BookGenreProfile.configFor(mod, bookType).sectionSpecs.first()
        val goal = "${spec.title}（${BookGenreProfile.bookTypeLabel(bookType)}）：${spec.guidance}"
        return PromptTemplateEngine.render(
            tpl,
            mapOf("book_type_goal" to goal, "book_summary_len" to p.mainSummaryLen.toString()),
        )
    }

    fun outlinePrompt(bookType: String, templateOverride: String? = null): String {
        val tpl = templateOverride?.takeIf { it.isNotBlank() }
            ?: DefaultPromptPresets.findById(PromptKeys.DECOMPOSE_OUTLINE_JSON)?.userPrompt.orEmpty()
        return PromptTemplateEngine.render(tpl, mapOf("book_type" to bookType))
    }

    // ── 1. 逐批章节提取提示词 ───────────────────────────────────────────────

    fun buildChapterBatchSystemPrompt(
        baseSystem: String,
        genre: BookGenreProfile.GenreConfig,
        bookTitle: String,
        author: String,
        tier: String,
        knownEntities: List<String>,
        focusQuery: String,
    ): String = buildString {
        val summaryLen = paramsFor(tier).chapterSummaryLen
        appendLine(baseSystem.trim())
        appendLine(WRITING_RULES.trim())
        appendLine()
        appendLine("书名：《$bookTitle》${if (author.isNotBlank()) "（$author）" else ""} · 类型：${genre.bookTypeLabel}")
        appendLine("本阶段任务：逐章整理正文内容，提取重点：${genre.chapterExtractFocus}。")
        if (focusQuery.isNotBlank()) {
            appendLine("读者关注重点：$focusQuery（涉及相关线索与细节请完整保留）。")
        }
        if (knownEntities.isNotEmpty()) {
            appendLine("已知常见名称参考（同一对象请统一主名）：${knownEntities.take(40).joinToString("、")}")
        }
        appendLine()
        appendLine("只输出合法 JSON 对象，不要附加说明（字符串内部如需引号请用中文「」）：")
        appendLine(
            """{"chapters":[{"chapterIndex":0,"partIndex":1,"title":"原章节名","summary":"约${summaryLen}字的具体摘要，写清因果、动机、论据或定义条件","weight":3,"topics":["线索或主题词(2-6字)"],"events":["关键事件或核心论断1","要点2"],"entities":[{"name":"标准名称","aliases":["本章出现的别称/字号/简称"],"type":"character|faction|concept|formula|event|location","role":"本章中的具体行为、变化或定义（40字内）"}],"relations":[{"src":"主体名","dst":"对象名","rel":"具体关系(如:同盟/对立/师承/前置条件/反驳)","kind":"ally|conflict|causal|kinship|neutral","weight":2,"note":"依据简述(30字内)"}],"quote":"${genre.quoteHint}（须为上方正文逐字原句，无合适句填空串）"}]}"""
        )
        appendLine("要求：输入有几个 `<<<CHAPTER ...>>>` 片段就按原 `chapterIndex` 与 `partIndex` 输出几项；`weight` 取 1–5 整数表示信息或冲突密度。")
    }

    fun buildChapterBatchUserPrompt(batch: ChapterSourceLoader.ChapterBatch): String = buildString {
        appendLine("请按 JSON 格式整理以下 ${batch.slices.size} 个章节片段：")
        appendLine()
        for (s in batch.slices) {
            appendLine("<<<CHAPTER index=${s.chapterIndex} title=\"${s.title}\" part=${s.partIndex}/${s.partCount}>>>")
            appendLine(s.content)
            appendLine("<<<END_CHAPTER>>>")
            appendLine()
        }
    }

    // ── 2. 长书分阶段压缩与关键原文回查问题 ─────────────────────────────────

    fun buildStageCondensePrompt(
        stageTitle: String,
        chaptersText: String,
        genre: BookGenreProfile.GenreConfig,
        focusQuery: String,
    ): String = buildString {
        appendLine("请将以下连续章节（$stageTitle）合并整理为一段具体的阶段摘要，供后续统稿使用。")
        appendLine("关注重点：${genre.chapterExtractFocus}。")
        if (focusQuery.isNotBlank()) appendLine("特别保留与「$focusQuery」相关的细节。")
        appendLine("只输出合法 JSON（内部引用用「」）：")
        appendLine("""{"title":"为本阶段拟一个平实准确的标题","summary":"350-600字阶段脉络，交代起止变化、核心因果与伏笔线索","events":"本阶段4-7个关键节点（注明章节名）","entities":"主要人物或核心概念在此阶段的变化"}""")
        appendLine()
        append(chaptersText)
    }

    fun buildVerificationQueriesPrompt(
        bookTitle: String,
        genre: BookGenreProfile.GenreConfig,
        focusQuery: String,
        networkSummary: String,
        digestPreview: String,
    ): String = buildString {
        appendLine("为了在撰写《$bookTitle》分析报告前核实原书细节（避免仅凭二手摘要遗漏关键原话、隐含前提、具体数值或伏笔细节），请根据下方章节脉络与关系记录，提出 **6 个最需要回查原书正文的核实问题**，并为每题提供 2–4 个原文检索词。")
        if (focusQuery.isNotBlank()) {
            appendLine("其中 2 个问题请围绕读者关注的「$focusQuery」。")
        }
        appendLine("类型关注点：${genre.chapterExtractFocus}")
        if (networkSummary.isNotBlank()) {
            appendLine("\n【关系与关键节点】\n${DecomposeJsonCodec.smartClip(networkSummary, 2000)}")
        }
        appendLine("\n【章节脉络摘录】\n${DecomposeJsonCodec.smartClip(digestPreview, 5200)}")
        appendLine("\n只输出合法 JSON：")
        appendLine("""{"queries":[{"question":"需要核查原文的具体问题1","keywords":["检索词A","检索词B"]}]}""")
    }

    // ── 3. 共享缓存前缀与并行撰稿任务 ───────────────────────────────────────

    fun buildSharedSynthesisSystemPrompt(
        baseSystem: String,
        genre: BookGenreProfile.GenreConfig,
        bookTitle: String,
        author: String,
        focusQuery: String,
        cutoffLabel: String,
        chaptersDigest: String,
        network: EntityNetwork,
        ledger: List<ChapterEntityLedger>,
        sourcePassages: List<SourcePassage>,
        quotes: List<SalvagedQuote>,
    ): String = buildString {
        appendLine(baseSystem.trim())
        appendLine(WRITING_RULES.trim())
        appendLine()
        appendLine("书名：《$bookTitle》${if (author.isNotBlank()) " · 作者：$author" else ""} · 类型：${genre.bookTypeLabel}")
        if (cutoffLabel.isNotBlank()) {
            appendLine("【阅读范围限制】当前仅分析至读者已读位置（$cutoffLabel），请严格基于已读材料撰写，不要推测或透露后续未读内容。")
        }
        if (focusQuery.isNotBlank()) {
            appendLine("读者关注重点：$focusQuery（请在相关部分结合原文证据具体回应）。")
        }

        val netText = formatNetworkSummary(network)
        if (netText.isNotEmpty()) {
            appendLine("\n【主要实体与关系记录】")
            appendLine(netText)
        }

        val ledgerText = formatLedgerTrajectory(ledger)
        if (ledgerText.isNotEmpty()) {
            appendLine("\n【跨章出场索引】")
            appendLine(ledgerText)
        }

        if (sourcePassages.isNotEmpty()) {
            appendLine("\n【回查原书段落】（引用细节时请优先依据这些一手段落，并标 `[§章节名]`）：")
            var used = 0
            for (sp in sourcePassages) {
                val block = buildString {
                    if (sp.query.isNotBlank()) append("· 核查点：${sp.query}\n")
                    append("  [§${sp.chapterTitle}] 「${DecomposeJsonCodec.smartClip(sp.text, 640)}」")
                }
                if (used + block.length > 13_000 && used > 0) break
                appendLine(block)
                used += block.length
            }
        }

        val verifiedQuotes = quotes.filter { it.verified && it.text.isNotBlank() }.distinctBy { it.text }.take(40)
        if (verifiedQuotes.isNotEmpty()) {
            appendLine("\n【已核对原书摘录】（引用原句时请从此列表或上方原书段落中选取，勿自行编造）：")
            verifiedQuotes.forEach { q -> appendLine("- [${q.chapterTitle}] 「${q.text}」") }
        }

        appendLine("\n【全书章节梳理材料】")
        append(chaptersDigest)
    }

    fun buildSynthesisTasks(
        bookTitle: String,
        genre: BookGenreProfile.GenreConfig,
        depth: AnalysisDepth,
        focusQuery: String,
        cutoffLabel: String,
    ): List<SynthesisTask> {
        val specs = genre.sectionSpecs
        val group1 = specs.take(2)
        val group2 = specs.drop(2).take(2)
        val group3 = specs.drop(4)
        val isDetailed = depth == AnalysisDepth.DETAILED

        fun buildSectionPrompt(list: List<BookGenreProfile.SectionSpec>): String = buildString {
            appendLine("请基于系统消息中的材料，撰写以下 ${list.size} 个导读部分。")
            appendLine("使用 `<<<SECTION:键值|标题>>>` 作为每一部分的起始行；正文可使用 `###` 小标题、列表与 Markdown 表格，关键事实句末附 `[§章节名]`，文风保持平实具体：")
            appendLine("按原文取舍，篇幅随材料调整，不适用的分析角度直接略去，不为凑字数虚构。")
            for (s in list) {
                appendLine()
                appendLine("<<<SECTION:${s.key}|${s.title}>>>")
                val lenHint = if (s.key == "bookSummary") {
                    if (isDetailed) "（约 2200–3400 字，分段讲清脉络、因果与结论）" else "（约 1400–2200 字）"
                } else ""
                appendLine("写作内容：${s.guidance}$lenHint")
            }
        }

        val structurePrompt = buildString {
            appendLine("请基于系统消息中的全书材料，整理 **2 棵不同角度的结构树**，用于可视化展示本书脉络。")
            appendLine("要求：")
            appendLine("1. 不要简单照搬原书目录（原书目录由客户端单独生成），请按内在主题、逻辑或因果归纳；")
            appendLine("2. 每棵树包含 4–6 个一级分支，向下展开 2–3 层（共 3–4 层，约 18–34 个节点）；")
            appendLine("3. `title` 简明扼要（5–16字），`summary` 补充具体事实或机制（25–75字，不带 `**`），`tag` 写 2–4 字类别标签，`anchorChapter` 填最相关的一个原书章节名；")
            appendLine("4. 本书推荐的两个结构角度：${genre.structureViewSpecs}")
            appendLine("只输出合法 JSON（字符串内引号用「」）：")
            appendLine(
                """{"views":[{"key":"theme","label":"主题脉络","subtitle":"核心议题与组成结构","direction":"radial","root":{"title":"《$bookTitle》核心结构","summary":"一句话概括主旨","children":[{"title":"一级分支","summary":"具体说明","tag":"类别","anchorChapter":"真实章节名","children":[{"title":"二级节点","summary":"具体细节或依据","anchorChapter":"真实章节名"}]}]}},{"key":"flow","label":"因果与推演","subtitle":"按先后发展或前置依赖排列","direction":"tree","root":{"title":"发展与推导脉络","summary":"从起点到结果的演进链条","children":[]}}]}"""
            )
        }

        val extraNotesPrompt = buildString {
            appendLine("请基于系统消息中的全书材料与原书段落，输出以下补充研读内容，严格采用合法 JSON（字符串内部引号用「」，无代码块外说明）：")
            if (cutoffLabel.isNotBlank()) {
                appendLine("注意：当前限定在已读进度（$cutoffLabel）之内，所有条目均不得剧透后续未读章节。")
            }
            if (focusQuery.isNotBlank()) {
                appendLine("请在问答与讨论中兼顾读者关注的「$focusQuery」。")
            }
            appendLine("包含字段：")
            appendLine("1. `overview`（要点速览）：`thesis`（一句话核心主旨，35–65字）、`context`（题材/学科背景与定位）、`outcome`（最终结局真相或核心结论）、`takeaways`（3–4 条关键要点）；")
            appendLine("2. `threads` 仅记录有明确依据的跨章节联系，注明 earlyChapter、earlyNote、laterChapter、laterNote 与 explanation。独立篇目不强行关联，无关联时返回空数组 []。")
            appendLine("3. `passageNotes`（${if (isDetailed) "5–7" else "4–5"} 条原文细读）：`quote` 须从系统消息中的原书段落或摘录中逐字选取，附 `chapterTitle`、`context`（语境）与 `note`（言外之意、写法或推导含义，70–140字）；")
            appendLine("4. `limitations` 只在原文确有论证局限或争议时填写。没有依据或不适用时返回空数组 []。")
            appendLine("5. `dialogue`（${if (isDetailed) "6–8" else "4–6"} 轮焦点讨论）：围绕书中最值得推敲的 2 个核心问题展开一问一答或正反推进，不要寒暄客套，`role` 交替填 `\"a\"`（`speaker` 填 `\"梳理\"`）与 `\"b\"`（`speaker` 填 `\"追问\"`）；")
            appendLine("6. `questions`（${if (isDetailed) "5–7" else "4–5"} 道重点自测题）：检验是否真正读懂关键因果或原理，给出 `question`、`hint` 与具体有据的 `answer`。")
            appendLine("JSON 结构示例：")
            appendLine(
                """{"overview":{"thesis":"…","context":"…","outcome":"…","takeaways":["要点1","要点2"]},"threads":[{"title":"线索名","kind":"thread","earlyChapter":"前文章节名","earlyNote":"前文细节","laterChapter":"后文章节名","laterNote":"后文呼应","explanation":"前后关联说明"}],"passageNotes":[{"quote":"原书原句","chapterTitle":"章节名","context":"语境","note":"具体细读"}],"limitations":[{"topic":"议题","claim":"书中观点或设定","counterpoint":"局限、反例或不同视角","boundary":"适用边界","chapterTitle":"章节名"}],"dialogue":[{"role":"a","speaker":"梳理","topic":"议题","text":"具体分析","chapterTitle":"章节名"},{"role":"b","speaker":"追问","topic":"进一步追问","text":"质疑或补充视角","chapterTitle":"章节名"}],"questions":[{"question":"具体问题","hint":"提示","answer":"参考解答与章节依据","chapterTitle":"章节名"}]}"""
            )
        }

        return buildList {
            add(SynthesisTask("核心脉络与背景", group1, TaskKind.SECTIONS, buildSectionPrompt(group1)))
            if (group2.isNotEmpty()) {
                add(SynthesisTask("人物概念与细读", group2, TaskKind.SECTIONS, buildSectionPrompt(group2)))
            }
            if (group3.isNotEmpty()) {
                add(SynthesisTask("脉络引文与延伸", group3, TaskKind.SECTIONS, buildSectionPrompt(group3)))
            }
            add(SynthesisTask("结构脉络图", emptyList(), TaskKind.STRUCTURE_VIEWS, structurePrompt))
            if (depth != AnalysisDepth.OVERVIEW) add(SynthesisTask("原文细读与讨论自测", emptyList(), TaskKind.EXTRA_NOTES, extraNotesPrompt))
        }
    }

    fun buildSingleChapterStructurePrompt(
        bookTitle: String,
        chapterTitle: String,
        chapterText: String,
        genre: BookGenreProfile.GenreConfig,
    ): String = buildString {
        appendLine("请根据《$bookTitle》中「$chapterTitle」的完整原文，将该章内部结构梳理为一棵 3–4 层结构树（展现本章的起承转合、论据推进或推导步骤，总节点 12–24 个）。")
        appendLine("关注点：${genre.chapterExtractFocus}")
        appendLine("只输出合法 JSON（字符串内部引号用「」）：")
        appendLine("""{"title":"$chapterTitle","summary":"本章核心作用","anchorChapter":"$chapterTitle","children":[{"title":"分段或子论点","summary":"具体内容","tag":"标签","anchorChapter":"$chapterTitle","children":[{"title":"关键细节","summary":"原文依据","anchorChapter":"$chapterTitle"}]}]}""")
        appendLine("\n【本章原文】\n${DecomposeJsonCodec.smartClip(chapterText, 25_000)}")
    }

    // ── 材料格式化辅助 ─────────────────────────────────────────────────────

    fun formatChaptersDigest(chapters: List<DecomposedChapter>, maxTotalChars: Int = 46_000): String {
        if (chapters.isEmpty()) return ""
        val perCap = (maxTotalChars / chapters.size.coerceAtLeast(1)).coerceAtLeast(85)
        return buildString {
            for (ch in chapters) {
                val sumCap = (perCap * 0.65).toInt().coerceAtLeast(45)
                val evtCap = (perCap * 0.25).toInt().coerceAtLeast(24)
                append("【${ch.title}】")
                append(DecomposeJsonCodec.smartClip(ch.summary, sumCap))
                if (ch.events.isNotBlank() && perCap >= 110) {
                    append(" | 要点：").append(DecomposeJsonCodec.smartClip(ch.events, evtCap))
                }
                if (ch.characters.isNotBlank() && perCap >= 150) {
                    append(" | 涉及：").append(DecomposeJsonCodec.smartClip(ch.characters, 42))
                }
                append('\n')
            }
        }.trim()
    }

    private fun formatNetworkSummary(network: EntityNetwork): String {
        if (network.nodes.isEmpty()) return ""
        val (_, edges) = EntityGraphEngine.sliceUpToChapter(network)
        return buildString {
            val groups = network.nodes.take(28).groupBy { it.groupId }
            for ((gid, members) in groups.entries.take(5)) {
                val desc = members.joinToString("、") { n ->
                    if (n.aliases.isNotEmpty()) "${n.name}(又名:${n.aliases.take(2).joinToString("/")})" else n.name
                }
                appendLine("· 关联组 ${gid + 1}：$desc")
            }
            edges.sortedByDescending { (if (it.changedAcrossChapters) 8 else 0) + it.totalWeight }
                .take(24)
                .forEach { e ->
                    val changeMark = if (e.changedAcrossChapters) "[关系变化] " else ""
                    appendLine("· $changeMark${e.sourceId} → ${e.targetId}：${e.historyText}（${e.kind.label}，${e.lastChapterTitle}）")
                }
        }.trim()
    }

    private fun formatLedgerTrajectory(ledger: List<ChapterEntityLedger>, limit: Int = 32): String {
        if (ledger.isEmpty()) return ""
        val top = ledger.groupBy { it.entityName.trim() }
            .entries.filter { it.key.length >= 2 }
            .sortedByDescending { it.value.size }
            .take(limit)
        return buildString {
            for ((name, rows) in top) {
                val ordered = rows.sortedBy { it.chapterIndex }
                val count = ordered.map { it.chapterIndex }.distinct().size
                val first = ordered.first()
                val last = ordered.last()
                val mid = ordered[ordered.size / 2]
                append("- $name（涉 $count 章）：初见《${first.chapterTitle}》${DecomposeJsonCodec.smartClip(first.roleOrAction, 28)}")
                if (count >= 3 && mid.chapterIndex != first.chapterIndex && mid.chapterIndex != last.chapterIndex) {
                    append(" → 中段《${mid.chapterTitle}》${DecomposeJsonCodec.smartClip(mid.roleOrAction, 28)}")
                }
                if (count >= 2 && last.chapterIndex != first.chapterIndex) {
                    append(" → 后见《${last.chapterTitle}》${DecomposeJsonCodec.smartClip(last.roleOrAction, 28)}")
                }
                append('\n')
            }
        }.trim()
    }
}
