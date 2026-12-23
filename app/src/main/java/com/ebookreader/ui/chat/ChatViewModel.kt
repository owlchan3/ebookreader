package com.ebookreader.ui.chat

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.ebookreader.data.local.entity.BookDecompositionEntity
import com.ebookreader.data.network.DeepSeekClient
import com.ebookreader.di.Injector
import com.ebookreader.domain.model.Book
import com.ebookreader.domain.model.BookChunk
import com.ebookreader.domain.model.ChatMessage
import com.ebookreader.domain.model.Conversation
import com.ebookreader.domain.model.DecomposedChapter
import com.ebookreader.domain.model.LorebookEntry
import com.ebookreader.domain.model.PromptCategory
import com.ebookreader.domain.model.PromptPreset
import com.ebookreader.domain.model.PromptProfile
import com.ebookreader.domain.prompt.AssembledPrompt
import com.ebookreader.domain.prompt.LorebookMatcher
import com.ebookreader.domain.prompt.PromptKeys
import com.ebookreader.domain.prompt.PromptStackAssembler
import com.ebookreader.domain.rag.ChunkPosition
import com.ebookreader.domain.rag.CitationParser
import com.ebookreader.domain.rag.CitationRef
import com.ebookreader.domain.rag.ClassicalQueryBridger
import com.ebookreader.domain.rag.EntityArcTracker
import com.ebookreader.domain.rag.LongArcResult
import com.ebookreader.domain.rag.SpoilerCutoff
import com.ebookreader.domain.rag.SpoilerFilter
import com.ebookreader.domain.repository.BookRepository
import com.ebookreader.domain.repository.ChatRepository
import com.ebookreader.domain.repository.LorebookRepository
import com.ebookreader.domain.repository.PromptPresetRepository
import com.ebookreader.domain.repository.TagRepository
import com.ebookreader.ui.decompose.DecomposePrompts
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray

class ChatViewModel(application: Application) : AndroidViewModel(application) {

    private val chatRepository: ChatRepository = Injector.chatRepository()
    private val bookRepository: BookRepository = Injector.bookRepository()
    private val deepSeekClient: DeepSeekClient = Injector.deepSeekClient()
    private val promptPresetRepository: PromptPresetRepository = Injector.promptPresetRepository()
    private val lorebookRepository: LorebookRepository = Injector.lorebookRepository()
    private val tagRepository: TagRepository = Injector.tagRepository()
    private val decompositionDao = Injector.appDatabase().bookDecompositionDao()
    private val chapterEntityDao = Injector.appDatabase().chapterEntityDao()

    private var bookId: Long = 0

    private val _book = MutableStateFlow<Book?>(null)
    val book: StateFlow<Book?> = _book.asStateFlow()

    private val _conversations = MutableStateFlow<List<Conversation>>(emptyList())
    val conversations: StateFlow<List<Conversation>> = _conversations.asStateFlow()

    private val _selectedConversationId = MutableStateFlow<Long?>(null)
    val selectedConversationId: StateFlow<Long?> = _selectedConversationId.asStateFlow()

    private val _messages = MutableStateFlow<List<ChatMessage>>(emptyList())
    val messages: StateFlow<List<ChatMessage>> = _messages.asStateFlow()

    private val _streamingContent = MutableStateFlow("")
    val streamingContent: StateFlow<String> = _streamingContent.asStateFlow()

    private val _isStreaming = MutableStateFlow(false)
    val isStreaming: StateFlow<Boolean> = _isStreaming.asStateFlow()

    /** True during the retrieval pipeline (query expansion, BM25, reranking). */
    private val _isThinking = MutableStateFlow(false)
    val isThinking: StateFlow<Boolean> = _isThinking.asStateFlow()

    /** 正在处理（检索/流式回答）的对话 ID；用于多对话间隔离流式输出，避免串到别的对话。 */
    private val _activeConversationId = MutableStateFlow<Long?>(null)
    val activeConversationId: StateFlow<Long?> = _activeConversationId.asStateFlow()

    /** Input text (persisted in ViewModel to survive navigation). */
    private val _inputText = MutableStateFlow("")
    val inputText: StateFlow<String> = _inputText.asStateFlow()

    /** Token / context size info shown during thinking & streaming. */
    private val _tokenEstimate = MutableStateFlow("")
    val tokenEstimate: StateFlow<String> = _tokenEstimate.asStateFlow()

    /** Reasoning (chain-of-thought) streamed from deepseek-reasoner. */
    private val _reasoningContent = MutableStateFlow("")
    val reasoningContent: StateFlow<String> = _reasoningContent.asStateFlow()

    /** Whether reasoning is in progress (thinking phase). */
    private val _isReasoning = MutableStateFlow(false)
    val isReasoning: StateFlow<Boolean> = _isReasoning.asStateFlow()

    /** Total thinking time in milliseconds. */
    private val _thinkingTimeMs = MutableStateFlow(0L)
    val thinkingTimeMs: StateFlow<Long> = _thinkingTimeMs.asStateFlow()

    /** Whether the collapsed reasoning section is expanded. */
    private val _showReasoning = MutableStateFlow(false)
    val showReasoning: StateFlow<Boolean> = _showReasoning.asStateFlow()

    private var thinkingStartMs = 0L

    private val _showConversationDrawer = MutableStateFlow(false)
    val showConversationDrawer: StateFlow<Boolean> = _showConversationDrawer.asStateFlow()

    private val _allBooks = MutableStateFlow<List<Book>>(emptyList())
    val allBooks: StateFlow<List<Book>> = _allBooks.asStateFlow()

    private val _showImportDialog = MutableStateFlow(false)
    val showImportDialog: StateFlow<Boolean> = _showImportDialog.asStateFlow()

    /** 已拆完（status=done）的书籍 id 集合，用于导入弹窗标记「已拆书」并优先排序。 */
    private val _decomposedBookIds = MutableStateFlow<Set<Long>>(emptySet())
    val decomposedBookIds: StateFlow<Set<Long>> = _decomposedBookIds.asStateFlow()

    private val _importedBookIds = MutableStateFlow<Set<Long>>(emptySet())
    val importedBookIds: StateFlow<Set<Long>> = _importedBookIds.asStateFlow()

    private val _isLoadingBook = MutableStateFlow(false)
    val isLoadingBook: StateFlow<Boolean> = _isLoadingBook.asStateFlow()

    private val _loadError = MutableStateFlow<String?>(null)
    val loadError: StateFlow<String?> = _loadError.asStateFlow()

    /** Diagnostic info visible in UI. */
    private val _diagnostic = MutableStateFlow("")
    val diagnostic: StateFlow<String> = _diagnostic.asStateFlow()

    /** 索引建立进度（向量索引 embedded/total），null 表示未在建立或已完成。 */
    private val _indexProgress = MutableStateFlow<String?>(null)
    val indexProgress: StateFlow<String?> = _indexProgress.asStateFlow()

    /** 串行化诊断面板的原地改行，避免与「事件摘要」等后台任务并发读改写同一字符串。 */
    private val diagLock = Any()

    /** Selected chapters to filter context by. When non-empty, the pipeline loads
     *  the full content of these chapters instead of running BM25 keyword search. */
    private val _chapterFilter = MutableStateFlow<Set<String>>(emptySet())
    val chapterFilter: StateFlow<Set<String>> = _chapterFilter.asStateFlow()

    /** All distinct chapter titles across imported books (bookId → chapters). */
    private val _allChapters = MutableStateFlow<Map<Long, List<String>>>(emptyMap())
    val allChapters: StateFlow<Map<Long, List<String>>> = _allChapters.asStateFlow()

    /** 轻量可选「防剧透开关」：开启后按当前阅读位置过滤主书未读分块。 */
    private val _antiSpoilerEnabled = MutableStateFlow(false)
    val antiSpoilerEnabled: StateFlow<Boolean> = _antiSpoilerEnabled.asStateFlow()

    /** 当前防剧透进度换算结果（null 表示书籍尚未开始阅读或暂无分块）。 */
    private val _spoilerCutoff = MutableStateFlow<SpoilerCutoff?>(null)
    val spoilerCutoff: StateFlow<SpoilerCutoff?> = _spoilerCutoff.asStateFlow()

    /** P0 划词快捷动作预设（供阅读器选词浮层与悬浮窗一键触发）。 */
    private val _selectionActionPresets = MutableStateFlow<List<PromptPreset>>(emptyList())
    val selectionActionPresets: StateFlow<List<PromptPreset>> = _selectionActionPresets.asStateFlow()

    /** 已落库 AI 消息对应的可跳转原文引用来源（messageId -> CitationRef list）。 */
    private val _messageCitations = MutableStateFlow<Map<Long, List<CitationRef>>>(emptyMap())
    val messageCitations: StateFlow<Map<Long, List<CitationRef>>> = _messageCitations.asStateFlow()

    /** 当前流式生成轮次对应的引用来源（生成结束写入 messageCitations 后清空）。 */
    private val _activeTurnCitations = MutableStateFlow<List<CitationRef>>(emptyList())
    val activeTurnCitations: StateFlow<List<CitationRef>> = _activeTurnCitations.asStateFlow()

    private var initializedBookId: Long? = null

    private data class LoadedPromptContext(
        val activeProfile: PromptProfile,
        val activeBlocks: List<PromptPreset>,
        val bookTags: Set<String>,
        val applicableLore: List<LorebookEntry>,
        val aliasMap: Map<String, List<String>>,
    )

    // Book metadata cache for prompt building
    private val bookMetaCache = mutableMapOf<Long, Book>()

    // Guards one-shot auto-selection of the last active conversation
    private var hasAutoSelectedConversation = false

    private val apiKeyManager get() = Injector.apiKeyManager()

    companion object {
        // ── Context window budget ──
        private const val MAX_CONTEXT_CHARS = 55_000
        private const val HISTORY_BUDGET = 8_000
        private const val PREVIEW_BUDGET = 4_000
        private const val PREVIEW_HEAD = 2_000
        private const val PREVIEW_TAIL = 1_500

        // AI 拆书结果作为优先上下文的预算（全书总结 + 逐章梗概）
        private const val DECOMPOSITION_BUDGET = 12_000

        // 检索召回与最终注入：候选块数 / LLM 重排保留块数。
        // 重排保留量不再固定为 8，而是给足候选，让 buildSystemPrompt 按字符预算
        // （MAX_CONTEXT_CHARS - HISTORY_BUDGET ≈ 47k 字）尽可能填满，覆盖跨全书的问题。
        private const val RETRIEVAL_TOPK = 60
        private const val RERANK_TOPK = 40

        // 拆书优先模式（主书已拆 deep 档）：轻量检索召回块数（本地 BM25+向量，不重排，仅补原文细节）
        private const val LIGHT_RETRIEVAL_TOPK = 20
        // 拆书优先模式的拆书结果预算（全局模块 + 命中章节的逐章梗概）
        private const val DECOMPOSITION_FIRST_BUDGET = 20_000

        // 注入到系统提示的紧凑章节目录预算（避免 LLM 编造章节号）
        private const val CHAPTER_DIRECTORY_BUDGET = 3_000

        // ── Temporal query detection patterns ──
        private val TEMPORAL_PATTERNS = listOf(
            Regex("""怎么?认识"""), Regex("""如何?相识"""), Regex("""初次?见"""),
            Regex("""第一?次"""), Regex("""何时"""), Regex("""什么时候"""),
            Regex("""怎么开始"""), Regex("""起源"""), Regex("""来历"""),
            Regex("""如何?相遇"""), Regex("""如何?认识"""), Regex("""早期"""),
            Regex("""最初"""), Regex("""一开始"""), Regex("""起[因源]"""),
            Regex("""结识"""), Regex("""初遇"""),
        )
    }

    fun init(bookId: Long) {
        if (initializedBookId == bookId) return
        initializedBookId = bookId
        this.bookId = bookId
        _isLoadingBook.value = true
        _loadError.value = null
        _diagnostic.value = "初始化中…"

        // Restore persisted input text & anti-spoiler toggle from last session
        _inputText.value = apiKeyManager.getChatInputText(bookId)
        _antiSpoilerEnabled.value = apiKeyManager.isAntiSpoilerEnabled(bookId)

        viewModelScope.launch {
            val book = bookRepository.getBookById(bookId)
            _book.value = book
            _importedBookIds.value = setOf(bookId)
            if (book != null) bookMetaCache[bookId] = book

            val diag = StringBuilder()
            diag.appendLine("=== 书籍加载 ===")
            diag.appendLine("书名: ${book?.title}")
            diag.appendLine("格式: ${book?.format}")
            try {
                val indexed = chatRepository.ensureIndexed(bookId)
                val chunkCount = chatRepository.getChunkCount(bookId)
                diag.appendLine("索引状态: ${if (indexed) "新建索引" else "已缓存"}")
                diag.appendLine("分块数: $chunkCount")
                diag.appendLine("向量模型: ${chatRepository.embeddingModelStatus()}")
                val embedded = chatRepository.getChunkEmbeddingCount(bookId)
                diag.appendLine("向量索引: $embedded/$chunkCount")
                if (book != null && chunkCount > 0) {
                    refreshSpoilerCutoff(book)
                }
            } catch (e: Exception) {
                diag.appendLine("!!! 索引失败: ${e.message}")
                _loadError.value = "索引失败: ${e.message}"
            }
            _diagnostic.value = diag.toString()
            _isLoadingBook.value = false

            // Kick off event summary generation in background (don't block UI)
            if (book != null) {
                // 后台向量化（向量未就绪前检索自动回退 BM25）
                launch {
                    chatRepository.ensureEmbedded(bookId) { _, _, status ->
                        setDiagnosticLine("向量模型:", "向量模型: $status")
                    }
                }
                // 轮询刷新向量索引进度：阅读页后台向量化时无回调、且与本地 embedMutex 串行，
                // 进入对话页后只拿到进入时的快照。这里每 800ms 读一次计数直到满，实时刷新。
                launch {
                    try {
                        val total = chatRepository.getChunkCount(bookId)
                        if (total > 0) {
                            while (isActive) {
                                val embedded = chatRepository.getChunkEmbeddingCount(bookId)
                                setDiagnosticLine("向量索引:", "向量索引: $embedded/$total")
                                if (embedded >= total) {
                                    _indexProgress.value = "向量索引已就绪"
                                    break
                                }
                                _indexProgress.value = "正在建立向量索引：$embedded/$total"
                                delay(800)
                            }
                        } else {
                            _indexProgress.value = "向量索引未建立"
                        }
                    } catch (_: Exception) {
                        _indexProgress.value = null
                    }
                }
                // 事件摘要生成默认关闭（避免百万字长书静默烧 Token），仅用户显式开启时后台跑
                if (apiKeyManager.isBgEventSummaryEnabled()) {
                    launch {
                        generateMissingSummaries(bookId, book.title)
                    }
                }
            }
        }
        viewModelScope.launch {
            chatRepository.getConversationsForBook(bookId).collect {
                _conversations.value = it
                // Auto-select the most recent conversation on first load
                if (!hasAutoSelectedConversation && it.isNotEmpty()) {
                    hasAutoSelectedConversation = true
                    selectConversation(it.first().id) // already sorted by updatedTimestamp DESC
                } else if (!hasAutoSelectedConversation && it.isEmpty()) {
                    hasAutoSelectedConversation = true
                    createNewConversation()
                }
            }
        }
        // Load chapter list for the primary book
        viewModelScope.launch {
            try {
                val chapters = chatRepository.getDistinctChapters(bookId)
                val map = _allChapters.value.toMutableMap()
                map[bookId] = chapters
                _allChapters.value = map
            } catch (_: Exception) {}
        }
        viewModelScope.launch {
            bookRepository.getAllBooks().collect { _allBooks.value = it }
        }
        viewModelScope.launch {
            promptPresetRepository.observeAll().collect { all ->
                _selectionActionPresets.value = all
                    .filter { it.category == PromptCategory.SELECTION_ACTION && it.isEnabled }
                    .sortedBy { it.sortOrder }
            }
        }
    }

    /**
     * 原地更新诊断面板中某个前缀开头的行（避免重复刷行），并用互斥锁串行化，
     * 防止与「事件摘要」等后台任务并发读改写同一字符串导致进度回退。
     */
    private fun setDiagnosticLine(prefix: String, text: String) {
        synchronized(diagLock) {
            val cur = _diagnostic.value
            val lines = cur.lines().toMutableList()
            val idx = lines.indexOfFirst { it.trimStart().startsWith(prefix) }
            if (idx >= 0) lines[idx] = text else lines.add(text)
            _diagnostic.value = lines.joinToString("\n")
        }
    }

    fun selectConversation(conversationId: Long?) {
        _selectedConversationId.value = conversationId
        _streamingContent.value = ""
        _reasoningContent.value = ""
        _thinkingTimeMs.value = 0L
        _isReasoning.value = false
        _showReasoning.value = false
        if (conversationId != null) {
            viewModelScope.launch {
                chatRepository.getMessages(conversationId).collect { _messages.value = it }
            }
        } else {
            _messages.value = emptyList()
        }
    }

    fun createNewConversation() {
        viewModelScope.launch {
            val title = _book.value?.title?.let { "与《$it》的对话" } ?: "新对话"
            val id = chatRepository.createConversation(bookId, title)
            selectConversation(id)
            _showConversationDrawer.value = false
        }
    }

    fun deleteConversation(conversationId: Long) {
        viewModelScope.launch {
            chatRepository.deleteConversation(conversationId)
            if (_selectedConversationId.value == conversationId) {
                selectConversation(null)
            }
        }
    }

    private suspend fun ensureActiveConversation(): Long {
        _selectedConversationId.value?.let { return it }
        if (_book.value == null && bookId > 0L) {
            val loaded = bookRepository.getBookById(bookId)
            _book.value = loaded
            if (loaded != null) bookMetaCache[bookId] = loaded
        }
        val title = _book.value?.title?.let { "与《$it》的对话" } ?: "新对话"
        val id = chatRepository.createConversation(bookId, title)
        selectConversation(id)
        return id
    }

    // ── Multi-step retrieval pipeline ──────────────────────────────────────

    fun sendMessage(text: String) {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return

        viewModelScope.launch {
            val convId = try {
                ensureActiveConversation()
            } catch (e: Exception) {
                _diagnostic.value = "创建对话失败: ${e.message}"
                return@launch
            }
            _activeConversationId.value = convId
            try {
                // Save user message
                chatRepository.addMessage(convId, "user", trimmed)
                apiKeyManager.clearChatInputText(bookId)

                // Show thinking state during pipeline
                _isThinking.value = true

                // Update book meta cache
                for (bid in _importedBookIds.value) {
                    if (!bookMetaCache.containsKey(bid)) {
                        val b = bookRepository.getBookById(bid)
                        if (b != null) bookMetaCache[bid] = b
                    }
                }

                val diag = StringBuilder("=== 检索管线 ===\n")
                diag.appendLine("API地址: ${Injector.apiKeyManager().getBaseUrl()}/chat/completions")
                diag.appendLine("模型: ${Injector.apiKeyManager().getModel()}")
                _diagnostic.value = diag.toString()

                // Step 0: Ensure all imported books are indexed
                // (summary generation runs in background to avoid blocking)
                for (bid in _importedBookIds.value) {
                    chatRepository.ensureIndexed(bid)
                }
                // Launch summaries (if explicitly enabled) + embeddings as non-blocking background tasks
                for (bid in _importedBookIds.value) {
                    val meta = bookMetaCache[bid]
                    if (meta != null && apiKeyManager.isBgEventSummaryEnabled()) {
                        launch { generateMissingSummaries(bid, meta.title) }
                    }
                    launch { chatRepository.ensureEmbedded(bid) }
                }

                // Step 0.5: Detect temporal query
                val isTemporal = isTemporalQuery(trimmed)
                if (isTemporal) {
                    diag.appendLine("检测到时间类问题，启用时间排序")
                }

                // Step 0.6: Load prompt context once (profile, active blocks, tags, lorebook, aliasMap)
                val promptCtx = loadPromptContext()

                // Step 0.7: Resolve anti-spoiler cutoff from latest reading progress
                val activeCutoff = if (_antiSpoilerEnabled.value) {
                    refreshSpoilerCutoff()
                } else {
                    null
                }
                val antiSpoilerActive = _antiSpoilerEnabled.value && activeCutoff != null
                val spoilerLimitMap = if (antiSpoilerActive && activeCutoff != null) {
                    mapOf(bookId to activeCutoff.maxChunkIndex)
                } else {
                    emptyMap()
                }
                val allowedChapterTitles: Set<String>? = if (antiSpoilerActive && activeCutoff != null) {
                    try {
                        chatRepository.getChunksForBooks(setOf(bookId), spoilerLimitMap)
                            .map { it.chapterTitle }
                            .filter { it.isNotBlank() }
                            .toSet()
                    } catch (_: Exception) {
                        null
                    }
                } else {
                    null
                }
                if (_antiSpoilerEnabled.value) {
                    if (activeCutoff != null) {
                        val label = activeCutoff.chapterLabel.ifBlank { "chunk #${activeCutoff.maxChunkIndex}" }
                        diag.appendLine("防剧透: 已开启 · 截断至 $label (${activeCutoff.progressPercent}%, idx≤${activeCutoff.maxChunkIndex})")
                    } else {
                        diag.appendLine("防剧透: 已开启（尚未开始阅读，暂不截断）")
                    }
                }

                // Step 0.8: Load decomposition status & detect classical/history modality
                val mainDecomposition = try {
                    decompositionDao.getByBookId(bookId)
                } catch (_: Exception) { null }
                val mainDecomposed = mainDecomposition?.status == "done"

                val classicalMode = ClassicalQueryBridger.isClassicalContext(
                    activeProfileModality = promptCtx.activeProfile.modality,
                    hasClassicalStackBlock = promptCtx.activeBlocks.any { it.id == PromptKeys.STACK_METHOD_CLASSICAL },
                    decomposedBookType = mainDecomposition?.bookType,
                    bookTitle = _book.value?.title.orEmpty(),
                    bookTags = promptCtx.bookTags,
                    sampleChapterTitles = _allChapters.value[bookId].orEmpty(),
                )
                val bm25Weight = if (classicalMode) 1.4 else 1.0
                val vectorWeight = if (classicalMode) 0.8 else 1.0
                if (classicalMode) {
                    diag.appendLine("古籍/史料模态: 已启用（古今词桥接 + BM25 权重 1.4:0.8）")
                }
                _diagnostic.value = diag.toString()

                // ── Chapter-filter branch: load full chapters, skip BM25 ──
                val selectedChapters = _chapterFilter.value
                val chapterFilterChunks: List<BookChunk>? = if (selectedChapters.isNotEmpty()) {
                    diag.appendLine("=== 章节精确模式 ===")
                    diag.appendLine("选中章节: ${selectedChapters.joinToString(" · ")}")

                    val allChapterChunks = mutableListOf<BookChunk>()
                    for (bid in _importedBookIds.value) {
                        val chapters = _allChapters.value[bid] ?: continue
                        val matching = chapters.filter { it in selectedChapters }
                        if (matching.isNotEmpty()) {
                            val loaded = try {
                                chatRepository.getChunksByChapters(bid, matching)
                            } catch (e: Exception) {
                                diag.appendLine("加载章节失败: ${e.message?.take(60)}")
                                emptyList()
                            }
                            // Enrich with book metadata
                            val meta = bookMetaCache[bid]
                            val enriched = loaded.map { chunk ->
                                chunk.copy(
                                    bookTitle = meta?.title ?: "",
                                    bookAuthor = meta?.author ?: "",
                                )
                            }
                            allChapterChunks.addAll(enriched)
                            diag.appendLine("《${meta?.title ?: "?"}》${matching.size}章: ${loaded.size}块, " +
                                String.format("%,d", loaded.sumOf { it.content.length }) + "字")
                        }
                    }

                    // Budget management: take chunks in order, truncate last if needed
                    val budgeted = mutableListOf<BookChunk>()
                    var charUsed = 0
                    for (chunk in allChapterChunks) {
                        if (charUsed >= MAX_CONTEXT_CHARS - HISTORY_BUDGET) break
                        val remaining = (MAX_CONTEXT_CHARS - HISTORY_BUDGET) - charUsed
                        if (chunk.content.length > remaining) {
                            budgeted.add(chunk.copy(content = chunk.content.take(remaining) + "…"))
                            diag.appendLine("⚠ 超出上下文预算: 已截断最后一块")
                            break
                        }
                        budgeted.add(chunk)
                        charUsed += chunk.content.length
                    }
                    diag.appendLine("结果: ${budgeted.size}块, " +
                        String.format("%,d", budgeted.sumOf { it.content.length }) + "字")
                    _diagnostic.value = diag.toString()
                    budgeted
                } else {
                    // ── Standard BM25 pipeline (unchanged) ──
                    null
                }

                if (chapterFilterChunks != null) {
                    // Chapter-filter mode: skip query expansion, BM25, and reranking.
                    // chapterFilterChunks already contains all content ready for the prompt.
                    diag.appendLine("--- 选中块详情 ---")
                    for ((i, chunk) in chapterFilterChunks.withIndex()) {
                        val titlePart = if (chunk.chapterTitle.isNotBlank()) "【${chunk.chapterTitle}】" else ""
                        val sample = chunk.content.take(80).replace('\n', ' ').trim()
                        diag.appendLine("  #${i} idx=${chunk.chunkIndex}: $titlePart → $sample…")
                    }
                    _diagnostic.value = diag.toString()

                    // Get recent messages first (used both for lorebook keyword scan and API payload)
                    val allMessages = try {
                        chatRepository.getMessagesOnce(convId)
                    } catch (e: Exception) {
                        diag.appendLine("获取历史消息失败: ${e.message?.take(60)}")
                        emptyList()
                    }
                    val recentMessages = allMessages.takeLast(20)

                    // Build static/dynamic assembled prompt (cache-aligned)
                    val assembled = buildChapterFilterAssembled(trimmed, recentMessages, chapterFilterChunks, promptCtx, diag)
                    val systemPrompt = assembled.staticSystemPrompt
                    val messagesForApi = attachDynamicPrefix(recentMessages, assembled.dynamicUserPrefix)

                    diag.appendLine("--- 上下文 ---")
                    diag.appendLine("选中块: ${chapterFilterChunks.size}")
                    diag.appendLine("静态前缀(Cache): ${systemPrompt.length}字")
                    diag.appendLine("动态注入(@D): ${assembled.dynamicUserPrefix.length}字")
                    diag.appendLine("历史消息: ${recentMessages.size}条")
                    _diagnostic.value = diag.toString()

                    val estTokens = (systemPrompt.length + assembled.dynamicUserPrefix.length + recentMessages.sumOf { it.content.length }) / 2
                    _tokenEstimate.value = "约" + String.format("%,d", estTokens) + " tokens"

                    // Stream response
                    startStreamingResponse(
                        convId = convId,
                        recentMessages = messagesForApi,
                        systemPrompt = systemPrompt,
                        turnCitations = CitationParser.fromChunks(chapterFilterChunks, bookId),
                    )
                    return@launch
                }

                // ── L0 跨章长线实体追踪路由（未拆书也能完整覆盖起/承/转/合） ──
                if (EntityArcTracker.isLongArcQuery(trimmed)) {
                    val arcStart = System.currentTimeMillis()
                    val allChunksForArc = try {
                        chatRepository.getChunksForBooks(_importedBookIds.value, spoilerLimitMap)
                    } catch (e: Exception) {
                        diag.appendLine("长线扫描读取分块失败: ${e.message?.take(60)}")
                        emptyList()
                    }
                    val arcResult = EntityArcTracker.analyze(
                        query = trimmed,
                        chunks = allChunksForArc,
                        aliasMap = promptCtx.aliasMap,
                    )
                    val arcMs = System.currentTimeMillis() - arcStart
                    if (arcResult != null && arcResult.windows.isNotEmpty()) {
                        diag.appendLine("=== L0 长线实体追踪路由 ===")
                        diag.appendLine("耗时: ${arcMs}ms (0 Token 本地精确扫描)")
                        diag.appendLine("实体: ${arcResult.entities.joinToString("、") { "${it.canonicalName}[${it.aliases.joinToString("/")}]" }}")
                        diag.appendLine("命中: ${arcResult.totalMentions}次 / ${arcResult.chapterAppearances.size}章 / 跨度抽样 ${arcResult.windows.size}段")
                        _diagnostic.value = diag.toString()

                        val decomposedChaptersForEntities = if (mainDecomposed && !antiSpoilerActive && mainDecomposition != null) {
                            EntityArcTracker.filterDecomposedChaptersForEntities(
                                chapters = parseDecomposedChapters(mainDecomposition.chapterSummariesJson),
                                entities = arcResult.entities,
                            )
                        } else {
                            emptyList()
                        }

                        // P2-a: 查询 L2 chapter_entities 结构化实体-章节倒排账本（支持别称归并 + 防剧透过滤）
                        val ledgerEntriesForEntities = if (mainDecomposed && mainDecomposition != null) {
                            try {
                                val aliasNames = arcResult.entities
                                    .flatMap { it.aliases }
                                    .map { it.trim() }
                                    .filter { it.length >= 2 }
                                    .distinct()
                                val exact = if (aliasNames.isNotEmpty()) {
                                    chapterEntityDao.getByDecompositionAndEntities(mainDecomposition.id, aliasNames)
                                } else {
                                    emptyList()
                                }
                                val rawLedger = if (exact.isNotEmpty()) {
                                    exact
                                } else {
                                    aliasNames.take(3).flatMap { term ->
                                        chapterEntityDao.searchByBookIdAndTerm(bookId, term, limit = 40)
                                    }.distinctBy { it.id }
                                }
                                if (antiSpoilerActive && allowedChapterTitles != null) {
                                    rawLedger.filter { it.chapterTitle in allowedChapterTitles }
                                } else {
                                    rawLedger
                                }
                            } catch (_: Exception) {
                                emptyList()
                            }
                        } else {
                            emptyList()
                        }

                        val allMessages = try {
                            chatRepository.getMessagesOnce(convId)
                        } catch (e: Exception) {
                            diag.appendLine("获取历史消息失败: ${e.message?.take(60)}")
                            emptyList()
                        }
                        val recentMessages = allMessages.takeLast(20)

                        val assembled = buildLongArcAssembled(
                            query = trimmed,
                            recentMessages = recentMessages,
                            arc = arcResult,
                            decomposedChapterMatches = decomposedChaptersForEntities,
                            ledgerMatches = ledgerEntriesForEntities,
                            promptCtx = promptCtx,
                            antiSpoilerActive = antiSpoilerActive,
                            allowedChapterTitles = allowedChapterTitles,
                            classicalMode = classicalMode,
                            diag = diag,
                        )
                        val systemPrompt = assembled.staticSystemPrompt
                        val messagesForApi = attachDynamicPrefix(recentMessages, assembled.dynamicUserPrefix)

                        diag.appendLine("--- 上下文 ---")
                        diag.appendLine("跨度窗口: ${arcResult.windows.size} · 账本匹配章: ${decomposedChaptersForEntities.size} · L2 实体账本: ${ledgerEntriesForEntities.size}条")
                        diag.appendLine("静态前缀(Cache): ${systemPrompt.length}字")
                        diag.appendLine("动态注入(@D): ${assembled.dynamicUserPrefix.length}字")
                        diag.appendLine("历史消息: ${recentMessages.size}条")
                        _diagnostic.value = diag.toString()

                        val estTokens = (systemPrompt.length + assembled.dynamicUserPrefix.length + recentMessages.sumOf { it.content.length }) / 2
                        _tokenEstimate.value = "约" + String.format("%,d", estTokens) + " tokens"

                        startStreamingResponse(
                            convId = convId,
                            recentMessages = messagesForApi,
                            systemPrompt = systemPrompt,
                            turnCitations = CitationParser.fromChunks(arcResult.windows.map { it.chunk }, bookId),
                        )
                        return@launch
                    } else {
                        diag.appendLine("长线追踪: ${arcMs}ms 未提取到书中命中实体，回退混合检索")
                        _diagnostic.value = diag.toString()
                    }
                }

                // ── 拆书优先分支：仅对 L2 全覆盖非理工/非离散书启用（理工教材/离散参考/L1 极速导读必须走 BM25+向量原文检索，严禁靠二手摘要答细节）──
                val allowDecomposeFirst = mainDecomposed && !antiSpoilerActive &&
                    mainDecomposition?.tier != "compact" &&
                    mainDecomposition?.modality != com.ebookreader.domain.model.BookModality.CONCEPT_STEM.key &&
                    mainDecomposition?.modality != com.ebookreader.domain.model.BookModality.DISCRETE_REF.key
                if (allowDecomposeFirst) {
                    diag.appendLine("=== 拆书优先模式（已拆书，跳过查询扩展/重排） ===")
                    _diagnostic.value = diag.toString()

                    val lightQueries = if (classicalMode) {
                        ClassicalQueryBridger.augmentLocalQueries(trimmed, promptCtx.aliasMap)
                    } else {
                        listOf(trimmed)
                    }

                    // 轻量检索：本地 RRF（BM25+向量），不重排，仅补具体原文细节
                    val lightStart = System.currentTimeMillis()
                    val lightCandidates = try {
                        chatRepository.searchChunks(
                            bookIds = _importedBookIds.value,
                            queries = lightQueries,
                            topK = LIGHT_RETRIEVAL_TOPK,
                            preferEarlierChunks = isTemporal,
                            maxChunkIndexByBook = spoilerLimitMap,
                            bm25Weight = bm25Weight,
                            vectorWeight = vectorWeight,
                        )
                    } catch (e: Exception) {
                        diag.appendLine("轻量检索失败: ${e.message?.take(60)}")
                        emptyList()
                    }
                    val lightMs = System.currentTimeMillis() - lightStart
                    diag.appendLine("轻量RRF检索: ${lightMs}ms, ${lightCandidates.size}块" +
                        if (isTemporal) " (时间优先)" else "")
                    _diagnostic.value = diag.toString()

                    val selected = if (isTemporal) lightCandidates.sortedBy { it.chunkIndex } else lightCandidates

                    val allMessages = try {
                        chatRepository.getMessagesOnce(convId)
                    } catch (e: Exception) {
                        diag.appendLine("获取历史消息失败: ${e.message?.take(60)}")
                        emptyList()
                    }
                    val recentMessages = allMessages.takeLast(20)

                    val assembled = buildDecompositionFirstAssembled(
                        query = trimmed,
                        recentMessages = recentMessages,
                        selectedChunks = selected,
                        promptCtx = promptCtx,
                        classicalMode = classicalMode,
                        diag = diag,
                    )
                    val systemPrompt = assembled.staticSystemPrompt
                    val messagesForApi = attachDynamicPrefix(recentMessages, assembled.dynamicUserPrefix)

                    diag.appendLine("--- 上下文 ---")
                    diag.appendLine("轻量检索块: ${selected.size}")
                    diag.appendLine("静态前缀(Cache): ${systemPrompt.length}字")
                    diag.appendLine("动态注入(@D): ${assembled.dynamicUserPrefix.length}字")
                    diag.appendLine("历史消息: ${recentMessages.size}条")
                    _diagnostic.value = diag.toString()

                    _tokenEstimate.value = "约" + String.format("%,d", (systemPrompt.length + assembled.dynamicUserPrefix.length + recentMessages.sumOf { it.content.length }) / 2) + " tokens"

                    startStreamingResponse(
                        convId = convId,
                        recentMessages = messagesForApi,
                        systemPrompt = systemPrompt,
                        turnCitations = CitationParser.fromChunks(selected, bookId),
                    )
                    return@launch
                }

                // ── Hybrid RRF RAG pipeline ──
                if (mainDecomposed && antiSpoilerActive) {
                    diag.appendLine("防剧透已开启：跳过全书拆书总结，改走进度截断混合检索")
                }
                // Step 1: Query expansion (+ classical term bridging when in classical/history mode)
                val expandStart = System.currentTimeMillis()
                val llmQueries = try {
                    val expanded = deepSeekClient.expandQuery(
                        userQuery = trimmed,
                        classicalMode = classicalMode,
                        bookTitle = _book.value?.title.orEmpty(),
                    )
                    expanded.getOrDefault(listOf(trimmed))
                } catch (e: Exception) {
                    diag.appendLine("查询扩展失败: ${e.message?.take(60)}，回退到原查询")
                    listOf(trimmed)
                }
                val queries = if (classicalMode) {
                    (listOf(trimmed) + llmQueries + ClassicalQueryBridger.bridgeLocalTerms(trimmed, promptCtx.aliasMap))
                        .map { it.trim() }
                        .filter { it.isNotEmpty() }
                        .distinct()
                        .take(6)
                } else {
                    (listOf(trimmed) + llmQueries)
                        .map { it.trim() }
                        .filter { it.isNotEmpty() }
                        .distinct()
                        .take(4)
                }
                val expandMs = System.currentTimeMillis() - expandStart
                diag.appendLine("查询扩展: ${expandMs}ms, ${queries.size}个查询")
                diag.appendLine("  查询: ${queries.joinToString(" | ")}")
                _diagnostic.value = diag.toString()

                // Step 2: True Hybrid RRF search (BM25 + vector)
                val searchStart = System.currentTimeMillis()
                var candidates = try {
                    chatRepository.searchChunks(
                        bookIds = _importedBookIds.value,
                        queries = queries,
                        topK = RETRIEVAL_TOPK,
                        preferEarlierChunks = isTemporal,
                        maxChunkIndexByBook = spoilerLimitMap,
                        bm25Weight = bm25Weight,
                        vectorWeight = vectorWeight,
                    )
                } catch (e: Exception) {
                    diag.appendLine("检索失败: ${e.message?.take(60)}")
                    emptyList()
                }
                val searchMs = System.currentTimeMillis() - searchStart
                diag.appendLine("RRF混合检索: ${searchMs}ms, ${candidates.size}个候选块" +
                    if (isTemporal) " (时间优先)" else "")
                _diagnostic.value = diag.toString()

                // Step 2.5: 章节级去重 —— 防止热门章节垄断候选、跨章召回不足；同时缩小重排输入
                val dedupedCandidates = dedupByChapter(candidates, maxPerChapter = 3)
                if (dedupedCandidates.size < candidates.size) {
                    diag.appendLine("章节去重: ${candidates.size} → ${dedupedCandidates.size}块（每章最多3块）")
                    _diagnostic.value = diag.toString()
                }
                candidates = dedupedCandidates

                // Step 3: LLM reranking — 保留量按预算给足，而非固定 8 块
                val rerankedIndices: List<Int> = if (candidates.size > RERANK_TOPK) {
                    val rerankStart = System.currentTimeMillis()
                    val indices = try {
                        val result = deepSeekClient.rerankChunks(trimmed, candidates, topK = RERANK_TOPK)
                        result.getOrDefault(candidates.indices.take(RERANK_TOPK).toList())
                    } catch (e: Exception) {
                        diag.appendLine("LLM重排失败: ${e.message?.take(60)}，回退到top-${RERANK_TOPK}")
                        candidates.indices.take(RERANK_TOPK).toList()
                    }
                    val rerankMs = System.currentTimeMillis() - rerankStart
                    diag.appendLine("LLM重排: ${rerankMs}ms, 选中${indices.size}块")
                    indices
                } else {
                    candidates.indices.toList()
                }

                // Step 3.5: For temporal queries, sort selected chunks chronologically
                val selectedChunks = rerankedIndices.mapNotNull { idx ->
                    if (idx in candidates.indices) candidates[idx] else null
                }.let { chunks ->
                    if (isTemporal) {
                        val sorted = chunks.sortedBy { it.chunkIndex }
                        diag.appendLine("时间重排: 按原文顺序排列${sorted.size}块")
                        sorted
                    } else chunks
                }
                _diagnostic.value = diag.toString()

                // Log chunk content samples for debugging
                diag.appendLine("--- 选中块详情 ---")
                for ((i, chunk) in selectedChunks.withIndex()) {
                    val titlePart = if (chunk.chapterTitle.isNotBlank()) "【${chunk.chapterTitle}】" else ""
                    val summaryPart = if (chunk.eventSummary.isNotBlank()) " [${chunk.eventSummary}]" else ""
                    val sample = chunk.content.take(80).replace('\n', ' ').trim()
                    diag.appendLine("  #${i} idx=${chunk.chunkIndex} len=${chunk.content.length}: $titlePart$summaryPart → $sample…")
                }
                _diagnostic.value = diag.toString()

                // Step 4: Get recent messages
                val allMessages = try {
                    chatRepository.getMessagesOnce(convId)
                } catch (e: Exception) {
                    diag.appendLine("获取历史消息失败: ${e.message?.take(60)}")
                    emptyList()
                }
                val recentMessages = allMessages.takeLast(20)

                // Step 5: Build static/dynamic assembled prompt (cache-aligned)
                val assembled = buildRagAssembled(
                    query = trimmed,
                    recentMessages = recentMessages,
                    selectedChunks = selectedChunks,
                    promptCtx = promptCtx,
                    antiSpoilerActive = antiSpoilerActive,
                    allowedChapterTitles = allowedChapterTitles,
                    classicalMode = classicalMode,
                    diag = diag,
                )
                val systemPrompt = assembled.staticSystemPrompt
                val messagesForApi = attachDynamicPrefix(recentMessages, assembled.dynamicUserPrefix)

                diag.appendLine("--- 上下文 ---")
                diag.appendLine("选中块: ${selectedChunks.size}")
                diag.appendLine("静态前缀(Cache): ${systemPrompt.length}字")
                diag.appendLine("动态注入(@D): ${assembled.dynamicUserPrefix.length}字")
                diag.appendLine("历史消息: ${recentMessages.size}条")
                diag.appendLine("总估算: ~${(systemPrompt.length + assembled.dynamicUserPrefix.length + recentMessages.sumOf { it.content.length }) / 2} tokens")
                _diagnostic.value = diag.toString()

                // Update token estimate for the thinking bubble
                val estTokens = (systemPrompt.length + assembled.dynamicUserPrefix.length + recentMessages.sumOf { it.content.length }) / 2
                _tokenEstimate.value = "约" + String.format("%,d", estTokens) + " tokens"

                // Step 6: Stream response
                startStreamingResponse(
                    convId = convId,
                    recentMessages = messagesForApi,
                    systemPrompt = systemPrompt,
                    turnCitations = CitationParser.fromChunks(selectedChunks, bookId),
                )
            } catch (e: Exception) {
                // Top-level catch: ensure user always sees an error
                _isThinking.value = false
                _isStreaming.value = false
                _activeConversationId.value = null
                val errMsg = "[系统错误] ${e.message}\n${e.stackTraceToString().take(300)}"
                try {
                    chatRepository.addMessage(convId, "assistant", errMsg)
                } catch (_: Exception) {}
                _diagnostic.value = _diagnostic.value + "\n!!! 致命错误: ${e.message}"
            }
        }
    }

    fun toggleConversationDrawer() {
        _showConversationDrawer.value = !_showConversationDrawer.value
    }

    fun setInputText(text: String) {
        _inputText.value = text
        apiKeyManager.setChatInputText(bookId, text)
    }

    fun toggleChapterFilter(chapter: String) {
        val current = _chapterFilter.value.toMutableSet()
        if (chapter in current) current.remove(chapter) else current.add(chapter)
        _chapterFilter.value = current
    }

    fun clearChapterFilter() {
        _chapterFilter.value = emptySet()
    }

    fun toggleShowReasoning() {
        _showReasoning.value = !_showReasoning.value
    }

    fun toggleAntiSpoiler() {
        val next = !_antiSpoilerEnabled.value
        _antiSpoilerEnabled.value = next
        apiKeyManager.setAntiSpoilerEnabled(bookId, next)
        if (next) {
            viewModelScope.launch {
                refreshSpoilerCutoff()
            }
        }
    }

    private suspend fun refreshSpoilerCutoff(preloadedBook: Book? = null): SpoilerCutoff? {
        return try {
            val latestBook = preloadedBook ?: bookRepository.getBookById(bookId)?.also {
                _book.value = it
                bookMetaCache[bookId] = it
            } ?: _book.value ?: return null
            val positions = chatRepository.getChunksForBooks(setOf(bookId))
                .map { ChunkPosition(it.chunkIndex, it.chapterTitle) }
            val cutoff = SpoilerFilter.resolveCutoff(
                locatorJson = latestBook.currentLocator,
                currentPage = latestBook.currentPage,
                totalPages = latestBook.totalPages,
                chunks = positions,
            )
            _spoilerCutoff.value = cutoff
            cutoff
        } catch (_: Exception) {
            null
        }
    }

    fun showImportDialog() {
        _showImportDialog.value = true
        viewModelScope.launch {
            _decomposedBookIds.value = try {
                decompositionDao.getDoneBookIds().toSet()
            } catch (_: Exception) { emptySet() }
        }
    }
    fun dismissImportDialog() { _showImportDialog.value = false }

    fun importBook(importBookId: Long) {
        if (_importedBookIds.value.contains(importBookId)) return
        viewModelScope.launch {
            chatRepository.ensureIndexed(importBookId)
            launch { chatRepository.ensureEmbedded(importBookId) }
            val importedBook = bookRepository.getBookById(importBookId)
            if (importedBook != null) {
                bookMetaCache[importBookId] = importedBook
                if (apiKeyManager.isBgEventSummaryEnabled()) {
                    generateMissingSummaries(importBookId, importedBook.title)
                }
            }
            _importedBookIds.value = _importedBookIds.value + importBookId
            // Load chapters for the newly imported book
            try {
                val chapters = chatRepository.getDistinctChapters(importBookId)
                val map = _allChapters.value.toMutableMap()
                map[importBookId] = chapters
                _allChapters.value = map
            } catch (_: Exception) {}
        }
    }

    fun removeImportedBook(removeBookId: Long) {
        if (removeBookId == bookId) return
        bookMetaCache.remove(removeBookId)
        _importedBookIds.value = _importedBookIds.value - removeBookId
    }

    fun exportConversation(): String {
        val convId = _selectedConversationId.value ?: return ""
        var result = ""
        kotlinx.coroutines.runBlocking {
            result = chatRepository.exportConversation(convId)
        }
        return result
    }

    // ── Event summary generation ───────────────────────────────────────────

    /**
     * 临时将动态上下文（绿灯世界书 + 本轮 RAG 片段）附加到发给 API 的最后一条 user 消息前。
     * 不会修改落盘的 chat_messages，UI 记录保持纯净。
     */
    private fun attachDynamicPrefix(messages: List<ChatMessage>, dynamicPrefix: String): List<ChatMessage> {
        if (dynamicPrefix.isBlank() || messages.isEmpty()) return messages
        val lastUserIdx = messages.indexOfLast { it.role == "user" }
        if (lastUserIdx < 0) return messages
        val mutable = messages.toMutableList()
        val target = mutable[lastUserIdx]
        mutable[lastUserIdx] = target.copy(
            content = "$dynamicPrefix\n\n━━━ 用户提问 ━━━\n${target.content}"
        )
        return mutable
    }

    private suspend fun loadPromptContext(): LoadedPromptContext {
        val activeProfile = promptPresetRepository.getActiveProfile()
        val activeBlocks = promptPresetRepository.getActiveStackBlocks()
        val bookTags = try {
            tagRepository.getTagsForBookSync(bookId).map { it.name }.toSet()
        } catch (_: Exception) {
            emptySet()
        }
        val applicableLore = try {
            lorebookRepository.getApplicableEntries(bookId, bookTags)
        } catch (_: Exception) {
            emptyList()
        }
        val aliasMap = LorebookMatcher.buildAliasMap(applicableLore)
        return LoadedPromptContext(
            activeProfile = activeProfile,
            activeBlocks = activeBlocks,
            bookTags = bookTags,
            applicableLore = applicableLore,
            aliasMap = aliasMap,
        )
    }

    /**
     * 统一读取全局前置立场、当前激活方案包积木与三级世界书，按静动分离原则组装。
     */
    private fun assembleWithStack(
        query: String,
        recentMessages: List<ChatMessage>,
        chunksForScan: List<BookChunk>,
        staticBookContext: String,
        dynamicRagContext: String,
        promptCtx: LoadedPromptContext,
        diag: StringBuilder,
    ): AssembledPrompt {
        val metaVars = mapOf(
            "book_title" to (_book.value?.title.orEmpty()),
            "author" to (_book.value?.author.orEmpty()),
        )
        val scanText = buildString {
            append(query).append('\n')
            recentMessages.takeLast(2).forEach { append(it.content).append('\n') }
            chunksForScan.take(12).forEach {
                if (it.chapterTitle.isNotBlank()) append(it.chapterTitle).append(' ')
                if (it.eventSummary.isNotBlank()) append(it.eventSummary).append(' ')
            }
        }
        val matchedLore = LorebookMatcher.match(promptCtx.applicableLore, scanText)
        diag.appendLine(
            "编排栈: 方案=${promptCtx.activeProfile.name} · 积木=${promptCtx.activeBlocks.size}块 · 世界书(蓝${matchedLore.constantEntries.size}/绿${matchedLore.triggeredEntries.size})"
        )
        return PromptStackAssembler.assemble(
            globalStance = "",
            activeBlocks = promptCtx.activeBlocks,
            matchedLore = matchedLore,
            staticBookContext = staticBookContext,
            dynamicRagContext = dynamicRagContext,
            variables = metaVars,
        )
    }

    /**
     * Build assembled prompt for chapter-filter mode.
     * 指定章节全文固定不变 → 全部放进 staticSystemPrompt，连续追问吃满前缀缓存。
     */
    private suspend fun buildChapterFilterAssembled(
        query: String,
        recentMessages: List<ChatMessage>,
        chunks: List<BookChunk>,
        promptCtx: LoadedPromptContext,
        diag: StringBuilder,
    ): AssembledPrompt {
        val sb = StringBuilder()
        sb.append("用户指定了以下章节，请基于这些章节的完整内容回答问题：\n\n")

        // 已拆过的书：注入拆书结果作为全书背景（便于回答时定位情节与人物）
        appendDecompositionContext(sb)

        var charUsed = sb.length
        val chaptersInOrder = chunks.map { it.chapterTitle }.distinct()

        sb.append("━━━ 指定章节：${chaptersInOrder.joinToString("、")} ━━━\n")

        // Show book context for each chunk's book
        for ((bid, group) in chunks.groupBy { it.bookId }) {
            val meta = bookMetaCache[bid] ?: continue
            sb.append("【《${meta.title}》")
            if (meta.author.isNotBlank()) sb.append(" / ${meta.author}")
            val totalChunks = try { chatRepository.getChunkCount(bid) } catch (_: Exception) { 0 }
            if (totalChunks > 0) sb.append(" · 共" + String.format("%,d", totalChunks) + "段，本页展示" + group.size + "段")
            sb.append("】\n")
        }
        charUsed = sb.length

        for (chunk in chunks) {
            if (charUsed >= MAX_CONTEXT_CHARS - HISTORY_BUDGET) break
            val header = buildString {
                if (chunk.chapterTitle.isNotBlank())
                    append("【${chunk.chapterTitle}】")
                if (chunk.eventSummary.isNotBlank())
                    append(" [${chunk.eventSummary}]")
            }
            val block = (if (header.isNotBlank()) "$header\n" else "") + chunk.content + "\n\n"
            val remaining = (MAX_CONTEXT_CHARS - HISTORY_BUDGET) - charUsed
            val text = if (block.length <= remaining) block else block.take(remaining) + "…\n"
            sb.append(text)
            charUsed = sb.length
        }

        sb.append("\n回答指引：1) 优先引用以上章节中的具体内容作为依据；")
        sb.append("2) 使用中文回复；")
        sb.append("3) 明确标注信息来源（如'根据第X章'）。")
        return assembleWithStack(
            query = query,
            recentMessages = recentMessages,
            chunksForScan = chunks,
            staticBookContext = sb.toString(),
            dynamicRagContext = "",
            promptCtx = promptCtx,
            diag = diag,
        )
    }

    fun sendMessageWithSelectionContext(
        question: String,
        selectedText: String,
        chapterTitle: String,
    ) {
        val q = question.trim()
        if (q.isEmpty()) return
        val snippet = selectedText.trim().take(200).let { if (selectedText.trim().length > 200) "$it…" else it }
        val chPart = if (chapterTitle.isNotBlank()) "（$chapterTitle）" else ""
        val combined = if (snippet.isNotEmpty()) {
            "针对选段$chPart：「$snippet」\n\n$q"
        } else {
            q
        }
        sendMessage(combined)
    }

    /**
     * P1-b 划词快捷动作：单轮轻量检索（跳过 LLM 扩展/重排），渲染 P0 `SELECTION_ACTION` 预设并流式回答。
     */
    fun sendSelectionAction(
        preset: PromptPreset,
        selectedText: String,
        chapterTitle: String,
    ) {
        val cleanText = selectedText.trim()
        if (cleanText.isEmpty()) return

        viewModelScope.launch {
            val convId = try {
                ensureActiveConversation()
            } catch (e: Exception) {
                _diagnostic.value = "创建对话失败: ${e.message}"
                return@launch
            }
            _activeConversationId.value = convId
            try {
                val preview = cleanText.take(160).let { if (cleanText.length > 160) "$it…" else it }
                val chLabel = if (chapterTitle.isNotBlank()) "（$chapterTitle）" else ""
                chatRepository.addMessage(convId, "user", "【${preset.name}】$chLabel\n「$preview」")
                _isThinking.value = true

                if (_book.value == null && bookId > 0L) {
                    val b = bookRepository.getBookById(bookId)
                    _book.value = b
                    if (b != null) bookMetaCache[bookId] = b
                }
                if (_importedBookIds.value.isEmpty() && bookId > 0L) {
                    _importedBookIds.value = setOf(bookId)
                }

                try {
                    chatRepository.ensureIndexed(bookId)
                } catch (_: Exception) {}

                val promptCtx = loadPromptContext()
                val activeCutoff = if (_antiSpoilerEnabled.value) refreshSpoilerCutoff() else null
                val antiSpoilerActive = _antiSpoilerEnabled.value && activeCutoff != null
                val spoilerLimitMap = if (antiSpoilerActive && activeCutoff != null) {
                    mapOf(bookId to activeCutoff.maxChunkIndex)
                } else {
                    emptyMap()
                }

                val lightTopK = if (preset.id == PromptKeys.SELECTION_CHARACTER_LOOKUP) 12 else 4
                val retrieved = try {
                    chatRepository.searchChunks(
                        bookIds = setOf(bookId),
                        queries = listOf(cleanText.take(120)),
                        topK = lightTopK,
                        preferEarlierChunks = false,
                        maxChunkIndexByBook = spoilerLimitMap,
                    )
                } catch (_: Exception) {
                    emptyList()
                }

                val variables = mapOf(
                    "book_title" to (_book.value?.title.orEmpty()),
                    "author" to (_book.value?.author.orEmpty()),
                    "chapter_title" to chapterTitle.ifBlank { "未知章节" },
                    "selected_text" to cleanText.take(2_000),
                )
                val rendered = promptPresetRepository.resolveTemplate(preset.id, variables)
                val dynamicSb = StringBuilder()
                if (rendered.systemPrompt.isNotBlank()) {
                    dynamicSb.append("━━━ 快捷动作要求 ━━━\n").append(rendered.systemPrompt.trim()).append("\n\n")
                }
                if (rendered.userPrompt.isNotBlank()) {
                    dynamicSb.append(rendered.userPrompt.trim()).append("\n\n")
                }
                if (retrieved.isNotEmpty()) {
                    dynamicSb.append("━━━ 书中相关原文参考 ━━━\n")
                    for (chunk in retrieved.take(lightTopK)) {
                        val header = if (chunk.chapterTitle.isNotBlank()) "【${chunk.chapterTitle}】\n" else ""
                        dynamicSb.append(header).append(chunk.content.take(900)).append("\n\n")
                    }
                }
                if (antiSpoilerActive) {
                    dynamicSb.append("防剧透约束：当前已截断至读者当前阅读进度，严禁推测或剧透未读章节的后续剧情、结局或身份反转。\n")
                }

                val allMessages = try {
                    chatRepository.getMessagesOnce(convId)
                } catch (_: Exception) {
                    emptyList()
                }
                val recentMessages = allMessages.takeLast(12)
                val assembled = assembleWithStack(
                    query = cleanText.take(120),
                    recentMessages = recentMessages,
                    chunksForScan = retrieved,
                    staticBookContext = "",
                    dynamicRagContext = dynamicSb.toString(),
                    promptCtx = promptCtx,
                    diag = StringBuilder(),
                )
                val messagesForApi = attachDynamicPrefix(recentMessages, assembled.dynamicUserPrefix)
                val estTokens = (assembled.staticSystemPrompt.length + assembled.dynamicUserPrefix.length + recentMessages.sumOf { it.content.length }) / 2
                _tokenEstimate.value = "约" + String.format("%,d", estTokens) + " tokens"

                startStreamingResponse(
                    convId = convId,
                    recentMessages = messagesForApi,
                    systemPrompt = assembled.staticSystemPrompt,
                    turnCitations = CitationParser.fromChunks(retrieved, bookId),
                )
            } catch (e: Exception) {
                _isThinking.value = false
                _isStreaming.value = false
                _activeConversationId.value = null
                _activeTurnCitations.value = emptyList()
                try {
                    chatRepository.addMessage(convId, "assistant", "[错误] ${e.message}")
                } catch (_: Exception) {}
            }
        }
    }

    /**
     * Shared streaming-launch block used by both the chapter-filter and BM25 pipelines.
     * Switches UI state from thinking → streaming, then invokes [DeepSeekClient.streamChat].
     */
    private fun startStreamingResponse(
        convId: Long,
        recentMessages: List<ChatMessage>,
        systemPrompt: String,
        turnCitations: List<CitationRef> = emptyList(),
    ) {
        _activeTurnCitations.value = turnCitations
        _streamingContent.value = ""
        _reasoningContent.value = ""
        _thinkingTimeMs.value = 0L
        _isReasoning.value = false
        _showReasoning.value = false
        _isStreaming.value = true
        thinkingStartMs = 0L
        _isThinking.value = false
        _streamingContent.value = "▊"

        val fullContent = StringBuilder()
        var streamTokenCount = 0
        deepSeekClient.streamChat(
            messages = recentMessages,
            systemPrompt = systemPrompt,
            onToken = { token ->
                if (thinkingStartMs > 0L && _thinkingTimeMs.value == 0L) {
                    _thinkingTimeMs.value = System.currentTimeMillis() - thinkingStartMs
                    _isReasoning.value = false
                }
                fullContent.append(token)
                if (_streamingContent.value == "▊") {
                    _streamingContent.value = token
                } else {
                    _streamingContent.value += token
                }
                streamTokenCount++
                if (streamTokenCount % 5 == 0) {
                    _tokenEstimate.value = "已消耗 " + String.format("%,d", streamTokenCount) + " tokens"
                }
            },
            onReasoningToken = { reasoning ->
                if (thinkingStartMs == 0L) {
                    thinkingStartMs = System.currentTimeMillis()
                    _isReasoning.value = true
                    _showReasoning.value = true
                }
                _reasoningContent.value = _reasoningContent.value + reasoning
            },
            onComplete = {
                viewModelScope.launch {
                    val reasoningText = _reasoningContent.value
                    val finalContent = if (reasoningText.isNotEmpty()) {
                        "[思考过程]\n$reasoningText\n[正文]\n${fullContent}"
                    } else {
                        fullContent.toString()
                    }
                    val savedMsgId = chatRepository.addMessage(convId, "assistant", finalContent)
                    if (turnCitations.isNotEmpty()) {
                        _messageCitations.value = _messageCitations.value + (savedMsgId to turnCitations)
                    }
                    _activeTurnCitations.value = emptyList()
                    _streamingContent.value = ""
                    _reasoningContent.value = ""
                    _isStreaming.value = false
                    _isReasoning.value = false
                    _thinkingTimeMs.value = 0L
                    _tokenEstimate.value = ""
                    _activeConversationId.value = null
                }
            },
            onError = { error ->
                viewModelScope.launch {
                    val errMsg = "[错误] ${error.message}"
                    chatRepository.addMessage(convId, "assistant", errMsg)
                    _activeTurnCitations.value = emptyList()
                    _streamingContent.value = ""
                    _reasoningContent.value = ""
                    _isStreaming.value = false
                    _isReasoning.value = false
                    _thinkingTimeMs.value = 0L
                    _tokenEstimate.value = ""
                    _activeConversationId.value = null
                }
            },
            onDiagnostic = { d ->
                _diagnostic.value = _diagnostic.value + "\n" + d
            },
        )
    }

    /**
     * Generate event summaries for chunks that don't have them yet.
     * Processes in batches of 10 to keep individual API calls small.
     * Runs in background; doesn't block the main flow.
     */
    private suspend fun generateMissingSummaries(bookId: Long, bookTitle: String) {
        try {
            var totalProcessed = 0
            while (true) {
                val unsummarized = chatRepository.getUnsummarizedChunks(bookId, limit = 10)
                if (unsummarized.isEmpty()) break

                val batch = unsummarized.map { it.id to it.content }
                val result = deepSeekClient.generateEventSummaries(bookTitle, batch)
                val summaries = result.getOrDefault(emptyMap())

                for ((chunkId, summary) in summaries) {
                    chatRepository.updateChunkEventSummary(chunkId, summary)
                }
                totalProcessed += summaries.size

                // 摘要生成后回填向量，让语义检索也能利用摘要信号（否则摘要只在 BM25 下生效）
                if (summaries.isNotEmpty()) {
                    try {
                        chatRepository.reembedChunks(bookId, summaries.keys.toList())
                    } catch (_: Exception) {}
                }

                // 仅在加载页显示摘要进度（原地更新，串行化避免与向量进度竞态）
                if (_diagnostic.value.contains("书籍加载")) {
                    setDiagnosticLine("事件摘要:", "事件摘要: 已生成 $totalProcessed 块")
                }
            }
            if (totalProcessed > 0) {
                setDiagnosticLine("事件摘要:", "事件摘要完成: $totalProcessed 块")
            }
        } catch (e: Exception) {
            // Non-fatal: summaries are optional
            setDiagnosticLine("摘要:", "摘要生成跳过: ${e.message?.take(80)}")
        }
    }

    // ── Temporal query detection ───────────────────────────────────────────

    private fun isTemporalQuery(query: String): Boolean {
        return TEMPORAL_PATTERNS.any { pattern ->
            pattern.containsMatchIn(query)
        }
    }

    // ── AI 拆书结果注入 ──────────────────────────────────────────────

    /**
     * 对已拆过的书（status = done），把拆书结果（全书总结 + 逐章梗概）作为优先上下文
     * 注入系统提示词。拆书结果是比原始检索段落更精炼、更全面的信息源，应优先参考。
     */
    private suspend fun appendDecompositionContext(sb: StringBuilder) {
        var used = 0
        for (bid in _importedBookIds.value) {
            if (used >= DECOMPOSITION_BUDGET) break
            val entity = try {
                decompositionDao.getByBookId(bid)
            } catch (_: Exception) { null } ?: continue
            if (entity.status != "done") continue
            val meta = bookMetaCache[bid] ?: continue

            val block = buildDecompositionBlock(meta.title, entity)
            val remaining = DECOMPOSITION_BUDGET - used
            val text = if (block.length <= remaining) block else block.take(remaining) + "…\n"
            sb.append(text)
            used += text.length
        }
    }

    private fun buildDecompositionBlock(title: String, entity: BookDecompositionEntity): String {
        val sb = StringBuilder()
        sb.append("━━━ 《$title》 AI拆书结果（优先参考） ━━━\n")
        if (entity.bookSummary.isNotBlank()) {
            sb.append("【全书总结】\n").append(entity.bookSummary.trim()).append("\n\n")
        }
        // deep 档模块（按书类型与 5 模态取标题，避免"人物关系"等小说向标题套在理工教材/社科上）
        val titles = DecomposePrompts.deepModules(entity.bookType, entity.modality).associateBy { it.key }
        listOf(
            "characters" to entity.charactersJson,
            "timeline" to entity.timelineJson,
            "quotes" to entity.quotesJson,
            "characterBios" to entity.characterBiosJson,
            "worldSetting" to entity.worldSettingJson,
            "extendedReading" to entity.extendedReadingJson,
        ).forEach { (key, content) ->
            if (content.isNotBlank()) {
                sb.append("【").append(titles[key]?.title ?: key).append("】\n")
                    .append(content.trim()).append("\n\n")
            }
        }
        val chapters = parseDecomposedChapters(entity.chapterSummariesJson)
        if (chapters.isNotEmpty()) {
            sb.append("【逐章梗概】\n")
            for (ch in chapters) {
                sb.append("· ${ch.title}：${ch.summary}")
                if (ch.events.isNotBlank()) sb.append("（关键事件：${ch.events}）")
                sb.append("\n")
            }
            sb.append("\n")
        }
        sb.append("━━━━━━━━━━━━━━━━━━━━\n")
        return sb.toString()
    }

    private fun parseDecomposedChapters(json: String): List<DecomposedChapter> {
        val chapters = mutableListOf<DecomposedChapter>()
        try {
            val arr = JSONArray(json)
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val title = obj.optString("title")
                val summary = obj.optString("summary")
                if (title.isNotBlank() && summary.isNotBlank()) {
                    chapters.add(
                        DecomposedChapter(
                            title = title,
                            summary = summary,
                            events = obj.optString("events", ""),
                            characters = obj.optString("characters", ""),
                        )
                    )
                }
            }
        } catch (_: Exception) { }
        return chapters
    }

    // ── 拆书优先模式：提示词构建 ─────────────────────────────────────

    /**
     * 拆书优先模式的静动分离组装：
     * - staticBookContext：拆书全局模块（不含动态命中章梗概，保持多轮追问前缀 100% 恒定）+ 真实章节目录；
     * - dynamicRagContext：本轮轻量检索的原文片段 + 紧凑回答指引。
     */
    private suspend fun buildLongArcAssembled(
        query: String,
        recentMessages: List<ChatMessage>,
        arc: LongArcResult,
        decomposedChapterMatches: List<DecomposedChapter>,
        ledgerMatches: List<com.ebookreader.data.local.entity.ChapterEntityLedgerEntity>,
        promptCtx: LoadedPromptContext,
        antiSpoilerActive: Boolean,
        allowedChapterTitles: Set<String>?,
        classicalMode: Boolean,
        diag: StringBuilder,
    ): AssembledPrompt {
        val staticSb = StringBuilder()
        if (!antiSpoilerActive) {
            appendDecompositionContext(staticSb)
        }
        appendChapterDirectory(staticSb, bookId, allowedChapterTitles)

        val dynamicSb = StringBuilder()
        var charUsed = staticSb.length
        dynamicSb.append("━━━ L0 跨章长线实体追踪（已按时序分桶覆盖首尾） ━━━\n")
        dynamicSb.append(arc.appearanceMapText).append("\n\n")
        charUsed += dynamicSb.length

        if (ledgerMatches.isNotEmpty()) {
            dynamicSb.append("【L2 结构化实体-章节倒排账本（精确过滤）】\n")
            for (row in ledgerMatches) {
                if (charUsed >= MAX_CONTEXT_CHARS - HISTORY_BUDGET - 8_000) break
                val line = buildString {
                    append("· 【${row.chapterTitle}】${row.entityName}（${row.entityType}）：${row.roleOrAction}")
                    if (row.quoteSnippet.isNotBlank()) append("｜原句：「${row.quoteSnippet}」")
                    append("\n")
                }
                dynamicSb.append(line)
                charUsed += line.length
            }
            dynamicSb.append("\n")
        }

        if (decomposedChapterMatches.isNotEmpty()) {
            dynamicSb.append("【已拆书章节事件账本（仅含目标实体）】\n")
            for (ch in decomposedChapterMatches) {
                if (charUsed >= MAX_CONTEXT_CHARS - HISTORY_BUDGET - 6_000) break
                val line = buildString {
                    append("· ${ch.title}：${ch.summary}")
                    if (ch.events.isNotBlank()) append("（关键事件：${ch.events}）")
                    append("\n")
                }
                dynamicSb.append(line)
                charUsed += line.length
            }
            dynamicSb.append("\n")
        }

        dynamicSb.append("【分阶段原文窗口（按章节先后排列）】\n")
        for (window in arc.windows) {
            if (charUsed >= MAX_CONTEXT_CHARS - HISTORY_BUDGET) break
            val header = buildString {
                if (window.chunk.bookTitle.isNotBlank()) append("《${window.chunk.bookTitle}》 ")
                if (window.chunk.chapterTitle.isNotBlank()) append("【${window.chunk.chapterTitle}】")
                append("（阶段${window.bucketIndex + 1} · 命中${window.mentionCount}次）")
            }
            val block = "$header\n${window.snippet}\n\n"
            val remaining = (MAX_CONTEXT_CHARS - HISTORY_BUDGET) - charUsed
            val text = if (block.length <= remaining) block else block.take(remaining) + "…\n"
            dynamicSb.append(text)
            charUsed += text.length
        }

        dynamicSb.append("\n回答指引：1) 严格按章节时间顺序串联目标实体（含归并别名）从首次出场到末次出场的完整经历；2) 剥离事后回忆与当下发生，明确标注真实章节出处；3) 文末单列材料未覆盖的阶段或未回收伏笔。")
        if (antiSpoilerActive) {
            dynamicSb.append("\n防剧透约束：当前已截断至读者当前阅读进度，严禁推测或剧透未读章节的后续剧情、结局或身份反转。")
        }
        if (classicalMode) {
            dynamicSb.append("\n史料约束：重要论断尽量摘引简短原文并注明卷篇/章节出处，区分史料直书与后世评价。")
        }

        return assembleWithStack(
            query = query,
            recentMessages = recentMessages,
            chunksForScan = arc.windows.map { it.chunk },
            staticBookContext = staticSb.toString(),
            dynamicRagContext = dynamicSb.toString(),
            promptCtx = promptCtx,
            diag = diag,
        )
    }

    private suspend fun buildDecompositionFirstAssembled(
        query: String,
        recentMessages: List<ChatMessage>,
        selectedChunks: List<BookChunk>,
        promptCtx: LoadedPromptContext,
        classicalMode: Boolean,
        diag: StringBuilder,
    ): AssembledPrompt {
        val staticSb = StringBuilder()
        // 拆书全局模块（静态，吃满前缀缓存）
        appendDecompositionFirstContext(staticSb, emptyList())
        // 注入主书章节目录，供 LLM 引用真实章节名，避免编造不存在的章节号
        appendChapterDirectory(staticSb, bookId)

        val dynamicSb = StringBuilder()
        var charUsed = staticSb.length

        val booksWithChunks = selectedChunks.groupBy { it.bookId }
        for ((bid, chunks) in booksWithChunks) {
            val meta = bookMetaCache[bid] ?: continue
            if (charUsed >= MAX_CONTEXT_CHARS - HISTORY_BUDGET) break

            dynamicSb.append("━━━ 《${meta.title}》")
            if (meta.author.isNotBlank()) dynamicSb.append(" / ${meta.author}")
            dynamicSb.append(" （本轮相关原文片段） ━━━\n")

            for (chunk in chunks) {
                if (charUsed >= MAX_CONTEXT_CHARS - HISTORY_BUDGET) break
                val header = buildString {
                    if (chunk.chapterTitle.isNotBlank())
                        append("【${chunk.chapterTitle}】")
                    if (chunk.eventSummary.isNotBlank())
                        append(" [${chunk.eventSummary}]")
                }
                val block = (if (header.isNotBlank()) "$header\n" else "") + chunk.content + "\n\n"
                val remaining = (MAX_CONTEXT_CHARS - HISTORY_BUDGET) - charUsed
                val text = if (block.length <= remaining) block else block.take(remaining) + "…\n"
                dynamicSb.append(text)
                charUsed += text.length
            }
        }

        if (staticSb.isBlank() && dynamicSb.isBlank()) {
            dynamicSb.append("（暂无书籍内容可供参考。请以通用模式回答用户问题。）\n")
        }

        dynamicSb.append("\n回答指引：优先引用上述拆书结果与本轮原文片段；使用中文回复并明确标注出处（如'据《XXX》第X章'），多书时请勿混淆。")
        if (classicalMode) {
            dynamicSb.append("\n史料约束：重要论断尽量摘引简短原文并注明卷篇/章节出处，区分史料直书与后世评价。")
        }
        return assembleWithStack(
            query = query,
            recentMessages = recentMessages,
            chunksForScan = selectedChunks,
            staticBookContext = staticSb.toString(),
            dynamicRagContext = dynamicSb.toString(),
            promptCtx = promptCtx,
            diag = diag,
        )
    }

    /**
     * 拆书优先模式：对已拆书（status=done）的书，注入拆书全局模块（全书总结 + 人物/时间线/
     * 世界观/人物小传/金句）+ 命中章节的逐章梗概（按需取章，避免 deep 档整本梗概撑爆上下文）。
     */
    private suspend fun appendDecompositionFirstContext(sb: StringBuilder, selectedChunks: List<BookChunk>) {
        var used = 0
        for (bid in _importedBookIds.value) {
            if (used >= DECOMPOSITION_FIRST_BUDGET) break
            val entity = try {
                decompositionDao.getByBookId(bid)
            } catch (_: Exception) { null } ?: continue
            if (entity.status != "done") continue
            val meta = bookMetaCache[bid] ?: continue

            val hitTitles = selectedChunks.asSequence()
                .filter { it.bookId == bid && it.chapterTitle.isNotBlank() }
                .map { it.chapterTitle }
                .toSet()

            val block = buildDecompositionFirstBlock(meta.title, entity, hitTitles)
            val remaining = DECOMPOSITION_FIRST_BUDGET - used
            val text = if (block.length <= remaining) block else block.take(remaining) + "…\n"
            sb.append(text)
            used += text.length
        }
    }

    /**
     * 构建拆书优先的拆书结果块：全书总结 + 人物/时间线/世界观/人物小传/金句（全局模块，
     * 不带拓展阅读，避免无关 token）+ 命中章节的逐章梗概。
     */
    private fun buildDecompositionFirstBlock(title: String, entity: BookDecompositionEntity, hitTitles: Set<String>): String {
        val sb = StringBuilder()
        sb.append("━━━ 《$title》 AI拆书结果（优先参考，全书视角） ━━━\n")
        if (entity.bookSummary.isNotBlank()) {
            sb.append("【全书总结】\n").append(entity.bookSummary.trim()).append("\n\n")
        }
        val titles = DecomposePrompts.deepModules(entity.bookType, entity.modality).associateBy { it.key }
        listOf(
            "characters" to entity.charactersJson,
            "timeline" to entity.timelineJson,
            "quotes" to entity.quotesJson,
            "characterBios" to entity.characterBiosJson,
            "worldSetting" to entity.worldSettingJson,
        ).forEach { (key, content) ->
            if (content.isNotBlank()) {
                sb.append("【").append(titles[key]?.title ?: key).append("】\n")
                    .append(content.trim()).append("\n\n")
            }
        }
        val chapters = parseDecomposedChapters(entity.chapterSummariesJson)
        val hit = chapters.filter { it.title in hitTitles }
        if (hit.isNotEmpty()) {
            sb.append("【逐章梗概（仅命中章节）】\n")
            for (ch in hit) {
                sb.append("· ${ch.title}：${ch.summary}")
                if (ch.events.isNotBlank()) sb.append("（关键事件：${ch.events}）")
                sb.append("\n")
            }
            sb.append("\n")
        }
        sb.append("━━━━━━━━━━━━━━━━━━━━\n")
        return sb.toString()
    }

    // ── System prompt builder ──────────────────────────────────────────────

    /**
     * 章节级去重：候选按相关性排序，同一章节最多保留 [maxPerChapter] 块。
     * 目的是防止单个热门章节垄断候选、挤掉其他章节，保证跨章召回更均匀。
     * 章节身份用 (bookId, chapterTitle)；标题为空时退化为逐块（各自独立）。
     */
    private fun dedupByChapter(chunks: List<BookChunk>, maxPerChapter: Int): List<BookChunk> {
        if (chunks.isEmpty() || maxPerChapter <= 0) return chunks
        val count = mutableMapOf<String, Int>()
        val result = mutableListOf<BookChunk>()
        for (c in chunks) {
            val key = if (c.chapterTitle.isNotBlank()) "${c.bookId}:${c.chapterTitle}" else "${c.bookId}:#${c.chunkIndex}"
            val n = count[key] ?: 0
            if (n < maxPerChapter) {
                count[key] = n + 1
                result.add(c)
            }
        }
        return result
    }

    /**
     * 注入主书紧凑章节目录（真实章节名列表）。检索只返回少数相关段落，LLM 为引用更早章节
     * 常凭空编造章节号（如把第 39 章误写成第 11 章）；给出全目录后 LLM 可对照真实章节名。
     */
    private suspend fun appendChapterDirectory(
        sb: StringBuilder,
        bookId: Long,
        allowedChapterTitles: Set<String>? = null,
    ) {
        val rawChapters = try { chatRepository.getDistinctChapters(bookId) } catch (_: Exception) { emptyList() }
        val chapters = if (allowedChapterTitles != null) {
            SpoilerFilter.filterChapterDirectory(rawChapters, allowedChapterTitles)
        } else {
            rawChapters
        }
        if (chapters.size <= 1) return
        val dir = StringBuilder("【章节目录】（共${chapters.size}章，引用时请使用下方真实章节名，勿编造不存在的章节号）\n")
        for (title in chapters) {
            val line = "· $title\n"
            if (dir.length + line.length > CHAPTER_DIRECTORY_BUDGET) {
                dir.append("…（其余章节略）\n")
                break
            }
            dir.append(line)
        }
        sb.append(dir).append("\n")
    }

    private suspend fun buildRagAssembled(
        query: String,
        recentMessages: List<ChatMessage>,
        selectedChunks: List<BookChunk>,
        promptCtx: LoadedPromptContext,
        antiSpoilerActive: Boolean,
        allowedChapterTitles: Set<String>?,
        classicalMode: Boolean,
        diag: StringBuilder,
    ): AssembledPrompt {
        val staticSb = StringBuilder()
        // 已拆过的书：静态背景放 system 前缀（防剧透开启时跳过，避免全书总结泄密）
        if (!antiSpoilerActive) {
            appendDecompositionContext(staticSb)
        }
        // 注入主书章节目录，供 LLM 引用真实章节名，避免编造不存在的章节号
        appendChapterDirectory(staticSb, bookId, allowedChapterTitles)

        val dynamicSb = StringBuilder()
        var charUsed = staticSb.length

        val booksWithChunks = selectedChunks.groupBy { it.bookId }

        for ((bid, chunks) in booksWithChunks) {
            val meta = bookMetaCache[bid] ?: continue
            if (charUsed >= MAX_CONTEXT_CHARS - HISTORY_BUDGET) break

            dynamicSb.append("━━━ 《${meta.title}》")
            if (meta.author.isNotBlank()) dynamicSb.append(" / ${meta.author}")
            val totalChunks = try { chatRepository.getChunkCount(bid) } catch (_: Exception) { 0 }
            if (totalChunks > 0) dynamicSb.append(" （共${totalChunks}段，本轮检索${chunks.size}段）")
            dynamicSb.append(" ━━━\n")

            for (chunk in chunks) {
                if (charUsed >= MAX_CONTEXT_CHARS - HISTORY_BUDGET) break
                val header = buildString {
                    if (chunk.chapterTitle.isNotBlank())
                        append("【${chunk.chapterTitle}】")
                    if (chunk.eventSummary.isNotBlank())
                        append(" [${chunk.eventSummary}]")
                }
                val block = (if (header.isNotBlank()) "$header\n" else "") + chunk.content + "\n\n"
                val remaining = (MAX_CONTEXT_CHARS - HISTORY_BUDGET) - charUsed
                val text = if (block.length <= remaining) block else block.take(remaining) + "…\n"
                dynamicSb.append(text)
                charUsed += text.length
            }
        }

        for (bid in _importedBookIds.value) {
            if (booksWithChunks.containsKey(bid)) continue
            if (charUsed >= MAX_CONTEXT_CHARS - HISTORY_BUDGET - 500) break
            val meta = bookMetaCache[bid] ?: continue

            dynamicSb.append("━━━ 《${meta.title}》")
            if (meta.author.isNotBlank()) dynamicSb.append(" / ${meta.author}")
            dynamicSb.append(" （全文未检索到相关段落，仅供参考）━━━\n")
            charUsed += 40

            if (bid == bookId && !antiSpoilerActive) {
                val content = try { chatRepository.getBookContent(bid) } catch (_: Exception) { "" }
                if (content.isNotBlank()) {
                    val remaining = (MAX_CONTEXT_CHARS - HISTORY_BUDGET) - charUsed - 200
                    val headSize = minOf(PREVIEW_HEAD, remaining / 2).coerceAtMost(content.length)
                    val tailSize = minOf(PREVIEW_TAIL, remaining - headSize).coerceAtMost(content.length)
                    dynamicSb.append("【书籍开头】\n")
                    dynamicSb.append(content.take(headSize))
                    if (content.length > headSize + tailSize) {
                        dynamicSb.append("\n\n…（共" + String.format("%,d", content.length) + "字，此处省略）…\n\n")
                    }
                    dynamicSb.append("【书籍结尾】\n")
                    dynamicSb.append(content.takeLast(tailSize))
                    dynamicSb.append("\n\n")
                    charUsed += headSize + tailSize
                }
            } else if (bid != bookId) {
                val desc = meta.description.takeIf { it.isNotBlank() }
                if (desc != null) {
                    dynamicSb.append("【简介】").append(desc.take(500)).append("\n\n")
                    charUsed += desc.take(500).length
                }
            }
        }

        if (staticSb.isBlank() && dynamicSb.isBlank()) {
            dynamicSb.append("（暂无书籍内容可供参考。请以通用模式回答用户问题。）\n")
        }

        dynamicSb.append("\n回答指引：优先引用本轮原文片段作为依据；使用中文回复并明确标注出处（如'据《XXX》第X章'），多书时请勿混淆。")
        if (antiSpoilerActive) {
            dynamicSb.append("\n防剧透约束：当前已截断至读者当前阅读进度，严禁推测或剧透未读章节的后续剧情、结局或身份反转。")
        }
        if (classicalMode) {
            dynamicSb.append("\n史料约束：重要论断尽量摘引简短原文并注明卷篇/章节出处，区分史料直书与后世评价。")
        }
        return assembleWithStack(
            query = query,
            recentMessages = recentMessages,
            chunksForScan = selectedChunks,
            staticBookContext = staticSb.toString(),
            dynamicRagContext = dynamicSb.toString(),
            promptCtx = promptCtx,
            diag = diag,
        )
    }
}
