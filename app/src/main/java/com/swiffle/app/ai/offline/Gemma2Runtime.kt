package com.swiffle.app.ai.offline

import com.google.ai.edge.litertlm.Backend
import com.google.ai.edge.litertlm.EmbeddingEngine
import com.google.ai.edge.litertlm.EmbeddingEngineConfig
import com.google.ai.edge.litertlm.InputData
import java.io.File

/** Official V2 asymmetric retrieval prompts; the runtime owns the real tokenizer. */
internal const val DOCUMENT_TASK_PREFIX = "task: search result | text: "
internal const val QUERY_TASK_PREFIX = "task: search query | text: "

/** One bounded CPU session at a time; native allocations close after a query or readiness probe. */
internal object Gemma2Runtime {
    @Synchronized
    fun <T> withEncoder(model: File, block: ((String) -> FloatArray) -> T): T {
        val config = EmbeddingEngineConfig(
            modelPath = model.absolutePath,
            backend = Backend.CPU(threadCount = 2),
            maxInputLength = 512
        )
        EmbeddingEngine(config).use { runtime ->
            runtime.initialize()
            return block { text ->
                val vector = runtime.computeEmbedding(listOf(InputData.Text(text))).embedding
                normalizeEmbedding(vector)
                    ?: error("EmbeddingGemma returned an invalid vector")
            }
        }
    }

    fun probe(model: File) {
        withEncoder(model) { encode -> encode(QUERY_TASK_PREFIX + "Document retrieval readiness check") }
    }
}

internal fun normalizeEmbedding(vector: FloatArray): FloatArray? {
    if (vector.isEmpty() || vector.any { !it.isFinite() }) return null
    val norm = kotlin.math.sqrt(vector.sumOf { it.toDouble() * it })
    if (!norm.isFinite() || norm == 0.0) return null
    return FloatArray(vector.size) { (vector[it] / norm).toFloat() }
}
