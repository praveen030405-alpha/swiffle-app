package com.swiffle.app.pdfedit.markup

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PdfMarkupTest {
    @Test fun rotatedCropMappingRemainsInPageCoordinates() {
        val topLeft = MarkupPoint(0f, 0f)
        val bottomRight = MarkupPoint(1f, 1f)
        fun map(p: MarkupPoint, angle: Int) = pdfPoint(p, 14f, 29f, 100f, 200f, angle)
        assertEquals(MarkupPoint(14f,229f), map(topLeft,0))
        assertEquals(MarkupPoint(114f,29f), map(bottomRight,0))
        assertEquals(MarkupPoint(14f,29f), map(topLeft,90))
        assertEquals(MarkupPoint(114f,229f), map(bottomRight,90))
        assertEquals(MarkupPoint(114f,29f), map(topLeft,180))
        assertEquals(MarkupPoint(14f,229f), map(bottomRight,180))
        assertEquals(MarkupPoint(114f,229f), map(topLeft,-90))
        assertEquals(MarkupPoint(14f,29f), map(bottomRight,270))
    }
    @Test fun repeatDeduplicatesTargetsAndExcludesTheOriginal() {
        assertEquals(listOf(1, 3, 4, 5), targetPages("2, 4–6, 2, 1", 8, 0))
        assertEquals(emptyList<Int>(), targetPages("4", 8, 3))
        assertNull(targetPages("6-3", 8, 0))
        assertNull(targetPages("2, 0", 8, 0))
        assertNull(targetPages("1-51", 200, 100))
        assertNull(targetPages("1-999999999999", 8, 0))
    }
}
