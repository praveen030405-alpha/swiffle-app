package com.swiffle.app.ui.canvas

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import kotlin.math.min

internal data class SearchBand(val left: Float, val top: Float, val right: Float, val bottom: Float) {
    val centerX: Float get() = (left + right) * .5f
    val centerY: Float get() = (top + bottom) * .5f
}

/** Native search supplies x and the lower Y edge in top-down PDF points. Undo the
 * current smart crop and use the same uniform fit/letterbox as the page raster. */
internal fun pdfSearchBand(
    rect: CharRect, pagePointsWidth: Float, pagePointsHeight: Float,
    displayedWidth: Float, displayedHeight: Float, crop: PageCrop,
    rasterWidth: Float = pagePointsWidth, rasterHeight: Float = pagePointsHeight,
): SearchBand? {
    if (!rect.x.isFinite() || !rect.y.isFinite() || !rect.w.isFinite() || !rect.h.isFinite() ||
        rect.w <= 0f || rect.h <= 0f || pagePointsWidth <= 0f || pagePointsHeight <= 0f ||
        displayedWidth <= 0f || displayedHeight <= 0f || rasterWidth <= 0f || rasterHeight <= 0f || crop.width <= 0f || crop.height <= 0f
    ) return null
    // The renderer rounds the bitmap dimensions to whole pixels. Use its
    // actual aspect ratio when available, including the letterbox that it draws.
    val sx = rasterWidth / pagePointsWidth
    val sy = rasterHeight / pagePointsHeight
    val cropLeft = crop.left * rasterWidth
    val cropTop = crop.top * rasterHeight
    val cropWidth = crop.width * rasterWidth
    val cropHeight = crop.height * rasterHeight
    val fit = min(displayedWidth / cropWidth, displayedHeight / cropHeight)
    val x = (displayedWidth - cropWidth * fit) * .5f
    val y = (displayedHeight - cropHeight * fit) * .5f
    val left = (rect.x * sx - cropLeft).coerceIn(0f, cropWidth) * fit + x
    val right = ((rect.x + rect.w) * sx - cropLeft).coerceIn(0f, cropWidth) * fit + x
    val top = ((rect.y - rect.h) * sy - cropTop).coerceIn(0f, cropHeight) * fit + y
    val bottom = (rect.y * sy - cropTop).coerceIn(0f, cropHeight) * fit + y
    if (!left.isFinite() || !right.isFinite() || !top.isFinite() || !bottom.isFinite() ||
        right <= left || bottom <= top) return null
    return SearchBand(left, top, right, bottom)
}

/** First the active page, then visible neighbors, then one forward pass.
 * Only the viewport priority set is materialized, not the whole page list. */
internal fun pdfFindPageOrder(pageCount: Int, currentPage: Int, visiblePages: List<Int>): Sequence<Int> = sequence {
    if (pageCount < 1) return@sequence
    val anchor = currentPage.coerceIn(1, pageCount)
    val visible = linkedSetOf(anchor)
    visible.addAll(visiblePages.filter { it in 1..pageCount }.sortedBy { kotlin.math.abs(it - anchor) })
    yieldAll(visible)
    for (offset in 1 until pageCount) {
        val page = ((anchor - 1L + offset) % pageCount).toInt() + 1
        if (page !in visible) yield(page)
    }
}

/** Match bounds are in canonical page points; the snapshot uses 0..1 so the
 * viewport remains meaningful when a search provider supplies page dimensions. */
internal fun List<PdfFindMatch>.prioritizeWithinViewport(viewport: Rect?): List<PdfFindMatch> {
    if (viewport == null || size < 2) return this
    fun intersects(match: PdfFindMatch): Boolean = match.bounds.any { band ->
        band.x / match.pageWidth < viewport.right && (band.x + band.w) / match.pageWidth > viewport.left &&
            (band.y - band.h) / match.pageHeight < viewport.bottom && band.y / match.pageHeight > viewport.top
    }
    val (inView, rest) = partition(::intersects)
    return if (inView.isEmpty() || rest.isEmpty()) this else inView + rest
}

/** Returns no movement for an already-visible result. For an oversized match
 * use its first band as the anchor rather than trying to fit by changing zoom. */
internal fun pdfFindRevealDelta(
    start: Float, end: Float, firstBandCenter: Float, viewportStart: Float, viewportEnd: Float,
): Float {
    if (viewportEnd <= viewportStart || (start >= viewportStart && end <= viewportEnd)) return 0f
    val center = if (end - start > viewportEnd - viewportStart) firstBandCenter else (start + end) * .5f
    return (viewportStart + viewportEnd) * .5f - center
}

/**
 * Keep a fitting page centered. At larger zoom levels, center all visible lines of the active
 * match when possible, falling back to the first line of a match larger than the reading area.
 */
internal fun pdfFindCenterDelta(
    pageStart: Float, pageEnd: Float, matchStart: Float?, matchEnd: Float?, firstBandCenter: Float?,
    viewportStart: Float, viewportEnd: Float,
): Float {
    val viewportSize = viewportEnd - viewportStart
    if (viewportSize <= 0f || pageEnd <= pageStart) return 0f
    val anchor = when {
        pageEnd - pageStart <= viewportSize -> (pageStart + pageEnd) * .5f
        matchStart == null || matchEnd == null -> pageStart + viewportSize * .5f
        matchEnd - matchStart <= viewportSize -> (matchStart + matchEnd) * .5f
        else -> firstBandCenter ?: matchStart
    }
    return (viewportStart + viewportEnd) * .5f - anchor
}

internal val PdfFindOtherColor = Color(0xFFFFEC64)
internal val PdfFindActiveColor = Color(0xFFFFAA40)

internal fun DrawScope.drawPdfSearchBand(
    band: SearchBand, pageLeft: Float, pageTop: Float, active: Boolean,
) {
    // Find marks are flat and confined to the text line; Multiply preserves
    // ink edges instead of covering them with a translucent foreground.
    drawRect(
        color = if (active) PdfFindActiveColor else PdfFindOtherColor,
        topLeft = Offset(pageLeft + band.left, pageTop + band.top),
        size = Size(band.right - band.left, band.bottom - band.top),
        blendMode = BlendMode.Multiply,
    )
}
