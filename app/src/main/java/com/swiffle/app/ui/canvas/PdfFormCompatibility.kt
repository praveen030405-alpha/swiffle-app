package com.swiffle.app.ui.canvas

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.core.content.FileProvider
import com.tom_roush.pdfbox.io.MemoryUsageSetting
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.text.PDFTextStripper
import java.io.File
import java.io.FilterInputStream
import java.io.IOException
import java.io.Writer

private const val MAX_PROVIDER_PROBE_BYTES = 16L * 1024 * 1024
private const val MAX_PROBE_SCRATCH_BYTES = 32L * 1024 * 1024

/** Lightweight best-effort probe. It never renders or changes the original PDF. */
internal fun probeXfaCompatibility(context: Context, uri: Uri, password: String?): Boolean {
    // Keep this in the I/O dispatcher. Limit scratch and do not buffer provider bytes on the heap.
    val scratch = MemoryUsageSetting.setupTempFileOnly(MAX_PROBE_SCRATCH_BYTES).setTempDir(context.cacheDir)
    return try {
        val key = uri.hashCode().toUInt()
        val local = if (uri.scheme == "file") {
            uri.path?.let(::File)?.takeIf { it.isFile && it.canRead() }
        } else {
            listOf(
                File(context.filesDir, "recent_vault/vault_$key.pdf"),
                File(context.cacheDir, "swiffle_doc_$key.pdf")
            ).firstOrNull { it.length() > 0 }
        }
        fun inspect(doc: PDDocument): Boolean {
            return requiresXfaCompatibilityNotice(doc.documentCatalog.cosObject) {
                xfaFirstPageSample(doc)
            }
        }
        if (local != null) {
            PDDocument.load(local, password.orEmpty(), scratch).use(::inspect)
        } else {
            context.contentResolver.openInputStream(uri)?.use { stream ->
                val bounded = object : FilterInputStream(stream) {
                    private var remaining = MAX_PROVIDER_PROBE_BYTES
                    override fun read(): Int {
                        if (remaining == 0L) throw IOException("XFA probe input exceeds its limit")
                        return super.read().also { if (it >= 0) remaining-- }
                    }
                    override fun read(b: ByteArray, off: Int, len: Int): Int {
                        if (len == 0) return 0
                        if (remaining == 0L) throw IOException("XFA probe input exceeds its limit")
                        return super.read(b, off, minOf(len.toLong(), remaining).toInt())
                            .also { if (it > 0) remaining -= it }
                    }
                }
                PDDocument.load(bounded, password.orEmpty(), scratch).use(::inspect)
            } ?: false
        }
    } catch (_: IOException) {
        false
    } catch (_: RuntimeException) {
        false
    }
}

private class TextLimitReached : IOException()

internal fun xfaFirstPageSample(doc: PDDocument): String {
    val sink = LimitedTextWriter()
    try {
        PDFTextStripper().apply { startPage = 1; endPage = 1 }.writeText(doc, sink)
    } catch (_: TextLimitReached) {
        // The stock Adobe notice appears at the start of the first page.
    }
    return sink.toString()
}

private class LimitedTextWriter : Writer() {
    private val sample = StringBuilder()
    private val limit = 2048
    override fun write(cbuf: CharArray, off: Int, len: Int) {
        val size = minOf(limit - sample.length, len)
        if (size > 0) sample.append(cbuf, off, size)
        if (size < len) throw TextLimitReached()
    }
    override fun flush() {}
    override fun close() {}
    override fun toString(): String = sample.toString()
}

@Composable
internal fun PdfXfaCompatibilityDialog(
    context: Context,
    uri: Uri,
    allowOfflinePreview: Boolean = true,
    onDismiss: () -> Unit
) {
    var showPreview by rememberSaveable(uri) { mutableStateOf(false) }
    if (showPreview) {
        PdfXfaOfflineViewer(
            context = context,
            uri = uri,
            onShareOriginal = { shareOriginalPdf(context, uri) },
            onDismiss = {
                showPreview = false
                onDismiss()
            }
        )
        return
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Adobe XFA form") },
        text = {
            Column {
                Text(
                    if (allowOfflinePreview)
                        "Swiffle can preview compatible XFA forms offline in view-only mode. " +
                            "Editing, submission, and Adobe-specific scripts are not supported."
                    else
                        "The offline XFA preview does not support password-protected forms. " +
                            "Share the original to open it in a compatible desktop reader."
                )
                if (allowOfflinePreview) {
                    TextButton(onClick = { shareOriginalPdf(context, uri) }) { Text("Share original PDF") }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                if (allowOfflinePreview) showPreview = true else shareOriginalPdf(context, uri)
            }) { Text(if (allowOfflinePreview) "Preview form" else "Share original") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("View placeholder") } }
    )
}

private fun shareOriginalPdf(context: Context, uri: Uri) {
    try {
        // Share the original URI, never a cache entry that could belong to an older version.
        val shareUri = when (uri.scheme) {
            "content" -> uri
            "file" -> FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                File(requireNotNull(uri.path))
            )
            else -> throw IllegalArgumentException("Unsupported source URI")
        }
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "application/pdf"
            putExtra(Intent.EXTRA_STREAM, shareUri)
            clipData = ClipData.newRawUri("Original PDF", shareUri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        val chooser = Intent.createChooser(send, "Share original PDF")
        if (context !is android.app.Activity) chooser.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(chooser)
    } catch (_: Exception) {
        Toast.makeText(context, "Could not share this file. Open the original from your file manager.", Toast.LENGTH_LONG).show()
    }
}
