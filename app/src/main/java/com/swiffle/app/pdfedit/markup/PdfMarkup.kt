package com.swiffle.app.pdfedit.markup

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.swiffle.app.R
import com.tom_roush.pdfbox.pdmodel.font.PDType0Font
import com.tom_roush.pdfbox.pdmodel.graphics.blend.BlendMode
import com.tom_roush.pdfbox.pdmodel.graphics.state.PDExtendedGraphicsState
import com.tom_roush.pdfbox.util.Matrix
import java.io.File
import java.io.IOException
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

internal enum class MarkupTool(val label: String) {
    SELECT("Select"), TEXT("Text"), INK("Draw"), HIGHLIGHT("Highlight"), BOX("Box"), ARROW("Arrow")
}

internal data class MarkupPoint(val x: Float, val y: Float) {
    fun clamped() = MarkupPoint(x.coerceIn(0f, 1f), y.coerceIn(0f, 1f))
}

internal data class PdfMark(
    val id: Long,
    val page: Int,
    val tool: MarkupTool,
    val points: List<MarkupPoint>,
    val color: Int,
    val width: Float,
    val text: String = "",
    val fontSize: Float = 15f
)

internal fun quarterTurn(rotation: Int): Int = ((rotation % 360) + 360) % 360

/** Top-left, displayed-page coordinates into the unrotated PDF crop box. */
internal fun pdfPoint(
    point: MarkupPoint,
    left: Float,
    bottom: Float,
    width: Float,
    height: Float,
    rotation: Int
): MarkupPoint {
    val (x, y) = point
    val (u, v) = when (quarterTurn(rotation)) {
        90 -> y to x
        180 -> 1f - x to y
        270 -> 1f - y to 1f - x
        else -> x to 1f - y
    }
    return MarkupPoint(left + u * width, bottom + v * height)
}

internal fun boxPoints(a: MarkupPoint, b: MarkupPoint): List<MarkupPoint> {
    val l = minOf(a.x, b.x); val r = maxOf(a.x, b.x)
    val t = minOf(a.y, b.y); val d = maxOf(a.y, b.y)
    return listOf(MarkupPoint(l, t), MarkupPoint(r, t), MarkupPoint(r, d), MarkupPoint(l, d))
}

internal fun arrowHead(
    a: MarkupPoint,
    b: MarkupPoint,
    width: Float,
    height: Float,
    stroke: Float
): List<MarkupPoint> {
    val dx = (b.x - a.x) * width
    val dy = (b.y - a.y) * height
    val angle = atan2(dy, dx)
    val length = minOf(hypot(dx, dy) * .45f, maxOf(8f, stroke * 3.75f))
    return listOf(-.52f, .52f).map { theta ->
        MarkupPoint(
            b.x - cos(angle + theta) * length / width.coerceAtLeast(1f),
            b.y - sin(angle + theta) * length / height.coerceAtLeast(1f)
        )
    }
}

internal fun targetPages(value: String, count: Int, source: Int): List<Int>? {
    val result = linkedSetOf<Int>()
    for (piece in value.trim().replace('–', '-').split(',')) {
        val match = Regex("""\s*(\d+)\s*(?:-\s*(\d+)\s*)?""").matchEntire(piece) ?: return null
        val first = match.groupValues[1].toIntOrNull() ?: return null
        val last = if (match.groupValues[2].isBlank()) first else match.groupValues[2].toIntOrNull() ?: return null
        if (first !in 1..count || last !in first..count) return null
        for (n in first..last) {
            if (n - 1 != source) result += n - 1
            if (result.size > 50) return null
        }
    }
    return result.toList()
}

internal fun samePdfDocument(context: Context, left: Uri, right: Uri): Boolean {
    if (left.normalizeScheme() == right.normalizeScheme()) return true
    if (left.scheme == "file" && right.scheme == "file") {
        return runCatching { File(left.path.orEmpty()).canonicalFile == File(right.path.orEmpty()).canonicalFile }
            .getOrDefault(false)
    }
    return left.authority == right.authority && runCatching {
        DocumentsContract.isDocumentUri(context, left) && DocumentsContract.isDocumentUri(context, right) &&
            DocumentsContract.getDocumentId(left) == DocumentsContract.getDocumentId(right)
    }.getOrDefault(false)
}

internal fun markupFallback(context: Context, uri: Uri): File? {
    val name = uri.hashCode().toUInt()
    return listOf(
        File(File(context.filesDir, "recent_vault"), "vault_$name.pdf"),
        File(context.cacheDir, "swiffle_doc_$name.pdf")
    ).firstOrNull { it.isFile && it.length() > 0 }
}

/** Appends only vector marking operators to an exported copy; never rewrites the source URI. */
internal fun exportPdfMarks(context: Context, source: Uri, target: Uri, marks: List<PdfMark>) {
    require(!samePdfDocument(context, source, target)) { "Choose a separate file. The original cannot be overwritten." }
    require(marks.isNotEmpty()) { "Add a mark first." }
    val fallback = markupFallback(context, source)
    val cache = File.createTempFile("swiffle-markup-", ".pdf", context.cacheDir)
    try {
        val from = runCatching { context.contentResolver.openInputStream(source) }.getOrNull()
            ?: fallback?.inputStream()
            ?: throw IOException("The source PDF could not be opened.")
        from.use { input ->
            PDDocument.load(input, com.tom_roush.pdfbox.io.MemoryUsageSetting.setupMixed(24L * 1024 * 1024)).use { document ->
                val acro = document.documentCatalog.acroForm
                require(acro?.hasXFA() != true) { "XFA forms are view only." }
                require(document.signatureDictionaries.isEmpty()) { "This PDF is digitally signed. Export an unsigned copy from your signing tool first." }
                require(document.currentAccessPermission.canModify()) { "This PDF does not permit editing." }
                val labelFont = if (marks.any { it.tool == MarkupTool.TEXT }) {
                    context.resources.openRawResource(R.font.claude_sans).use { PDType0Font.load(document, it, true) }
                } else null
                for ((index, pageMarks) in marks.groupBy(PdfMark::page)) {
                    require(index in 0 until document.numberOfPages) { "An edited page no longer exists." }
                    val page = document.getPage(index)
                    val crop = page.cropBox
                    val turn = quarterTurn(page.rotation)
                    val displayWidth = if (turn == 90 || turn == 270) crop.height else crop.width
                    val displayHeight = if (turn == 90 || turn == 270) crop.width else crop.height
                    // Android's renderer gives top-left display coordinates. Preserve crop offsets and rotation.
                    fun map(point: MarkupPoint) = pdfPoint(point, crop.lowerLeftX, crop.lowerLeftY, crop.width, crop.height, turn)
                    PDPageContentStream(document, page, PDPageContentStream.AppendMode.APPEND, true, true).use { stream ->
                        for (mark in pageMarks) {
                            val start = mark.points.firstOrNull() ?: continue
                            val end = mark.points.last()
                            stream.saveGraphicsState()
                            val red = mark.color shr 16 and 255
                            val green = mark.color shr 8 and 255
                            val blue = mark.color and 255
                            stream.setNonStrokingColor(red, green, blue)
                            stream.setStrokingColor(red, green, blue)
                            stream.setLineWidth(mark.width)
                            stream.setLineCapStyle(1)
                            stream.setLineJoinStyle(1)
                            fun path(points: List<MarkupPoint>, close: Boolean = false) {
                                val a = map(points.first())
                                stream.moveTo(a.x, a.y)
                                for (p in points.drop(1)) { val b = map(p); stream.lineTo(b.x, b.y) }
                                if (close) stream.closePath()
                            }
                            when (mark.tool) {
                                MarkupTool.TEXT -> {
                                    val font = checkNotNull(labelFont)
                                    try {
                                        mark.text.lines().filter(String::isNotEmpty).forEach { font.encode(it) }
                                    } catch (_: IllegalArgumentException) {
                                        throw IOException("A label contains characters unavailable in the export font. Edit or remove that label and try again.")
                                    }
                                    stream.beginText()
                                    stream.setFont(font, mark.fontSize)
                                    mark.text.lines().forEachIndexed { lineIndex, text ->
                                        val b = map(start.copy(y = start.y + lineIndex * mark.fontSize * 1.23f / displayHeight.coerceAtLeast(1f)))
                                        stream.setTextMatrix(Matrix.getRotateInstance(turn * PI / 180, b.x, b.y))
                                        if (text.isNotEmpty()) stream.showText(text)
                                    }
                                    stream.endText()
                                }
                                MarkupTool.INK -> { path(mark.points); stream.stroke() }
                                MarkupTool.HIGHLIGHT -> {
                                    stream.setGraphicsStateParameters(PDExtendedGraphicsState().apply {
                                        nonStrokingAlphaConstant = .28f
                                        blendMode = BlendMode.MULTIPLY
                                    })
                                    path(boxPoints(start, end), close = true)
                                    stream.fill()
                                }
                                MarkupTool.BOX -> { path(boxPoints(start, end), close = true); stream.stroke() }
                                MarkupTool.ARROW -> {
                                    path(listOf(start, end)); stream.stroke()
                                    for (tip in arrowHead(start, end, displayWidth, displayHeight, mark.width)) {
                                        path(listOf(end, tip)); stream.stroke()
                                    }
                                }
                                MarkupTool.SELECT -> Unit
                            }
                            stream.restoreGraphicsState()
                        }
                    }
                }
                document.save(cache)
            }
        }
        context.contentResolver.openOutputStream(target, "wt")?.use { output ->
            cache.inputStream().use { input -> input.copyTo(output) }
        } ?: throw IOException("The selected destination could not be opened.")
    } finally {
        cache.delete()
    }
}
