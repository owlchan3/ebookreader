package com.ebookreader.domain.prompt

import com.ebookreader.domain.model.LoreTriggerMode
import com.ebookreader.domain.model.LorebookEntry

/**
 * 世界书匹配与预算裁剪结果。
 *
 * @property constantEntries 命中的蓝灯常驻词条（按优先级降序）
 * @property triggeredEntries 命中的绿灯触发词条（按优先级降序）
 * @property constantBlock 拼装后的蓝灯文本块（置于 System 静态前缀）
 * @property triggeredBlock 拼装后的绿灯文本块（置于 User 底部 `@D` 动态区）
 * @property aliasMap 词条标题 → 关键词/别名列表（可直接供 P1-a 跨章实体追踪做别名归并）
 */
data class MatchedLore(
    val constantEntries: List<LorebookEntry> = emptyList(),
    val triggeredEntries: List<LorebookEntry> = emptyList(),
    val constantBlock: String = "",
    val triggeredBlock: String = "",
    val aliasMap: Map<String, List<String>> = emptyMap(),
)

/**
 * 纯 Kotlin 书籍世界书匹配器（无 Android 依赖，便于 JVM 单测）。
 */
object LorebookMatcher {

    private val KEY_SPLIT_REGEX = Regex("""[,，;；、\r\n]+""")

    /** 解析逗号/分号/顿号/换行分隔的触发词与别名列表，自动去空白去重。 */
    fun parseKeys(raw: String): List<String> {
        if (raw.isBlank()) return emptyList()
        return raw.split(KEY_SPLIT_REGEX)
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinct()
    }

    /** 将关键词列表格式化为紧凑展示/存储字符串。 */
    fun formatKeys(keys: List<String>): String =
        keys.map { it.trim() }.filter { it.isNotEmpty() }.distinct().joinToString("，")

    /** 从启用的世界书词条提取「词条标题 → 别名/触发词」映射，供 P1-a 跨章实体追踪复用。 */
    fun buildAliasMap(entries: List<LorebookEntry>): Map<String, List<String>> {
        val sorted = entries
            .filter { it.isEnabled && it.content.isNotBlank() }
            .sortedWith(
                compareByDescending<LorebookEntry> { it.priority }
                    .thenBy { it.id }
            )
        val aliasMap = LinkedHashMap<String, List<String>>()
        for (entry in sorted) {
            if (entry.title.isNotBlank() && entry.keys.isNotEmpty()) {
                aliasMap[entry.title] = entry.keys
            }
        }
        return aliasMap
    }

    /**
     * 执行蓝灯常驻 + 绿灯关键词触发匹配，并分别按字符预算和优先级裁剪。
     */
    fun match(
        entries: List<LorebookEntry>,
        scanText: String,
        constantBudgetChars: Int = 1500,
        triggeredBudgetChars: Int = 2500,
    ): MatchedLore {
        val enabled = entries.filter { it.isEnabled && it.content.isNotBlank() }
        if (enabled.isEmpty()) return MatchedLore()

        val sorted = enabled.sortedWith(
            compareByDescending<LorebookEntry> { it.priority }
                .thenBy { it.id }
        )

        val aliasMap = buildAliasMap(sorted)

        val constantList = mutableListOf<LorebookEntry>()
        val constantBuilder = StringBuilder()
        var constantUsed = 0

        val triggeredList = mutableListOf<LorebookEntry>()
        val triggeredBuilder = StringBuilder()
        var triggeredUsed = 0

        val loweredScan = scanText.lowercase()

        for (entry in sorted) {
            val formatted = formatEntry(entry)
            if (entry.triggerMode == LoreTriggerMode.CONSTANT) {
                if (constantBudgetChars > 0 && constantUsed + formatted.length <= constantBudgetChars) {
                    constantList.add(entry)
                    constantBuilder.append(formatted)
                    constantUsed += formatted.length
                }
            } else {
                val hit = loweredScan.isNotEmpty() && entry.keys.any { key ->
                    val k = key.trim().lowercase()
                    k.isNotEmpty() && loweredScan.contains(k)
                }
                if (hit && triggeredBudgetChars > 0 && triggeredUsed + formatted.length <= triggeredBudgetChars) {
                    triggeredList.add(entry)
                    triggeredBuilder.append(formatted)
                    triggeredUsed += formatted.length
                }
            }
        }

        return MatchedLore(
            constantEntries = constantList,
            triggeredEntries = triggeredList,
            constantBlock = constantBuilder.toString().trim(),
            triggeredBlock = triggeredBuilder.toString().trim(),
            aliasMap = aliasMap,
        )
    }

    private fun formatEntry(entry: LorebookEntry): String = buildString {
        append("· ")
        if (entry.title.isNotBlank()) {
            append("【").append(entry.title.trim()).append("】")
        }
        if (entry.keys.isNotEmpty()) {
            append("（别名/词：").append(entry.keys.take(5).joinToString("/")).append("）")
        }
        append("：").append(entry.content.trim()).append("\n")
    }
}
