package com.swiffle.app.ai.offline

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Explicit integration test: downloads 157 MiB from the public, pinned official source. */
@RunWith(AndroidJUnit4::class)
class EmbeddingGemmaNativeTest {
    @Test fun officialModelPassesNativeProbeAndRanksFinancialParaphrase() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val manager = SwiffleOfflineModels(context)
        manager.downloadModel().getOrThrow()
        assertTrue(manager.modelState.value is OfflineModelState.Ready)
        val engine = GemmaEmbeddingEngine(context)
        engine.indexPageText("synthetic-finance", 1, "The accounting team amortizes a loan balance over its term using scheduled principal repayments.")
        engine.indexPageText("synthetic-finance", 2, "The botany team studies how tropical orchids survive drought and pollinate in a forest.")
        val search = engine.searchSimilarChunks("synthetic-finance", "How do regular installments reduce an outstanding debt?", topK = 2)
        assertEquals(RetrievalMode.EMBEDDING_GEMMA, search.mode)
        assertEquals(1, search.matches.first().first.pageNum)
        assertTrue(search.matches[0].second > search.matches[1].second)
    }
}
