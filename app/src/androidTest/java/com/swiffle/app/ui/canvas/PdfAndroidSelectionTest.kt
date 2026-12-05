package com.swiffle.app.ui.canvas

import android.content.ClipboardManager
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import androidx.activity.ComponentActivity
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onRoot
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
            val windowBounds = compose.onRoot().fetchSemanticsNode().boundsInWindow
            val point = requireNotNull(touch)
            val decorOnScreen = compose.runOnUiThread {
                IntArray(2).also(compose.activity.window.decorView::getLocationOnScreen)
            }
            val eventX = decorOnScreen[0] + windowBounds.left + point.x
            val eventY = decorOnScreen[1] + windowBounds.top + point.y
            val automation = InstrumentationRegistry.getInstrumentation().uiAutomation
            val down = SystemClock.uptimeMillis()
            for (action in listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP)) {
                if (action == MotionEvent.ACTION_UP) {
                    // The held touch needs both the Compose clock and Android's real input time.
                    compose.mainClock.advanceTimeBy(850)
                    Thread.sleep(850)
                }
                val event = MotionEvent.obtain(down, SystemClock.uptimeMillis(), action, eventX, eventY, 0)
                try {
                    event.source = InputDevice.SOURCE_TOUCHSCREEN
                    assertTrue(automation.injectInputEvent(event, true))
                } finally { event.recycle() }
            }

            fun nativeTextView(node: View): PdfNativeSelectionView? = when (node) {
                is PdfNativeSelectionView -> node
                is ViewGroup -> (0 until node.childCount).firstNotNullOfOrNull { nativeTextView(node.getChildAt(it)) }
                else -> null
            }
            fun layer() = nativeTextView(compose.activity.window.decorView)
            var diagnostic = "No native selection view attached"
            try { compose.waitUntil(15_000) {
                compose.runOnUiThread {
                    val view = layer()
                    val range = view?.let { it.selectionStart to it.selectionEnd }
                    if (view != null) {
                        diagnostic = "layer focus=${view.hasFocus()} size=${view.width}x${view.height} range=$range mode=${view.selectionMode != null}"
                    }
                    range != null && range.first >= 0 && range.second > range.first &&
                        view.selectionMode?.menu?.findItem(ASK_SWIFFLE_SELECTION_ID)?.title == "Ask Swiffle"
                }
            } } catch (error: Throwable) {
                val report = "Native text selection did not open at ($eventX,$eventY). $diagnostic"
                android.util.Log.e("SwiffleSelectionQA", report)
                throw AssertionError(report, error)
            }
            compose.runOnUiThread {
                val view = requireNotNull(layer())
                assertTrue(view.isTextSelectable)
                assertEquals("SWIFFLE", view.text.subSequence(view.selectionStart, view.selectionEnd).toString())
                assertTrue(view.onTextContextMenuItem(android.R.id.copy))
            }
            val clipboard = compose.activity.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            compose.waitUntil(8_000) {
                compose.runOnUiThread { clipboard.primaryClip?.getItemAt(0)?.text?.toString() == "SWIFFLE" }
            }
        } finally {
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
