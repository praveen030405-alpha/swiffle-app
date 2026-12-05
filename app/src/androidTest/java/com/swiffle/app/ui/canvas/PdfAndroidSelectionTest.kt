package com.swiffle.app.ui.canvas

import android.accessibilityservice.AccessibilityServiceInfo
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Rect
import android.net.Uri
import android.os.Build
import android.os.SystemClock
import android.text.Selection
import android.text.Spannable
import android.view.InputDevice
import android.view.Menu
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.PopupMenu
import androidx.activity.ComponentActivity
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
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

    @Test fun bothPdfSurfacesShareBrandedAskWithoutRemovingNativeActions() {
        compose.runOnUiThread {
            val context = compose.activity
            val menu = PopupMenu(context, View(context)).menu
            val ask = PdfNativeAskMenu(context)
            assertTrue("XFA must not add Ask to an insertion-only menu", !ask.apply(menu, requireCopy = true))
            val copy = menu.add(Menu.NONE, android.R.id.copy, 0, android.R.string.copy)
            val writer = menu.add(Menu.NONE, 1331, 4, "AI Writer")
            assertTrue(ask.apply(menu, requireCopy = true))
            val askItem = requireNotNull(menu.findItem(ASK_SWIFFLE_SELECTION_ID))
            assertEquals("Ask Swiffle", askItem.title.toString())
            assertNotNull("Ask Swiffle carries the Swiffle brand mark", askItem.icon)
            assertEquals("Copy remains a first-class native action", copy, menu.findItem(android.R.id.copy))
            assertEquals("AI Writer is retained for overflow", writer, menu.findItem(writer.itemId))
            assertTrue("Do not duplicate app actions when WebView invalidates the menu", !ask.apply(menu, requireCopy = true))
        }
    }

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

    @Test fun regularPdfHandlesCopyAndAskFollowTheDraggedRange() {
        org.junit.Assume.assumeTrue(Build.VERSION.SDK_INT >= 29)
        val file = fixture("LEFT SWIFFLE RIGHT")
        val automation = InstrumentationRegistry.getInstrumentation().uiAutomation
        val oldFlags = automation.serviceInfo.flags
        automation.serviceInfo = automation.serviceInfo.apply {
            flags = flags or AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS
        }
        try {
            compose.setContent {
                OrigamiPDFTheme(darkTheme = false) {
                    PdfCanvasScreen(Uri.fromFile(file), "Selection handles.pdf", onBack = {})
                }
            }
            var y = 0
            compose.waitUntil(20_000) {
                val image = compose.onRoot().captureToImage().toPixelMap()
                y = (image.height / 3 until image.height * 3 / 4).firstOrNull { yy ->
                    (image.width * 43 / 100 until image.width * 57 / 100).count { xx ->
                        image[xx, yy].let { it.red < .12f && it.green < .12f && it.blue < .12f }
                    } > image.width / 60
                } ?: 0
                y > 0
            }
            val bounds = compose.onRoot().fetchSemanticsNode().boundsInWindow
            val origin = compose.runOnUiThread {
                IntArray(2).also(compose.activity.window.decorView::getLocationOnScreen)
            }
            val press = Offset(origin[0] + bounds.center.x, origin[1] + bounds.top + y + 4f)
            fun event(action: Int, point: Offset, down: Long) {
                val e = MotionEvent.obtain(down, SystemClock.uptimeMillis(), action, point.x, point.y, 0)
                try {
                    e.source = InputDevice.SOURCE_TOUCHSCREEN
                    assertTrue("Expected touchscreen injection", automation.injectInputEvent(e, true))
                } finally { e.recycle() }
            }
            fun tap(point: Offset, hold: Boolean = false) {
                val down = SystemClock.uptimeMillis()
                event(MotionEvent.ACTION_DOWN, point, down)
                if (hold) {
                    compose.mainClock.advanceTimeBy(850)
                    Thread.sleep(850)
                }
                event(MotionEvent.ACTION_UP, point, down)
            }
            fun locate(node: View): PdfNativeSelectionView? = when (node) {
                is PdfNativeSelectionView -> node
                is ViewGroup -> (0 until node.childCount).firstNotNullOfOrNull { locate(node.getChildAt(it)) }
                else -> null
            }
            fun layer() = locate(compose.activity.window.decorView)
            fun selectionIs(expected: String): Boolean = compose.runOnUiThread {
                val view = layer() ?: return@runOnUiThread false
                val from = view.selectionStart
                val to = view.selectionEnd
                view.selectionMode != null && from >= 0 && to > from &&
                    view.text.subSequence(from, to).toString() == expected
            }
            fun find(node: AccessibilityNodeInfo?, label: String): AccessibilityNodeInfo? {
                if (node == null) return null
                if (node.text?.toString().equals(label, true) ||
                    node.contentDescription?.toString().equals(label, true)) return node
                return (0 until node.childCount).firstNotNullOfOrNull { find(node.getChild(it), label) }
            }
            fun menuPoint(label: String): Offset? = automation.windows.firstNotNullOfOrNull {
                find(it.root, label)?.let { node ->
                    val rect = Rect()
                    node.getBoundsInScreen(rect)
                    if (rect.isEmpty) null else Offset(rect.exactCenterX(), rect.exactCenterY())
                }
            }
            fun pressMenu(label: String) {
                var point: Offset? = null
                compose.waitUntil(10_000) { menuPoint(label).also { point = it } != null }
                tap(requireNotNull(point))
            }
            fun handle(start: Boolean, targetIndex: Int) {
                // Compute the anchor from the real Android layout, using the LTR Android
                // handle hotspot, then drag its visible bulb with touchscreen events.
                val (from, target) = compose.runOnUiThread {
                    val view = requireNotNull(layer())
                    val layout = requireNotNull(view.layout)
                    val off = if (start) view.selectionStart else view.selectionEnd
                    val pos = IntArray(2).also(view::getLocationOnScreen)
                    val drawable = requireNotNull(
                        if (start) view.textSelectHandleLeft else view.textSelectHandleRight
                    ) { "Android did not expose the native selection handle drawable" }
                    val dx = (if (start) -1f else 1f) * drawable.intrinsicWidth / 4f
                    val dy = drawable.intrinsicHeight * .55f
                    val x = pos[0] + view.totalPaddingLeft + layout.getPrimaryHorizontal(off) - view.scrollX
                    val yy = pos[1] + view.totalPaddingTop +
                        layout.getLineBottom(layout.getLineForOffset(off)) - view.scrollY
                    val move = layout.getPrimaryHorizontal(targetIndex) - layout.getPrimaryHorizontal(off)
                    Offset(x + dx, yy + dy) to Offset(x + dx + move, yy + dy)
                }
                val down = SystemClock.uptimeMillis()
                event(MotionEvent.ACTION_DOWN, from, down)
                for (step in 1..18) {
                    SystemClock.sleep(25)
                    event(MotionEvent.ACTION_MOVE, from + (target - from) * (step / 18f), down)
                }
                SystemClock.sleep(170)
                event(MotionEvent.ACTION_UP, target, down)
            }
            @Suppress("DEPRECATION")
            fun selectPhrase() {
                tap(press, hold = true)
                compose.waitUntil(15_000) { selectionIs("SWIFFLE") }
                handle(start = true, targetIndex = 0)
                compose.waitUntil(8_000) { selectionIs("LEFT SWIFFLE") }
                val end = compose.runOnUiThread { requireNotNull(layer()).text.length }
                handle(start = false, targetIndex = end)
                compose.waitUntil(8_000) { selectionIs("LEFT SWIFFLE RIGHT") }
            }

            selectPhrase()
            pressMenu(compose.activity.getText(android.R.string.copy).toString())
            val clipboard = compose.activity.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            compose.waitUntil(8_000) {
                compose.runOnUiThread { clipboard.primaryClip?.getItemAt(0)?.text?.toString() == "LEFT SWIFFLE RIGHT" }
            }

            // Android displays a transient system clipboard overlay. A first touch
            // can dismiss that window instead of starting selection in the reader.
            // Wait until Copy closes its action mode, then dismiss the system overlay
            // with a separate short tap before the next real long-press.
            compose.waitUntil(8_000) { compose.runOnUiThread { layer() == null } }
            tap(Offset(press.x, origin[1] + bounds.top + bounds.height * .72f))
            SystemClock.sleep(750)
            compose.waitForIdle()
            selectPhrase()
            pressMenu("Ask Swiffle")
            compose.waitUntil(15_000) {
                compose.onAllNodesWithText("LEFT SWIFFLE RIGHT", substring = true).fetchSemanticsNodes().isNotEmpty()
            }
        } finally {
            automation.serviceInfo = automation.serviceInfo.apply { flags = oldFlags }
            file.delete()
        }
    }

    @Test fun nativeMultilineShadeStaysOnPrintedTextAndPreservesBlackInk() {
        val context = compose.activity
        PDFBoxResourceLoader.init(context)
        val pdf = File.createTempFile("swiffle-multiline-selection", ".pdf", context.cacheDir)
        try {
            PDDocument().use { doc ->
                val page = PDPage(PDRectangle(360f, 500f))
                doc.addPage(page)
                PDPageContentStream(doc, page).use { stream ->
                    listOf("FIRST SELECTED WORDS", "SHORT MIDDLE", "LAST SELECTED WORDS")
                        .forEachIndexed { row, words ->
                            stream.beginText()
                            stream.setFont(PDType1Font.HELVETICA_BOLD, 16f)
                            stream.newLineAtOffset(if (row == 1) 120f else 74f, 345f - 45f * row)
                            stream.showText(words)
                            stream.endText()
                        }
                }
                doc.save(pdf)
            }
            val model = requireNotNull(readSelectionGeometry(context, Uri.fromFile(pdf), 1, null))
            val word = model.words.first()
            val glyph = model.glyphs[word.glyphStart]
            val layer = requireNotNull(PdfNativeTextLayer.build(
                model, Offset.Zero, 1f, 1f, 360f, 500f,
                Offset((glyph.left + glyph.right) / 2f, (glyph.top + glyph.bottom) / 2f),
                androidx.compose.ui.geometry.Rect(0f, 0f, 360f, 500f),
            ))
            val text = layer.text.toString()
            val first = text.indexOf("SELECTED")
            val end = text.lastIndexOf(" WORDS")
            assertTrue("The selection must span unequal lines", first > 0 && end > first)
            val bands = layer.selectionBounds(first, end)
            assertEquals("The selected range should shade only three printed rows", 3, bands.size)
            assertTrue("First row only starts at the selected word", bands.first().left > 74f)
            val middle = bands[1]
            val y = middle.center.y.toInt()
            val inkX = middle.center.x.toInt()
            val paperX = inkX + 4
            assertTrue("The middle line is inset", middle.left >= 119f && middle.right < 268f)
            compose.runOnUiThread {
                val view = PdfNativeSelectionView(context, layer, {}, { _, _ -> }, {})
                assertEquals("Do not use the framework's edge-to-edge shade", Color.TRANSPARENT, view.highlightColor)
                Selection.setSelection(view.text as Spannable, first, end)
                val specW = View.MeasureSpec.makeMeasureSpec(360, View.MeasureSpec.EXACTLY)
                val specH = View.MeasureSpec.makeMeasureSpec(500, View.MeasureSpec.EXACTLY)
                view.measure(specW, specH)
                view.layout(0, 0, 360, 500)
                val target = Bitmap.createBitmap(360, 500, Bitmap.Config.ARGB_8888)
                try {
                    target.eraseColor(Color.WHITE)
                    target.setPixel(inkX, y, Color.BLACK)
                    view.draw(Canvas(target))
                    assertEquals("Left page margin must remain unpainted", Color.WHITE, target.getPixel(30, y))
                    assertEquals("Right page margin must remain unpainted", Color.WHITE, target.getPixel(330, y))
                    val gapY = ((bands[0].bottom + middle.top) / 2f).toInt()
                    assertEquals("Blank space between lines must remain unpainted", Color.WHITE, target.getPixel(inkX, gapY))
                    assertTrue("The selected middle row must show a visible shade", target.getPixel(paperX, y) != Color.WHITE)
                    assertEquals("Selection must not fade black text", Color.BLACK, target.getPixel(inkX, y))
                } finally { target.recycle() }
            }
        } finally { pdf.delete() }
    }

    private fun fixture(text: String = "SWIFFLE"): File {
        val context = compose.activity
        PDFBoxResourceLoader.init(context)
        val file = File.createTempFile("swiffle-native-selection", ".pdf", context.cacheDir)
        PDDocument().use { doc ->
            val page = PDPage(PDRectangle(360f, 500f))
            doc.addPage(page)
            PDPageContentStream(doc, page).use { stream ->
                stream.beginText()
                val size = if (text == "SWIFFLE") 34f else 26f
                val left = if (text == "SWIFFLE") 104f else
                    (360f - PDType1Font.HELVETICA_BOLD.getStringWidth(text) * size / 1000f) / 2f
                stream.setFont(PDType1Font.HELVETICA_BOLD, size)
                stream.newLineAtOffset(left, 308f)
                stream.showText(text)
                stream.endText()
            }
            doc.save(file)
        }
        return file
    }
}
