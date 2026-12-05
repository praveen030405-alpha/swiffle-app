package com.swiffle.app.ui.canvas

import android.graphics.Bitmap
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.Build
import android.os.ParcelFileDescriptor
import androidx.activity.ComponentActivity
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.swiffle.app.theme.OrigamiPDFTheme
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.pdmodel.font.PDType1Font
import com.tom_roush.pdfbox.pdmodel.graphics.image.LosslessFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import java.io.File
import java.util.Collections
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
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

    @Test fun realPdfSearchStepsAcrossPagesAndClearsThePreviousQuery() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val file = fixture()
        try {
            val active = mutableIntStateOf(0)
            var hits = emptyList<PdfFindMatch>()
            compose.setContent {
                OrigamiPDFTheme(darkTheme = false) {
                    PdfSearchOverlay(
                        visible = true, documentKey = file, currentPage = 2, pageCount = 2, isDark = false,
                        onClose = {},
                        currentMatchIndex = active.intValue,
                        onNavigateToMatch = { active.intValue = it },
                        onMatchesUpdated = { hits = it; if (it.isEmpty()) active.intValue = 0 },
                        openSearch = { openPdfFindSource(context, Uri.fromFile(file), null) },
                    )
                }
            }
            val field = compose.onNodeWithTag("pdf_search_input").assertIsDisplayed()
            field.performTextReplacement(" needle ")
            compose.waitUntil(10_000) { compose.onAllNodesWithText("1 of 3").fetchSemanticsNodes().size == 1 }
            compose.runOnIdle { assertEquals(listOf(2, 1, 1), hits.map { it.page }) }
            compose.onNodeWithTag("pdf_search_next").performClick()
            compose.runOnIdle { assertEquals(1, active.intValue) }
            compose.onNodeWithTag("pdf_search_previous").performClick()
            compose.runOnIdle { assertEquals(0, active.intValue) }
            compose.onNodeWithTag("pdf_search_previous").performClick()
            compose.onNodeWithTag("pdf_search_count").assertTextEquals("3 of 3")
            compose.onNodeWithTag("pdf_search_next").performClick()
            compose.onNodeWithTag("pdf_search_count").assertTextEquals("1 of 3")
            compose.onNodeWithTag("pdf_search_clear").performClick()
            compose.onNodeWithTag("pdf_search_next").assertDoesNotExist()
            compose.runOnIdle { assertTrue(hits.isEmpty()) }
            field.performTextReplacement("missing")
            compose.waitUntil(10_000) { compose.onAllNodesWithText("No matches").fetchSemanticsNodes().size == 1 }
            compose.runOnIdle { assertTrue(hits.isEmpty()) }
            compose.onNodeWithTag("pdf_search_next").assertDoesNotExist()
        } finally { file.delete() }
    }

    @Test fun visibleFindPublishesTheOnScreenMatchBeforeBackgroundPagesFinish() {
        val calls = Collections.synchronizedList(mutableListOf<Int>())
        val releaseBackground = CountDownLatch(1)
        val active = mutableIntStateOf(0)
        var hits = emptyList<PdfFindMatch>()
        val above = CharRect("", 30f, 60f, 60f, 15f)
        val onScreen = CharRect("", 30f, 240f, 60f, 15f)
        val firstHits = listOf(above, onScreen).map { PdfFindMatch(3, 300f, 500f, listOf(it)) }
        try {
            compose.setContent {
                OrigamiPDFTheme(darkTheme = false) {
                    PdfSearchOverlay(
                        visible = true, documentKey = "viewport find", currentPage = 3,
                        pageCount = 5, isDark = false, onClose = {},
                        currentMatchIndex = active.intValue,
                        onNavigateToMatch = { active.intValue = it },
                        onMatchesUpdated = { hits = it },
                        visiblePages = { listOf(2, 3) },
                        visibleRegion = { Rect(0f, .35f, 1f, .70f) },
                        openSearch = {
                            object : PdfFindSource {
                                override fun find(page: Int, query: String): List<PdfFindMatch> {
                                    calls.add(page)
                                    if (page == 4) releaseBackground.await(15, TimeUnit.SECONDS)
                                    return if (page == 3) firstHits else emptyList()
                                }
                                override fun close() = Unit
                            }
                        },
                    )
                }
            }
            compose.onNodeWithTag("pdf_search_input").performTextReplacement("needle")
            compose.waitUntil(10_000) {
                compose.onAllNodesWithText("1 of 2+").fetchSemanticsNodes().size == 1
            }
            compose.runOnIdle { assertEquals(listOf(onScreen, above), hits.map { it.bounds.single() }) }
            releaseBackground.countDown()
            compose.waitUntil(10_000) {
                compose.onAllNodesWithText("1 of 2").fetchSemanticsNodes().size == 1
            }
            assertEquals(listOf(3, 2, 4, 5, 1), calls.toList())
        } finally { releaseBackground.countDown() }
    }

    @Test fun highlightCoordinatesUseTheExactRasterLetterbox() {
        val band = requireNotNull(pdfSearchBand(
            CharRect("", 60f, 120f, 30f, 20f), 300f, 500f, 351f, 620f, PageCrop(),
            rasterWidth = 701f, rasterHeight = 1170f,
        ))
        val fit = 351f / 701f
        val letterbox = (620f - 1170f * fit) / 2f
        assertEquals(60f / 300f * 351f, band.left, .01f)
        assertEquals(letterbox + 100f / 500f * 1170f * fit, band.top, .01f)
        assertEquals(letterbox + 120f / 500f * 1170f * fit, band.bottom, .01f)
    }

    @Test
    fun searchHighlightColorsTheBandWithoutTintingTheEntirePageOrItsBlackInk() {
        val page = Bitmap.createBitmap(80, 60, Bitmap.Config.ARGB_8888)
        try {
            CanvasDrawScope().draw(Density(1f), LayoutDirection.Ltr, Canvas(page.asImageBitmap()), Size(80f, 60f)) {
                drawRect(Color.White)
                drawRect(Color.Black, topLeft = Offset(22f, 15f), size = Size(6f, 10f))
                drawPdfSearchBand(SearchBand(12f, 10f, 38f, 30f), 0f, 0f, true)
                drawPdfSearchBand(SearchBand(12f, 35f, 38f, 55f), 0f, 0f, false)
            }
            assertEquals(android.graphics.Color.BLACK, page.getPixel(25, 20))
            assertEquals(android.graphics.Color.WHITE, page.getPixel(65, 20))
            assertEquals(PdfFindActiveColor.toArgb(), page.getPixel(33, 20))
            assertEquals(PdfFindOtherColor.toArgb(), page.getPixel(33, 45))
            assertEquals(PdfFindActiveColor.toArgb(), page.getPixel(12, 10))
            assertEquals(android.graphics.Color.WHITE, page.getPixel(11, 10))
        } finally {
            page.recycle()
        }
    }

    @Test
    fun actualPdfHitBoundsContainInkInNormalAndRotatedCropBoxes() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val file = fixture()
        try {
            // Android 14 runs the compatibility engine; Android 15 also runs platform search.
            for (usePlatform in if (Build.VERSION.SDK_INT >= 35) listOf(false, true) else listOf(false)) {
                val source = requireNotNull(
                    if (usePlatform && Build.VERSION.SDK_INT >= 35) openPlatformFind(context, Uri.fromFile(file), null)
                    else openPdfFindSource(context, Uri.fromFile(file), null, preferPlatform = false)
                )
                source.use {
                    PdfRenderer(ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)).use { renderer ->
                        for (page in 1..2) {
                            val hits = source.find(page, "needle")
                            assertEquals(if (page == 1) 2 else 1, hits.size)
                            renderer.openPage(page - 1).use { rendered ->
                                val bitmap = Bitmap.createBitmap(rendered.width, rendered.height, Bitmap.Config.ARGB_8888)
                                try {
                                    bitmap.eraseColor(android.graphics.Color.WHITE)
                                    rendered.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                                    for (match in hits) {
                                        assertEquals(rendered.width.toFloat(), match.pageWidth, 1f)
                                        assertEquals(rendered.height.toFloat(), match.pageHeight, 1f)
                                        val bounds = match.bounds.single()
                                        val x = bounds.x.toInt().coerceIn(0, bitmap.width - 1)
                                        val y = (bounds.y - bounds.h).toInt().coerceIn(0, bitmap.height - 1)
                                        val right = (bounds.x + bounds.w).toInt().coerceIn(x + 1, bitmap.width)
                                        val bottom = bounds.y.toInt().coerceIn(y + 1, bitmap.height)
                                        var ink = 0
                                        for (j in y until bottom) for (i in x until right) {
                                            if (android.graphics.Color.red(bitmap.getPixel(i, j)) < 100) ink++
                                        }
                                        assertTrue("Hit on page $page must cover rendered glyphs, platform=$usePlatform", ink > 20)
                                        assertTrue("Highlight must not cover a wide region", (right - x) * (bottom - y) < 2_000)
                                    }
                                } finally { bitmap.recycle() }
                            }
                        }
                    }
                    if (!usePlatform) {
                        val phrases = source.find(1, "SWIFFLE   ENGINE")
                        assertEquals(1, phrases.size)
                        assertEquals(2, phrases.single().bounds.size)
                    }
                }
            }
        } finally { file.delete() }
    }

    @Test
    fun readerPaintsAmberAndYellowFindBandsOnTheActualPdfCanvas() {
        val file = fixture()
        try {
            compose.setContent {
                OrigamiPDFTheme(darkTheme = false) {
                    PdfCanvasScreen(Uri.fromFile(file), "Search fixture.pdf", onBack = {})
                }
            }
            compose.waitUntil(20_000) {
                compose.onAllNodesWithContentDescription("Search Document").fetchSemanticsNodes().size == 1
            }
            compose.onNodeWithContentDescription("Search Document").performClick()
            compose.onNodeWithTag("pdf_search_input").performTextReplacement("needle")
            compose.waitUntil(12_000) { compose.onAllNodesWithText("1 of 3").fetchSemanticsNodes().size == 1 }
            compose.onNodeWithTag("pdf_search_next").performClick()
            compose.onNodeWithTag("pdf_search_count").assertIsDisplayed()
            compose.onNodeWithTag("pdf_search_marks").assertDoesNotExist()
            val bar = compose.onNodeWithTag("pdf_search_bar").fetchSemanticsNode().boundsInRoot
            val image = compose.onRoot().captureToImage().toPixelMap()
            val start = (bar.bottom.toInt() + 2).coerceIn(0, image.height - 1)
            val end = image.height * 5 / 6
            val xEnd = image.width * 9 / 10
            var amber = 0
            var yellow = 0
            for (y in start until end) for (x in 0 until xEnd) {
                val pixel = image[x, y]
                if (pixel.red > .95f && pixel.green in .62f..0.72f && pixel.blue in .18f..0.31f) amber++
                if (pixel.red > .95f && pixel.green in .88f..0.97f && pixel.blue in .34f..0.45f) yellow++
            }
            assertTrue("Active match should be visibly amber on the PDF", amber > 15)
            assertTrue("Other visible matches should be yellow on the PDF", yellow > 15)
        } finally { file.delete() }
    }

    @Test fun findJumpsToInkOnADistantMixedSizePageWithoutChangingZoom() {
        val context = compose.activity
        PDFBoxResourceLoader.init(context)
        val file = File.createTempFile("swiffle-find-distant", ".pdf", context.cacheDir)
        try {
            PDDocument().use { document ->
                for (pageNumber in 1..43) {
                    val size = when (pageNumber) {
                        42 -> PDRectangle(420f, 940f)
                        43 -> PDRectangle(360f, 1560f)
                        else -> PDRectangle(360f, 480f)
                    }
                    val page = PDPage(size)
                    document.addPage(page)
                    PDPageContentStream(document, page).use { stream ->
                        stream.beginText()
                        stream.setFont(PDType1Font.HELVETICA_BOLD, 21f)
                        stream.newLineAtOffset(
                            if (pageNumber == 43) 226f else 86f,
                            if (pageNumber == 43) 94f else 270f,
                        )
                        stream.showText(if (pageNumber == 1 || pageNumber == 43) "WAYPOINT" else "Background text")
                        stream.endText()
                    }
                }
                document.save(file)
            }
            compose.setContent {
                OrigamiPDFTheme(darkTheme = false) {
                    PdfCanvasScreen(Uri.fromFile(file), "Distant mixed page.pdf", onBack = {})
                }
            }
            compose.waitUntil(20_000) {
                compose.onAllNodesWithContentDescription("Zoom in").fetchSemanticsNodes().size == 1
            }
            compose.onNodeWithContentDescription("Zoom in").performClick()
            compose.waitUntil(8_000) { compose.onAllNodesWithText("150%").fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithContentDescription("Search Document").performClick()
            compose.onNodeWithTag("pdf_search_input").performTextReplacement("WAYPOINT")
            compose.waitUntil(25_000) { compose.onAllNodesWithText("1 of 2").fetchSemanticsNodes().size == 1 }
            compose.onNodeWithTag("pdf_search_next").performClick()
            compose.onNodeWithTag("pdf_search_count").assertTextEquals("2 of 2")

            fun centeredAmberWithPrintedInk(): Boolean {
                val bar = compose.onNodeWithTag("pdf_search_bar").fetchSemanticsNode().boundsInRoot
                val image = compose.onRoot().captureToImage().toPixelMap()
                val viewportTop = (bar.bottom.toInt() + 6).coerceIn(0, image.height - 1)
                var left = image.width
                var right = 0
                var top = image.height
                var bottom = 0
                var amber = 0
                for (y in viewportTop until image.height - 5) for (x in 0 until image.width) {
                    val c = image[x, y]
                    if (c.red > .95f && c.green in .62f..0.72f && c.blue in .18f..0.31f) {
                        amber++
                        left = minOf(left, x)
                        right = maxOf(right, x)
                        top = minOf(top, y)
                        bottom = maxOf(bottom, y)
                    }
                }
                if (amber < 40 || right - left < 40) return false
                val center = (top + bottom) * .5f
                val viewportHeight = image.height - viewportTop
                if (kotlin.math.abs(center - (viewportTop + viewportHeight * .5f)) > viewportHeight * .15f) return false
                var ink = 0
                for (y in top..bottom) for (x in left..right) {
                    val c = image[x, y]
                    if (c.red < .12f && c.green < .12f && c.blue < .12f) ink++
                }
                return ink > 40
            }
            compose.waitUntil(14_000) { centeredAmberWithPrintedInk() }
            assertTrue("Jump must retain 150% zoom", compose.onAllNodesWithText("150%").fetchSemanticsNodes().isNotEmpty())
            compose.onNodeWithTag("pdf_search_previous").performClick()
            compose.onNodeWithTag("pdf_search_count").assertTextEquals("1 of 2")
            compose.waitUntil(14_000) { centeredAmberWithPrintedInk() }
        } finally { file.delete() }
    }

    @Test
    fun realMlKitSearchFindsImageOnlyWordsAndReturnsInkAlignedBoxes() = runBlocking(Dispatchers.IO) {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val file = scanFixture()
        try {
            val uri = Uri.fromFile(file)
            requireNotNull(openPdfFindSource(context, uri, null)).use { text ->
                assertTrue(text.find(1, "offline search").isEmpty())
                assertTrue(!text.hasUsableText(1))
            }
            val cache = PdfScanFindCache()
            requireNotNull(PdfScanFindSource.open(context, uri, null, cache)).use { scan ->
                val matches = scan.find(1, "OFFLINE   SEARCH")
                assertEquals(2, matches.size)
                val first = matches.first().bounds.single()
                val second = matches.last().bounds.single()
                assertTrue("Line 1 must land on the actual printed phrase, not the margin",
                    first.x in 63f..80f && first.y - first.h in 240f..282f && first.y in 280f..303f)
                assertTrue("Line 2 must get its own box", second.y - first.y in 90f..112f)
                assertTrue(first.w in 200f..390f)
                assertEquals(2, scan.find(1, "search").size)
                assertEquals(1, cache.snapshot().size)
            }
        } finally { file.delete() }
    }

    @Test fun mlKitCanBorrowTheVisibleRasterWithoutRerenderingOrRecyclingIt() = runBlocking(Dispatchers.IO) {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        // The file does not contain "visible raster"; only the borrowed pixels do.
        val file = fixture()
        val bitmap = Bitmap.createBitmap(900, 1_500, Bitmap.Config.ARGB_8888)
        try {
            bitmap.eraseColor(android.graphics.Color.WHITE)
            val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                color = android.graphics.Color.BLACK
                textSize = 88f
            }
            android.graphics.Canvas(bitmap).drawText("VISIBLE RASTER", 110f, 500f, paint)
            val raster = PdfFindReaderRaster(bitmap, 300f, 500f)
            requireNotNull(PdfScanFindSource.open(context, Uri.fromFile(file), null, PdfScanFindCache())).use { scan ->
                val hit = scan.find(1, "visible raster", raster).single()
                val bounds = hit.bounds.single()
                assertTrue("Use ink coordinates from the already rendered page",
                    bounds.x in 34f..41f && bounds.y in 160f..175f && bounds.w in 195f..252f)
            }
            assertTrue("Find must not recycle pixels still owned by the reader", !bitmap.isRecycled)
        } finally {
            bitmap.recycle()
            file.delete()
        }
    }

    @Test
    fun readerFindUsesMlKitAutomaticallyForImageOnlyPage() {
        val file = scanFixture()
        try {
            compose.setContent {
                OrigamiPDFTheme(darkTheme = false) {
                    PdfCanvasScreen(Uri.fromFile(file), "Scanned Find test.pdf", onBack = {})
                }
            }
            compose.waitUntil(20_000) {
                compose.onAllNodesWithContentDescription("Search Document").fetchSemanticsNodes().size == 1
            }
            compose.onNodeWithContentDescription("Search Document").performClick()
            compose.onNodeWithTag("pdf_search_input").performTextReplacement("offline search")
            compose.waitUntil(24_000) { compose.onAllNodesWithText("1 of 2").fetchSemanticsNodes().size == 1 }
            compose.onNodeWithTag("pdf_search_scan_mode").assertIsDisplayed().performClick()
            compose.waitUntil(24_000) { compose.onAllNodesWithText("1 of 2").fetchSemanticsNodes().size == 1 }
            compose.onNodeWithTag("pdf_search_next").performClick()
            compose.onNodeWithTag("pdf_search_count").assertTextEquals("2 of 2")
            val bar = compose.onNodeWithTag("pdf_search_bar").fetchSemanticsNode().boundsInRoot
            val pixels = compose.onRoot().captureToImage().toPixelMap()
            var amber = 0
            for (y in (bar.bottom.toInt() + 2).coerceAtMost(pixels.height) until pixels.height * 9 / 10) {
                for (x in 0 until pixels.width * 9 / 10) {
                    val px = pixels[x, y]
                    if (px.red > .95f && px.green in .62f..0.72f && px.blue in .18f..0.31f) amber++
                }
            }
            assertTrue("An OCR hit should paint amber inside the visible document", amber > 15)
        } finally { file.delete() }
    }

    private fun scanFixture(): File {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        PDFBoxResourceLoader.init(context)
        val file = File.createTempFile("swiffle-image-only", ".pdf", context.cacheDir)
        val bitmap = Bitmap.createBitmap(612, 792, Bitmap.Config.ARGB_8888)
        try {
            bitmap.eraseColor(android.graphics.Color.WHITE)
            val canvas = android.graphics.Canvas(bitmap)
            val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                color = android.graphics.Color.BLACK
                textSize = 35f
                typeface = android.graphics.Typeface.create("sans-serif", android.graphics.Typeface.BOLD)
            }
            canvas.drawText("OFFLINE SEARCH", 70f, 291f, paint)
            canvas.drawText("OFFLINE SEARCH", 70f, 391f, paint)
            PDDocument().use { doc ->
                val page = PDPage(PDRectangle.LETTER)
                doc.addPage(page)
                val image = LosslessFactory.createFromImage(doc, bitmap)
                PDPageContentStream(doc, page).use { it.drawImage(image, 0f, 0f, 612f, 792f) }
                doc.save(file)
            }
        } finally { bitmap.recycle() }
        return file
    }

    private fun fixture(): File {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        PDFBoxResourceLoader.init(context)
        val file = File.createTempFile("reader-find", ".pdf", context.cacheDir)
        PDDocument().use { doc ->
            for (index in 0..1) {
                val page = PDPage(PDRectangle(360f, 500f))
                page.cropBox = PDRectangle(24f, 36f, 320f, 420f)
                if (index == 1) page.rotation = 90
                doc.addPage(page)
                PDPageContentStream(doc, page).use { stream ->
                    val rows = if (index == 0) listOf("Swiffle needle", "Another needle", "Swiffle", "Engine") else listOf("Rotated needle")
                    for ((row, text) in rows.withIndex()) {
                        stream.beginText()
                        stream.setFont(PDType1Font.HELVETICA, 18f)
                        stream.newLineAtOffset(50f, 411f - row * 48f)
                        stream.showText(text)
                        stream.endText()
                    }
                }
            }
            doc.save(file)
        }
        return file
    }
}
