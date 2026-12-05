package com.swiffle.app.ui.canvas

import android.content.Intent
import android.graphics.Color
import android.graphics.Rect
import android.view.View
import android.webkit.WebView
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.core.content.FileProvider
import androidx.test.core.app.ActivityScenario
import androidx.test.espresso.Espresso.onView
import androidx.test.espresso.UiController
import androidx.test.espresso.ViewAction
import androidx.test.espresso.matcher.RootMatchers.isDialog
import androidx.test.espresso.matcher.ViewMatchers.isAssignableFrom
import androidx.test.platform.app.InstrumentationRegistry
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.cos.COSArray
import com.tom_roush.pdfbox.cos.COSDictionary
import com.tom_roush.pdfbox.cos.COSName
import com.tom_roush.pdfbox.cos.COSString
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.common.PDStream
import com.tom_roush.pdfbox.pdmodel.font.PDType1Font
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import org.hamcrest.Matcher
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class PdfXfaOfflineViewerTest {
    @get:Rule val compose = createEmptyComposeRule()

    @Test fun androidReaderOpensOfflineDynamicXfaPagesAndSavedValuesReadOnly() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        PDFBoxResourceLoader.init(context)
        val original = File.createTempFile("offline-xfa-test", ".pdf", context.cacheDir)
        try {
            writeSyntheticDynamicXfa(original)
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", original)
            val intent = Intent(Intent.ACTION_VIEW, uri, context, PdfViewerActivity::class.java)
                .setDataAndType(uri, "application/pdf")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            ActivityScenario.launch<PdfViewerActivity>(intent).use {
                compose.waitUntil(timeoutMillis = 22000) {
                    compose.onAllNodesWithText("Preview form").fetchSemanticsNodes().isNotEmpty()
                }
                compose.onNodeWithText("Preview form").performClick()
                expectRenderedPage(1, "SAVED-XFA-VALUE-139")
                assertPaperPaintsBeyondTheToolbar()
                awaitBrowserCondition(
                    """document.querySelectorAll('.paper').length === 2 &&
                       document.querySelector('.paper[data-page="2"]').offsetTop >
                           document.querySelector('.paper[data-page="1"]').offsetTop"""
                )
                evaluateInReaderDialog(
                    """window.scrollTo(0, window.scrollY + document.querySelector('.paper[data-page="2"]')
                        .getBoundingClientRect().top - document.querySelector('.bar').offsetHeight)"""
                )
                expectRenderedPage(2, "SAVED-XFA-VALUE-607")
                assertPaperPaintsBeyondTheToolbar()
                val activePaper = """document.querySelector('.paper[data-page="2"]')"""
                val oldWidth = evaluateInReaderDialog("$activePaper.clientWidth")!!.toInt()
                evaluateInReaderDialog("document.getElementById('in').click()")
                awaitBrowserCondition("$activePaper.clientWidth > $oldWidth")
                evaluateInReaderDialog("document.getElementById('fit').click()")
                awaitBrowserCondition("Math.abs($activePaper.clientWidth - $oldWidth) <= 1 && document.getElementById('scroll').scrollLeft === 0")
                evaluateInReaderDialog("document.getElementById('prev').click()")
                expectRenderedPage(1, "SAVED-XFA-VALUE-139")
                compose.onNodeWithText("Close").performClick()
            }
        } finally {
            original.delete()
        }
    }

    private fun expectRenderedPage(page: Int, expected: String) {
        awaitBrowserCondition(
            """
                document.querySelector('.paper[data-page="$page"]').dataset.renderedPage === '$page' &&
                document.getElementById('count').textContent === '$page / 2' &&
                [...document.querySelectorAll('.xfaLayer input')].some(
                    field => field.value === '$expected' && field.readOnly
                ) && !document.querySelector('.xfaLayer a[href]') &&
                (() => {
                    const paper = document.querySelector('.paper[data-page="$page"]');
                    const r = paper.getBoundingClientRect();
                    return r.width > 200 && r.height > 240 &&
                        paper.contains(document.elementFromPoint(r.left + r.width / 2, r.top + 160));
                })()
            """.trimIndent()
        )
    }

    private fun assertPaperPaintsBeyondTheToolbar() {
        val bounds = Rect()
        val visualReady = CountDownLatch(1)
        onView(isAssignableFrom(WebView::class.java)).inRoot(isDialog()).perform(object : ViewAction {
            override fun getConstraints(): Matcher<View> = isAssignableFrom(WebView::class.java)
            override fun getDescription(): String = "Locate the native XFA drawing surface on screen"
            override fun perform(uiController: UiController, view: View) {
                val xy = IntArray(2)
                view.getLocationOnScreen(xy)
                bounds.set(xy[0], xy[1], xy[0] + view.width, xy[1] + view.height)
                (view as WebView).postVisualStateCallback(1L, object : WebView.VisualStateCallback() {
                    override fun onComplete(requestId: Long) { visualReady.countDown() }
                })
            }
        })
        assertTrue("WebView must acknowledge a rendered frame", visualReady.await(8, TimeUnit.SECONDS))
        // Probe multiple rows deeper in the viewport, away from form fields near
        // the header. Neither painted text nor the page gap can hide an entire
        // multi-row area of paper, and a clipped white header cannot pass.
        val sampleRows = listOf(.46f, .54f, .62f).map { bounds.top + (bounds.height() * it).toInt() }
        assertTrue("A real page should use the available native viewport", bounds.height() > 400)
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val deadline = android.os.SystemClock.uptimeMillis() + 5000
        var whitePaperRows: Int
        do {
            val screenshot = requireNotNull(instrumentation.uiAutomation.takeScreenshot())
            try {
                val stride = (bounds.width() / 20).coerceAtLeast(1)
                whitePaperRows = sampleRows.count { y ->
                    assertTrue(y in 0 until screenshot.height)
                    (4..16).count { step ->
                        val x = (bounds.left + step * stride).coerceIn(0, screenshot.width - 1)
                        val pixel = screenshot.getPixel(x, y)
                        Color.red(pixel) >= 249 && Color.green(pixel) >= 249 && Color.blue(pixel) >= 249
                    } >= 9
                }
                if (whitePaperRows >= 2) return
                if (android.os.SystemClock.uptimeMillis() >= deadline) {
                    File(instrumentation.targetContext.cacheDir, "xfa-viewport-probe.png").outputStream().use { output ->
                        screenshot.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, output)
                    }
                    break
                }
            } finally { screenshot.recycle() }
            Thread.sleep(200)
        } while (true)
        assertTrue("The form paper, not the blank viewer background, must be painted well below the toolbar; white rows=$whitePaperRows, bounds=$bounds",
            whitePaperRows >= 2)
    }

    private fun awaitBrowserCondition(condition: String) {
        val deadline = android.os.SystemClock.uptimeMillis() + 35000
        do {
            if (evaluateInReaderDialog(condition) == "true") return
            Thread.sleep(120)
        } while (android.os.SystemClock.uptimeMillis() < deadline)
        val status = evaluateInReaderDialog("""
            (() => {
                const s = document.getElementById('scroll');
                return JSON.stringify({
                    status: document.getElementById('status').textContent,
                    count: document.getElementById('count').textContent,
                    viewport: [innerWidth, innerHeight],
                    scroll: [s.clientWidth, s.scrollWidth, s.scrollLeft, window.scrollY],
                    dimensions: Array.from(document.querySelectorAll('.paper'), p => [p.clientWidth, p.clientHeight, p.dataset.renderedPage])
                });
            })()
        """.trimIndent())
        assertEquals("Expected XFA page to become usable; viewer status: $status",
            "true", evaluateInReaderDialog(condition))
    }

    private fun evaluateInReaderDialog(script: String): String? {
        val result = AtomicReference<String>()
        val complete = CountDownLatch(1)
        onView(isAssignableFrom(WebView::class.java)).inRoot(isDialog()).perform(object : ViewAction {
            override fun getConstraints(): Matcher<View> = isAssignableFrom(WebView::class.java)
            override fun getDescription(): String = "Inspect the local XFA preview DOM"
            override fun perform(uiController: UiController, view: View) {
                (view as WebView).evaluateJavascript(script) {
                    result.set(it)
                    complete.countDown()
                }
            }
        })
        assertEquals(true, complete.await(5, TimeUnit.SECONDS))
        val output = result.get()
        assertNotNull(output)
        return output
    }

    private fun writeSyntheticDynamicXfa(destination: File) {
        PDDocument().use { document ->
            val page = PDPage()
            document.addPage(page)
            PDPageContentStream(document, page).use { stream ->
                stream.beginText()
                stream.setFont(PDType1Font.HELVETICA, 11f)
                stream.newLineAtOffset(35f, 735f)
                stream.showText("Please wait...")
                stream.newLineAtOffset(0f, -20f)
                stream.showText("Your PDF viewer may not be able to display this type of document.")
                stream.newLineAtOffset(0f, -20f)
                stream.showText("You can upgrade Adobe Acrobat Reader.")
                stream.endText()
            }
            val packets = COSArray()
            fun packet(label: String, xml: String) {
                val data = PDStream(document)
                data.createOutputStream().use { it.write(xml.toByteArray(Charsets.UTF_8)) }
                packets.add(COSString(label))
                packets.add(data.cosObject)
            }
            packet("preamble", """<?xml version="1.0" encoding="UTF-8"?><xdp:xdp xmlns:xdp="http://ns.adobe.com/xdp/">""")
            packet("template", TEST_TEMPLATE)
            packet(
                "datasets",
                """<xfa:datasets xmlns:xfa="http://www.xfa.org/schema/xfa-data/1.0/"><xfa:data><form1>
                    <First><field1>SAVED-XFA-VALUE-139</field1></First>
                    <Second><field2>SAVED-XFA-VALUE-607</field2></Second>
                    </form1></xfa:data></xfa:datasets>""".trimIndent()
            )
            packet("postamble", "</xdp:xdp>")
            val form = COSDictionary().apply {
                setItem(COSName.FIELDS, COSArray())
                setItem(COSName.getPDFName("XFA"), packets)
            }
            document.documentCatalog.cosObject.apply {
                setItem(COSName.ACRO_FORM, form)
                setBoolean(COSName.getPDFName("NeedsRendering"), true)
            }
            document.save(destination)
        }
    }

    private companion object {
        val TEST_TEMPLATE = """
            <template xmlns="http://www.xfa.org/schema/xfa-template/3.3/">
              <subform name="form1" layout="tb" locale="en_US">
                <pageSet><pageArea name="Page1" id="Page1">
                  <contentArea x="18pt" y="18pt" w="576pt" h="756pt"/>
                  <medium stock="default" short="612pt" long="792pt"/>
                </pageArea></pageSet>
                <subform name="First" w="576pt" layout="tb">
                  <draw name="FirstHeading" w="250pt" h="35pt"><font size="18pt"/><value><text>First form</text></value></draw>
                  <field name="field1" w="300pt" h="40pt"><font typeface="Helvetica" size="14pt"/><ui><textEdit/></ui>
                    <value><text>DEFAULT-XFA-VALUE-ONE</text></value></field>
                </subform>
                <subform name="Second" w="576pt" layout="tb">
                  <breakBefore targetType="pageArea" target="#Page1" startNew="1"/>
                  <draw name="SecondHeading" w="250pt" h="35pt"><font size="18pt"/><value><text>Second form</text></value></draw>
                  <field name="field2" w="300pt" h="40pt"><font typeface="Helvetica" size="14pt"/><ui><textEdit/></ui>
                    <value><text>DEFAULT-XFA-VALUE-TWO</text></value></field>
                </subform>
              </subform>
            </template>
        """.trimIndent()
    }
}
