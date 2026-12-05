package com.swiffle.app.ui.viewer

import android.net.Uri
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.dp
import com.swiffle.app.theme.OrigamiPDFTheme
import java.io.File
import org.apache.poi.xwpf.usermodel.XWPFDocument
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class FullWidthDocumentViewerTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Test fun markdownFillsReadingWidthAndPreservesTableCells() {
        val markdown = File(compose.activity.cacheDir, "responsive-width.md").apply {
            writeText("# Sample heading\n\n| Item | Amount |\n| --- | --- |\n| Service | 125 |")
        }
        assertResponsiveWidth(markdown, "markdown_reading_surface")
        compose.onNodeWithText("Sample heading").assertIsDisplayed()
        compose.onNodeWithText("125").assertIsDisplayed()
    }

    @Test fun wordFillsReadingWidthAndKeepsDocumentText() {
        val word = File(compose.activity.cacheDir, "responsive-width.docx")
        XWPFDocument().use { document ->
            document.createParagraph().createRun().setText("Sample Word paragraph")
            word.outputStream().use(document::write)
        }
        assertResponsiveWidth(word, "word_reading_surface")
        compose.onNodeWithText("Sample Word paragraph").assertIsDisplayed()
    }

    private fun assertResponsiveWidth(file: File, surfaceTag: String) {
        val narrow = mutableStateOf(false)
        compose.setContent {
            OrigamiPDFTheme(darkTheme = false) {
                Box(Modifier.fillMaxSize().padding(horizontal = if (narrow.value) 28.dp else 0.dp)) {
                    Box(Modifier.fillMaxSize().testTag("available_reader_width")) {
                        UniversalDocumentViewerScreen(Uri.fromFile(file), file.name, onBack = {})
                    }
                }
            }
        }
        compose.waitUntil(timeoutMillis = 10_000) {
            compose.onAllNodesWithTag(surfaceTag, useUnmergedTree = true).fetchSemanticsNodes().size == 1
        }
        fun widthOf(tag: String): Float =
            compose.onNodeWithTag(tag, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot.width

        val initialWidth = widthOf(surfaceTag)
        assertEquals(widthOf("available_reader_width"), initialWidth, 1f)
        compose.runOnIdle { narrow.value = true }
        val narrowWidth = widthOf(surfaceTag)
        assertTrue(narrowWidth < initialWidth)
        assertEquals(widthOf("available_reader_width"), narrowWidth, 1f)
    }
}
