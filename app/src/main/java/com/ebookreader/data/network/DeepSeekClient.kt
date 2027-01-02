package com.ebookreader.data.network

import com.ebookreader.domain.model.BookChunk
import com.ebookreader.domain.model.ChatMessage
import com.ebookreader.domain.model.RenderedPrompt
import com.ebookreader.domain.prompt.DefaultPromptPresets
import com.ebookreader.domain.prompt.PromptKeys
import com.ebookreader.domain.prompt.PromptTemplateEngine
import com.ebookreader.domain.rag.ClassicalQueryBridger
import com.ebookreader.domain.repository.PromptPresetRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.Callback
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.Proxy
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

class DeepSeekClient(
    private val apiKeyManager: ApiKeyManager,
    private val promptPresetRepository: PromptPresetRepository? = null,
    baseClient: OkHttpClient = OkHttpClient(),
) {

    companion object {
        private const val CHAT_PATH = "/chat/completions"

        /**
         * 单次请求输出上限的默认值。8192 是 deepseek-chat 官方允许的最大值，
         * 对官方端点最安全；推理模型（如 deepseek-reasoner）思维链与正文共享输出上限，
         * 会优先尝试 [REASONING_MAX_OUTPUT_TOKENS]，若第三方端点报 400 再自动回退 8192。
         */
        internal const val DEFAULT_MAX_OUTPUT_TOKENS = 8192
        internal const val REASONING_MAX_OUTPUT_TOKENS = 16384

        /**
         * 撞上单次上限后自动续写的最大轮数。
         * 10 × 8192 ≈ 80K tokens，确保超长专家级专著报告与大型 JSON 图谱绝不中途截断。
         */
        private const val MAX_CONTINUATION_ROUNDS = 10

        /**
         * 续写时回填的「已写内容」窗口上限。
         * 提升至 18,000 字并在超长时提取前文已完成模块清单，彻底避免模型遗忘已输出过的 MODULE 标记而重复生成。
         */
        internal const val CONTINUATION_TAIL_CHARS = 18_000

        /**
         * 续写轮附加的精准指令：严格无缝衔接、禁开场白、禁额外代码块包裹、禁重复前文。
         */
        private const val CONTINUE_INSTRUCTION =
            "你的上一条输出因单次 token 长度限制在末尾处中断。请严格从上方最后一个字符之后紧接着往下写，把剩余全部内容完整写完。\n" +
                "硬性规则：\n" +
                "1. 绝对不要重复上方已经输出过的任何句子、标题、JSON 字段或 ===MODULE:...=== 段落；\n" +
                "2. 绝对不要输出「好的」「继续」「紧接上文」「以下是剩余部分」等任何开场白或解释；\n" +
                "3. 如果中断处位于单词、句子或 JSON 字符串中间，请直接补全后半截字符，不要在开头额外添加 ``` 代码块标记。"

        /** 续写轮数用尽仍未写完时追加到结尾的提示（仅用于面向用户的自由对话）。 */
        const val TRUNCATION_NOTICE = "\n\n> ⚠️ 内容较长，已达单次生成上限，以上内容可能未写完。"

        private val REASONING_MODEL_HINTS = listOf(
            "reasoner", "deepseek-r1", "-r1", "/r1", "qwq", "o1-", "o1", "o3-", "o3", "o4-mini", "thinking",
        )

        private val STRUCTURAL_ANCHOR_REGEX = Regex(
            """^\s*(?:<<<\s*SECTION\s*[:：][^>]+>>>|===\s*MODULE\s*[:：]\s*[A-Za-z0-9_]+\s*===|#{1,3}\s+\S.{0,40})""",
        )

        private val CONTINUATION_PREAMBLE_REGEX = Regex(
            """^(?:好的[，,。！!]?\s*)?(?:我来|现在|下面)?(?:继续(?:为您)?(?:输出|生成|撰写|补充)?|紧接上文|接上文)[：:，,\s]*\n+""",
        )

        private val LEADING_FENCE_REGEX = Regex("""^\s*```(?:json|markdown|md|text)?\s*\n""", RegexOption.IGNORE_CASE)
        private val TRAILING_FENCE_REGEX = Regex("""\n\s*```\s*$""")

        /** 判断模型名是否为思维链推理模型（reasoning_content 与 content 共享或需要更高输出预算）。 */
        internal fun isReasoningModel(model: String): Boolean {
            val lower = model.trim().lowercase()
            if (lower.isEmpty()) return false
            return REASONING_MODEL_HINTS.any { hint ->
                if (hint == "o1" || hint == "o3") {
                    lower == hint || lower.endsWith("/$hint")
                } else {
                    lower.contains(hint)
                }
            }
        }

        /**
         * 构建续写轮回填给 assistant 角色的上下文窗口（纯 Kotlin 可测）：
         * - `<= maxTailChars` 时完整回填全文，模型 100% 掌握已写进度；
         * - `> maxTailChars` 时提取被截掉前文中的 `===MODULE:...===` 与一级/二级标题清单 + 末尾 `maxTailChars` 原文。
         */
        internal fun buildContinuationAssistantWindow(
            accumulated: String,
            maxTailChars: Int = CONTINUATION_TAIL_CHARS,
        ): String {
            if (accumulated.length <= maxTailChars) return accumulated
            val omittedPrefix = accumulated.substring(0, accumulated.length - maxTailChars)
            val tail = accumulated.takeLast(maxTailChars)
            val completedAnchors = omittedPrefix.lineSequence()
                .mapNotNull { line -> STRUCTURAL_ANCHOR_REGEX.find(line)?.value?.trim() }
                .distinct()
                .take(24)
                .toList()
            return if (completedAnchors.isEmpty()) {
                tail
            } else {
                buildString(tail.length + 256) {
                    append("[前文已完成部分结构锚点（切勿重复）：")
                    append(completedAnchors.joinToString(" / "))
                    append("]\n")
                    append(tail)
                }
            }
        }

        /**
         * 无损拼接续写片段（纯 Kotlin 可测）：
         * 1. 剥离模型偶发附带的「好的，继续：」开场白；
         * 2. 若前文并未处于未闭合的 ``` 代码块内，而续写片段擅自以 ```json / ```markdown 开头，自动剥离多余围栏；
         * 3. 检测并消除前文末尾与续写开头的精确重叠字符（4..120 字窗口），防止断句重述破坏 JSON 或正文连贯性。
         */
        internal fun stitchContinuation(existing: String, nextChunk: String): String {
            if (existing.isEmpty()) return nextChunk
            if (nextChunk.isEmpty()) return existing

            var cleaned = CONTINUATION_PREAMBLE_REGEX.replaceFirst(nextChunk, "")

            val fenceCountInExisting = Regex("```").findAll(existing).count()
            val insideUnclosedFence = (fenceCountInExisting % 2) == 1
            if (!insideUnclosedFence && LEADING_FENCE_REGEX.containsMatchIn(cleaned)) {
                cleaned = LEADING_FENCE_REGEX.replaceFirst(cleaned, "")
                val innerFences = Regex("```").findAll(cleaned).count()
                if (innerFences % 2 == 1 && TRAILING_FENCE_REGEX.containsMatchIn(cleaned)) {
                    cleaned = TRAILING_FENCE_REGEX.replaceFirst(cleaned, "")
                }
            }

            val overlap = findSuffixPrefixOverlap(existing, cleaned, minOverlap = 4, maxOverlap = 120)
            return if (overlap > 0) {
                existing + cleaned.substring(overlap)
            } else {
                existing + cleaned
            }
        }

        internal fun findSuffixPrefixOverlap(
            existing: String,
            next: String,
            minOverlap: Int = 4,
            maxOverlap: Int = 120,
        ): Int {
            val maxLen = minOf(existing.length, next.length, maxOverlap)
            if (maxLen < minOverlap) return 0
            for (len in maxLen downTo minOverlap) {
                val candidate = next.substring(0, len)
                // 避免把纯空格/分隔线当成有效重叠误删（例如 Markdown 表格或缩进）
                if (candidate.all { it.isWhitespace() || it == '-' || it == '|' || it == '*' }) continue
                if (existing.regionMatches(existing.length - len, next, 0, len)) {
                    return len
                }
            }
            return 0
        }

        /**
         * 解析模型返回的重排段落编号（模型看到的是 1-based「段落 1..N」），
         * 转换为去重且在合法范围内的 0-based 下标列表。
         */
        internal fun parseRerankIndices(content: String, chunkCount: Int, topK: Int): List<Int> {
            if (chunkCount <= 0 || topK <= 0) return emptyList()
            val numberRegex = Regex("""\d+""")
            return content.trim().lines()
                .mapNotNull { line ->
                    val num = numberRegex.find(line)?.value?.toIntOrNull()
                    num?.let { it - 1 }
                }
                .filter { it in 0 until chunkCount }
                .distinct()
                .take(topK)
                .toList()
        }
    }

    private val client = baseClient.newBuilder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(180, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .proxy(Proxy.NO_PROXY) // bypass system proxy to avoid response buffering
        .build()

    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()

    private fun chatUrl(): String = apiKeyManager.getBaseUrl().trimEnd('/') + CHAT_PATH

    /** 可即时响应协程取消的异步 HTTP 调用（取消时 0ms 中断底层 Socket，不再死等 180s）。 */
    private suspend fun executeCancellable(request: Request): Pair<Int, String> =
        suspendCancellableCoroutine { cont ->
            val call = client.newCall(request)
            cont.invokeOnCancellation { runCatching { call.cancel() } }
            call.enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) {
                    if (cont.isActive) cont.resumeWithException(e)
                }

                override fun onResponse(call: Call, response: Response) {
                    response.use { resp ->
                        val bodyStr = runCatching { resp.body?.string().orEmpty() }.getOrDefault("")
                        if (cont.isActive) cont.resume(resp.code to bodyStr)
                    }
                }
            })
        }

    private suspend fun resolvePrompt(id: String, variables: Map<String, String>): RenderedPrompt {
        promptPresetRepository?.let { return it.resolveTemplate(id, variables) }
        val builtIn = DefaultPromptPresets.findById(id)
        return RenderedPrompt(
            systemPrompt = PromptTemplateEngine.render(builtIn?.systemPrompt.orEmpty(), variables),
            userPrompt = PromptTemplateEngine.render(builtIn?.userPrompt.orEmpty(), variables),
        )
    }

    /** 非流式补全的完整结果。[truncated] 为 true 表示续写轮数已用尽、模型仍未写完。 */
    data class Completion(val content: String, val truncated: Boolean)

    /** Non-streaming completion (for smart description generation). */
    suspend fun complete(prompt: String, systemPrompt: String): Result<String> =
        complete(prompt, systemPrompt, null, "", "", DEFAULT_MAX_OUTPUT_TOKENS)

    /** Non-streaming completion with explicit model override (null/blank = 沿用主模型)。 */
    suspend fun complete(prompt: String, systemPrompt: String, model: String?): Result<String> =
        complete(prompt, systemPrompt, model, "", "", DEFAULT_MAX_OUTPUT_TOKENS)

    /**
     * 非流式补全，可整体覆盖 model / apiKey / baseUrl（空 = 沿用主配置）。
     *
     * 撞上单次输出上限会自动续写（见 [completeWithMeta]），返回的内容通常已经完整；
     * 只有续写轮数用尽仍未写完时，才在末尾追加 [TRUNCATION_NOTICE] 作为提示。
     */
    suspend fun complete(
        prompt: String,
        systemPrompt: String,
        model: String?,
        apiKeyOverride: String,
        baseUrlOverride: String,
        maxTokens: Int = DEFAULT_MAX_OUTPUT_TOKENS,
    ): Result<String> =
        completeWithMeta(prompt, systemPrompt, model, apiKeyOverride, baseUrlOverride, maxTokens)
            .map { if (it.truncated) it.content + TRUNCATION_NOTICE else it.content }

    /**
     * 非流式补全，撞上单次输出上限时自动续写，直到模型自然写完。
     *
     * 续写做法：把已写内容作为 assistant 消息回填，再补一条极简的续写指令，让模型把这件事
     * 当成「同一段话还没写完」而不是一次新请求 —— 这样它不会加开场白、不会复述已写内容。
     *
     * maxTokens 原样透传给服务端，不再做上夹取 —— 各厂商合法区间不一致，
     * 传了超出该端点范围的值会被服务端拒绝（HTTP 400），调用方需自己确认所用模型的上限。
     */
    suspend fun completeWithMeta(
        prompt: String,
        systemPrompt: String,
        model: String?,
        apiKeyOverride: String,
        baseUrlOverride: String,
        maxTokens: Int = DEFAULT_MAX_OUTPUT_TOKENS,
    ): Result<Completion> {
        val apiKey = apiKeyOverride.takeIf { it.isNotBlank() } ?: apiKeyManager.getApiKey()
        if (apiKey.isBlank()) return Result.failure(Exception("API Key 未配置"))
        val effectiveModel = model?.takeIf { it.isNotBlank() } ?: apiKeyManager.getModel()
        val baseUrl = (baseUrlOverride.takeIf { it.isNotBlank() } ?: apiKeyManager.getBaseUrl()).trimEnd('/')
        val reasoningModel = isReasoningModel(effectiveModel)
        // 推理模型（如 deepseek-reasoner / R1）的思维链与正文共享输出预算，8192 易在思考中途耗尽导致正文截断；
        // 默认自动放宽至 16384，若中转站上限锁死 8192 返回 HTTP 400，则当场无缝回退 8192。
        var budget = if (reasoningModel && maxTokens == DEFAULT_MAX_OUTPUT_TOKENS) {
            REASONING_MAX_OUTPUT_TOKENS
        } else {
            maxTokens.coerceAtLeast(1)
        }

        return withContext(Dispatchers.IO) {
            try {
                var accumulated = ""
                var truncated = false
                var round = 0
                while (round < MAX_CONTINUATION_ROUNDS) {
                    val messages = JSONArray().apply {
                        put(JSONObject().apply { put("role", "system"); put("content", systemPrompt) })
                        put(JSONObject().apply { put("role", "user"); put("content", prompt) })
                        if (round > 0 && accumulated.isNotEmpty()) {
                            put(JSONObject().apply {
                                put("role", "assistant")
                                put("content", buildContinuationAssistantWindow(accumulated))
                            })
                            put(JSONObject().apply {
                                put("role", "user")
                                put("content", CONTINUE_INSTRUCTION)
                            })
                        }
                    }

                    val body = JSONObject().apply {
                        put("model", effectiveModel)
                        put("messages", messages)
                        put("stream", false)
                        put("max_tokens", budget)
                    }
                    val request = Request.Builder()
                        .url(baseUrl + CHAT_PATH)
                        .header("Authorization", "Bearer $apiKey")
                        .header("Content-Type", "application/json")
                        .post(body.toString().toRequestBody(jsonMediaType))
                        .build()

                    val (code, responseBody) = executeCancellable(request)
                    if (code !in 200..299) {
                        // 若推理模型因 max_tokens=16384 被兼容网关拒绝（400），自动降回 8192 原地重试本轮
                        if (code == 400 && budget > DEFAULT_MAX_OUTPUT_TOKENS) {
                            budget = DEFAULT_MAX_OUTPUT_TOKENS
                            continue
                        }
                        return@withContext Result.failure(Exception("API 错误 $code: $responseBody"))
                    }
                    val rootJson = JSONObject(responseBody)
                    val choices = rootJson.optJSONArray("choices")
                    val choice = if (choices != null && choices.length() > 0) choices.optJSONObject(0) else null
                    if (choice == null) {
                        return@withContext Result.failure(Exception("API 返回无有效 choices"))
                    }
                    val msgObj = choice.optJSONObject("message")
                    val content = if (msgObj == null || msgObj.isNull("content")) "" else msgObj.optString("content", "")
                    val reasoning = if (msgObj == null || msgObj.isNull("reasoning_content")) "" else msgObj.optString("reasoning_content", "")

                    accumulated = if (round == 0) content else stitchContinuation(accumulated, content)

                    val finishReason = choice.optString("finish_reason", "")
                    if (finishReason != "length") {
                        truncated = false
                        break
                    }
                    truncated = true
                    // 若整轮既无正文也无推理链产出，说明已无法继续推进
                    if ((content.isEmpty() && reasoning.isEmpty()) || round == MAX_CONTINUATION_ROUNDS - 1) break
                    // 若推理链占满了 8192 导致 content 为空，且尚未提升预算，则尝试提升预算重跑
                    if (content.isEmpty() && reasoning.isNotEmpty() && round == 0 && budget < REASONING_MAX_OUTPUT_TOKENS) {
                        budget = REASONING_MAX_OUTPUT_TOKENS
                        continue
                    }
                    if (content.isEmpty()) break
                    round++
                }
                Result.success(Completion(accumulated.trim(), truncated))
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                Result.failure(e)
            }
        }
    }

    /** 单轮流式请求的结果：该轮的结束原因 + 实际产出的 token 数。 */
    private class StreamRound(val finishReason: String, val tokenCount: Int)

    /**
     * Streaming chat completion. Invokes callbacks for each token.
     * For deepseek-reasoner, reasoning_content is delivered via onReasoningToken.
     *
     * 撞上单次输出上限时自动续写：始终以干净的单对 `[assistant(已完成窗口), user(续写指令)]` 续接，
     * 避免多轮叠加破坏上下文注意力。
     */
    fun streamChat(
        messages: List<ChatMessage>,
        systemPrompt: String,
        onToken: (String) -> Unit,
        onReasoningToken: ((String) -> Unit)? = null,
        onComplete: () -> Unit,
        onError: (Throwable) -> Unit,
        onDiagnostic: ((String) -> Unit)? = null,
    ) {
        val apiKey = apiKeyManager.getApiKey()
        if (apiKey.isBlank()) {
            onError(Exception("API Key 未配置"))
            return
        }

        Thread {
            try {
                val diag = StringBuilder()
                val accumulated = StringBuilder()
                var truncated = false
                var round = 0
                while (true) {
                    val history = JSONArray().apply {
                        put(JSONObject().apply { put("role", "system"); put("content", systemPrompt) })
                        messages.forEach { msg ->
                            put(JSONObject().apply {
                                put("role", msg.role)
                                put("content", msg.content)
                            })
                        }
                        if (round > 0 && accumulated.isNotEmpty()) {
                            put(JSONObject().apply {
                                put("role", "assistant")
                                put("content", buildContinuationAssistantWindow(accumulated.toString()))
                            })
                            put(JSONObject().apply {
                                put("role", "user")
                                put("content", CONTINUE_INSTRUCTION)
                            })
                        }
                    }

                    diag.appendLine()
                    diag.appendLine("=== 第 ${round + 1} 轮请求 ===")
                    onDiagnostic?.invoke(diag.toString())

                    val result = streamRound(
                        apiKey = apiKey,
                        history = history,
                        round = round,
                        onToken = { token ->
                            accumulated.append(token)
                            onToken(token)
                        },
                        // 思考过程只在第一轮透出；续写轮不重复展示思维链
                        onReasoningToken = if (round == 0) onReasoningToken else null,
                        diag = diag,
                        onDiagnostic = onDiagnostic,
                    )

                    if (result.finishReason != "length") {
                        truncated = false
                        break
                    }
                    truncated = true
                    if (result.tokenCount == 0 || round >= MAX_CONTINUATION_ROUNDS - 1) break

                    round++
                    diag.appendLine("--- 撞上单次上限，自动续写第 ${round + 1} 轮 ---")
                }
                diag.appendLine(
                    "=== 流结束: 共 ${round + 1} 轮, 累计 ${accumulated.length} 字" +
                        (if (truncated) " (续写轮数用尽仍未写完)" else "") + " ==="
                )
                onDiagnostic?.invoke(diag.toString())
                if (truncated) onToken(TRUNCATION_NOTICE)
                onComplete()
            } catch (e: Exception) {
                onDiagnostic?.invoke("!!! 异常: ${e.message}\n${e.stackTraceToString().take(1000)}")
                onError(e)
            }
        }.apply { isDaemon = true }.start()
    }

    /**
     * 发一轮流式请求，把 token 透出给调用方，返回该轮的 finish_reason 与 token 数，
     * 由 [streamChat] 决定是否需要续写。出错直接抛异常，交给 [streamChat] 统一兜住。
     */
    private fun streamRound(
        apiKey: String,
        history: JSONArray,
        round: Int,
        onToken: (String) -> Unit,
        onReasoningToken: ((String) -> Unit)?,
        diag: StringBuilder,
        onDiagnostic: ((String) -> Unit)?,
    ): StreamRound {
        val currentModel = apiKeyManager.getModel()
        val initialMaxTokens = if (isReasoningModel(currentModel)) REASONING_MAX_OUTPUT_TOKENS else DEFAULT_MAX_OUTPUT_TOKENS

        fun executeStreamWithBudget(maxTokens: Int): okhttp3.Response {
            val body = JSONObject().apply {
                put("model", currentModel)
                put("messages", history)
                put("stream", true)
                put("max_tokens", maxTokens)
            }
            val request = Request.Builder()
                .url(chatUrl())
                .header("Authorization", "Bearer $apiKey")
                .header("Content-Type", "application/json")
                .header("Accept", "text/event-stream")
                .post(body.toString().toRequestBody(jsonMediaType))
                .build()

            diag.appendLine("URL: ${chatUrl()}")
            diag.appendLine("Model: $currentModel (max_tokens=$maxTokens)")
            diag.appendLine("Messages: ${history.length()}条 (含system)")
            diag.appendLine("SystemPrompt: ${history.getJSONObject(0).optString("content").length}字")
            diag.appendLine("Body: ${body.toString().length}字")
            diag.appendLine("--- 发送请求中 ---")
            onDiagnostic?.invoke(diag.toString())
            return client.newCall(request).execute()
        }

        var response = executeStreamWithBudget(initialMaxTokens)
        if (response.code == 400 && initialMaxTokens > DEFAULT_MAX_OUTPUT_TOKENS) {
            response.close()
            diag.appendLine("端点不支持 max_tokens=$initialMaxTokens，自动回退 $DEFAULT_MAX_OUTPUT_TOKENS 重试…")
            onDiagnostic?.invoke(diag.toString())
            response = executeStreamWithBudget(DEFAULT_MAX_OUTPUT_TOKENS)
        }

        diag.appendLine("--- 响应 ---")
        diag.appendLine("HTTP状态: ${response.code}")
        diag.appendLine("Content-Type: ${response.header("Content-Type") ?: "无"}")
        onDiagnostic?.invoke(diag.toString())

        if (!response.isSuccessful) {
            val errorBody = response.body?.string() ?: ""
            diag.appendLine("!!! API错误: code=${response.code}")
            diag.appendLine("错误体: ${errorBody.take(500)}")
            onDiagnostic?.invoke(diag.toString())
            throw Exception("API 错误 ${response.code}: $errorBody")
        }
        val source = response.body?.source() ?: run {
            diag.appendLine("!!! 响应体为空")
            onDiagnostic?.invoke(diag.toString())
            throw Exception("空响应")
        }

        var lineCount = 0
        var dataLineCount = 0
        var tokenCount = 0
        var reasoningCount = 0
        var finishReason = ""
        var firstReasoningToken = true
        var firstContentToken = true
        while (!source.exhausted()) {
            val line = source.readUtf8Line() ?: break
            lineCount++
            // 只有第一轮 dump 原始行，否则续写几轮下来诊断页会被刷爆
            if (round == 0 && lineCount <= 20) {
                diag.appendLine("RAW$lineCount: $line")
            }
            if (line.startsWith("data: ")) {
                dataLineCount++
                val data = line.removePrefix("data: ").trim()
                if (data == "[DONE]") {
                    diag.appendLine("收到[DONE] data行=$dataLineCount token=$tokenCount")
                    onDiagnostic?.invoke(diag.toString())
                    break
                }
                try {
                    val json = JSONObject(data)
                    val choice = json.optJSONArray("choices")?.optJSONObject(0)
                    if (choice == null) {
                        if (dataLineCount <= 3) {
                            diag.appendLine("NULL-DELTA$dataLineCount: ${data.take(100)}")
                        }
                        continue
                    }
                    // finish_reason 只在最后一个 chunk 上非空；"length" = 撞上单次输出上限
                    val fr = choice.optString("finish_reason", "")
                    if (fr.isNotEmpty() && fr != "null") finishReason = fr

                    val delta = choice.optJSONObject("delta")
                    if (delta != null) {
                        // reasoning_content (deepseek-reasoner: chain-of-thought)
                        if (!delta.isNull("reasoning_content")) {
                            val reasoning = delta.getString("reasoning_content")
                            if (reasoning.isNotEmpty()) {
                                reasoningCount++
                                if (firstReasoningToken) {
                                    firstReasoningToken = false
                                    diag.appendLine("REASONING-START (首token: '${reasoning.take(30)}')")
                                }
                                onReasoningToken?.invoke(reasoning)
                            }
                        }
                        // content (final answer)
                        if (!delta.isNull("content")) {
                            val content = delta.getString("content")
                            if (content.isNotEmpty()) {
                                if (firstContentToken) {
                                    firstContentToken = false
                                    diag.appendLine("CONTENT-START (首token: '${content.take(30)}') reasoningTokens=$reasoningCount")
                                }
                                tokenCount++
                                if (tokenCount <= 3) {
                                    diag.appendLine("TOKEN$tokenCount: '$content'")
                                }
                                onToken(content)
                            }
                        }
                    }
                } catch (e: Exception) {
                    diag.appendLine("PARSE-ERR$dataLineCount: ${data.take(100)} -- ${e.message}")
                }
            }
        }
        diag.appendLine("--- 本轮结束: lines=$lineCount dataLines=$dataLineCount tokens=$tokenCount finish=${finishReason.ifEmpty { "无" }} ---")
        onDiagnostic?.invoke(diag.toString())
        return StreamRound(finishReason, tokenCount)
    }

    /**
     * Query expansion via LLM (non-streaming, small).
     * Expands a user query into distinct search queries for better hybrid retrieval recall.
     * When [classicalMode] is true, bridges modern phrasing to classical/Wenyan terms and aliases.
     */
    suspend fun expandQuery(
        userQuery: String,
        classicalMode: Boolean = false,
        bookTitle: String = "",
    ): Result<List<String>> {
        val apiKey = apiKeyManager.getApiKey()
        if (apiKey.isBlank()) return Result.failure(Exception("API Key 未配置"))

        val maxQueries = if (classicalMode) 4 else 3
        val rendered = if (classicalMode) {
            resolvePrompt(
                PromptKeys.CHAT_RAG_EXPAND_CLASSICAL,
                mapOf(
                    "query" to userQuery,
                    "book_title" to bookTitle,
                ),
            )
        } else {
            resolvePrompt(
                PromptKeys.CHAT_RAG_EXPAND_QUERY,
                mapOf("query" to userQuery),
            )
        }
        val messages = JSONArray().apply {
            put(JSONObject().apply {
                put("role", "system")
                put("content", rendered.systemPrompt)
            })
            put(JSONObject().apply {
                put("role", "user")
                put("content", rendered.userPrompt)
            })
        }
        val body = JSONObject().apply {
            put("model", apiKeyManager.getModel())
            put("messages", messages)
            put("stream", false)
            put("max_tokens", 256)
        }

        val request = Request.Builder()
            .url(chatUrl())
            .header("Authorization", "Bearer $apiKey")
            .header("Content-Type", "application/json")
            .post(body.toString().toRequestBody(jsonMediaType))
            .build()

        return withContext(Dispatchers.IO) {
            try {
                val response = client.newCall(request).execute()
                val responseBody = response.body?.string() ?: ""
                if (!response.isSuccessful) {
                    return@withContext Result.failure(Exception("expandQuery 错误 ${response.code}: $responseBody"))
                }
                val json = JSONObject(responseBody)
                val content = json.getJSONArray("choices")
                    .getJSONObject(0)
                    .getJSONObject("message")
                    .getString("content")
                val queries = ClassicalQueryBridger.parseExpandedQueries(
                    rawOutput = content,
                    fallbackQuery = userQuery,
                    maxQueries = maxQueries,
                )
                Result.success(queries)
            } catch (e: Exception) {
                Result.success(listOf(userQuery))
            }
        }
    }

    /**
     * LLM-based chunk reranking (non-streaming).
     * Given a user query and candidate chunks, ask LLM to select the most relevant ones.
     * Returns an ordered list of 0-based chunk indices in relevance order.
     */
    suspend fun rerankChunks(
        userQuery: String,
        chunks: List<BookChunk>,
        topK: Int = 8,
    ): Result<List<Int>> {
        val apiKey = apiKeyManager.getApiKey()
        if (apiKey.isBlank()) return Result.failure(Exception("API Key 未配置"))

        if (chunks.isEmpty()) return Result.success(emptyList())
        if (chunks.size <= topK) return Result.success(chunks.indices.toList())

        val chunksText = StringBuilder()
        for ((i, chunk) in chunks.withIndex()) {
            val label = if (chunk.chapterTitle.isNotBlank()) " [${chunk.chapterTitle}]" else ""
            val bookLabel = if (chunk.bookTitle.isNotBlank()) "《${chunk.bookTitle}》" else ""
            chunksText.appendLine("--- 段落 ${i + 1}$bookLabel$label ---")
            chunksText.appendLine(chunk.content.take(600))
            chunksText.appendLine()
        }

        val rendered = resolvePrompt(
            PromptKeys.CHAT_RAG_RERANK_CHUNKS,
            mapOf(
                "top_k" to topK.toString(),
                "query" to userQuery,
                "chunks" to chunksText.toString(),
            ),
        )
        val messages = JSONArray().apply {
            put(JSONObject().apply {
                put("role", "system")
                put("content", rendered.systemPrompt)
            })
            put(JSONObject().apply {
                put("role", "user")
                put("content", rendered.userPrompt)
            })
        }
        val body = JSONObject().apply {
            put("model", apiKeyManager.getModel())
            put("messages", messages)
            put("stream", false)
            put("max_tokens", 256)
        }

        val request = Request.Builder()
            .url(chatUrl())
            .header("Authorization", "Bearer $apiKey")
            .header("Content-Type", "application/json")
            .post(body.toString().toRequestBody(jsonMediaType))
            .build()

        return withContext(Dispatchers.IO) {
            try {
                val response = client.newCall(request).execute()
                val responseBody = response.body?.string() ?: ""
                if (!response.isSuccessful) {
                    return@withContext Result.failure(Exception("rerank 错误 ${response.code}: $responseBody"))
                }
                val json = JSONObject(responseBody)
                val content = json.getJSONArray("choices")
                    .getJSONObject(0)
                    .getJSONObject("message")
                    .getString("content")

                val indices = parseRerankIndices(content, chunks.size, topK)

                if (indices.isEmpty()) {
                    Result.success(chunks.indices.take(topK).toList())
                } else {
                    Result.success(indices)
                }
            } catch (e: Exception) {
                Result.success(chunks.indices.take(topK).toList())
            }
        }
    }

    /**
     * Batch generate event summaries for book chunks.
     * Each chunk gets a one-line summary describing what EVENT occurs in that chunk
     * (not what the chunk discusses/recalls/reflects upon).
     *
     * This is the key insight from ChronoRAG: distinguishing "event happening" from
     * "event being recalled" prevents flashback paragraphs from outranking the actual event.
     */
    suspend fun generateEventSummaries(
        bookTitle: String,
        chunks: List<Pair<Long, String>>,
    ): Result<Map<Long, String>> {
        val apiKey = apiKeyManager.getApiKey()
        if (apiKey.isBlank()) return Result.failure(Exception("API Key not configured"))

        if (chunks.isEmpty()) return Result.success(emptyMap())

        val chunksText = StringBuilder()
        for ((i, pair) in chunks.withIndex()) {
            val (id, text) = pair
            chunksText.appendLine("--- 段落 ${i} (id=${id}) ---")
            chunksText.appendLine(text.take(400))
            chunksText.appendLine()
        }

        val rendered = resolvePrompt(
            PromptKeys.CHAT_RAG_EVENT_SUMMARY,
            mapOf(
                "book_title" to bookTitle,
                "chunks" to chunksText.toString(),
            ),
        )
        val messages = JSONArray().apply {
            put(JSONObject().apply {
                put("role", "system")
                put("content", rendered.systemPrompt)
            })
            put(JSONObject().apply {
                put("role", "user")
                put("content", rendered.userPrompt)
            })
        }
        val body = JSONObject().apply {
            put("model", apiKeyManager.getModel())
            put("messages", messages)
            put("stream", false)
            put("max_tokens", 1024)
        }

        val request = Request.Builder()
            .url(chatUrl())
            .header("Authorization", "Bearer $apiKey")
            .header("Content-Type", "application/json")
            .post(body.toString().toRequestBody(jsonMediaType))
            .build()

        return withContext(Dispatchers.IO) {
            try {
                val response = client.newCall(request).execute()
                val responseBody = response.body?.string() ?: ""
                if (!response.isSuccessful) {
                    return@withContext Result.failure(Exception("eventSummary 错误 ${response.code}: $responseBody"))
                }
                val json = JSONObject(responseBody)
                val content = json.getJSONArray("choices")
                    .getJSONObject(0)
                    .getJSONObject("message")
                    .getString("content")

                val result = mutableMapOf<Long, String>()
                for (line in content.trim().lines()) {
                    val trimmed = line.trim()
                    // Parse "[N]: summary" or "N: summary" format
                    val match = Regex("""^\s*\[?(\d+)\]?\s*[:：]\s*(.+)$""").find(trimmed)
                    if (match != null) {
                        val idx = match.groupValues[1].toIntOrNull() ?: continue
                        val summary = match.groupValues[2].trim().take(100)
                        if (idx in chunks.indices) {
                            result[chunks[idx].first] = summary
                        }
                    }
                }
                // Fill missing with simple fallback
                for ((id, text) in chunks) {
                    if (id !in result) {
                        result[id] = text.take(60).replace('\n', ' ').trim()
                    }
                }
                Result.success(result)
            } catch (e: Exception) {
                // Non-fatal: return empty text-based summaries
                val fallback = chunks.associate { (id, text) ->
                    id to text.take(60).replace('\n', ' ').trim()
                }
                Result.success(fallback)
            }
        }
    }

    /**
     * Fetch available models from the API's /models endpoint.
     * Returns a deduplicated list of model IDs, sorted alphabetically.
     */
    suspend fun fetchModels(): Result<List<String>> {
        val apiKey = apiKeyManager.getApiKey()
        if (apiKey.isBlank()) return Result.failure(Exception("API Key 未配置"))

        val baseUrl = apiKeyManager.getBaseUrl().trimEnd('/')
        val modelsUrl = "$baseUrl/models"

        val request = Request.Builder()
            .url(modelsUrl)
            .header("Authorization", "Bearer $apiKey")
            .get()
            .build()

        return withContext(Dispatchers.IO) {
            try {
                val response = client.newCall(request).execute()
                val responseBody = response.body?.string() ?: ""
                if (!response.isSuccessful) {
                    return@withContext Result.failure(
                        Exception("获取模型列表失败 ${response.code}: ${responseBody.take(200)}")
                    )
                }
                val json = JSONObject(responseBody)
                val data = json.optJSONArray("data")
                val models = mutableListOf<String>()
                if (data != null) {
                    for (i in 0 until data.length()) {
                        val item = data.getJSONObject(i)
                        val id = item.optString("id", "")
                        if (id.isNotBlank() && id !in models) {
                            models.add(id)
                        }
                    }
                }
                Result.success(models.sorted())
            } catch (e: Exception) {
                Result.failure(e)
            }
        }
    }
}
