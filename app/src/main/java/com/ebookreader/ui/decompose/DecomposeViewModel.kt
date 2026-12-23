package com.ebookreader.ui.decompose

import android.app.Application
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.ebookreader.di.Injector
import com.ebookreader.domain.decompose.BookModalityRouter
import com.ebookreader.domain.model.BookModality
import com.ebookreader.domain.model.DecomposeRequest
import com.ebookreader.domain.model.PromptCategory
import com.ebookreader.domain.model.PromptPreset
import com.ebookreader.domain.prompt.PromptKeys
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** 拆书 ViewModel：转发到进程级 [DecomposeEngine]，管理启动配置、P0 模态预设芯片、多报告切换与前台服务。 */
class DecomposeViewModel(application: Application) : AndroidViewModel(application) {

    private val promptPresetRepository = Injector.promptPresetRepository()
    private val bookRepository = Injector.bookRepository()

    val state: StateFlow<DecomposeState> = DecomposeEngine.state

    private val _bookTitle = MutableStateFlow("")
    val bookTitle: StateFlow<String> = _bookTitle.asStateFlow()

    private val _bookAuthor = MutableStateFlow("")
    val bookAuthor: StateFlow<String> = _bookAuthor.asStateFlow()

    private val _detectedModality = MutableStateFlow(BookModality.NARRATIVE)
    val detectedModality: StateFlow<BookModality> = _detectedModality.asStateFlow()

    private val _modalityPresets = MutableStateFlow<List<PromptPreset>>(emptyList())
    val modalityPresets: StateFlow<List<PromptPreset>> = _modalityPresets.asStateFlow()

    private val _defaultTier = MutableStateFlow(DecomposeEngine.defaultTier())
    val defaultTier: StateFlow<String> = _defaultTier.asStateFlow()

    private val _showCreateNewSetup = MutableStateFlow(false)
    val showCreateNewSetup: StateFlow<Boolean> = _showCreateNewSetup.asStateFlow()

    fun bookTypeLabel(type: String): String = DecomposeEngine.bookTypeLabel(type)

    /** 进入页面时载入已有报告 + 0 Token 预判书籍模态 + 加载 P0 拆书预设芯片。 */
    fun initialize(bookId: Long, hintBookType: String) {
        _defaultTier.value = DecomposeEngine.defaultTier()
        _showCreateNewSetup.value = false
        DecomposeEngine.load(bookId)
        viewModelScope.launch {
            try {
                bookRepository.getBookById(bookId)?.let { book ->
                    _bookTitle.value = book.title
                    _bookAuthor.value = book.author
                }
            } catch (_: Exception) { }
            _detectedModality.value = try {
                DecomposeEngine.previewModality(bookId, hintBookType)
            } catch (_: Exception) {
                BookModalityRouter.modalityForBookType(hintBookType)
            }
            _modalityPresets.value = try {
                promptPresetRepository.ensureSeeded()
                promptPresetRepository.observeAll().first()
                    .filter { preset ->
                        preset.category == PromptCategory.DECOMPOSE_TEMPLATE &&
                            (preset.id.startsWith("decompose_modality_") || !preset.isBuiltIn)
                    }
            } catch (_: Exception) {
                emptyList()
            }
        }
    }

    fun openNewReportSetup() {
        _defaultTier.value = DecomposeEngine.defaultTier()
        _showCreateNewSetup.value = true
    }

    fun closeNewReportSetup() {
        _showCreateNewSetup.value = false
    }

    fun selectReport(bookId: Long, reportId: Long) {
        _showCreateNewSetup.value = false
        DecomposeEngine.selectReport(bookId, reportId)
    }

    fun start(bookId: Long, bookType: String) {
        startAnalysis(bookId, DecomposeRequest(bookType = bookType))
    }

    fun startAnalysis(bookId: Long, request: DecomposeRequest) {
        _showCreateNewSetup.value = false
        DecomposeEngine.startAnalysis(bookId, request)
        startService(bookId, request.bookType.ifBlank { "auto" })
    }

    fun answerRetry(retry: Boolean) = DecomposeEngine.answerRetry(retry)

    fun cancel() = DecomposeEngine.cancel()

    fun deleteReport(bookId: Long, reportId: Long, onNoReportsLeft: () -> Unit) =
        DecomposeEngine.deleteReport(bookId, reportId, onNoReportsLeft)

    fun deleteProgressAndRestart(bookId: Long, bookType: String) {
        DecomposeEngine.deleteProgressAndRestart(bookId, bookType)
        startService(bookId, bookType)
    }

    /** 辅助：从 P0 预设 ID 列表找出适合该模态的默认芯片。 */
    fun recommendedPresetFor(modality: BookModality): PromptPreset? {
        val targetId = when (modality) {
            BookModality.NARRATIVE -> PromptKeys.DECOMPOSE_MODALITY_NARRATIVE
            BookModality.ARGUMENT -> PromptKeys.DECOMPOSE_MODALITY_ARGUMENT
            BookModality.CONCEPT_STEM -> PromptKeys.DECOMPOSE_MODALITY_CONCEPT_STEM
            BookModality.DISCRETE_REF -> PromptKeys.DECOMPOSE_MODALITY_DISCRETE_REF
            BookModality.CLASSICAL_HISTORY -> PromptKeys.DECOMPOSE_MODALITY_CLASSICAL_HISTORY
            BookModality.ALL -> PromptKeys.DECOMPOSE_MODALITY_NARRATIVE
        }
        return _modalityPresets.value.firstOrNull { it.id == targetId }
    }

    private fun startService(bookId: Long, bookType: String) {
        try {
            val ctx = getApplication<Application>()
            val intent = android.content.Intent(ctx, DecomposeService::class.java).apply {
                putExtra(EXTRA_BOOK_ID, bookId)
                putExtra(EXTRA_BOOK_TYPE, bookType)
            }
            ContextCompat.startForegroundService(ctx, intent)
        } catch (_: Exception) { }
    }

    companion object {
        const val EXTRA_BOOK_ID = "decompose_book_id"
        const val EXTRA_BOOK_TYPE = "decompose_book_type"
    }
}
