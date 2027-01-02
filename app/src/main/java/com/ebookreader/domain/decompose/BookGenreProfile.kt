package com.ebookreader.domain.decompose

import com.ebookreader.domain.model.BookModality

/**
 * 书籍体裁识别与按书定制导读目录配置（纯 Kotlin，0 Token 启发式优先）。
 *
 * 不同体裁的书籍生成的导读章节标题与关注要素完全不同，避免用小说模板硬套教材或史书。
 */
object BookGenreProfile {

    data class SectionSpec(
        val key: String,
        val title: String,
        val guidance: String,
    )

    data class GenreConfig(
        val modality: BookModality,
        val bookTypeLabel: String,
        val chapterExtractFocus: String,
        val quoteHint: String,
        val strictParameterAccuracy: Boolean,
        val sectionSpecs: List<SectionSpec>,
        val structureViewSpecs: String,
    )

    fun <T> sample(items: List<T>, text: (T) -> String): String {
        if (items.isEmpty()) return ""
        return listOf(0, items.size / 4, items.size / 2, items.size * 3 / 4, items.lastIndex)
            .distinct().joinToString("\n") { text(items[it]).take(650) }
    }

    private val dictionary = Regex("词典|辭典|辞典|字典|手册|百科|年鉴|辞海|dictionary|encyclopedia")
    private val poetry = Regex("诗选|诗集|词选|词集|唐诗|宋词|古诗|诗经|楚辞|诗歌|诗词|乐府|绝句|律诗|五言|七言|poems|poetry")
    private val history = Regex("本纪|列传|资治通鉴|史记|汉书|后汉书|三国志|实录|编年史|纪事本末")
    private val stem = Regex("定理|公理|引理|微分|积分|矩阵|算法|复杂度|反应机理|临床|剂量|病理|函数|方程|物理学|化学|生物学|数学|代数|计算机|数据结构|概率论|几何学|医学|calculus|physics|biology")
    private val argument = Regex("实证|田野|方法论|命题|假设|样本|经济学|社会学|哲学|意识形态|文献综述|政治学|心理学|人类学|社会史|思想史|经济史|史学研究|历史研究|社会科学|sociology|philosophy")
    private val narrative = Regex("说道|笑道|问道|答道|摇头|点头|目光|心中|转身|叹了口气|低声|回头|抬头|他笑|她说|他说|她想|他想|叫道")
    private val fictionTitle = Regex("小说|短篇集|演义|红楼梦|水浒传|西游记|novel|short stories")

    fun typeFor(modality: BookModality, title: String): String = when (modality) {
        BookModality.CONCEPT_STEM -> "stem"
        BookModality.ARGUMENT -> "humanities"
        BookModality.CLASSICAL_HISTORY -> "history"
        BookModality.DISCRETE_REF -> if (dictionary.containsMatchIn(title.lowercase())) "dictionary" else "poetry"
        else -> "novel"
    }

    fun detectModality(
        bookTitle: String,
        tocTitles: List<String>,
        sampleText: String,
        hintBookType: String = "auto",
    ): Pair<BookModality, Boolean> {
        val title = bookTitle.lowercase()
        val toc = tocTitles.distinct().take(60).joinToString(" ") { it.take(64) }.lowercase()
        val body = sampleText.take(3400).lowercase()
        fun Regex.hits(text: String) = findAll(text).map { it.value }.distinct().take(8).count()
        if (dictionary.containsMatchIn(title)) return BookModality.DISCRETE_REF to true
        if (fictionTitle.containsMatchIn(title)) return BookModality.NARRATIVE to true
        fun score(pattern: Regex) = pattern.hits(title) * 4 + pattern.hits(toc) * 2 + pattern.hits(body)
        val scores = mapOf(
            BookModality.DISCRETE_REF to score(poetry) + score(dictionary),
            BookModality.CLASSICAL_HISTORY to score(history),
            BookModality.ARGUMENT to score(argument),
            BookModality.CONCEPT_STEM to score(stem),
            BookModality.NARRATIVE to narrative.hits(body),
        ).entries.sortedByDescending { it.value }
        val winner = scores.first()
        if (winner.value == 0) return modalityFromType(hintBookType) to false
        // 单个术语重复出现不应盖过其他线索；证据冲突时交给模型复核。
        return winner.key to (winner.value >= 3 && winner.value - scores[1].value >= 2)
    }

    fun normalizeBookType(rawLabel: String): String {
        val s = rawLabel.trim().lowercase()
        return when {
            s.contains("网文") || s == "webnovel" -> "webnovel"
            s.contains("同人") && s.contains("集") || s == "collection_fanfic" -> "collection_fanfic"
            s.contains("同人") || s == "fanfic" -> "fanfic"
            s.contains("名著") || s == "classic" -> "classic"
            s.contains("短篇") && s.contains("集") || s == "collection" -> "collection"
            s.contains("短篇") || s == "shortstory" -> "shortstory"
            s.contains("字典") || s.contains("辞典") || s.contains("词典") || s.contains("工具") || s == "dictionary" || s == "reference" -> "dictionary"
            s.contains("诗") || s.contains("宋词") || s == "poetry" -> "poetry"
            s.contains("历史") && s.contains("小说") || s == "history_novel" -> "history_novel"
            s.contains("历史") && s.contains("研究") || s == "history_academic" -> "history_academic"
            s.contains("史") || s == "history" -> "history"
            s.contains("理工") || s.contains("数学") || s.contains("医") || s == "stem" -> "stem"
            s.contains("社科") || s.contains("人文") || s == "humanities" -> "humanities"
            s.contains("小说") || s == "novel" -> "novel"
            else -> "general"
        }
    }

    fun bookTypeLabel(bookType: String): String = when (bookType) {
        "webnovel" -> "长篇连载小说"
        "fanfic" -> "同人小说"
        "classic" -> "文学名著"
        "shortstory" -> "短篇小说"
        "collection" -> "短篇集"
        "collection_fanfic" -> "同人短篇集"
        "poetry" -> "诗词选集"
        "dictionary", "reference" -> "工具与参考书"
        "history_novel" -> "历史小说"
        "history_academic" -> "史学论著"
        "history" -> "史籍文献"
        "stem" -> "理工与医学"
        "humanities" -> "人文社科"
        "novel" -> "小说"
        else -> "综合读物"
    }

    fun modalityFromType(bookType: String): BookModality = when (bookType) {
        "stem" -> BookModality.CONCEPT_STEM
        "humanities", "history_academic" -> BookModality.ARGUMENT
        "history" -> BookModality.CLASSICAL_HISTORY
        "poetry", "dictionary", "reference" -> BookModality.DISCRETE_REF
        else -> BookModality.NARRATIVE
    }

    fun configFor(modality: BookModality, bookType: String = "general"): GenreConfig = when (modality) {
        BookModality.CONCEPT_STEM -> GenreConfig(
            modality = BookModality.CONCEPT_STEM,
            bookTypeLabel = bookTypeLabel(bookType.ifBlank { "stem" }),
            chapterExtractFocus = "核心定义、定理或公式原式、成立前提、推导关系、参数或剂量约束、常见反例",
            quoteHint = "摘录本章一条关键定义、公式表述或边界结论原文",
            strictParameterAccuracy = true,
            sectionSpecs = listOf(
                SectionSpec("bookSummary", "问题域与知识框架", "交代本书解决的核心科学或工程问题、基本假设、各部分如何层层推导衔接。"),
                SectionSpec("worldSetting", "基本公理与符号体系", "用清晰表格和说明列出全书核心模块、基础定义、度量符号与适用尺度。"),
                SectionSpec("characters", "核心定理与机制索引", "按模块整理关键定理、公式或生理/算法机制，写清准确表述、充要条件与失效情形。"),
                SectionSpec("characterBios", "重点推导与应用场景", "挑选最关键的若干推导过程或核心机制，交代直觉含义、关键步骤与实际应用约束。"),
                SectionSpec("timeline", "前置依赖与学习顺序", "按从基础前提到综合应用的依赖顺序梳理掌握路径，并标出易混淆概念。"),
                SectionSpec("quotes", "关键表述与注释", "引用书中具有代表性的定义或结论原文，补充成立条件与常见误读提示。"),
                SectionSpec("extendedReading", "重点问题与延伸参考", "解答学习本书最常遇到的关键疑问，并列出真实存在的同行经典教材或前置读物。"),
            ),
            structureViewSpecs = "1) 知识体系（核心模块 → 基本概念 → 关键结论）；2) 推导依赖（前置基础 → 一阶定理 → 综合模型）；",
        )

        BookModality.ARGUMENT -> GenreConfig(
            modality = BookModality.ARGUMENT,
            bookTypeLabel = bookTypeLabel(bookType.ifBlank { "humanities" }),
            chapterExtractFocus = "本章核心论点、概念界定、历史或统计实证案例、推理步骤、与既有观点的分歧",
            quoteHint = "摘录本章一句界定核心概念或点明论点的原话",
            strictParameterAccuracy = false,
            sectionSpecs = listOf(
                SectionSpec("bookSummary", "核心命题与全书脉络", "交代作者针对什么问题提出什么核心主张、全书分哪几步完成论证、最终落脚点是什么。"),
                SectionSpec("worldSetting", "核心概念与理论前提", "界定作者使用的关键术语、隐含研究假设与分析框架（配合简明对照表）。"),
                SectionSpec("characters", "学派对话与观点对照", "梳理书中涉及的不同学派、代表人物或对立解释模型，对比各自依据与分歧。"),
                SectionSpec("characterBios", "关键案例与实证支撑", "逐项剖析作者用来支撑核心论点的田野调查、历史事件或统计证据及其说服力。"),
                SectionSpec("timeline", "论证推进链条", "按逻辑递进还原从问题提出、分论点展开到推论收束的完整推理链。"),
                SectionSpec("quotes", "原文摘录与解读", "选取书中浓缩核心判断的原句，交代上下文与论证作用。"),
                SectionSpec("extendedReading", "理论边界与延伸书目", "讨论该理论在什么条件下解释力受限，并列出真实存在的同议题代表著作。"),
            ),
            structureViewSpecs = "1) 论点结构（总命题 → 分论点 → 核心证据）；2) 概念与流派对照（核心概念/学派 → 主张与依据）；",
        )

        BookModality.CLASSICAL_HISTORY -> GenreConfig(
            modality = BookModality.CLASSICAL_HISTORY,
            bookTypeLabel = bookTypeLabel(bookType.ifBlank { "history" }),
            chapterExtractFocus = "史事时间与起因后果、人物（归并字号/官职/谥号）、制度运作、地理与财政约束、史家评判",
            quoteHint = "摘录本章一条关键史料记载或史论原句",
            strictParameterAccuracy = false,
            sectionSpecs = listOf(
                SectionSpec("bookSummary", "时代格局与治乱主线", "梳理所载时期的政局演变主线、决定走向的关键转折事件与深层结构矛盾。"),
                SectionSpec("worldSetting", "典章制度与各方背景", "交代官制、兵制、财政、地理形势与主要政治集团的利益结构。"),
                SectionSpec("characters", "阵营派系与权力关系", "用对照表与说明理清朝堂或各方势力的依附、结盟与冲突演变。"),
                SectionSpec("characterBios", "主要人物与异称行迹", "归并重要人物的名、字、号、官职，按时间顺序交代其关键抉择与结局。"),
                SectionSpec("timeline", "大事编年与因果", "按真实年代顺序排列关键史事，写明导火索、过程与长远后果。"),
                SectionSpec("quotes", "关键史料与疏解", "引用书中关键记载或议论原文，作简明白话疏解并区分史实记载与作者褒贬。"),
                SectionSpec("extendedReading", "史实考辨与延伸文献", "指出常见误读或不同史料间的出入，并列出真实可靠的相关史籍与研究著作。"),
            ),
            structureViewSpecs = "1) 制度与势力格局（关键矛盾/制度 → 各方集团与运作）；2) 历史演进脉络（关键时期 → 重大事件与后果）；",
        )

        BookModality.DISCRETE_REF -> GenreConfig(
            modality = BookModality.DISCRETE_REF,
            bookTypeLabel = bookTypeLabel(bookType.ifBlank { "poetry" }),
            chapterExtractFocus = "篇目/条目主旨、核心意象或术语界定、修辞或分类特点、代表性原句",
            quoteHint = "摘录本篇最具代表性的原句或词条释义",
            strictParameterAccuracy = false,
            sectionSpecs = listOf(
                SectionSpec("bookSummary", "收录范围与整体风貌", "说明全书的编选范围、体例结构、主要题材分布与核心特点。"),
                SectionSpec("worldSetting", "编排体例与分类脉络", "梳理全书的分卷/分类标准、常见体裁或检索方式。"),
                SectionSpec("characters", "主题与意象/术语归类", "按高频主题、典型意象群或核心术语类别做横向整理对照。"),
                SectionSpec("characterBios", "代表篇目与名条细读", "挑选最具代表性的若干篇目或词条，具体分析其内容、写法或释义要点。"),
                SectionSpec("timeline", "选读与查阅建议", "按不同阅读目的给出循序渐进的选读路径。"),
                SectionSpec("quotes", "佳句与典型条目摘录", "摘录经过核对的原文名句或条目，附简明背景与赏析注释。"),
                SectionSpec("extendedReading", "常见问题与同类的参考书", "解答阅读中常见的字词典故或体例疑问，列出真实相关的选本或工具书。"),
            ),
            structureViewSpecs = "1) 主题与分类结构（主要门类 → 核心意象/术语 → 代表篇目）；2) 选读地图（阅读目标 → 推荐篇目群）；",
        )

        BookModality.NARRATIVE, BookModality.ALL -> GenreConfig(
            modality = BookModality.NARRATIVE,
            bookTypeLabel = bookTypeLabel(bookType.ifBlank { "novel" }),
            chapterExtractFocus = "具体情节推进与因果、各方人物行动与真实动机（注意归并化名/称号）、人物关系变化、伏笔细节",
            quoteHint = "摘录本章一句体现人物态度、转折或伏笔的原文",
            strictParameterAccuracy = false,
            sectionSpecs = listOf(
                SectionSpec("bookSummary", "主线脉络与结局走向", "交代故事的核心冲突、从开篇到结局的完整剧情演进，以及主要悬念的最终真相。"),
                SectionSpec("worldSetting", "背景设定与运行规则", "整理故事所处的世界观、社会环境、力量或制度层级以及各方遵循的现实利益规则。"),
                SectionSpec("characters", "阵营格局与人物关系", "用对照表与具体分析理清主要阵营的诉求、筹码、同盟与冲突演变。"),
                SectionSpec("characterBios", "主要人物经历与动机", "逐一梳理重要角色（含关键配角与幕后人物，合并异名）的性格成因、关键抉择与最终归宿。"),
                SectionSpec("timeline", "叙事顺序与关键细节", "按事件发生顺序梳理关键细节。短篇集分篇讨论，仅在有明确依据时分析伏笔。"),
                SectionSpec("quotes", "关键原文与语境注释", "选取书中推动转折或刻画人物的真实原句，点明当时的处境与弦外之音。"),
                SectionSpec("extendedReading", "核心疑问与同类书目", "集中解答书中最容易忽略的细节疑问，并列出真实存在的同题材代表作品。"),
            ),
            structureViewSpecs = "1) 核心冲突与主题（主要矛盾/机制 → 关键线索与实证）；2) 剧情因果脉络（前史与起因 → 关键转折 → 终局结果）；",
        )
    }
}
