package com.swiffle.app.ai.client

import com.swiffle.app.ai.AiChatMessage
import com.swiffle.app.ai.SwiffleAiStreamEvent
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.After
import org.junit.Assert.*
import org.junit.Test

class NvidiaNimClientTest {
    private val fixtureKey = "nvapi-" + "x".repeat(24)
    private val messages = listOf(AiChatMessage("user", "fixture"))

    @After
    fun clearFixtureSession() { NvidiaTrialSession.clear() }

    @Test
    fun sessionRequiresConfirmedTrialAndAnNvidiaKey() {
        assertFalse(NvidiaTrialSession.enable(fixtureKey, false))
        assertFalse(NvidiaTrialSession.enable("sk-or-" + "x".repeat(24), true))
        assertFalse(NvidiaTrialSession.isEnabled())
        assertTrue(NvidiaTrialSession.enable(fixtureKey, true))
        assertTrue(NvidiaTrialSession.isEnabled())
        NvidiaTrialSession.clear()
        assertEquals("", NvidiaTrialSession.activeKey())
    }

    @Test
    fun oneExactNvidiaModelAndOptInForThinking() {
        val request = buildNvidiaNimRequest(messages, true)
        assertEquals("nvidia/nemotron-3.5-super-vl-120b-a12b", request.getValue("model").jsonPrimitive.content)
        assertEquals("true", request.getValue("chat_template_kwargs").jsonObject.getValue("enable_thinking").jsonPrimitive.content)
        assertEquals("false", buildNvidiaNimRequest(messages, false)
            .getValue("chat_template_kwargs").jsonObject.getValue("enable_thinking").jsonPrimitive.content)
    }

    @Test
    fun reasoningAndPartialTagsArePrivateAndNaturalCompletionIsExplicit() {
        val decoder = NvidiaAnswerDecoder()
        assertEquals("", decoder.accept("""{"choices":[{"delta":{"reasoning_content":"hidden"}}]}""").text)
        assertEquals("", decoder.accept("""{"choices":[{"delta":{"content":"<TH"}}]}""").text)
        assertEquals("", decoder.accept("""{"choices":[{"delta":{"content":"INK>never show this</th"}}]}""").text)
        assertEquals("Answer", decoder.accept("""{"choices":[{"delta":{"content":"ink>Answer"}}]}""").text)
        assertEquals("stop", decoder.accept("[DONE]").finish)
        assertTrue(decoder.accept("""{"choices":[{"finish_reason":"content_filter"}]}""").blocked)
    }

    @Test
    fun fullMockStreamUsesNvidiaHostAndNeverReturnsRawThoughts() = runBlocking {
        val sse = "data: {\"choices\":[{\"delta\":{\"reasoning_content\":\"not visible\"}}]}\n\n" +
            "data: {\"choices\":[{\"delta\":{\"content\":\"42\"}}]}\n\n" +
            "data: [DONE]\n\n"
        val events = NvidiaNimClient(fixtureHttp(sse)).stream(fixtureKey, messages, deep = true).toList()
        assertEquals(listOf("42"), events.filterIsInstance<SwiffleAiStreamEvent.Token>().map { it.text })
        assertEquals(1, events.filterIsInstance<SwiffleAiStreamEvent.Completed>().size)
        assertEquals(2, events.size)
    }

    @Test
    fun upstreamDisconnectAfterTextIsNotSuccess() = runBlocking {
        val sse = "data: {\"choices\":[{\"delta\":{\"content\":\"partial\"}}]}\n\n"
        val events = NvidiaNimClient(fixtureHttp(sse)).stream(fixtureKey, messages, deep = false).toList()
        assertTrue(events.first() is SwiffleAiStreamEvent.Token)
        assertTrue(events.last() is SwiffleAiStreamEvent.Error)
        assertFalse(events.any { it is SwiffleAiStreamEvent.Completed })
    }

    private fun fixtureHttp(sse: String): OkHttpClient = OkHttpClient.Builder().addInterceptor {
        assertEquals("https://integrate.api.nvidia.com/v1/chat/completions", it.request().url.toString())
        assertTrue(it.request().header("Authorization") == "Bearer $fixtureKey")
        Response.Builder().request(it.request()).protocol(Protocol.HTTP_1_1)
            .message("Mock NIM").code(200).header("Content-Type", "text/event-stream")
            .body(sse.toResponseBody("text/event-stream".toMediaType())).build()
    }.build()
}
