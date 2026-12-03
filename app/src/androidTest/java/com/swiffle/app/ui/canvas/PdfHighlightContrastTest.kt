package com.swiffle.app.ui.canvas

import android.graphics.Bitmap
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PdfHighlightContrastTest {
    @Test
    fun savedSelectionAndReadAloudTintPaperWithoutWashingOutInk() {
        val colors = listOf(
            SelectionTheme.SavedHighlight,
            SelectionTheme.SelectionFill,
            SelectionTheme.TtsSentence
        )
        for (tint in colors) {
            val page = Bitmap.createBitmap(48, 32, Bitmap.Config.ARGB_8888)
            try {
                CanvasDrawScope().draw(Density(1f), LayoutDirection.Ltr, Canvas(page.asImageBitmap()), Size(48f, 32f)) {
                    drawRect(Color.White)
                    drawRect(Color.Black, topLeft = Offset(16f, 10f), size = Size(7f, 12f))
                    HighlightRenderer.draw(
                        this, listOf(HighlightBand(0, 4f, 6f, 37f, 26f)),
                        1f, 1f, 0f, 0f, tint, cornerRadiusPx = 0f
                    )
                }
                assertEquals(android.graphics.Color.BLACK, page.getPixel(19, 16))
                assertEquals(android.graphics.Color.WHITE, page.getPixel(41, 16))
                val paper = page.getPixel(29, 16)
                assertNotEquals(android.graphics.Color.WHITE, paper)
                assertTrue(android.graphics.Color.red(paper) > 235)
                assertTrue(android.graphics.Color.blue(paper) < 245)
            } finally {
                page.recycle()
            }
        }
    }
}
