package com.swiffle.app.ui.canvas

import org.junit.Assert.*
import org.junit.Test

class ViewportRasterPlanTest {
    @Test fun tilesHaveAtLeastScreenDensityAcrossZoomLevels() {
        for (scale in listOf(.95f, 1f, 1.01f, 1.333f, 2.618f, 9.99f, 10f)) {
            val resolved = ViewportRasterPlan.rasterScale(scale)
            assertTrue(resolved >= scale)
            assertTrue(resolved - scale <= .125f)
        }
    }

    @Test fun deepZoomUsesBoundedTilesInBothOrientations() {
        for ((width, height) in listOf(1080f to 2400f, 2400f to 1080f)) {
            val zoom = 10f
            val view = RasterWindow(200f, 400f, 200f + width / zoom, 400f + height / zoom)
            val tiles = ViewportRasterPlan.cells(1000f, 1400f, zoom, view)
            assertTrue(tiles.size in 1..30)
            assertTrue(tiles.all { it.width in 1..512 && it.height in 1..512 })
            assertEquals(tiles.size, tiles.distinct().size)
            for (x in listOf(view.left, view.right - 0.1f)) for (y in listOf(view.top, view.bottom - 0.1f)) {
                assertTrue(tiles.any { x * zoom >= it.x && x * zoom < it.x + it.width &&
                    y * zoom >= it.y && y * zoom < it.y + it.height })
            }
        }
    }

    @Test fun fitAndFarPageEdgesDoNotCreateOversizedTiles() {
        val view = RasterWindow(515f, 19800f, 620f, 20110f)
        val tiles = ViewportRasterPlan.cells(600f, 20_000f, 3f, view)
        assertTrue(tiles.isNotEmpty())
        assertEquals(1800, tiles.maxOf { it.x + it.width })
        assertEquals(60_000, tiles.maxOf { it.y + it.height })
        assertTrue(ViewportRasterPlan.cells(600f, 900f, Float.NaN, view).isEmpty())
    }
}
