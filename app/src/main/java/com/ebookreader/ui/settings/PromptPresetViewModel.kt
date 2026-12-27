package com.ebookreader.ui.settings

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.ebookreader.di.Injector
import com.ebookreader.domain.model.Book
import com.ebookreader.domain.model.BookModality
import com.ebookreader.domain.model.LoreScopeType
import com.ebookreader.domain.model.LoreTriggerMode
import com.ebookreader.domain.model.LorebookEntry
import com.ebookreader.domain.model.PromptCategory
import com.ebookreader.domain.model.PromptPreset
import com.ebookreader.domain.model.PromptProfile
import com.ebookreader.domain.model.Tag
import com.ebookreader.domain.prompt.PromptKeys
import com.ebookreader.domain.repository.LorebookRepository
import com.ebookreader.domain.repository.PromptPresetRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.util.UUID

enum class PromptCenterTab(val label: String) {
    STACK("编排栈"),
    LOREBOOK("世界书"),
    PIPELINE("高级管道"),
}

class PromptPresetViewModel(application: Application) : AndroidViewModel(application) {

    private val repository: PromptPresetRepository = Injector.promptPresetRepository()
    private val lorebookRepository: LorebookRepository = Injector.lorebookRepository()
    private val bookRepository = Injector.bookRepository()
    private val tagRepository = Injector.tagRepository()
    private val decompositionDao = Injector.appDatabase().bookDecompositionDao()

    val presets: StateFlow<List<PromptPreset>> = repository.observeAll()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val profiles: StateFlow<List<PromptProfile>> = repository.observeProfiles()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val lorebookEntries: StateFlow<List<LorebookEntry>> = lorebookRepository.observeAll()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val allBooks: StateFlow<List<Book>> = bookRepository.getAllBooks()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val allTags: StateFlow<List<Tag>> = tagRepository.getAllTags()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val _decomposedBookIds = MutableStateFlow<Set<Long>>(emptySet())
    val decomposedBookIds: StateFlow<Set<Long>> = _decomposedBookIds.asStateFlow()

    private val _selectedTab = MutableStateFlow(PromptCenterTab.STACK)
    val selectedTab: StateFlow<PromptCenterTab> = _selectedTab.asStateFlow()

    /** 高级管道 Tab 内选中的分组（不包含 STACK_BLOCK）。 */
    private val _selectedPipelineCategory = MutableStateFlow(PromptCategory.DECOMPOSE_TEMPLATE)
    val selectedPipelineCategory: StateFlow<PromptCategory> = _selectedPipelineCategory.asStateFlow()

    private val _selectedModality = MutableStateFlow<BookModality?>(null)
    val selectedModality: StateFlow<BookModality?> = _selectedModality.asStateFlow()

    /** 世界书 Tab 作用域筛选，`null` 表示全部。 */
    private val _selectedLoreScope = MutableStateFlow<LoreScopeType?>(null)
    val selectedLoreScope: StateFlow<LoreScopeType?> = _selectedLoreScope.asStateFlow()

    fun selectTab(tab: PromptCenterTab) {
        _selectedTab.value = tab
        if (tab == PromptCenterTab.LOREBOOK) {
            refreshDecomposedBookIds()
        }
    }

    fun selectPipelineCategory(category: PromptCategory) {
        _selectedPipelineCategory.value = category
        if (category != PromptCategory.DECOMPOSE_TEMPLATE) {
            _selectedModality.value = null
        }
    }

    fun selectModality(modality: BookModality?) {
        _selectedModality.value = modality
    }

    fun selectLoreScope(scope: LoreScopeType?) {
        _selectedLoreScope.value = scope
    }

    fun refreshDecomposedBookIds() {
        viewModelScope.launch {
            _decomposedBookIds.value = try {
                decompositionDao.getDoneBookIds().toSet()
            } catch (_: Exception) {
                emptySet()
            }
        }
    }

    // ── 编排栈与方案包 ──

    fun activateProfile(profileId: String) {
        viewModelScope.launch { repository.activateProfile(profileId) }
    }

    fun setStackBlockEnabledInActiveProfile(blockId: String, enabled: Boolean) {
        viewModelScope.launch { repository.setStackBlockEnabledInActiveProfile(blockId, enabled) }
    }

    fun moveStackBlockOrder(id: String, delta: Int) {
        viewModelScope.launch { repository.moveStackBlockOrder(id, delta) }
    }

    fun isModified(preset: PromptPreset): Boolean = repository.isModifiedFromDefault(preset)

    fun savePreset(preset: PromptPreset) {
        viewModelScope.launch { repository.savePreset(preset) }
    }

    fun createCustomPreset(
        category: PromptCategory,
        modality: BookModality,
        name: String,
        description: String,
        systemPrompt: String,
        userPrompt: String,
    ) {
        val trimmedName = name.trim()
        if (trimmedName.isEmpty()) return
        val newPreset = PromptPreset(
            id = "custom_${UUID.randomUUID().toString().replace("-", "").take(12)}",
            category = category,
            modality = modality,
            name = trimmedName,
            description = description.trim(),
            systemPrompt = systemPrompt,
            userPrompt = userPrompt,
            isBuiltIn = false,
            isEnabled = true,
            sortOrder = 500,
            updatedAt = System.currentTimeMillis(),
        )
        viewModelScope.launch {
            repository.savePreset(newPreset)
            if (category == PromptCategory.STACK_BLOCK) {
                repository.setStackBlockEnabledInActiveProfile(newPreset.id, true)
            }
        }
    }

    fun toggleEnabled(preset: PromptPreset, enabled: Boolean) {
        viewModelScope.launch { repository.setEnabled(preset.id, enabled) }
    }

    fun deleteCustomPreset(id: String) {
        viewModelScope.launch { repository.deleteCustomPreset(id) }
    }

    fun restoreDefault(id: String) {
        viewModelScope.launch { repository.restoreBuiltInDefault(id) }
    }

    fun restoreAllDefaults() {
        viewModelScope.launch { repository.restoreAllBuiltInDefaults() }
    }

    // ── 书籍世界书 ──

    fun saveLoreEntry(entry: LorebookEntry) {
        if (entry.title.isBlank() || entry.content.isBlank()) return
        viewModelScope.launch { lorebookRepository.saveEntry(entry) }
    }

    fun setLoreEnabled(id: Long, enabled: Boolean) {
        viewModelScope.launch { lorebookRepository.setEnabled(id, enabled) }
    }

    fun toggleLoreTriggerMode(entry: LorebookEntry) {
        val next = if (entry.triggerMode == LoreTriggerMode.CONSTANT) {
            LoreTriggerMode.KEYWORD
        } else {
            LoreTriggerMode.CONSTANT
        }
        viewModelScope.launch { lorebookRepository.setTriggerMode(entry.id, next) }
    }

    fun deleteLoreEntry(id: Long) {
        viewModelScope.launch { lorebookRepository.deleteEntry(id) }
    }

    fun importLoreFromDecomposition(bookId: Long, onResult: (Int) -> Unit) {
        viewModelScope.launch {
            val entity = try {
                decompositionDao.getByBookId(bookId)
            } catch (_: Exception) {
                null
            }
            if (entity == null || entity.status != "done") {
                onResult(0)
                return@launch
            }
            val count = lorebookRepository.importFromDecomposition(bookId, entity)
            onResult(count)
        }
    }
}
