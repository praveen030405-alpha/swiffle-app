package com.swiffle.app.ai.client

import com.swiffle.app.ai.AiChatMessage
import com.swiffle.app.ai.SseThinkTagSplitter
import com.swiffle.app.ai.SwiffleAiConfig
import com.swiffle.app.ai.SwiffleAiException
import com.swiffle.app.ai.SwiffleAiStreamEvent
import com.swiffle.app.ai.SwiffleAiTask
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.InternalCoroutinesApi
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.job
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Call
import okhttp3.Response
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.util.concurrent.TimeUnit
import java.security.MessageDigest

/** Streams text through the configured Google AI Studio or Vertex Express endpoint. */
class GeminiApiClient(
    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(7, TimeUnit.SECONDS)
        .readTimeout(22, TimeUnit.SECONDS)
        .callTimeout(78, TimeUnit.SECONDS)
        .writeTimeout(15, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .build()
) {

    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()

    private data class ModelCatalog(val modelIds: Set<String>, val readAtMs: Long)
    private companion object {
        private val catalogs = LinkedHashMap<String, ModelCatalog>(4, 0.75f, true)
        private const val CATALOG_TTL_MS = 30 * 60 * 1_000L
    }

    /** Authenticated Google Developer API discovery only. No user text is sent here. */
    internal suspend fun discoverTextModels(apiKey: String): Set<String>? = withContext(Dispatchers.IO) {
        val key = apiKey.trim()
        if (key.startsWith("AQ.")) return@withContext null // Existing Vertex Express route.
        val hash = MessageDigest.getInstance("SHA-256").digest(key.toByteArray())
            .joinToString("") { "%02x".format(it) }
        synchronized(catalogs) {
            catalogs[hash]?.takeIf { System.currentTimeMillis() - it.readAtMs in 0..CATALOG_TTL_MS }?.modelIds
        }?.let { return@withContext it }
        val discoveryClient = client.newBuilder().callTimeout(4, TimeUnit.SECONDS).build()
        val found = linkedSetOf<String>()
        var pageToken: String? = null
        repeat(4) {
            val url = SwiffleAiConfig.GEMINI_STUDIO_BASE_URL.toHttpUrl().newBuilder()
                .addQueryParameter("pageSize", "1000")
                .apply { pageToken?.let { addQueryParameter("pageToken", it) } }.build()
            val request = Request.Builder().url(url)
                .header("x-goog-api-key", key).header("Accept", "application/json").build()
            val page = discoveryClient.newCall(request).withCoroutineCancellation { response ->
                if (!response.isSuccessful) {
                    val error = response.body?.string().orEmpty()
                    if (isKeyError(response.code, error)) throw SwiffleAiException.InvalidApiKey("Google Gemini")
                    return@withContext null
                }
                JSONObject(response.body?.string().orEmpty())
            }
            val models = page.optJSONArray("models") ?: JSONArray()
            for (i in 0 until models.length()) {
                val model = models.optJSONObject(i) ?: continue
                val methods = model.optJSONArray("supportedGenerationMethods") ?: continue
                val name = model.optString("name")
                if (!name.startsWith("models/") || model.optInt("outputTokenLimit", 1) <= 0) continue
                if ((0 until methods.length()).any {
                    methods.optString(it) == "generateContent" || methods.optString(it) == "streamGenerateContent"
                }) found += name.removePrefix("models/")
            }
            pageToken = page.optString("nextPageToken").takeIf { it.isNotBlank() }
            if (pageToken == null) {
                val result = found.toSet()
                synchronized(catalogs) {
                    catalogs[hash] = ModelCatalog(result, System.currentTimeMillis())
                    while (catalogs.size > 4) catalogs.remove(catalogs.keys.first())
                }
                return@withContext result
            }
        }
        // Don't treat a truncated listing as an exhaustive denial.
        null
    }

    fun streamChat(
        apiKey: String,
        model: String = SwiffleAiConfig.GEMINI_MODEL_FLASH,
        messages: List<AiChatMessage>,
        temperature: Float = 0.25f
    ): Flow<SwiffleAiStreamEvent> = flow {
        val trimmedKey = apiKey.trim()
        if (trimmedKey.isBlank()) {
            throw SwiffleAiException.InvalidApiKey("Google Gemini")
        }

        val startTimeMs = System.currentTimeMillis()
        val payloadJson = buildGeminiRequestJson(messages, temperature)

        // Use only the endpoint that issued the key. A model-level 404 is not a
        // reason to send credentials or PDF text to a different service endpoint.
        val base = if (trimmedKey.startsWith("AQ.")) SwiffleAiConfig.GEMINI_VERTEX_EXPRESS_BASE_URL
            else SwiffleAiConfig.GEMINI_STUDIO_BASE_URL
        val request = Request.Builder()
            .url("$base/$model:streamGenerateContent?alt=sse")
            .addHeader("x-goog-api-key", trimmedKey)
            .addHeader("Content-Type", "application/json")
            .addHeader("Accept", "text/event-stream")
            .post(payloadJson.toRequestBody(jsonMediaType))
            .build()

        client.newCall(request).withCoroutineCancellation { response ->
            if (!response.isSuccessful) {
                val code = response.code
                val retry = response.header("retry-after")?.toLongOrNull()
                val error = response.body?.string().orEmpty()
                when {
                    isKeyError(code, error) -> throw SwiffleAiException.InvalidApiKey("Google Gemini")
                    code == 429 -> throw SwiffleAiException.RateLimitExhausted(
                        "Google Gemini", retry ?: extractRetryDelaySeconds(error) ?: 60L
                    )
                    code == 400 || code == 404 || code == 503 || code in 500..599 ->
                        throw SwiffleAiException.ModelUnavailable("Google Gemini")
                    else -> throw SwiffleAiException.Unknown("Temporary issue reaching the configured AI provider.")
                }
            }

            val body = response.body ?: throw SwiffleAiException.StreamInterrupted("Empty response body from Gemini")
            val reader = BufferedReader(InputStreamReader(body.byteStream(), Charsets.UTF_8))
            emit(SwiffleAiStreamEvent.StatusUpdate("Connected. Generating response."))

            val fullAccumulatedText = StringBuilder()
            var streamedTokenEvents = 0
            var reportedPromptTokens = 0
            var reportedOutputTokens = 0
            var reportedThoughtTokens = 0
            var reportedTotalTokens = 0

            val splitter = SseThinkTagSplitter()
            val pendingThinking = mutableListOf<String>()
            val pendingTokens = mutableListOf<String>()
            val sseDataBuffer = StringBuilder()
            var finishReason: String? = null
            var blocked = false

            fun processSseEventData(rawJson: String) {
                if (rawJson.isBlank() || rawJson == "[DONE]") return
                val obj = try {
                    JSONObject(rawJson)
                } catch (_: Exception) {
                    return
                }

                // Extract real token usageMetadata from Gemini SSE stream
                obj.optJSONObject("usageMetadata")?.let { usage ->
                    val p = usage.optInt("promptTokenCount", 0)
                    val c = usage.optInt("candidatesTokenCount", 0)
                    val th = usage.optInt("thoughtsTokenCount", 0)
                    val tot = usage.optInt("totalTokenCount", 0)
                    if (p > 0) reportedPromptTokens = p
                    if (c > 0) reportedOutputTokens = c
                    if (th > 0) reportedThoughtTokens = th
                    if (tot > 0) reportedTotalTokens = tot
                }

                val promptBlock = obj.optJSONObject("promptFeedback")?.optString("blockReason").orEmpty()
                if (promptBlock.isNotEmpty() && promptBlock != "BLOCK_REASON_UNSPECIFIED") blocked = true
                val candidates = obj.optJSONArray("candidates") ?: return
                val firstCandidate = candidates.optJSONObject(0) ?: return
                firstCandidate.optString("finishReason").takeIf { it.isNotBlank() }?.let { finishReason = it }
                val contentObj = firstCandidate.optJSONObject("content") ?: return
                val parts = contentObj.optJSONArray("parts") ?: return

                for (i in 0 until parts.length()) {
                    val part = parts.optJSONObject(i) ?: continue
                    val partText = part.optString("text", "")
                    if (partText.isEmpty()) continue

                    if (part.optBoolean("thought", false)) {
                        pendingThinking.add(partText)
                    } else {
                        splitter.processChunk(
                            chunk = partText,
                            onThinking = { pendingThinking.add(it) },
                            onToken = { pendingTokens.add(it) }
                        )
                    }
                }
            }

            var line: String? = reader.readLine()
            while (line != null) {
                val trimmed = line.trimEnd()
                when {
                    trimmed.startsWith("data:") -> {
                        val slice = trimmed.substring(5).trimStart()
                        if (sseDataBuffer.isNotEmpty()) sseDataBuffer.append('\n')
                        sseDataBuffer.append(slice)
                    }
                    trimmed.isEmpty() -> {
                        if (sseDataBuffer.isNotEmpty()) {
                            pendingThinking.clear()
                            pendingTokens.clear()
                            processSseEventData(sseDataBuffer.toString())
                            sseDataBuffer.clear()

                            for (thought in pendingThinking) {
                                emit(SwiffleAiStreamEvent.Thinking(thought))
                            }
                            for (tok in pendingTokens) {
                                fullAccumulatedText.append(tok)
                                streamedTokenEvents++
                                emit(SwiffleAiStreamEvent.Token(tok))
                            }
                        }
                    }
                }
                line = reader.readLine()
            }

            if (sseDataBuffer.isNotEmpty()) {
                pendingThinking.clear()
                pendingTokens.clear()
                processSseEventData(sseDataBuffer.toString())
                sseDataBuffer.clear()
                for (thought in pendingThinking) {
                    emit(SwiffleAiStreamEvent.Thinking(thought))
                }
                for (tok in pendingTokens) {
                    fullAccumulatedText.append(tok)
                    streamedTokenEvents++
                    emit(SwiffleAiStreamEvent.Token(tok))
                }
            }

            pendingThinking.clear()
            pendingTokens.clear()
            splitter.flush(
                onThinking = { pendingThinking.add(it) },
                onToken = { pendingTokens.add(it) }
            )
            for (thought in pendingThinking) {
                emit(SwiffleAiStreamEvent.Thinking(thought))
            }
            for (tok in pendingTokens) {
                fullAccumulatedText.append(tok)
                streamedTokenEvents++
                emit(SwiffleAiStreamEvent.Token(tok))
            }

            val finalText = fullAccumulatedText.toString()
            if (blocked || finishReason in setOf("SAFETY", "BLOCKLIST", "PROHIBITED_CONTENT", "SPII", "RECITATION")) {
                throw SwiffleAiException.StreamInterrupted("The provider couldn't answer this selection.")
            }
            if (finalText.isBlank()) throw SwiffleAiException.ModelUnavailable("Google Gemini")
            if (finishReason != "STOP") {
                throw SwiffleAiException.StreamInterrupted("The response ended before it was complete.")
            }
            val fallbackOutTokens = if (reportedOutputTokens > 0) {
                reportedOutputTokens
            } else {
                (finalText.length / 4).coerceAtLeast(streamedTokenEvents)
            }
            val finalTotalTokens = if (reportedTotalTokens > 0) {
                reportedTotalTokens
            } else {
                reportedPromptTokens + fallbackOutTokens + reportedThoughtTokens
            }

            val elapsedMs = System.currentTimeMillis() - startTimeMs
            emit(
                SwiffleAiStreamEvent.Completed(
                    fullText = finalText,
                    engineUsed = "Google Gemini",
                    latencyMs = elapsedMs,
                    totalTokens = finalTotalTokens,
                    promptTokens = reportedPromptTokens,
                    outputTokens = fallbackOutTokens,
                    thoughtTokens = reportedThoughtTokens,
                    modelId = model
                )
            )
        }
    }.flowOn(Dispatchers.IO)

    @OptIn(InternalCoroutinesApi::class)
    private suspend inline fun <T> Call.withCoroutineCancellation(block: (Response) -> T): T {
        // Cancels an active socket on dismissal, including while execute/readLine
        // is blocking on Dispatchers.IO. Always release the HTTP response.
        val handle = currentCoroutineContext().job.invokeOnCompletion(
            onCancelling = true, invokeImmediately = true
        ) { cause -> if (cause != null) cancel() }
        return try {
            execute().use(block)
        } finally {
            handle.dispose()
        }
    }

    private fun buildGeminiRequestJson(
        messages: List<AiChatMessage>,
        temperature: Float
    ): String {
        val systemText = messages
            .filter { it.role == "system" && it.content.isNotBlank() }
            .joinToString("\n\n") { it.content }

        val contentsArray = JSONArray()
        messages.filter { it.role != "system" && it.content.isNotBlank() }.forEach { msg ->
            val geminiRole = if (msg.role == "assistant" || msg.role == "model") "model" else "user"
            val parts = JSONArray().put(JSONObject().put("text", msg.content))
            contentsArray.put(
                JSONObject()
                    .put("role", geminiRole)
                    .put("parts", parts)
            )
        }

        if (contentsArray.length() == 0) {
            contentsArray.put(
                JSONObject()
                    .put("role", "user")
                    .put("parts", JSONArray().put(JSONObject().put("text", "Hello")))
            )
        }

        val root = JSONObject()
        if (systemText.isNotBlank()) {
            root.put(
                "systemInstruction",
                JSONObject().put("parts", JSONArray().put(JSONObject().put("text", systemText)))
            )
        }
        root.put("contents", contentsArray)
        root.put(
            "generationConfig",
            JSONObject().put("temperature", temperature.toDouble())
        )
        return root.toString()
    }

    private fun extractRetryDelaySeconds(errorBody: String): Long? {
        val match = Regex("retryDelay\"?\\s*[:=]\\s*\"?(\\d+)").find(errorBody)
            ?: Regex("retry in ([0-9]+)", RegexOption.IGNORE_CASE).find(errorBody)
        return match?.groupValues?.getOrNull(1)?.toLongOrNull()
    }

    private fun isKeyError(code: Int, error: String): Boolean =
        code == 401 || code == 403 || (code == 400 && "API_KEY_INVALID" in error)
}
