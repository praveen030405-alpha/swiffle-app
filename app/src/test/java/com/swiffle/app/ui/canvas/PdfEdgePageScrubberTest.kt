package com.swiffle.app.ui.canvas

import org.junit.Assert.assertEquals
import org.junit.Test

class PdfEdgePageScrubberTest {
    @Test fun clampedDragMapsToFirstAndLastPage() {
        assertEquals(1, edgeScrubPage(-.2f, 64))
        assertEquals(64, edgeScrubPage(1.2f, 64))
        assertEquals(13, edgeScrubPage(.5f, 25))
    }

    @Test fun actualPageAndDragPositionRoundTrip() {
        for (count in listOf(2, 13, 64, 4096)) {
            for (page in listOf(1, count / 2, count)) {
                assertEquals(page, edgeScrubPage(edgeScrubFraction(page, count), count))
            }
        }
    }

    @Test fun fallsBackSafelyForInvalidInput() {
        assertEquals(1, edgeScrubPage(Float.NaN, 84))
        assertEquals(1, edgeScrubPage(.8f, 0))
        assertEquals(0f, edgeScrubFraction(12, 1))
    }
}
