package com.swiffle.app.ai.client

import com.swiffle.app.ai.AiChatMessage
import com.swiffle.app.ai.SwiffleAiException
import com.swiffle.app.ai.SwiffleAiStreamEvent
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.channels.trySendBlocking
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.Call
import okhttp3.Callback
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import java.io.BufferedReader
import java.io.IOException
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

internal const val NVIDIA_NIM_MODEL = "nvidia/nemotron-3.5-super-vl-120b-a12b"
internal const val NVIDIA_NIM_URL = "https://integrate.api.nvidia.com/v1/chat/completions"
internal val NVIDIA_CONTENT_BLOCKED = SwiffleAiException.Unknown("NVIDIA NIM declined the request.")

/** Opt-in BYOK only. Never written to preferences, backups, logs, or build configuration. */
internal object NvidiaTrialSession {
    private val pattern = Regex("nvapi-[A-Za-z0-9_-]{20,249}")
    @Volatile private var key = ""

    fun isEnabled(): Boolean = key.isNotEmpty()
    fun activeKey(): String = key
    fun enable(entered: String, trialConfirmed: Boolean): Boolean {
        val trimmed = entered.trim()
        if (!trialConfirmed || !pattern.matches(trimmed)) return false
        key = trimmed
        return true
    }
    fun clear() { key = "" }
}

internal fun buildNvidiaNimRequest(messages: List<AiChatMessage>, deep: Boolean) = buildJsonObject {
    put("model", NVIDIA_NIM_MODEL)
    put("stream", true)
    put("temperature", 1)
    put("top_p", .95)
    put("max_tokens", if (deep) 3_000 else 1_100)
    put("chat_template_kwargs", buildJsonObject { put("enable_thinking", deep) })
    put("messages", buildJsonArray {
        for (message in messages) add(buildJsonObject {
            put("role", message.role)
            put("content", message.content)
        })
    })
}

internal class NvidiaNimClient(
    private val http: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .callTimeout(70, TimeUnit.SECONDS)
        .retryOnConnectionFailure(false)
        .followRedirects(false)
        .followSslRedirects(false)
        .build()
) {
    fun stream(apiKey: String, messages: List<AiChatMessage>, deep: Boolean) = callbackFlow<SwiffleAiStreamEvent> {
        val start = System.nanoTime()
        val request = Request.Builder().url(NVIDIA_NIM_URL).header("Authorization", "Bearer $apiKey")
            .header("Accept", "text/event-stream")
            .post(buildNvidiaNimRequest(messages, deep).toString().toRequestBody("application/json".toMediaType()))
            .build()
        val call = http.newCall(request)
        val progress = AtomicInteger(0) // 0 waiting, 1 emitting answer, 2 cancelled by first-answer deadline
        val timeout = launch {
            delay(16_000L)
            if (progress.compareAndSet(0, 2)) {
                call.cancel()
                send(SwiffleAiStreamEvent.Error(SwiffleAiException.ModelUnavailable("NVIDIA NIM")))
                close()
            }
        }
        fun failed(error: SwiffleAiException) {
            if (!call.isCanceled() && progress.get() != 2) trySendBlocking(SwiffleAiStreamEvent.Error(error))
        }
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                failed(SwiffleAiException.StreamInterrupted("NVIDIA NIM could not maintain the connection."))
                if (progress.get() != 2) close()
            }

            override fun onResponse(call: Call, response: Response) {
                try {
                    response.use { r ->
                        val kind = r.header("Content-Type").orEmpty().substringBefore(';').trim()
                        val body = r.body
                        if (!r.isSuccessful || !kind.equals("text/event-stream", ignoreCase = true) || body == null) {
                            failed(when (r.code) {
                                401, 403 -> SwiffleAiException.InvalidApiKey("NVIDIA NIM")
                                402, 429 -> SwiffleAiException.RateLimitExhausted("NVIDIA NIM",
                                    r.header("Retry-After")?.toLongOrNull()?.coerceIn(1, 3600) ?: 60)
                                else -> SwiffleAiException.ModelUnavailable("NVIDIA NIM")
                            })
                            return
                        }
                        val decoder = NvidiaAnswerDecoder()
                        val full = StringBuilder()
                        var terminal = false
                        readNvidiaSse(body.charStream().buffered()) { frame ->
                            val packet = decoder.accept(frame)
                            if (packet.blocked) {
                                terminal = true
                                failed(NVIDIA_CONTENT_BLOCKED)
                                return@readNvidiaSse false
                            }
                            if (packet.text.isNotEmpty() && (full.isNotEmpty() || packet.text.isNotBlank())) {
                                if (progress.get() != 1 && !progress.compareAndSet(0, 1)) return@readNvidiaSse false
                                if (full.length + packet.text.length > 120_000) throw IOException("Reply exceeded size limit")
                                full.append(packet.text)
                                if (trySendBlocking(SwiffleAiStreamEvent.Token(packet.text)).isFailure) return@readNvidiaSse false
                            }
                            if (packet.finish != null) {
                                terminal = true
                                if (full.isBlank() || packet.finish != "stop") {
                                    failed(SwiffleAiException.StreamInterrupted("NVIDIA NIM did not finish a complete reply."))
                                } else {
                                    trySendBlocking(SwiffleAiStreamEvent.Completed(full.toString(), "NVIDIA NIM",
                                        (System.nanoTime() - start) / 1_000_000, modelId = NVIDIA_NIM_MODEL))
                                }
                                return@readNvidiaSse false
                            }
                            !call.isCanceled()
                        }
                        if (!terminal) failed(SwiffleAiException.StreamInterrupted("The response ended before completion."))
                    }
                } catch (_: Exception) {
                    failed(SwiffleAiException.StreamInterrupted("The NVIDIA NIM stream was interrupted."))
                } finally {
                    if (progress.get() != 2) close()
                }
            }
        })
        awaitClose { timeout.cancel(); call.cancel() }
    }
}

internal data class NvidiaPacket(val text: String = "", val finish: String? = null, val blocked: Boolean = false)

/** Reduce the provider wire format to answer deltas only; provider diagnostics and thoughts never reach UI. */
internal class NvidiaAnswerDecoder {
    private val open = listOf("<think>", "<analysis>", "<reasoning>", "[think]")
    private val close = listOf("</think>", "</analysis>", "</reasoning>", "[/think]")
    private var inside = false
    private var pending = ""

    private fun withoutThought(text: String, final: Boolean): String {
        pending += text
        val answer = StringBuilder()
        while (pending.isNotEmpty()) {
            val lower = pending.lowercase()
            val tags = if (inside) close else open + close
            val match = tags.mapNotNull { tag -> lower.indexOf(tag).takeIf { it >= 0 }?.let { it to tag } }
                .minByOrNull { it.first }
            if (match != null) {
                if (!inside) answer.append(pending.substring(0, match.first))
                pending = pending.substring(match.first + match.second.length)
                inside = match.second in open
                continue
            }
            val hold = tags.maxOf { tag ->
                (1 until tag.length).lastOrNull { lower.endsWith(tag.take(it)) } ?: 0
            }
            if (!inside) answer.append(pending.dropLast(hold))
            pending = if (final) "" else pending.takeLast(hold)
            break
        }
        return answer.toString()
    }

    fun accept(frame: String): NvidiaPacket {
        if (frame == "[DONE]") return NvidiaPacket(withoutThought("", true), finish = "stop")
        val chunk = Json.parseToJsonElement(frame) as? JsonObject ?: throw IOException("Invalid frame")
        if (chunk["error"] != null) {
            val code = ((chunk["error"] as? JsonObject)?.get("code") as? JsonPrimitive)?.content
            if (code in setOf("403", "content_filter", "safety")) return NvidiaPacket(blocked = true)
            throw IOException("Upstream error")
        }
        val choice = (chunk["choices"] as? JsonArray)?.firstOrNull() as? JsonObject ?: return NvidiaPacket()
        val finish = (choice["finish_reason"] as? JsonPrimitive)?.content?.takeUnless { it == "null" }
        if (finish != null && finish != "stop" && finish != "length") return NvidiaPacket(blocked = true)
        val delta = choice["delta"] as? JsonObject
        val raw = (delta?.get("content") as? JsonPrimitive)?.takeIf { it.isString }?.content.orEmpty()
        return NvidiaPacket(withoutThought(raw, finish != null), finish)
    }
}

/** Dispatch only on an SSE record boundary and cap accumulated record size. */
internal fun readNvidiaSse(reader: BufferedReader, receive: (String) -> Boolean) {
    var data = StringBuilder()
    reader.useLines { lines ->
        for (line in lines) when {
            line.isEmpty() && data.isNotEmpty() -> {
                if (!receive(data.toString())) return
                data = StringBuilder()
            }
            line.startsWith("data:") -> {
                if (data.length + line.length > 160_000) throw IOException("NVIDIA SSE record is too large")
                if (data.isNotEmpty()) data.append('\n')
                data.append(line.substring(5).removePrefix(" "))
            }
        }
    }
}
