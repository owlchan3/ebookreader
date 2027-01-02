package com.ebookreader.ui.decompose

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** 一次只显示一个重试请求，其他工作线程仍可保存结果。 */
internal class AnalysisRetryGate {
    private val lock = Mutex()
    @Volatile private var pending: CompletableDeferred<Boolean>? = null

    suspend fun ask(show: () -> Unit, resume: () -> Unit): Boolean = lock.withLock {
        val answer = CompletableDeferred<Boolean>()
        pending = answer
        try {
            show()
            answer.await().also { resume() }
        } finally {
            pending = null
        }
    }

    fun answer(retry: Boolean) { pending?.complete(retry) }

    fun progress(publish: () -> Unit) {
        if (!lock.tryLock()) return
        try {
            publish()
        } finally {
            lock.unlock()
        }
    }
}
