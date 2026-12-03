package com.swiffle.app.ui.convert

import android.content.Context
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.CreditCard
import androidx.compose.material.icons.rounded.DocumentScanner
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.swiffle.app.ui.home.HomeThemeTokens

private data class ToolkitAction(
    val id: String,
    val name: String,
    val detail: String,
    val icon: ImageVector,
    val action: (() -> Unit)?
)

private class ToolkitColors(dark: Boolean, tokens: HomeThemeTokens) {
    val background = if (dark) Color(0xFF101010) else Color(0xFFFAF9F8)
    val surface = if (dark) Color(0xFF171717) else Color.White
    val wells = if (dark) Color(0xFF232124) else Color(0xFFF3EFF0)
    val line = if (dark) Color(0xFF2B292C) else Color(0xFFEAE4E5)
    val ink = tokens.textPrimary
    val secondary = if (dark) Color(0xFFC2BCC0) else Color(0xFF625A60)
    val accent = if (dark) Color(0xFFFFACC4) else Color(0xFF9D1643)
}

@Suppress("UNUSED_PARAMETER")
@Composable
internal fun FluentToolsHubContent(
    onBack: () -> Unit,
    onNavigateToImageToPdf: () -> Unit,
    onNavigateToExcel: () -> Unit = {},
    onNavigateToPdfToMarkdown: () -> Unit = {},
    onStartSmartScan: () -> Unit,
    onStartIdCardScan: () -> Unit,
    onPickSinglePdf: () -> Unit,
    onPickMultiPdf: () -> Unit,
    onPickPdfForJpg: () -> Unit,
    onPickPdfToImport: () -> Unit,
    onPickPdfToPrint: () -> Unit,
    onPickOfficeFile: () -> Unit,
    tokens: HomeThemeTokens,
    haptic: HapticFeedback,
    context: Context,
    onNavigateToExcelToMarkdown: () -> Unit = {}
) {
    val colors = ToolkitColors(tokens.isDark, tokens)
    val groups = listOf(
        "Quick convert" to listOf(
            ToolkitAction("img_pdf", "Image to PDF", "Combine photos into one PDF", FluentIcons.DocumentPdf, onNavigateToImageToPdf),
            ToolkitAction("pdf_md", "PDF to Markdown", "Extract text and tables from a PDF", Icons.Rounded.Code, onNavigateToPdfToMarkdown),
            ToolkitAction("excel_md", "Excel to Markdown", "Turn spreadsheet data into Markdown tables", FluentIcons.DocumentExcel, onNavigateToExcelToMarkdown)
        ),
        "Capture" to listOf(
            ToolkitAction("smart_scan", "Smart Scan", "Capture a multi-page document", Icons.Rounded.DocumentScanner, onStartSmartScan),
            ToolkitAction("id_scan", "ID Card Scan", "Put both sides of a card into one PDF", Icons.Rounded.CreditCard, onStartIdCardScan),
            ToolkitAction("smart_ocr", "Smart OCR", "Extract text from a scanned PDF", FluentIcons.Sparkle, onNavigateToPdfToMarkdown)
        ),
        "Work with PDFs" to listOf(
            ToolkitAction("merge_pdf", "Merge PDFs", "Combine multiple PDF files", FluentIcons.MergePdf, onPickMultiPdf),
            ToolkitAction("compress_pdf", "Compress PDF", "Reduce the file size", FluentIcons.Compress, onPickSinglePdf),
            ToolkitAction("lock_pdf", "Lock PDF", "Not available in this build", FluentIcons.Lock, null),
            ToolkitAction("unlock_pdf", "Unlock PDF", "Not available in this build", FluentIcons.Unlock, null)
        ),
        "File formats" to listOf(
            ToolkitAction("pdf_excel", "PDF to Excel", "", FluentIcons.DocumentExcel, onNavigateToExcel),
            ToolkitAction("pdf_jpg", "PDF to JPG", "Export PDF pages as images", FluentIcons.DocumentJpg, onPickPdfForJpg),
            ToolkitAction("office_view", "Open Office document", "Open a document or spreadsheet in the viewer", FluentIcons.DocumentWord, onPickOfficeFile),
            ToolkitAction("pdf_docx", "PDF to Word", "Not available in this build", FluentIcons.DocumentWord, null),
            ToolkitAction("pdf_ppt", "PDF to PowerPoint", "Not available in this build", FluentIcons.DocumentPpt, null)
        )
    )

    Column(
        Modifier.fillMaxSize().background(colors.background)
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))
    ) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack, modifier = Modifier.testTag("tools_back_button")) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = colors.ink)
            }
            Text(
                "Toolkit", color = colors.ink, style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(start = 4.dp).semantics { heading() }
            )
        }
        HorizontalDivider(color = colors.line)
        Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.TopCenter) {
            LazyColumn(
                modifier = Modifier.widthIn(max = 650.dp).fillMaxWidth().fillMaxHeight()
                    .testTag("toolkit_list"),
                contentPadding = PaddingValues(
                    start = 20.dp, end = 20.dp, top = 18.dp,
                    bottom = 22.dp + WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
                ),
                verticalArrangement = Arrangement.spacedBy(21.dp)
            ) {
                item("intro") {
                    Text(
                        "Convert, scan, and manage your files.",
                        color = colors.secondary, style = MaterialTheme.typography.bodyMedium
                    )
                }
                groups.forEachIndexed { index, (title, entries) ->
                    item(title) {
                        ToolkitGroup(title, entries, index == 0, colors)
                    }
                }
            }
        }
    }
}

@Composable
private fun ToolkitGroup(
    title: String,
    entries: List<ToolkitAction>,
    accented: Boolean,
    colors: ToolkitColors
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            title, color = colors.ink, style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold, modifier = Modifier.semantics { heading() }
        )
        Surface(
            modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp),
            color = colors.surface, contentColor = colors.ink, border = BorderStroke(1.dp, colors.line)
        ) {
            Column {
                entries.forEachIndexed { index, entry ->
                    if (index != 0) HorizontalDivider(Modifier.padding(start = 61.dp), color = colors.line)
                    Surface(
                        onClick = { entry.action?.invoke() }, enabled = entry.action != null, color = Color.Transparent,
                        modifier = Modifier.fillMaxWidth().testTag("tool_card_${entry.id}")
                    ) {
                        Row(
                            Modifier.fillMaxWidth().heightIn(min = 54.dp).padding(horizontal = 13.dp, vertical = 10.dp),
                            horizontalArrangement = Arrangement.spacedBy(11.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Surface(
                                shape = RoundedCornerShape(9.dp), color = colors.wells,
                                modifier = Modifier.size(36.dp)
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(entry.icon, null, Modifier.size(19.dp),
                                        tint = if (accented) colors.accent else colors.secondary)
                                }
                            }
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                                Text(entry.name, color = colors.ink, style = MaterialTheme.typography.bodyLarge,
                                    fontWeight = FontWeight.Medium)
                                if (entry.detail.isNotEmpty()) {
                                    Text(entry.detail, color = colors.secondary, style = MaterialTheme.typography.bodySmall)
                                }
                            }
                            if (entry.action != null) {
                                Icon(Icons.AutoMirrored.Rounded.ArrowForward, null, Modifier.size(19.dp),
                                    tint = colors.secondary)
                            } else {
                                Spacer(Modifier.size(19.dp))
                            }
                        }
                    }
                }
            }
        }
    }
}
