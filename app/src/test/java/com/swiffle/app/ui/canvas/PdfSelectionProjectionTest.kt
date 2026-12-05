package com.swiffle.app.ui.canvas

import androidx.compose.ui.geometry.Offset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PdfSelectionProjectionTest {
    @Test fun smartCropHitUsesTheSameAspectFitAndCenterAsTheRaster() {
        val crop = PageCrop(.25f, .1f, .5f, .8f)
        val display = requireNotNull(pdfSelectionProjection(
            Offset(30f, 80f), 600f, 800f, 600f, 800f, crop,
        ))
        // Crop fits at 1.25x and has equal left/right letterboxing.
        assertEquals(1.25f, display.scaleX, .001f)
        assertEquals(142.5f, display.visible.left, .001f)
        assertEquals(80f, display.visible.top, .001f)
        val touch = Offset(330f, 480f)
        assertTrue(display.visible.contains(touch))
        assertEquals(300f, display.toPdf(touch).x, .001f)
        assertEquals(400f, display.toPdf(touch).y, .001f)
    }
}
