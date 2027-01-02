package com.ebookreader.domain.prompt

import com.ebookreader.data.local.entity.BookDecompositionEntity
import com.ebookreader.domain.decompose.DecomposeJsonCodec
import com.ebookreader.domain.model.LoreScopeType
import com.ebookreader.domain.model.LoreTriggerMode
import com.ebookreader.domain.model.LorebookEntry

/**
 * 从已完成书籍分析的结果中零 Token 提取世界书词条（幂等，跳过已存在标题，支持提取括号内字号/别称作为多触发词）。
 */
object DecomposeLoreImporter {

    private const val MAX_WORLD_CHARS = 750
    private const val MAX_CHARACTER_ENTRIES = 28
    private const val MAX_ENTRY_CONTENT_CHARS = 420
    private const val WORLD_TITLE = "世界观与核心设定"

    private val ITEM_PREFIX_REGEX = Regex("""^\s*(?:[-*•·]|\d+[.、)])\s*""")
    private val NAME_SPLIT_REGEX = Regex(
        """^(?:\*\*|[*【\[])?\s*([^:：*】\]\n（(]{1,22})\s*(?:\*\*|[*】\]])?\s*(?:[（(]([^）)]{1,36})[）)])?\s*(?:\*\*)?\s*[:：\-—]\s*(.+)$"""
    )
    private val INLINE_MARKDOWN_CLEAN_REGEX = Regex("""\*{1,3}|`""")

    fun extractFromDecomposition(
        bookId: Long,
        entity: BookDecompositionEntity,
        existingTitles: Set<String>,
    ): List<LorebookEntry> {
        val result = mutableListOf<LorebookEntry>()
        val seenTitles = existingTitles.map { it.trim() }.toMutableSet()
        val now = System.currentTimeMillis()
        val scopeId = bookId.toString()

        // 1. 世界观与核心设定 → 蓝灯常驻（句界安全裁剪控制前缀体积）
        val worldSetting = INLINE_MARKDOWN_CLEAN_REGEX.replace(entity.worldSettingJson.trim(), "")
        if (worldSetting.isNotBlank() && seenTitles.add(WORLD_TITLE)) {
            result.add(
                LorebookEntry(
                    scopeType = LoreScopeType.BOOK,
                    scopeId = scopeId,
                    title = WORLD_TITLE,
                    keys = emptyList(),
                    content = DecomposeJsonCodec.smartClip(worldSetting, MAX_WORLD_CHARS),
                    triggerMode = LoreTriggerMode.CONSTANT,
                    priority = 70,
                    isEnabled = true,
                    source = "decompose",
                    updatedAt = now,
                )
            )
        }

        // 2. 主要人物与核心概念 → 绿灯多别名关键词触发
        val rawBios = entity.characterBiosJson.trim().ifBlank { entity.charactersJson.trim() }
        if (rawBios.isNotBlank()) {
            var added = 0
            val candidates = splitBioEntries(rawBios)
            for (cand in candidates) {
                if (added >= MAX_CHARACTER_ENTRIES) break
                val cleanName = INLINE_MARKDOWN_CLEAN_REGEX.replace(cand.name, "").trim()
                val cleanDesc = DecomposeJsonCodec.smartClip(
                    INLINE_MARKDOWN_CLEAN_REGEX.replace(cand.description, "").trim(),
                    MAX_ENTRY_CONTENT_CHARS,
                )
                if (cleanName.isEmpty() || cleanDesc.isEmpty()) continue
                if (!seenTitles.add(cleanName)) continue
                val triggerKeys = (listOf(cleanName) + cand.aliases)
                    .map { it.trim() }
                    .filter { it.length in 2..18 }
                    .distinct()
                    .ifEmpty { listOf(cleanName) }
                result.add(
                    LorebookEntry(
                        scopeType = LoreScopeType.BOOK,
                        scopeId = scopeId,
                        title = cleanName,
                        keys = triggerKeys,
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

    private data class BioCandidate(
        val name: String,
        val aliases: List<String>,
        val description: String,
    )

    private fun splitBioEntries(raw: String): List<BioCandidate> {
        val entries = mutableListOf<BioCandidate>()
        val lines = raw.lines()
        var currentName: String? = null
        var currentAliases: List<String> = emptyList()
        val currentBody = StringBuilder()

        fun flush() {
            val n = currentName
            if (!n.isNullOrBlank() && currentBody.isNotBlank()) {
                entries.add(BioCandidate(n, currentAliases, currentBody.toString().trim()))
            }
            currentName = null
            currentAliases = emptyList()
            currentBody.setLength(0)
        }

        for (line in lines) {
            val trimmed = line.trim()
            if (trimmed.startsWith("#") || trimmed.startsWith("|")) continue
            val cleaned = ITEM_PREFIX_REGEX.replace(trimmed, "").trim()
            if (cleaned.isEmpty()) continue
            val m = NAME_SPLIT_REGEX.find(cleaned)
            // 避免把小传子字段（如「底层执念：…」「跨章节完整轨迹：…」）误当成新人物
            val candidateTitle = m?.groupValues?.get(1)?.trim().orEmpty()
            val isSubFieldLabel = candidateTitle in SUB_FIELD_LABELS || candidateTitle.startsWith("【")
            if (m != null && !isSubFieldLabel && (line.trimStart().startsWith("-") || line.trimStart().startsWith("*") || line.trimStart().startsWith("**") || currentName == null)) {
                flush()
                currentName = candidateTitle
                val paren = m.groupValues[2].trim()
                currentAliases = parseAliasesFromParen(paren)
                currentBody.append(m.groupValues[3].trim())
            } else if (currentName != null) {
                if (currentBody.isNotEmpty()) currentBody.append(' ')
                currentBody.append(cleaned)
            }
        }
        flush()
        return entries
    }

    private fun parseAliasesFromParen(paren: String): List<String> {
        if (paren.isBlank()) return emptyList()
        return paren.split('/', '、', '，', ',', '·', ';', '；')
            .map { seg ->
                seg.trim()
                    .removePrefix("别名：").removePrefix("别名:")
                    .removePrefix("字").takeIf { s -> seg.startsWith("字") && s.length == 2 } ?: seg.trim()
            }
            .map { it.trim() }
            .filter { it.length in 2..12 && !it.contains("主角") && !it.contains("配角") && !it.contains("反派") }
    }

    private val SUB_FIELD_LABELS = setOf(
        "底层执念", "心理动因", "核心动机", "跨章节完整轨迹", "人物弧光", "历史评价",
        "直觉本质", "核心推导", "关键参数", "实战应用场景", "补充注释",
    )
}
