package com.swiffle.app.ui.canvas

import com.tom_roush.pdfbox.cos.COSArray
import com.tom_roush.pdfbox.cos.COSDictionary
import com.tom_roush.pdfbox.cos.COSName
import com.tom_roush.pdfbox.cos.COSString
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PdfFormCompatibilityTest {
    private val placeholder = """
        Please wait...
        If this message is not eventually replaced by the proper contents of the document,
        your PDF viewer may not be able to display this type of document.
        You can upgrade to the latest version of Adobe Reader.
    """.trimIndent()

    private fun xfaCatalog(needsRendering: Boolean, portableField: Boolean) =
        COSDictionary().apply {
            setBoolean(COSName.getPDFName("NeedsRendering"), needsRendering)
            setItem(COSName.ACRO_FORM, COSDictionary().apply {
                setItem(COSName.getPDFName("XFA"), COSArray().apply {
                    add(COSString("template"))
                    add(COSString("synthetic packet reference"))
                })
                setItem(COSName.FIELDS, COSArray().apply { if (portableField) add(COSDictionary()) })
            })
        }

    @Test fun noticeRequiresXfaStructureNotJustAdobeWords() {
        assertFalse(requiresXfaCompatibilityNotice(COSDictionary()) { placeholder })
    }

    @Test fun detectsDynamicFormWithoutExtractingText() {
        assertTrue(requiresXfaCompatibilityNotice(xfaCatalog(true, false)) { error("No need to extract text") })
    }

    @Test fun checksActualPlaceholderWhenRenderingFlagIsMissing() {
        assertTrue(requiresXfaCompatibilityNotice(xfaCatalog(false, false)) { placeholder })
        assertFalse(requiresXfaCompatibilityNotice(xfaCatalog(false, false)) { "Please wait for the train." })
    }

    @Test fun staticHybridFormWithUsefulPageDoesNotShowNotice() {
        assertFalse(requiresXfaCompatibilityNotice(xfaCatalog(true, true)) { "Company registration form" })
        assertTrue(requiresXfaCompatibilityNotice(xfaCatalog(true, true)) { placeholder })
    }

    @Test fun detectsOlderAdobePlaceholderOnlyWhenXfaIsPresent() {
        val old = "The document you are trying to load requires Adobe Reader 8 or higher. " +
            "You may not have the Adobe Reader installed or your viewing environment may not be properly configured."
        assertTrue(requiresXfaCompatibilityNotice(xfaCatalog(false, false)) { old })
        assertFalse(requiresXfaCompatibilityNotice(COSDictionary()) { old })
    }
}
