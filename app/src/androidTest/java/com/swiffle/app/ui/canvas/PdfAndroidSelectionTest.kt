package com.swiffle.app.ui.canvas

import android.accessibilityservice.AccessibilityServiceInfo
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.net.Uri
import android.os.Build
import android.os.SystemClock
import android.text.Spanned
import android.text.style.ImageSpan
import android.view.InputDevice
import android.view.Menu
import android.view.MotionEvent
import android.view.View
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.PopupMenu
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.size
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
            assertEquals("Ask Swiffle", askItem.title.toString().trim())
            val richTitle = askItem.title as Spanned
            val logo = richTitle.getSpans(0, richTitle.length, ImageSpan::class.java).single()
            assertEquals("Place the logo before the text", 0, richTitle.getSpanStart(logo))
            assertEquals("Copy remains a first-class native action", copy, menu.findItem(android.R.id.copy))
            assertEquals("AI Writer is retained for overflow", writer, menu.findItem(writer.itemId))
            assertTrue("Do not duplicate app actions when WebView invalidates the menu", !ask.apply(menu, requireCopy = true))
        }
    }

    @Test fun swiffleLogoCentersInTheSelectionRowWithDifferentFontMetrics() {
        compose.runOnUiThread {
            val context = compose.activity
            val menu = PopupMenu(context, View(context)).menu
            PdfNativeAskMenu(context).apply(menu)
            val title = requireNotNull(menu.findItem(ASK_SWIFFLE_SELECTION_ID)).title as Spanned
            val logo = title.getSpans(0, title.length, ImageSpan::class.java).single()
            val bitmap = Bitmap.createBitmap(180, 120, Bitmap.Config.ARGB_8888)
            try {
                val canvas = Canvas(bitmap)
                val paint = Paint(Paint.ANTI_ALIAS_FLAG)
                for ((fontSize, top, baseline, bottom) in listOf(
                    listOf(22, 12, 40, 48),
                    listOf(34, 23, 64, 81),
                )) {
                    bitmap.eraseColor(Color.TRANSPARENT)
                    paint.textSize = fontSize.toFloat()
                    val metrics = Paint.FontMetricsInt()
                    val width = logo.getSize(paint, title, 0, 1, metrics)
                    val expected = paint.fontMetricsInt
                    assertTrue("Do not shift the text baseline to fit the icon",
                        kotlin.math.abs(expected.ascent + expected.descent - metrics.ascent - metrics.descent) <= 1)
                    logo.draw(canvas, title, 0, 1, 11f, top, baseline, bottom, paint)
                    val ink = (0 until bitmap.height).filter { yy ->
                        (11 until 11 + width).any { xx -> Color.alpha(bitmap.getPixel(xx, yy)) > 180 }
                    }
                    assertTrue("Logo must be drawn before the label", ink.isNotEmpty())
                    val center = (ink.first() + ink.last() + 1) / 2f
                    assertEquals("Center the visible logo in the row, not on its baseline",
                        (top + bottom) / 2f, center, 1f)
                }
            } finally {
                bitmap.recycle()
            }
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

    @Test fun regularPdfHandlesCopyAndAskFollowTheDraggedRange() {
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
            val rootOrigin = Offset(origin[0] + bounds.left, origin[1] + bounds.top)
            val press = rootOrigin + Offset(bounds.width / 2f, y + 4f)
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
            fun find(node: AccessibilityNodeInfo?, label: String): AccessibilityNodeInfo? {
                if (node == null) return null
                if (node.text?.toString()?.trim().equals(label, true) ||
                    node.contentDescription?.toString()?.trim().equals(label, true)) return node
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
            fun handle(left: Boolean): Offset? {
                val image = compose.onRoot().captureToImage().toPixelMap()
                val center = image.width / 2
                val xs = if (left) image.width / 12 until center else center until image.width * 11 / 12
                // Scan below the printed baseline. The only saturated cerise
                // pixels in the fixture should be the live handle bulbs.
                var sx = 0f
                var sy = 0f
                var count = 0
                for (yy in (y + 12).coerceAtMost(image.height) until (y + 95).coerceAtMost(image.height)) {
                    for (xx in xs) {
                        val c = image[xx, yy]
                        if (c.red > .66f && c.green < .34f && c.blue > .24f && c.blue < .58f) {
                            sx += xx
                            sy += yy
                            count++
                        }
                    }
                }
                return if (count < 12) null else rootOrigin + Offset(sx / count, sy / count)
            }
            fun drag(left: Boolean) {
                var from: Offset? = null
                compose.waitUntil(8_000) { handle(left).also { from = it } != null }
                val start = requireNotNull(from)
                val target = Offset(rootOrigin.x + bounds.width * (if (left) .12f else .88f), start.y)
                val down = SystemClock.uptimeMillis()
                event(MotionEvent.ACTION_DOWN, start, down)
                for (i in 1..15) {
                    SystemClock.sleep(20)
                    event(MotionEvent.ACTION_MOVE, start + (target - start) * (i / 15f), down)
                }
                event(MotionEvent.ACTION_UP, target, down)
                compose.waitUntil(8_000) {
                    val moved = handle(left)
                    moved != null && (if (left) start.x - moved.x else moved.x - start.x) > bounds.width * .03f
                }
            }
            fun selectPhrase() {
                tap(press, hold = true)
                compose.waitUntil(10_000) { menuPoint("Ask Swiffle") != null }
                drag(left = true)
                drag(left = false)
            }

            selectPhrase()
            pressMenu(compose.activity.getText(android.R.string.copy).toString())
            val clipboard = compose.activity.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            compose.waitUntil(8_000) {
                compose.runOnUiThread { clipboard.primaryClip?.getItemAt(0)?.text?.toString() == "LEFT SWIFFLE RIGHT" }
            }
            compose.waitUntil(8_000) { menuPoint("Ask Swiffle") == null }
            // Dismiss Android's clipboard overlay before starting a new selection.
            tap(Offset(press.x, rootOrigin.y + bounds.height * .72f))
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

    @Test fun redMultilineShadeStaysOnPrintedTextAndPreservesBlackInk() {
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
            val first = model.words.first { it.lineIndex == 0 && it != model.words.first() }
            val last = model.words.filter { it.lineIndex == 2 }[1]
            val controller = SelectionController()
            controller.setSelection(1, model,
                Endpoint(0, 0, first.glyphStart - model.lines[0].glyphStart),
                Endpoint(0, 2, last.glyphEnd - model.lines[2].glyphStart))
            val bands = controller.activeBands
            assertEquals("The selected range should shade only three printed rows", 3, bands.size)
            assertTrue("First row only starts at the selected word", bands.first().left > 74f)
            val middle = bands[1]
            assertTrue("The middle line is inset", middle.left >= 119f && middle.right < 268f)
            compose.setContent {
                androidx.compose.foundation.Canvas(
                    with(androidx.compose.ui.platform.LocalDensity.current) {
                        androidx.compose.ui.Modifier.size(360.toDp(), 500.toDp())
                    },
                ) {
                    drawRect(androidx.compose.ui.graphics.Color.White)
                    drawRect(androidx.compose.ui.graphics.Color.Black,
                        topLeft = Offset((middle.left + middle.right) / 2f, (middle.top + middle.bottom) / 2f),
                        size = androidx.compose.ui.geometry.Size(2f, 2f))
                    HighlightRenderer.draw(this, bands, 1f, 1f, 0f, 0f, SelectionTheme.SelectionFill)
                }
            }
            val pixels = compose.onRoot().captureToImage().toPixelMap()
            val x = ((middle.left + middle.right) / 2f).toInt() + 1
            val y = ((middle.top + middle.bottom) / 2f).toInt() + 1
            val white = androidx.compose.ui.graphics.Color.White
            assertEquals(white, pixels[30, y])
            assertEquals(white, pixels[330, y])
            assertEquals(white, pixels[x, ((bands[0].bottom + middle.top) / 2f).toInt()])
            val shade = pixels[x + 4, y]
            assertTrue("The shade must be red, not blue", shade.red > shade.blue && shade.blue > shade.green)
            assertEquals(androidx.compose.ui.graphics.Color.Black, pixels[x, y])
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
