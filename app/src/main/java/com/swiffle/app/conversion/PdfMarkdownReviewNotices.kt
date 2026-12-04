package com.swiffle.app.conversion

private fun pageSample(pages: List<Int>): String {
    val visible = pages.take(12).joinToString(", ")
    return if (pages.size > 12) "$visible, and ${pages.size - 12} more" else visible
}

internal fun pdfMarkdownReviewNotices(
    ocrReviewPages: List<Int>,
    pagesWithoutExtractedText: List<Int>,
    xfaValuesNotExported: Boolean
): List<String> = buildList {
    if (ocrReviewPages.isNotEmpty()) {
        add("Check OCR text against the original on page(s) ${pageSample(ocrReviewPages)}.")
    }
    if (pagesWithoutExtractedText.isNotEmpty()) {
        add(
            "No text was exported on page(s) ${pageSample(pagesWithoutExtractedText)}. " +
                "These pages may be blank or contain content Swiffle could not extract."
        )
    }
    if (xfaValuesNotExported) {
        add("Only standard PDF pages were converted. Interactive XFA fields and values are not exported separately.")
    }
}
