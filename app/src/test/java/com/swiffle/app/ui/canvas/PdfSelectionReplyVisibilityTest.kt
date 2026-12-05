package com.swiffle.app.ui.canvas

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PdfSelectionReplyVisibilityTest {
    @Test
    fun replyIsAbsentUntilTheWholeResponseCompletes() {
        assertFalse(showPdfSelectionReply(PdfSelectionAnswerState(), closing = false, tooLong = false))
        val streaming = PdfSelectionAnswerState(text = "Partial", thinking = false, streaming = true)
        assertFalse(showPdfSelectionReply(streaming, closing = false, tooLong = false))
        val completed = streaming.copy(text = "Complete", streaming = false)
        assertTrue(showPdfSelectionReply(completed, closing = false, tooLong = false))
    }

    @Test
    fun providerErrorRestoresReplyButClosingAndOversizedSelectionsDoNot() {
        val failure = PdfSelectionAnswerState(thinking = false, failure = "Reply interrupted")
        assertTrue(showPdfSelectionReply(failure, closing = false, tooLong = false))
        assertFalse(showPdfSelectionReply(failure, closing = true, tooLong = false))
        assertFalse(showPdfSelectionReply(failure, closing = false, tooLong = true))
    }
}
