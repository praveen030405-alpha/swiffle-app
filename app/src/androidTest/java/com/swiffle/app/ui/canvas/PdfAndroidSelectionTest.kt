package com.swiffle.app.ui.canvas

import android.accessibilityservice.AccessibilityServiceInfo
import android.content.ClipboardManager
import android.content.Context
import android.net.Uri
import android.os.Build
import android.view.accessibility.AccessibilityNodeInfo
import androidx.activity.ComponentActivity
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performTouchInput
import androidx.test.platform.app.InstrumentationRegistry
import com.swiffle.app.theme.OrigamiPDFTheme
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.pdmodel.font.PDType1Font
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class PdfAndroidSelectionTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Test fun androidPdfEngineSelectsPrintedWordOnAndroid15() {
        if (Build.VERSION.SDK_INT < 35) return
        val file = fixture()
        try {
            val word = readAndroidPdfWord(compose.activity, Uri.fromFile(file), null, 1,
                146f, 181f, 360f, 500f)
            assertNotNull(word)
            assertEquals("SWIFFLE", word?.text)
        } finally { file.delete() }
    }

    @Test fun longPressInReaderOpensAndroidFloatingToolbarAndCopiesSelectedWord() {
        val file = fixture()
        val automation = InstrumentationRegistry.getInstrumentation().uiAutomation
        val originalFlags = automation.serviceInfo.flags
        automation.serviceInfo = automation.serviceInfo.apply {
            flags = flags or AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS
        }
        try {
            compose.setContent {
                OrigamiPDFTheme(darkTheme = false) {
                    PdfCanvasScreen(Uri.fromFile(file), "Selection test.pdf", onBack = {})
                }
            }
            compose.waitUntil(20_000) {
                compose.onAllNodesWithContentDescription("Search Document").fetchSemanticsNodes().size == 1
            }
            fun printedWordPoint(): Offset? {
                val pixels = compose.onRoot().captureToImage().toPixelMap()
                for (y in pixels.height / 3 until pixels.height * 3 / 4) {
                    val ink = (pixels.width / 5 until pixels.width * 4 / 5).filter { x ->
                        val c = pixels[x, y]
                        c.red < .12f && c.green < .12f && c.blue < .12f
                    }
                    if (ink.size > pixels.width / 15 && ink.last() - ink.first() < pixels.width * .62f) {
                        return Offset((ink.first() + ink.last()) * .5f, y + 4f)
                    }
                }
                return null
            }
            var touch: Offset? = null
            compose.waitUntil(15_000) { printedWordPoint().also { touch = it } != null }
            compose.onRoot().performTouchInput { longClick(requireNotNull(touch)) }

            fun findText(node: AccessibilityNodeInfo?, title: String): AccessibilityNodeInfo? {
                if (node == null) return null
                if (node.text?.toString() == title && node.isClickable) return node
                return (0 until node.childCount).firstNotNullOfOrNull { findText(node.getChild(it), title) }
            }
            fun find(title: String): AccessibilityNodeInfo? =
                automation.windows.firstNotNullOfOrNull { findText(it.root, title) }

            val copy = compose.activity.getText(android.R.string.copy).toString()
            compose.waitUntil(15_000) { find(copy) != null && find("Ask Swiffle") != null }
            assertTrue(requireNotNull(find(copy)).performAction(AccessibilityNodeInfo.ACTION_CLICK))
            val clipboard = compose.activity.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            compose.waitUntil(8_000) {
                compose.runOnUiThread { clipboard.primaryClip?.getItemAt(0)?.text?.toString() == "SWIFFLE" }
            }
        } finally {
            automation.serviceInfo = automation.serviceInfo.apply { flags = originalFlags }
            file.delete()
        }
    }

    private fun fixture(): File {
        val context = compose.activity
        PDFBoxResourceLoader.init(context)
        val file = File.createTempFile("swiffle-native-selection", ".pdf", context.cacheDir)
        PDDocument().use { doc ->
            val page = PDPage(PDRectangle(360f, 500f))
            doc.addPage(page)
            PDPageContentStream(doc, page).use { stream ->
                stream.beginText()
                stream.setFont(PDType1Font.HELVETICA_BOLD, 34f)
                stream.newLineAtOffset(104f, 308f)
                stream.showText("SWIFFLE")
                stream.endText()
            }
            doc.save(file)
        }
        return file
    }
}
