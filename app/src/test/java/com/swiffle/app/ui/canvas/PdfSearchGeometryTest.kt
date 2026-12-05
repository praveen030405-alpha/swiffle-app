package com.swiffle.app.ui.canvas

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PdfSearchGeometryTest {
    private val hit = CharRect("", 28f, 60f, 24f, 10f)

    @Test fun uncroppedCoordinateUsesBottomYAndUniformFitWithLetterboxing() {
        assertEquals(
            SearchBand(left = 139f, top = 100f, right = 187f, bottom = 120f),
            pdfSearchBand(hit, 100f, 200f, 366f, 400f, PageCrop()),
        )
        assertEquals(
            SearchBand(left = 56f, top = 150f, right = 104f, bottom = 170f),
            pdfSearchBand(hit, 100f, 200f, 200f, 500f, PageCrop()),
        )
    }

    @Test fun smartCropClipsAtTheActualPageContentInsteadOfStretchingMatch() {
        val crop = PageCrop(left = .35f, top = .275f, width = .6f, height = .5f)
        val band = pdfSearchBand(hit, 100f, 200f, 180f, 200f, crop)!!
        assertEquals(30f, band.left, .001f)
        assertEquals(0f, band.top, .001f)
        assertEquals(64f, band.right, .001f)
        assertEquals(10f, band.bottom, .001f)
        assertNull(pdfSearchBand(hit.copy(y = 40f), 100f, 200f, 180f, 200f, crop))
        assertNull(pdfSearchBand(hit.copy(w = Float.NaN), 100f, 200f, 180f, 200f, crop))
    }
    @Test fun findDoesNotMoveVisibleHitsAndCentersTheFirstBandOfAnOversizedMatch() {
        assertEquals(0f, pdfFindRevealDelta(90f, 110f, 100f, 20f, 200f), .001f)
        assertEquals(-130f, pdfFindRevealDelta(220f, 260f, 240f, 20f, 200f), .001f)
        assertEquals(60f, pdfFindRevealDelta(40f, 350f, 50f, 20f, 200f), .001f)
    }

    @Test fun findCentersThePageWhenItFitsBetweenTheToolbarAndKeyboard() {
        assertEquals(220f, pdfFindCenterDelta(0f, 300f, 30f, 50f, 40f, 120f, 620f), .001f)
    }

    @Test fun findCentersEvenAnAlreadyVisibleMatchWhenThePageDoesNotFit() {
        assertEquals(210f, pdfFindCenterDelta(-200f, 500f, 150f, 170f, 160f, 120f, 620f), .001f)
        assertEquals(-130f, pdfFindCenterDelta(100f, 1100f, 490f, 510f, 500f, 120f, 620f), .001f)
    }

    @Test fun findAnchorsToTheFirstBandIfTheMatchCannotFit() {
        assertEquals(220f, pdfFindCenterDelta(0f, 1000f, 140f, 800f, 150f, 120f, 620f), .001f)
    }
}
