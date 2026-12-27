package com.ebookreader.domain.prompt

/**
 * 纯 Kotlin 提示词模板渲染引擎（无 Android 依赖，便于 JVM 单测）。
 *
 * 采用单遍正则替换，防止变量值本身含有 `{{...}}` 时被二次展开造成递归注入。
 */
object PromptTemplateEngine {

    val STANDARD_VARIABLES: List<String> = listOf(
        "book_title",
        "author",
        "chapter_title",
        "selected_text",
        "user_goal",
    )

    private val PLACEHOLDER_REGEX = Regex("""\{\{\s*([a-zA-Z0-9_]+)\s*\}\}""")

    /**
     * 使用单遍替换渲染 `{{var_name}}` 占位符；未知占位符保持原样。
     */
    fun render(template: String, variables: Map<String, String>): String {
        if (template.isEmpty() || variables.isEmpty()) return template
        return PLACEHOLDER_REGEX.replace(template) { match ->
            val key = match.groupValues[1]
            variables[key] ?: match.value
        }
    }

    /**
     * 按出现顺序去重提取模板中的占位符变量名。
     */
    fun extractPlaceholders(template: String): List<String> {
        if (template.isEmpty()) return emptyList()
        val seen = LinkedHashSet<String>()
        PLACEHOLDER_REGEX.findAll(template).forEach { match ->
            seen.add(match.groupValues[1])
        }
        return seen.toList()
    }
}
