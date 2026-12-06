package com.swiffle.app.ui.convert

import android.graphics.Bitmap
import kotlin.math.roundToInt

internal enum class ScanFilter(val label: String, val description: String) {
    ORIGINAL("Original color", "Keep the captured colors."),
    AUTO_COLOR("Auto color", "Balance shadows and bright areas while preserving color."),
    LIGHT_TEXT("Light text", "Make faint print and pencil marks easier to read."),
    GRAYSCALE("Grayscale", "Remove color without increasing contrast."),
    WHITEBOARD("Whiteboard", "Brighten the background and strengthen dark strokes."),
}

internal enum class ScanSize(val label: String, val detail: String, val maxEdge: Int, val maxPixels: Int) {
    DETAIL("Keep detail", "Keep the full photo if unedited; edited pages use up to 3,200 px.", 3200, 8_000_000),
    BALANCED("Balanced", "Up to 2,400 px on the longest side.", 2400, 5_760_000),
    COMPACT("Compact", "Up to 1,600 px on the longest side.", 1600, 2_560_000),
}

/** Operates on the corrected image so the surrounding desk does not affect the tonal range. */
internal fun applyScanFilter(bitmap: Bitmap, filter: ScanFilter, checkCancellation: () -> Unit = {}) {
    if (filter == ScanFilter.ORIGINAL) return
    val width = bitmap.width
    val height = bitmap.height
    val row = IntArray(width)
    val histogram = IntArray(256)
    fun luma(pixel: Int): Int =
        (54 * (pixel ushr 16 and 255) + 183 * (pixel ushr 8 and 255) + 19 * (pixel and 255)) ushr 8
    if (filter != ScanFilter.GRAYSCALE) {
        val stride = (maxOf(width, height) / 100).coerceAtLeast(1)
        for (y in 0 until height step stride) {
            checkCancellation()
            bitmap.getPixels(row, 0, width, 0, y, width, 1)
            for (x in 0 until width step stride) histogram[luma(row[x])]++
        }
    }
    val entries = histogram.sum()
    fun percentile(fraction: Float): Int {
        val rank = (entries * fraction).toInt().coerceAtLeast(1)
        var count = 0
        for (i in histogram.indices) {
            count += histogram[i]
            if (count >= rank) return i
        }
        return 255
    }
    val black = percentile(.04f).coerceIn(8, 90)
    val paper = percentile(.86f).coerceIn(148, 245)
    val curve = IntArray(256) { y ->
        when (filter) {
            ScanFilter.ORIGINAL, ScanFilter.GRAYSCALE -> y
            ScanFilter.AUTO_COLOR -> (y + (((y - black) * 236f / (paper - black) + 12f) - y) * .58f)
                .roundToInt().coerceIn(0, 255)
            ScanFilter.LIGHT_TEXT -> ((y - (paper - 74)).coerceIn(0, 74) * 255f / 74f).roundToInt()
            ScanFilter.WHITEBOARD -> ((y - (paper - 106)).coerceIn(0, 106) * 255f / 106f).roundToInt()
        }
    }
    for (y in 0 until height) {
        if (y % 24 == 0) checkCancellation()
        bitmap.getPixels(row, 0, width, 0, y, width, 1)
        for (x in row.indices) {
            val pixel = row[x]
            val original = luma(pixel)
            val mapped = curve[original]
            val delta = mapped - original
            row[x] = if (filter == ScanFilter.AUTO_COLOR) {
                val r = ((pixel ushr 16 and 255) + delta).coerceIn(0, 255)
                val g = ((pixel ushr 8 and 255) + delta).coerceIn(0, 255)
                val b = ((pixel and 255) + delta).coerceIn(0, 255)
                (pixel and 0xff000000.toInt()) or (r shl 16) or (g shl 8) or b
            } else {
                (pixel and 0xff000000.toInt()) or (mapped shl 16) or (mapped shl 8) or mapped
            }
        }
        bitmap.setPixels(row, 0, width, 0, y, width, 1)
    }
}
