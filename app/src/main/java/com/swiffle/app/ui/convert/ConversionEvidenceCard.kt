package com.swiffle.app.ui.convert

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.swiffle.app.theme.ClaudeSans
import com.swiffle.app.theme.ClaudeSerif
import com.swiffle.app.theme.ThemeManager
import com.swiffle.app.ui.home.rememberHomeTokens
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import com.swiffle.app.conversion.proof.SwiffleConverter
import com.swiffle.app.conversion.proof.verify.VerifyBundle
import kotlinx.coroutines.*
import java.io.File
import java.nio.file.Files
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

@Composable
internal fun ConversionEvidenceCard(excelOnly: Boolean = false) {
    val tokens = rememberHomeTokens(ThemeManager.isDarkThemeActive())
    var preview by remember { mutableStateOf("") }
    var shortened by remember { mutableStateOf(false) }
    var previewTab by remember { mutableIntStateOf(0) }
    var selected by remember { mutableStateOf<Uri?>(null) }
    var filename by remember { mutableStateOf("") }
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var result by remember { mutableStateOf<File?>(null) }
    var status by remember { mutableStateOf(if (excelOnly) "Choose an XLSX workbook or CSV to export its stored cells as Markdown." else "Inspect PDF text positions, stored XLSX values or CSV fields offline. This preview checks bundle integrity. Source fidelity and AI readability are unmeasured.") }
    var busy by remember { mutableStateOf(false) }
    DisposableEffect(Unit) {
        onDispose { result?.deleteRecursively() }
    }
    val markdown = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/markdown")) { uri ->
        val dir = result
        if(uri != null && dir != null) scope.launch {
            busy = true
            try { withContext(Dispatchers.IO) {
                val bundle = File(dir,"bundle")
                VerifyBundle.checkBundle(bundle,File(dir,"source"))
                requireNotNull(ctx.contentResolver.openOutputStream(uri,"wt")).bufferedWriter().use { out ->
                    out.appendLine(workbookHeader)
                    File(bundle,"data/cells.ndjson").forEachLine { out.appendLine(workbookRow(it)) }
                }
            }; status = "Markdown saved." } catch(e: Exception) { status = e.message ?: "Export failed" } finally { busy = false }
        }
    }
    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
        val dir = result
        if (uri != null && dir != null) scope.launch {
            busy = true
            try {
                withContext(Dispatchers.IO) {
                    val bundle = File(dir,"bundle")
                    VerifyBundle.checkBundle(bundle,File(dir,"source"))
                    ZipOutputStream(requireNotNull(ctx.contentResolver.openOutputStream(uri,"wt"))).use { out ->
                        bundle.walkTopDown().filter { it.isFile }.forEach { file ->
                            out.putNextEntry(ZipEntry(file.relativeTo(bundle).invariantSeparatorsPath))
                            file.inputStream().use { it.copyTo(out) }
                            out.closeEntry()
                        }
                    }
                }
                status = "Evidence ZIP saved."
            } catch (e: Exception) { status = e.message ?: "Export failed" }
            finally { busy = false }
        }
    }
    fun convert(uri: Uri) {
        if (busy) return
        scope.launch {
            busy = true
            result?.deleteRecursively()
            result = null
            preview = ""; previewTab = 0
            status = "Reading local document…"
            var stage: File? = null
            try {
                val message = withContext(Dispatchers.IO) {
                    val dir = Files.createTempDirectory(ctx.cacheDir.toPath(),"conversion-").toFile()
                    stage = dir
                    val source = File(dir,"source")
                    requireNotNull(ctx.contentResolver.openInputStream(uri)).use { input ->
                        source.outputStream().use { input.copyTo(it) }
                    }
                    val name = ctx.contentResolver.query(uri,arrayOf(OpenableColumns.DISPLAY_NAME),null,null,null)?.use {
                        if(it.moveToFirst()) it.getString(0) else null
                    }
                    if (excelOnly) withContext(Dispatchers.Main) { filename = name.orEmpty() }
                    val job = currentCoroutineContext()
                    val cert = SwiffleConverter.convert(ctx,source,dir,name,ctx.contentResolver.getType(uri)) { count ->
                        job.ensureActive()
                        if (count % 500L == 0L) scope.launch { status = "Inspecting source row or position " + count }
                    }
                    if (excelOnly) {
                        val sample = StringBuilder(workbookHeader)
                        var clipped = false
                        File(dir,"bundle/data/cells.ndjson").useLines { lines ->
                            var count = 0
                            for (line in lines) {
                                val row = workbookRow(line)
                                if (++count > 25 || sample.length + row.length > 12000) { clipped = true; break }
                                sample.append('\n').append(row)
                            }
                        }
                        withContext(Dispatchers.Main) { preview = sample.toString(); shortened = clipped }
                    }
                    "Round trip passed for " + cert.shards.sumOf { it.cells } + " extracted records. Source fidelity unverified. Merkle root " + cert.merkleRoot
                }
                result?.deleteRecursively()
                result = stage
                stage = null
                status = message
            } catch (e: Exception) { status = e.message ?: "Conversion failed" }
            finally { stage?.deleteRecursively(); busy = false }
        }
    }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null && !excelOnly) convert(uri)
        if (uri != null && excelOnly) {
            result?.deleteRecursively()
            result = null
            preview = ""
            selected = uri
            filename = "Selected workbook"
            status = "Ready to convert"
            scope.launch {
                val name = withContext(Dispatchers.IO) {
                    runCatching { ctx.contentResolver.query(uri,arrayOf(OpenableColumns.DISPLAY_NAME),null,null,null)?.use {
                        if(it.moveToFirst()) it.getString(0) else null
                    } }.getOrNull()
                }
                if(selected == uri && !name.isNullOrBlank()) filename = name
            }
        }
    }
    if (excelOnly) {
        val accent = if (tokens.isDark) androidx.compose.ui.graphics.Color(0xFFB89BFF) else androidx.compose.ui.graphics.Color(0xFF6B46C1)
        ObsidianGlassPanel(tokens, accent) {
            MarkdownSourcePicker(tokens, accent, FluentIcons.DocumentExcel, if (selected == null) "Convert a workbook to Markdown" else filename,
                "Export worksheet names, cell addresses, stored values and formulas from an XLSX or CSV file.",
                if (selected == null) "Select workbook" else "Choose another workbook", "excel_md_pick_btn", null, !busy) {
                pick.launch(arrayOf("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet","text/csv","text/comma-separated-values"))
            }
        }
        if (selected != null && result == null && !busy) {
            ObsidianPrimaryActionButton("Convert to Markdown", Icons.Rounded.AutoAwesome, tokens, "excel_md_convert") {
                selected?.let { convert(it) }
            }
        }
        if (busy || result != null || (selected != null && status != "Ready to convert")) {
            ObsidianGlassPanel(tokens, tokens.accentRose) {
                Text(filename.ifBlank { "Workbook conversion" },fontFamily = ClaudeSerif,fontSize = 19.sp,color = tokens.textPrimary)
                Spacer(Modifier.height(8.dp))
                if (busy) { LinearProgressIndicator(modifier = Modifier.fillMaxWidth()); Spacer(Modifier.height(10.dp)) }
                Text(status,fontFamily = ClaudeSans,fontSize = 13.sp,color = tokens.textSecondary)
                if (result != null && !busy) {
                    Spacer(Modifier.height(16.dp))
                    ObsidianPrimaryActionButton("Save Markdown",Icons.Rounded.Save,tokens,"excel_md_save") { markdown.launch(filename.substringBeforeLast('.',filename).ifBlank { "Workbook" } + ".md") }
                    Spacer(Modifier.height(8.dp))
                    GlassActionButton("Verify and export evidence",Icons.Rounded.FolderOpen,tokens,"excel_md_evidence",Modifier.fillMaxWidth()) { save.launch("Swiffle-evidence.zip") }
                }
            }
        }
        if (result != null && preview.isNotEmpty()) MarkdownPreviewPanel(preview,
            if (shortened) "Preview shortened. Save Markdown exports the full workbook." else null,
            previewTab, tokens) { previewTab = it }
        return
    }
    Text(if (excelOnly) "Excel to Markdown" else "Conversion evidence preview",style = MaterialTheme.typography.titleMedium)
    Text(status)
    OutlinedButton(enabled = !busy,onClick = { pick.launch(if (excelOnly) arrayOf("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet","text/csv","text/comma-separated-values") else arrayOf("text/csv","text/comma-separated-values","application/pdf","application/vnd.openxmlformats-officedocument.spreadsheetml.sheet")) }) {
        Text(if (excelOnly) "Choose workbook or CSV" else "Inspect PDF, Excel or CSV")
    }
    if (excelOnly && result != null) Button(enabled = !busy,onClick = { markdown.launch("Swiffle-workbook.md") }) { Text("Save Markdown") }
    if (result != null) OutlinedButton(enabled = !busy,onClick = { save.launch("Swiffle-evidence.zip") }) {
        Text("Verify and export evidence")
    }
}

@Composable
internal fun ExcelToMarkdownStudio(onBack: () -> Unit) {
    val tokens = rememberHomeTokens(ThemeManager.isDarkThemeActive())
    MarkdownStudio(tokens, onBack, excelOnly = true) { ConversionEvidenceCard(excelOnly = true) }
}

private const val workbookHeader = "| Sheet | Cell | Display value | Type | Formula |\n| --- | --- | --- | --- | --- |"

private fun workbookRow(line: String): String {
    val cell = kotlinx.serialization.json.Json.decodeFromString<com.swiffle.app.conversion.proof.core.Cell>(line)
    val fields = listOf(cell.sourceRegion,cell.location,cell.displayText,cell.type.name,cell.formula.orEmpty())
    return (fields.joinToString(" | ", "| ", " |") { it.replace("|","\\\\|").replace("\r"," ").replace("\n"," ") })
}
