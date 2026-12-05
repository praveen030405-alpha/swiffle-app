package com.swiffle.app.ui.canvas

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.CollectionInfo
import androidx.compose.ui.semantics.CollectionItemInfo
import androidx.compose.ui.semantics.collectionInfo
import androidx.compose.ui.semantics.collectionItemInfo
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.swiffle.app.theme.GoogleSans

/** Quiet, readable grid. Header-derived widths stay stable as rows stream in. */
@Composable
internal fun MarkdownTableCard(tableLines: List<String>, isDark: Boolean) {
    val table = remember(tableLines) { parseAiMarkdownTable(tableLines) } ?: return
    val scroll = rememberScrollState()
    val ink = if (isDark) Color(0xFFF2F2F3) else Color(0xFF242426)
    val headerFill = if (isDark) Color(0xFF252528) else Color(0xFFF2F2F3)
    val separator = if (isDark) Color(0xFF49494D) else Color(0xFFD9D9DC)
    BoxWithConstraints(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
        val available = if (maxWidth.value.isFinite()) maxWidth.value else 0f
        val widths = remember(table.header, available) {
            val base = table.header.map { (it.length * 7f + 30f).coerceIn(88f, 184f) }
            val extra = ((available - base.sum()) / base.size).coerceAtLeast(0f)
            base.map { (it + extra).dp }
        }
        val totalWidth = widths.fold(0.dp) { sum, width -> sum + width }
        Column(
            Modifier.fillMaxWidth().horizontalScroll(scroll).testTag("ai_markdown_table")
                .semantics { collectionInfo = CollectionInfo(table.rows.size + 1, widths.size) },
        ) {
            MarkdownTableRow(
                table.header, widths, table.alignment, rowIndex = 0, isHeader = true, ink = ink,
                isDark = isDark, modifier = Modifier.background(headerFill),
            )
            HorizontalDivider(Modifier.width(totalWidth), thickness = 1.dp, color = separator)
            table.rows.forEachIndexed { index, row ->
                MarkdownTableRow(row, widths, table.alignment, rowIndex = index + 1, isHeader = false,
                    ink = ink, isDark = isDark)
                HorizontalDivider(Modifier.width(totalWidth), thickness = 0.75.dp, color = separator)
            }
        }
    }
}

@Composable
private fun MarkdownTableRow(
    cells: List<String>,
    widths: List<Dp>,
    alignments: List<AiTableAlignment>,
    rowIndex: Int,
    isHeader: Boolean,
    ink: Color,
    isDark: Boolean,
    modifier: Modifier = Modifier,
) {
    Row(modifier, verticalAlignment = Alignment.Top) {
        cells.forEachIndexed { col, value ->
            val alignment = when (alignments[col]) {
                AiTableAlignment.CENTER -> TextAlign.Center
                AiTableAlignment.END -> TextAlign.End
                AiTableAlignment.START -> TextAlign.Start
            }
            Text(
                text = remember(value, isDark) { parseMarkdownAnnotatedString(value, isDark) },
                modifier = Modifier.width(widths[col]).semantics {
                    collectionItemInfo = CollectionItemInfo(rowIndex, 1, col, 1)
                    if (isHeader) heading()
                }.padding(horizontal = 12.dp, vertical = 10.dp),
                fontFamily = GoogleSans,
                fontSize = 13.sp,
                lineHeight = 18.sp,
                fontWeight = if (isHeader) FontWeight.Bold else FontWeight.Normal,
                style = TextStyle(fontFeatureSettings = if (alignment == TextAlign.End) "tnum" else null),
                textAlign = alignment,
                color = ink,
            )
        }
    }
}
