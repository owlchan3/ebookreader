package com.ebookreader.ui.decompose

import com.ebookreader.data.local.entity.BookDecompositionEntity
import com.ebookreader.data.local.entity.ChapterEntityLedgerEntity
import com.ebookreader.data.network.DeepSeekClient
import com.ebookreader.di.Injector
import com.ebookreader.domain.decompose.BookModalityRouter
import com.ebookreader.domain.decompose.DecomposeFactVerifier
import com.ebookreader.domain.decompose.DecomposeJsonCodec
import com.ebookreader.domain.decompose.DynamicMapPacker
import com.ebookreader.domain.decompose.MmrRepresentativeSampler
import com.ebookreader.domain.decompose.VolumeTreeReducer
import com.ebookreader.domain.model.BookDecomposition
import com.ebookreader.domain.model.BookModality
import com.ebookreader.domain.model.ChapterEntityLedger
import com.ebookreader.domain.model.DecomposeRequest
import com.ebookreader.domain.model.DecomposedChapter
import com.ebookreader.domain.model.OutlineNode
import com.ebookreader.domain.model.SalvagedQuote
import com.ebookreader.domain.prompt.PromptKeys
import com.ebookreader.domain.repository.ChatRepository
import com.ebookreader.domain.repository.LorebookRepository
import com.ebookreader.domain.repository.PromptPresetRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** 拆书 UI 状态。 */
sealed class DecomposeState {
    object Idle : DecomposeState()
    data class Generating(
        val done: Int,
        val total: Int,
        val currentChapter: String,
        val phaseLabel: String = "拆解中",
        val reportId: Long = 0L,
    ) : DecomposeState()
    /** 某批/某章自动重试 3 次仍失败，等待用户确认重试/跳过。 */
    data class NeedsRetry(val done: Int, val total: Int, val chapterTitle: String) : DecomposeState()
    data class Done(
        val decomposition: BookDecomposition,
        val allReports: List<BookDecomposition> = listOf(decomposition),
    ) : DecomposeState()
    data class Error(val message: String) : DecomposeState()
}

/**
 * 拆书引擎 v2（进程级单例）。
 *
 * 相比 v1 的核心升级：
 * 1. 5 模态自动分流（长线叙事 / 论证体系 / 概念教材 / 离散参考 / 史料古籍），离散条目默认走 L1 抽样导读；
 * 2. L1 极速导读档：完整目录 + L0 实体 + 语义/MMR 代表段抽样，2 次缓存对齐请求快速成稿；
 * 3. L2 动态打包 Map（12k–16k 窗口 + 超长章反向拆分，根治 take(20000) 截断）+ 共享前缀缓存 + `chapter_entities` 实体账本 + 原句池打捞；
 * 4. 卷级树状 Reduce（>32 章）+ Prefix Caching 前缀对齐（1 预热后并发，7 次压至 2–3 次）+ 零成本事实校验；
 * 5. 修复 `effectiveTier` 写死，正式接通 `decompose_tier` 与 `decompose_reduce_model`，并保留 `events`/`characters`；
 * 6. 读者定向视角输入 + 同书多报告并存（Room v25）。
 */
object DecomposeEngine {

    private val chatRepository: ChatRepository = Injector.chatRepository()
    private val deepSeekClient: DeepSeekClient = Injector.deepSeekClient()
    private val apiKeyManager = Injector.apiKeyManager()
    private val bookRepository = Injector.bookRepository()
    private val tagRepository = Injector.tagRepository()
    private val promptPresetRepository: PromptPresetRepository = Injector.promptPresetRepository()
    private val lorebookRepository: LorebookRepository = Injector.lorebookRepository()
    private val db = Injector.appDatabase()
    private val dao = db.bookDecompositionDao()
    private val chapterEntityDao = db.chapterEntityDao()
    private val chunkEmbeddingDao = db.chunkEmbeddingDao()
    private val bookKeywordDao = db.bookKeywordDao()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _state = MutableStateFlow<DecomposeState>(DecomposeState.Idle)
    val state: StateFlow<DecomposeState> = _state.asStateFlow()

    private var generationJob: Job? = null
    private var retryDeferred: CompletableDeferred<Boolean>? = null
    private var activeBookId: Long = -1L
    private var activeReportId: Long = 0L

    fun bookTypeLabel(type: String): String = BookModalityRouter.bookTypeLabel(type)

    fun defaultTier(): String = apiKeyManager.getDecomposeTier()

    /** 0 Token 预判书籍结构模态（供拆书启动前配置面板实时展示）。 */
    suspend fun previewModality(bookId: Long, hintBookType: String = "auto"): BookModality =
        withContext(Dispatchers.IO) {
            val book = bookRepository.getBookById(bookId)
            val tags = try {
                tagRepository.getTagsForBook(bookId).first().map { it.name }
            } catch (_: Exception) { emptyList() }
            val chapters = try {
                chatRepository.getDistinctChapters(bookId)
            } catch (_: Exception) { emptyList() }
            val totalChars = try {
                db.bookChunkDao().getBookTotalChars(bookId)
            } catch (_: Exception) { book?.totalCharacters ?: 0L }
            val avgChars = if (chapters.isNotEmpty() && totalChars > 0L) {
                (totalChars / chapters.size).toInt()
            } else 0
            BookModalityRouter.inferModalityHeuristically(
                bookType = hintBookType,
                bookTitle = book?.title.orEmpty(),
                bookTags = tags,
                chapterTitles = chapters,
                avgChapterChars = avgChars,
            )
        }

    /** 载入该书的全部拆书档案；若有正在进行的任务则保持 Generating 态，若有已完成报告则展示最新主报告。 */
    fun load(bookId: Long, preferredReportId: Long? = null) {
        if (activeBookId == bookId && generationJob?.isActive == true) return
        scope.launch(Dispatchers.IO) {
            val entities = dao.getAllByBookId(bookId)
            val doneReports = entities.filter { it.status == "done" }.map { it.toDomain() }
            if (doneReports.isNotEmpty()) {
                val chosen = preferredReportId?.let { pid -> doneReports.firstOrNull { it.id == pid } }
                    ?: doneReports.firstOrNull { it.focusPrompt.isBlank() }
                    ?: doneReports.first()
                _state.value = DecomposeState.Done(chosen, doneReports)
                return@launch
            }
            val generating = entities.firstOrNull { it.status == "generating" }
            if (generating != null) {
                // 自动从断点继续上次未完成的报告
                resumeGeneratingReport(generating)
            } else {
                _state.value = DecomposeState.Idle
            }
        }
    }

    /** 切换当前查看的报告（同书多报告并存）。 */
    fun selectReport(bookId: Long, reportId: Long) {
        scope.launch(Dispatchers.IO) {
            val doneReports = dao.getAllByBookId(bookId).filter { it.status == "done" }.map { it.toDomain() }
            val target = doneReports.firstOrNull { it.id == reportId } ?: return@launch
            _state.value = DecomposeState.Done(target, doneReports)
        }
    }

    /** 兼容旧签名：按默认设置与 auto 分类启动。 */
    fun start(bookId: Long, bookType: String, tier: String = "") {
        startAnalysis(bookId, DecomposeRequest(bookType = bookType, tier = tier))
    }

    /** 发起一次新的拆书 / 定向视角分析（不会覆盖同一本书已保存的其他报告）。 */
    fun startAnalysis(bookId: Long, request: DecomposeRequest) {
        if (activeBookId == bookId && generationJob?.isActive == true) return
        generationJob?.cancel()
        activeBookId = bookId
        _state.value = DecomposeState.Generating(0, 0, "准备分析…", phaseLabel = "初始化")
        generationJob = scope.launch(Dispatchers.IO) {
            runPipeline(bookId = bookId, request = request, resumeEntity = null)
        }
    }

    private fun resumeGeneratingReport(entity: BookDecompositionEntity) {
        if (activeBookId == entity.bookId && generationJob?.isActive == true) return
        generationJob?.cancel()
        activeBookId = entity.bookId
        activeReportId = entity.id
        _state.value = DecomposeState.Generating(0, 0, "从断点恢复…", phaseLabel = "断点续传", reportId = entity.id)
        generationJob = scope.launch(Dispatchers.IO) {
            runPipeline(
                bookId = entity.bookId,
                request = DecomposeRequest(
                    bookType = entity.bookType,
                    tier = entity.tier,
                    modalityOverride = BookModality.fromKey(entity.modality).takeIf { it != BookModality.ALL },
                    focusPrompt = entity.focusPrompt,
                    focusPresetId = entity.focusPresetId,
                    reportTitle = entity.reportTitle,
                    forceFullMapForDiscrete = entity.tier != "compact",
                ),
                resumeEntity = entity,
            )
        }
    }

    private suspend fun runPipeline(
        bookId: Long,
        request: DecomposeRequest,
        resumeEntity: BookDecompositionEntity?,
    ) {
        try {
            val book = bookRepository.getBookById(bookId)
            val bookTitle = book?.title.orEmpty().ifBlank { "未命名书籍" }
            val bookAuthor = book?.author.orEmpty()
            val bookTags = try {
                tagRepository.getTagsForBook(bookId).first().map { it.name }
            } catch (_: Exception) { emptyList() }

            // 1. 确保书已分块
            _state.value = DecomposeState.Generating(0, 0, "检查正文索引…", phaseLabel = "L0 索引")
            chatRepository.ensureIndexed(bookId)
            val chapterTitles = chatRepository.getDistinctChapters(bookId)
            if (chapterTitles.isEmpty()) {
                _state.value = DecomposeState.Error("未找到章节，请先打开过这本书")
                return
            }

            // 2. 确定书籍类型与 5 模态路由
            val totalChars = try { db.bookChunkDao().getBookTotalChars(bookId) } catch (_: Exception) { 0L }
            val avgChapterChars = if (totalChars > 0L) (totalChars / chapterTitles.size).toInt() else 0

            var effectiveBookType = resumeEntity?.bookType?.takeIf { it.isNotBlank() }
                ?: request.bookType
            if (effectiveBookType == "auto" || effectiveBookType.isBlank()) {
                _state.value = DecomposeState.Generating(0, chapterTitles.size, "识别书籍结构模态…", phaseLabel = "模态分流")
                effectiveBookType = classifyBook(bookId, bookTitle, bookAuthor, chapterTitles)
            }

            val modality: BookModality = request.modalityOverride
                ?.takeIf { it != BookModality.ALL }
                ?: resumeEntity?.modality?.let { BookModality.fromKey(it) }?.takeIf { it != BookModality.ALL }
                ?: BookModalityRouter.inferModalityHeuristically(
                    bookType = effectiveBookType,
                    bookTitle = bookTitle,
                    bookTags = bookTags,
                    chapterTitles = chapterTitles,
                    avgChapterChars = avgChapterChars,
                )

            if (effectiveBookType == "general" || effectiveBookType == "auto") {
                effectiveBookType = BookModalityRouter.defaultBookTypeForModality(modality)
            }

            val strategy = BookModalityRouter.strategyFor(modality)

            // 3. 正式接通设置页 decompose_tier（不再写死 "deep"！）
            //    离散条目/参考型默认关闭全量 Map，自动切换至 L1 极速抽样导读（除非用户显式强制全量）
            val requestedTier = request.tier.trim().ifBlank { apiKeyManager.getDecomposeTier() }
            val effectiveTier = if (
                strategy.defaultDisableFullMap &&
                !request.forceFullMapForDiscrete &&
                request.tier.isBlank() &&
                resumeEntity == null
            ) {
                "compact"
            } else if (requestedTier in DecomposePrompts.TIERS) {
                requestedTier
            } else {
                "standard"
            }

            val focusPrompt = request.focusPrompt.trim()
            val focusPresetId = request.focusPresetId.trim().ifBlank { strategy.presetId }
            val reportTitle = request.reportTitle.trim().ifBlank {
                buildDefaultReportTitle(effectiveTier, modality, focusPrompt)
            }

            // 4. 收集 L0 零成本实体词表（关键词 + 世界书词条）
            val l0Entities = collectL0CoreEntities(bookId, bookTags.toSet())
            val baseSystemPrompt = resolveBaseSystemPrompt()
            val customModalityPreset = promptPresetRepository.getById(focusPresetId)
            val customModalitySys = customModalityPreset?.systemPrompt.orEmpty()
            val customModalityUser = customModalityPreset?.userPrompt.orEmpty()
                .replace("{{book_title}}", bookTitle)
                .replace("{{author}}", bookAuthor.ifBlank { "未知" })
                .replace("{{user_goal}}", focusPrompt.ifBlank { "全书核心结构与重点" })

            // 5. 模型分级路由：Map / L1 / 卷归纳走 mapModel + 可选独立 API；Reduce 走 reduceModel（空则沿用主模型）
            val mapModel = apiKeyManager.getDecomposeMapModel().ifBlank { null }
            val decompApiKey = apiKeyManager.getDecomposeApiKey()
            val decompBaseUrl = apiKeyManager.getDecomposeBaseUrl()
            val reduceModel = apiKeyManager.getDecomposeReduceModel().ifBlank { null }

            // 6. 为本次报告创建/复用数据库行 ID，支持断点续传与实体账本外键绑定
            var reportId = resumeEntity?.id ?: 0L
            if (reportId == 0L) {
                reportId = saveEntity(
                    id = 0L,
                    bookId = bookId,
                    bookType = effectiveBookType,
                    modality = modality.key,
                    tier = effectiveTier,
                    reportTitle = reportTitle,
                    focusPrompt = focusPrompt,
                    focusPresetId = focusPresetId,
                    chapters = emptyList(),
                    outlineJson = "",
                    bookSummary = "",
                    characters = "",
                    timeline = "",
                    quotes = "",
                    characterBios = "",
                    worldSetting = "",
                    status = "generating",
                )
            }
            activeReportId = reportId

            // 7. 分流执行：L1 极速导读档 vs L2 经济全覆盖（动态打包 Map + 卷级树状 Reduce）
            val finalEntity = if (DecomposePrompts.isSampling(effectiveTier)) {
                executeL1FastGuide(
                    reportId = reportId,
                    bookId = bookId,
                    bookTitle = bookTitle,
                    bookAuthor = bookAuthor,
                    bookType = effectiveBookType,
                    modality = modality,
                    strategy = strategy,
                    tier = effectiveTier,
                    reportTitle = reportTitle,
                    focusPrompt = focusPrompt,
                    focusPresetId = focusPresetId,
                    chapterTitles = chapterTitles,
                    l0Entities = l0Entities,
                    baseSystemPrompt = baseSystemPrompt,
                    customModalitySys = customModalitySys,
                    customModalityUser = customModalityUser,
                    reduceModel = reduceModel,
                )
            } else {
                executeL2DynamicFullDecompose(
                    reportId = reportId,
                    resumeEntity = resumeEntity,
                    bookId = bookId,
                    bookTitle = bookTitle,
                    bookAuthor = bookAuthor,
                    bookType = effectiveBookType,
                    modality = modality,
                    strategy = strategy,
                    tier = effectiveTier,
                    reportTitle = reportTitle,
                    focusPrompt = focusPrompt,
                    focusPresetId = focusPresetId,
                    chapterTitles = chapterTitles,
                    l0Entities = l0Entities,
                    baseSystemPrompt = baseSystemPrompt,
                    customModalitySys = customModalitySys,
                    mapModel = mapModel,
                    decompApiKey = decompApiKey,
                    decompBaseUrl = decompBaseUrl,
                    reduceModel = reduceModel,
                )
            }

            val allReports = dao.getAllByBookId(bookId).filter { it.status == "done" }.map { it.toDomain() }
            val finalDomain = finalEntity.toDomain()
            _state.value = DecomposeState.Done(
                decomposition = finalDomain,
                allReports = if (allReports.any { it.id == finalDomain.id }) allReports else listOf(finalDomain) + allReports,
            )
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            _state.value = DecomposeState.Error(e.message ?: "拆书失败")
        } finally {
            if (activeBookId == bookId) {
                activeBookId = -1L
                activeReportId = 0L
            }
        }
    }

    // ── L1 极速导读档（语义/MMR 代表段抽样，2–3 次请求） ─────────────────

    private suspend fun executeL1FastGuide(
        reportId: Long,
        bookId: Long,
        bookTitle: String,
        bookAuthor: String,
        bookType: String,
        modality: BookModality,
        strategy: BookModalityRouter.ModalityStrategy,
        tier: String,
        reportTitle: String,
        focusPrompt: String,
        focusPresetId: String,
        chapterTitles: List<String>,
        l0Entities: List<String>,
        baseSystemPrompt: String,
        customModalitySys: String,
        customModalityUser: String,
        reduceModel: String?,
    ): BookDecompositionEntity {
        val cfg = DecomposePrompts.tierConfig(tier)
        _state.value = DecomposeState.Generating(0, 3, "L1 语义/MMR 代表段抽样…", phaseLabel = "L1 抽样", reportId = reportId)

        val allChunks = chatRepository.getChunksForBooks(setOf(bookId))
        val embeddingsByChunkId = try {
            chunkEmbeddingDao.getEmbeddingsForBooks(setOf(bookId))
                .associate { it.chunkId to MmrRepresentativeSampler.bytesToFloatArray(it.vector) }
        } catch (_: Exception) { emptyMap() }

        val maxSamples = if (modality == BookModality.DISCRETE_REF) 12 else cfg.maxSamples
        val mmrPassages = MmrRepresentativeSampler.sample(
            chunks = allChunks,
            embeddingsByChunkId = embeddingsByChunkId,
            coreKeywords = l0Entities,
            maxSamples = maxSamples,
            maxCharsPerSample = cfg.sampleChars,
        )

        // 若用户输入了定向视角，叠加 L3 混合检索命中的一手原文片段，低成本直读原文！
        val blendedPassages = if (focusPrompt.isNotBlank()) {
            val ragHits = try {
                chatRepository.searchChunks(
                    bookIds = setOf(bookId),
                    queries = listOf(focusPrompt),
                    topK = 6,
                )
            } catch (_: Exception) { emptyList() }
            val existingIds = mmrPassages.mapTo(HashSet()) { it.chunkId }
            val extra = ragHits.filter { it.id !in existingIds }.map { ch ->
                MmrRepresentativeSampler.SampledPassage(
                    chunkId = ch.id,
                    chunkIndex = ch.chunkIndex,
                    chapterTitle = ch.chapterTitle.ifBlank { "片段 #${ch.chunkIndex + 1}" },
                    snippet = ch.content.trim().take(cfg.sampleChars),
                    score = 1.0,
                    usedVectors = embeddingsByChunkId.isNotEmpty(),
                )
            }
            (mmrPassages + extra).sortedBy { it.chunkIndex }.take(maxSamples + 4)
        } else {
            mmrPassages
        }

        val cachedSystemPrefix = DecomposePrompts.buildL1FastGuideSystemPrefix(
            baseSystemPrompt = baseSystemPrompt,
            strategy = strategy,
            bookTitle = bookTitle,
            author = bookAuthor,
            bookType = bookType,
            chapters = chapterTitles,
            l0Entities = l0Entities,
            passages = blendedPassages,
            focusPrompt = focusPrompt,
            customModalityPrompt = customModalitySys,
        )

        val batches = DecomposePrompts.buildL1FastGuideBatches(
            strategy = strategy,
            bookType = bookType,
            focusPrompt = focusPrompt,
            customUserPrompt = if (focusPrompt.isNotBlank()) customModalityUser else "",
        )

        // 1 预热 + 并发：先发 Batch 0 预热前缀缓存，再发 Batch 1
        _state.value = DecomposeState.Generating(1, 3, "生成极速导读与骨架大纲…", phaseLabel = "L1 导读", reportId = reportId)
        val merged = linkedMapOf<String, String>()
        val firstBatch = batches.first()
        val firstRaw = callWithRetry(
            prompt = firstBatch.second,
            systemPrompt = cachedSystemPrefix,
            model = reduceModel,
        )
        merged.putAll(DecomposeJsonCodec.parseMergedModuleResponse(firstRaw, firstBatch.first))

        _state.value = DecomposeState.Generating(2, 3, "提炼核心概念与代表原文…", phaseLabel = "L1 导读", reportId = reportId)
        val restBatches = batches.drop(1)
        if (restBatches.isNotEmpty()) {
            val restOutputs = coroutineScope {
                restBatches.map { (keys, userPrompt) ->
                    async(Dispatchers.IO) {
                        val raw = callWithRetry(userPrompt, cachedSystemPrefix, reduceModel)
                        DecomposeJsonCodec.parseMergedModuleResponse(raw, keys)
                    }
                }.awaitAll()
            }
            restOutputs.forEach { merged.putAll(it) }
        }

        val bookSummary = merged["bookSummary"].orEmpty().ifBlank { firstRaw.take(1500) }
        val worldSetting = merged["worldSetting"].orEmpty()
        val characters = merged["characters"].orEmpty()
        val timeline = merged["timeline"].orEmpty()
        val quotes = merged["quotes"].orEmpty()
        val extendedReading = merged["extendedReading"].orEmpty()

        val sampledChapters = blendedPassages.mapIndexed { idx, p ->
            DecomposedChapter(
                title = p.chapterTitle,
                summary = "【代表选段】${p.snippet.take(160)}",
                charCount = p.snippet.length,
                chapterIndex = chapterTitles.indexOf(p.chapterTitle).takeIf { it >= 0 } ?: idx,
            )
        }
        val outlineNode = DecomposeJsonCodec.parseOutline(merged["outlineJson"].orEmpty(), sampledChapters)
        val outlineJson = DecomposeJsonCodec.encodeOutline(outlineNode)

        val verification = DecomposeFactVerifier.verifyReport(
            totalBookChapters = chapterTitles.size,
            realChapterTitles = chapterTitles,
            decomposedChapters = sampledChapters,
            generatedTexts = listOf(bookSummary, worldSetting, characters, timeline, quotes),
            ledgerEntries = emptyList(),
            quotePool = emptyList(),
            corpusSampleForEntityCheck = blendedPassages.joinToString("\n") { it.snippet },
        )

        saveEntity(
            id = reportId,
            bookId = bookId,
            bookType = bookType,
            modality = modality.key,
            tier = tier,
            reportTitle = reportTitle,
            focusPrompt = focusPrompt,
            focusPresetId = focusPresetId,
            chapters = sampledChapters,
            outlineJson = outlineJson,
            bookSummary = bookSummary,
            characters = characters,
            timeline = timeline,
            quotes = quotes,
            characterBios = "",
            worldSetting = worldSetting,
            status = "done",
            chapterOverview = "L1 极速导读（共抽样 ${blendedPassages.size} 个代表段，覆盖全书 ${chapterTitles.size} 章）",
            extendedReading = extendedReading,
            quotePoolJson = "[]",
            verificationJson = DecomposeJsonCodec.encodeVerification(verification),
        )
        return dao.getById(reportId)!!
    }

    // ── L2 经济全覆盖（动态打包 Map + 实体账本 + 原句打捞 + 卷级树状 Reduce） ──

    private suspend fun executeL2DynamicFullDecompose(
        reportId: Long,
        resumeEntity: BookDecompositionEntity?,
        bookId: Long,
        bookTitle: String,
        bookAuthor: String,
        bookType: String,
        modality: BookModality,
        strategy: BookModalityRouter.ModalityStrategy,
        tier: String,
        reportTitle: String,
        focusPrompt: String,
        focusPresetId: String,
        chapterTitles: List<String>,
        l0Entities: List<String>,
        baseSystemPrompt: String,
        customModalitySys: String,
        mapModel: String?,
        decompApiKey: String,
        decompBaseUrl: String,
        reduceModel: String?,
    ): BookDecompositionEntity {
        val cfg = DecomposePrompts.tierConfig(tier)

        // 加载全部章节完整正文（严禁 take(20000) 硬截断！交由 DynamicMapPacker 反向拆分超长章）
        _state.value = DecomposeState.Generating(0, chapterTitles.size, "装载全书章节并规划动态打包…", phaseLabel = "规划批次", reportId = reportId)
        val rawChapters = ArrayList<DynamicMapPacker.RawChapterInput>(chapterTitles.size)
        val chapterTextByIndex = HashMap<Int, String>(chapterTitles.size)
        for ((idx, title) in chapterTitles.withIndex()) {
            val chunks = chatRepository.getChunksByChapters(bookId, listOf(title))
            val fullText = chunks.joinToString("\n") { it.content }
            rawChapters.add(DynamicMapPacker.RawChapterInput(idx, title, fullText))
            chapterTextByIndex[idx] = fullText
        }

        val allPacks = DynamicMapPacker.pack(
            chapters = rawChapters,
            minPackChars = cfg.minPackChars,
            maxPackChars = cfg.maxPackChars,
            maxChaptersPerPack = cfg.maxChaptersPerPack,
        )

        // 恢复断点已有章节、原句池与实体账本
        val collectedParts = mutableListOf<DecomposedChapter>()
        val collectedEntities = mutableListOf<ChapterEntityLedger>()
        val collectedQuotes = mutableListOf<SalvagedQuote>()

        if (resumeEntity != null && resumeEntity.status == "generating") {
            collectedParts.addAll(DecomposeJsonCodec.decodeChapters(resumeEntity.chapterSummariesJson))
            collectedQuotes.addAll(DecomposeJsonCodec.decodeQuotePool(resumeEntity.quotePoolJson))
            collectedEntities.addAll(
                chapterEntityDao.getByDecompositionId(reportId).map { it.toDomain() }
            )
        }
        val completedChapterIndices = collectedParts
            .filter { it.summary.isNotBlank() && it.summary != "（生成失败）" }
            .mapTo(HashSet()) { it.chapterIndex }

        val pendingPacks = allPacks.filter { pack ->
            pack.segments.any { seg -> seg.chapterIndex !in completedChapterIndices }
        }

        val mapSystemPrefix = DecomposePrompts.buildPackedMapSystemPrefix(
            baseSystemPrompt = baseSystemPrompt,
            strategy = strategy,
            bookTitle = bookTitle,
            author = bookAuthor,
            bookType = bookType,
            tier = tier,
            l0Entities = l0Entities,
            focusPrompt = focusPrompt,
            customModalityPrompt = customModalitySys,
        )

        suspend fun processPack(pack: DynamicMapPacker.MapPack): DecomposeJsonCodec.PackedMapResult? {
            val userPrompt = DecomposePrompts.buildPackedMapUserPrompt(pack)
            val raw = callWithRetry(
                prompt = userPrompt,
                systemPrompt = mapSystemPrefix,
                model = mapModel,
                apiKeyOverride = decompApiKey,
                baseUrlOverride = decompBaseUrl,
            )
            if (raw.isBlank()) return null
            return DecomposeJsonCodec.parsePackedMapResponse(
                raw = raw,
                segments = pack.segments,
                bookId = bookId,
                decompositionId = reportId,
                quoteCategory = strategy.quoteCategory,
            )
        }

        val failedPacks = mutableListOf<DynamicMapPacker.MapPack>()
        var donePacksCount = allPacks.size - pendingPacks.size
        val totalPacks = allPacks.size.coerceAtLeast(1)

        if (pendingPacks.isNotEmpty()) {
            // 1 预热：先单独发第 1 个 Map 包，预热共享前缀缓存 [System + 模态 + L0 实体词表]
            val firstPack = pendingPacks.first()
            _state.value = DecomposeState.Generating(
                done = donePacksCount,
                total = totalPacks,
                currentChapter = firstPack.label,
                phaseLabel = "L2 动态打包 Map（预热缓存）",
                reportId = reportId,
            )
            val firstRes = processPack(firstPack)
            if (firstRes != null) {
                collectedParts.addAll(firstRes.chapters)
                collectedEntities.addAll(firstRes.entities)
                collectedQuotes.addAll(firstRes.quotes)
            } else {
                failedPacks.add(firstPack)
            }
            donePacksCount++
            persistCheckpoint(
                reportId, bookId, bookType, modality.key, tier, reportTitle, focusPrompt, focusPresetId,
                collectedParts, collectedEntities, collectedQuotes,
            )

            // 其余 Map 包按 4 并发推进（全部命中前缀缓存）
            val restPacks = pendingPacks.drop(1)
            val concurrencyBatch = 4
            var idx = 0
            while (idx < restPacks.size) {
                val end = minOf(idx + concurrencyBatch, restPacks.size)
                val slice = restPacks.subList(idx, end)
                _state.value = DecomposeState.Generating(
                    done = donePacksCount,
                    total = totalPacks,
                    currentChapter = slice.first().label,
                    phaseLabel = "L2 动态打包 Map",
                    reportId = reportId,
                )
                val batchResults = coroutineScope {
                    slice.map { p -> async(Dispatchers.IO) { p to processPack(p) } }.awaitAll()
                }
                for ((pack, res) in batchResults) {
                    if (res != null) {
                        collectedParts.addAll(res.chapters)
                        collectedEntities.addAll(res.entities)
                        collectedQuotes.addAll(res.quotes)
                    } else {
                        failedPacks.add(pack)
                    }
                    donePacksCount++
                }
                idx = end
                persistCheckpoint(
                    reportId, bookId, bookType, modality.key, tier, reportTitle, focusPrompt, focusPresetId,
                    collectedParts, collectedEntities, collectedQuotes,
                )
            }
        }

        // 失败批次：串行询问用户手动重试或标记跳过
        for (pack in failedPacks) {
            var res: DecomposeJsonCodec.PackedMapResult? = null
            while (res == null) {
                retryDeferred = CompletableDeferred()
                _state.value = DecomposeState.NeedsRetry(donePacksCount, totalPacks, pack.label)
                val retry = retryDeferred!!.await()
                if (!retry) break
                _state.value = DecomposeState.Generating(donePacksCount, totalPacks, pack.label, phaseLabel = "重试批次", reportId = reportId)
                res = processPack(pack)
            }
            if (res != null) {
                collectedParts.addAll(res.chapters)
                collectedEntities.addAll(res.entities)
                collectedQuotes.addAll(res.quotes)
            } else {
                pack.segments.forEach { seg ->
                    collectedParts.add(
                        DecomposedChapter(
                            title = seg.title,
                            summary = "（生成失败）",
                            charCount = seg.totalChapterChars,
                            chapterIndex = seg.chapterIndex,
                        )
                    )
                }
            }
            persistCheckpoint(
                reportId, bookId, bookType, modality.key, tier, reportTitle, focusPrompt, focusPresetId,
                collectedParts, collectedEntities, collectedQuotes,
            )
        }

        // 合并超长章拆分片段 → 每章一条按序排列
        val mergedChapters = DynamicMapPacker.mergeSplitChapterResults(collectedParts)

        // 零成本校验打捞的原句池（仅让实证原句进入 Reduce，根治金句/公式/史料编造）
        val verifiedQuotePool = DecomposeFactVerifier.verifyQuotePool(collectedQuotes, chapterTextByIndex)
        val dedupEntities = collectedEntities
            .distinctBy { Triple(it.chapterIndex, it.entityName.lowercase(), it.roleOrAction.take(24)) }

        // 持久化最终章节实体账本到 chapter_entities 表
        chapterEntityDao.deleteByDecompositionId(reportId)
        if (dedupEntities.isNotEmpty()) {
            chapterEntityDao.insertAll(dedupEntities.map { it.toEntity(reportId, bookId) })
        }

        // ── 卷级树状 Reduce（>32 章启用 RAPTOR 卷级中间层） ───────────────
        var volumeDigests: List<VolumeTreeReducer.VolumeDigest> = emptyList()
        var chapterOverviewText = ""
        val digestMaterial: String
        if (VolumeTreeReducer.shouldUseVolumeTree(mergedChapters.size)) {
            val buckets = VolumeTreeReducer.partitionIntoVolumes(mergedChapters)
            _state.value = DecomposeState.Generating(0, buckets.size, "正在进行卷级树状归纳（共 ${buckets.size} 卷）…", phaseLabel = "卷级归纳", reportId = reportId)
            val volResults = mutableListOf<VolumeTreeReducer.VolumeDigest>()
            // 1 预热 + 并发
            val firstVol = generateVolumeDigest(buckets.first(), strategy, baseSystemPrompt, mapModel, decompApiKey, decompBaseUrl)
            volResults.add(firstVol)
            val restBuckets = buckets.drop(1)
            if (restBuckets.isNotEmpty()) {
                val restVols = coroutineScope {
                    restBuckets.map { bucket ->
                        async(Dispatchers.IO) {
                            generateVolumeDigest(bucket, strategy, baseSystemPrompt, mapModel, decompApiKey, decompBaseUrl)
                        }
                    }.awaitAll()
                }
                volResults.addAll(restVols)
            }
            volumeDigests = volResults.sortedBy { it.volumeIndex }
            digestMaterial = VolumeTreeReducer.formatVolumesForTopReduce(volumeDigests)
            chapterOverviewText = digestMaterial
        } else {
            // 修复历史坑点：完整保留 Map 生成的 events 与 characters，不再丢弃！
            digestMaterial = VolumeTreeReducer.formatChaptersForReduce(mergedChapters)
        }

        // ── 顶层合并 Reduce（Prefix Caching 对齐：1 预热 + 并发，2–3 次总调用）──
        val entityLedgerSummary = VolumeTreeReducer.formatEntityLedgerSummary(dedupEntities)
        val quotePoolText = VolumeTreeReducer.formatQuotePool(verifiedQuotePool)
        val cachedReduceSystem = VolumeTreeReducer.buildCachedReduceSystemPrefix(
            baseSystemPrompt = baseSystemPrompt,
            strategy = strategy,
            bookTitle = bookTitle,
            author = bookAuthor,
            focusPrompt = focusPrompt,
            digestMaterial = digestMaterial,
            entityLedgerSummary = entityLedgerSummary,
            quotePoolText = quotePoolText,
        )

        val needOutlineFromLlm = volumeDigests.isEmpty()
        val reduceBatches = VolumeTreeReducer.buildMergedReduceBatches(
            strategy = strategy,
            bookType = bookType,
            tier = tier,
            bookSummaryGoal = DecomposePrompts.bookSummaryGoalFor(bookType),
            bookSummaryLen = cfg.bookSummaryLen,
            needOutlineJson = needOutlineFromLlm,
            focusPrompt = focusPrompt,
        )

        val reducedModules = linkedMapOf<String, String>()
        if (reduceBatches.isNotEmpty()) {
            // Batch 0 单独先发，预热 DeepSeek 前缀缓存（使用 reduceModel）
            val warmup = reduceBatches.first()
            _state.value = DecomposeState.Generating(1, reduceBatches.size, "Reduce 预热：${warmup.batchName}…", phaseLabel = "顶层综合", reportId = reportId)
            val warmupRaw = callWithRetry(
                prompt = warmup.userPrompt,
                systemPrompt = cachedReduceSystem,
                model = reduceModel,
            )
            reducedModules.putAll(DecomposeJsonCodec.parseMergedModuleResponse(warmupRaw, warmup.moduleKeys))

            // 其余批次并发命中缓存（同用 reduceModel）
            val restReduce = reduceBatches.drop(1)
            if (restReduce.isNotEmpty()) {
                _state.value = DecomposeState.Generating(2, reduceBatches.size, "Reduce 并发综合其余模块…", phaseLabel = "顶层综合", reportId = reportId)
                val restMaps = coroutineScope {
                    restReduce.map { batch ->
                        async(Dispatchers.IO) {
                            val raw = callWithRetry(
                                prompt = batch.userPrompt,
                                systemPrompt = cachedReduceSystem,
                                model = reduceModel,
                            )
                            DecomposeJsonCodec.parseMergedModuleResponse(raw, batch.moduleKeys)
                        }
                    }.awaitAll()
                }
                restMaps.forEach { reducedModules.putAll(it) }
            }
        }

        val bookSummary = reducedModules["bookSummary"].orEmpty().trim()
        val worldSetting = reducedModules["worldSetting"].orEmpty().trim()
        val characters = reducedModules["characters"].orEmpty().trim()
        val characterBios = reducedModules["characterBios"].orEmpty().trim()
        val timeline = reducedModules["timeline"].orEmpty().trim()
        val quotes = reducedModules["quotes"].orEmpty().trim()
        val extendedReading = reducedModules["extendedReading"].orEmpty().trim()

        // 构建严格 JSON 树大纲（>32 章直接复用卷级归纳树，<=32 章解析 LLM 大纲并兜底）
        val outlineNode: OutlineNode = if (volumeDigests.isNotEmpty()) {
            VolumeTreeReducer.buildThreeLevelOutline(bookTitle, bookSummary, volumeDigests)
        } else {
            DecomposeJsonCodec.parseOutline(reducedModules["outlineJson"].orEmpty(), mergedChapters)
        }
        val outlineJson = DecomposeJsonCodec.encodeOutline(outlineNode)

        // ── 零成本本地代码级事实校验 ─────────────────────────────────────
        val corpusSample = buildCorpusSampleForVerification(chapterTextByIndex)
        val verification = DecomposeFactVerifier.verifyReport(
            totalBookChapters = chapterTitles.size,
            realChapterTitles = chapterTitles,
            decomposedChapters = mergedChapters,
            generatedTexts = listOf(bookSummary, characters, timeline, quotes, characterBios, worldSetting),
            ledgerEntries = dedupEntities,
            quotePool = verifiedQuotePool,
            corpusSampleForEntityCheck = corpusSample,
        )

        saveEntity(
            id = reportId,
            bookId = bookId,
            bookType = bookType,
            modality = modality.key,
            tier = tier,
            reportTitle = reportTitle,
            focusPrompt = focusPrompt,
            focusPresetId = focusPresetId,
            chapters = mergedChapters,
            outlineJson = outlineJson,
            bookSummary = bookSummary,
            characters = characters,
            timeline = timeline,
            quotes = quotes,
            characterBios = characterBios,
            worldSetting = worldSetting,
            status = "done",
            chapterOverview = chapterOverviewText,
            extendedReading = extendedReading,
            quotePoolJson = DecomposeJsonCodec.encodeQuotePool(verifiedQuotePool),
            verificationJson = DecomposeJsonCodec.encodeVerification(verification),
        )
        return dao.getById(reportId)!!
    }

    private suspend fun generateVolumeDigest(
        bucket: VolumeTreeReducer.VolumeBucket,
        strategy: BookModalityRouter.ModalityStrategy,
        baseSystemPrompt: String,
        model: String?,
        apiKeyOverride: String,
        baseUrlOverride: String,
    ): VolumeTreeReducer.VolumeDigest {
        val chapterText = VolumeTreeReducer.formatChaptersForReduce(bucket.chapters, maxTotalChars = 24_000)
        val prompt = DecomposePrompts.buildVolumeDigestPrompt(bucket.suggestedTitle, chapterText, strategy)
        val raw = callWithRetry(
            prompt = prompt,
            systemPrompt = baseSystemPrompt,
            model = model,
            apiKeyOverride = apiKeyOverride,
            baseUrlOverride = baseUrlOverride,
        )
        val parsed = DecomposeJsonCodec.tryParseJson(DecomposeJsonCodec.stripCodeFences(raw)) as? Map<*, *>
        val title = (parsed?.get("title") as? String)?.trim()?.takeIf { it.isNotEmpty() } ?: bucket.suggestedTitle
        val summary = (parsed?.get("summary") as? String)?.trim()?.takeIf { it.isNotEmpty() }
            ?: raw.trim().take(500).ifBlank { bucket.chapters.joinToString("；") { "${it.title}：${it.summary.take(50)}" }.take(500) }
        val keyEvents = (parsed?.get("keyEvents") as? String)?.trim().orEmpty()
        val keyEntities = (parsed?.get("keyEntities") as? String)?.trim().orEmpty()
        return VolumeTreeReducer.VolumeDigest(
            volumeIndex = bucket.volumeIndex,
            title = title,
            summary = summary,
            keyEvents = keyEvents,
            keyEntities = keyEntities,
            chapters = bucket.chapters,
        )
    }

    private suspend fun persistCheckpoint(
        reportId: Long,
        bookId: Long,
        bookType: String,
        modality: String,
        tier: String,
        reportTitle: String,
        focusPrompt: String,
        focusPresetId: String,
        parts: List<DecomposedChapter>,
        entities: List<ChapterEntityLedger>,
        quotes: List<SalvagedQuote>,
    ) {
        val merged = DynamicMapPacker.mergeSplitChapterResults(parts)
        saveEntity(
            id = reportId,
            bookId = bookId,
            bookType = bookType,
            modality = modality,
            tier = tier,
            reportTitle = reportTitle,
            focusPrompt = focusPrompt,
            focusPresetId = focusPresetId,
            chapters = merged,
            outlineJson = "",
            bookSummary = "",
            characters = "",
            timeline = "",
            quotes = "",
            characterBios = "",
            worldSetting = "",
            status = "generating",
            quotePoolJson = DecomposeJsonCodec.encodeQuotePool(quotes),
        )
        chapterEntityDao.deleteByDecompositionId(reportId)
        if (entities.isNotEmpty()) {
            chapterEntityDao.insertAll(entities.map { it.toEntity(reportId, bookId) })
        }
    }

    // ── 外部控制：取消 / 重试 / 删除单报告 ─────────────────────────────

    fun cancel() {
        generationJob?.cancel()
        retryDeferred?.complete(false)
        retryDeferred = null
        activeBookId = -1L
        activeReportId = 0L
        _state.value = DecomposeState.Idle
    }

    fun answerRetry(retry: Boolean) {
        retryDeferred?.complete(retry)
        retryDeferred = null
    }

    /** 删除指定单份报告（支持同书多报告），若还有其他报告则自动切换展示，否则回到配置页/返回。 */
    fun deleteReport(bookId: Long, reportId: Long, onNoReportsLeft: () -> Unit) {
        scope.launch {
            withContext(Dispatchers.IO) {
                if (reportId > 0L) {
                    dao.deleteById(reportId)
                } else {
                    dao.deleteByBookId(bookId)
                }
                val remaining = dao.getAllByBookId(bookId).filter { it.status == "done" }.map { it.toDomain() }
                withContext(Dispatchers.Main) {
                    if (remaining.isNotEmpty()) {
                        _state.value = DecomposeState.Done(remaining.first(), remaining)
                    } else {
                        _state.value = DecomposeState.Idle
                        onNoReportsLeft()
                    }
                }
            }
        }
    }

    /** 删除当前进行中的拆书进度并回到空闲态/重新开始。 */
    fun deleteProgressAndRestart(bookId: Long, bookType: String) {
        val toDeleteId = activeReportId
        generationJob?.cancel()
        retryDeferred?.complete(false)
        retryDeferred = null
        activeBookId = -1L
        activeReportId = 0L
        scope.launch {
            withContext(Dispatchers.IO) {
                if (toDeleteId > 0L) {
                    dao.deleteById(toDeleteId)
                } else {
                    dao.getLatestGenerating(bookId)?.let { dao.deleteById(it.id) }
                }
            }
            _state.value = DecomposeState.Idle
            start(bookId, bookType)
        }
    }

    // ── 内部工具 ──────────────────────────────────────────────────────

    private suspend fun resolveBaseSystemPrompt(): String {
        val legacyGlobal = promptPresetRepository.getById(PromptKeys.DECOMPOSE_SYSTEM_GLOBAL)
        return if (legacyGlobal != null && promptPresetRepository.isModifiedFromDefault(legacyGlobal)) {
            legacyGlobal.systemPrompt
        } else {
            promptPresetRepository.getGlobalStance().ifBlank {
                "你是专业的书籍拆解助手，负责对给定文学或知识文本进行客观、准确的概括与分析。"
            }
        }
    }

    private suspend fun collectL0CoreEntities(bookId: Long, bookTags: Set<String>): List<String> {
        val result = LinkedHashSet<String>()
        try {
            lorebookRepository.getApplicableEntries(bookId, bookTags).forEach { entry ->
                if (entry.title.length in 2..16) result.add(entry.title.trim())
                entry.keys.filter { it.length in 2..16 }.forEach { result.add(it.trim()) }
            }
        } catch (_: Exception) { }
        try {
            bookKeywordDao.getKeywordsForBookOnce(bookId)
                .take(30)
                .map { it.keyword.trim() }
                .filter { it.length in 2..16 }
                .forEach { result.add(it) }
        } catch (_: Exception) { }
        return result.take(40)
    }

    private suspend fun classifyBook(
        bookId: Long,
        bookTitle: String,
        bookAuthor: String,
        chapters: List<String>,
    ): String {
        return try {
            val sampleTitles = buildList {
                add(chapters.first())
                if (chapters.size > 2) add(chapters[chapters.size / 2])
                if (chapters.size > 1) add(chapters.last())
            }.distinct()
            val samples = chatRepository.getChunksByChapters(bookId, sampleTitles)
                .groupBy { it.chapterTitle }
                .entries
                .joinToString("\n\n") { (title, chunks) ->
                    "【$title】" + chunks.joinToString("") { it.content }.take(1000)
                }

            val toc = chapters.take(40).joinToString("、")
            val rendered = promptPresetRepository.resolveTemplate(
                PromptKeys.DECOMPOSE_CLASSIFY_BOOK,
                mapOf(
                    "book_title" to bookTitle,
                    "author" to bookAuthor.ifBlank { "未知" },
                    "chapter_count" to chapters.size.toString(),
                    "toc" to toc,
                    "samples" to samples,
                ),
            )
            val raw = deepSeekClient.complete(
                prompt = rendered.userPrompt,
                systemPrompt = rendered.systemPrompt,
                model = apiKeyManager.getDecomposeMapModel().ifBlank { null },
                apiKeyOverride = apiKeyManager.getDecomposeApiKey(),
                baseUrlOverride = apiKeyManager.getDecomposeBaseUrl(),
            ).getOrNull()?.trim().orEmpty()
            BookModalityRouter.mapTypeLabel(raw)
        } catch (_: Exception) { "general" }
    }

    private suspend fun callWithRetry(
        prompt: String,
        systemPrompt: String,
        model: String? = null,
        apiKeyOverride: String = "",
        baseUrlOverride: String = "",
        maxTokens: Int = DeepSeekClient.DEFAULT_MAX_OUTPUT_TOKENS,
    ): String {
        for (attempt in 1..3) {
            val result = deepSeekClient.completeWithMeta(
                prompt = prompt,
                systemPrompt = systemPrompt,
                model = model?.takeIf { it.isNotBlank() },
                apiKeyOverride = apiKeyOverride,
                baseUrlOverride = baseUrlOverride,
                maxTokens = maxTokens,
            ).getOrNull() ?: continue
            val raw = result.content.trim()
            if (raw.isNotBlank() && !result.truncated) return raw
        }
        return ""
    }

    private fun buildDefaultReportTitle(tier: String, modality: BookModality, focusPrompt: String): String {
        if (focusPrompt.isNotBlank()) {
            val shortFocus = if (focusPrompt.length <= 16) focusPrompt else focusPrompt.take(16) + "…"
            return "定向：$shortFocus"
        }
        return when (tier) {
            "compact" -> if (modality == BookModality.DISCRETE_REF) "体例导读 (L1)" else "极速导读 (L1)"
            "standard" -> "经济标准 (L2)"
            else -> "深度全析 (L2)"
        }
    }

    private fun buildCorpusSampleForVerification(chapterTextByIndex: Map<Int, String>): String {
        val sb = StringBuilder()
        var budget = 300_000
        for ((_, text) in chapterTextByIndex.toSortedMap()) {
            if (budget <= 0) break
            val takeLen = minOf(text.length, budget)
            sb.append(text, 0, takeLen).append('\n')
            budget -= takeLen
        }
        return sb.toString()
    }

    // ── 持久化与映射 ──────────────────────────────────────────────────

    private suspend fun saveEntity(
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
        bookSummary: String,
        characters: String,
        timeline: String,
        quotes: String,
        characterBios: String,
        worldSetting: String,
        status: String,
        chapterOverview: String = "",
        extendedReading: String = "",
        quotePoolJson: String = "[]",
        verificationJson: String = "",
    ): Long {
        return dao.upsert(
            BookDecompositionEntity(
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
        )
    }

    private fun BookDecompositionEntity.toDomain(): BookDecomposition {
        val chapters = DecomposeJsonCodec.decodeChapters(chapterSummariesJson)
        return BookDecomposition(
            id = id,
            bookId = bookId,
            bookType = bookType,
            modality = modality,
            tier = tier,
            reportTitle = reportTitle.ifBlank {
                if (focusPrompt.isNotBlank()) "定向：${focusPrompt.take(14)}" else DecomposePrompts.tierLabel(tier)
            },
            focusPrompt = focusPrompt,
            focusPresetId = focusPresetId,
            outline = DecomposeJsonCodec.parseOutline(outlineJson, chapters),
            chapters = chapters,
            bookSummary = bookSummary,
            characters = charactersJson,
            timeline = timelineJson,
            quotes = quotesJson,
            characterBios = characterBiosJson,
            worldSetting = worldSettingJson,
            chapterOverview = chapterOverviewJson,
            extendedReading = extendedReadingJson,
            quotePool = DecomposeJsonCodec.decodeQuotePool(quotePoolJson),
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
