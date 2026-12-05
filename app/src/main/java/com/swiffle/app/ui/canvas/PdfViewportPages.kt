package com.swiffle.app.ui.canvas

/** Indices are zero-based internally; [currentPage] is the 1-based number shown to readers. */
internal data class PdfViewportPages(
    val visiblePages: List<Int>,
    val strictlyVisiblePages: List<Int>,
    val predictedPages: List<Int>,
    val currentPage: Int,
)

/** Converts the reader's signed Y translation into a physical document scroll fraction. */
internal fun pdfReaderScrollProgress(offsetY: Float, maxScroll: Float): Float =
    if (!offsetY.isFinite() || !maxScroll.isFinite() || maxScroll <= 0f) 0f
    else (-offsetY / maxScroll).coerceIn(0f, 1f)

internal fun pdfReaderOffsetAtScrollProgress(progress: Float, maxScroll: Float): Float =
    if (!progress.isFinite() || !maxScroll.isFinite() || maxScroll <= 0f) 0f
    else -maxScroll * progress.coerceIn(0f, 1f)

internal fun pdfPageAtScrollProgress(
    progress: Float,
    maxScroll: Float,
    viewportHeight: Float,
    zoom: Float,
    tops: FloatArray,
    heights: FloatArray,
): Int {
    val count = minOf(tops.size, heights.size)
    if (count <= 1 || !progress.isFinite() || progress <= 0f) return 1
    if (progress >= 1f) return count
    if (!maxScroll.isFinite() || maxScroll <= 0f || !zoom.isFinite() || zoom <= 0f) {
        return ((count - 1) * progress + .5f).toInt() + 1
    }
    val focal = (pdfViewportFocalY(viewportHeight) + maxScroll * progress) / zoom
    return nearestPdfPageIndex(tops, heights, count, focal) + 1
}

internal fun pdfViewportFocalY(viewportHeight: Float): Float = viewportHeight * .35f

private fun nearestPdfPageIndex(tops: FloatArray, heights: FloatArray, count: Int, focal: Float): Int {
    fun centre(i: Int): Float = tops[i] + heights[i] * 0.5f
    val next = firstPageIndex(count) { centre(it) >= focal }
    val closest = when {
        next < 1 -> 0
        next >= count -> count - 1
        focal - centre(next - 1) <= centre(next) - focal -> next - 1
        else -> next
    }
    // Preserve the earlier index when very distant coordinates have equal centres.
    return firstPageIndex(count) { centre(it) >= centre(closest) }
}

/**
 * Page tops, bottoms and centres increase because the layout stacks all positive-height
 * pages without overlap. Look up the two visible bounds instead of scanning the whole
 * document on every movement. Raster sizing and draw order of the existing buffer remain unchanged.
 */
internal fun pdfViewportPages(
    tops: FloatArray,
    heights: FloatArray,
    viewTop: Float,
    viewBottom: Float,
    bufferTop: Float,
    bufferBottom: Float,
    focal: Float,
): PdfViewportPages {
    val count = minOf(tops.size, heights.size)
    if (count == 0) return PdfViewportPages(emptyList(), emptyList(), emptyList(), 1)
    fun intersecting(top: Float, bottom: Float): IntRange {
        val first = firstPageIndex(count) { i -> tops[i] + heights[i] >= top }
        val after = firstPageIndex(count) { i -> tops[i] > bottom }
        return first until after
    }

    val best = nearestPdfPageIndex(tops, heights, count, focal)
    val strictRange = intersecting(viewTop, viewBottom)
    val actual = if (strictRange.isEmpty()) listOf(best) else strictRange.toList()
    val buffer = intersecting(bufferTop, bufferBottom)
    val priority = buildList {
        addAll(buffer)
        for (index in actual) if (index !in buffer) add(index)
    }.sortedWith(compareBy<Int> { kotlin.math.abs(it - best) }.thenBy { it })
    val predicted = buildList {
        if (best > 0) add(best - 1)
        if (best < count - 1) add(best + 1)
    }
    return PdfViewportPages(priority, actual, predicted, best + 1)
}

private inline fun firstPageIndex(count: Int, predicate: (Int) -> Boolean): Int {
    var low = 0
    var high = count
    while (low < high) {
        val mid = low + (high - low) / 2
        if (predicate(mid)) high = mid else low = mid + 1
    }
    return low
}
