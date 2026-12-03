package com.swiffle.app.ui.canvas

internal data class PdfOpeningBackdropTreatment(val blur: Boolean, val dimAmount: Float)

/** Closing/loading errors and password prompts must not leave the opening layer active. */
internal fun pdfOpeningBackdropTreatment(opening: Boolean, blurAvailable: Boolean): PdfOpeningBackdropTreatment =
    when {
        !opening -> PdfOpeningBackdropTreatment(blur = false, dimAmount = 0f)
        blurAvailable -> PdfOpeningBackdropTreatment(blur = true, dimAmount = 0.17f)
        else -> PdfOpeningBackdropTreatment(blur = false, dimAmount = 0.38f)
    }
