package com.swiffle.app.ui.canvas

import android.graphics.Bitmap
import android.graphics.pdf.PdfDocument
import android.net.Uri
import androidx.activity.ComponentActivity
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import com.swiffle.app.theme.OrigamiPDFTheme
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import kotlin.math.abs

class PdfEdgePageScrubberUiTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Test fun previewDuringDragAndCommitExactlyOnceOnRelease() {
        val jumps = mutableListOf<Int>()
        val current = mutableIntStateOf(1)
        compose.setContent {
            Box(Modifier.size(220.dp, 360.dp)) {
                PdfEdgePageScrubber(
                    currentPage = current.intValue,
                    pageCount = 64,
                    visible = true,
                    isDark = false,
                    onJumpToPage = { jumps.add(it); current.intValue = it },
                    onOpenJumpSheet = { error("Dragging must not open the jump sheet") },
                    modifier = Modifier.align(Alignment.CenterEnd).fillMaxHeight()
                )
            }
        }
        val thumb = compose.onNodeWithTag("pdf-edge-scrubber").assertIsDisplayed()
        thumb.performTouchInput {
            down(center)
            moveTo(center + Offset(0f, 4f * height))
        }
        compose.runOnIdle { assertEquals(emptyList<Int>(), jumps.toList()) }
        thumb.performTouchInput { up() }
        compose.runOnIdle {
            assertEquals(1, jumps.size)
            assertTrue(jumps.single() in 20..63)
        }
        thumb.performSemanticsAction(SemanticsActions.SetProgress) { set -> set(64f) }
        compose.runOnIdle { assertEquals(64, jumps.last()) }
    }

    @Test fun thumbTracksWithinOnePageWhileNumberStaysTheSame() {
        val progress = mutableFloatStateOf(.10f)
        compose.setContent {
            Box(Modifier.size(220.dp, 360.dp)) {
                PdfEdgePageScrubber(
                    currentPage = 3,
                    pageCount = 10,
                    visible = true,
                    isDark = true,
                    onJumpToPage = { error("Scrolling should not trigger a jump") },
                    onOpenJumpSheet = {},
                    modifier = Modifier.align(Alignment.CenterEnd).fillMaxHeight(),
                    scrollProgress = { progress.floatValue }
                )
            }
        }
        val pill = compose.onNodeWithTag("pdf-edge-scrubber")
        val start = pill.fetchSemanticsNode().boundsInRoot
        compose.runOnIdle { progress.floatValue = .14f }
        val down = pill.fetchSemanticsNode().boundsInRoot.top
        assertTrue(down > start.top)
        pill.assertTextEquals("3")
        compose.runOnIdle { progress.floatValue = .11f }
        assertTrue(pill.fetchSemanticsNode().boundsInRoot.top < down)
        pill.assertTextEquals("3")
    }

    @Test fun nightFilterPaintsWhitePixelsPureBlackAndKeepsInkLegible() {
        val bitmap = Bitmap.createBitmap(16, 8, Bitmap.Config.ARGB_8888).apply {
            eraseColor(android.graphics.Color.WHITE)
            for (y in 0 until height) {
                for (x in width / 2 until width) setPixel(x, y, android.graphics.Color.BLACK)
            }
        }.asImageBitmap()
        compose.setContent {
            Image(
                bitmap = bitmap, contentDescription = null,
                modifier = Modifier.size(80.dp, 40.dp).testTag("night_filter_sample"),
                colorFilter = PdfReadingMode.NIGHT.colorFilter(),
            )
        }
        val pixels = compose.onNodeWithTag("night_filter_sample").captureToImage().toPixelMap()
        assertEquals(Color.Black.toArgb(), pixels[pixels.width / 4, pixels.height / 2].toArgb())
        assertEquals(PdfReadingMode.NIGHT.ink.toArgb(), pixels[pixels.width * 3 / 4, pixels.height / 2].toArgb())
    }

    @Test fun readerPageNumberShowsOnlyCurrentPageAndOpensTheExistingJumpSheet() {
        val pdf = File.createTempFile("scrubber", ".pdf", compose.activity.cacheDir)
        try {
            val doc = PdfDocument()
            try {
                for (number in 1..10) {
                    val page = doc.startPage(PdfDocument.PageInfo.Builder(595, 842, number).create())
                    doc.finishPage(page)
                }
                pdf.outputStream().use(doc::writeTo)
            } finally {
                doc.close()
            }
            compose.setContent {
                OrigamiPDFTheme(darkTheme = false) {
                    PdfCanvasScreen(Uri.fromFile(pdf), "Scrubber test.pdf", onBack = {})
                }
            }
            compose.waitUntil(20_000) {
                compose.onAllNodesWithTag("pdf-edge-scrubber").fetchSemanticsNodes().size == 1
            }
            val thumb = compose.onNodeWithTag("pdf-edge-scrubber")
            val header = compose.onNodeWithTag("pdf-reader-header-row").fetchSemanticsNode().boundsInRoot
            val zoomPill = compose.onNodeWithTag("pdf_reader_unified_pill").fetchSemanticsNode().boundsInRoot
            val density = compose.activity.resources.displayMetrics.density
            assertTrue("The centered dock keeps four full-size touch targets",
                abs(zoomPill.width - 4 * ReaderDockHitSize.value * density) <= 4f &&
                    abs(zoomPill.height - ReaderDockHitSize.value * density) <= 2f)
            val visualTop = thumb.fetchSemanticsNode().boundsInRoot.top + ReaderScrubberVisualInset.value * density
            assertTrue("Pill starts immediately below the header", abs(visualTop - header.bottom - density) <= 2f)
            compose.onNodeWithTag("pdf-edge-scrubber").assertTextEquals("1")
                .performTouchInput { click(center) }
            compose.onNodeWithTag("pdf_jump_page_input").assertIsDisplayed().performTextReplacement("6")
            compose.onNodeWithTag("pdf_jump_submit").performSemanticsAction(SemanticsActions.OnClick)
            compose.waitUntil(10_000) {
                runCatching { compose.onNodeWithTag("pdf-edge-scrubber").assertTextEquals("6") }.isSuccess
            }
            val distance = zoomPill.top + 12f * density - thumb.fetchSemanticsNode().boundsInRoot.center.y
            thumb.performTouchInput {
                down(center)
                moveTo(center + Offset(0f, distance))
                up()
            }
            thumb.assertTextEquals("10")
            val visualBottom = thumb.fetchSemanticsNode().boundsInRoot.bottom - ReaderScrubberVisualInset.value * density
            val zoomVisualTop = zoomPill.top + (ReaderDockHitSize - ReaderDockPillHeight).value * density / 2f
            assertTrue("Pill stops just above the zoom controls", abs(zoomVisualTop - visualBottom - density) <= 2f)

        } finally {
            pdf.delete()
        }
    }

    @Test fun dragAcrossTheNumberUpdatesTheDocumentBeforeRelease() {
        val progress = mutableFloatStateOf(.20f)
        val delivered = mutableListOf<Float>()
        var settles = 0
        var taps = 0
        compose.setContent {
            Box(Modifier.size(220.dp, 360.dp)) {
                PdfEdgePageScrubber(
                    currentPage = 4, pageCount = 12, visible = true, isDark = true,
                    onJumpToPage = { error("Live drag must not run the discrete jump") },
                    onOpenJumpSheet = { taps++ },
                    modifier = Modifier.align(Alignment.CenterEnd).fillMaxHeight(),
                    scrollProgress = { progress.floatValue },
                    onScrubProgress = { delivered += it; progress.floatValue = it },
                    onScrubFinished = { settles++ },
                )
            }
        }
        val pill = compose.onNodeWithTag("pdf-edge-scrubber")
        pill.performTouchInput {
            val numberArea = Offset(center.x * .62f, center.y)
            down(numberArea)
            moveTo(numberArea + Offset(0f, 2f * height))
        }
        compose.runOnIdle {
            assertTrue(delivered.any { it > .20f })
            assertEquals(0, settles)
            assertEquals(0, taps)
        }
        pill.performTouchInput { up() }
        compose.runOnIdle {
            assertEquals(1, settles)
            assertEquals(0, taps)
        }
    }

    @Test fun outlineMeetsScreenEdgeWithoutAVerticalLine() {
        val canvas = Color(0xFF096095)
        compose.setContent {
            Box(Modifier.size(220.dp, 360.dp).background(canvas).testTag("edge-test-canvas")) {
                PdfEdgePageScrubber(1, 10, true, false, {}, {},
                    Modifier.align(Alignment.TopEnd).fillMaxHeight())
            }
        }
        val area = compose.onNodeWithTag("edge-test-canvas")
        val tab = compose.onNodeWithTag("pdf-edge-scrubber").fetchSemanticsNode().boundsInRoot
        val bounds = area.fetchSemanticsNode().boundsInRoot
        assertTrue(abs(bounds.right - tab.right) <= 1f)
        val pixels = area.captureToImage().toPixelMap()
        val middleY = (tab.center.y - bounds.top).toInt()
        val density = compose.activity.resources.displayMetrics.density
        val edgeX = pixels.width - 1
        val bodyX = pixels.width - (12f * density).toInt()
        val fill = Color(0xFFFFF9FB)
        assertEquals(fill, pixels[edgeX, middleY])
        assertEquals(fill, pixels[bodyX, middleY])
        // The top and bottom outline must still continue right up to the screen.
        fun outlineAt(y: Int): Boolean {
            val edge = pixels[edgeX, y]
            val body = pixels[bodyX, y]
            return edge == body && edge.red - edge.green > .25f
        }
        assertTrue((0 until middleY).any(::outlineAt))
        assertTrue((middleY + 1 until pixels.height).any(::outlineAt))
        assertEquals(canvas, pixels[pixels.width - 1, 2])
    }

    @Test fun leavesSinglePageReadingAreaUnchanged() {
        compose.setContent {
            Box(Modifier.size(220.dp, 360.dp)) {
                PdfEdgePageScrubber(1, 1, true, false, {}, {})
            }
        }
        compose.onNodeWithTag("pdf-edge-scrubber").assertDoesNotExist()
    }
}
