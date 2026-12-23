package com.ebookreader.data.local.entity

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "prompt_presets",
    indices = [
        Index(value = ["category"]),
        Index(value = ["modality"]),
    ],
)
data class PromptPresetEntity(
    @PrimaryKey val id: String,
    val category: String,
    val modality: String,
    val name: String,
    val description: String,
    val systemPrompt: String,
    val userPrompt: String,
    val isBuiltIn: Boolean,
    val isEnabled: Boolean,
    val sortOrder: Int,
    val updatedAt: Long,
)
