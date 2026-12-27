package com.ebookreader.data.network

import com.ebookreader.di.Injector
import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Call
import okhttp3.Callback
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume

/**
 * 推荐系统专用可取消异步 HTTP 与统一书源熔断器：
 * - 使用 `suspendCancellableCoroutine` + `call.enqueue` + `invokeOnCancellation { call.cancel() }`，
 *   彻底解决同步 `call.execute()` 无法响应 `withTimeoutOrNull` 取消、导致被墙/失效源拖死整页 15–20 秒的问题；
 * - 复用 `Injector.sharedOkHttpClient()` 连接池与线程池，并设置 2s 连接 / 2.5s 读取 / 2.8s 总调用硬超时；
 * - 统一熔断器覆盖全部 Tier 1/2/3 书源：连续失败 2 次自动冷却 30 分钟，后续刷新 0ms 跳过不可达书源。
 */
object CancellableHttp {

    private val sharedClient: OkHttpClient by lazy {
        val base = runCatching { Injector.sharedOkHttpClient() }.getOrElse { OkHttpClient() }
        base.newBuilder()
            .connectTimeout(2, TimeUnit.SECONDS)
            .readTimeout(2_500, TimeUnit.MILLISECONDS)
            .writeTimeout(2, TimeUnit.SECONDS)
            .callTimeout(2_800, TimeUnit.MILLISECONDS)
            .build()
    }

    fun recommendClient(): OkHttpClient = sharedClient

    suspend fun executeString(request: Request, client: OkHttpClient = sharedClient): String? =
        executeBytes(request, client)?.toString(Charsets.UTF_8)

    suspend fun executeBytes(request: Request, client: OkHttpClient = sharedClient): ByteArray? =
        suspendCancellableCoroutine { cont ->
            val call = client.newCall(request)
            cont.invokeOnCancellation {
                runCatching { call.cancel() }
            }
            call.enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) {
                    if (cont.isActive) cont.resume(null)
                }

                override fun onResponse(call: Call, response: Response) {
                    val data = try {
                        response.use { resp ->
                            if (resp.isSuccessful) resp.body?.bytes() else null
                        }
                    } catch (_: Exception) {
                        null
                    }
                    if (cont.isActive) cont.resume(data)
                }
            })
        }
}

/** 统一书源健康熔断器：任意来源（含 Google Books/Open Library/Pixiv/自定义站）连续失败 2 次冷却 30 分钟。 */
object SourceCircuitBreaker {
    private const val COOLDOWN_MS = 30L * 60 * 1000
    private const val FAILURE_THRESHOLD = 2

    private val failureCounts = ConcurrentHashMap<String, Int>()
    private val cooldownUntil = ConcurrentHashMap<String, Long>()

    fun isCoolingDown(sourceKey: String, nowMs: Long = System.currentTimeMillis()): Boolean {
        val until = cooldownUntil[sourceKey] ?: return false
        if (nowMs >= until) {
            cooldownUntil.remove(sourceKey)
            failureCounts.remove(sourceKey)
            return false
        }
        return true
    }

    fun recordFailure(sourceKey: String, nowMs: Long = System.currentTimeMillis()) {
        val count = (failureCounts[sourceKey] ?: 0) + 1
        failureCounts[sourceKey] = count
        if (count >= FAILURE_THRESHOLD) {
            cooldownUntil[sourceKey] = nowMs + COOLDOWN_MS
        }
    }

    fun clearFailure(sourceKey: String) {
        failureCounts.remove(sourceKey)
        cooldownUntil.remove(sourceKey)
    }
}
