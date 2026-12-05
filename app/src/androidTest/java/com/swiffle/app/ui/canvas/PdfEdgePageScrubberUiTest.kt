package com.swiffle.app.ui.canvas

import android.graphics.pdf.PdfDocument
import android.net.Uri
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextEquals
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
                compose.onAllNodesWithTag("pdf-edge-scrubber-label").fetchSemanticsNodes().size == 1
            }
            compose.onNodeWithTag("pdf-edge-scrubber-label").assertTextEquals("1")
                .performTouchInput { click(center) }
            compose.onNodeWithTag("pdf_jump_page_input").assertIsDisplayed().performTextReplacement("6")
            compose.onNodeWithTag("pdf_jump_submit").performSemanticsAction(SemanticsActions.OnClick)
            compose.waitUntil(10_000) {
                runCatching { compose.onNodeWithTag("pdf-edge-scrubber-label").assertTextEquals("6") }.isSuccess
            }
        } finally {
            pdf.delete()
        }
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
