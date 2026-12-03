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
    private const val MIN_TILE_SIDE = 128
    private const val BUCKETS_PER_ZOOM_UNIT = 8f

    // Round up so every final tile has at least one raster pixel per displayed pixel.
    fun rasterScale(zoom: Float): Float = ceil(zoom * BUCKETS_PER_ZOOM_UNIT) / BUCKETS_PER_ZOOM_UNIT

    // Shrink grid cells, not raster density. Smaller cells cut overdraw around screen edges.
    fun budgetedTileSide(startingSide: Int, budgetBytes: Long, visibleCost: (Int) -> Long): Int {
        var side = startingSide.coerceIn(MIN_TILE_SIDE, TILE_SIDE)
        while (side > MIN_TILE_SIDE && visibleCost(side) > budgetBytes) {
            side = (side / 2).coerceAtLeast(MIN_TILE_SIDE)
        }
        return side
    }

    // Inputs are in the displayed page's local, unzoomed coordinate space.
    fun cells(
        pageWidth: Float, pageHeight: Float, zoom: Float, viewport: RasterWindow,
        side: Int = TILE_SIDE
    ): List<RasterCell> {
        require(side in MIN_TILE_SIDE..TILE_SIDE)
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
        for (row in y0 / side..(y1 - 1) / side) {
            for (col in x0 / side..(x1 - 1) / side) {
                val x = col * side
                val y = row * side
                cells += RasterCell(x, y, min(side, pw - x), min(side, ph - y))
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
