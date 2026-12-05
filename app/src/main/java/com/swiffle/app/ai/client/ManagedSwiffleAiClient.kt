package com.swiffle.app.ai.client

import android.content.Context
import com.swiffle.app.ai.SwiffleAiException
import com.swiffle.app.ai.SwiffleAiStreamEvent
import com.swiffle.app.ai.SwiffleAiTask
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.channels.trySendBlocking
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import okhttp3.Call
import okhttp3.Callback
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.IOException
import java.util.concurrent.TimeUnit

internal const val MANAGED_REASONING_STATUS = "reasoning_started"

internal object ManagedAiSession {
    private data class Access(val endpoint: String, val token: String)
    @Volatile private var access: Access? = null

    private fun prefs(context: Context) = context.getSharedPreferences("swiffle_managed_ai", Context.MODE_PRIVATE)
    fun endpoint(context: Context): String = prefs(context).getString("endpoint", "").orEmpty()
    fun token(context: Context): String = access?.takeIf { it.endpoint == endpoint(context) }?.token.orEmpty()
    fun parseEndpoint(raw: String): HttpUrl? = raw.trim().toHttpUrlOrNull()?.takeIf {
        it.isHttps && it.username.isEmpty() && it.password.isEmpty() && it.query == null && it.fragment == null &&
            it.encodedPath == "/v1/ai/chat"
    }
    fun save(context: Context, value: String, token: String): Boolean {
        if (value.isBlank() && token.isBlank()) {
            access = null
            prefs(context).edit().remove("endpoint").apply()
            return true
        }
        val url = parseEndpoint(value)?.toString() ?: return false
        if (!token.matches(Regex("[A-Za-z0-9._~-]{24,256}")) ||
            listOf("sk-or-", "gsk_", "nvapi-", "AIza").any { token.startsWith(it) }) return false
        access = Access(url, token)
        prefs(context).edit().putString("endpoint", url).apply()
        return true
    }
}

internal class ManagedSwiffleAiClient(
    private val http: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(40, TimeUnit.SECONDS)
        .callTimeout(87, TimeUnit.SECONDS)
        .followRedirects(false)
        .followSslRedirects(false)
        .build()
) {
    fun stream(
        endpoint: HttpUrl, token: String, question: String, document: String?,
        history: String?, task: SwiffleAiTask, reasoning: Boolean,
    ): Flow<SwiffleAiStreamEvent> = callbackFlow {
        val messages = JSONArray()
        if (!history.isNullOrBlank()) messages.put(JSONObject()
            .put("role", "user").put("content", "Prior conversation, for continuity only:\n" + history.takeLast(7000)))
        messages.put(JSONObject().put("role", "user").put("content", question.take(12000)))
        val payload = JSONObject().put("messages", messages).put("reasoning", reasoning).put("task", when (task) {
            SwiffleAiTask.AskQuestion -> "ask"
            SwiffleAiTask.Summarize -> "summarize"
            SwiffleAiTask.ExtractTables -> "extract"
            SwiffleAiTask.Explain -> "explain"
            SwiffleAiTask.Translate -> "translate"
        })
        if (!document.isNullOrBlank()) {
            val bounded = if (document.length <= 40000) document
                else document.take(39900) + "\n[Only part of the supplied document context fits this request.]"
            payload.put("document", JSONObject().put("context", bounded))
        }
        val request = Request.Builder().url(endpoint).header("Authorization", "Bearer $token")
            .header("Accept", "text/event-stream")
            .post(payload.toString().toRequestBody("application/json".toMediaType())).build()
        val call = http.newCall(request)
        val start = System.nanoTime()
        fun failed(error: SwiffleAiException) {
            trySendBlocking(SwiffleAiStreamEvent.Error(error))
        }
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                if (!call.isCanceled()) failed(SwiffleAiException.StreamInterrupted("The AI connection was interrupted."))
                close()
            }
            override fun onResponse(call: Call, response: Response) {
                try {
                    response.use { r ->
                        val body = r.body
                        if (!r.isSuccessful || body == null || !r.header("Content-Type").orEmpty().startsWith("text/event-stream")) {
                            failed(if (r.code == 401 || r.code == 403) SwiffleAiException.InvalidApiKey("Swiffle AI service")
                                else if (r.code == 429) SwiffleAiException.RateLimitExhausted("Swiffle AI", r.header("Retry-After")?.toLongOrNull() ?: 30)
                                else SwiffleAiException.StreamInterrupted("The AI service didn’t return a valid stream."))
                            return
                        }
                        val answer = StringBuilder()
                        var terminal = false
                        var reasoningSignal = false
                        readManagedAiSse(body.charStream().buffered()) { type, data ->
                            when (type) {
                                "status" -> if (data.optString("phase") == "reasoning" && !reasoningSignal) {
                                    reasoningSignal = true
                                    trySendBlocking(SwiffleAiStreamEvent.StatusUpdate(MANAGED_REASONING_STATUS))
                                }
                                "delta" -> {
                                    val text = data.optString("text")
                                    if (answer.length + text.length > 120_000) throw IOException("AI response too large")
                                    if (text.isNotEmpty()) {
                                        answer.append(text)
                                        if (trySendBlocking(SwiffleAiStreamEvent.Token(text)).isFailure) return@readManagedAiSse false
                                    }
                                }
                                "done" -> {
                                    terminal = true
                                    if (answer.isBlank()) failed(SwiffleAiException.StreamInterrupted("The AI service returned no answer."))
                                    else if (data.optString("finishReason") == "length") failed(SwiffleAiException.StreamInterrupted("The answer reached its output limit."))
                                    else trySendBlocking(SwiffleAiStreamEvent.Completed(answer.toString(), "Swiffle AI",
                                        (System.nanoTime() - start) / 1_000_000))
                                    return@readManagedAiSse false
                                }
                                "error" -> {
                                    terminal = true
                                    failed(when (data.optString("code")) {
                                        "rate_limited", "limit" -> SwiffleAiException.RateLimitExhausted("Swiffle AI", 30)
                                        else -> SwiffleAiException.StreamInterrupted("The AI service couldn’t finish the response.")
                                    })
                                    return@readManagedAiSse false
                                }
                            }
                            !call.isCanceled()
                        }
                        if (!terminal && !call.isCanceled()) failed(SwiffleAiException.StreamInterrupted("The AI stream ended before completion."))
                    }
                } catch (_: Exception) {
                    if (!call.isCanceled()) failed(SwiffleAiException.StreamInterrupted("The AI stream was interrupted."))
                } finally {
                    close()
                }
            }
        })
        awaitClose { call.cancel() }
    }
}

/** SSE fields are dispatched atomically at the record boundary, including multiline JSON. */
internal fun readManagedAiSse(reader: BufferedReader, onEvent: (String, JSONObject) -> Boolean) {
    var event = ""
    val data = StringBuilder()
    reader.useLines { lines ->
        for (line in lines) {
            when {
                line.isEmpty() -> {
                    if (event.isNotEmpty() && data.isNotEmpty() && !onEvent(event, JSONObject(data.toString()))) break
                    event = ""
                    data.clear()
                }
                line.startsWith("event:") -> event = line.substringAfter(':').trim()
                line.startsWith("data:") -> {
                    if (data.length + line.length > 160_000) throw IOException("SSE record too large")
                    if (data.isNotEmpty()) data.append('\n')
                    data.append(line.substringAfter(':').removePrefix(" "))
                }
            }
        }
    }
}
