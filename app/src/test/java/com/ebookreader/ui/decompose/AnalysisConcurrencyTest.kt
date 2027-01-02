package com.ebookreader.ui.decompose

import java.util.concurrent.atomic.AtomicInteger
import kotlin.system.measureTimeMillis
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.yield
import org.junit.Assert.*
import org.junit.Test

class AnalysisConcurrencyTest {
    @Test fun sameBatchesAndOrderUnderVariableLatency() = runBlocking {
        val inputs = (0 until 96).toList()
        val concurrency = AnalysisConcurrency()
        val active = AtomicInteger()
        val peak = AtomicInteger()
        val seen = IntArray(inputs.size)
        suspend fun simulate(id: Int): Int {
            delay(20L + id % 4 * 5L)
            return id * 2
        }
        val baseline = Semaphore(3)
        val oldMs = measureTimeMillis {
            val prior = coroutineScope { inputs.map { async { baseline.withPermit { simulate(it) } } }.awaitAll() }
            assertEquals(inputs.map { it * 2 }, prior)
        }
        val newMs = measureTimeMillis {
            val result = concurrency.map(inputs) { index, id ->
                concurrency.request {
                    seen[index]++
                    peak.updateAndGet { maxOf(it, active.get() + 1) }
                    active.incrementAndGet()
                    val output = simulate(id)
                    active.decrementAndGet()
                    Result.success(output)
                }.getOrThrow()
            }
            assertEquals(inputs.map { it * 2 }, result)
        }
        assertTrue(seen.all { it == 1 })
        assertEquals(AnalysisConcurrency.MAX, peak.get())
        println("96 batches, simulated 20-35ms: old=$oldMs ms, new=$newMs ms, peak=" + peak.get())
    }

    @Test fun throttlingAndCancellationReleaseCapacity() = runBlocking {
        val scheduler = AnalysisConcurrency()
        val failure = scheduler.request<Unit> { Result.failure(Exception("API 错误 429: busy")) }
        assertTrue(failure.isFailure)
        assertEquals(2, scheduler.limit)
        val normal = AnalysisConcurrency()
        val busy = launch {
            normal.map((1..20).toList()) { _, _ ->
                normal.request { delay(5000); Result.success(Unit) }
            }
        }
        yield()
        yield()
        busy.cancelAndJoin()
        withTimeout(1000) { normal.request { Result.success(Unit) }.getOrThrow() }
    }

    @Test fun notificationShowsActualStageAndCount() {
        assertEquals("书籍分析 · 准备材料", AnalysisProgress(1,4,0,0).title("准备材料"))
        assertEquals("1/4 · 逐章整理  7/18", AnalysisProgress(1,4,7,18).title("逐章整理"))
        assertEquals("4/4 · 撰写导读  5/5", AnalysisProgress(4,4,6,5).title("撰写导读"))
    }
}
