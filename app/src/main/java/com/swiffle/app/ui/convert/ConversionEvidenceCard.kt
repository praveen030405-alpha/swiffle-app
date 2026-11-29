package com.swiffle.app.ui.convert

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
                    out.appendLine("| Sheet | Cell | Display value | Type | Formula |")
                    out.appendLine("| --- | --- | --- | --- | --- |")
                    File(bundle,"data/cells.ndjson").forEachLine { line ->
                        val cell = kotlinx.serialization.json.Json.decodeFromString<com.swiffle.app.conversion.proof.core.Cell>(line)
                        val fields = listOf(cell.sourceRegion,cell.location,cell.displayText,cell.type.name,cell.formula.orEmpty())
                        out.appendLine(fields.joinToString(" | ", "| ", " |") { it.replace("|","\\\\|").replace("\r"," ").replace("\n"," ") })
                    }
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
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) scope.launch {
            busy = true
            result?.deleteRecursively()
            result = null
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
                    val job = currentCoroutineContext()
                    val cert = SwiffleConverter.convert(ctx,source,dir,name,ctx.contentResolver.getType(uri)) { count ->
                        job.ensureActive()
                        if (count % 500L == 0L) scope.launch { status = "Inspecting source row or position " + count }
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
