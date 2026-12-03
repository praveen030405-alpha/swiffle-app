package com.swiffle.app.ai.client

import com.swiffle.app.ai.AiChatMessage
import com.swiffle.app.ai.StreamChunkResponse
import com.swiffle.app.ai.SwiffleAiException
import com.swiffle.app.ai.SwiffleAiStreamEvent
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID
import java.util.concurrent.TimeUnit

internal object PilotChatClient {
    private val json = Json { ignoreUnknownKeys = true }
    private val client = OkHttpClient.Builder()
        .followRedirects(false)
        .followSslRedirects(false)
        .retryOnConnectionFailure(false)
        .readTimeout(90, TimeUnit.SECONDS)
        .build()

    fun stream(base: String, invite: String, messages: List<AiChatMessage>): Flow<SwiffleAiStreamEvent> = callbackFlow {
        val payload = JSONObject().put("requestId", UUID.randomUUID().toString()).put("messages", JSONArray().apply {
            messages.forEach { put(JSONObject().put("role", it.role).put("content", it.content)) }
        })
        val call = client.newCall(Request.Builder().url("$base/v1/chat")
            .header("Authorization", "Bearer $invite")
            .header("Accept", "text/event-stream")
            .post(payload.toString().toRequestBody("application/json".toMediaType())).build())
        val runner = launch(Dispatchers.IO) {
            val started = System.nanoTime()
            try {
                call.execute().use { response ->
                    if (!response.isSuccessful) {
                        val message = when (response.code) {
                            401, 403 -> "The Swiffle pilot invite was rejected. Check AI Providers settings."
                            400, 413 -> "This message and its attached context exceed the pilot limit. Try a shorter chat."
                            429 -> "The Swiffle pilot or model has reached its usage limit. Try again later."
                            else -> "The Swiffle pilot server could not answer. Try again later."
                        }
                        throw SwiffleAiException.Unknown(message)
                    }
                    val source = response.body?.source() ?: error("Empty pilot response")
                    val answer = StringBuilder()
                    var completed = false
                    while (!source.exhausted()) {
                        val line = source.readUtf8Line() ?: break
                        if (!line.startsWith("data:")) continue
                        val data = line.removePrefix("data:").trim()
                        if (data == "[DONE]") { completed = true; break }
                        val choice = json.decodeFromString<StreamChunkResponse>(data).choices.firstOrNull()
                        choice?.delta?.content?.takeIf(String::isNotEmpty)?.let {
                            answer.append(it)
                            send(SwiffleAiStreamEvent.Token(it))
                        }
                    }
                    if (!completed || answer.isBlank()) throw SwiffleAiException.Unknown("The Swiffle pilot answer was interrupted.")
                    send(SwiffleAiStreamEvent.Completed(answer.toString(), "Swiffle Pilot", (System.nanoTime() - started) / 1_000_000))
                }
                close()
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                val friendly = error as? SwiffleAiException ?: SwiffleAiException.Unknown("Could not connect to the Swiffle pilot server.")
                send(SwiffleAiStreamEvent.Error(friendly))
                close()
            }
        }
        awaitClose { call.cancel(); runner.cancel() }
    }
}
