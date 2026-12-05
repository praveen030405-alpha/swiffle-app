package com.swiffle.app.ui.canvas

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PdfReaderScrollProgressTest {
    @Test fun livePositionIsContinuousAndRoundTripsWithoutPageSnapping() {
        val maxScroll = 12_844f
        for (step in 0..1_000) {
            val progress = step / 1_000f
            val offset = pdfReaderOffsetAtScrollProgress(progress, maxScroll)
            assertEquals(progress, pdfReaderScrollProgress(offset, maxScroll), .000001f)
        }
        assertEquals(0f, pdfReaderOffsetAtScrollProgress(-.25f, maxScroll), 0f)
        assertEquals(-maxScroll, pdfReaderOffsetAtScrollProgress(1.25f, maxScroll), 0f)
        assertEquals(0f, pdfReaderOffsetAtScrollProgress(.5f, 0f), 0f)
    }

    @Test fun movesBetweenPageChangesInBothDirections() {
        val maxScroll = 1420f
        val descending = listOf(-335f, -440f, -600f, -800f).map {
            pdfReaderScrollProgress(it, maxScroll)
        }
        assertTrue(descending.zipWithNext().all { (before, after) -> before < after })
        assertEquals(descending.reversed(), listOf(-800f, -600f, -440f, -335f).map {
            pdfReaderScrollProgress(it, maxScroll)
        })
        assertEquals(0f, pdfReaderScrollProgress(100f, maxScroll), 0f)
        assertEquals(1f, pdfReaderScrollProgress(-2000f, maxScroll), 0f)
        assertEquals(0f, pdfReaderScrollProgress(-10f, 0f), 0f)
    }

    @Test fun inverseUsesMixedPageGeometryAndKeepsBothEndsReachable() {
        val tops = floatArrayOf(0f, 260f, 1600f)
        val heights = floatArrayOf(240f, 1320f, 420f)
        val viewport = 600f
        val maxScroll = 1420f
        fun pageAt(progress: Float) =
            pdfPageAtScrollProgress(progress, maxScroll, viewport, 1f, tops, heights)

        // At 22% an equal-pages approximation still says page 1. The reader's focus is
        // already closer to the second page, and remains on it across most of its large height.
        assertEquals(2, pageAt(.22f))
        assertEquals(2, pageAt(.72f))
        for (offset in listOf(-284f, -405f, -810f, -1022f)) {
            val focal = pdfViewportFocalY(viewport) - offset
            val actual = pdfViewportPages(tops, heights, focal - 12f, focal + 12f, 0f, 2020f, focal).currentPage
            assertEquals(actual, pageAt(pdfReaderScrollProgress(offset, maxScroll)))
        }
        assertEquals(1, pageAt(0f))
        assertEquals(3, pageAt(1f))
    }
}
