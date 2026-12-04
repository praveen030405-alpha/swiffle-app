package com.swiffle.app.conversion

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PdfMarkdownReviewNoticesTest {
    @Test fun ordinaryTextPagesNeedNoWarning() {
        assertTrue(pdfMarkdownReviewNotices(emptyList(), emptyList(), false).isEmpty())
    }

    @Test fun distinguishesPageEvidenceFromUnsupportedFields() {
        val notes = pdfMarkdownReviewNotices(listOf(2, 4), listOf(8), true)
        assertEquals(3, notes.size)
        assertTrue(notes[0].contains("OCR") && notes[0].contains("2, 4"))
        assertTrue(notes[1].contains("8") && notes[1].contains("may be blank"))
        assertTrue(notes[2].contains("XFA"))
    }

    @Test fun longPageListsStayBounded() {
        val note = pdfMarkdownReviewNotices((1..80).toList(), emptyList(), false).single()
        assertTrue(note.contains("and 68 more"))
    }
}
