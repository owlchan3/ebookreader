package com.ebookreader.data.repository

import com.ebookreader.data.local.dao.PromptPresetDao
import com.ebookreader.data.local.dao.PromptProfileDao
import com.ebookreader.data.local.entity.PromptPresetEntity
import com.ebookreader.data.local.entity.PromptProfileEntity
import com.ebookreader.data.mapper.toEntity
import com.ebookreader.domain.model.BookModality
import com.ebookreader.domain.model.PromptCategory
import com.ebookreader.domain.model.PromptPreset
import com.ebookreader.domain.prompt.DefaultPromptPresets
import com.ebookreader.domain.prompt.DefaultPromptProfiles
import com.ebookreader.domain.prompt.PromptKeys
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PromptPresetRepositoryTest {

    private class FakePromptPresetDao : PromptPresetDao {
        private val store = LinkedHashMap<String, PromptPresetEntity>()
        private val state = MutableStateFlow<List<PromptPresetEntity>>(emptyList())

        private fun emit() {
            state.value = store.values.sortedWith(
                compareBy<PromptPresetEntity> { it.category }
                    .thenBy { it.sortOrder }
                    .thenByDescending { it.updatedAt }
            )
        }

        override fun observeAll(): Flow<List<PromptPresetEntity>> = state

        override suspend fun getAllOnce(): List<PromptPresetEntity> = state.value

        override suspend fun getById(id: String): PromptPresetEntity? = store[id]

        override suspend fun insertIgnoreAll(entities: List<PromptPresetEntity>) {
            entities.forEach { e ->
                if (!store.containsKey(e.id)) store[e.id] = e
            }
            emit()
        }

        override suspend fun upsert(entity: PromptPresetEntity) {
            store[entity.id] = entity
            emit()
        }

        override suspend fun upsertAll(entities: List<PromptPresetEntity>) {
            entities.forEach { store[it.id] = it }
            emit()
        }

        override suspend fun deleteById(id: String) {
            store.remove(id)
            emit()
        }
    }

    private class FakePromptProfileDao : PromptProfileDao {
        private val store = LinkedHashMap<String, PromptProfileEntity>()
        private val state = MutableStateFlow<List<PromptProfileEntity>>(emptyList())

        private fun emit() {
            state.value = store.values.sortedWith(
                compareBy<PromptProfileEntity> { it.sortOrder }.thenByDescending { it.updatedAt }
            )
        }

        override fun observeAll(): Flow<List<PromptProfileEntity>> = state
        override suspend fun getAllOnce(): List<PromptProfileEntity> = state.value
        override suspend fun getActive(): PromptProfileEntity? = store.values.firstOrNull { it.isActive }
        override suspend fun insertIgnoreAll(entities: List<PromptProfileEntity>) {
            entities.forEach { if (!store.containsKey(it.id)) store[it.id] = it }
            emit()
        }
        override suspend fun upsert(entity: PromptProfileEntity) {
            store[entity.id] = entity
            emit()
        }
        override suspend fun upsertAll(entities: List<PromptProfileEntity>) {
            entities.forEach { store[it.id] = it }
            emit()
        }
        override suspend fun clearActive() {
            store.keys.toList().forEach { k -> store[k] = store[k]!!.copy(isActive = false) }
            emit()
        }
        override suspend fun setActive(id: String, updatedAt: Long) {
            store[id]?.let { store[id] = it.copy(isActive = true, updatedAt = updatedAt) }
            emit()
        }
        override suspend fun deleteById(id: String) {
            store.remove(id)
            emit()
        }
    }

    @Test
    fun fullLifecycle_seedEditFallbackCustomAndRestoreAll() = runBlocking {
        val dao = FakePromptPresetDao()
        val profileDao = FakePromptProfileDao()
        val repo = PromptPresetRepositoryImpl(dao, profileDao)

        // 1. 首次观察自动幂等播种全部内置模板
        val initial = repo.observeAll().first()
        assertEquals(DefaultPromptPresets.ALL.size, initial.size)

        // 2. 修改内置模板后标记为已修改，且不能被删除
        val builtIn = repo.getById(PromptKeys.BOOK_DESCRIPTION_GENERATE)!!
        assertFalse(repo.isModifiedFromDefault(builtIn))

        val edited = builtIn.copy(
            systemPrompt = "自定义编辑提示词",
            userPrompt = "", // 模拟误清空非空默认 userPrompt
        )
        repo.savePreset(edited)
        val afterEdit = repo.getById(PromptKeys.BOOK_DESCRIPTION_GENERATE)!!
        assertTrue(repo.isModifiedFromDefault(afterEdit))

        // 3. 解析时：已改的 systemPrompt 生效；被误清空的内置 userPrompt 安全回退默认值
        val rendered = repo.resolveTemplate(
            PromptKeys.BOOK_DESCRIPTION_GENERATE,
            mapOf("sample" to "开篇内容"),
        )
        assertEquals("自定义编辑提示词", rendered.systemPrompt)
        assertEquals("以下是一本书前1000字的内容：\n\n开篇内容", rendered.userPrompt)

        // 尝试删除内置模板应被拒绝
        repo.deleteCustomPreset(PromptKeys.BOOK_DESCRIPTION_GENERATE)
        assertNotNull(repo.getById(PromptKeys.BOOK_DESCRIPTION_GENERATE))

        // 4. 新增自定义模板
        val custom = PromptPreset(
            id = "custom_test_1",
            category = PromptCategory.SELECTION_ACTION,
            modality = BookModality.CLASSICAL_HISTORY,
            name = "我的古籍注解",
            description = "自定义说明",
            systemPrompt = "系统",
            userPrompt = "注解：{{selected_text}}",
            isBuiltIn = false,
        )
        repo.savePreset(custom)
        assertEquals(DefaultPromptPresets.ALL.size + 1, repo.observeAll().first().size)

        // 5. 恢复全部内置默认：内置模板重置，自定义模板完整保留
        repo.restoreAllBuiltInDefaults()
        val restoredBuiltIn = repo.getById(PromptKeys.BOOK_DESCRIPTION_GENERATE)!!
        assertFalse(repo.isModifiedFromDefault(restoredBuiltIn))
        assertEquals(
            DefaultPromptPresets.findById(PromptKeys.BOOK_DESCRIPTION_GENERATE)!!.systemPrompt,
            restoredBuiltIn.systemPrompt,
        )
        assertNotNull(repo.getById("custom_test_1"))

        // 6. 自定义模板可正常删除
        repo.deleteCustomPreset("custom_test_1")
        assertNull(repo.getById("custom_test_1"))

        // 7. 全局前置立场与其他积木完全一致：默认开启、可自由关闭、再开启恢复
        assertTrue(repo.getGlobalStance().isNotBlank())
        repo.setStackBlockEnabledInActiveProfile(PromptKeys.STACK_GLOBAL_STANCE, false)
        assertEquals("", repo.getGlobalStance())
        assertFalse(repo.getActiveStackBlocks().any { it.id == PromptKeys.STACK_GLOBAL_STANCE })

        repo.setStackBlockEnabledInActiveProfile(PromptKeys.STACK_GLOBAL_STANCE, true)
        assertTrue(repo.getGlobalStance().isNotBlank())
        assertTrue(repo.getActiveStackBlocks().any { it.id == PromptKeys.STACK_GLOBAL_STANCE })

        // 8. 方案包切换与积木顺序调整
        assertEquals(DefaultPromptProfiles.DEFAULT_PROFILE_ID, repo.getActiveProfile().id)
        repo.activateProfile("profile_narrative")
        assertEquals("profile_narrative", repo.getActiveProfile().id)
        assertTrue(repo.getActiveStackBlocks().any { it.id == PromptKeys.STACK_LONG_ARC })
    }

    @Test
    fun v1ToV2Upgrade_updatesUnmodifiedStacksAndPreservesUserEdits() = runBlocking {
        val dao = FakePromptPresetDao()
        val profileDao = FakePromptProfileDao()
        // 模拟上一版真机库：sortOrder=1 的全局立场（用户改过）+ 未改过的证据护栏 + 缺全局立场的内置方案包
        dao.insertIgnoreAll(
            listOf(
                DefaultPromptPresets.findById(PromptKeys.STACK_GLOBAL_STANCE)!!.copy(
                    systemPrompt = "我自定义的全局立场",
                    sortOrder = 1,
                ).toEntity(),
                DefaultPromptPresets.findById(PromptKeys.STACK_EVIDENCE_GUARD)!!.copy(
                    systemPrompt = DefaultPromptPresets.LEGACY_V1_STACK_PROMPTS.getValue(PromptKeys.STACK_EVIDENCE_GUARD),
                ).toEntity(),
            )
        )
        profileDao.insertIgnoreAll(
            listOf(
                DefaultPromptProfiles.ALL.first().copy(
                    enabledBlockIds = listOf(PromptKeys.STACK_EVIDENCE_GUARD, PromptKeys.STACK_STYLE_CONCISE),
                    isActive = true,
                ).toEntity()
            )
        )

        val repo = PromptPresetRepositoryImpl(dao, profileDao)
        repo.ensureSeeded()

        // 用户改过的全局立场正文必须 100% 保留，sortOrder 更新为 5
        val stance = repo.getById(PromptKeys.STACK_GLOBAL_STANCE)!!
        assertEquals("我自定义的全局立场", stance.systemPrompt)
        assertEquals(5, stance.sortOrder)

        // 未改过的证据护栏自动升至新版精调文案
        val guard = repo.getById(PromptKeys.STACK_EVIDENCE_GUARD)!!
        assertEquals(
            DefaultPromptPresets.findById(PromptKeys.STACK_EVIDENCE_GUARD)!!.systemPrompt,
            guard.systemPrompt,
        )

        // 内置方案包首位自动补入全局立场
        assertEquals(PromptKeys.STACK_GLOBAL_STANCE, repo.getActiveProfile().enabledBlockIds.first())
    }
}
