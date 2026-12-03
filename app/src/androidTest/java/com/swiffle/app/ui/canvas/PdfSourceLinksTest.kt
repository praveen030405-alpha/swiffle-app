package com.swiffle.app.ui.canvas

import android.content.Intent
import android.graphics.Paint
import android.graphics.pdf.PdfDocument
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.core.content.FileProvider
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import com.swiffle.app.theme.OrigamiPDFTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import java.io.File

class PdfSourceLinksTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Test fun verifiedLinkRoutesItsOwnPageAndQuote() {
        val good = PdfAnswerSource(3, "The applicable fee is four hundred rupees.")
        var clicked: PdfAnswerSource? = null
        compose.setContent {
            OrigamiPDFTheme {
                PdfSourceLinks(listOf(good)) { clicked = it }
            }
        }
        compose.onNodeWithTag("pdf_source_page_3").assertIsDisplayed().performClick()
        compose.runOnIdle { assertEquals(good, clicked) }
    }

    @Test fun noVerifiedEvidenceShowsAnHonestState() {
        compose.setContent {
            OrigamiPDFTheme { PdfSourceLinks(emptyList()) { error("No source exists") } }
        }
        compose.onNodeWithTag("pdf_source_unverified").assertIsDisplayed()
        compose.onNodeWithTag("pdf_source_page_1").assertDoesNotExist()
    }
}

class PdfSourceReaderIntegrationTest {
    @get:Rule val compose = createEmptyComposeRule()

    @Test fun sourceIntentOpensItsPhysicalPageOnTheRealReader() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val file = File.createTempFile("source-link-fixture", ".pdf", context.cacheDir)
        val quote = "The applicable fee is four hundred rupees."
        try {
            val pdf = PdfDocument()
            try {
                for (pageNumber in 1..3) {
                    val page = pdf.startPage(PdfDocument.PageInfo.Builder(595, 1100, pageNumber).create())
                    val paint = Paint().apply { textSize = 18f; isAntiAlias = true }
                    page.canvas.drawText("Document fixture ${pageNumber}", 45f, 75f, paint)
                    if (pageNumber == 3) page.canvas.drawText(quote, 45f, 480f, paint)
                    pdf.finishPage(page)
                }
                file.outputStream().use { pdf.writeTo(it) }
            } finally {
                pdf.close()
            }
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
            val intent = Intent(Intent.ACTION_VIEW, uri, context, PdfViewerActivity::class.java)
                .setDataAndType(uri, "application/pdf")
                .putExtra("swiffle.sourcePage", 3)
                .putExtra("swiffle.sourceQuote", quote)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            ActivityScenario.launch<PdfViewerActivity>(intent).use {
                compose.waitUntil(25_000L) {
                    compose.onAllNodesWithContentDescription("current page 3 of 3", substring = true)
                        .fetchSemanticsNodes().isNotEmpty()
                }
            }
        } finally {
            file.delete()
        }
    }
}
