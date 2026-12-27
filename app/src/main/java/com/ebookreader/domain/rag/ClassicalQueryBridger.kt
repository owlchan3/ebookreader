package com.ebookreader.domain.rag

import com.ebookreader.domain.model.BookModality

/**
 * 史料/古籍模态检测与「古今词桥接」查询扩展器（纯 Kotlin，无 Android 依赖）。
 *
 * 解决现代汉语向量模型 `bge-small-zh` 对文言/古籍召回偏弱的问题：
 * 在检测到史料/古籍语境时，自动将现代提问桥接扩展出对应文言检索词与异称，
 * 并供上层提升 BM25 词法权重。
 */
object ClassicalQueryBridger {

    private val CLASSICAL_TAGS = setOf(
        "史料", "古籍", "文言", "古文", "二十四史", "资治通鉴",
        "历史原文", "经史", "史书", "国学", "古典文献", "典籍",
    )

    private val CLASSICAL_TITLE_KEYWORDS = listOf(
        "史记", "汉书", "后汉书", "三国志", "晋书", "宋书", "资治通鉴", "续资治通鉴",
        "左传", "战国策", "国语", "明史", "清史稿", "元史", "唐书", "五代史",
        "通典", "通志", "文献通考", "实录", "会要", "本纪", "列传", "注疏",
        "集解", "义疏", "十三经",
    )

    private val CLASSICAL_CHAPTER_REGEX = Regex(
        """(本纪|世家|列传|书·|志·|卷[一二三四五六七八九十百0-9]+|表第|纪第|传第)"""
    )

    /** 现代高频史学/政治/军事/经济/制度词 → 文言常见对应检索词。 */
    private val MODERN_TO_CLASSICAL: List<Pair<List<String>, List<String>>> = listOf(
        // 政治与职官
        listOf("皇帝", "君主", "帝王") to listOf("帝", "天子", "上", "皇帝", "陛下"),
        listOf("宰相", "丞相", "首辅") to listOf("相", "丞相", "宰相", "辅政", "执政", "尚书令"),
        listOf("改革", "变法", "新政") to listOf("变法", "改制", "更化", "新法", "厘革"),
        listOf("腐败", "贪污", "贪官") to listOf("贪", "赃", "贿", "聚敛", "蠹"),
        listOf("叛乱", "造反", "起义", "兵变") to listOf("反", "叛", "乱", "谋逆", "作乱", "举兵"),
        listOf("政变", "夺权", "篡位") to listOf("废立", "篡", "弑", "夺", "挟天子", "政变"),
        listOf("外交", "结盟", "和谈", "媾和") to listOf("盟", "和亲", "通好", "遣使", "媾和", "约"),
        listOf("禅让", "退位", "逊位") to listOf("禅", "逊位", "传位", "让国"),
        listOf("继位", "登基", "即位") to listOf("即位", "嗣位", "立", "践祚", "登极"),
        listOf("官僚", "官员", "朝廷", "政府") to listOf("朝", "百官", "有司", "卿", "大夫", "吏"),
        // 军事与战争
        listOf("战争", "战役", "打仗", "交战") to listOf("战", "伐", "征", "攻", "讨", "击"),
        listOf("军队", "士兵", "大军", "部队") to listOf("军", "师", "兵", "卒", "士", "骑"),
        listOf("将军", "将领", "统帅", "主帅") to listOf("将", "大将军", "帅", "都督", "元帅"),
        listOf("投降", "归降", "屈服") to listOf("降", "款", "纳款", "稽首", "归附"),
        listOf("撤退", "退兵", "逃跑") to listOf("退", "走", "引去", "遁", "班师"),
        listOf("胜利", "大胜", "击败", "打败") to listOf("胜", "破", "克", "捷", "败", "擒"),
        listOf("失败", "惨败", "战败") to listOf("败", "溃", "覆", "失利", "不利"),
        listOf("后勤", "粮草", "补给", "军饷") to listOf("粮", "饷", "漕", "转输", "刍粟", "飞刍"),
        listOf("围城", "攻城", "包围") to listOf("围", "攻", "守", "城", "绝道", "断粮"),
        // 经济与民生
        listOf("赋税", "税收", "征税", "税制") to listOf("赋", "税", "租", "庸", "调", "徭", "征"),
        listOf("土地", "田地", "农田", "兼并") to listOf("田", "井田", "均田", "兼并", "亩", "垦"),
        listOf("货币", "钱币", "通货", "银两") to listOf("钱", "币", "泉", "钞", "交子", "铸"),
        listOf("商业", "贸易", "商人", "市集") to listOf("商", "贾", "市", "榷", "互市", "盐铁"),
        listOf("饥荒", "旱灾", "灾荒", "救灾") to listOf("饥", "荒", "旱", "涝", "赈", "蠲免"),
        listOf("人口", "户籍", "户口") to listOf("户", "口", "丁", "籍", "编户"),
        // 法律、科举与礼制
        listOf("法律", "刑法", "法制", "审判") to listOf("法", "律", "令", "刑", "狱", "鞫"),
        listOf("惩罚", "处死", "处决", "斩首") to listOf("诛", "斩", "弃市", "戮", "赐死", "族"),
        listOf("科举", "考试", "选官", "举荐") to listOf("科", "举", "进士", "察举", "征辟", "试"),
        listOf("教育", "学校", "书院") to listOf("学", "太学", "国子监", "书院", "博士"),
        listOf("婚姻", "联姻", "娶妻") to listOf("婚", "聘", "纳", "嫁", "娶", "结亲"),
        listOf("去世", "死亡", "驾崩", "病逝") to listOf("崩", "薨", "卒", "死", "殁", "终"),
        listOf("流放", "贬官", "贬谪", "免职") to listOf("贬", "谪", "流", "徙", "罢", "免", "黜"),
        listOf("分封", "封爵", "封地", "封赏") to listOf("封", "爵", "侯", "王", "邑", "赏", "赐"),
    )

    private val NUMBER_PREFIX_REGEX = Regex("""^\s*(?:\d+[.\、\))\s]+|[-•·]\s*)""")
    private val LABEL_PREFIX_REGEX = Regex("""^(?:现代词|文言词|古今词|异名|异称|关键词|查询\d*)[：:]\s*""")

    fun isClassicalContext(
        activeProfileModality: BookModality,
        hasClassicalStackBlock: Boolean,
        decomposedBookType: String?,
        bookTitle: String,
        bookTags: Set<String>,
        sampleChapterTitles: List<String> = emptyList(),
    ): Boolean {
        if (activeProfileModality == BookModality.CLASSICAL_HISTORY) return true
        if (hasClassicalStackBlock) return true
        if (decomposedBookType.equals("history", ignoreCase = true)) return true
        if (bookTags.any { it.trim() in CLASSICAL_TAGS }) return true
        if (CLASSICAL_TITLE_KEYWORDS.any { bookTitle.contains(it) }) return true

        val chapterHits = sampleChapterTitles
            .take(30)
            .count { CLASSICAL_CHAPTER_REGEX.containsMatchIn(it) }
        return chapterHits >= 2
    }

    /**
     * 基于内置「古今词桥接」词表与世界书别名映射生成 0–2 条文言/异名检索扩展句。
     */
    fun bridgeLocalTerms(
        query: String,
        aliasMap: Map<String, List<String>> = emptyMap(),
    ): List<String> {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return emptyList()

        val result = mutableListOf<String>()

        // 1. 现代词 → 文言词桥接
        val classicalTokens = LinkedHashSet<String>()
        val matchedModernTerms = mutableListOf<String>()
        for ((modernList, classicalList) in MODERN_TO_CLASSICAL) {
            val hitModern = modernList.firstOrNull { trimmed.contains(it) }
            if (hitModern != null) {
                matchedModernTerms.add(hitModern)
                for (c in classicalList) {
                    if (classicalTokens.size >= 12) break
                    classicalTokens.add(c)
                }
            }
        }
        if (classicalTokens.isNotEmpty()) {
            // 尽量保留核心专名（例如“王安石”“官渡”）与文言检索词拼合
            var core = trimmed
            for (m in matchedModernTerms) core = core.replace(m, " ")
            core = core.replace(Regex("""[的了和与及在是之什么如何怎么为什么呢吗？?！!。，,、]+"""), " ")
                .trim()
                .replace(Regex("""\s+"""), " ")
            val bridged = if (core.isNotBlank()) {
                "$core ${classicalTokens.joinToString(" ")}"
            } else {
                classicalTokens.joinToString(" ")
            }
            if (bridged.isNotBlank() && bridged != trimmed) {
                result.add(bridged)
            }
        }

        // 2. 世界书异名/字号/官职桥接
        val loweredQuery = trimmed.lowercase()
        val extraAliases = LinkedHashSet<String>()
        for ((canonical, keys) in aliasMap) {
            val allTerms = (listOf(canonical) + keys)
                .map { it.trim() }
                .filter { it.length >= 2 }
                .distinct()
            if (allTerms.any { loweredQuery.contains(it.lowercase()) }) {
                allTerms.forEach { term ->
                    if (!loweredQuery.contains(term.lowercase()) && extraAliases.size < 8) {
                        extraAliases.add(term)
                    }
                }
            }
        }
        if (extraAliases.isNotEmpty()) {
            result.add("$trimmed ${extraAliases.joinToString(" ")}")
        }

        return result.distinct().take(2)
    }

    /** 合并原查询与本地古今词桥接结果，用于跳过 LLM 扩展时的轻量检索分支。 */
    fun augmentLocalQueries(
        query: String,
        aliasMap: Map<String, List<String>> = emptyMap(),
    ): List<String> {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return emptyList()
        return (listOf(trimmed) + bridgeLocalTerms(trimmed, aliasMap)).distinct().take(4)
    }

    /** 纯 Kotlin 解析 LLM 返回的扩展检索词（去除编号、项目符号与前缀标签）。 */
    fun parseExpandedQueries(
        rawOutput: String,
        fallbackQuery: String,
        maxQueries: Int = 4,
    ): List<String> {
        val safeMax = maxQueries.coerceAtLeast(1)
        val parsed = rawOutput.trim().lines()
            .map { line ->
                line.trim()
                    .replace(NUMBER_PREFIX_REGEX, "")
                    .replace(LABEL_PREFIX_REGEX, "")
                    .trim()
            }
            .filter { it.isNotBlank() }
            .distinct()
            .take(safeMax)
        return if (parsed.isEmpty()) listOf(fallbackQuery) else parsed
    }
}
