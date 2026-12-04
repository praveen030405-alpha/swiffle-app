package com.swiffle.app.pdfedit.markup

import android.net.Uri
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.font.PDType1Font
import com.tom_roush.pdfbox.text.PDFTextStripper
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

@RunWith(AndroidJUnit4::class)
class PdfMarkupExportTest {
    @Test fun exportCopyPreservesSourceAndAddsSelectableText() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        PDFBoxResourceLoader.init(context)
        val original = File.createTempFile("markup-source", ".pdf", context.cacheDir)
        val copy = File.createTempFile("markup-copy", ".pdf", context.cacheDir)
        try {
            PDDocument().use { doc ->
                val p = PDPage()
                doc.addPage(p)
                PDPageContentStream(doc, p).use { stream ->
                    stream.beginText(); stream.setFont(PDType1Font.HELVETICA, 13f)
                    stream.newLineAtOffset(70f, 630f); stream.showText("Original selectable text"); stream.endText()
                }
                doc.addPage(PDPage().apply { rotation = 90 })
                doc.save(original)
            }
            val sourceBytes = original.readBytes()
            val position = MarkupPoint(.20f, .35f)
            val label = PdfMark(1, 0, MarkupTool.TEXT, listOf(position), 0xffa92553.toInt(), 2f, "Review note ₹")
            val highlighter = PdfMark(2, 0, MarkupTool.HIGHLIGHT, listOf(MarkupPoint(.11f,.20f), MarkupPoint(.44f,.24f)), 0xffce8305.toInt(), 2f)
            val arrow = PdfMark(3, 1, MarkupTool.ARROW, listOf(MarkupPoint(.12f,.20f), MarkupPoint(.59f,.40f)), 0xff1d57a7.toInt(), 2f)
            val marks = listOf(label, highlighter, arrow, label.copy(id = 4, page = 1))
            exportPdfMarks(context, Uri.fromFile(original), Uri.fromFile(copy), marks)
            assertArrayEquals(sourceBytes, original.readBytes())
            PDDocument.load(copy).use { result ->
                assertEquals(2, result.numberOfPages)
                assertEquals(90, result.getPage(1).rotation)
                val text = PDFTextStripper().getText(result)
                assertTrue(text.contains("Original selectable text"))
                assertEquals(2, Regex("Review note ₹").findAll(text).count())
                assertTrue(result.getPage(0).resources.extGStateNames.iterator().hasNext())
            }
            val blocked = runCatching { exportPdfMarks(context, Uri.fromFile(original), Uri.fromFile(original), marks) }
            assertTrue(blocked.isFailure)
            assertArrayEquals(sourceBytes, original.readBytes())
        } finally {
            original.delete(); copy.delete()
        }
    }
}
