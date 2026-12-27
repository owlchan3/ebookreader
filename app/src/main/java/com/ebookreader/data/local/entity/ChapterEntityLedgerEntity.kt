package com.ebookreader.data.local.entity

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * L2 结构化「实体-章节」倒排账本。
 *
 * 记录每份拆书档案在各章节中抽取的人物、势力、概念、公式、历史事件及简短原文片段，
 * 既支撑 P1 跨章节长线经历 1 次精准查询，也可复用于纪传体史书与理工教材概念溯源。
 */
@Entity(
    tableName = "chapter_entities",
    foreignKeys = [
        ForeignKey(
            entity = BookDecompositionEntity::class,
            parentColumns = ["id"],
            childColumns = ["decompositionId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [
        Index(value = ["bookId"]),
        Index(value = ["decompositionId"]),
        Index(value = ["bookId", "entityName"]),
        Index(value = ["decompositionId", "chapterIndex"]),
    ],
)
data class ChapterEntityLedgerEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val decompositionId: Long,
    val bookId: Long,
    val chapterIndex: Int,
    val chapterTitle: String,
    val entityName: String,
    val entityType: String,   // character / concept / faction / formula / event / location / other
    val roleOrAction: String, // 本章中该实体的行为、变化、定义或关键事件
    val quoteSnippet: String, // 可选的真实原文简短摘录
)
