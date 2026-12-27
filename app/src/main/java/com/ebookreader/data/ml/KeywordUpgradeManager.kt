package com.ebookreader.data.ml

import com.ebookreader.data.network.ApiKeyManager
import com.ebookreader.domain.repository.KeywordRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.yield
import timber.log.Timber

/**
 * 关键词词云算法版本自动升级器（Stage R0）：
 * - 对书库中「已生成过旧版关键词词云」的书籍，在应用启动后于后台低优先级静默重算并原地覆盖；
 * - 逐本记录已升级 bookId，支持中断续传且绝不重复计算；
 * - 不影响冷启动耗时（延迟 2.5s 启动，每本书间隔 300ms 让出 CPU）。
 */
class KeywordUpgradeManager(
    private val keywordRepository: KeywordRepository,
    private val keywordExtractor: KeywordExtractor,
    private val apiKeyManager: ApiKeyManager,
    private val ioScope: CoroutineScope,
) {
    companion object {
        /** 当前关键词算法版本（v2 = Stage R0 亚线性 TF + 分块分布度 + 比例 MMR + 平滑权重映射）。 */
        const val CURRENT_VERSION = 2
    }

    private val runMutex = Mutex()
    private val bookMutex = Mutex()

    @Volatile
    private var started = false

    /** 启动一次性后台静默升级（幂等，多次调用只启动一次）。 */
    fun startBackgroundUpgradeIfNeeded() {
        if (started) return
        started = true
        ioScope.launch(Dispatchers.Default) {
            delay(2_500L)
            runMutex.withLock {
                try {
                    val existingBookIds = keywordRepository.getAllKeywordsByBook().keys
                    if (existingBookIds.isEmpty()) return@withLock
                    val upgraded = apiKeyManager.getKeywordUpgradedBookIds(CURRENT_VERSION)
                    val pending = existingBookIds.filter { it !in upgraded }
                    if (pending.isEmpty()) return@withLock
                    Timber.i("KeywordUpgradeManager: upgrading ${pending.size} books to algo v$CURRENT_VERSION")
                    for (bookId in pending) {
                        upgradeSingleBook(bookId)
                        yield()
                        delay(300L)
                    }
                } catch (e: Exception) {
                    Timber.w(e, "KeywordUpgradeManager background pass aborted")
                }
            }
        }
    }

    /** 用户点开某本已有旧词云的书籍详情页时，优先升级该书词云（Room Flow 会自动刷新界面）。 */
    fun prioritizeBookIfNeeded(bookId: Long) {
        if (bookId <= 0L) return
        if (bookId in apiKeyManager.getKeywordUpgradedBookIds(CURRENT_VERSION)) return
        ioScope.launch(Dispatchers.Default) {
            val existing = runCatching { keywordRepository.getKeywordsForBookOnce(bookId) }.getOrDefault(emptyList())
            if (existing.isNotEmpty()) {
                upgradeSingleBook(bookId)
            }
        }
    }

    private suspend fun upgradeSingleBook(bookId: Long) {
        bookMutex.withLock {
            if (bookId in apiKeyManager.getKeywordUpgradedBookIds(CURRENT_VERSION)) return
            try {
                // forceReindex = false：复用已有分块，避免重复解析整本 EPUB
                val keywords = keywordExtractor.extract(bookId, forceReindex = false)
                if (keywords.isNotEmpty()) {
                    keywordRepository.replaceKeywords(bookId, keywords)
                }
                apiKeyManager.markKeywordUpgraded(CURRENT_VERSION, bookId)
            } catch (e: Exception) {
                Timber.w(e, "KeywordUpgradeManager: failed to upgrade bookId=$bookId")
            }
        }
    }
}
