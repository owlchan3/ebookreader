package com.ebookreader.domain.model

/**
 * 书籍世界书（Book Lorebook）作用域。
 */
enum class LoreScopeType(val key: String, val label: String) {
    GLOBAL("global", "全局"),
    TAG_SERIES("tag_series", "标签 / 系列"),
    BOOK("book", "单书专属"),
    ;

    companion object {
        fun fromKey(key: String): LoreScopeType =
            entries.firstOrNull { it.key == key } ?: BOOK
    }
}

/**
 * 世界书激活模式（对标酒馆 World Info 蓝灯/绿灯）。
 *
 * - [CONSTANT]（蓝灯）：每轮常驻固定在 System 静态前缀，保持 DeepSeek 前缀缓存常热；
 * - [KEYWORD]（绿灯）：仅在扫描文本命中 [LorebookEntry.keys] 时于底部 `@D` 动态注入，不破坏前缀缓存。
 */
enum class LoreTriggerMode(val key: String, val label: String) {
    CONSTANT("constant", "蓝灯 · 常驻"),
    KEYWORD("keyword", "绿灯 · 触发"),
    ;

    companion object {
        fun fromKey(key: String): LoreTriggerMode =
            entries.firstOrNull { it.key == key } ?: KEYWORD
    }
}

/**
 * 书籍世界书词条。
 */
data class LorebookEntry(
    val id: Long = 0L,
    val scopeType: LoreScopeType,
    val scopeId: String,
    val title: String,
    val keys: List<String>,
    val content: String,
    val triggerMode: LoreTriggerMode,
    val priority: Int = 50,
    val isEnabled: Boolean = true,
    val source: String = "manual",
    val updatedAt: Long = 0L,
)
