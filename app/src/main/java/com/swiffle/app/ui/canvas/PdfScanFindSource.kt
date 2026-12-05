package com.swiffle.app.ui.canvas

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.pdf.LoadParams
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.Build
import android.util.LruCache
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import java.io.Closeable
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import kotlin.coroutines.coroutineContext
import kotlin.math.roundToInt
import kotlin.math.sqrt

// Across cancelled/restarted searches, at most one raster and recognizer task
// remain alive. Cached entries are text geometry, not photos or rendered pages.
private val scanFindRasterMutex = Mutex()

internal class PdfScanFindCache : LruCache<Int, PdfScannedPage>(6 * 1024 * 1024) {
    override fun sizeOf(key: Int, value: PdfScannedPage): Int =
        512 + value.blocks.sumOf { 32 + it.text.length * 6 + it.glyphs.count { glyph -> glyph != null } * 55 }
}

internal data class ScannedGlyph(val line: Int, val rect: CharRect)
internal data class ScannedBlock(val text: String, val glyphs: List<ScannedGlyph?>)
internal data class PdfScannedPage(val width: Float, val height: Float, val blocks: List<ScannedBlock>) {
    fun find(page: Int, query: String): List<PdfFindMatch> {
        val needle = normalizeFindText(query).trim()
        if (needle.isEmpty()) return emptyList()
        return buildList {
            for (block in blocks) {
                var index = block.text.indexOf(needle)
                while (index >= 0 && size < 1_000) {
                    val lines = LinkedHashMap<Int, CharRect>()
                    for (i in index until index + needle.length) {
                        val glyph = block.glyphs.getOrNull(i) ?: continue
                        val r = glyph.rect
                        val previous = lines[glyph.line]
                        lines[glyph.line] = if (previous == null) r else {
                            val left = minOf(previous.x, r.x)
                            val right = maxOf(previous.x + previous.w, r.x + r.w)
                            val bottom = maxOf(previous.y, r.y)
                            val top = minOf(previous.y - previous.h, r.y - r.h)
                            CharRect("", left, bottom, right - left, bottom - top)
                        }
                    }
                    if (lines.isNotEmpty()) add(PdfFindMatch(page, width, height, lines.values.toList()))
                    index = block.text.indexOf(needle, index + needle.length)
                }
            }
        }
    }
}

/** A borrowed full-page raster already drawn by the reader, not a screenshot
 * containing UI or a cropped tile. Published reader pages are not recycled
 * when evicted; this strong reference keeps the pixels alive through ML Kit. */
internal data class PdfFindReaderRaster(val bitmap: Bitmap, val pageWidth: Float, val pageHeight: Float) {
    fun canRecognize(): Boolean = !bitmap.isRecycled && bitmap.config == Bitmap.Config.ARGB_8888 &&
        pageWidth > 0f && pageHeight > 0f && maxOf(bitmap.width, bitmap.height) >= 1_400 &&
        bitmap.width.toLong() * bitmap.height <= 4_800_000L
}

internal class PdfScanFindSource private constructor(
    private val renderer: PdfRenderer,
    private val cache: PdfScanFindCache,
) : Closeable {
    private val recognizer by lazy { TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS) }
    private var started = false

    suspend fun find(page: Int, query: String, rendered: PdfFindReaderRaster? = null): List<PdfFindMatch> {
        cache.get(page)?.let { return it.find(page, query) }
        return scanFindRasterMutex.withLock {
            coroutineContext.ensureActive()
            cache.get(page)?.let { return@withLock it.find(page, query) }
            val indexed = indexPage(page, rendered)
            cache.put(page, indexed)
            coroutineContext.ensureActive()
            indexed.find(page, query)
        }
    }

    @Suppress("NewApi")
    private suspend fun indexPage(page: Int, rendered: PdfFindReaderRaster?): PdfScannedPage {
        val borrowed = rendered?.takeIf { it.canRecognize() }
        val (bitmap, pageSize) = if (borrowed != null) {
            borrowed.bitmap to (borrowed.pageWidth to borrowed.pageHeight)
        } else renderer.openPage(page - 1).use { source ->
            val w = source.width
            val h = source.height
            val scale = minOf(3.5f, 2600f / maxOf(w, h), sqrt(3_800_000f / (w.toFloat() * h)))
            val width = (w * scale).roundToInt().coerceAtLeast(1)
            val height = (h * scale).roundToInt().coerceAtLeast(1)
            val image = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
            try {
                image.eraseColor(Color.WHITE)
                val matrix = Matrix().apply { setScale(width.toFloat() / w, height.toFloat() / h) }
                source.render(image, null, matrix, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                image to (w.toFloat() to h.toFloat())
            } catch (failure: Throwable) {
                image.recycle()
                throw failure
            }
        }
        try {
            coroutineContext.ensureActive()
            started = true
            // Hold the raster until ML Kit finishes, even if the query is superseded.
            // The serial mutex limits that non-interruptible work to one page.
            val recognised = withContext(NonCancellable) {
                recognizer.process(InputImage.fromBitmap(bitmap, 0)).await()
            }
            val (w, h) = pageSize
            val xScale = w / bitmap.width
            val yScale = h / bitmap.height
            val blocks = recognised.textBlocks.sortedWith(compareBy({ it.boundingBox?.top ?: 0 },
                { it.boundingBox?.left ?: 0 })).mapNotNull { block ->
                val value = StringBuilder()
                val glyphs = ArrayList<ScannedGlyph?>()
                fun separator() {
                    if (value.isNotEmpty() && value.last() != ' ') {
                        value.append(' ')
                        glyphs.add(null)
                    }
                }
                fun append(text: String, line: Int, box: android.graphics.Rect?) {
                    val rect = box?.takeIf { it.width() > 0 && it.height() > 0 }?.let {
                        ScannedGlyph(line, CharRect("", it.left * xScale, it.bottom * yScale, it.width() * xScale, it.height() * yScale))
                    }
                    for (char in normalizeFindText(text)) {
                        if (char == ' ') separator() else {
                            value.append(char)
                            glyphs.add(rect)
                        }
                    }
                }
                block.lines.forEachIndexed { lineIndex, line ->
                    separator()
                    line.elements.forEachIndexed { word, element ->
                        if (word > 0) separator()
                        val symbols = element.symbols
                        if (symbols.isNotEmpty() && normalizeFindText(symbols.joinToString("") { it.text }) ==
                            normalizeFindText(element.text)
                        ) {
                            symbols.forEach { symbol -> append(symbol.text, lineIndex, symbol.boundingBox ?: element.boundingBox) }
                        } else {
                            // Some models only report word boxes. Never fabricate
                            // character precision by dividing that rectangle.
                            append(element.text, lineIndex, element.boundingBox)
                        }
                    }
                }
                if (value.isEmpty()) null else ScannedBlock(value.toString(), glyphs)
            }
            return PdfScannedPage(w, h, blocks)
        } finally { if (borrowed == null) bitmap.recycle() }
    }

    override fun close() {
        try { if (started) recognizer.close() } finally { renderer.close() }
    }

    companion object {
        @Suppress("NewApi")
        fun open(context: Context, uri: Uri, password: String?, cache: PdfScanFindCache): PdfScanFindSource? {
            val fd = openPdfDescriptorSafely(context, uri)?.first ?: return null
            return try {
                val renderer = if (Build.VERSION.SDK_INT >= 35 && !password.isNullOrEmpty()) {
                    PdfRenderer(fd, LoadParams.Builder().setPassword(password).build())
                } else PdfRenderer(fd)
                PdfScanFindSource(renderer, cache)
            } catch (_: Exception) {
                runCatching { fd.close() }
                null
            }
        }
    }
}
