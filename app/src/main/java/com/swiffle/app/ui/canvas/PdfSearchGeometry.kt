package com.swiffle.app.ui.canvas

import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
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

internal fun DrawScope.drawPdfSearchBand(
    band: SearchBand, pageLeft: Float, pageTop: Float, zoom: Float, active: Boolean,
) {
    val start = Offset(pageLeft + band.left, pageTop + band.top)
    val size = Size(band.right - band.left, band.bottom - band.top)
    val pixel = 1f / zoom.coerceAtLeast(.5f)
    val radius = CornerRadius(min(3f * pixel, size.height * .25f))
    drawRoundRect(
        color = if (active) Color(0x58FFBA26) else Color(0x3DFFD84D),
        topLeft = start, size = size, cornerRadius = radius, blendMode = BlendMode.Multiply,
    )
    if (active) {
        drawRoundRect(
            color = Color(0xFFD18400), topLeft = start, size = size,
            cornerRadius = radius, style = Stroke(width = 1.6f * pixel),
        )
    }
}
