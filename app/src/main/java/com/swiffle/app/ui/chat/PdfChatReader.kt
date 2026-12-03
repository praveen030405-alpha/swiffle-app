package com.swiffle.app.ui.chat

import android.content.Context
import android.net.Uri
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.text.PDFTextStripper
import java.io.StringWriter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

internal suspend fun readPdfForChat(context: Context, uri: Uri, question: String): String =
    withContext(Dispatchers.IO) {
        val jobContext = coroutineContext
        requireNotNull(context.contentResolver.openInputStream(uri)).use { stream ->
            PDDocument.load(stream).use { pdf ->
                val passages = PdfChatPassages(question, pdf.numberOfPages)
                val pageText = StringWriter()
                val reader = object : PDFTextStripper() {
                    override fun endPage(page: PDPage) {
                        super.endPage(page)
                        jobContext.ensureActive()
                        passages.add(currentPageNo, pageText.toString())
                        pageText.buffer.setLength(0)
                    }
                }
                reader.writeText(pdf, pageText)
                passages.context()
            }
        }
    }
