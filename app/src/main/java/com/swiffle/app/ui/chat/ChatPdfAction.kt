package com.swiffle.app.ui.chat

import android.content.Intent
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.net.Uri
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import com.swiffle.app.ui.canvas.SwiffleChatMessage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.OutputStream

@Composable
internal fun ChatPdfAction(message: SwiffleChatMessage, onSaved: (String) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/pdf")) { uri ->
        if (uri != null) scope.launch {
            busy = true
            try {
                withContext(Dispatchers.IO) {
                    val stream = requireNotNull(context.contentResolver.openOutputStream(uri, "wt"))
                    stream.use { writeChatPdf(message.text, it) }
                    context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                onSaved(uri.toString())
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                Toast.makeText(context, "Could not save the PDF. Try another location.", Toast.LENGTH_LONG).show()
            } finally {
                busy = false
            }
        }
    }
    Row {
        message.exportedPdfUri?.let { address ->
            TextButton(onClick = {
                try {
                    context.startActivity(Intent(context, com.swiffle.app.ui.canvas.PdfViewerActivity::class.java)
                        .setDataAndType(Uri.parse(address), "application/pdf")
                        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
                } catch (e: Exception) {
                    Toast.makeText(context, "Save a new copy to reopen this PDF.", Toast.LENGTH_SHORT).show()
                }
            }) { Text("Open PDF") }
        }
        TextButton(enabled = !busy, onClick = {
            save.launch("Swiffle reply-" + message.id.take(8) + ".pdf")
        }) { Text(if (busy) "Saving…" else if (message.exportedPdfUri == null) "Export as PDF" else "Save a copy") }
    }
}

internal fun writeChatPdf(markdown: String, output: OutputStream, illustration: android.graphics.Bitmap? = null) {
    val ink = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { color = android.graphics.Color.BLACK }
    val pdf = PdfDocument()
    try {
        var number = 0
        fun newPage(): PdfDocument.Page {
            val p = pdf.startPage(PdfDocument.PageInfo.Builder(595, 842, ++number).create())
            val footer = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 9f; color = android.graphics.Color.DKGRAY }
            p.canvas.drawText("Swiffle", 42f, 813f, footer)
            p.canvas.drawText(number.toString(), 535f, 813f, footer)
            return p
        }
        var page = newPage()
        var y = 42
        fun drawRow(cells: List<String>, size: Float, bold: Boolean, table: Boolean) {
            val width = 511 / cells.size
            val pad = if (table) 4 else 0
            ink.textSize = size
            ink.typeface = if (bold) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
            val layouts = cells.map { cell ->
                StaticLayout.Builder.obtain(cell, 0, cell.length, ink, (width - 2 * pad).coerceAtLeast(1))
                    .setAlignment(Layout.Alignment.ALIGN_NORMAL).setIncludePad(false).build()
            }
            val lineHeight = layouts.maxOf { it.getLineBottom(0) - it.getLineTop(0) } + 2
            for (line in 0 until layouts.maxOf { it.lineCount }) {
                if (y + lineHeight > 786) {
                    pdf.finishPage(page)
                    page = newPage()
                    y = 42
                }
                layouts.forEachIndexed { column, layout ->
                    if (line < layout.lineCount) {
                        val canvas = page.canvas
                        val x = 42 + width * column + pad
                        val h = layout.getLineBottom(line) - layout.getLineTop(line)
                        canvas.save()
                        canvas.clipRect(x, y, x + layout.width, y + h)
                        canvas.translate(x.toFloat(), (y - layout.getLineTop(line)).toFloat())
                        layout.draw(canvas)
                        canvas.restore()
                    }
                }
                y += lineHeight
            }
            if (table) {
                val rule = Paint().apply { color = 0xffcccccc.toInt() }
                page.canvas.drawLine(42f, y.toFloat() + 1, 553f, y.toFloat() + 1, rule)
            }
            y += if (table) 4 else 3
        }
        val lines = markdown.lines()
        val divider = Regex("^\\|?\\s*:?-{3,}:?\\s*(\\|\\s*:?-{3,}:?\\s*)+\\|?$")
        fun cells(line: String) = line.trim().trim('|').split('|').map { it.trim().replace("**", "") }
        var i = 0
        while (i < lines.size) {
            val line = lines[i++].trimEnd()
            if ('|' in line && i < lines.size && divider.matches(lines[i].trim())) {
                val header = cells(line)
                drawRow(header, 10f, true, true)
                i++
                while (i < lines.size && '|' in lines[i] && cells(lines[i]).size == header.size) {
                    drawRow(cells(lines[i++]), 10f, false, true)
                }
            } else if (line.isBlank()) {
                y = (y + 6).coerceAtMost(786)
            } else {
                val heading = Regex("^#{1,6}\\s+").find(line)
                val content = line.removePrefix(heading?.value.orEmpty()).replace("**", "")
                drawRow(listOf(content), if (heading != null) 16f else 12f, heading != null, false)
            }
        }
        pdf.finishPage(page)
        if (illustration != null) {
            val imagePage = newPage()
            val scale = minOf(511f / illustration.width, 720f / illustration.height)
            val width = illustration.width * scale
            val height = illustration.height * scale
            val left = (595f - width) / 2
            imagePage.canvas.drawBitmap(
                illustration, null, android.graphics.RectF(left, 42f, left + width, 42f + height),
                Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
            )
            pdf.finishPage(imagePage)
        }
        pdf.writeTo(output)
    } finally {
        pdf.close()
    }
}
