package com.swiffle.app.ui.canvas

import android.net.Uri
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.swiffle.app.theme.GoogleSans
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

    val rowColor = if (isDark) Color.White.copy(alpha = 0.07f) else Color.White.copy(alpha = 0.66f)
    val dimensions = if (pdfPointsWidth.isFinite() && pdfPointsHeight.isFinite() &&
        pdfPointsWidth > 0 && pdfPointsHeight > 0) {
        "${pdfPointsWidth.roundToInt()} × ${pdfPointsHeight.roundToInt()} pt"
    } else "Unavailable"
    val ratio = if (pageAspectRatio.isFinite() && pageAspectRatio > 0f) {
        String.format(Locale.getDefault(), "%.2f : 1", pageAspectRatio.toDouble())
    } else "Unavailable"

    ReaderUtilitySheet(title = "Document details", isDark = isDark, onDismiss = onDismiss) {
        val subdued = LocalContentColor.current.copy(alpha = 0.72f)
        Column(
            modifier = Modifier.weight(1f, fill = false).fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(start = 18.dp, end = 18.dp, top = 4.dp, bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Surface(shape = RoundedCornerShape(16.dp), color = rowColor, modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("PDF document", color = ReaderChromeColors.foreground(isDark),
                        fontFamily = GoogleSans, style = MaterialTheme.typography.labelMedium)
                    SelectionContainer {
                        Text(pdfTitle.ifBlank { "Untitled document" }, fontFamily = GoogleSans,
                            fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.titleMedium)
                    }
                }
            }
            Surface(shape = RoundedCornerShape(16.dp), color = rowColor, modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(horizontal = 14.dp)) {
                    DetailRow("Pages", if (pageCount > 0) pageCount.toString() else "Unavailable", subdued)
                    HorizontalDivider(color = subdued.copy(alpha = 0.14f))
                    DetailRow("Page dimensions", dimensions, subdued)
                    HorizontalDivider(color = subdued.copy(alpha = 0.14f))
                    DetailRow("Aspect ratio", ratio, subdued)
                }
            }
            val location = pdfUri.toString()
            if (location.isNotBlank()) {
                Surface(shape = RoundedCornerShape(16.dp), color = rowColor, modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("File location", color = subdued, fontFamily = GoogleSans,
                            style = MaterialTheme.typography.labelMedium)
                        SelectionContainer {
                            Text(location, fontFamily = GoogleSans, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DetailRow(label: String, value: String, subdued: Color) {
    Column(Modifier.fillMaxWidth().padding(vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Text(label, color = subdued, style = MaterialTheme.typography.labelMedium, fontFamily = GoogleSans)
        Text(value, style = MaterialTheme.typography.bodyMedium, fontFamily = GoogleSans,
            fontWeight = FontWeight.Medium)
    }
}
