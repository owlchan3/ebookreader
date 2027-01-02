package com.ebookreader.ui.decompose

import android.app.Application
import android.content.Intent
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.ebookreader.di.Injector
import com.ebookreader.domain.model.AnalysisDepth
import com.ebookreader.domain.model.AnalysisRequest
import com.ebookreader.domain.model.BookDecomposition
import com.ebookreader.domain.model.BookModality
import com.ebookreader.domain.model.ChapterEntityLedger
import com.ebookreader.domain.model.OutlineNode
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

@OptIn(ExperimentalCoroutinesApi::class)
class DecomposeViewModel(application: Application) : AndroidViewModel(application) {

    private val bookRepository = Injector.bookRepository()

    private val bookIdFlow = MutableStateFlow(-1L)

    val state: StateFlow<DecomposeState> = bookIdFlow
        .filter { it > 0L }
        .flatMapLatest { id -> DecomposeEngine.stateForBook(id) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, DecomposeState.Idle)

    private val _bookTitle = MutableStateFlow("")
    val bookTitle: StateFlow<String> = _bookTitle.asStateFlow()

    private val _bookAuthor = MutableStateFlow("")
    val bookAuthor: StateFlow<String> = _bookAuthor.asStateFlow()

    private val _detectedModality = MutableStateFlow<BookModality?>(null)
    val detectedModality: StateFlow<BookModality?> = _detectedModality.asStateFlow()

    private val _defaultDepth = MutableStateFlow(DecomposeEngine.defaultDepth())
    val defaultDepth: StateFlow<AnalysisDepth> = _defaultDepth.asStateFlow()

    private val _showNewAnalysisForm = MutableStateFlow(false)
    val showNewAnalysisForm: StateFlow<Boolean> = _showNewAnalysisForm.asStateFlow()

    private val _entityLedger = MutableStateFlow<List<ChapterEntityLedger>>(emptyList())
    val entityLedger: StateFlow<List<ChapterEntityLedger>> = _entityLedger.asStateFlow()

    private val _passagePreview = MutableStateFlow<PassagePreview?>(null)
    val passagePreview: StateFlow<PassagePreview?> = _passagePreview.asStateFlow()

    private val _loadingChapterStructure = MutableStateFlow<String?>(null)
    val loadingChapterStructure: StateFlow<String?> = _loadingChapterStructure.asStateFlow()

    private var loadedLedgerForReportId = -1L

    init {
        viewModelScope.launch {
            state.collect { s ->
                if (s is DecomposeState.Done) {
                    val rid = s.decomposition.id
                    if (rid > 0L && rid != loadedLedgerForReportId) {
                        loadedLedgerForReportId = rid
                        _entityLedger.value = DecomposeEngine.loadEntityLedger(rid)
                    }
                } else if (s is DecomposeState.Idle) {
                    loadedLedgerForReportId = -1L
                    _entityLedger.value = emptyList()
                }
            }
        }
    }

    fun initialize(bookId: Long) {
        bookIdFlow.value = bookId
        _defaultDepth.value = DecomposeEngine.defaultDepth()
        _showNewAnalysisForm.value = false
        DecomposeEngine.load(bookId)
        viewModelScope.launch {
            runCatching { bookRepository.getBookById(bookId) }.getOrNull()?.let { b ->
                _bookTitle.value = b.title
                _bookAuthor.value = b.author
            }
            _detectedModality.value = runCatching {
                DecomposeEngine.previewModality(bookId)
            }.getOrNull()
        }
    }

    fun isOtherBookRunning(bookId: Long): Boolean = DecomposeEngine.isRunningOnAnotherBook(bookId)

    fun bookTypeLabel(type: String): String = DecomposeEngine.bookTypeLabel(type)

    fun openNewAnalysisForm() {
        _defaultDepth.value = DecomposeEngine.defaultDepth()
        _showNewAnalysisForm.value = true
    }

    fun closeNewAnalysisForm() {
        _showNewAnalysisForm.value = false
    }

    fun selectReport(bookId: Long, reportId: Long) {
        _showNewAnalysisForm.value = false
        DecomposeEngine.selectReport(bookId, reportId)
    }

    fun start(bookId: Long, request: AnalysisRequest) {
        _showNewAnalysisForm.value = false
        loadedLedgerForReportId = -1L
        DecomposeEngine.startAnalysis(bookId, request)
    }

    fun continueInBackground(bookId: Long) {
        when (DecomposeEngine.stateForBook(bookId).value) {
            is DecomposeState.Generating, is DecomposeState.NeedsRetry -> launchForegroundService(bookId, "auto")
            else -> Unit
        }
    }

    fun answerRetry(retry: Boolean) = DecomposeEngine.answerRetry(retry)

    fun pauseOrLeave(bookId: Long) = DecomposeEngine.cancel(bookId)

    fun deleteReport(bookId: Long, reportId: Long, onEmpty: () -> Unit) {
        loadedLedgerForReportId = -1L
        DecomposeEngine.deleteReport(bookId, reportId, onEmpty)
    }

    fun discardRunningProgress(bookId: Long) {
        DecomposeEngine.discardRunningAndReturn(bookId)
    }

    fun openCitation(
        bookId: Long,
        token: String,
        sentenceContext: String,
        decomposition: BookDecomposition,
    ) {
        viewModelScope.launch {
            DecomposeEngine.lookupCitationPassage(bookId, token, sentenceContext, decomposition)?.let {
                _passagePreview.value = it
            }
        }
    }

    fun dismissCitation() {
        _passagePreview.value = null
    }

    fun loadChapterStructure(
        bookId: Long,
        reportId: Long,
        chapterIndex: Int,
        chapterTitle: String,
        onReady: (OutlineNode) -> Unit,
        onError: (String) -> Unit,
    ) {
        if (_loadingChapterStructure.value != null) return
        _loadingChapterStructure.value = chapterTitle
        viewModelScope.launch {
            val res = DecomposeEngine.loadOrBuildChapterStructure(bookId, reportId, chapterIndex, chapterTitle)
            _loadingChapterStructure.value = null
            res.fold(onSuccess = onReady, onFailure = { onError(it.message ?: "生成本章结构失败") })
        }
    }

    fun saveToAnnotations(
        bookId: Long,
        selectedText: String,
        noteText: String,
        chapterHint: String,
        onDone: (Boolean) -> Unit,
    ) {
        viewModelScope.launch {
            onDone(DecomposeEngine.saveNoteToBookAnnotations(bookId, selectedText, noteText, chapterHint))
        }
    }

    fun syncToLorebook(bookId: Long, reportId: Long, onDone: (Int) -> Unit) {
        viewModelScope.launch {
            val count = runCatching { DecomposeEngine.syncReportToLorebook(bookId, reportId) }.getOrDefault(-1)
            onDone(count)
        }
    }

    private fun launchForegroundService(bookId: Long, bookType: String) {
        runCatching {
            val ctx = getApplication<Application>()
            val intent = Intent(ctx, DecomposeService::class.java).apply {
                putExtra(EXTRA_BOOK_ID, bookId)
                putExtra(EXTRA_BOOK_TYPE, bookType)
            }
            ContextCompat.startForegroundService(ctx, intent)
        }.onFailure {
            android.util.Log.w("DecomposeService", "系统未允许后台保活，分析将随应用进程继续", it)
        }
    }

    companion object {
        const val EXTRA_BOOK_ID = "decompose_book_id"
        const val EXTRA_BOOK_TYPE = "decompose_book_type"
    }
}
