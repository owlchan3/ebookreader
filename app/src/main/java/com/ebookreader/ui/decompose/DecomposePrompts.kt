package com.ebookreader.ui.decompose

import com.ebookreader.domain.decompose.BookModalityRouter
import com.ebookreader.domain.decompose.DynamicMapPacker
import com.ebookreader.domain.decompose.MmrRepresentativeSampler
import com.ebookreader.domain.model.BookModality
import com.ebookreader.domain.prompt.DefaultPromptPresets
import com.ebookreader.domain.prompt.PromptKeys
import com.ebookreader.domain.prompt.PromptTemplateEngine

/**
 * AI 拆书提示词与档位参数（P2-a 重构版：5 模态分流 + L1 极速导读 + L2 动态打包 Map + 缓存对齐 Reduce）。
 *
 * 档位（tier）：
 * - `compact`  = L1 极速导读：完整目录 + L0 实体表 + 语义/MMR 代表段抽样，2–3 次请求极速出导读（省 85%–90%）
 * - `standard` = L2 经济全覆盖（标准）：12k–16k 动态打包 Map + 实体账本 + 原句打捞 + 2 次合并 Reduce
 * - `deep`     = L2 深度全析：12k–16k 动态打包 Map + 实体账本 + 原句打捞 + 卷级树状 Reduce + 3 次合并深度模块
 */
object DecomposePrompts {

    // ── 档位参数 ──────────────────────────────────────────────

    data class TierConfig(
        val sampleChars: Int,          // >0 = L1 极速抽样导读档；0 = L2 动态打包全覆盖
        val maxSamples: Int,           // L1 语义/MMR 代表段抽样数
        val minPackChars: Int,         // L2 动态打包最小窗口字数
        val maxPackChars: Int,         // L2 动态打包最大窗口字数（超长章自动反向拆分，不再硬截断）
        val maxChaptersPerPack: Int,   // L2 单包最多打包章节数
        val summaryLen: Int,           // 单章摘要目标字数
        val bookSummaryLen: Int,       // 全书总结目标字数
        val displayLabel: String,      // UI 展示档位名
    )

    val TIERS: Map<String, TierConfig> = mapOf(
        "compact" to TierConfig(
            sampleChars = 600,
            maxSamples = 14,
            minPackChars = 0,
            maxPackChars = 0,
            maxChaptersPerPack = 0,
            summaryLen = 60,
            bookSummaryLen = 300,
            displayLabel = "极速导读 (L1)",
        ),
        "standard" to TierConfig(
            sampleChars = 0,
            maxSamples = 0,
            minPackChars = DynamicMapPacker.DEFAULT_MIN_PACK_CHARS,
            maxPackChars = DynamicMapPacker.DEFAULT_MAX_PACK_CHARS,
            maxChaptersPerPack = DynamicMapPacker.DEFAULT_MAX_CHAPTERS_PER_PACK,
            summaryLen = 150,
            bookSummaryLen = 500,
            displayLabel = "经济标准 (L2)",
        ),
        "deep" to TierConfig(
            sampleChars = 0,
            maxSamples = 0,
            minPackChars = DynamicMapPacker.DEFAULT_MIN_PACK_CHARS,
            maxPackChars = DynamicMapPacker.DEFAULT_MAX_PACK_CHARS,
            maxChaptersPerPack = DynamicMapPacker.DEFAULT_MAX_CHAPTERS_PER_PACK,
            summaryLen = 300,
            bookSummaryLen = 800,
            displayLabel = "深度全析 (L2)",
        ),
    )

    fun tierConfig(tier: String): TierConfig =
        TIERS[tier] ?: TIERS.getValue("standard")

    fun tierLabel(tier: String): String = tierConfig(tier).displayLabel

    /** 某档位是否为 L1 极速抽样导读模式（compact）。 */
    fun isSampling(tier: String): Boolean = tierConfig(tier).sampleChars > 0

    // ── 书类侧重点与总结目标 ─────────────────────────────────

    fun focusFor(bookType: String): String = when (bookType) {
        "webnovel" -> "剧情发展、关键事件、出场人物、爽点与伏笔"
        "fanfic" -> "剧情发展、关键事件、出场人物、与原作设定的关联与改编之处"
        "classic" -> "情节推进、人物塑造、主题思想、叙事与文学手法"
        "shortstory" -> "故事梗概、核心冲突、人物弧线与主题"
        "collection" -> "本篇故事的独立梗概、人物、主题及与全书风格的呼应"
        "collection_fanfic" -> "本篇同人故事的梗概、人物与原作设定关联"
        "poetry" -> "诗篇主旨、核心意象、典故修辞与情感基调"
        "dictionary", "reference" -> "词条/条目核心界定、分类体例、适用边界与典型例证"
        "history_novel" -> "剧情发展、关键事件、人物、历史背景与虚构改编之处"
        "history_academic" -> "核心论点、史料依据、论证逻辑、学界分歧与学术结论"
        "novel" -> "剧情发展、关键事件、出场人物与埋下的伏笔"
        "history" -> "历史事件、涉及人物（归并字号官职）、年代纪年、典章制度与原文出处"
        "stem" -> "核心概念、定理/公式原表达、适用前提与边界条件、机理与前置依赖（严禁篡改数值与条件）"
        "humanities" -> "核心命题、支撑案例/数据、论证链条、隐含前提与思想分歧"
        else -> "主要内容、核心概念与关键要点"
    }

    fun bookSummaryGoalFor(bookType: String): String = when (bookType) {
        "webnovel" -> "请用中文总结全书：核心主线剧情、主要人物与势力格局、关键转折与伏笔结构。"
        "fanfic" -> "请用中文总结这本同人作品：主线剧情、人物关系、与原作设定的关联与核心改编之处。"
        "classic" -> "请用中文总结全书：核心主旨、主线结构、人物塑造与思想/文学价值。"
        "shortstory" -> "请用中文总结这篇小说：故事主旨、核心冲突、人物与主题。"
        "collection" -> "请用中文总结这本短篇集：整体编排风格、核心母题与代表篇目亮点。"
        "collection_fanfic" -> "请用中文总结这本短篇同人集：各篇共同母题、风格特征与原作设定呼应。"
        "poetry" -> "请用中文总结这本诗歌/词集：整体艺术风格、高频意象、时代情绪与推荐赏读路径。"
        "dictionary", "reference" -> "请用中文总结这本工具书/参考书：收录范围、编排体例、核心检索用法与典型条目特征。"
        "history_novel" -> "请用中文总结这本历史小说：主线剧情、人物关系、历史时代背景与虚构改编之处。"
        "history_academic" -> "请用中文总结这本史学研究：核心论点体系、史料依据、论证结构与学术贡献。"
        "novel" -> "请用中文总结全书：主旨、主线剧情、人物关系与结构脉络。"
        "history" -> "请用中文总结这本史书/古籍：历史脉络、关键事件时间轴、重要人物制度与文献价值。"
        "stem" -> "以下是这本书各章的梗概。请用中文总结全书：知识框架、核心概念体系、学习方法。可结合相关学科背景知识补充。"
        "humanities" -> "请用中文总结这本人文社科专著：核心命题体系、论证逻辑、代表证据与学术分歧。"
        else -> "请用中文总结全书核心主旨、结构脉络与关键要点。"
    }

    // ── L2 动态打包 Map：公共前缀 + 批次指令 ───────────────────

    /**
     * L2 动态打包 Map 的完全不变公共前缀（所有 Map 包共用同一 systemPrompt，稳定命中 DeepSeek 1 折前缀缓存）。
     */
    fun buildPackedMapSystemPrefix(
        baseSystemPrompt: String,
        strategy: BookModalityRouter.ModalityStrategy,
        bookTitle: String,
        author: String,
        bookType: String,
        tier: String,
        l0Entities: List<String>,
        focusPrompt: String,
        customModalityPrompt: String = "",
    ): String = buildString {
        val cfg = tierConfig(tier)
        appendLine(baseSystemPrompt.trim())
        appendLine()
        appendLine(strategy.modalityGuidance)
        if (customModalityPrompt.isNotBlank()) {
            appendLine(customModalityPrompt.trim())
        }
        appendLine("书名：《$bookTitle》${if (author.isNotBlank()) " · 作者：$author" else ""} · 类型：${BookModalityRouter.bookTypeLabel(bookType)}")
        appendLine("拆解重点：${focusFor(bookType)}")
        if (focusPrompt.isNotBlank()) {
            appendLine("读者定向关注视角：$focusPrompt（凡本章涉及该视角内容务必在 summary/events/entities 中重点保留）。")
        }
        if (l0Entities.isNotEmpty()) {
            appendLine("本书 L0 高频核心词/已知实体参考（跨批次保持称呼一致）：${l0Entities.take(40).joinToString("、")}")
        }
        appendLine()
        appendLine("【统一输出协议】你必须严格输出合法 JSON（不要 Markdown 代码块外的任何说明文字），格式如下：")
        appendLine(
            """{"chapters":[{"chapterIndex":0,"title":"章节原标题","summary":"不超过${cfg.summaryLen}字的精准概括（不照抄）","events":["关键事件或核心命题1","事件2"],"entities":[{"name":"实体/概念标准名","type":"character|concept|faction|formula|event|location","role":"本章中的行为/变化/定义/作用（30字内）"}],"quote":"${strategy.quotePromptHint}（若无合适原句留空字符串）"}]}"""
        )
        appendLine("约束：")
        appendLine("1. 输入包内包含几段，就按原 chapterIndex 和 title 逐一输出对应元素，不得遗漏或合并跳过；")
        appendLine("2. entities 重点抽取：${strategy.entityPromptHint}（每章 2–8 个，二三线配角/关键概念也尽量保留以便跨章追踪）；")
        appendLine("3. quote 必须是上方正文中真实出现的原句/公式/史料，严禁编造或改写数值。")
    }

    /** 构建单个动态 Map 包的 User Message（只放本批次变动正文）。 */
    fun buildPackedMapUserPrompt(pack: DynamicMapPacker.MapPack): String = buildString {
        appendLine("请按系统协议拆解以下 ${pack.segments.size} 个章节/分段，输出严格 JSON：")
        appendLine()
        for (seg in pack.segments) {
            appendLine("<<<CHAPTER index=${seg.chapterIndex} title=\"${seg.title}\" part=${seg.partIndex}/${seg.partCount}>>>")
            appendLine(seg.content)
            appendLine("<<<END_CHAPTER>>>")
            appendLine()
        }
    }

    // ── L1 极速导读档：公共前缀 + 2 次缓存对齐请求 ─────────────

    fun buildL1FastGuideSystemPrefix(
        baseSystemPrompt: String,
        strategy: BookModalityRouter.ModalityStrategy,
        bookTitle: String,
        author: String,
        bookType: String,
        chapters: List<String>,
        l0Entities: List<String>,
        passages: List<MmrRepresentativeSampler.SampledPassage>,
        focusPrompt: String,
        customModalityPrompt: String = "",
    ): String = buildString {
        appendLine(baseSystemPrompt.trim())
        appendLine()
        appendLine(strategy.modalityGuidance)
        if (customModalityPrompt.isNotBlank()) {
            appendLine(customModalityPrompt.trim())
        }
        appendLine("书名：《$bookTitle》${if (author.isNotBlank()) " · 作者：$author" else ""} · 类型：${BookModalityRouter.bookTypeLabel(bookType)} · 共 ${chapters.size} 章/节")
        if (focusPrompt.isNotBlank()) {
            appendLine("读者定向关注问题/视角：$focusPrompt（请紧扣该问题结合代表原文给出实证回答与阅读指引）。")
        }
        if (l0Entities.isNotEmpty()) {
            appendLine("L0 本地高频词与已知实体：${l0Entities.take(40).joinToString("、")}")
        }
        appendLine()
        appendLine("【完整目录骨架】（${chapters.size} 节，超长时等距抽样展示）：")
        val tocSample = if (chapters.size <= 120) {
            chapters.mapIndexed { i, t -> "${i + 1}. $t" }
        } else {
            val head = chapters.take(50).mapIndexed { i, t -> "${i + 1}. $t" }
            val midStart = (chapters.size / 2 - 15).coerceAtLeast(50)
            val mid = chapters.subList(midStart, (midStart + 30).coerceAtMost(chapters.size))
                .mapIndexed { offset, t -> "${midStart + offset + 1}. $t" }
            val tailStart = (chapters.size - 40).coerceAtLeast(midStart + 30)
            val tail = chapters.subList(tailStart, chapters.size)
                .mapIndexed { offset, t -> "${tailStart + offset + 1}. $t" }
            head + listOf("…（中略）…") + mid + listOf("…（中略）…") + tail
        }
        appendLine(tocSample.joinToString(" | "))
        appendLine()
        val modeTag = if (passages.any { it.usedVectors }) "语义 MMR 代表段抽样" else "全书跨度密度代表段抽样"
        appendLine("【代表原文选段】（$modeTag，共 ${passages.size} 段，按原书顺序排列）：")
        for (p in passages) {
            appendLine("--- 【${p.chapterTitle}】(chunk #${p.chunkIndex}) ---")
            appendLine(p.snippet)
        }
    }

    /** L1 极速导读的 2 次缓存对齐请求（1 预热 + 1 并发），2–3 次总调用完成极速建档。 */
    fun buildL1FastGuideBatches(
        strategy: BookModalityRouter.ModalityStrategy,
        bookType: String,
        focusPrompt: String,
        customUserPrompt: String = "",
    ): List<Pair<List<String>, String>> {
        val t = strategy.moduleTitles
        val focusNote = if (focusPrompt.isNotBlank()) {
            "\n读者特别提问：「$focusPrompt」。请优先围绕该焦点基于代表原文给出清晰实证分析。"
        } else ""
        val extraInstruction = if (customUserPrompt.isNotBlank()) "\n附加分析框架：\n$customUserPrompt" else ""

        val batch1 = listOf("bookSummary", "worldSetting", "outlineJson") to buildString {
            appendLine("请基于系统消息中的完整目录与代表原文选段，严格按下列分隔符输出 L1 极速导读（不编造未出现内容）：")
            appendLine()
            appendLine("===MODULE:bookSummary===")
            appendLine("${bookSummaryGoalFor(bookType)} 请在 450–650 字内清晰提炼全书核心主旨、风格特点与最值得关注的看点。$focusNote$extraInstruction")
            appendLine()
            appendLine("===MODULE:worldSetting===")
            appendLine("生成「${t["worldSetting"] ?: "体例与整体框架"}」：200–400 字概述全书体例/背景/理论框架。")
            appendLine()
            appendLine("===MODULE:outlineJson===")
            appendLine("根据目录骨架将全书归纳为 3–8 个大模块的严格 JSON 大纲树（无代码块标记）：")
            appendLine("""{"title":"全书导读骨架","summary":"一句话全书定位","children":[{"title":"第一部分：…","summary":"本部分主旨","children":[{"title":"代表章节名","summary":"要点"}]}]}""")
        }

        val batch2 = listOf("characters", "timeline", "quotes", "extendedReading") to buildString {
            appendLine("请继续基于系统消息中的同一份材料，严格按下列分隔符输出（严禁编造原文未载内容）：")
            appendLine()
            appendLine("===MODULE:characters===")
            appendLine("生成「${t["characters"] ?: "核心人物/概念初稿"}」：列出目录与选段中最核心的人物/概念/意象及定位。")
            appendLine()
            appendLine("===MODULE:timeline===")
            appendLine("生成「${t["timeline"] ?: "阅读路径与结构脉络"}」：梳理结构演进或推荐查阅/阅读路径。")
            appendLine()
            appendLine("===MODULE:quotes===")
            appendLine("生成「${t["quotes"] ?: "代表原文选摘"}」：从上方代表原文选段中摘录 3–5 句最具代表性的真实原句/公式/诗句，注明章节出处并附简评。")
            appendLine()
            appendLine("===MODULE:extendedReading===")
            appendLine("生成「${t["extendedReading"] ?: "拓展阅读与标签建议"}」：给出 3–5 个适合给本书打的分类标签 + 2–3 本真实存在的相关延伸书目。")
        }

        return listOf(batch1, batch2)
    }

    // ── 卷级树状归纳（RAPTOR 中间层）Prompt ───────────────────

    fun buildVolumeDigestPrompt(
        volumeTitle: String,
        chapterDigestText: String,
        strategy: BookModalityRouter.ModalityStrategy,
    ): String = buildString {
        appendLine("请将以下属于「$volumeTitle」的连续章节摘要浓缩为一份高密度卷级归纳，供顶层全书综合使用。")
        appendLine(strategy.modalityGuidance)
        appendLine("请严格按以下 JSON 输出（不要代码块外说明）：")
        appendLine("""{"title":"为本卷起的概括性标题（保留卷号或阶段名）","summary":"250-400字本卷核心主线/论证/知识脉络概括","keyEvents":"本卷3-6个决定性事件/核心命题/定理（附章节名）","keyEntities":"本卷核心出场人物/概念/势力清单"}""")
        appendLine()
        appendLine("本卷各章摘要：")
        append(chapterDigestText)
    }

    // ── 兼容旧版单章/模块接口（供 UI/ChatViewModel 读取模块标题） ─

    fun mapPrompt(bookType: String, tier: String, templateOverride: String? = null): String {
        val cfg = tierConfig(tier)
        val defaultKey = when {
            cfg.sampleChars > 0 -> PromptKeys.DECOMPOSE_MAP_COMPACT
            tier == "deep" -> PromptKeys.DECOMPOSE_MAP_DEEP
            else -> PromptKeys.DECOMPOSE_MAP_STANDARD
        }
        val template = templateOverride?.takeIf { it.isNotBlank() }
            ?: DefaultPromptPresets.findById(defaultKey)?.userPrompt.orEmpty()
        return PromptTemplateEngine.render(
            template,
            mapOf(
                "focus" to focusFor(bookType),
                "summary_len" to cfg.summaryLen.toString(),
            ),
        )
    }

    fun outlinePrompt(bookType: String, templateOverride: String? = null): String {
        val template = templateOverride?.takeIf { it.isNotBlank() }
            ?: DefaultPromptPresets.findById(PromptKeys.DECOMPOSE_OUTLINE_JSON)?.userPrompt.orEmpty()
        return PromptTemplateEngine.render(template, mapOf("book_type" to bookType))
    }

    fun bookSummaryPrompt(bookType: String, tier: String, templateOverride: String? = null): String {
        val cfg = tierConfig(tier)
        val template = templateOverride?.takeIf { it.isNotBlank() }
            ?: DefaultPromptPresets.findById(PromptKeys.DECOMPOSE_REDUCE_SUMMARY)?.userPrompt.orEmpty()
        return PromptTemplateEngine.render(
            template,
            mapOf(
                "book_type_goal" to bookSummaryGoalFor(bookType),
                "book_summary_len" to cfg.bookSummaryLen.toString(),
            ),
        )
    }

    data class DeepModule(
        val key: String,
        val title: String,
        val instruction: String,
    )

    /** 返回按书类或 5 模态定制的模块清单（供 UI 卡片标题与 ChatViewModel 注入标题统一使用）。 */
    fun deepModules(bookType: String, modalityKey: String? = null): List<DeepModule> {
        val modality = modalityKey
            ?.takeIf { it.isNotBlank() }
            ?.let { BookModality.fromKey(it) }
            ?.takeIf { it != BookModality.ALL }
            ?: BookModalityRouter.modalityForBookType(bookType)
        val titles = BookModalityRouter.strategyFor(modality).moduleTitles
        return listOf(
            DeepModule("characters", titles["characters"] ?: "人物关系", ""),
            DeepModule("timeline", titles["timeline"] ?: "时间线", ""),
            DeepModule("quotes", titles["quotes"] ?: "精选原句", ""),
            DeepModule("characterBios", titles["characterBios"] ?: "人物小传", ""),
            DeepModule("worldSetting", titles["worldSetting"] ?: "世界观与设定", ""),
            DeepModule("extendedReading", titles["extendedReading"] ?: "拓展阅读", ""),
        )
    }
}
