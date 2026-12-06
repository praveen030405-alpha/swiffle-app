package com.swiffle.app.ai.client

import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SelectionWebEvidenceClientTest {
    private val dictionary = """
        [{
          "word":"bank",
          "license":{"name":"CC BY-SA 3.0","url":"https://creativecommons.org/licenses/by-sa/3.0"},
          "sourceUrls":["https://en.wiktionary.org/wiki/bank"],
          "meanings":[{"partOfSpeech":"noun","definitions":[{"definition":"The edge of a river."}]}]
        }]
    """.trimIndent()

    private fun grounded(
        source: String = "https://www.indiacode.nic.in/handle/123456789/1234",
        start: Int = 0,
        end: Int = 24,
        status: String = "completed",
    ) = """
        {"status":"$status","steps":[
          {"type":"google_search_call","arguments":{"queries":["India Code provision"]}},
          {"type":"google_search_result","result":[{"search_suggestions":"<div>Google Search</div>"}]},
          {"type":"model_output","content":[{
            "type":"text","text":"The cited provision applies only on the stated facts.",
            "annotations":[{"type":"url_citation","url":"$source","title":"India Code",
              "start_index":$start,"end_index":$end}]
          }]}
        ]}
    """.trimIndent()

    @Test fun dictionaryChecksExactEntryAndAttribution() {
        val data = Json.parseToJsonElement(dictionary)
        val result = parseDictionaryEvidence("bank", data)
        assertNotNull(result)
        assertEquals("The edge of a river.", result!!.definitions.single().definition)
        assertEquals("https://en.wiktionary.org/wiki/bank", result.sourceUrl)
        assertEquals("https://creativecommons.org/licenses/by-sa/3.0", result.licenseUrl)
        assertNull(parseDictionaryEvidence("another", data))
    }

    @Test fun dictionaryKeepsExamplesAttachedToTheirOwnSenses() {
        val data = Json.parseToJsonElement(dictionary.replace(
            "\"definition\":\"The edge of a river.\"",
            "\"definition\":\"The edge of a river.\",\"example\":\"We sat on the bank.\"",
        ))
        val definition = parseDictionaryEvidence("bank", data)!!.definitions.single()
        assertEquals("The edge of a river.", definition.definition)
        assertEquals("We sat on the bank.", definition.example)
    }

    @Test fun dictionarySendsOneEnglishWordOnly() = runBlocking {
        var asked = 0
        val c = OkHttpClient.Builder().addInterceptor { chain ->
            asked++
            val request = chain.request()
            assertEquals("https://api.dictionaryapi.dev/api/v2/entries/en/bank", request.url.toString())
            assertNull(request.header("Authorization"))
            chain.response(dictionary)
        }.build()
        val client = SelectionWebEvidenceClient(c)
        assertNull(client.lookupWord("my entire sentence"))
        assertNull(client.lookupWord("abc123"))
        assertEquals("bank", client.lookupWord(" Bank ")?.term)
        assertEquals(1, asked)
    }

    @Test fun excludesUntrustedOrUnlinkedSourceClaims() {
        listOf(
            "https://indiacode.nic.in.evil.example/fake",
            "http://indiacode.nic.in/stuff",
            "https://www.indiacode.nic.in:8899/stuff",
            "https://evil.example@www.indiacode.nic.in/stuff",
            "https://vertexaisearch.cloud.google.com/grounding-api-redirect/AUZI123",
            "https://www.indiacode.nic.in/",
        ).forEach { url -> assertNull(parseProvisionEvidence(Json.parseToJsonElement(grounded(url)), "2026-12-05")) }
        assertNull(parseProvisionEvidence(Json.parseToJsonElement(grounded(start = 60, end = 70)), "2026-12-05"))
        assertNull(parseProvisionEvidence(Json.parseToJsonElement(grounded(status = "failed")), "2026-12-05"))
        val result = parseProvisionEvidence(Json.parseToJsonElement(grounded()), "2026-12-05")
        assertEquals("The cited provision applies only on the stated facts.", result?.answer)
        assertEquals("2026-12-05", result?.checkedOn)
        assertEquals("<div>Google Search</div>", result?.searchSuggestionsHtml)
        assertEquals("India Code", result?.sources?.single()?.title)
    }

    @Test fun onlyApprovedQueryGoesToGoogleAndMissingOrVertexKeySendsNothing() = runBlocking {
        var asked = 0
        val c = OkHttpClient.Builder().addInterceptor { chain ->
            asked++
            val req = chain.request()
            assertEquals("https://generativelanguage.googleapis.com/v1beta/interactions", req.url.toString())
            assertEquals("2026-05-20", req.header("Api-Revision"))
            assertNotNull(req.header("x-goog-api-key"))
            assertFalse(req.url.toString().contains("key="))
            val data = Buffer().apply { req.body!!.writeTo(this) }.readUtf8()
            assertTrue(data.contains("approved narrow request"))
            assertTrue(data.contains("\"store\":false"))
            assertTrue(data.contains("google_search"))
            chain.response(grounded())
        }.build()
        val client = SelectionWebEvidenceClient(c)
        assertNull(client.verifyIndianProvision("approved narrow request", "AQ.unused"))
        assertNull(client.verifyIndianProvision("X".repeat(SelectionWebEvidenceClient.MAX_PROVISION_QUERY_CHARS + 1), "AIza" + "A".repeat(35)))
        assertNotNull(client.verifyIndianProvision("approved narrow request", "AIza" + "A".repeat(35)))
        assertEquals(1, asked)
    }

    private fun okhttp3.Interceptor.Chain.response(json: String): Response = Response.Builder()
        .request(request()).protocol(Protocol.HTTP_1_1).code(200).message("OK")
        .header("Content-Type", "application/json")
        .body(json.toResponseBody("application/json".toMediaType()))
        .build()
}
