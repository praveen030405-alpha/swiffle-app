package com.swiffle.app.ui.canvas

import com.tom_roush.pdfbox.cos.COSArray
import com.tom_roush.pdfbox.cos.COSDictionary
import com.tom_roush.pdfbox.cos.COSName
import com.tom_roush.pdfbox.cos.COSStream

internal fun isAdobeXfaPlaceholder(text: String): Boolean {
    val normalized = text.lowercase(java.util.Locale.ROOT).replace(Regex("\\s+"), " ").trim()
    val pleaseWait = normalized.startsWith("please wait") &&
        "pdf viewer" in normalized &&
        "may not be able to display" in normalized &&
        ("adobe reader" in normalized || "adobe acrobat" in normalized)
    val olderNotice = normalized.startsWith("the document you are trying to load requires adobe reader") &&
        "viewing environment may not be properly configured" in normalized
    return pleaseWait || olderNotice
}

internal fun requiresXfaCompatibilityNotice(
    catalog: COSDictionary,
    firstPageText: () -> String
): Boolean {
    val form = catalog.getDictionaryObject(COSName.ACRO_FORM) as? COSDictionary ?: return false
    if (!hasXfaPackets(catalog)) return false

    // A nonempty AcroForm field tree may be a hybrid with a perfectly usable static PDF.
    val portableFields = (form.getDictionaryObject(COSName.FIELDS) as? COSArray)?.size() ?: 0
    if (portableFields == 0 && catalog.getBoolean(COSName.getPDFName("NeedsRendering"), false)) return true
    return isAdobeXfaPlaceholder(firstPageText())
}

internal fun hasXfaPackets(catalog: COSDictionary): Boolean {
    val form = catalog.getDictionaryObject(COSName.ACRO_FORM) as? COSDictionary ?: return false
    val xfa = form.getDictionaryObject(COSName.getPDFName("XFA"))
    return xfa is COSStream || xfa is COSArray && xfa.size() > 0
}
