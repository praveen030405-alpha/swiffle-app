package com.swiffle.app.ui.canvas

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp

internal enum class PdfReadingMode(
    val id: String, val label: String, val hint: String, val paper: Color, val ink: Color
) {
    ORIGINAL("original", "Original", "Keep the PDF’s original colours", Color.White, Color(0xFF202020)),
    SEPIA("sepia", "Sepia", "Warm paper with dark ink", Color(0xFFF3E5CB), Color(0xFF221A14)),
    NIGHT("night", "Night", "True black paper with light ink", Color.Black, Color(0xFFE0E6EF));

    // The same draw-time mapping is used for the base bitmap, thumbnail and zoom
    // tiles. Source bitmaps remain unchanged for OCR, rendering cache and export.
    fun colorFilter(): ColorFilter? {
        if (this == ORIGINAL) return null
        val darkInput = ink.toArgb()
        val whiteInput = paper.toArgb()
        val values = FloatArray(20)
        for (row in 0..2) {
            val shift = (2 - row) * 8
            val start = (darkInput ushr shift) and 255
            val end = (whiteInput ushr shift) and 255
            val slope = (end - start) / 255f
            values[row * 5] = .2126f * slope
            values[row * 5 + 1] = .7152f * slope
            values[row * 5 + 2] = .0722f * slope
            values[row * 5 + 4] = start.toFloat()
        }
        values[18] = 1f
        return ColorFilter.colorMatrix(ColorMatrix(values))
    }

    companion object {
        fun restore(id: String?): PdfReadingMode = entries.firstOrNull { it.id == id } ?: ORIGINAL
    }
}

@Composable
internal fun PdfReadingModeSheet(
    visible: Boolean,
    mode: PdfReadingMode,
    isDark: Boolean,
    onSelect: (PdfReadingMode) -> Unit,
    onDismiss: () -> Unit,
) {
    if (!visible) return
    val colors = ReaderPanelColors(isDark)
    ReaderUtilitySheet(
        title = "Reading mode",
        subtitle = "Changes the page display, not the PDF file.",
        isDark = isDark,
        onDismiss = onDismiss,
        navigator = true,
        navigatorSheetTag = "pdf_reading_mode_sheet",
        navigatorHandleTag = "pdf_reading_mode_drag_handle",
    ) { close ->
        Column(
            Modifier.fillMaxWidth().weight(1f, fill = false).verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp).selectableGroup(),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            PdfReadingMode.entries.forEach { choice ->
                val current = mode == choice
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 60.dp)
                        .background(if (current) colors.accent.copy(alpha = .10f) else Color.Transparent, RoundedCornerShape(12.dp))
                        .testTag("pdf_reading_mode_${choice.id}")
                        .selectable(current, role = Role.RadioButton, onClick = { onSelect(choice); close() })
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Box(Modifier.size(34.dp).background(choice.paper, RoundedCornerShape(7.dp)), contentAlignment = Alignment.Center) {
                        Text("Aa", color = choice.ink, style = MaterialTheme.typography.labelLarge)
                    }
                    Column(Modifier.weight(1f)) {
                        Text(choice.label, style = MaterialTheme.typography.titleSmall)
                        Text(choice.hint, style = MaterialTheme.typography.bodySmall, color = colors.muted)
                    }
                    if (current) Icon(Icons.Filled.Check, contentDescription = null, tint = colors.accent)
                }
            }
        }
    }
}
