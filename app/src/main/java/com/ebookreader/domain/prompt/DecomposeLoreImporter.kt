package com.ebookreader.domain.prompt

import com.ebookreader.data.local.entity.BookDecompositionEntity
import com.ebookreader.domain.model.LoreScopeType
import com.ebookreader.domain.model.LoreTriggerMode
import com.ebookreader.domain.model.LorebookEntry

/**
 * 从已完成 AI 拆书的结果中零 Token 提取世界书词条（幂等，跳过已存在标题）。
 */
object DecomposeLoreImporter {

    private const val MAX_WORLD_CHARS = 500
    private const val MAX_CHARACTER_ENTRIES = 20
    private const val MAX_ENTRY_CONTENT_CHARS = 240
    private const val WORLD_TITLE = "世界观与核心设定"

    private val ITEM_PREFIX_REGEX = Regex("""^\s*(?:[-*•·]|\d+[.、)])\s*""")
    private val NAME_SPLIT_REGEX = Regex("""^(?:\*\*|[*【\[])?\s*([^:：*】\]\n（(]{1,18})\s*(?:\*\*|[*】\]])?\s*(?:[（(][^）)]{0,24}[）)])?\s*[:：\-—]\s*(.+)$""")

    fun extractFromDecomposition(
        bookId: Long,
        entity: BookDecompositionEntity,
        existingTitles: Set<String>,
    ): List<LorebookEntry> {
        val result = mutableListOf<LorebookEntry>()
        val seenTitles = existingTitles.map { it.trim() }.toMutableSet()
        val now = System.currentTimeMillis()
        val scopeId = bookId.toString()

        // 1. 世界观与核心设定 → 蓝灯常驻（压缩至 500 字以内控制缓存前缀体积）
        val worldSetting = entity.worldSettingJson.trim()
        if (worldSetting.isNotBlank() && seenTitles.add(WORLD_TITLE)) {
            result.add(
                LorebookEntry(
                    scopeType = LoreScopeType.BOOK,
                    scopeId = scopeId,
                    title = WORLD_TITLE,
                    keys = emptyList(),
                    content = worldSetting.take(MAX_WORLD_CHARS),
                    triggerMode = LoreTriggerMode.CONSTANT,
                    priority = 70,
                    isEnabled = true,
                    source = "decompose",
                    updatedAt = now,
                )
            )
        }

        // 2. 人物小传 / 人物关系 → 绿灯关键词触发（仅在提问或原文提及该人物时注入）
        val rawBios = entity.characterBiosJson.trim().ifBlank { entity.charactersJson.trim() }
        if (rawBios.isNotBlank()) {
            var added = 0
            val candidates = splitBioEntries(rawBios)
            for ((name, desc) in candidates) {
                if (added >= MAX_CHARACTER_ENTRIES) break
                val cleanName = name.trim()
                val cleanDesc = desc.trim().take(MAX_ENTRY_CONTENT_CHARS)
                if (cleanName.isEmpty() || cleanDesc.isEmpty()) continue
                if (!seenTitles.add(cleanName)) continue
                result.add(
                    LorebookEntry(
                        scopeType = LoreScopeType.BOOK,
                        scopeId = scopeId,
                        title = cleanName,
                        keys = listOf(cleanName),
                        content = cleanDesc,
                        triggerMode = LoreTriggerMode.KEYWORD,
                        priority = 60,
                        isEnabled = true,
                        source = "decompose",
                        updatedAt = now,
                    )
                )
                added++
            }
        }

        return result
    }

    private fun splitBioEntries(raw: String): List<Pair<String, String>> {
        val entries = mutableListOf<Pair<String, String>>()
        // 优先按行解析「人物名：简介」或「- **人物名**：简介」
        val lines = raw.lines()
        var currentName: String? = null
        val currentBody = StringBuilder()

        fun flush() {
            val n = currentName
            if (!n.isNullOrBlank() && currentBody.isNotBlank()) {
                entries.add(n to currentBody.toString().trim())
            }
            currentName = null
            currentBody.setLength(0)
        }

        for (line in lines) {
            val cleaned = ITEM_PREFIX_REGEX.replace(line, "").trim()
            if (cleaned.isEmpty()) continue
            val m = NAME_SPLIT_REGEX.find(cleaned)
            if (m != null) {
                flush()
                currentName = m.groupValues[1].trim()
                currentBody.append(m.groupValues[2].trim())
            } else if (currentName != null) {
                if (currentBody.isNotEmpty()) currentBody.append(' ')
                currentBody.append(cleaned)
            }
        }
        flush()
        return entries
    }
}
