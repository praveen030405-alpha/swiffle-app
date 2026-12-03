package com.swiffle.app.ui.convert

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.TableChart
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.swiffle.app.conversion.ExcelMarkdownDocument
import com.swiffle.app.conversion.ExcelToMarkdownConverter
import com.swiffle.app.theme.ThemeManager
import java.io.File
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.apache.poi.EncryptedDocumentException

private const val PreviewLimit = 8_000

private data class WorkbookSource(val uri: Uri, val name: String)

@Composable
internal fun ExcelToMarkdownScreen(onBack: () -> Unit) {
    val dark = ThemeManager.isDarkThemeActive()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val background = if (dark) Color(0xFF101012) else Color(0xFFFAF9F8)
    val panel = if (dark) Color(0xFF1B1B1E) else Color.White
    val ink = if (dark) Color(0xFFF3F1F2) else Color(0xFF222124)
    val muted = if (dark) Color(0xFFC2BDC3) else Color(0xFF655E65)
    val divider = if (dark) Color(0xFF363439) else Color(0xFFE4DFDF)
    val accent = if (dark) Color(0xFFFFACC4) else Color(0xFF9D1643)
    val fill = Color(0xFFA71946)
    val shape = RoundedCornerShape(18.dp)

    var source by remember { mutableStateOf<WorkbookSource?>(null) }
    var result by remember { mutableStateOf<ExcelMarkdownDocument?>(null) }
    var progress by remember { mutableStateOf<String?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var saved by remember { mutableStateOf(false) }

    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            progress = "Reading file…"
            error = null
            saved = false
            result = null
            source = null
            try {
                source = WorkbookSource(uri, withContext(Dispatchers.IO) { workbookName(context, uri) })
            } catch (canceled: CancellationException) {
                throw canceled
            } catch (_: Exception) {
                error = "Couldn’t read this file. Try choosing it again."
            } finally {
                progress = null
            }
        }
    }

    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/markdown")) { uri ->
        val document = result ?: return@rememberLauncherForActivityResult
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            progress = "Saving Markdown…"
            error = null
            saved = false
            try {
                withContext(Dispatchers.IO) {
                    val output = context.contentResolver.openOutputStream(uri, "wt")
                        ?: throw IOException("Couldn’t open save location.")
                    output.bufferedWriter(Charsets.UTF_8).use { it.write(document.markdown) }
                }
                saved = true
            } catch (canceled: CancellationException) {
                throw canceled
            } catch (_: Exception) {
                error = "Couldn’t save the Markdown file. Choose another location and try again."
            } finally {
                progress = null
            }
        }
    }

    fun chooseWorkbook() = pick.launch(arrayOf(
        "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
        "application/vnd.ms-excel",
        "application/octet-stream"
    ))

    fun convert(workbook: WorkbookSource) {
        scope.launch {
            progress = "Converting workbook…"
            error = null
            saved = false
            result = null
            try {
                result = withContext(Dispatchers.IO) {
                    val file = File.createTempFile("markdown-workbook-", ".tmp", context.cacheDir)
                    try {
                        val input = context.contentResolver.openInputStream(workbook.uri)
                            ?: throw IOException("Couldn’t open the workbook.")
                        input.use { stream ->
                            file.outputStream().buffered().use { output ->
                                val buffer = ByteArray(32 * 1024)
                                var total = 0L
                                while (true) {
                                    ensureActive()
                                    val count = stream.read(buffer)
                                    if (count < 0) break
                                    total += count
                                    if (total > ExcelToMarkdownConverter.MaxInputBytes) {
                                        throw IOException("Choose a workbook up to 10 MB.")
                                    }
                                    output.write(buffer, 0, count)
                                }
                            }
                        }
                        ensureActive()
                        ExcelToMarkdownConverter.convert(file)
                    } finally {
                        file.delete()
                    }
                }
            } catch (canceled: CancellationException) {
                throw canceled
            } catch (_: EncryptedDocumentException) {
                error = "This workbook is password-protected. Open an unlocked copy."
            } catch (failure: IOException) {
                error = failure.message?.takeIf {
                    it.startsWith("Choose a workbook") || it.startsWith("This work") ||
                        it.startsWith("The Markdown output") || it.startsWith("There are no worksheets")
                } ?: "Couldn’t read this workbook. Choose a valid .xlsx or .xls file."
            } catch (_: LinkageError) {
                error = "This workbook couldn’t be opened on this device."
            } catch (_: Exception) {
                error = "Couldn’t read this workbook. Choose a valid .xlsx or .xls file."
            } finally {
                progress = null
            }
        }
    }

    Scaffold(
        modifier = Modifier.fillMaxSize().testTag("excel_md_screen"),
        containerColor = background,
        contentColor = ink,
        topBar = {
            Surface(color = background, contentColor = ink) {
                Column(Modifier.statusBarsPadding()) {
                    Row(
                        modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(horizontal = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(onClick = onBack) {
                            Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back")
                        }
                        Text(
                            "Excel to Markdown",
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(end = 16.dp).semantics { heading() }
                        )
                    }
                    HorizontalDivider(color = divider)
                }
            }
        }
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.TopCenter) {
            Column(
                modifier = Modifier.widthIn(max = 620.dp).fillMaxWidth()
                    .verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 22.dp),
                verticalArrangement = Arrangement.spacedBy(20.dp)
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        "Convert a workbook",
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.semantics { heading() }
                    )
                    Text("Turn each worksheet into a Markdown table.", color = muted)
                }

                Surface(shape = shape, color = panel, contentColor = ink, border = BorderStroke(1.dp, divider)) {
                    Column(
                        Modifier.fillMaxWidth().animateContentSize(tween(180)).padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            Surface(shape = RoundedCornerShape(12.dp), color = accent.copy(alpha = .10f)) {
                                Icon(Icons.Outlined.TableChart, null, Modifier.padding(10.dp).size(22.dp), tint = accent)
                            }
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                Text(
                                    source?.name ?: "Workbook",
                                    style = MaterialTheme.typography.titleMedium,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(".xlsx or .xls • Up to 10 MB", style = MaterialTheme.typography.bodySmall, color = muted)
                            }
                        }
                        if (source == null) {
                            Button(
                                onClick = ::chooseWorkbook,
                                enabled = progress == null,
                                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("excel_md_choose"),
                                shape = RoundedCornerShape(12.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = fill, contentColor = Color.White)
                            ) {
                                Icon(Icons.Outlined.FolderOpen, null, Modifier.size(18.dp))
                                Spacer(Modifier.width(8.dp))
                                Text("Choose Excel file")
                            }
                        } else {
                            OutlinedButton(
                                onClick = ::chooseWorkbook,
                                enabled = progress == null,
                                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                                shape = RoundedCornerShape(12.dp),
                                border = BorderStroke(1.dp, divider),
                                colors = ButtonDefaults.outlinedButtonColors(contentColor = accent)
                            ) { Text("Change file") }
                        }
                    }
                }

                val current = source
                if (current != null && result == null) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            "The first populated row becomes the table header.",
                            style = MaterialTheme.typography.bodySmall,
                            color = muted
                        )
                        Button(
                            onClick = { convert(current) },
                            enabled = progress == null,
                            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("excel_md_convert"),
                            shape = RoundedCornerShape(12.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = fill, contentColor = Color.White)
                        ) { Text("Convert to Markdown") }
                    }
                }

                progress?.let { message ->
                    Column(
                        Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite },
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(message, style = MaterialTheme.typography.labelLarge, color = muted)
                        LinearProgressIndicator(Modifier.fillMaxWidth(), color = accent, trackColor = divider)
                    }
                }

                error?.let {
                    Text(
                        it,
                        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.error
                    )
                }

                result?.let { document ->
                    Button(
                        onClick = {
                            val filename = current?.name?.substringBeforeLast('.')?.ifBlank { "workbook" } ?: "workbook"
                            save.launch("$filename.md")
                        },
                        enabled = progress == null,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("excel_md_save"),
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = fill, contentColor = Color.White)
                    ) {
                        Icon(Icons.Outlined.Description, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Save Markdown")
                    }
                    if (saved) {
                        Text(
                            "Markdown saved.",
                            Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                            color = ink,
                            style = MaterialTheme.typography.bodyMedium
                        )
                    }
                    Surface(shape = shape, color = panel, contentColor = ink, border = BorderStroke(1.dp, divider)) {
                        Column(
                            Modifier.fillMaxWidth().padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text("Markdown preview", fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.semantics { heading() })
                            val sheetLabel = if (document.sheetCount == 1) "worksheet" else "worksheets"
                            Text("${document.sheetCount} $sheetLabel", style = MaterialTheme.typography.bodySmall, color = muted)
                            HorizontalDivider(color = divider)
                            val preview = remember(document) { document.markdown.take(PreviewLimit) }
                            SelectionContainer {
                                Text(preview, style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace)
                            }
                            if (document.markdown.length > PreviewLimit) {
                                Text("Preview shortened. The saved file includes every converted sheet.",
                                    style = MaterialTheme.typography.bodySmall, color = muted)
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun workbookName(context: Context, uri: Uri): String =
    context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
        if (cursor.moveToFirst()) cursor.getString(0) else null
    }?.takeIf { it.isNotBlank() } ?: "Workbook"
