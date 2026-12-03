package com.swiffle.app.ui.canvas

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PdfAnswerSourcesTest {
    @Test fun onlyExactExcerptsOnTheirSuppliedPageBecomeLinks() {
        val evidence = mapOf(
            2 to listOf("The report uses\nquarterly accounts for review."),
            3 to listOf("The applicable fee is four hundred rupees."),
            4 to listOf("Other data that must not be stitched.", "Another disconnected passage.")
        )
        val response = """The applicable fee is four hundred rupees. [p. 3]

[[PDF SOURCES]]
[p. 1] The report uses quarterly accounts for review.
[p. 2] The report uses quarterly accounts for review.
[p. 3] "The applicable fee is four hundred rupees."
[p. 3] An unsupported fee of five hundred rupees.
[p. 4] stitched. Another disconnected passage."""
        val result = parsePdfAnswerSources(response, evidence)
        assertEquals("The applicable fee is four hundred rupees.", result.answer)
        assertEquals(listOf(2, 3), result.sources.map { it.page })
        assertEquals("The report uses quarterly accounts for review.", result.sources.first().quote)
    }

    @Test fun noReadableContextOrInventedQuotesRemainUnlinked() {
        val text = "A response. [page 12]\n[[PDF SOURCES]]\n[p. 12] A made-up quote for this answer."
        assertTrue(parsePdfAnswerSources(text, emptyMap()).sources.isEmpty())
        assertEquals("A response.", parsePdfAnswerSources(text, mapOf(12 to listOf("Real passage."))).answer)
        assertEquals("An unfinished reply.", parsePdfAnswerSources("An unfinished reply.\n[[PDF SO", emptyMap()).answer)
    }

    @Test fun passageLocationPreservesTextOffsetsAcrossPdfLineBreaks() {
        val prefix = "Earlier paragraph.\n"
        val page = prefix + "The applicable\nfee is four hundred rupees."
        assertEquals(prefix.length, findPdfSourceOffset(page, "The applicable fee is four hundred rupees."))
        assertNull(findPdfSourceOffset(page, "An invented fee."))
    }
}
