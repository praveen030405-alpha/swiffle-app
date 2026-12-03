package com.swiffle.app.ui.canvas

import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

internal data class RasterWindow(val left: Float, val top: Float, val right: Float, val bottom: Float) {
    fun overlaps(x: Float, y: Float, right: Float, bottom: Float) =
        x < this.right && right > left && y < this.bottom && bottom > top
}

internal data class RasterCell(val x: Int, val y: Int, val width: Int, val height: Int)

internal object ViewportRasterPlan {
    const val TILE_SIDE = 512
    private const val PREFETCH_PX = 144
    private const val BUCKETS_PER_ZOOM_UNIT = 8f

    // Round up so every final tile has at least one raster pixel per displayed pixel.
    fun rasterScale(zoom: Float): Float = ceil(zoom * BUCKETS_PER_ZOOM_UNIT) / BUCKETS_PER_ZOOM_UNIT

    // Inputs are in the displayed page's local, unzoomed coordinate space.
    fun cells(pageWidth: Float, pageHeight: Float, zoom: Float, viewport: RasterWindow): List<RasterCell> {
        if (!pageWidth.isFinite() || !pageHeight.isFinite() || !zoom.isFinite() ||
            pageWidth <= 0 || pageHeight <= 0 || zoom <= 0 || zoom > 10f ||
            !viewport.left.isFinite() || !viewport.top.isFinite() ||
            !viewport.right.isFinite() || !viewport.bottom.isFinite() ||
            viewport.right <= viewport.left || viewport.bottom <= viewport.top) return emptyList()
        val s = rasterScale(zoom)
        val pw = ceil(pageWidth * s).toInt()
        val ph = ceil(pageHeight * s).toInt()
        val x0 = max(0, floor(viewport.left * s).toInt() - PREFETCH_PX)
        val y0 = max(0, floor(viewport.top * s).toInt() - PREFETCH_PX)
        val x1 = min(pw, ceil(viewport.right * s).toInt() + PREFETCH_PX)
        val y1 = min(ph, ceil(viewport.bottom * s).toInt() + PREFETCH_PX)
        if (x0 >= x1 || y0 >= y1) return emptyList()
        val cells = ArrayList<RasterCell>()
        for (row in y0 / TILE_SIDE..(y1 - 1) / TILE_SIDE) {
            for (col in x0 / TILE_SIDE..(x1 - 1) / TILE_SIDE) {
                val x = col * TILE_SIDE
                val y = row * TILE_SIDE
                cells += RasterCell(x, y, min(TILE_SIDE, pw - x), min(TILE_SIDE, ph - y))
            }
        }
        val centerX = (viewport.left + viewport.right) * s * .5f
        val centerY = (viewport.top + viewport.bottom) * s * .5f
        return cells.sortedWith(compareBy<RasterCell>(
            { !viewport.overlaps(it.x / s, it.y / s, (it.x + it.width) / s, (it.y + it.height) / s) },
            { val dx = centerX - it.x - it.width / 2f; val dy = centerY - it.y - it.height / 2f; dx * dx + dy * dy }
        ))
    }
}
