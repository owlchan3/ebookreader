package com.ebookreader.domain.model

/**
 * 预设 Prompt 所属业务分组。
 */
enum class PromptCategory(val key: String, val label: String, val code: String) {
    STACK_BLOCK("stack_block", "编排积木栈", "00"),
    SELECTION_ACTION("selection_action", "划词快捷动作", "01"),
    CHAT_ROLE("chat_role", "书内对话与检索", "02"),
    DECOMPOSE_TEMPLATE("decompose_template", "拆书与模态模板", "03"),
    AGENT_RULE("agent_rule", "书籍管理 Agent", "04"),
    ;

    companion object {
        fun fromKey(key: String): PromptCategory =
            entries.firstOrNull { it.key == key } ?: CHAT_ROLE
    }
}

/**
 * 书籍结构模态（用于按题材精准匹配默认分析/问答策略）。
 */
enum class BookModality(val key: String, val label: String) {
    ALL("all", "通用"),
    NARRATIVE("narrative", "长线叙事"),
    ARGUMENT("argument", "论证体系"),
    CONCEPT_STEM("concept_stem", "概念教材"),
    DISCRETE_REF("discrete_ref", "离散参考"),
    CLASSICAL_HISTORY("classical_history", "史料古籍"),
    ;

    companion object {
        fun fromKey(key: String): BookModality =
            entries.firstOrNull { it.key == key } ?: ALL
    }
}

/**
 * 统一管理的 Prompt 预设实体。
 */
data class PromptPreset(
    val id: String,
    val category: PromptCategory,
    val modality: BookModality = BookModality.ALL,
    val name: String,
    val description: String,
    val systemPrompt: String,
    val userPrompt: String,
    val isBuiltIn: Boolean,
    val isEnabled: Boolean = true,
    val sortOrder: Int = 0,
    val updatedAt: Long = 0L,
)

/**
 * 变量渲染后的双通道提示词。
 */
data class RenderedPrompt(
    val systemPrompt: String,
    val userPrompt: String,
)
