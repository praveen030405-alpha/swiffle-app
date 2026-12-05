package com.swiffle.app.ui.canvas

import android.content.Context
import android.graphics.Point
import android.graphics.RectF
import android.graphics.pdf.LoadParams
import android.graphics.pdf.PdfRenderer
import android.graphics.pdf.models.selection.SelectionBoundary
import android.net.Uri
import android.os.Build
import androidx.annotation.RequiresApi
import java.io.IOException
import kotlin.math.roundToInt

internal data class PdfAndroidWord(val text: String, val bounds: List<RectF>)

internal fun readAndroidPdfWord(
    context: Context, uri: Uri, password: String?, page: Int,
    x: Float, y: Float, width: Float, height: Float,
): PdfAndroidWord? {
    if (Build.VERSION.SDK_INT < 35 || !x.isFinite() || !y.isFinite() || width <= 0f || height <= 0f) return null
    return readPlatformWord(context, uri, password, page, x, y, width, height)
}

@RequiresApi(35)
private fun readPlatformWord(
    context: Context, uri: Uri, password: String?, page: Int,
    x: Float, y: Float, width: Float, height: Float,
): PdfAndroidWord? {
    // Deliberately open a separate reader off the UI thread; selection must
    // not wait on tile rendering or hold its lock.
    val descriptor = openPdfDescriptorSafely(context, uri)?.first ?: return null
    val renderer = try {
        if (password.isNullOrEmpty()) PdfRenderer(descriptor)
        else PdfRenderer(descriptor, LoadParams.Builder().setPassword(password).build())
    } catch (_: Exception) {
        runCatching { descriptor.close() }
        return null
    }
    try {
        return renderer.use {
            if (page !in 1..it.pageCount) return null
            it.openPage(page - 1).use { p ->
                val sx = p.width / width
                val sy = p.height / height
                if (!sx.isFinite() || !sy.isFinite() || sx <= 0f || sy <= 0f) return null
                val point = SelectionBoundary(Point((x * sx).roundToInt(), (y * sy).roundToInt()))
                val selected = p.selectContent(point, point)?.selectedTextContents.orEmpty()
                val text = selected.joinToString(" ") { part -> part.text }.trim()
                val bounds = selected.flatMap { part -> part.bounds }
                    .filter { b -> b.width() > 0f && b.height() > 0f }
                    .map { b -> RectF(b.left / sx, b.top / sy, b.right / sx, b.bottom / sy) }
                // Platform selection can find a nearest word in a margin.
                // Preserve the reader's rule that a press must hit actual text.
                if (text.isEmpty() || bounds.none { rect ->
                        val slop = (rect.height() * .22f).coerceIn(1.5f, 5f)
                        x in (rect.left - slop)..(rect.right + slop) &&
                            y in (rect.top - slop)..(rect.bottom + slop)
                    }) null else PdfAndroidWord(text, bounds)
            }
        }
    } catch (_: IOException) {
        return null
    } catch (_: RuntimeException) {
        return null
    }
}

internal fun SelectionController.applyAndroidPdfWord(
    page: Int, model: PageTextModel, word: PdfAndroidWord,
): Boolean {
    // Only bridge indices once the Android result agrees with the PDF's
    // visible glyphs. A transformed/ambiguous page can use the geometry fallback.
    val span = model.lines.firstNotNullOfOrNull { line ->
        val matches = (line.glyphStart..line.glyphEnd).filter { i ->
            val glyph = model.glyphs[i]
            val cx = (glyph.left + glyph.right) * .5f
            val cy = (glyph.top + glyph.bottom) * .5f
            word.bounds.any { it.contains(cx, cy) }
        }
        val first = matches.firstOrNull() ?: return@firstNotNullOfOrNull null
        val last = matches.last()
        val a = Endpoint(page - 1, line.lineIndex, first - line.glyphStart)
        val b = Endpoint(page - 1, line.lineIndex, last - line.glyphStart)
        if (model.getSelectedText(a, b).trim() == word.text) a to b else null
    } ?: return false
    setSelection(page, model, span.first, span.second)
    return true
}
