package com.swiffle.app.ai.offline

import android.content.Context
import java.io.File
import kotlin.math.ln

data class EmbeddedDocumentChunk(val chunkId: String, val pageNum: Int, val text: String)
enum class RetrievalMode { NONE, KEYWORD, EMBEDDING_GEMMA }
data class LocalPassageSearch(
    val matches: List<Pair<EmbeddedDocumentChunk, Float>>,
    val mode: RetrievalMode
)

/**
 * Index only text explicitly supplied by the active PDF Ask surface. Notes are
 * in-memory, bounded, and never sent to Google or persisted by this component.
 */
class GemmaEmbeddingEngine(context: Context? = null) {
    private val appContext = context?.applicationContext
    private val index = LinkedHashMap<String, List<EmbeddedDocumentChunk>>(4, 0.75f, true)

    @Synchronized
    fun indexPageText(docId: String, pageNum: Int, pageText: String) {
        val chunks = splitPassages(pageText).mapIndexed { i, text ->
            EmbeddedDocumentChunk("$docId:$pageNum:$i", pageNum, text)
        }
        val otherPages = index[docId].orEmpty().filter { it.pageNum != pageNum }
        index[docId] = (otherPages + chunks).takeLast(MAX_INDEXED_PASSAGES)
        while (index.size > 4) index.remove(index.keys.first())
    }

    @Synchronized
    fun clearDocumentIndex(docId: String) {
        index.remove(docId)
    }

    fun searchSimilarChunks(
        docId: String, query: String, topK: Int = 3, ensureActive: () -> Unit = {}
    ): LocalPassageSearch {
        val passages = synchronized(this) { index[docId].orEmpty() }
        if (query.isBlank() || passages.isEmpty() || topK <= 0) {
            return LocalPassageSearch(emptyList(), RetrievalMode.NONE)
        }
        val manager = appContext?.let(::SwiffleOfflineModels)
        val model = manager?.getModelFile()
        if (manager != null && model != null && model.isFile && model.length() == SwiffleOfflineModels.EXPECTED_SIZE_BYTES) {
            try {
                return neuralSearch(model, passages, query, topK, ensureActive)
            } catch (_: LinkageError) {
                manager.reportEncoderFailure()
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (_: Exception) {
                manager.reportEncoderFailure()
            }
        }
        return LocalPassageSearch(keywordRanking(passages, query).filter { it.second > 0f }
            .take(topK), RetrievalMode.KEYWORD)
    }

    private fun neuralSearch(
        model: File, passages: List<EmbeddedDocumentChunk>, query: String, topK: Int,
        ensureActive: () -> Unit
    ): LocalPassageSearch = Gemma2Runtime.withEncoder(model) { encoder ->
        val ranked = rankNeural(passages, query) { text ->
            ensureActive()
            encoder(text)
        }
        LocalPassageSearch(ranked.take(topK), RetrievalMode.EMBEDDING_GEMMA)
    }
}

internal const val MAX_INDEXED_PASSAGES = 36
internal const val MAX_NEURAL_PASSAGES = 12
private val whitespace = Regex("\\s+")
private val terms = Regex("[\\p{L}\\p{N}]{2,}")
private val functionalWords = setOf("what", "when", "where", "which", "would", "could", "should", "from",
    "with", "this", "these", "those", "does", "about", "into", "the", "was", "are", "is", "of", "in",
    "to", "an", "on", "by", "for", "and", "or", "as", "at", "it", "how", "my", "do")

internal fun splitPassages(source: String): List<String> {
    val words = source.take(32_000).trim().takeIf { it.isNotBlank() }
        ?.split(whitespace) ?: return emptyList()
    return words.windowed(size = 78, step = 66, partialWindows = true)
        .take(MAX_INDEXED_PASSAGES)
        .map { it.joinToString(" ").take(800) }
}

private fun tokens(text: String): List<String> =
    terms.findAll(text.lowercase(java.util.Locale.ROOT)).map { it.value }
        .filter { it !in functionalWords }.toList()

internal fun keywordRanking(passages: List<EmbeddedDocumentChunk>, query: String): List<Pair<EmbeddedDocumentChunk, Float>> {
    val queryTerms = tokens(query).toSet()
    if (queryTerms.isEmpty()) return passages.map { it to 0f }
    val counts = passages.map { tokens(it.text).groupingBy { token -> token }.eachCount() }
    val idf = queryTerms.associateWith { term ->
        val found = counts.count { term in it }
        ln(1.0 + (passages.size - found + 0.5) / (found + 0.5))
    }
    val maxScore = idf.values.sum().takeIf { it > 0 } ?: 1.0
    return passages.mapIndexed { i, passage ->
        val score = queryTerms.sumOf { term ->
            val frequency = counts[i][term] ?: 0
            (frequency / (frequency + 0.7)) * idf.getValue(term)
        }
        passage to (score / maxScore).toFloat()
    }.sortedByDescending { it.second }
}

internal fun rankNeural(
    passages: List<EmbeddedDocumentChunk>,
    query: String,
    encode: (String) -> FloatArray
): List<Pair<EmbeddedDocumentChunk, Float>> {
    if (passages.isEmpty()) return emptyList()
    val ranked = keywordRanking(passages, query)
    val keywordScores = ranked.toMap()
    // Keep both strong literal candidates and dispersed alternatives so semantic
    // paraphrases without keyword overlap have a chance to rank.
    val candidates = if (passages.size <= MAX_NEURAL_PASSAGES) passages else {
        val literal = ranked.filter { it.second > 0f }.take(7).map { it.first }
        val remaining = passages.filter { it !in literal }
        val slots = MAX_NEURAL_PASSAGES - literal.size
        literal + List(slots) { i -> remaining[(i * remaining.size / slots).coerceAtMost(remaining.lastIndex)] }
    }
    val queryVector = encode(QUERY_TASK_PREFIX + query.trim().take(720))
    return candidates.map { chunk ->
        val passageVector = encode(DOCUMENT_TASK_PREFIX + chunk.text.trim())
        val score = cosineUnit(queryVector, passageVector).coerceAtLeast(0f)
        chunk to (score * 0.85f + (keywordScores[chunk] ?: 0f) * 0.15f)
    }.sortedByDescending { it.second }
}

private fun cosineUnit(a: FloatArray, b: FloatArray): Float {
    require(a.size == b.size && a.isNotEmpty())
    return a.indices.sumOf { a[it].toDouble() * b[it] }.toFloat().coerceIn(-1f, 1f)
}
