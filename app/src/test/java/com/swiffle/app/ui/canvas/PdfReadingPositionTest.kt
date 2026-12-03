package com.swiffle.app.ui.canvas

import org.junit.Assert.assertEquals
import org.junit.Test

class PdfReadingPositionTest {
    @Test fun sourceLinkSupersedesAValidReadingPosition() {
        assertEquals(2, initialPdfPage(2, 8, PdfReadingPosition(7, 8)))
    }
    @Test fun sameDocumentReturnsToItsLastPhysicalPage() {
        assertEquals(7, initialPdfPage(0, 8, PdfReadingPosition(7, 8)))
    }
    @Test fun changedOrOutOfRangeDocumentsStartFromTheBeginning() {
        assertEquals(1, initialPdfPage(0, 8, PdfReadingPosition(4, 16)))
        assertEquals(1, initialPdfPage(0, 8, PdfReadingPosition(14, 8)))
        assertEquals(1, initialPdfPage(30, 8, null))
    }
}
