package com.ebookreader.domain.repository

import com.ebookreader.domain.model.PromptPreset
import com.ebookreader.domain.model.PromptProfile
import com.ebookreader.domain.model.RenderedPrompt
import kotlinx.coroutines.flow.Flow

interface PromptPresetRepository {
    fun observeAll(): Flow<List<PromptPreset>>
    fun observeProfiles(): Flow<List<PromptProfile>>
    suspend fun ensureSeeded()
    suspend fun getById(id: String): PromptPreset?
    suspend fun resolveTemplate(id: String, variables: Map<String, String> = emptyMap()): RenderedPrompt
    suspend fun getGlobalStance(variables: Map<String, String> = emptyMap()): String
    suspend fun getActiveProfile(): PromptProfile
    suspend fun getActiveStackBlocks(): List<PromptPreset>
    suspend fun activateProfile(profileId: String)
    suspend fun saveProfile(profile: PromptProfile)
    suspend fun deleteCustomProfile(profileId: String)
    suspend fun setStackBlockEnabledInActiveProfile(blockId: String, enabled: Boolean)
    suspend fun moveStackBlockOrder(id: String, delta: Int)
    suspend fun savePreset(preset: PromptPreset)
    suspend fun setEnabled(id: String, enabled: Boolean)
    suspend fun deleteCustomPreset(id: String)
    suspend fun restoreBuiltInDefault(id: String)
    suspend fun restoreAllBuiltInDefaults()
    fun isModifiedFromDefault(preset: PromptPreset): Boolean
}
