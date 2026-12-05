package com.swiffle.app.ui.canvas

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import kotlin.math.min

/** Exact page-local coordinates used by the portrait bitmap draw path. */
internal data class PdfSelectionProjection(
    val origin: Offset,
    val scaleX: Float,
    val scaleY: Float,
    val visible: Rect,
) {
    fun toScreen(point: Offset): Offset = Offset(origin.x + point.x * scaleX, origin.y + point.y * scaleY)

    fun toPdf(touch: Offset): Offset = Offset(
        (touch.x - origin.x) / scaleX, (touch.y - origin.y) / scaleY,
    )
}

internal fun pdfSelectionProjection(
    pageOrigin: Offset,
    width: Float, height: Float,
    pointsWidth: Float, pointsHeight: Float,
    crop: PageCrop,
): PdfSelectionProjection? {
    if (width <= 0f || height <= 0f || pointsWidth <= 0f || pointsHeight <= 0f) return null
    val cropped = crop.width < .99f || crop.height < .99f || crop.left > .01f || crop.top > .01f
    if (!cropped) return PdfSelectionProjection(
        pageOrigin, width / pointsWidth, height / pointsHeight,
        Rect(pageOrigin.x, pageOrigin.y, pageOrigin.x + width, pageOrigin.y + height),
    )
    val cropWidth = crop.width * pointsWidth
    val cropHeight = crop.height * pointsHeight
    if (cropWidth <= 0f || cropHeight <= 0f) return null
    val fit = min(width / cropWidth, height / cropHeight)
    val x = pageOrigin.x + (width - cropWidth * fit) * .5f
    val y = pageOrigin.y + (height - cropHeight * fit) * .5f
    return PdfSelectionProjection(
        Offset(x - crop.left * pointsWidth * fit, y - crop.top * pointsHeight * fit), fit, fit,
        Rect(x, y, x + cropWidth * fit, y + cropHeight * fit),
    )
}
