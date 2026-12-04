package com.swiffle.app.ui.canvas

import kotlin.math.abs
import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Test

class PdfViewportPagesTest {
    @Test
    fun binaryRangesMatchFullScanForMixedSizeDocumentsAndViewports() {
        val random = Random(451568)
        repeat(60) {
            val count = random.nextInt(1, 600)
            val heights = FloatArray(count) { random.nextInt(50, 20_001).toFloat() }
            val gap = random.nextInt(0, 50).toFloat()
            var y = 48f
            val tops = FloatArray(count) { n -> y.also { y += heights[n] + gap } }
            repeat(70) {
                val top = random.nextDouble(-2_000.0, y.toDouble() + 2_000.0).toFloat()
                val length = random.nextInt(1, 4_000).toFloat()
                val buffer = random.nextInt(0, 12_000).toFloat()
                val end = top + length
                val focal = top + length * .35f
                val expected = scan(tops, heights, top, end, top - buffer, end + buffer, focal)
                assertEquals(expected, pdfViewportPages(tops, heights, top, end, top - buffer, end + buffer, focal))
            }
        }
    }

    @Test
    fun gapsTieToEarlierPageAndThinViewportIncludesPageEdges() {
        val tops = floatArrayOf(0f, 200f, 400f)
        val heights = floatArrayOf(100f, 100f, 100f)
        val gap = pdfViewportPages(tops, heights, 120f, 180f, 100f, 200f, 150f)
        assertEquals(PdfViewportPages(listOf(0, 1), listOf(0), listOf(1), 1), gap)
        val edge = pdfViewportPages(tops, heights, 100f, 200f, 100f, 200f, 200f)
        assertEquals(listOf(0, 1), edge.strictlyVisiblePages)
        assertEquals(2, edge.currentPage)
    }

    private fun scan(
        tops: FloatArray, heights: FloatArray, top: Float, bottom: Float,
        bufferTop: Float, bufferBottom: Float, focal: Float,
    ): PdfViewportPages {
        val strict = linkedSetOf<Int>()
        val buffer = linkedSetOf<Int>()
        var closest = 0
        var distance = Float.MAX_VALUE
        for (i in tops.indices) {
            val start = tops[i]
            val end = start + heights[i]
            if (end >= top && start <= bottom) strict.add(i)
            if (end >= bufferTop && start <= bufferBottom) buffer.add(i)
            val d = abs(start + heights[i] * .5f - focal)
            if (d < distance) {
                distance = d
                closest = i
            }
        }
        if (strict.isEmpty()) strict.add(closest)
        buffer.addAll(strict)
        return PdfViewportPages(
            buffer.sortedBy { abs(it - closest) },
            strict.toList(),
            listOf(closest - 1, closest + 1).filter { it in tops.indices },
            closest + 1,
        )
    }
}
