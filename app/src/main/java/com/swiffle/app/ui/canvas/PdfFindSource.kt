package com.swiffle.app.ui.canvas

import android.content.Context
import android.graphics.pdf.LoadParams
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.Build
import androidx.annotation.RequiresApi
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.io.MemoryUsageSetting
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.text.PDFTextStripper
import com.tom_roush.pdfbox.text.TextPosition
import java.io.Closeable
import java.io.File
import java.io.IOException
import java.io.Writer
import java.text.Normalizer
import java.util.Locale
import kotlin.math.hypot

/** All bounds use displayed page points, top down, with CharRect.y at the lower edge. */
internal data class PdfFindMatch(
    val page: Int,
    val pageWidth: Float,
    val pageHeight: Float,
    val bounds: List<CharRect>,
)

internal interface PdfFindSource : Closeable {
    fun find(page: Int, query: String): List<PdfFindMatch>
    fun hasUsableText(page: Int): Boolean = true
}

internal fun openPdfFindSource(
    context: Context, uri: Uri, password: String?, preferPlatform: Boolean = true,
): PdfFindSource? {
    if (preferPlatform && Build.VERSION.SDK_INT >= 35) {
        val platform = openPlatformFind(context, uri, password)
        if (platform != null) return object : PdfFindSource {
            private var compatibility: PdfFindSource? = null
            private var useCompatibility = false
            override fun find(page: Int, query: String): List<PdfFindMatch> {
                if (!useCompatibility) {
                    try { return platform.find(page, query) }
                    catch (error: RuntimeException) {
                        compatibility = openCompatFind(context, uri, password) ?: throw error
                        useCompatibility = true
                    }
                }
                return compatibility?.find(page, query).orEmpty()
            }
            override fun hasUsableText(page: Int): Boolean = if (useCompatibility) {
                compatibility?.hasUsableText(page) ?: false
            } else platform.hasUsableText(page)
            override fun close() {
                try { platform.close() } finally { compatibility?.close() }
            }
        }
    }
    return openCompatFind(context, uri, password)
}

@RequiresApi(35)
internal fun openPlatformFind(context: Context, uri: Uri, password: String?): PdfFindSource? {
    val descriptor = openPdfDescriptorSafely(context, uri)?.first ?: return null
    val renderer = try {
        if (password.isNullOrEmpty()) PdfRenderer(descriptor)
        else PdfRenderer(descriptor, LoadParams.Builder().setPassword(password).build())
    } catch (_: Exception) {
        try { descriptor.close() } catch (_: IOException) {}
        return null
    }
    // Separate descriptor: a page search doesn't take the visible reader's tile lock.
    return object : PdfFindSource {
        override fun find(page: Int, query: String): List<PdfFindMatch> {
            if (page !in 1..renderer.pageCount) return emptyList()
            return renderer.openPage(page - 1).use { rendered ->
                rendered.searchText(query).mapNotNull { match ->
                    val bands = match.bounds.mapNotNull { rect ->
                        val w = rect.width()
                        val h = rect.height()
                        if (rect.left.isFinite() && rect.bottom.isFinite() && w.isFinite() && h.isFinite() && w > 0f && h > 0f) {
                            CharRect("", rect.left, rect.bottom, w, h)
                        } else null
                    }
                    if (bands.isEmpty()) null
                    else PdfFindMatch(page, rendered.width.toFloat(), rendered.height.toFloat(), bands)
                }
            }
        }
        override fun hasUsableText(page: Int): Boolean {
            if (page !in 1..renderer.pageCount) return false
            return renderer.openPage(page - 1).use { rendered ->
                rendered.textContents.asSequence().flatMap { it.text.asSequence() }.count { it.isLetterOrDigit() } >= 8
            }
        }
        override fun close() = renderer.close()
    }
}

private fun openCompatFind(context: Context, uri: Uri, password: String?): PdfFindSource? {
    val key = uri.hashCode().toUInt()
    val local = listOfNotNull(
        File(context.filesDir, "recent_vault/vault_$key.pdf"),
        uri.path?.takeIf { uri.scheme == "file" }?.let(::File),
        File(context.cacheDir, "swiffle_doc_$key.pdf"),
    ).firstOrNull { it.isFile && it.length() > 0 }
    val scratch = MemoryUsageSetting.setupTempFileOnly(96L * 1024 * 1024).setTempDir(context.cacheDir)
    val doc = try {
        PDFBoxResourceLoader.init(context.applicationContext)
        if (local != null) PDDocument.load(local, password.orEmpty(), scratch)
        else context.contentResolver.openInputStream(uri)?.use { PDDocument.load(it, password.orEmpty(), scratch) }
    } catch (_: IOException) { null } catch (_: RuntimeException) { null } ?: return null
    return object : PdfFindSource {
        private var lastPage = 0
        private var index: FindGlyphStripper? = null
        private fun load(page: Int): FindGlyphStripper? {
            if (page == lastPage) return index
            if (page !in 1..doc.numberOfPages) return null
            val pageObject = doc.getPage(page - 1)
            val crop = pageObject.cropBox
            return FindGlyphStripper(page, crop.width, crop.height, pageObject.rotation).also {
                it.writeText(doc, SinkWriter)
                lastPage = page
                index = it
            }
        }
        override fun find(page: Int, query: String): List<PdfFindMatch> = load(page)?.find(query).orEmpty()
        override fun hasUsableText(page: Int) = load(page)?.hasUsableText() ?: false
        override fun close() = doc.close()
    }
}

private object SinkWriter : Writer() {
    override fun write(cbuf: CharArray, off: Int, len: Int) {}
    override fun flush() {}
    override fun close() {}
}

private class FindGlyphStripper(
    private val page: Int,
    private val width: Float,
    private val height: Float,
    rotation: Int,
) : PDFTextStripper() {
    private data class Glyph(val line: Int, val box: CharRect?)
    private val rotation = ((rotation % 360) + 360) % 360
    private val pageWidth = if (this.rotation == 90 || this.rotation == 270) height else width
    private val pageHeight = if (this.rotation == 90 || this.rotation == 270) width else height
    private val text = StringBuilder()
    private val glyphs = ArrayList<Glyph?>()
    private var line = 0
    private var positions = 0

    init {
        startPage = page
        endPage = page
        sortByPosition = true
    }

    override fun processTextPosition(text: TextPosition) {
        if (++positions <= 50_000) super.processTextPosition(text)
    }

    private fun separator() {
        if (text.isNotEmpty() && text.last() != ' ') {
            text.append(' ')
            glyphs.add(null)
        }
    }

    override fun writeWordSeparator() = separator()
    override fun writeLineSeparator() { separator(); line++ }
    override fun writeParagraphSeparator() { separator(); line++ }

    override fun writeString(text: String, textPositions: List<TextPosition>) {
        for (position in textPositions) {
            val value = normalizeFindText(position.unicode.orEmpty())
            if (value.isEmpty()) continue
            val glyph = Glyph(line, glyphBox(position))
            for (char in value) {
                if (char == ' ') separator() else {
                    this.text.append(char)
                    glyphs.add(glyph)
                }
            }
        }
    }

    // Text matrix origin is crop-relative. Advance plus ascent/descent is mapped
    // through the actual text direction, then the page's display rotation.
    private fun glyphBox(position: TextPosition): CharRect? {
        val matrix = position.textMatrix
        val advance = position.widthDirAdj
        val rise = maxOf(position.heightDir, matrix.scalingFactorY * .70f)
        val bx = matrix.scaleX
        val by = matrix.shearY
        val length = hypot(bx, by)
        if (!advance.isFinite() || advance <= 0f || !rise.isFinite() || rise <= 0f || length <= 0f || !length.isFinite()) return null
        val ux = bx / length
        val uy = by / length
        // Include descenders while leaving surrounding text and margins untouched.
        var x0 = Float.POSITIVE_INFINITY
        var y0 = Float.POSITIVE_INFINITY
        var x1 = Float.NEGATIVE_INFINITY
        var y1 = Float.NEGATIVE_INFINITY
        for (along in floatArrayOf(0f, advance)) for (up in floatArrayOf(-rise * .22f, rise)) {
            val x = matrix.translateX + ux * along - uy * up
            val y = height - (matrix.translateY + uy * along + ux * up)
            val dx = when (rotation) { 90 -> height - y; 180 -> width - x; 270 -> y; else -> x }
            val dy = when (rotation) { 90 -> x; 180 -> height - y; 270 -> width - x; else -> y }
            if (!dx.isFinite() || !dy.isFinite()) return null
            x0 = minOf(x0, dx); x1 = maxOf(x1, dx)
            y0 = minOf(y0, dy); y1 = maxOf(y1, dy)
        }
        x0 = x0.coerceIn(0f, pageWidth); x1 = x1.coerceIn(0f, pageWidth)
        y0 = y0.coerceIn(0f, pageHeight); y1 = y1.coerceIn(0f, pageHeight)
        return CharRect("", x0, y1, x1 - x0, y1 - y0).takeIf { it.w > 0f && it.h > 0f }
    }

    fun hasUsableText(): Boolean = text.count { it.isLetterOrDigit() } >= 8

    fun find(query: String): List<PdfFindMatch> {
        val needle = normalizeFindText(query).trim()
        if (needle.isEmpty()) return emptyList()
        val haystack = text.toString()
        return buildList {
            var start = haystack.indexOf(needle)
            while (start >= 0 && size < 1_000) {
                val bands = LinkedHashMap<Int, CharRect>()
                for (i in start until start + needle.length) {
                    val glyph = glyphs[i] ?: continue
                    val rect = glyph.box ?: continue
                    val current = bands[glyph.line]
                    bands[glyph.line] = if (current == null) rect else {
                        val left = minOf(current.x, rect.x)
                        val top = minOf(current.y - current.h, rect.y - rect.h)
                        val bottom = maxOf(current.y, rect.y)
                        CharRect("", left, bottom, maxOf(current.x + current.w, rect.x + rect.w) - left, bottom - top)
                    }
                }
                if (bands.isNotEmpty()) add(PdfFindMatch(page, pageWidth, pageHeight, bands.values.toList()))
                start = haystack.indexOf(needle, start + needle.length)
            }
        }
    }
}

private val findWhitespace = Regex("[\\s\\p{Z}]+")
internal fun normalizeFindText(value: String): String =
    Normalizer.normalize(value, Normalizer.Form.NFKC).lowercase(Locale.ROOT).replace(findWhitespace, " ")
