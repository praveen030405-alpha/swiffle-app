package com.swiffle.app.ai

import com.swiffle.app.ai.client.GeminiApiClient
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.*
import org.junit.Test

class GeminiTextRoutingTest {
    @Test fun catalogCannotEnablePaidOnlyOrSpecialistModels() {
        val values = GeminiTextRouting.candidates(
            setOf("gemini-4-carbon", "gemini-4-hydrogen", "gemini-4-neon",
                "gemini-3.8-flash", "gemini-3.8-flash-tts", "gemini-3.5-flash-lite"),
            SwiffleModelTier.ULTRA,
            SwiffleAiTask.AskQuestion
        )
        assertEquals(listOf("gemini-4-hydrogen", "gemini-3.8-flash", "gemini-3.5-flash-lite"), values)
    }

    @Test fun fastTierPrioritizesCompatibleLightweightAndDeduplicates() {
        val models = GeminiTextRouting.candidates(null, SwiffleModelTier.FLASH, SwiffleAiTask.AskQuestion)
        assertEquals("gemini-3.5-flash-lite", models.first())
        assertEquals(models.toSet().size, models.size)
        assertTrue(models.size <= GeminiTextRouting.MAX_CANDIDATES)
        assertTrue(GeminiTextRouting.candidates(emptySet(), SwiffleModelTier.OMNI, SwiffleAiTask.AskQuestion).isEmpty())
    }

    @Test fun discoveryPaginatesAndOnlyAcceptsTextGenerationMethods() = runBlocking {
        val client = GeminiApiClient(OkHttpClient.Builder().addInterceptor { chain ->
            val req = chain.request()
            assertEquals("discovery-test-key", req.header("x-goog-api-key"))
            assertNull(req.url.queryParameter("key"))
            val body = if (req.url.queryParameter("pageToken") == null) {
                """{"models":[{"name":"models/gemini-3.8-flash","supportedGenerationMethods":["generateContent"]},
                    {"name":"models/gemini-4-live","supportedGenerationMethods":["bidiGenerateContent"]}],
                    "nextPageToken":"p2"}"""
            } else {
                """{"models":[{"name":"models/gemini-3.5-flash-lite","supportedGenerationMethods":["streamGenerateContent"]},
                    {"name":"models/gemini-zero","outputTokenLimit":0,"supportedGenerationMethods":["generateContent"]}]}"""
            }
            Response.Builder().request(req).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                .body(body.toResponseBody("application/json".toMediaType())).build()
        }.build())
        assertEquals(setOf("gemini-3.8-flash", "gemini-3.5-flash-lite"),
            client.discoverTextModels("discovery-test-key"))
    }

    @Test fun emptyResponseIsNotACompletedAnswer() = runBlocking {
        val client = GeminiApiClient(OkHttpClient.Builder().addInterceptor { chain ->
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                .body("data: {\"candidates\":[{\"finishReason\":\"STOP\"}]}\n\n"
                    .toResponseBody("text/event-stream".toMediaType())).build()
        }.build())
        val result = runCatching {
            client.streamChat("stream-test-key", "gemini-3.8-flash", listOf(AiChatMessage("user", "Test"))).toList()
        }
        assertTrue(result.exceptionOrNull() is SwiffleAiException.ModelUnavailable)
    }
}
