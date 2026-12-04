package com.swiffle.app.ui.canvas

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class PdfEdgePageScrubberUiTest {
    @get:Rule val compose = createComposeRule()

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

    @Test fun leavesSinglePageReadingAreaUnchanged() {
        compose.setContent {
            Box(Modifier.size(220.dp, 360.dp)) {
                PdfEdgePageScrubber(1, 1, true, false, {})
            }
        }
        compose.onNodeWithTag("pdf-edge-scrubber").assertDoesNotExist()
    }
}
