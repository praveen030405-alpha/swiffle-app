package com.swiffle.app.ui.canvas

import android.net.Uri
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.PictureAsPdf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import java.util.Locale
import kotlin.math.roundToInt

@Composable
fun PdfDetailsBottomSheet(
    visible: Boolean,
    pdfTitle: String,
    pdfUri: Uri,
    pageCount: Int,
    pdfPointsWidth: Float,
    pdfPointsHeight: Float,
    pageAspectRatio: Float,
    isDark: Boolean,
    onDismiss: () -> Unit
) {
    if (!visible) return

    val colors = ReaderPanelColors(isDark)
    val dimensions = if (pdfPointsWidth.isFinite() && pdfPointsHeight.isFinite() &&
        pdfPointsWidth > 0 && pdfPointsHeight > 0) {
        "${pdfPointsWidth.roundToInt()} × ${pdfPointsHeight.roundToInt()} pt"
    } else "Unavailable"
    val ratio = if (pageAspectRatio.isFinite() && pageAspectRatio > 0f) {
        String.format(Locale.getDefault(), "%.2f : 1", pageAspectRatio.toDouble())
    } else "Unavailable"

    ReaderUtilitySheet(title = "Document details", isDark = isDark, onDismiss = onDismiss) {
        var showLocation by remember { mutableStateOf(false) }
        Column(
            Modifier.weight(1f, fill = false).fillMaxWidth().verticalScroll(rememberScrollState())
                .padding(start = 20.dp, end = 20.dp, top = 4.dp, bottom = 16.dp)
        ) {
            Row(
                Modifier.fillMaxWidth().padding(bottom = 12.dp), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Box(Modifier.size(42.dp), contentAlignment = Alignment.Center) {
                    Surface(Modifier.fillMaxSize(), shape = RoundedCornerShape(12.dp), color = colors.control) {}
                    Icon(Icons.Outlined.PictureAsPdf, null, Modifier.size(22.dp), tint = colors.accent)
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    SelectionContainer {
                        Text(pdfTitle.ifBlank { "Untitled document" }, fontWeight = FontWeight.SemiBold,
                            style = MaterialTheme.typography.titleMedium)
                    }
                    Text("PDF document", color = colors.muted, style = MaterialTheme.typography.bodySmall)
                }
            }
            HorizontalDivider(color = colors.line)
            DetailRow("Pages", if (pageCount > 0) pageCount.toString() else "Unavailable", colors.muted)
            HorizontalDivider(color = colors.line)
            DetailRow("Page dimensions", dimensions, colors.muted)
            HorizontalDivider(color = colors.line)
            DetailRow("Aspect ratio", ratio, colors.muted)
            if (pdfUri.toString().isNotBlank()) {
                HorizontalDivider(color = colors.line)
                TextButton(
                    onClick = { showLocation = !showLocation },
                    contentPadding = PaddingValues(0.dp),
                    colors = ButtonDefaults.textButtonColors(contentColor = colors.accent)
                ) { Text(if (showLocation) "Hide file location" else "Show file location") }
                if (showLocation) SelectionContainer {
                    Text(pdfUri.toString(), Modifier.padding(bottom = 8.dp), color = colors.muted,
                        style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}

@Composable
private fun DetailRow(label: String, value: String, subdued: Color) {
    Row(Modifier.fillMaxWidth().heightIn(min = 42.dp).padding(vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f), color = subdued, style = MaterialTheme.typography.bodyMedium)
        Text(value, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Medium, textAlign = androidx.compose.ui.text.style.TextAlign.End)
    }
}
