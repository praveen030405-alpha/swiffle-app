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

/**
 * Reads only an active physical page, on the caller's I/O dispatcher. The chat sheet
 * does not borrow the native render handle, which can be closed during rotation or Back.
 * Limit the retained text and glyph work; scanned pages naturally return no evidence.
 */
internal fun readPdfAskPageExcerpt(context: Context, uri: Uri, page: Int, password: String?): String {
    if (page < 1) return ""
    val cacheKey = uri.hashCode().toUInt()
    val local = if (uri.scheme == "file") uri.path?.let(::File) else listOf(
        File(context.cacheDir, "swiffle_doc_$cacheKey.pdf"),
        File(context.filesDir, "recent_vault/vault_$cacheKey.pdf")
    ).firstOrNull { it.isFile && it.length() > 0 }
    val scratch = MemoryUsageSetting.setupTempFileOnly(96L * 1024L * 1024L).setTempDir(context.cacheDir)
    fun collect(document: PDDocument): String {
        if (page > document.numberOfPages) return ""
        val text = StringBuilder()
        val strip = object : PDFTextStripper() {
            private var positions = 0
            override fun processTextPosition(position: TextPosition) {
                if (++positions <= 25_000) super.processTextPosition(position)
            }
        }.apply { startPage = page; endPage = page; sortByPosition = true }
        strip.writeText(document, object : Writer() {
            override fun write(chars: CharArray, offset: Int, length: Int) {
                val remaining = 12_000 - text.length
                if (remaining > 0) text.append(chars, offset, minOf(length, remaining))
            }
            override fun flush() = Unit
            override fun close() = Unit
        })
        return text.toString().trim()
    }
    return try {
        if (local != null) PDDocument.load(local, password.orEmpty(), scratch).use(::collect)
        else context.contentResolver.openInputStream(uri)?.use { stream ->
            PDDocument.load(stream, password.orEmpty(), scratch).use(::collect)
        }.orEmpty()
    } catch (_: IOException) {
        ""
    } catch (_: RuntimeException) {
        ""
    }
}
