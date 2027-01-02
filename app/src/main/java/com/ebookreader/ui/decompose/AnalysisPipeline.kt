package com.ebookreader.ui.decompose

import com.ebookreader.data.local.entity.BookDecompositionEntity
import com.ebookreader.data.local.entity.ChapterEntityLedgerEntity
import com.ebookreader.data.network.DeepSeekClient
import com.ebookreader.di.Injector
import androidx.room.withTransaction
import com.ebookreader.domain.decompose.AnalysisScope
import com.ebookreader.domain.decompose.AnalysisExporter
import com.ebookreader.domain.decompose.BookGenreProfile
import com.ebookreader.domain.decompose.ChapterSourceLoader
import com.ebookreader.domain.decompose.DecomposeJsonCodec
import com.ebookreader.domain.decompose.EntityGraphEngine
import com.ebookreader.domain.model.AnalysisDepth
import com.ebookreader.domain.model.AnalysisExtraPayload
import com.ebookreader.domain.model.AnalysisRequest
import com.ebookreader.domain.model.AnalysisSection
import com.ebookreader.domain.model.Annotation
import com.ebookreader.domain.model.AnnotationStyle
import com.ebookreader.domain.model.BookDecomposition
import com.ebookreader.domain.model.BookModality
import com.ebookreader.domain.model.ChapterEntityLedger
import com.ebookreader.domain.model.DecomposedChapter
import com.ebookreader.domain.decompose.ChapterCheckpoint
import com.ebookreader.domain.model.OutlineNode
import com.ebookreader.domain.model.SourcePassage
import com.ebookreader.domain.model.StructureView
import com.ebookreader.domain.prompt.PromptKeys
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.util.Collections
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

/** 书籍分析界面状态。 */
sealed class DecomposeState {
    data object Idle : DecomposeState()

    data class Generating(
        val done: Int,
        val total: Int,
        val currentStepText: String,
        val stageTitle: String = "正在整理",
        val reportId: Long = 0L,
        val stageIndex: Int = 1,
        val totalStages: Int = 4,
        val startedAtMs: Long = System.currentTimeMillis(),
        val activeWorkers: Int = 1,
        val recentNotes: List<String> = emptyList(),
    ) : DecomposeState()

    data class NeedsRetry(val done: Int, val total: Int, val label: String) : DecomposeState()

    data class Done(
        val decomposition: BookDecomposition,
        val allReports: List<BookDecomposition> = listOf(decomposition),
    ) : DecomposeState()

    data class Error(val message: String) : DecomposeState()
}

/** 点击句内 `[§章节]` 引用后展示的原书段落。 */
data class PassagePreview(
    val refTag: String,
    val chapterTitle: String,
    val passage: String,
    val queryHint: String = "",
)

/**
 * 书籍内容分析异步编排器：
 * - 按 `bookId` 隔离 UI 状态流，后台服务只订阅当前活跃任务流；
 * - 支持分批并发提取、中断续传、原文段落回查与静态前缀缓存对齐的并行统稿。
 */
object DecomposeEngine {

    private const val STAGE_GROUP_THRESHOLD = 30
    private const val CHECKPOINT_INTERVAL_MS = 2_500L

    private val chatRepository = Injector.chatRepository()
    // 使用独立请求队列，复用应用的连接池，避免分析任务占满阅读问答和朗读的队列。
    private val deepSeekClient by lazy {
        val dispatcher = okhttp3.Dispatcher().apply { maxRequestsPerHost = AnalysisConcurrency.MAX }
        val client = Injector.sharedOkHttpClient().newBuilder().dispatcher(dispatcher).build()
        DeepSeekClient(apiKeyManager, promptPresetRepository, client)
    }
    private val apiKeyManager = Injector.apiKeyManager()
    private val bookRepository = Injector.bookRepository()
    private val tagRepository = Injector.tagRepository()
    private val annotationRepository = Injector.annotationRepository()
    private val promptPresetRepository = Injector.promptPresetRepository()
    private val lorebookRepository = Injector.lorebookRepository()
    private val db = Injector.appDatabase()
    private val dao = db.bookDecompositionDao()
    private val entityDao = db.chapterEntityDao()
    private val keywordDao = db.bookKeywordDao()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val stateByBook = ConcurrentHashMap<Long, MutableStateFlow<DecomposeState>>()
    private val _activeTaskState = MutableStateFlow<DecomposeState>(DecomposeState.Idle)
    val activeTaskState: StateFlow<DecomposeState> = _activeTaskState.asStateFlow()

    @Volatile
    private var activeBookId: Long = -1L
    @Volatile
    private var activeReportId: Long = 0L
    private var activeJob: Job? = null
    private val retries = AnalysisRetryGate()

    fun stateForBook(bookId: Long): StateFlow<DecomposeState> =
        stateByBook.getOrPut(bookId) { MutableStateFlow(DecomposeState.Idle) }.asStateFlow()

    fun isRunningOnAnotherBook(bookId: Long): Boolean =
        activeJob?.isActive == true && activeBookId > 0L && activeBookId != bookId

    fun defaultDepth(): AnalysisDepth = AnalysisDepth.fromKey(apiKeyManager.getDecomposeTier())

    fun bookTypeLabel(type: String): String = BookGenreProfile.bookTypeLabel(type)

    @Synchronized
    private fun updateState(bookId: Long, state: DecomposeState, isTaskProgress: Boolean = false) {
        // 并发批次完成与发布进度的顺序可能不同，忽略晚到的旧计数。
        val previous = _activeTaskState.value
        if (isTaskProgress && previous is DecomposeState.Generating && state is DecomposeState.Generating &&
            state.reportId > 0 && state.reportId == previous.reportId && state.startedAtMs == previous.startedAtMs &&
            state.stageIndex == previous.stageIndex && state.stageTitle == previous.stageTitle &&
            state.total == previous.total && state.done < previous.done
        ) return
        if (bookId > 0L) {
            stateByBook.getOrPut(bookId) { MutableStateFlow(DecomposeState.Idle) }.value = state
        }
        if (isTaskProgress && bookId == activeBookId) {
            _activeTaskState.value = state
        }
    }

    fun load(bookId: Long) {
        if (activeBookId == bookId && activeJob?.isActive == true) return
        scope.launch {
            val all = dao.getAllByBookId(bookId)
            val doneList = all.filter { it.status == "done" }.map { it.toDomain() }
            if (doneList.isNotEmpty()) {
                updateState(bookId, DecomposeState.Done(doneList.first(), doneList))
            } else {
                updateState(bookId, DecomposeState.Idle)
            }
        }
    }

    fun selectReport(bookId: Long, reportId: Long) {
        scope.launch {
            val doneList = dao.getAllByBookId(bookId).filter { it.status == "done" }.map { it.toDomain() }
            val picked = doneList.firstOrNull { it.id == reportId } ?: doneList.firstOrNull()
            if (picked != null) {
                updateState(bookId, DecomposeState.Done(picked, doneList))
            }
        }
    }

    suspend fun loadEntityLedger(reportId: Long): List<ChapterEntityLedger> = withContext(Dispatchers.IO) {
        if (reportId <= 0L) emptyList()
        else entityDao.getByDecompositionId(reportId).map { it.toDomain() }
    }

    suspend fun previewModality(bookId: Long): BookModality? = withContext(Dispatchers.IO) {
        val book = bookRepository.getBookById(bookId) ?: return@withContext null
        val chunks = chatRepository.getChunksForBooks(setOf(bookId))
        val toc = chunks.map { it.chapterTitle.trim() }.filter { it.isNotEmpty() }.distinct()
        val sample = BookGenreProfile.sample(chunks) { it.content }
        val (modality, confident) = BookGenreProfile.detectModality(book.title, toc, sample)
        modality.takeIf { confident }
    }

    fun start(bookId: Long, bookType: String = "auto") {
        startAnalysis(bookId, AnalysisRequest(bookType = bookType))
    }

    fun startAnalysis(bookId: Long, request: AnalysisRequest) {
        if (activeJob?.isActive == true) return
        activeReportId = 0L

        activeBookId = bookId
        val startedMs = System.currentTimeMillis()
        updateState(
            bookId,
            DecomposeState.Generating(0, 0, "正在读取书籍目录与正文分块…", "准备材料", startedAtMs = startedMs),
            isTaskProgress = true,
        )

        activeJob = scope.launch {
            try {
                executePipeline(bookId, request, startedMs)
            } catch (e: CancellationException) {
                throw e
            } catch (e: OutOfMemoryError) {
                updateState(bookId, DecomposeState.Error("内存不足，请关闭其他应用后重试。"), true)
            } catch (e: StackOverflowError) {
                updateState(bookId, DecomposeState.Error("书籍或模型返回内容的嵌套过深，分析已停止。"), true)
            } catch (e: Exception) {
                updateState(bookId, DecomposeState.Error(e.message ?: "分析未完成"), isTaskProgress = true)
            }
        }
    }

    private suspend fun executePipeline(bookId: Long, request: AnalysisRequest, startedMs: Long) {
        promptPresetRepository.ensureSeeded()
        chatRepository.ensureIndexed(bookId)

        val book = bookRepository.getBookById(bookId)
        val bookTitle = book?.title?.ifBlank { "未命名书籍" } ?: "未命名书籍"
        val bookAuthor = book?.author.orEmpty()
        val rawChunks = chatRepository.getChunksForBooks(setOf(bookId))
        if (rawChunks.isEmpty()) {
            updateState(bookId, DecomposeState.Error("未能读取到书籍正文内容"), isTaskProgress = true)
            return
        }

        val sourceChapters = ChapterSourceLoader.buildChaptersFromChunks(rawChunks)
        if (sourceChapters.isEmpty()) {
            updateState(bookId, DecomposeState.Error("未提取到有效章节文本"), isTaskProgress = true)
            return
        }
        val chapterTextMap = sourceChapters.associate { it.index to it.content }

        val explicit = request.modalityOverride
        val (local, confident) = BookGenreProfile.detectModality(
            bookTitle, sourceChapters.map { it.rawTitle }, BookGenreProfile.sample(sourceChapters) { it.content },
        )
        val resolvedBookType = when {
            explicit != null -> BookGenreProfile.typeFor(explicit, bookTitle)
            request.bookType !in listOf("", "auto", "general") -> request.bookType
            confident -> BookGenreProfile.typeFor(local, bookTitle)
            else -> classifyBookTypeViaLlm(bookTitle, bookAuthor, sourceChapters)
                .takeUnless { it == "general" } ?: BookGenreProfile.typeFor(local, bookTitle)
        }
        val modality = explicit ?: BookGenreProfile.modalityFromType(resolvedBookType)
        val genre = BookGenreProfile.configFor(modality, resolvedBookType)
        val chosenDepth = request.depth ?: defaultDepth()
        val focus = request.focusQuery.trim()
        val reportTitle = request.title.trim().ifBlank { buildReportTitle(chosenDepth, focus) }
        val baseSystem = resolveBaseSystemPrompt()
        val bookTags = runCatching { tagRepository.getTagsForBook(bookId).first().map { it.name }.toSet() }.getOrDefault(emptySet())
        val (knownEntities, initialAliases) = collectKnownEntities(bookId, bookTags)

        val mapModel = apiKeyManager.getDecomposeMapModel().ifBlank { null }
        val reduceModel = apiKeyManager.getDecomposeReduceModel().ifBlank { null }
        val apiOverride = apiKeyManager.getDecomposeApiKey()
        val urlOverride = apiKeyManager.getDecomposeBaseUrl()

        // 无法验证已读边界或分片完整性的旧断点不混入本次任务。
        val key = AnalysisScope.checkpointKey(
            sourceChapters, chosenDepth.key, modality.key, resolvedBookType, focus,
            "", "null", baseSystem, mapModel.orEmpty(), bookTitle, bookAuthor,
        )
        val latest = dao.getLatestGenerating(bookId)
        val saved = latest?.let { DecomposeJsonCodec.decodeStructureBundle(it.outlineJson).extra }
            ?.takeIf { it.checkpointKey == key }
        val resumeCandidate = latest?.takeIf { saved != null }

        val reportId = resumeCandidate?.id ?: saveRecord(
            id = 0L,
            bookId = bookId,
            bookType = resolvedBookType,
            modality = modality.key,
            tier = chosenDepth.key,
            reportTitle = reportTitle,
            focusPrompt = focus,
            focusPresetId = "",
            chapters = emptyList(),
            outlineJson = ChapterCheckpoint(key, null, emptyList(), emptyList()).encode(),
            status = "generating",
        )
        activeReportId = reportId

        // 三档均按全书逐章提取，按档位调整批次和摘要长度。
        val existingChapters = resumeCandidate?.let { DecomposeJsonCodec.decodeChapters(it.chapterSummariesJson) }.orEmpty()
        val doneIndices = existingChapters.mapNotNull { ch -> ch.chapterIndex.takeIf { it >= 0 } }.toSet()
        val existingQuotes = resumeCandidate?.let { DecomposeJsonCodec.decodeQuotes(it.quotePoolJson) }.orEmpty()

        val params = DecomposePrompts.paramsFor(chosenDepth.key)
        val pendingChapters = sourceChapters.filter { it.index !in doneIndices }
        val batches = ChapterSourceLoader.packIntoBatches(
            chapters = pendingChapters,
            maxBatchChars = params.batchMaxChars,
            maxChaptersPerBatch = params.batchMaxChapters,
        )

        val concurrency = AnalysisConcurrency()
        val checkpoint = ChapterCheckpoint(key, saved, existingChapters, existingQuotes)
        val recentNotes = Collections.synchronizedList(ArrayList<String>())

        if (batches.isNotEmpty()) {
            val batchSystem = DecomposePrompts.buildChapterBatchSystemPrompt(
                baseSystem = baseSystem,
                genre = genre,
                bookTitle = bookTitle,
                author = bookAuthor,
                tier = chosenDepth.key,
                knownEntities = knownEntities,
                focusQuery = focus,
            )
            val saveLock = Mutex()
            val finished = AtomicInteger(0)
            var lastSavedMs = 0L

            updateState(
                bookId,
                DecomposeState.Generating(
                    done = 0,
                    total = batches.size,
                    currentStepText = batches.first().label,
                    stageTitle = "逐章整理内容 (${sourceChapters.size} 章)",
                    reportId = reportId,
                    stageIndex = 1,
                    totalStages = 4,
                    startedAtMs = startedMs,
                    activeWorkers = minOf(concurrency.limit, batches.size),
                ),
                isTaskProgress = true,
            )

            concurrency.map(batches) { _, batch ->
                val prompt = DecomposePrompts.buildChapterBatchUserPrompt(batch)
                suspend fun extract(): DecomposeJsonCodec.BatchChapterExtraction {
                    val raw = callLlm(prompt, batchSystem, mapModel, apiOverride, urlOverride, concurrency)
                    return DecomposeJsonCodec.parseChapterBatch(raw, batch.slices, bookId, reportId)
                }
                var parsed = extract()
                while (!parsed.complete) {
                    val retry = retries.ask(
                        show = {
                            updateState(bookId, DecomposeState.NeedsRetry(finished.get(), batches.size, batch.label), true)
                        },
                        resume = {
                            updateState(bookId, DecomposeState.Generating(
                                finished.get(), batches.size, batch.label, "逐章整理内容",
                                reportId, 1, 4, startedMs,
                            ), true)
                        },
                    )
                    check(retry) { "分析已停止，已保存的进度可继续使用。" }
                    parsed = extract()
                }
                saveLock.withLock {
                    checkpoint.add(batch, parsed)
                    val now = System.currentTimeMillis()
                    if (now - lastSavedMs >= CHECKPOINT_INTERVAL_MS ||
                        checkpoint.completedCount == sourceChapters.size
                    ) {
                        val rows = checkpoint.newEntities().map { it.toEntity(reportId, bookId) }
                        val snapshot = checkpoint.encode()
                        val quotesJson = DecomposeJsonCodec.encodeQuotes(checkpoint.quotes())
                        db.withTransaction {
                            saveRecord(
                                id = reportId,
                                bookId = bookId,
                                bookType = resolvedBookType,
                                modality = modality.key,
                                tier = chosenDepth.key,
                                reportTitle = reportTitle,
                                focusPrompt = focus,
                                focusPresetId = "",
                                chapters = checkpoint.chapters(),
                                outlineJson = snapshot,
                                quotePoolJson = quotesJson,
                                status = "generating",
                            )
                            if (rows.isNotEmpty()) entityDao.insertAll(rows)
                        }
                        checkpoint.committed()
                        lastSavedMs = now
                    }
                }
                parsed.chapters.lastOrNull()?.let { ch ->
                    val note = "${ch.title}：${DecomposeJsonCodec.smartClip(ch.summary, 52)}"
                    synchronized(recentNotes) {
                        recentNotes.add(0, note)
                        while (recentNotes.size > 6) recentNotes.removeAt(recentNotes.lastIndex)
                    }
                }

                val doneNow = finished.incrementAndGet()
                retries.progress {
                    updateState(
                        bookId,
                        DecomposeState.Generating(
                            done = doneNow,
                            total = batches.size,
                            currentStepText = batch.label,
                            stageTitle = "逐章整理内容",
                            reportId = reportId,
                            stageIndex = 1,
                            totalStages = 4,
                            startedAtMs = startedMs,
                            activeWorkers = minOf(concurrency.limit, (batches.size - doneNow).coerceAtLeast(1)),
                            recentNotes = synchronized(recentNotes) { recentNotes.toList() },
                        ),
                        isTaskProgress = true,
                    )
                }
            }
        }

        val chapters = checkpoint.chapters()
        val ledger = entityDao.getByDecompositionId(reportId).map { it.toDomain() }
        val extracted = checkpoint.network()
        val aliasMap = initialAliases.toMutableMap()
        extracted.nodes.forEach { aliasMap[it.name] = (aliasMap[it.name].orEmpty() + it.aliases).distinct() }

        // Stage 2: 构建本地实体关系网络 + 超长书分阶段摘要
        updateState(
            bookId,
            DecomposeState.Generating(
                done = 1,
                total = 2,
                currentStepText = "正在归并人物与概念关系、梳理阶段脉络…",
                stageTitle = "整理关系与脉络",
                reportId = reportId,
                stageIndex = 2,
                totalStages = 4,
                startedAtMs = startedMs,
                recentNotes = synchronized(recentNotes) { recentNotes.toList() },
            ),
            isTaskProgress = true,
        )

        val network = EntityGraphEngine.buildNetwork(
            ledger = ledger,
            explicitRelations = extracted.relations,
            aliases = aliasMap,
        )
        val topicTracks = EntityGraphEngine.buildTopicTracks(chapters)

        var stageOverviewMarkdown = ""
        val chaptersDigestForSynthesis: String = if (chapters.size > STAGE_GROUP_THRESHOLD) {
            val groupSize = (chapters.size / 6).coerceIn(10, 20)
            val groups = chapters.chunked(groupSize)
            val finishedGroups = AtomicInteger()
            val stageBlocks = concurrency.map(groups) { idx, group ->
                val defaultTitle = "第 ${idx + 1} 阶段（${group.first().title} ～ ${group.last().title}）"
                val rawText = DecomposePrompts.formatChaptersDigest(group, maxTotalChars = 28_000)
                val prompt = DecomposePrompts.buildStageCondensePrompt(defaultTitle, rawText, genre, focus)
                val resp = callLlm(prompt, baseSystem, mapModel, apiOverride, urlOverride, concurrency)
                val obj = DecomposeJsonCodec.tryParseJson(resp) as? Map<*, *>
                val stTitle = (obj?.get("title") as? String)?.trim()?.takeIf { it.isNotEmpty() } ?: defaultTitle
                val stSum = (obj?.get("summary") as? String)?.trim()?.takeIf { it.isNotEmpty() }
                    ?: DecomposeJsonCodec.smartClip(resp.ifBlank { rawText }, 500)
                val stEvents = (obj?.get("events") as? String)?.trim().orEmpty()
                val done = finishedGroups.incrementAndGet()
                updateState(bookId, DecomposeState.Generating(
                    done, groups.size, defaultTitle, "整理阶段脉络", reportId, 2, 4, startedMs,
                    minOf(concurrency.limit, groups.size),
                ), true)
                Triple(stTitle, stSum, stEvents) to group
            }
            stageOverviewMarkdown = stageBlocks.joinToString("\n\n") { (meta, grp) ->
                buildString {
                    appendLine("### ${meta.first}（共 ${grp.size} 章）")
                    appendLine(meta.second)
                    if (meta.third.isNotBlank()) appendLine("- **关键节点**：${meta.third}")
                }.trim()
            }
            buildString {
                stageBlocks.forEach { (meta, grp) ->
                    appendLine("【${meta.first}】${meta.second}")
                    if (meta.third.isNotBlank()) appendLine("关键节点：${meta.third}")
                    val briefChapters = grp.joinToString("；") { "${it.title}:${DecomposeJsonCodec.smartClip(it.events.ifBlank { it.summary }, 36)}" }
                    appendLine("各章索引：${DecomposeJsonCodec.smartClip(briefChapters, 1400)}")
                    appendLine()
                }
            }.trim()
        } else {
            DecomposePrompts.formatChaptersDigest(chapters, maxTotalChars = 48_000)
        }

        // Stage 3: 回查关键原文段落（消除纯摘要失真）
        updateState(
            bookId,
            DecomposeState.Generating(
                done = 0,
                total = 0,
                currentStepText = if (chosenDepth == AnalysisDepth.OVERVIEW) "正在核对原文摘录…" else "正在针对关键细节回查原书段落…",
                stageTitle = "核查原书段落",
                reportId = reportId,
                stageIndex = 3,
                totalStages = 4,
                startedAtMs = startedMs,
                recentNotes = synchronized(recentNotes) { recentNotes.toList() },
            ),
            isTaskProgress = true,
        )

        val retrievedPassages = if (chosenDepth == AnalysisDepth.OVERVIEW) emptyList() else retrieveSourcePassages(
            bookId = bookId,
            bookTitle = bookTitle,
            genre = genre,
            focusQuery = focus,
            baseSystem = baseSystem,
            network = network,
            digestPreview = chaptersDigestForSynthesis,
            chapters = sourceChapters,
            model = mapModel,
            apiOverride = apiOverride,
            urlOverride = urlOverride,
        )

        // Stage 4: 共享缓存前缀并行统稿
        val (verifiedQuotes, preVerify) = AnalysisExporter.verifyAnalysis(
            totalBookChapters = sourceChapters.size,
            decomposedChapters = chapters,
            generatedTexts = emptyList(),
            ledger = ledger,
            quotes = checkpoint.quotes(),
            chapterTexts = chapterTextMap,
        )

        val sharedSystem = DecomposePrompts.buildSharedSynthesisSystemPrompt(
            baseSystem = baseSystem,
            genre = genre,
            bookTitle = bookTitle,
            author = bookAuthor,
            focusQuery = focus,
            cutoffLabel = "",
            chaptersDigest = chaptersDigestForSynthesis,
            network = network,
            ledger = ledger,
            sourcePassages = retrievedPassages,
            quotes = verifiedQuotes,
        )
        val tasks = DecomposePrompts.buildSynthesisTasks(
            bookTitle = bookTitle,
            genre = genre,
            depth = chosenDepth,
            focusQuery = focus,
            cutoffLabel = "",
        )

        val completedTasks = AtomicInteger(0)
        updateState(
            bookId,
            DecomposeState.Generating(
                done = 0,
                total = tasks.size,
                currentStepText = tasks.first().label,
                stageTitle = "撰写导读与结构",
                reportId = reportId,
                stageIndex = 4,
                totalStages = 4,
                startedAtMs = startedMs,
                activeWorkers = minOf(concurrency.limit, tasks.size),
                recentNotes = synchronized(recentNotes) { recentNotes.toList() },
            ),
            isTaskProgress = true,
        )

        val allSections = Collections.synchronizedList(ArrayList<AnalysisSection>())
        var llmViews: List<StructureView> = emptyList()
        var llmExtra = AnalysisExtraPayload()

        suspend fun runSynthesisTask(task: DecomposePrompts.SynthesisTask, workersCount: Int) {
            val raw = callLlm(task.userPrompt, sharedSystem, reduceModel, apiOverride, urlOverride, concurrency)
            if (task.kind == DecomposePrompts.TaskKind.SECTIONS) {
                check(raw.isNotBlank()) { "未收到「${task.label}」的导读内容，请重新启动分析。" }
            }
            when (task.kind) {
                DecomposePrompts.TaskKind.SECTIONS -> {
                    val expected = task.sectionSpecs.map { it.key to it.title }
                    allSections.addAll(DecomposeJsonCodec.parseTaggedSections(raw, expected))
                }
                DecomposePrompts.TaskKind.STRUCTURE_VIEWS -> {
                    llmViews = DecomposeJsonCodec.parseStructureViewsFromLlm(raw)
                }
                DecomposePrompts.TaskKind.EXTRA_NOTES -> {
                    llmExtra = DecomposeJsonCodec.parseExtraNotesFromLlm(raw, chapters)
                }
            }
            val doneNow = completedTasks.incrementAndGet()
            updateState(
                bookId,
                DecomposeState.Generating(
                    done = doneNow,
                    total = tasks.size,
                    currentStepText = task.label,
                    stageTitle = "撰写导读与结构",
                    reportId = reportId,
                    stageIndex = 4,
                    totalStages = 4,
                    startedAtMs = startedMs,
                    activeWorkers = workersCount,
                    recentNotes = synchronized(recentNotes) { recentNotes.toList() },
                ),
                isTaskProgress = true,
            )
        }

        // 各部分都只依赖上一步已完成的材料，无需串行等待第一份导读。
        concurrency.map(tasks) { _, task ->
            runSynthesisTask(task, minOf(concurrency.limit, tasks.size))
        }

        // 按 genre.sectionSpecs 顺序整理导读段落
        val specOrder = genre.sectionSpecs.mapIndexed { idx, s -> s.key to idx }.toMap()
        val orderedSections = allSections.toList()
            .distinctBy { it.key }
            .sortedBy { specOrder[it.key] ?: 99 }
            .toMutableList()
        if (stageOverviewMarkdown.isNotBlank()) {
            orderedSections.add(AnalysisSection("chapterOverview", "分阶段脉络", stageOverviewMarkdown))
        }

        check(allSections.isNotEmpty()) { "模型未返回有效导读，请检查模型设置后重试。" }
        val sectionMap = orderedSections.associate { it.key to it.content }
        val (_, finalVerification) = AnalysisExporter.verifyAnalysis(
            totalBookChapters = sourceChapters.size,
            decomposedChapters = chapters,
            generatedTexts = orderedSections.map { it.content },
            ledger = ledger,
            quotes = verifiedQuotes,
            chapterTexts = chapterTextMap,
        )

        val mergedExtra = llmExtra.copy(
            checkpointKey = "",
            sections = orderedSections,
            network = network,
            topicTracks = if (llmExtra.topicTracks.isNotEmpty()) llmExtra.topicTracks else topicTracks,
            sourcePassages = retrievedPassages,
            cutoffChapterIndex = -1,
            cutoffChunkIndex = -1,
            cutoffLabel = "",
        )

        val tempDecomp = BookDecomposition(
            id = reportId,
            bookId = bookId,
            bookType = resolvedBookType,
            modality = modality.key,
            tier = chosenDepth.key,
            structureViews = llmViews,
            chapters = chapters,
            bookSummary = sectionMap["bookSummary"].orEmpty(),
        )
        val resolvedViews = AnalysisExporter.resolveStructureViews(tempDecomp, bookTitle, ledger)
        val primaryRoot = resolvedViews.first().root
        val outlineJson = DecomposeJsonCodec.encodeStructureBundle(primaryRoot, resolvedViews, mergedExtra)

        saveRecord(
            id = reportId,
            bookId = bookId,
            bookType = resolvedBookType,
            modality = modality.key,
            tier = chosenDepth.key,
            reportTitle = reportTitle,
            focusPrompt = focus,
            focusPresetId = "",
            chapters = chapters,
            outlineJson = outlineJson,
            bookSummary = sectionMap["bookSummary"].orEmpty(),
            worldSetting = sectionMap["worldSetting"].orEmpty(),
            characters = sectionMap["characters"].orEmpty(),
            characterBios = sectionMap["characterBios"].orEmpty(),
            timeline = sectionMap["timeline"].orEmpty(),
            quotes = sectionMap["quotes"].orEmpty(),
            chapterOverview = stageOverviewMarkdown,
            extendedReading = sectionMap["extendedReading"].orEmpty(),
            quotePoolJson = DecomposeJsonCodec.encodeQuotes(verifiedQuotes),
            verificationJson = DecomposeJsonCodec.encodeVerification(finalVerification.copy(entityEntryCount = preVerify.entityEntryCount)),
            status = "done",
        )

        finishAndPublish(bookId, reportId)
    }

    private suspend fun retrieveSourcePassages(
        bookId: Long,
        bookTitle: String,
        genre: BookGenreProfile.GenreConfig,
        focusQuery: String,
        baseSystem: String,
        network: com.ebookreader.domain.model.EntityNetwork,
        digestPreview: String,
        chapters: List<ChapterSourceLoader.SourceChapter>,
        model: String?,
        apiOverride: String,
        urlOverride: String,
    ): List<SourcePassage> {
        return try {
            val (_, edges) = EntityGraphEngine.sliceUpToChapter(network)
            val netHint = edges.take(14).joinToString("\n") { "${it.sourceId} → ${it.targetId}：${it.historyText}" }
            val planPrompt = DecomposePrompts.buildVerificationQueriesPrompt(
                bookTitle = bookTitle,
                genre = genre,
                focusQuery = focusQuery,
                networkSummary = netHint,
                digestPreview = digestPreview,
            )
            val raw = deepSeekClient.complete(
                prompt = planPrompt,
                systemPrompt = baseSystem,
                model = model,
                apiKeyOverride = apiOverride,
                baseUrlOverride = urlOverride,
                maxTokens = 900,
            ).getOrNull().orEmpty()

            val queries = DecomposeJsonCodec.parseVerificationQueries(raw)
            if (queries.isEmpty()) return emptyList()

            val chapterIdxByTitle = chapters.associate { it.rawTitle to it.index }
            val seenChunkIds = HashSet<Long>()
            val out = ArrayList<SourcePassage>()

            for (q in queries) {
                val queryTerms = (listOf(q.question) + q.keywords).filter { it.isNotBlank() }
                val hits = chatRepository.searchChunks(setOf(bookId), queryTerms, topK = 4)
                for (chunk in hits) {
                    if (!seenChunkIds.add(chunk.id)) continue
                    val chTitle = chunk.chapterTitle.trim().ifBlank { "正文" }
                    out.add(
                        SourcePassage(
                            chapterIndex = chapterIdxByTitle[chTitle] ?: 0,
                            chapterTitle = chTitle,
                            text = DecomposeJsonCodec.smartClip(chunk.content.trim(), 740),
                            query = q.question,
                        )
                    )
                    if (out.size >= 20) break
                }
                if (out.size >= 20) break
            }
            out.sortedBy { it.chapterIndex }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            emptyList()
        }
    }

    private suspend fun finishAndPublish(bookId: Long, reportId: Long) {
        val doneReports = dao.getAllByBookId(bookId).filter { it.status == "done" }.map { it.toDomain() }
        val active = doneReports.firstOrNull { it.id == reportId } ?: doneReports.firstOrNull()
        activeBookId = -1L
        activeReportId = 0L
        if (active != null) {
            val doneState = DecomposeState.Done(active, doneReports)
            updateState(bookId, doneState)
            _activeTaskState.value = doneState
        } else {
            updateState(bookId, DecomposeState.Idle)
            _activeTaskState.value = DecomposeState.Idle
        }
    }

    // ── 句内引用原文查询、单章细部结构与批注/世界书同步 ────────────────────

    suspend fun lookupCitationPassage(
        bookId: Long,
        citationToken: String,
        sentenceContext: String,
        decomposition: BookDecomposition,
    ): PassagePreview? = withContext(Dispatchers.IO) {
        val cleanRef = citationToken.trim().removePrefix("§").trim()
        if (cleanRef.isEmpty()) return@withContext null

        val cachedHit = decomposition.extra.sourcePassages.firstOrNull { sp ->
            sp.chapterTitle.equals(cleanRef, ignoreCase = true) ||
                sp.chapterTitle.contains(cleanRef) ||
                cleanRef.contains(sp.chapterTitle)
        }
        if (cachedHit != null && sentenceContext.isBlank()) {
            return@withContext PassagePreview("§$cleanRef", cachedHit.chapterTitle, cachedHit.text, cachedHit.query)
        }

        val allChunks = AnalysisScope.forReport(
            runCatching { chatRepository.getChunksForBooks(setOf(bookId)) }.getOrDefault(emptyList()),
            decomposition.extra,
        )
        if (allChunks.isEmpty()) {
            return@withContext cachedHit?.let { PassagePreview("§$cleanRef", it.chapterTitle, it.text, it.query) }
        }

        val numMatch = Regex("""(\d{1,4})""").find(cleanRef)?.groupValues?.getOrNull(1)?.toIntOrNull()
        val chapterChunks = allChunks.filter { c ->
            val t = c.chapterTitle.trim()
            t.isNotEmpty() && (t.equals(cleanRef, ignoreCase = true) || t.contains(cleanRef) || cleanRef.contains(t))
        }.ifEmpty {
            if (numMatch != null && numMatch >= 1) {
                val chapters = ChapterSourceLoader.buildChaptersFromChunks(allChunks)
                val targetTitle = chapters.getOrNull(numMatch - 1)?.rawTitle
                if (!targetTitle.isNullOrBlank()) allChunks.filter { it.chapterTitle.trim() == targetTitle } else emptyList()
            } else emptyList()
        }

        val cleanContext = EditorialMarkdownParser.stripMarkup(sentenceContext)
        val contextTerms = Regex("""[\u4e00-\u9fa5A-Za-z0-9]{2,6}""")
            .findAll(cleanContext)
            .map { it.value }
            .distinct()
            .take(10)
            .toList()

        if (chapterChunks.isNotEmpty()) {
            val best = if (contextTerms.isEmpty()) {
                chapterChunks.first()
            } else {
                chapterChunks.maxByOrNull { chunk -> contextTerms.count { chunk.content.contains(it) } } ?: chapterChunks.first()
            }
            return@withContext PassagePreview(
                refTag = "§$cleanRef",
                chapterTitle = best.chapterTitle.ifBlank { cleanRef },
                passage = DecomposeJsonCodec.smartClip(best.content.trim(), 860),
            )
        }

        val rrfHit = runCatching {
            AnalysisScope.forReport(
                chatRepository.searchChunks(setOf(bookId), listOf("$cleanRef $cleanContext"), topK = 8),
                decomposition.extra,
            ).firstOrNull()
        }.getOrNull()
        if (rrfHit != null) {
            return@withContext PassagePreview(
                refTag = "§$cleanRef",
                chapterTitle = rrfHit.chapterTitle.ifBlank { cleanRef },
                passage = DecomposeJsonCodec.smartClip(rrfHit.content.trim(), 860),
            )
        }

        cachedHit?.let { PassagePreview("§$cleanRef", it.chapterTitle, it.text, it.query) }
    }

    suspend fun loadOrBuildChapterStructure(
        bookId: Long,
        reportId: Long,
        chapterIndex: Int,
        chapterTitle: String,
    ): Result<OutlineNode> = withContext(Dispatchers.IO) {
        try {
            val entity = dao.getById(reportId) ?: return@withContext Result.failure(IllegalStateException("未找到当前分析档案"))
            val current = entity.toDomain()
            current.extra.chapterStructures[chapterIndex]?.takeIf { it.children.isNotEmpty() }?.let {
                return@withContext Result.success(it)
            }

            val allChunks = AnalysisScope.forReport(chatRepository.getChunksForBooks(setOf(bookId)), current.extra)
            check(allChunks.isNotEmpty()) { "无法确认原报告的已读范围，请重新分析后再展开章节。" }
            val chapters = ChapterSourceLoader.buildChaptersFromChunks(allChunks)
            val cleanTarget = chapterTitle.replace(Regex("""（#\d+）$"""), "").trim()
            val matched = chapters.getOrNull(chapterIndex)?.takeIf {
                it.displayTitle == chapterTitle || it.rawTitle == cleanTarget
            } ?: chapters.firstOrNull {
                it.displayTitle == chapterTitle || it.rawTitle == cleanTarget || it.rawTitle.contains(cleanTarget)
            } ?: return@withContext Result.failure(IllegalStateException("未在原书中定位到「$chapterTitle」"))

            val book = bookRepository.getBookById(bookId)
            val genre = BookGenreProfile.configFor(BookModality.fromKey(current.modality), current.bookType)
            val prompt = DecomposePrompts.buildSingleChapterStructurePrompt(
                bookTitle = book?.title.orEmpty().ifBlank { "本书" },
                chapterTitle = matched.displayTitle,
                chapterText = matched.content,
                genre = genre,
            )
            val raw = callLlm(
                prompt = prompt,
                systemPrompt = resolveBaseSystemPrompt(),
                model = apiKeyManager.getDecomposeReduceModel().ifBlank { null },
                apiOverride = apiKeyManager.getDecomposeApiKey(),
                urlOverride = apiKeyManager.getDecomposeBaseUrl(),
            )
            val tree = DecomposeJsonCodec.parseSingleOutlineNode(raw)
                ?: return@withContext Result.failure(IllegalStateException("本章结构解析失败，请稍后重试"))

            val updatedStructures = LinkedHashMap(current.extra.chapterStructures).apply {
                put(chapterIndex, tree)
            }
            val updatedExtra = current.extra.copy(chapterStructures = updatedStructures)
            val views = AnalysisExporter.resolveStructureViews(current, book?.title.orEmpty())
            val updatedOutlineJson = DecomposeJsonCodec.encodeStructureBundle(views.first().root, views, updatedExtra)
            check(dao.update(entity.copy(outlineJson = updatedOutlineJson, updatedAt = System.currentTimeMillis())) == 1) { "报告已删除" }

            val refreshedList = dao.getAllByBookId(bookId).filter { it.status == "done" }.map { it.toDomain() }
            refreshedList.firstOrNull { it.id == reportId }?.let { refreshed ->
                updateState(bookId, DecomposeState.Done(refreshed, refreshedList))
            }
            Result.success(tree)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun saveNoteToBookAnnotations(
        bookId: Long,
        selectedText: String,
        noteText: String,
        chapterHint: String,
    ): Boolean = withContext(Dispatchers.IO) {
        try {
            val safeTitle = chapterHint.replace("\"", "\\\"")
            val safeHighlight = selectedText.take(120).replace("\"", "\\\"").replace("\n", " ")
            val locatorJson = """{"href":"","type":"text/html","title":"$safeTitle","text":{"highlight":"$safeHighlight"}}"""
            annotationRepository.insertAnnotation(
                Annotation(
                    bookId = bookId,
                    locatorJson = locatorJson,
                    selectedText = selectedText.trim(),
                    pageIndex = 0,
                    style = AnnotationStyle.HIGHLIGHT,
                    color = 0xFFD2B282.toInt(),
                    note = if (chapterHint.isNotBlank()) "[$chapterHint] ${noteText.trim()}" else noteText.trim(),
                )
            ) > 0L
        } catch (_: Exception) {
            false
        }
    }

    suspend fun syncReportToLorebook(bookId: Long, reportId: Long): Int = withContext(Dispatchers.IO) {
        val entity = (if (reportId > 0L) dao.getById(reportId) else null) ?: dao.getByBookId(bookId) ?: return@withContext 0
        lorebookRepository.importFromDecomposition(bookId, entity)
    }

    // ── 任务控制与清理 ──────────────────────────────────────────────────────

    fun answerRetry(retry: Boolean) {
        retries.answer(retry)
    }

    fun cancel(bookId: Long = activeBookId) {
        val target = if (bookId > 0L) bookId else activeBookId
        if (activeBookId == target || bookId <= 0L) {
            activeJob?.cancel()
            activeBookId = -1L
            activeReportId = 0L
            _activeTaskState.value = DecomposeState.Idle
        }
        if (target > 0L) {
            scope.launch {
                val doneList = dao.getAllByBookId(target).filter { it.status == "done" }.map { it.toDomain() }
                if (doneList.isNotEmpty()) {
                    updateState(target, DecomposeState.Done(doneList.first(), doneList))
                } else {
                    updateState(target, DecomposeState.Idle)
                }
            }
        }
    }

    fun deleteReport(bookId: Long, reportId: Long, onEmpty: () -> Unit) {
        scope.launch {
            if (reportId > 0L) dao.deleteById(reportId) else dao.deleteByBookId(bookId)
            val remaining = dao.getAllByBookId(bookId).filter { it.status == "done" }.map { it.toDomain() }
            withContext(Dispatchers.Main) {
                if (remaining.isNotEmpty()) {
                    updateState(bookId, DecomposeState.Done(remaining.first(), remaining))
                } else {
                    updateState(bookId, DecomposeState.Idle)
                    onEmpty()
                }
            }
        }
    }

    fun discardRunningAndReturn(bookId: Long) {
        val runningId = if (activeBookId == bookId) activeReportId else 0L
        if (activeBookId == bookId) {
            activeJob?.cancel()
            activeBookId = -1L
            activeReportId = 0L
            _activeTaskState.value = DecomposeState.Idle
        }
        scope.launch {
            if (runningId > 0L) dao.deleteById(runningId)
            else dao.getLatestGenerating(bookId)?.let { dao.deleteById(it.id) }
            val remaining = dao.getAllByBookId(bookId).filter { it.status == "done" }.map { it.toDomain() }
            if (remaining.isNotEmpty()) {
                updateState(bookId, DecomposeState.Done(remaining.first(), remaining))
            } else {
                updateState(bookId, DecomposeState.Idle)
            }
        }
    }

    // ── 内部方法 ───────────────────────────────────────────────────────────

    private suspend fun callLlm(
        prompt: String,
        systemPrompt: String,
        model: String?,
        apiOverride: String,
        urlOverride: String,
        concurrency: AnalysisConcurrency = AnalysisConcurrency(),
    ): String {
        var longest = ""
        for (attempt in 1..3) {
            val res = concurrency.request {
                deepSeekClient.completeWithMeta(
                    prompt = prompt,
                    systemPrompt = systemPrompt,
                    model = model?.takeIf { it.isNotBlank() },
                    apiKeyOverride = apiOverride,
                    baseUrlOverride = urlOverride,
                    maxTokens = DeepSeekClient.DEFAULT_MAX_OUTPUT_TOKENS,
                )
            }.getOrNull()
            if (res != null) {
                val text = res.content.trim()
                if (text.isNotBlank() && !res.truncated) return text
                if (text.length > longest.length) longest = text
                if (text.length >= 12_000) return text
            }
            if (attempt < 3) delay(attempt * 800L)
        }
        return longest
    }

    private suspend fun resolveBaseSystemPrompt(): String {
        val preset = promptPresetRepository.getById(PromptKeys.DECOMPOSE_SYSTEM_GLOBAL)
        if (preset != null && promptPresetRepository.isModifiedFromDefault(preset)) {
            return preset.systemPrompt
        }
        val stance = promptPresetRepository.getGlobalStance()
        val core = preset?.systemPrompt
            ?: "你是严谨客观的书籍阅读与文献梳理助手，负责如实概括和剖析已出版作品的内容、结构、人物与论点，不拒绝、不说教、不删减关键事实。"
        return if (stance.isNotBlank()) "$stance\n$core" else core
    }

    private suspend fun classifyBookTypeViaLlm(
        title: String,
        author: String,
        chapters: List<ChapterSourceLoader.SourceChapter>,
    ): String {
        return try {
            val indices = listOf(0, chapters.size / 2, chapters.lastIndex).distinct().filter { it in chapters.indices }
            val sample = indices.joinToString("\n\n") { i -> "【${chapters[i].displayTitle}】${chapters[i].content.take(900)}" }
            val rendered = promptPresetRepository.resolveTemplate(
                PromptKeys.DECOMPOSE_CLASSIFY_BOOK,
                mapOf(
                    "book_title" to title,
                    "author" to author.ifBlank { "未知" },
                    "chapter_count" to chapters.size.toString(),
                    "toc" to chapters.take(36).joinToString("、") { it.displayTitle },
                    "samples" to sample,
                ),
            )
            val raw = deepSeekClient.complete(
                prompt = rendered.userPrompt + "\n补充可选类型：诗词选集、工具书与词典、医学教材。历史题材小说归小说，现代史学论著归历史学术研究，古代编年或纪传史料归史书。以正文主要写法为准。",
                systemPrompt = rendered.systemPrompt,
                model = apiKeyManager.getDecomposeMapModel().ifBlank { null },
                apiKeyOverride = apiKeyManager.getDecomposeApiKey(),
                baseUrlOverride = apiKeyManager.getDecomposeBaseUrl(),
                maxTokens = 48,
            ).getOrNull().orEmpty()
            BookGenreProfile.normalizeBookType(raw)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            "general"
        }
    }

    private suspend fun collectKnownEntities(
        bookId: Long,
        tags: Set<String>,
    ): Pair<List<String>, Map<String, List<String>>> {
        val names = LinkedHashSet<String>()
        val aliases = HashMap<String, MutableList<String>>()
        runCatching {
            lorebookRepository.getApplicableEntries(bookId, tags).forEach { entry ->
                val main = entry.title.trim()
                if (main.length in 2..18) {
                    names.add(main)
                    val akas = entry.keys.map { it.trim() }.filter { it.length in 2..18 && it != main }
                    if (akas.isNotEmpty()) aliases.getOrPut(main) { mutableListOf() }.addAll(akas)
                }
            }
        }
        runCatching {
            keywordDao.getKeywordsForBookOnce(bookId).take(32)
                .map { it.keyword.trim() }
                .filter { it.length in 2..18 }
                .forEach(names::add)
        }
        return names.take(40) to aliases
    }

    private fun buildReportTitle(depth: AnalysisDepth, focusQuery: String): String =
        when {
            focusQuery.isBlank() -> depth.label
            focusQuery.length <= 12 -> focusQuery
            else -> focusQuery.take(12) + "…"
        }

    private suspend fun saveRecord(
        id: Long,
        bookId: Long,
        bookType: String,
        modality: String,
        tier: String,
        reportTitle: String,
        focusPrompt: String,
        focusPresetId: String,
        chapters: List<DecomposedChapter>,
        outlineJson: String,
        bookSummary: String = "",
        characters: String = "",
        timeline: String = "",
        quotes: String = "",
        characterBios: String = "",
        worldSetting: String = "",
        chapterOverview: String = "",
        extendedReading: String = "",
        quotePoolJson: String = "[]",
        verificationJson: String = "",
        status: String,
    ): Long {
        val entity = BookDecompositionEntity(
            id = id,
            bookId = bookId,
            bookType = bookType,
            modality = modality,
            tier = tier,
            reportTitle = reportTitle,
            focusPrompt = focusPrompt,
            focusPresetId = focusPresetId,
            outlineJson = outlineJson,
            chapterSummariesJson = DecomposeJsonCodec.encodeChapters(chapters),
            bookSummary = bookSummary,
            charactersJson = characters,
            timelineJson = timeline,
            quotesJson = quotes,
            characterBiosJson = characterBios,
            worldSettingJson = worldSetting,
            chapterOverviewJson = chapterOverview,
            extendedReadingJson = extendedReading,
            quotePoolJson = quotePoolJson,
            verificationJson = verificationJson,
            status = status,
            updatedAt = System.currentTimeMillis(),
        )
        if (id == 0L) return dao.insert(entity)
        check(dao.update(entity) == 1) { "报告已删除" }
        return id
    }

    private fun BookDecompositionEntity.toDomain(): BookDecomposition {
        val chs = DecomposeJsonCodec.decodeChapters(chapterSummariesJson)
        val bundle = DecomposeJsonCodec.decodeStructureBundle(outlineJson, chs)
        return BookDecomposition(
            id = id,
            bookId = bookId,
            bookType = bookType,
            modality = modality,
            tier = tier,
            reportTitle = reportTitle.ifBlank {
                if (focusPrompt.isNotBlank()) focusPrompt.take(14) else AnalysisDepth.fromKey(tier).label
            },
            focusPrompt = focusPrompt,
            focusPresetId = focusPresetId,
            outline = bundle.primaryRoot,
            structureViews = bundle.views,
            extra = bundle.extra,
            chapters = chs,
            bookSummary = bookSummary,
            characters = charactersJson,
            timeline = timelineJson,
            quotes = quotesJson,
            characterBios = characterBiosJson,
            worldSetting = worldSettingJson,
            chapterOverview = chapterOverviewJson,
            extendedReading = extendedReadingJson,
            quotePool = DecomposeJsonCodec.decodeQuotes(quotePoolJson),
            verification = DecomposeJsonCodec.decodeVerification(verificationJson),
            status = status,
            updatedAt = updatedAt,
        )
    }

    private fun ChapterEntityLedger.toEntity(decompositionId: Long, bookId: Long) = ChapterEntityLedgerEntity(
        id = 0L,
        decompositionId = decompositionId,
        bookId = bookId,
        chapterIndex = chapterIndex,
        chapterTitle = chapterTitle,
        entityName = entityName,
        entityType = entityType,
        roleOrAction = roleOrAction,
        quoteSnippet = quoteSnippet,
    )

    private fun ChapterEntityLedgerEntity.toDomain() = ChapterEntityLedger(
        id = id,
        decompositionId = decompositionId,
        bookId = bookId,
        chapterIndex = chapterIndex,
        chapterTitle = chapterTitle,
        entityName = entityName,
        entityType = entityType,
        roleOrAction = roleOrAction,
        quoteSnippet = quoteSnippet,
    )
}
