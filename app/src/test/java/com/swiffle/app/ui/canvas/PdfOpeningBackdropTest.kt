package com.swiffle.app.ui.canvas

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PdfOpeningBackdropTest {
    @Test fun loadingUsesAvailableBlurAndLightDim() {
        val backdrop = pdfOpeningBackdropTreatment(opening = true, blurAvailable = true)
        assertTrue(backdrop.blur)
        assertEquals(.17f, backdrop.dimAmount)
    }

    @Test fun unavailableCrossWindowBlurUsesDimFallback() {
        val backdrop = pdfOpeningBackdropTreatment(opening = true, blurAvailable = false)
        assertFalse(backdrop.blur)
        assertEquals(.38f, backdrop.dimAmount)
    }

    @Test fun finishedOrBlockedLoadNeverBlursOrDims() {
        for (available in listOf(true, false)) {
            val backdrop = pdfOpeningBackdropTreatment(opening = false, blurAvailable = available)
            assertFalse(backdrop.blur)
            assertEquals(0f, backdrop.dimAmount)
        }
    }
}
