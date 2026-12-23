package com.ebookreader.data.local.entity

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "lorebook_entries",
    indices = [
        Index(value = ["scopeType", "scopeId"]),
        Index(value = ["triggerMode"]),
    ],
)
data class LorebookEntryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val scopeType: String,
    val scopeId: String,
    val title: String,
    val keysText: String,
    val content: String,
    val triggerMode: String,
    val priority: Int,
    val isEnabled: Boolean,
    val source: String,
    val updatedAt: Long,
)
