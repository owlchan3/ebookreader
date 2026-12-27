package com.ebookreader.domain.model

/** AI 拆书单份报告（一本书可并存多份不同档位/定向视角的分析档案）。 */
data class BookDecomposition(
    val id: Long = 0L,
    val bookId: Long,
    val bookType: String,                        // webnovel / stem / history / poetry / dictionary / ...
    val modality: String = BookModality.NARRATIVE.key, // 5 模态路由 key
    val tier: String,                            // compact (L1 极速导读) / standard (L2 经济标准) / deep (L2 深度全析)
    val reportTitle: String = "",                // 报告标题（多报告切换栏展示）
    val focusPrompt: String = "",                // 读者定向问题/关注视角（留空为全书标准报告）
    val focusPresetId: String = "",              // 可选绑定的 P0 模态预设 ID
    val outline: OutlineNode? = null,            // 全书大纲树（供 P2-b 折叠树/思维导图直接渲染）
    val chapters: List<DecomposedChapter> = emptyList(),
    val bookSummary: String = "",                // 全书总结（主旨 + 主线 / 导读）
    val characters: String = "",                 // 人物关系 / 核心概念索引表 / 思想家学派
    val timeline: String = "",                   // 时间线 / 概念前置依赖图 / 论证逻辑
    val quotes: String = "",                     // 金句 / 公式定律 / 关键史料（锚定原句池）
    val characterBios: String = "",              // 人物小传 / 学者小传 / 历史人物小传
    val worldSetting: String = "",               // 世界观与设定 / 知识框架 / 时代制度
    val chapterOverview: String = "",            // 卷级/阶段综述（或每章概述摘要）
    val extendedReading: String = "",            // 拓展阅读
    val quotePool: List<SalvagedQuote> = emptyList(), // Map 阶段打捞的真实原文池
    val verification: FactVerificationReport? = null, // 零成本代码级事实校验报告
    val status: String = "none",                 // none / generating / done
    val updatedAt: Long = 0L,
)

/** 单章拆书结果。 */
data class DecomposedChapter(
    val title: String,
    val summary: String,           // 梗概（或 L1 抽样导读要点）
    val events: String = "",       // 关键事件 / 核心命题 / 定理要点
    val characters: String = "",   // 出场人物 / 涉及概念与术语
    val charCount: Int = 0,        // 本章原文字数
    val chapterIndex: Int = -1,    // 0-based 原书章节顺序
)

/** 大纲树节点（全书 → 卷/部/部分 → 章）。 */
data class OutlineNode(
    val title: String,
    val summary: String = "",
    val children: List<OutlineNode> = emptyList(),
)

/** Map 阶段从正文中打捞的真实原句/公式/史料摘录。 */
data class SalvagedQuote(
    val chapterIndex: Int,
    val chapterTitle: String,
    val text: String,
    val category: String = "quote", // quote / formula / primary_source / verse
    val verified: Boolean = true,
)

/** 结构化实体-章节倒排账本条目（对应 Room 表 `chapter_entities`）。 */
data class ChapterEntityLedger(
    val id: Long = 0L,
    val decompositionId: Long,
    val bookId: Long,
    val chapterIndex: Int,
    val chapterTitle: String,
    val entityName: String,
    val entityType: String = "character", // character / concept / faction / formula / event / location / other
    val roleOrAction: String = "",
    val quoteSnippet: String = "",
)

/** 零成本本地代码级事实校验结果。 */
data class FactVerificationReport(
    val totalChapters: Int,
    val coveredChapters: Int,
    val ledgerEntityCount: Int,
    val totalQuotesSalvaged: Int,
    val verifiedQuoteCount: Int,
    val invalidChapterRefs: List<String> = emptyList(),
    val ungroundedEntities: List<String> = emptyList(),
    val warnings: List<String> = emptyList(),
)

/** 发起一次拆书/定向分析的请求参数。 */
data class DecomposeRequest(
    val bookType: String = "auto",
    val tier: String = "",              // 空字符串表示读取 ApiKeyManager.getDecomposeTier()
    val modalityOverride: BookModality? = null,
    val focusPrompt: String = "",
    val focusPresetId: String = "",
    val reportTitle: String = "",
    val forceFullMapForDiscrete: Boolean = false,
)
