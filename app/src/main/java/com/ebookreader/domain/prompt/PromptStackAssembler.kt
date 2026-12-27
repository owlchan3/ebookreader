package com.ebookreader.domain.prompt

import com.ebookreader.domain.model.PromptPreset

/**
 * 静动分离拼装结果（专为 DeepSeek Context Caching 前缀缓存优化）：
 *
 * - [staticSystemPrompt]：固定前缀，包含全局立场 + 启用积木栈 + 蓝灯常驻世界书 + 静态书籍骨架；
 *   多轮追问间保持字节级一致，稳定吃满前缀缓存（约 1 折输入价）。
 * - [dynamicUserPrefix]：动态后缀（`@D` 底部注入），包含绿灯触发世界书 + 本轮 RAG 检索片段；
 *   仅在请求 API 时临时附加到最后一条 User 消息前，不污染落盘对话记录，也不破坏顶部缓存。
 */
data class AssembledPrompt(
    val staticSystemPrompt: String,
    val dynamicUserPrefix: String,
)

object PromptStackAssembler {

    fun assemble(
        globalStance: String,
        activeBlocks: List<PromptPreset>,
        matchedLore: MatchedLore,
        staticBookContext: String,
        dynamicRagContext: String,
        variables: Map<String, String> = emptyMap(),
    ): AssembledPrompt {
        val staticSb = StringBuilder()

        val renderedStance = PromptTemplateEngine.render(globalStance.trim(), variables)
        if (renderedStance.isNotBlank()) {
            staticSb.append(renderedStance)
        }

        for (block in activeBlocks) {
            val content = PromptTemplateEngine.render(block.systemPrompt.trim(), variables)
            if (content.isNotBlank()) {
                if (staticSb.isNotEmpty()) staticSb.append("\n\n")
                staticSb.append("【").append(block.name.trim()).append("】\n").append(content)
            }
        }

        if (matchedLore.constantBlock.isNotBlank()) {
            if (staticSb.isNotEmpty()) staticSb.append("\n\n")
            staticSb.append("━━━ 常驻世界书（核心设定） ━━━\n")
            staticSb.append(matchedLore.constantBlock)
        }

        val trimmedStaticBook = staticBookContext.trim()
        if (trimmedStaticBook.isNotBlank()) {
            if (staticSb.isNotEmpty()) staticSb.append("\n\n")
            staticSb.append(trimmedStaticBook)
        }

        val dynamicSb = StringBuilder()
        if (matchedLore.triggeredBlock.isNotBlank()) {
            dynamicSb.append("━━━ 本轮触发世界书（相关背景） ━━━\n")
            dynamicSb.append(matchedLore.triggeredBlock)
        }

        val trimmedDynamicRag = dynamicRagContext.trim()
        if (trimmedDynamicRag.isNotBlank()) {
            if (dynamicSb.isNotEmpty()) dynamicSb.append("\n\n")
            dynamicSb.append(trimmedDynamicRag)
        }

        return AssembledPrompt(
            staticSystemPrompt = staticSb.toString().trim(),
            dynamicUserPrefix = dynamicSb.toString().trim(),
        )
    }
}
