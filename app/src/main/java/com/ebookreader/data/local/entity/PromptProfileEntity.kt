package com.ebookreader.data.local.entity

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "prompt_profiles")
data class PromptProfileEntity(
    @PrimaryKey val id: String,
    val name: String,
    val description: String,
    val modality: String,
    val enabledBlockIdsJson: String,
    val isBuiltIn: Boolean,
    val isActive: Boolean,
    val sortOrder: Int,
    val updatedAt: Long,
)
