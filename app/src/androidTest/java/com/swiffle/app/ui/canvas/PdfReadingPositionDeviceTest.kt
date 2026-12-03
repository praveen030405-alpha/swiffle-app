package com.swiffle.app.ui.canvas

import android.content.Intent
import android.graphics.Paint
import android.graphics.pdf.PdfDocument
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.core.content.FileProvider
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import java.io.File

class PdfReadingPositionDeviceTest {
    @get:Rule val compose = createEmptyComposeRule()

    @Test fun reopeningAFileRestoresItsPageAndSourceLinksOverrideIt() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val file = File.createTempFile("reader-resume-fixture", ".pdf", context.cacheDir)
        try {
            val pdf = PdfDocument()
            try {
                val ink = Paint().apply { textSize = 20f }
                for (n in 1..4) {
                    val page = pdf.startPage(PdfDocument.PageInfo.Builder(595, 1100, n).create())
                    page.canvas.drawText("Reading position fixture page $n", 42f, 60f, ink)
                    pdf.finishPage(page)
                }
                file.outputStream().use { pdf.writeTo(it) }
            } finally {
                pdf.close()
            }
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
            fun open(sourcePage: Int): Intent = Intent(Intent.ACTION_VIEW, uri, context, PdfViewerActivity::class.java)
                .putExtra("swiffle.sourcePage", sourcePage)
                .setDataAndType(uri, "application/pdf")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            val store = PdfReadingPositions(context)
            val key = store.keyFor(uri)
            fun expectPage(n: Int) {
                compose.waitUntil(timeoutMillis = 22000) {
                    compose.onAllNodesWithContentDescription("current page $n of 4", substring = true)
                        .fetchSemanticsNodes().isNotEmpty()
                }
            }
            ActivityScenario.launch<PdfViewerActivity>(open(3)).use {
                expectPage(3)
                compose.waitUntil(timeoutMillis = 6000) { store.load(key)?.page == 3 }
            }
            assertEquals(3, store.load(key)?.page)
            ActivityScenario.launch<PdfViewerActivity>(open(0)).use { expectPage(3) }
            ActivityScenario.launch<PdfViewerActivity>(open(2)).use { expectPage(2) }
        } finally {
            file.delete()
        }
    }
}
