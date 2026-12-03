package com.swiffle.app.ui.chat

import org.junit.Assert.*
import org.junit.Test

class PdfChatPassagesTest {
    @Test fun findsLateEvidenceWithoutUploadingEveryPage() {
        val index = PdfChatPassages("What is the balloon repayment?", 100)
        for (page in 1..100) index.add(page, if (page == 87) "Balloon repayment is due in June." else "General terms and conditions. ".repeat(100))
        val result = index.context()
        assertTrue(result.contains("[p. 87] Balloon repayment"))
        assertTrue(result.length < 11000)
    }

    @Test fun explicitPageUsesPhysicalNumber() {
        val index = PdfChatPassages("Explain page 80", 80)
        index.add(1, "Introduction")
        index.add(80, "Final schedule")
        assertTrue(index.context().contains("[p. 80] Final schedule"))
        assertFalse(index.context().contains("Introduction"))
    }

    @Test fun reportsMissingAndScannedPages() {
        assertTrue(PdfChatPassages("Page 101", 100).context().contains("outside"))
        assertTrue(PdfChatPassages("Explain p. 8", 8).context().contains("OCR"))
    }
}
