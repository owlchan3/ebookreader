package com.ebookreader.di

import android.content.Context
import com.ebookreader.data.dictionary.DictionaryService
import com.ebookreader.data.local.AppDatabase
import com.ebookreader.data.ml.EmbeddingModel
import com.ebookreader.data.ml.KeywordExtractor
import com.ebookreader.data.ml.KeywordUpgradeManager
import com.ebookreader.data.network.ApiKeyManager
import com.ebookreader.data.network.CloudTtsClient
import com.ebookreader.data.network.DeepSeekClient
import com.ebookreader.data.repository.AnnotationRepositoryImpl
import com.ebookreader.data.repository.BookRepositoryImpl
import com.ebookreader.data.repository.BookmarkRepositoryImpl
import com.ebookreader.data.repository.ChatRepositoryImpl
import com.ebookreader.data.repository.KeywordRepositoryImpl
import com.ebookreader.data.repository.LorebookRepositoryImpl
import com.ebookreader.data.repository.PromptPresetRepositoryImpl
import com.ebookreader.data.repository.TagRepositoryImpl
import com.ebookreader.domain.repository.AnnotationRepository
import com.ebookreader.domain.repository.BookRepository
import com.ebookreader.domain.repository.BookmarkRepository
import com.ebookreader.domain.repository.ChatRepository
import com.ebookreader.domain.repository.KeywordRepository
import com.ebookreader.domain.repository.LorebookRepository
import com.ebookreader.domain.repository.PromptPresetRepository
import com.ebookreader.domain.repository.TagRepository
import com.ebookreader.ui.recommend.BookVectorStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.sync.Mutex
import okhttp3.OkHttpClient
import java.io.File

/**
 * 全局手动单例依赖装配器：
 * - `init(context)` 仅保存 ApplicationContext，所有重型组件（Room、AI/TTS 客户端、离线词典、关键词提取器）按需懒加载，
 *   显著降低冷启动 `Application.onCreate` 耗时；
 * - 统一提供进程级 `sharedOkHttpClient()`（连接池与线程池复用）与 `ioScope()`（阅读进度等非阻塞持久化）。
 */
object Injector {
    @Volatile
    private var appContext: Context? = null

    private fun requireContext(): Context = appContext
        ?: throw IllegalStateException("Injector not initialized. Call Injector.init(context) first.")

    private val database: AppDatabase by lazy { AppDatabase.getInstance(requireContext()) }
    private val sharedOkHttp: OkHttpClient by lazy { OkHttpClient() }
    private val processIoScope: CoroutineScope by lazy { CoroutineScope(SupervisorJob() + Dispatchers.IO) }

    private val bookRepository: BookRepository by lazy { BookRepositoryImpl(database.bookDao()) }
    private val tagRepository: TagRepository by lazy { TagRepositoryImpl(database.tagDao()) }
    private val bookmarkRepository: BookmarkRepository by lazy { BookmarkRepositoryImpl(database.bookmarkDao()) }
    private val annotationRepository: AnnotationRepository by lazy { AnnotationRepositoryImpl(database.annotationDao()) }
    private val apiKeyManager: ApiKeyManager by lazy { ApiKeyManager(requireContext()) }
    private val promptPresetRepository: PromptPresetRepository by lazy {
        PromptPresetRepositoryImpl(database.promptPresetDao(), database.promptProfileDao())
    }
    private val lorebookRepository: LorebookRepository by lazy { LorebookRepositoryImpl(database.lorebookDao()) }
    private val deepSeekClient: DeepSeekClient by lazy {
        DeepSeekClient(apiKeyManager, promptPresetRepository, sharedOkHttp)
    }
    private val cloudTtsClient: CloudTtsClient by lazy { CloudTtsClient(apiKeyManager, sharedOkHttp) }
    private val embeddingMutex = Mutex()
    private val sharedEmbeddingModel: EmbeddingModel by lazy { EmbeddingModel(requireContext()) }
    private val bookVectorStore: BookVectorStore by lazy {
        BookVectorStore(
            cacheFile = File(requireContext().filesDir, "recommend/book_vectors.bin"),
            embeddingModelProvider = { sharedEmbeddingModel },
            embedMutex = embeddingMutex,
        )
    }
    private val chatRepository: ChatRepository by lazy {
        ChatRepositoryImpl(
            database.chatDao(),
            database.bookChunkDao(),
            database.chunkEmbeddingDao(),
            requireContext(),
            sharedEmbeddingModel = { sharedEmbeddingModel },
            embedMutex = embeddingMutex,
        )
    }
    private val keywordRepository: KeywordRepository by lazy { KeywordRepositoryImpl(database.bookKeywordDao()) }
    private val keywordExtractor: KeywordExtractor by lazy {
        KeywordExtractor(requireContext(), chatRepository, database.bookChunkDao())
    }
    private val keywordUpgradeManager: KeywordUpgradeManager by lazy {
        KeywordUpgradeManager(keywordRepository, keywordExtractor, apiKeyManager, processIoScope)
    }
    private val dictionaryService: DictionaryService by lazy { DictionaryService(requireContext()) }

    fun init(context: Context) {
        appContext = context.applicationContext
    }

    fun sharedOkHttpClient(): OkHttpClient = sharedOkHttp

    fun ioScope(): CoroutineScope = processIoScope

    fun bookRepository(): BookRepository = bookRepository

    fun tagRepository(): TagRepository = tagRepository

    fun bookmarkRepository(): BookmarkRepository = bookmarkRepository

    fun annotationRepository(): AnnotationRepository = annotationRepository

    fun chatRepository(): ChatRepository = chatRepository

    fun keywordRepository(): KeywordRepository = keywordRepository

    fun keywordExtractor(): KeywordExtractor = keywordExtractor

    fun apiKeyManager(): ApiKeyManager = apiKeyManager

    fun deepSeekClient(): DeepSeekClient = deepSeekClient

    fun cloudTtsClient(): CloudTtsClient = cloudTtsClient

    fun appDatabase(): AppDatabase = database

    fun dictionaryService(): DictionaryService = dictionaryService

    fun promptPresetRepository(): PromptPresetRepository = promptPresetRepository

    fun lorebookRepository(): LorebookRepository = lorebookRepository

    fun bookVectorStore(): BookVectorStore = bookVectorStore

    fun keywordUpgradeManager(): KeywordUpgradeManager = keywordUpgradeManager
}
