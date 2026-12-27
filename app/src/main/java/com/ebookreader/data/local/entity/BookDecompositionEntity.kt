package com.ebookreader.data.local.entity

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * AI 拆书结果（Room v25 起支持同一本书保存多份不同档位/定向视角的分析档案）。
 */
@Entity(
    tableName = "book_decomposition",
    indices = [
        Index(value = ["bookId"]),
        Index(value = ["bookId", "status", "updatedAt"]),
    ],
)
data class BookDecompositionEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val bookId: Long,
    val bookType: String,             // webnovel / history / stem / humanities / poetry / dictionary / general ...
    val modality: String = "narrative", // narrative / argument / concept_stem / discrete_ref / classical_history
    val tier: String,                 // compact / standard / deep
    val reportTitle: String = "",     // 报告名称（多报告切换栏展示）
    val focusPrompt: String = "",     // 读者定向视角/核心关注问题（空 = 全书通用报告）
    val focusPresetId: String = "",   // 可选 P0 模态预设 ID
    val outlineJson: String,          // 全书大纲（树结构 JSON，供 P2-b 导图直接渲染）
    val chapterSummariesJson: String, // 逐章梗概（JSON）
    val bookSummary: String,          // 全书总结 / 极速导读
    val charactersJson: String,       // 人物关系 / 核心概念索引表 / 思想家学派
    val timelineJson: String,         // 时间线 / 概念前置依赖图 / 论证逻辑
    val quotesJson: String,           // 金句 / 公式定律 / 关键史料（锚定原句池）
    val characterBiosJson: String,    // 人物小传 / 学者小传
    val worldSettingJson: String,     // 世界观与设定 / 知识框架 / 时代制度
    val chapterOverviewJson: String,  // 卷级综述 / 每章概述
    val extendedReadingJson: String,  // 拓展阅读
    val quotePoolJson: String = "[]", // Map 阶段打捞的真实原文池 JSON
    val verificationJson: String = "", // 零成本代码级事实校验报告 JSON
    val status: String,               // none / generating / done
    val updatedAt: Long,
)
