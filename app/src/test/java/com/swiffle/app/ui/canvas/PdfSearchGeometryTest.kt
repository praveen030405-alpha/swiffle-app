package com.swiffle.app.ui.canvas

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PdfSearchGeometryTest {
    private val hit = CharRect("", 28f, 60f, 24f, 10f)

    @Test fun uncroppedCoordinateUsesBottomYAndUniformFitWithLetterboxing() {
        assertEquals(
            SearchBand(left = 138f, top = 100f, right = 186f, bottom = 120f),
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
}
