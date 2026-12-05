package com.swiffle.app.ui.canvas

import com.swiffle.app.ai.SwiffleAiException
import com.swiffle.app.ai.SwiffleAiStreamEvent
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.withTimeoutOrNull

internal data class PdfSelectionAnswerState(
    val text: String = "",
    val thinking: Boolean = true,
    val streaming: Boolean = false,
    val failure: String? = null,
    val hasModelActivity: Boolean = false
)

/** Keep the same UI state machine for a real or test stream. Never substitute a made-up answer. */
internal suspend fun collectPdfSelectionAnswer(
    events: Flow<SwiffleAiStreamEvent>,
    publishAtReadableBoundaries: Boolean = false,
    onState: (PdfSelectionAnswerState) -> Unit
) {
    val tokens = StringBuilder()
    var finished = false
    var hasVisibleAnswer = false
    fun fail(message: String) {
        if (!finished) {
            finished = true
            onState(PdfSelectionAnswerState(text = tokens.toString(), thinking = false, failure = message))
        }
    }
    try {
        val completedBeforeDeadline = withTimeoutOrNull(90_000L) {
            events.collect { event ->
                if (finished) return@collect
                when (event) {
                    is SwiffleAiStreamEvent.Thinking -> if (tokens.isEmpty()) {
                        onState(PdfSelectionAnswerState(hasModelActivity = true))
                    }
                    is SwiffleAiStreamEvent.Token -> if (event.text.isNotEmpty()) {
                        val appendAt = tokens.length
                        tokens.append(event.text)
                        val firstVisible = !hasVisibleAnswer && event.text.isNotBlank()
                        hasVisibleAnswer = hasVisibleAnswer || firstVisible
                        if (hasVisibleAnswer && (firstVisible || !publishAtReadableBoundaries ||
                                pdfAnswerDeltaMayReveal(tokens, appendAt))) {
                            onState(PdfSelectionAnswerState(text = tokens.toString(), thinking = false, streaming = true))
                        }
                    }
                    is SwiffleAiStreamEvent.EngineSwitched -> {
                        tokens.clear()
                        hasVisibleAnswer = false
                        onState(PdfSelectionAnswerState())
                    }
                    is SwiffleAiStreamEvent.Completed -> {
                        val final = event.fullText.ifBlank { tokens.toString() }.trim()
                        if (final.isEmpty()) {
                            fail("Swiffle AI returned no answer. Try again.")
                        } else {
                            finished = true
                            onState(PdfSelectionAnswerState(text = final, thinking = false))
                        }
                    }
                    is SwiffleAiStreamEvent.Error -> fail(when (event.error) {
                        is SwiffleAiException.InvalidApiKey ->
                            "The selected AI provider is not configured. Check Settings → AI Providers & Cloud Integrations."
                        is SwiffleAiException.NetworkUnavailable -> "You’re offline. Reconnect and try again."
                        is SwiffleAiException.RateLimitExhausted ->
                            "The AI provider reached its rate limit. Wait a moment and try again."
                        else -> when {
                            event.error.message.orEmpty().contains("offline", ignoreCase = true) ->
                                "You’re offline. Reconnect and try again."
                            tokens.isNotEmpty() -> "The response was interrupted. Retry for a complete answer."
                            else -> "Swiffle AI couldn’t answer. Check your connection and configured AI provider, then try again."
                        }
                    })
                    SwiffleAiStreamEvent.OfflineModelRequired -> fail("Swiffle AI is offline. Reconnect and try again.")
                    is SwiffleAiStreamEvent.StatusUpdate -> Unit
                }
            }
            true
        }
        if (!finished) {
            fail(if (completedBeforeDeadline == null) "Swiffle AI is taking too long. Try again."
                else "The response ended before it was complete. Try again.")
        }
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        fail("Swiffle AI couldn’t complete the response. Check your connection and try again.")
    }
}
