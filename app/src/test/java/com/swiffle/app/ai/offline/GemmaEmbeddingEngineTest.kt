package com.swiffle.app.ai.offline

import org.junit.Assert.*
import org.junit.Test

class GemmaEmbeddingEngineTest {
    @Test fun vectorNormalizationRejectsCorruptEmbeddings() {
        val vector = normalizeEmbedding(floatArrayOf(3f, 4f))!!
        assertArrayEquals(floatArrayOf(0.6f, 0.8f), vector, 0.0001f)
        assertNull(normalizeEmbedding(floatArrayOf(0f, 0f)))
        assertNull(normalizeEmbedding(floatArrayOf(Float.NaN, 0f)))
    }

    @Test fun missingModelUsesExplicitKeywordMode() {
        val engine = GemmaEmbeddingEngine()
        engine.indexPageText("doc", 1, "Loan repayments reduce outstanding principal.")
        engine.indexPageText("doc", 2, "Quantum computing uses entangled qubits.")
        val found = engine.searchSimilarChunks("doc", "principal repayments")
        assertEquals(RetrievalMode.KEYWORD, found.mode)
        assertEquals(1, found.matches.single().first.pageNum)
        engine.clearDocumentIndex("doc")
        assertEquals(RetrievalMode.NONE, engine.searchSimilarChunks("doc", "principal").mode)
    }

    @Test fun semanticRankingUsesV2QueryAndDocumentPrompts() {
        val good = EmbeddedDocumentChunk("a", 1, "An installment pays down the balance.")
        val bad = EmbeddedDocumentChunk("b", 2, "Evergreen trees retain leaves in winter.")
        val calls = mutableListOf<String>()
        val result = rankNeural(listOf(bad, good), " debt reduction ") {
            calls += it
            if ("trees" in it) floatArrayOf(0f, 1f) else floatArrayOf(1f, 0f)
        }
        assertEquals(good, result.first().first)
        assertEquals("task: search query | text: debt reduction", calls.first())
        assertTrue(calls.drop(1).all { it.startsWith("task: search result | text: ") })
    }

    @Test fun candidateCountIsBoundedEvenWithLongSource() {
        val passages = (1..60).map { EmbeddedDocumentChunk("id$it", it, "Passage number $it") }
        var calls = 0
        val result = rankNeural(passages, "Example question") {
            calls++
            floatArrayOf(1f, 0f)
        }
        assertEquals(MAX_NEURAL_PASSAGES, result.size)
        assertEquals(MAX_NEURAL_PASSAGES + 1, calls)
        assertTrue(splitPassages("data ".repeat(50_000)).size <= MAX_INDEXED_PASSAGES)
    }

    @Test fun modelPinUsesOfficialReleaseAndDigest() {
        assertTrue(SwiffleOfflineModels.GEMMA_DOWNLOAD_URL.startsWith(
            "https://huggingface.co/litert-community/embeddinggemma-2-text-270m-litert-lm/resolve/"))
        assertTrue(SwiffleOfflineModels.EXPECTED_SHA256.matches(Regex("[a-f0-9]{64}")))
        assertEquals(164626432L, SwiffleOfflineModels.EXPECTED_SIZE_BYTES)
    }
}
