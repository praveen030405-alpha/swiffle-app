package com.swiffle.app.ui.canvas

import org.json.JSONArray
import org.json.JSONObject

internal const val MAX_PDF_REPLY_LENGTH = 2_000
internal const val MAX_PDF_SELECTION_HISTORY = 4

internal fun boundedPdfReply(input: String): String = input.take(MAX_PDF_REPLY_LENGTH).trimEndHighSurrogate()

internal data class PdfSelectionExchange(val question: String, val answer: String)

/** Only the chosen PDF excerpt and bounded, completed turns are sent on a follow-up. */
internal fun pdfSelectionConversationContext(
    excerpt: String,
    history: List<PdfSelectionExchange>
): String {
    val context = JSONObject().put("selectedExcerpt", excerpt)
    if (history.isNotEmpty()) {
        val turns = JSONArray()
        history.takeLast(MAX_PDF_SELECTION_HISTORY).forEach { turn ->
            turns.put(JSONObject()
                .put("question", boundedPdfReply(turn.question))
                .put("answer", turn.answer.take(1_600).trimEndHighSurrogate()))
        }
        context.put("completedConversation", turns)
    }
    return context.toString()
}

private fun String.trimEndHighSurrogate(): String =
    if (lastOrNull()?.isHighSurrogate() == true) dropLast(1) else this
