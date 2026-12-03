package com.swiffle.app.ui.convert

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CompletedPdfFilenameTest {
    @Test fun keepsOneCanonicalPdfSuffix() {
        assertEquals("Exam notes.pdf", completedPdfFilename(" Exam notes "))
        assertEquals("Exam notes.pdf", completedPdfFilename("Exam notes.PDF"))
        assertEquals("June 2027.pdf", completedPdfFilename("June 2027.pdf"))
        assertEquals("Notes.pdf", completedPdfFilename("Notes.PDF.pdf"))
    }

    @Test fun rejectsPathsHiddenNamesAndInvalidNames() {
        for (name in listOf(" ", ".pdf", ".", "..", "../next", "part/whole", "part\\whole", ".secret", "ab\u0000cd")) {
            assertNull(name, completedPdfFilename(name))
        }
    }

    @Test fun boundsFilenameByBytesAsWellAsCharacters() {
        assertNull(completedPdfFilename("a".repeat(121)))
        assertNull(completedPdfFilename("界".repeat(81)))
        assertEquals("界".repeat(80) + ".pdf", completedPdfFilename("界".repeat(80)))
    }
}
