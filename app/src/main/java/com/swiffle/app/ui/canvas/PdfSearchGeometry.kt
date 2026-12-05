package com.swiffle.app.ui.canvas

import androidx.compose.ui.geometry.Offset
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
): SearchBand? {
    if (!rect.x.isFinite() || !rect.y.isFinite() || !rect.w.isFinite() || !rect.h.isFinite() ||
        rect.w <= 0f || rect.h <= 0f || pagePointsWidth <= 0f || pagePointsHeight <= 0f ||
        displayedWidth <= 0f || displayedHeight <= 0f || crop.width <= 0f || crop.height <= 0f
    ) return null
    val cropLeft = crop.left * pagePointsWidth
    val cropTop = crop.top * pagePointsHeight
    val cropWidth = crop.width * pagePointsWidth
    val cropHeight = crop.height * pagePointsHeight
    val fit = min(displayedWidth / cropWidth, displayedHeight / cropHeight)
    val x = (displayedWidth - cropWidth * fit) * .5f
    val y = (displayedHeight - cropHeight * fit) * .5f
    val left = (rect.x - cropLeft).coerceIn(0f, cropWidth) * fit + x
    val right = (rect.x + rect.w - cropLeft).coerceIn(0f, cropWidth) * fit + x
    val top = (rect.y - rect.h - cropTop).coerceIn(0f, cropHeight) * fit + y
    val bottom = (rect.y - cropTop).coerceIn(0f, cropHeight) * fit + y
    if (!left.isFinite() || !right.isFinite() || !top.isFinite() || !bottom.isFinite() ||
        right <= left || bottom <= top) return null
    return SearchBand(left, top, right, bottom)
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
