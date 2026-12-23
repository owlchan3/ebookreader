package com.ebookreader.domain.decompose

import com.ebookreader.domain.model.ChapterEntityLedger
import com.ebookreader.domain.model.DecomposedChapter
import com.ebookreader.domain.model.FactVerificationReport
import com.ebookreader.domain.model.SalvagedQuote

/**
 * 零成本本地代码级事实校验器（纯 Kotlin，0 Token）。
 *
 * 在 Map 完成与 Reduce 完成两个节点做确定性本地核验：
 * 1. **原句池真实性校验**：逐条校验 Map 打捞的 `SalvagedQuote` 是否真正在对应章节正文中出现，
 *    过滤掉 LLM 幻觉改写的假原句，再送给 Reduce；
 * 2. **章节引用越界校验**：扫描总览/时间线/各模块中的 `第N章` / `第N回` / `Ch.N`，标出超出全书实际章数的幻觉引用；
 * 3. **核心实体存在性校验**：抽检 L2 `chapter_entities` 中的高频实体是否真正在本地原书文本/标题中出现。
 */
object DecomposeFactVerifier {

    private val CHAPTER_NUM_REGEX = Regex("""(?:第\s*(\d{1,5})\s*[章回节篇]|Ch\.?\s*(\d{1,5}))""", RegexOption.IGNORE_CASE)
    private val PUNCT_AND_SPACE_REGEX = Regex("""[\s\p{P}\p{S}“”‘’「」『』《》【】（）()—…·、，。！？；：.,!?;:'"「」]+""")

    /**
     * 核验 Map 阶段打捞的原句池是否真实存在于对应章节正文中（容忍标点与空白细微差异）。
     */
    fun verifyQuotePool(
        quotes: List<SalvagedQuote>,
        chapterTextByIndex: Map<Int, String>,
    ): List<SalvagedQuote> {
        if (quotes.isEmpty()) return emptyList()
        val normalizedCache = HashMap<Int, String>()
        return quotes.map { q ->
            val rawChapter = chapterTextByIndex[q.chapterIndex]
            if (rawChapter.isNullOrBlank()) {
                q.copy(verified = false)
            } else {
                val normChapter = normalizedCache.getOrPut(q.chapterIndex) { normalizeForMatch(rawChapter) }
                val normQuote = normalizeForMatch(q.text)
                val ok = normQuote.length >= 6 && (
                    normChapter.contains(normQuote) ||
                        // 若原句很长，允许核心连续子串（中间 70% 或前 18 字）命中，容忍省略号截断
                        (normQuote.length >= 20 && normChapter.contains(normQuote.take(18)))
                    )
                q.copy(verified = ok)
            }
        }
    }

    /**
     * 对整份拆书报告执行零成本代码级事实核验。
     */
    fun verifyReport(
        totalBookChapters: Int,
        realChapterTitles: List<String>,
        decomposedChapters: List<DecomposedChapter>,
        generatedTexts: List<String>,
        ledgerEntries: List<ChapterEntityLedger>,
        quotePool: List<SalvagedQuote>,
        corpusSampleForEntityCheck: String,
    ): FactVerificationReport {
        val warnings = mutableListOf<String>()

        // 1. 章节引用越界检查
        val invalidRefs = LinkedHashSet<String>()
        val maxAllowedChapter = maxOf(totalBookChapters, realChapterTitles.size)
        if (maxAllowedChapter > 0) {
            for (text in generatedTexts) {
                if (text.isBlank()) continue
                CHAPTER_NUM_REGEX.findAll(text).forEach { m ->
                    val numStr = m.groupValues[1].ifEmpty { m.groupValues[2] }
                    val num = numStr.toIntOrNull() ?: return@forEach
                    if (num <= 0 || num > maxAllowedChapter) {
                        invalidRefs.add(m.value.trim())
                    }
                }
            }
        }
        if (invalidRefs.isNotEmpty()) {
            warnings.add("检测到 ${invalidRefs.size} 处疑似越界章节引用（全书共 $maxAllowedChapter 章）：${invalidRefs.take(5).joinToString("、")}")
        }

        // 2. 高频实体本地文本存在性检查（仅在提供了本地语料样本时检查）
        val ungrounded = mutableListOf<String>()
        if (corpusSampleForEntityCheck.isNotBlank() && ledgerEntries.isNotEmpty()) {
            val topEntities = ledgerEntries.groupBy { it.entityName }
                .entries
                .sortedByDescending { it.value.size }
                .take(30)
                .map { it.key }
            val loweredCorpus = corpusSampleForEntityCheck.lowercase()
            val titlesJoined = realChapterTitles.joinToString("\n").lowercase()
            for (name in topEntities) {
                val needle = name.trim().lowercase()
                if (needle.length < 2) continue
                // 允许带括号别称如 "韩立（韩老魔）" 拆主名核验
                val primaryName = needle.substringBefore('（').substringBefore('(').trim()
                if (primaryName.length < 2) continue
                if (!loweredCorpus.contains(primaryName) && !titlesJoined.contains(primaryName)) {
                    ungrounded.add(name)
                }
            }
        }
        if (ungrounded.isNotEmpty()) {
            warnings.add("有 ${ungrounded.size} 个高频抽取实体未在抽检正文中精确出现：${ungrounded.take(5).joinToString("、")}")
        }

        // 3. 原句池核验统计
        val verifiedQuotes = quotePool.count { it.verified }
        val rejectedQuotes = quotePool.size - verifiedQuotes
        if (rejectedQuotes > 0 && quotePool.isNotEmpty()) {
            warnings.add("原句池已自动剔除 $rejectedQuotes 条未在源章节逐字命中的候选句（保留 $verifiedQuotes 条实证原句）")
        }

        val covered = decomposedChapters.count { it.summary.isNotBlank() && it.summary != "（生成失败）" }
        return FactVerificationReport(
            totalChapters = totalBookChapters,
            coveredChapters = covered,
            ledgerEntityCount = ledgerEntries.size,
            totalQuotesSalvaged = quotePool.size,
            verifiedQuoteCount = verifiedQuotes,
            invalidChapterRefs = invalidRefs.take(10),
            ungroundedEntities = ungrounded.take(10),
            warnings = warnings,
        )
    }

    internal fun normalizeForMatch(text: String): String =
        PUNCT_AND_SPACE_REGEX.replace(text, "").lowercase()
}
