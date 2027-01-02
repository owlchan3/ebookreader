package com.ebookreader.ui.decompose

import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update

/** 每本书独立调节并发。只限制在途请求，不改变模型、输入或输出预算。 */
internal class AnalysisConcurrency {
    companion object {
        const val MAX = 12
    }

    private data class Window(
        val limit: Int = 5,
        val running: Int = 0,
        val successes: Int = 0,
        val resumeAt: Long = 0,
    )

    private val window = MutableStateFlow(Window())
    val limit get() = window.value.limit

    private suspend fun acquire() {
        while (true) {
            val current = window.first { it.running < it.limit }
            val pause = current.resumeAt - System.currentTimeMillis()
            if (pause > 0) {
                delay(pause)
            } else if (window.compareAndSet(current, current.copy(running = current.running + 1))) {
                return
            }
        }
    }

    suspend fun <T> request(block: suspend () -> Result<T>): Result<T> {
        acquire()
        var result: Result<T>? = null
        try {
            return block().also { result = it }
        } finally {
            val error = result?.exceptionOrNull()?.message.orEmpty()
            val limited = error.startsWith("API 错误 429:") || error.startsWith("API 错误 503:")
            val now = System.currentTimeMillis()
            window.update { old ->
                val next = old.copy(running = old.running - 1)
                when {
                    old.resumeAt > now -> next
                    limited -> next.copy(limit = (old.limit / 2).coerceAtLeast(1), successes = 0, resumeAt = now + 2000)
                    result?.isSuccess != true || old.limit == MAX -> next
                    old.successes + 1 < old.limit -> next.copy(successes = old.successes + 1)
                    else -> next.copy(limit = (old.limit + 2).coerceAtMost(MAX), successes = 0)
                }
            }
        }
    }

    /** 固定数量的协程按需领取批次，输出始终按输入排列。 */
    suspend fun <T, R> map(items: List<T>, block: suspend (Int, T) -> R): List<R> = coroutineScope {
        val index = AtomicInteger()
        List(minOf(MAX, items.size)) {
            async {
                val finished = mutableListOf<IndexedValue<R>>()
                while (true) {
                    val i = index.getAndIncrement()
                    if (i >= items.size) break
                    finished.add(IndexedValue(i, block(i, items[i])))
                }
                finished
            }
        }.awaitAll().flatten().sortedBy { it.index }.map { it.value }
    }
}
