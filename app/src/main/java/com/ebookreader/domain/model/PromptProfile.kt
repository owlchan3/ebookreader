package com.ebookreader.domain.model

/**
 * 方案包（Profile）：把一组编排积木打包为可一键切换的阅读策略档位。
 *
 * 注意：全局前置立场块始终强制置顶且不可关闭，不包含在 [enabledBlockIds] 中。
 */
data class PromptProfile(
    val id: String,
    val name: String,
    val description: String,
    val modality: BookModality,
    val enabledBlockIds: List<String>,
    val isBuiltIn: Boolean,
    val isActive: Boolean,
    val sortOrder: Int = 0,
    val updatedAt: Long = 0L,
)
