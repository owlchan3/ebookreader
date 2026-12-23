package com.ebookreader.domain.decompose

import com.ebookreader.domain.model.BookModality
import com.ebookreader.domain.prompt.PromptKeys

/**
 * 书籍 5 模态分流路由器（纯 Kotlin，无 Android 依赖）。
 *
 * 将细粒度书籍类型、标题、标签与目录特征映射至 5 种结构模态：
 * 1. [BookModality.NARRATIVE]         长线叙事型（网文/传统小说/长篇同人/历史小说）
 * 2. [BookModality.ARGUMENT]          论证体系型（社科/经管/史学专著/科普）
 * 3. [BookModality.CONCEPT_STEM]      概念/符号依赖型（数学/物理/化学/生物/医学/计算机教材）
 * 4. [BookModality.DISCRETE_REF]      离散条目/参考型（诗歌集/词典/工具书/短篇集）
 * 5. [BookModality.CLASSICAL_HISTORY] 史料/古籍原典型（编年/纪传史书/古籍原典）
 */
object BookModalityRouter {

    data class ModalityStrategy(
        val modality: BookModality,
        /** 是否默认关闭全量 Map 拆书（离散条目/诗集/词典默认走 L1 抽样体例导读）。 */
        val defaultDisableFullMap: Boolean,
        /** 理工/医学教材零误差模式：以概念/定理/公式/机制索引表与前置依赖图取代剧情时间线。 */
        val stemZeroHallucinationMode: Boolean,
        /** 关联的 P0 模态拆书预设 ID。 */
        val presetId: String,
        /** Map 阶段提取的实体类型说明。 */
        val entityPromptHint: String,
        /** Map 阶段顺手打捞的原句池类型说明。 */
        val quotePromptHint: String,
        /** 原句池类别标签。 */
        val quoteCategory: String,
        /** 该模态在 UI 与 Reduce 阶段各模块的专属标题。 */
        val moduleTitles: Map<String, String>,
        /** 该模态专属说明（写入共享前缀）。 */
        val modalityGuidance: String,
    )

    val BOOK_TYPE_LABELS: Map<String, String> = mapOf(
        "webnovel" to "长篇网文",
        "fanfic" to "长篇同人",
        "classic" to "经典名著",
        "shortstory" to "短篇小说",
        "collection" to "短篇小说集",
        "collection_fanfic" to "短篇同人小说集",
        "poetry" to "诗歌/词集",
        "dictionary" to "词典/工具书",
        "reference" to "手册/参考书",
        "history_novel" to "历史题材小说",
        "history_academic" to "历史学术研究",
        "history" to "史书/古籍",
        "stem" to "理工/医学教材",
        "humanities" to "人文社科",
        "general" to "通用",
    )

    fun bookTypeLabel(type: String): String = BOOK_TYPE_LABELS[type] ?: type

    fun mapTypeLabel(rawLabel: String): String {
        val label = rawLabel.trim()
        return when {
            label.contains("诗歌") || label.contains("诗集") || label.contains("词集") -> "poetry"
            label.contains("词典") || label.contains("辞典") || label.contains("字典") || label.contains("工具书") -> "dictionary"
            label.contains("手册") || label.contains("参考书") || label.contains("百科") -> "reference"
            label.contains("短篇同人") -> "collection_fanfic"
            label.contains("长篇同人") -> "fanfic"
            label.contains("同人") -> "fanfic"
            label.contains("历史题材") || label.contains("历史小说") -> "history_novel"
            label.contains("历史学术") || label.contains("史学研究") -> "history_academic"
            label.contains("史书") || label.contains("古籍") || label.contains("纪传") || label.contains("编年") -> "history"
            label.contains("历史") -> "history"
            label.contains("长篇网文") || label.contains("网文") -> "webnovel"
            label.contains("经典名著") || label.contains("名著") -> "classic"
            label.contains("短篇小说集") || label.contains("小说集") || label.contains("故事集") -> "collection"
            label.contains("短篇") -> "shortstory"
            label.contains("理工") || label.contains("教材") || label.contains("医学") || label.contains("数学") || label.contains("物理") || label.contains("化学") -> "stem"
            label.contains("人文社科") || label.contains("社科") || label.contains("人文") || label.contains("科普") -> "humanities"
            else -> "general"
        }
    }

    /** 将 bookType 映射到 5 种核心结构模态。 */
    fun modalityForBookType(bookType: String): BookModality = when (bookType) {
        "stem" -> BookModality.CONCEPT_STEM
        "poetry", "dictionary", "reference", "collection", "collection_fanfic" -> BookModality.DISCRETE_REF
        "history" -> BookModality.CLASSICAL_HISTORY
        "humanities", "history_academic" -> BookModality.ARGUMENT
        "webnovel", "fanfic", "classic", "shortstory", "history_novel", "novel" -> BookModality.NARRATIVE
        else -> BookModality.NARRATIVE
    }

    private val DISCRETE_TITLE_KEYWORDS = listOf(
        "诗集", "全诗", "唐诗", "宋词", "元曲", "诗选", "词选", "诗经", "楚辞", "乐府",
        "词典", "辞典", "字典", "辞海", "百科", "手册", "指南大全", "工具书", "俗语", "成语",
        "短篇集", "小说集", "故事集", "寓言集", "随笔集", "散文集",
    )

    private val STEM_TITLE_KEYWORDS = listOf(
        "高等数学", "线性代数", "概率论", "微积分", "数学分析", "算法", "数据结构", "操作系统",
        "计算机网络", "编译原理", "物理学", "力学", "电磁学", "量子", "化学", "有机化学",
        "生物化学", "解剖学", "生理学", "病理学", "药理学", "内科学", "外科学", "医学",
        "诊断学", "统计学", "机器学习", "深度学习", "电路", "信号与系统", "教材", "原理与实践",
    )

    private val CLASSICAL_TITLE_KEYWORDS = listOf(
        "史记", "汉书", "后汉书", "三国志", "资治通鉴", "左传", "战国策", "国语", "晋书",
        "宋书", "唐书", "明史", "清史稿", "二十四史", "通典", "文献通考", "世说新语",
        "论语", "孟子", "庄子", "老子", "韩非子", "荀子", "礼记", "尚书", "春秋", "古文观止",
    )

    private val ARGUMENT_TITLE_KEYWORDS = listOf(
        "经济学", "政治学", "社会学", "哲学", "心理学", "人类学", "法学", "传播学",
        "制度", "思想史", "文明", "资本论", "国富论", "乌合之众", "枪炮、病菌与钢铁",
        "简史", "批判", "论", "研究", "通史", "方法论", "导论",
    )

    private val CLASSICAL_CHAPTER_REGEX = Regex("""^(?:本纪|世家|列传|书|表|卷[一二三四五六七八九十百千万0-9]+|第[一二三四五六七八九十百]+卷)""")

    /**
     * 零 Token 本地启发式模态预判（用于进入拆书设置页时的实时模态提示，以及 AI 分类失败时的回退）。
     */
    fun inferModalityHeuristically(
        bookType: String,
        bookTitle: String,
        bookTags: List<String> = emptyList(),
        chapterTitles: List<String> = emptyList(),
        avgChapterChars: Int = 0,
    ): BookModality {
        // 若已有明确的非 auto/general 书类，优先遵循
        if (bookType.isNotBlank() && bookType != "auto" && bookType != "general") {
            return modalityForBookType(bookType)
        }
        val combinedMeta = (listOf(bookTitle) + bookTags).joinToString(" ")
        if (DISCRETE_TITLE_KEYWORDS.any { combinedMeta.contains(it, ignoreCase = true) }) {
            return BookModality.DISCRETE_REF
        }
        if (STEM_TITLE_KEYWORDS.any { combinedMeta.contains(it, ignoreCase = true) }) {
            return BookModality.CONCEPT_STEM
        }
        if (CLASSICAL_TITLE_KEYWORDS.any { combinedMeta.contains(it, ignoreCase = true) }) {
            return BookModality.CLASSICAL_HISTORY
        }
        if (chapterTitles.size >= 5) {
            val classicalHits = chapterTitles.take(30).count { CLASSICAL_CHAPTER_REGEX.containsMatchIn(it.trim()) }
            if (classicalHits >= 4) return BookModality.CLASSICAL_HISTORY
        }
        if (ARGUMENT_TITLE_KEYWORDS.any { combinedMeta.contains(it, ignoreCase = true) }) {
            return BookModality.ARGUMENT
        }
        // 大量极短章节（如 >= 40 篇且平均每篇 < 900 字）大概率是诗歌集/词条集/格言集
        if (chapterTitles.size >= 40 && avgChapterChars in 1..850) {
            return BookModality.DISCRETE_REF
        }
        return BookModality.NARRATIVE
    }

    /** 根据模态返回差异化拆书策略（含模块标题、原句池规则、离散条目保护开关等）。 */
    fun strategyFor(modality: BookModality): ModalityStrategy = when (modality) {
        BookModality.NARRATIVE -> ModalityStrategy(
            modality = BookModality.NARRATIVE,
            defaultDisableFullMap = false,
            stemZeroHallucinationMode = false,
            presetId = PromptKeys.DECOMPOSE_MODALITY_NARRATIVE,
            entityPromptHint = "主要出场人物、重要势力/组织、关键物品或设定名词（保留异名/字号）",
            quotePromptHint = "最能体现人物性格、核心冲突或主旨的 1 句真实原文原句（必须逐字摘自上方正文，不得改写）",
            quoteCategory = "quote",
            moduleTitles = mapOf(
                "characters" to "人物关系",
                "timeline" to "时间线与伏笔",
                "quotes" to "精选原句",
                "characterBios" to "人物小传",
                "worldSetting" to "世界观与设定",
                "extendedReading" to "拓展阅读",
            ),
            modalityGuidance = "当前书籍属于【长线叙事型】：重点梳理情节因果链、主要与次要人物的完整弧线、势力格局演变、倒叙/插叙真实时序及前后伏笔呼应。",
        )

        BookModality.ARGUMENT -> ModalityStrategy(
            modality = BookModality.ARGUMENT,
            defaultDisableFullMap = false,
            stemZeroHallucinationMode = false,
            presetId = PromptKeys.DECOMPOSE_MODALITY_ARGUMENT,
            entityPromptHint = "核心理论概念、代表学者/思想家、学派、重要历史/统计案例",
            quotePromptHint = "作者最具代表性的 1 句核心命题或原话论断（必须逐字摘自上方正文）",
            quoteCategory = "quote",
            moduleTitles = mapOf(
                "characters" to "学派与思想家脉络",
                "timeline" to "论证逻辑与命题树",
                "quotes" to "核心论断原句",
                "characterBios" to "关键学者与核心概念",
                "worldSetting" to "理论范式与方法论",
                "extendedReading" to "拓展阅读",
            ),
            modalityGuidance = "当前书籍属于【论证体系型】：以目录结构为骨架，拆解每章「核心命题 → 支撑案例/数据 → 隐含前提与边界 → 与前人/竞争学派的分歧」，避免写成泛泛读后感。",
        )

        BookModality.CONCEPT_STEM -> ModalityStrategy(
            modality = BookModality.CONCEPT_STEM,
            defaultDisableFullMap = false,
            stemZeroHallucinationMode = true,
            presetId = PromptKeys.DECOMPOSE_MODALITY_CONCEPT_STEM,
            entityPromptHint = "核心概念、定理/定律、关键公式、化学反应机理、病理机制、药物或实验方法",
            quotePromptHint = "关键定义、公式表达式、适用边界条件、实验参数或临床剂量的 1 句原文直摘（严禁改写数值与限定词）",
            quoteCategory = "formula",
            moduleTitles = mapOf(
                "characters" to "概念 / 定理 / 公式索引表",
                "timeline" to "前置依赖图与学习路径",
                "quotes" to "原文公式 / 定律 / 边界条件",
                "characterBios" to "核心机制与关键方法速查",
                "worldSetting" to "学科知识框架",
                "extendedReading" to "进阶参考资料",
            ),
            modalityGuidance = "当前书籍属于【概念/符号依赖型（理工/医学教材）】：严禁靠二手模糊概括篡改公式、边界条件、剂量或机理！必须输出精确的概念/定理/公式/机制索引表与前置依赖顺序，原文未载的参数直接标注缺失。",
        )

        BookModality.DISCRETE_REF -> ModalityStrategy(
            modality = BookModality.DISCRETE_REF,
            defaultDisableFullMap = true,
            stemZeroHallucinationMode = false,
            presetId = PromptKeys.DECOMPOSE_MODALITY_DISCRETE_REF,
            entityPromptHint = "核心意象、典故、主题分类、词条或篇目代表要素",
            quotePromptHint = "代表性原诗句、典故原文或典型词条释义 1 句（必须逐字摘自上方正文）",
            quoteCategory = "verse",
            moduleTitles = mapOf(
                "characters" to "主题分类与高频意象",
                "timeline" to "编排体例与检阅路径",
                "quotes" to "代表原文选摘",
                "characterBios" to "典型篇目 / 词条精析",
                "worldSetting" to "全书体例与风格特征",
                "extendedReading" to "相关典籍与延伸阅读",
            ),
            modalityGuidance = "当前书籍属于【离散条目/参考型（诗歌集/词典/工具书/短篇集）】：切勿强行拼凑不存在的全书剧情主线，重点提炼编排体例、代表条目风格、高频意象/分类与推荐查阅路径。",
        )

        BookModality.CLASSICAL_HISTORY -> ModalityStrategy(
            modality = BookModality.CLASSICAL_HISTORY,
            defaultDisableFullMap = false,
            stemZeroHallucinationMode = false,
            presetId = PromptKeys.DECOMPOSE_MODALITY_CLASSICAL_HISTORY,
            entityPromptHint = "历史人物（主动归并名/字/号/谥号/庙号/封爵/官职）、朝代年号、典章制度、重要地名与战役",
            quotePromptHint = "1 句关键史料原文或史家直书（10–40字，必须逐字摘自上方正文并保留原词）",
            quoteCategory = "primary_source",
            moduleTitles = mapOf(
                "characters" to "历史人物与异称关系",
                "timeline" to "编年史事脉络",
                "quotes" to "关键史料原文（附出处）",
                "characterBios" to "重要人物与制度考略",
                "worldSetting" to "时代格局与典章制度",
                "extendedReading" to "相关史籍与参考",
            ),
            modalityGuidance = "当前书籍属于【史料/古籍原典型】：主动归并古人异称与官职代称，严格区分「史料直书」「史家赞论」与「后世推论」，关键论断须附原文简引与卷篇出处。",
        )

        BookModality.ALL -> strategyFor(BookModality.NARRATIVE)
    }

    /** 根据模态反推一个默认细分 bookType（当用户手动切换模态且原类型为 auto/general 时使用）。 */
    fun defaultBookTypeForModality(modality: BookModality): String = when (modality) {
        BookModality.NARRATIVE -> "novel"
        BookModality.ARGUMENT -> "humanities"
        BookModality.CONCEPT_STEM -> "stem"
        BookModality.DISCRETE_REF -> "reference"
        BookModality.CLASSICAL_HISTORY -> "history"
        BookModality.ALL -> "general"
    }
}
