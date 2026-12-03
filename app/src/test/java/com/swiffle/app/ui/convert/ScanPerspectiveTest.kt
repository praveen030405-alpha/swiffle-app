package com.swiffle.app.ui.convert

import androidx.compose.ui.geometry.Offset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ScanPerspectiveTest {
    @Test fun rejectsInvalidOrCrossingCorners() {
        assertTrue(ScanPerspective.valid(ScanPerspective.fullFrame))
        assertFalse(ScanPerspective.valid(listOf(Offset.Zero, Offset(1f, 1f), Offset(1f, 0f), Offset(0f, 1f))))
        assertFalse(ScanPerspective.valid(listOf(Offset.Zero, Offset(.99f, 0f), Offset(.2f, .2f), Offset(0f, 1f))))
        assertFalse(ScanPerspective.valid(listOf(Offset.Zero, Offset(1f, 0f), Offset(1f, .01f), Offset(0f, .01f))))
        assertFalse(ScanPerspective.valid(ScanPerspective.fullFrame.toMutableList().apply { set(0, Offset(Float.NaN, 0f)) }))
        assertFalse(ScanPerspective.valid(ScanPerspective.fullFrame.toMutableList().apply { set(0, Offset(-.01f, 0f)) }))
    }

    @Test fun boundsBothMemoryAndEdgeWithoutUpscaling() {
        assertEquals(400 to 300, ScanPerspective.boundedSize(400, 300, 3200, 8_000_000))
        assertEquals(3200 to 2400, ScanPerspective.boundedSize(4000, 3000, 3200, 8_000_000))
        val (w, h) = ScanPerspective.boundedSize(9000, 9000, 3200, 8_000_000)
        assertTrue(w == h && w * h <= 8_000_000)
    }

    @Test fun detectsContrastingPageAndRejectsMeaninglessScene() {
        val w = 120
        val h = 100
        val page = IntArray(w * h) { i ->
            val x = i % w
            val y = i / w
            if (x in 20..100 && y in 16..82) 0xfff9f9f9.toInt() else 0xff303030.toInt()
        }
        val corners = ScanPerspective.detectDocument(page, w, h)
        assertNotNull(corners)
        assertTrue(ScanPerspective.valid(corners!!))
        assertEquals(.17f, corners[0].x, .02f)
        assertEquals(.17f, corners[0].y, .02f)
        assertNull(ScanPerspective.detectDocument(IntArray(w * h) { 0xfff0f0f0.toInt() }, w, h))
        val clipped = IntArray(w * h) { i ->
            if (i % w < 95 && i / w in 16..82) 0xfff9f9f9.toInt() else 0xff303030.toInt()
        }
        assertNull(ScanPerspective.detectDocument(clipped, w, h))
    }
}
