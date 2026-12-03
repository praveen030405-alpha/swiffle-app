package com.swiffle.app.ui.canvas

import android.content.Context
import android.net.Uri
import com.tom_roush.pdfbox.io.MemoryUsageSetting
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.text.PDFTextStripper
import com.tom_roush.pdfbox.text.TextPosition
import java.io.File
import java.io.IOException
import java.io.Writer

private const val MAX_GLYPHS = 25_000
private const val MAX_SCRATCH_BYTES = 96L * 1024 * 1024

/**
 * Text positions from the PDF's actual font advances rather than from estimated native boxes.
 * Runs on I/O, processes one page, and never renders or changes the source document.
 */
internal fun readSelectionGeometry(
    context: Context,
    uri: Uri,
    page: Int,
    password: String?
): PageTextModel? {
    val key = uri.hashCode().toUInt()
    val local = if (uri.scheme == "file") uri.path?.let(::File) else listOf(
        File(context.cacheDir, "swiffle_doc_$key.pdf"),
        File(context.filesDir, "recent_vault/vault_$key.pdf")
    ).firstOrNull { it.isFile && it.length() > 0 }
    val scratch = MemoryUsageSetting.setupTempFileOnly(MAX_SCRATCH_BYTES).setTempDir(context.cacheDir)
    return try {
        fun extract(doc: PDDocument): PageTextModel? {
            if (page !in 1..doc.numberOfPages || doc.getPage(page - 1).rotation % 360 != 0) return null
            val stripper = SelectionTextStripper(page)
            stripper.writeText(doc, object : Writer() {
                override fun write(cbuf: CharArray, off: Int, len: Int) = Unit
                override fun flush() = Unit
                override fun close() = Unit
            })
            return PageTextModel.fromGlyphs(page, stripper.glyphs).takeIf { it.words.isNotEmpty() }
        }
        if (local != null) {
            PDDocument.load(local, password.orEmpty(), scratch).use(::extract)
        } else {
            context.contentResolver.openInputStream(uri)?.use { input ->
                PDDocument.load(input, password.orEmpty(), scratch).use(::extract)
            }
        }
    } catch (_: IOException) {
        null
    } catch (_: RuntimeException) {
        null
    }
}

private class SelectionTextStripper(page: Int) : PDFTextStripper() {
    val glyphs = ArrayList<TextGlyph>()
    private var pagePositionCount = 0
    private var pendingSpace = false
    private var previousBaseline: Float? = null

    init {
        startPage = page
        endPage = page
        sortByPosition = true
    }

    override fun processTextPosition(text: TextPosition) {
        if (++pagePositionCount > MAX_GLYPHS) throw IOException("Selection text limit exceeded")
        // Page rotation and rotated text use different coordinate systems.
        if (text.dir == 0f) super.processTextPosition(text)
    }

    override fun writeWordSeparator() {
        pendingSpace = true
    }

    override fun writeLineSeparator() {
        pendingSpace = false
        previousBaseline = null
    }

    override fun writeString(text: String, textPositions: List<TextPosition>) {
        for (p in textPositions) {
            val value = p.unicode?.takeIf { it.isNotEmpty() } ?: continue
            val x = p.x
            val y = p.y
            val width = p.width.coerceAtLeast(0f)
            val height = maxOf(p.heightDir, p.textMatrix.scalingFactorY * 0.73f)
            if (!x.isFinite() || !y.isFinite() || !width.isFinite() || !height.isFinite() || height <= 0f) continue
            val descent = height * 0.24f
            val prev = glyphs.lastOrNull()
            if (pendingSpace && prev != null && previousBaseline?.let { kotlin.math.abs(it - y) <= height * 0.2f } == true &&
                prev.char.isNotBlank() && value.isNotBlank() && x >= prev.left) {
                val spaceX = minOf(x, maxOf(prev.right, prev.left))
                glyphs.add(TextGlyph(" ", spaceX, prev.y, x - spaceX, prev.h, previousBaseline ?: y))
            }
            pendingSpace = false
            previousBaseline = y
            glyphs.add(TextGlyph(value, x, y + descent, width, height + descent, y))
        }
    }
}
