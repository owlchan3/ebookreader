package com.ebookreader.data.repository

import com.ebookreader.data.local.dao.PromptPresetDao
import com.ebookreader.data.local.dao.PromptProfileDao
import com.ebookreader.data.mapper.toDomain
import com.ebookreader.data.mapper.toEntity
import com.ebookreader.domain.model.PromptCategory
import com.ebookreader.domain.model.PromptPreset
import com.ebookreader.domain.model.PromptProfile
import com.ebookreader.domain.model.RenderedPrompt
import com.ebookreader.domain.prompt.DefaultPromptPresets
import com.ebookreader.domain.prompt.DefaultPromptProfiles
import com.ebookreader.domain.prompt.PromptKeys
import com.ebookreader.domain.prompt.PromptTemplateEngine
import com.ebookreader.domain.repository.PromptPresetRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

class PromptPresetRepositoryImpl(
    private val dao: PromptPresetDao,
    private val profileDao: PromptProfileDao? = null,
) : PromptPresetRepository {

    private val seedMutex = Mutex()
    @Volatile
    private var seeded = false

    override fun observeAll(): Flow<List<PromptPreset>> =
        dao.observeAll()
            .onStart { ensureSeeded() }
            .map { list -> list.map { it.toDomain() } }

    override fun observeProfiles(): Flow<List<PromptProfile>> =
        (profileDao?.observeAll() ?: kotlinx.coroutines.flow.flowOf(emptyList()))
            .onStart { ensureSeeded() }
            .map { list ->
                if (list.isEmpty()) DefaultPromptProfiles.ALL
                else list.map { it.toDomain() }
            }

    override suspend fun ensureSeeded() {
        if (seeded) return
        seedMutex.withLock {
            if (seeded) return
            val now = System.currentTimeMillis()
            val seeds = DefaultPromptPresets.ALL.map { preset ->
                preset.copy(updatedAt = now).toEntity()
            }
            dao.insertIgnoreAll(seeds)
            profileDao?.let { pDao ->
                val profileSeeds = DefaultPromptProfiles.ALL.map { profile ->
                    profile.copy(updatedAt = now).toEntity()
                }
                pDao.insertIgnoreAll(profileSeeds)
                if (pDao.getActive() == null) {
                    pDao.setActive(DefaultPromptProfiles.DEFAULT_PROFILE_ID, now)
                }
            }
            // 一次性无损升级：把上一版草稿（sortOrder == 1 且用户未修改过）的积木平滑升至新版精调文案，
            // 并把「全局前置立场」补入 5 套内置方案包首位（之后可自由开关与调序）。
            val existingStance = dao.getById(PromptKeys.STACK_GLOBAL_STANCE)
            if (existingStance != null && existingStance.sortOrder == 1) {
                val updates = mutableListOf<com.ebookreader.data.local.entity.PromptPresetEntity>()
                for ((id, legacyText) in DefaultPromptPresets.LEGACY_V1_STACK_PROMPTS) {
                    val cur = dao.getById(id) ?: continue
                    val defaultNew = DefaultPromptPresets.findById(id) ?: continue
                    val isUnmodified = cur.systemPrompt.isBlank() || cur.systemPrompt == legacyText
                    if (isUnmodified) {
                        updates.add(
                            cur.copy(
                                name = defaultNew.name,
                                description = defaultNew.description,
                                systemPrompt = defaultNew.systemPrompt,
                                sortOrder = if (id == PromptKeys.STACK_GLOBAL_STANCE) defaultNew.sortOrder else cur.sortOrder,
                                updatedAt = now,
                            )
                        )
                    } else if (id == PromptKeys.STACK_GLOBAL_STANCE) {
                        // 用户已改过全局立场正文：100% 保留正文，仅更新 sortOrder 标记已迁移
                        updates.add(
                            cur.copy(
                                name = defaultNew.name,
                                description = defaultNew.description,
                                sortOrder = defaultNew.sortOrder,
                                updatedAt = now,
                            )
                        )
                    }
                }
                if (updates.isNotEmpty()) {
                    dao.upsertAll(updates)
                }
                profileDao?.let { pDao ->
                    val migratedProfiles = pDao.getAllOnce().mapNotNull { entity ->
                        val domain = entity.toDomain()
                        if (domain.isBuiltIn && PromptKeys.STACK_GLOBAL_STANCE !in domain.enabledBlockIds) {
                            domain.copy(
                                enabledBlockIds = listOf(PromptKeys.STACK_GLOBAL_STANCE) + domain.enabledBlockIds,
                                updatedAt = now,
                            ).toEntity()
                        } else {
                            null
                        }
                    }
                    if (migratedProfiles.isNotEmpty()) {
                        pDao.upsertAll(migratedProfiles)
                    }
                }
            }
            seeded = true
        }
    }

    override suspend fun getById(id: String): PromptPreset? {
        ensureSeeded()
        return dao.getById(id)?.toDomain()
    }

    override suspend fun resolveTemplate(
        id: String,
        variables: Map<String, String>,
    ): RenderedPrompt {
        ensureSeeded()
        val stored = dao.getById(id)?.toDomain()
        val builtIn = DefaultPromptPresets.findById(id)

        // 若用户将原本非空的内置字段清空或记录缺失，安全回退到内置默认值，防止空提示词破坏流程
        val rawSystem = when {
            stored == null -> builtIn?.systemPrompt.orEmpty()
            builtIn != null && builtIn.systemPrompt.isNotBlank() && stored.systemPrompt.isBlank() -> builtIn.systemPrompt
            else -> stored.systemPrompt
        }
        val rawUser = when {
            stored == null -> builtIn?.userPrompt.orEmpty()
            builtIn != null && builtIn.userPrompt.isNotBlank() && stored.userPrompt.isBlank() -> builtIn.userPrompt
            else -> stored.userPrompt
        }

        return RenderedPrompt(
            systemPrompt = PromptTemplateEngine.render(rawSystem, variables),
            userPrompt = PromptTemplateEngine.render(rawUser, variables),
        )
    }

    override suspend fun getGlobalStance(variables: Map<String, String>): String {
        ensureSeeded()
        val active = getActiveProfile()
        if (PromptKeys.STACK_GLOBAL_STANCE !in active.enabledBlockIds) return ""
        val stored = dao.getById(PromptKeys.STACK_GLOBAL_STANCE)
        if (stored != null && !stored.isEnabled) return ""
        return resolveTemplate(PromptKeys.STACK_GLOBAL_STANCE, variables).systemPrompt
    }

    override suspend fun getActiveProfile(): PromptProfile {
        ensureSeeded()
        return profileDao?.getActive()?.toDomain()
            ?: DefaultPromptProfiles.findById(DefaultPromptProfiles.DEFAULT_PROFILE_ID)
            ?: DefaultPromptProfiles.ALL.first()
    }

    override suspend fun getActiveStackBlocks(): List<PromptPreset> {
        ensureSeeded()
        val profile = getActiveProfile()
        val enabledIds = profile.enabledBlockIds.toSet()
        return dao.getAllOnce()
            .map { it.toDomain() }
            .filter { preset ->
                preset.category == PromptCategory.STACK_BLOCK &&
                    preset.id in enabledIds &&
                    preset.systemPrompt.isNotBlank()
            }
            .sortedBy { it.sortOrder }
    }

    override suspend fun activateProfile(profileId: String) {
        ensureSeeded()
        val pDao = profileDao ?: return
        val now = System.currentTimeMillis()
        pDao.clearActive()
        pDao.setActive(profileId, now)
    }

    override suspend fun saveProfile(profile: PromptProfile) {
        ensureSeeded()
        val pDao = profileDao ?: return
        val sanitized = profile.copy(
            name = profile.name.trim(),
            description = profile.description.trim(),
            enabledBlockIds = profile.enabledBlockIds.distinct(),
            updatedAt = System.currentTimeMillis(),
        )
        pDao.upsert(sanitized.toEntity())
    }

    override suspend fun deleteCustomProfile(profileId: String) {
        ensureSeeded()
        val pDao = profileDao ?: return
        val target = pDao.getAllOnce().firstOrNull { it.id == profileId } ?: return
        if (target.isBuiltIn) return
        val wasActive = target.isActive
        pDao.deleteById(profileId)
        if (wasActive) {
            pDao.setActive(DefaultPromptProfiles.DEFAULT_PROFILE_ID, System.currentTimeMillis())
        }
    }

    override suspend fun setStackBlockEnabledInActiveProfile(blockId: String, enabled: Boolean) {
        ensureSeeded()
        val active = getActiveProfile()
        val nextIds = active.enabledBlockIds.toMutableList()
        if (enabled) {
            if (blockId !in nextIds) nextIds.add(blockId)
        } else {
            nextIds.removeAll { it == blockId }
        }
        saveProfile(active.copy(enabledBlockIds = nextIds))
    }

    override suspend fun moveStackBlockOrder(id: String, delta: Int) {
        if (delta == 0) return
        ensureSeeded()
        val blocks = dao.getAllOnce()
            .filter { it.category == PromptCategory.STACK_BLOCK.key }
            .sortedBy { it.sortOrder }
            .toMutableList()
        val idx = blocks.indexOfFirst { it.id == id }
        if (idx < 0) return
        val targetIdx = (idx + delta).coerceIn(0, blocks.lastIndex)
        if (targetIdx == idx) return

        val item = blocks.removeAt(idx)
        blocks.add(targetIdx, item)
        val now = System.currentTimeMillis()
        val reordered = blocks.mapIndexed { order, entity ->
            entity.copy(sortOrder = (order + 1) * 10, updatedAt = now)
        }
        dao.upsertAll(reordered)
    }

    override suspend fun savePreset(preset: PromptPreset) {
        ensureSeeded()
        val sanitized = preset.copy(
            name = preset.name.trim(),
            description = preset.description.trim(),
            updatedAt = System.currentTimeMillis(),
        )
        dao.upsert(sanitized.toEntity())
    }

    override suspend fun setEnabled(id: String, enabled: Boolean) {
        ensureSeeded()
        val current = dao.getById(id) ?: return
        dao.upsert(current.copy(isEnabled = enabled, updatedAt = System.currentTimeMillis()))
    }

    override suspend fun deleteCustomPreset(id: String) {
        ensureSeeded()
        val current = dao.getById(id) ?: return
        if (current.isBuiltIn) return
        dao.deleteById(id)
    }

    override suspend fun restoreBuiltInDefault(id: String) {
        ensureSeeded()
        val builtIn = DefaultPromptPresets.findById(id) ?: return
        dao.upsert(builtIn.copy(updatedAt = System.currentTimeMillis()).toEntity())
    }

    override suspend fun restoreAllBuiltInDefaults() {
        ensureSeeded()
        val now = System.currentTimeMillis()
        dao.upsertAll(DefaultPromptPresets.ALL.map { it.copy(updatedAt = now).toEntity() })
        profileDao?.let { pDao ->
            pDao.clearActive()
            pDao.upsertAll(DefaultPromptProfiles.ALL.map { it.copy(updatedAt = now).toEntity() })
        }
    }

    override fun isModifiedFromDefault(preset: PromptPreset): Boolean {
        if (!preset.isBuiltIn) return false
        val default = DefaultPromptPresets.findById(preset.id) ?: return false
        return preset.name != default.name ||
            preset.description != default.description ||
            preset.modality != default.modality ||
            preset.systemPrompt != default.systemPrompt ||
            preset.userPrompt != default.userPrompt
    }
}
