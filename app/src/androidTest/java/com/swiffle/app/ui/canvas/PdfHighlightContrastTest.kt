package com.swiffle.app.ui.canvas

import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.swiffle.app.NativeEngine
import com.swiffle.app.theme.OrigamiPDFTheme
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.font.PDType1Font
import java.io.File
import org.json.JSONArray
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PdfHighlightContrastTest {
    @Test
    fun savedSelectionAndReadAloudTintPaperWithoutWashingOutInk() {
        val colors = listOf(
            SelectionTheme.SavedHighlight,
            SelectionTheme.SelectionFill,
            SelectionTheme.TtsSentence
        )
        for (tint in colors) {
            val page = Bitmap.createBitmap(48, 32, Bitmap.Config.ARGB_8888)
            try {
                CanvasDrawScope().draw(Density(1f), LayoutDirection.Ltr, Canvas(page.asImageBitmap()), Size(48f, 32f)) {
                    drawRect(Color.White)
                    drawRect(Color.Black, topLeft = Offset(16f, 10f), size = Size(7f, 12f))
                    HighlightRenderer.draw(
                        this, listOf(HighlightBand(0, 4f, 6f, 37f, 26f)),
                        1f, 1f, 0f, 0f, tint, cornerRadiusPx = 0f
                    )
                }
                assertEquals(android.graphics.Color.BLACK, page.getPixel(19, 16))
                assertEquals(android.graphics.Color.WHITE, page.getPixel(41, 16))
                val paper = page.getPixel(29, 16)
                assertNotEquals(android.graphics.Color.WHITE, paper)
                assertTrue(android.graphics.Color.red(paper) > 235)
                assertTrue(android.graphics.Color.blue(paper) < 245)
            } finally {
                page.recycle()
            }
        }
    }

    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Test fun searchesFromCurrentPageAndKeepsSteppingInSyncWhenQueryChanges() {
        val active = mutableIntStateOf(0)
        var hits = emptyList<Pair<Int, CharRect>>()
        val box = """{"x":28,"y":60,"w":24,"h":10}"""
        compose.setContent {
            OrigamiPDFTheme(darkTheme = false) {
                PdfSearchOverlay(
                    visible = true, pdfNativePtr = 1L, currentPage = 2, pageCount = 3, isDark = false,
                    onClose = {},
                    currentMatchIndex = active.intValue,
                    onNavigateToMatch = { active.intValue = it },
                    onMatchesUpdated = { hits = it; if (it.isEmpty()) active.intValue = 0 },
                    searchPage = { _, page, query ->
                        when {
                            query != "valid" -> "[]"
                            page == 2 -> "[$box,$box]"
                            page == 1 -> "[$box]"
                            else -> "[]"
                        }
                    },
                )
            }
        }
        val field = compose.onNodeWithTag("pdf_search_input").assertIsDisplayed()
        field.performTextReplacement(" valid ")
        compose.waitUntil(10_000) { compose.onAllNodesWithText("1 of 3").fetchSemanticsNodes().size == 1 }
        compose.runOnIdle { assertEquals(listOf(2, 2, 1), hits.map { it.first }) }
        compose.onNodeWithTag("pdf_search_next").performClick()
        compose.runOnIdle { assertEquals(1, active.intValue) }
        compose.onNodeWithTag("pdf_search_previous").performClick()
        compose.runOnIdle { assertEquals(0, active.intValue) }
        field.performTextReplacement("missing")
        compose.waitUntil(10_000) { compose.onAllNodesWithText("No matches").fetchSemanticsNodes().size == 1 }
        compose.runOnIdle { assertEquals(emptyList<Pair<Int, CharRect>>(), hits) }
        compose.onNodeWithTag("pdf_search_next").assertDoesNotExist()
    }
    @Test
    fun searchHighlightColorsTheBandWithoutTintingTheEntirePageOrItsBlackInk() {
        val page = Bitmap.createBitmap(80, 60, Bitmap.Config.ARGB_8888)
        try {
            CanvasDrawScope().draw(Density(1f), LayoutDirection.Ltr, Canvas(page.asImageBitmap()), Size(80f, 60f)) {
                drawRect(Color.White)
                drawRect(Color.Black, topLeft = Offset(22f, 15f), size = Size(6f, 10f))
                drawPdfSearchBand(SearchBand(12f, 10f, 38f, 30f), 0f, 0f, 1f, true)
                drawPdfSearchBand(SearchBand(12f, 35f, 38f, 55f), 0f, 0f, 1f, false)
            }
            assertEquals(android.graphics.Color.BLACK, page.getPixel(25, 20))
            assertEquals(android.graphics.Color.WHITE, page.getPixel(65, 20))
            assertNotEquals(android.graphics.Color.WHITE, page.getPixel(33, 20))
            assertNotEquals(page.getPixel(33, 20), page.getPixel(33, 45))
        } finally {
            page.recycle()
        }
    }

    @Test
    fun nativeSearchReturnsSeparateBoundsInReadingOrderOnSupportedAbi() {
        assumeTrue(NativeEngine.load())
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        PDFBoxResourceLoader.init(context)
        val file = File.createTempFile("search-hits", ".pdf", context.cacheDir)
        try {
            PDDocument().use { doc ->
                val page = PDPage()
                doc.addPage(page)
                PDPageContentStream(doc, page).use { stream ->
                    for (baseline in listOf(690f, 520f)) {
                        stream.beginText()
                        stream.setFont(PDType1Font.HELVETICA, 18f)
                        stream.newLineAtOffset(60f, baseline)
                        stream.showText("Swiffle needle")
                        stream.endText()
                    }
                }
                doc.save(file)
            }
            val session = NativeEngine.openPdfIfAvailable(file.absolutePath)
            assertTrue(session != 0L)
            try {
                val hits = JSONArray(NativeEngine.searchPage(session, 1, "needle"))
                assertEquals(2, hits.length())
                val first = hits.getJSONObject(0)
                val second = hits.getJSONObject(1)
                assertTrue(first.getDouble("x") > 100.0)
                assertTrue(first.getDouble("w") > 12.0)
                assertTrue(first.getDouble("h") > 1.0)
                assertTrue(second.getDouble("y") - first.getDouble("y") > 150.0)
            } finally {
                NativeEngine.closePdfSafely(session)
            }
        } finally {
            file.delete()
        }
    }
}
