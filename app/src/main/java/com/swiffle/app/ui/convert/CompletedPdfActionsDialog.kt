package com.swiffle.app.ui.convert

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Environment
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import com.swiffle.app.theme.ClaudeSerif
import com.swiffle.app.theme.LocalSwiffleColors
import com.swiffle.app.theme.Maroon700
import java.io.File
import java.io.IOException
import java.nio.file.FileAlreadyExistsException
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.StandardOpenOption
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal data class CompletedPdfRename(
    val oldUri: Uri,
    val newUri: Uri,
    val oldFile: File,
    val newFile: File
)

private data class CompletedPdf(val uri: Uri, val file: File)
private class CompletedPdfRenameException(message: String) : IOException(message)

internal fun completedPdfFilename(rawName: String): String? {
    var stem = rawName.trim()
    while (stem.endsWith(".pdf", ignoreCase = true)) stem = stem.dropLast(4).trimEnd()
    if (stem.isBlank() || stem.length > 120 || stem.toByteArray(Charsets.UTF_8).size > 240 || stem == "." || stem == ".." ||
        stem.startsWith('.') || stem.any { it == '/' || it == '\\' || it.isISOControl() }
    ) return null
    return "$stem.pdf"
}

private fun performCompletedPdfRename(
    context: Context,
    sourceFile: File,
    oldUri: Uri,
    filename: String
): CompletedPdfRename {
    val source = sourceFile.canonicalFile
    val parent = source.parentFile
        ?: throw CompletedPdfRenameException("The original PDF folder is not available.")
    val permittedParents = listOfNotNull(
        File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOCUMENTS), "Swiffle"),
        context.getExternalFilesDir(Environment.DIRECTORY_DOCUMENTS)?.let { File(it, "Swiffle") }
    ).map { it.canonicalFile }
    val authority = "${context.packageName}.fileprovider"
    if (parent !in permittedParents || Files.isSymbolicLink(sourceFile.toPath()) ||
        !source.extension.equals("pdf", ignoreCase = true) ||
        !Files.isRegularFile(source.toPath(), LinkOption.NOFOLLOW_LINKS) ||
        FileProvider.getUriForFile(context, authority, source) != oldUri ||
        completedPdfFilename(filename) != filename
    ) {
        throw CompletedPdfRenameException("Only PDFs created by Image to PDF can be renamed here.")
    }

    val destination = File(parent, filename)
    if (Files.exists(destination.toPath(), LinkOption.NOFOLLOW_LINKS)) {
        throw CompletedPdfRenameException("A PDF with this name already exists.")
    }
    val newUri = FileProvider.getUriForFile(context, authority, destination)
    var destinationCreated = false
    var sourceDeleted = false
    try {
        // CREATE_NEW reserves the destination in one filesystem operation; an already used
        // name is never opened for writing. Keep the original until the copy is verified.
        Files.newOutputStream(destination.toPath(), StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE).use { output ->
            destinationCreated = true
            Files.newInputStream(source.toPath(), LinkOption.NOFOLLOW_LINKS).use { it.copyTo(output) }
        }
        if (!Files.isRegularFile(destination.toPath(), LinkOption.NOFOLLOW_LINKS) ||
            Files.size(destination.toPath()) != Files.size(source.toPath())
        ) {
            throw CompletedPdfRenameException("The new PDF could not be verified. The original was kept.")
        }
        destination.setLastModified(source.lastModified())
        Files.delete(source.toPath())
        sourceDeleted = true
        return CompletedPdfRename(oldUri, newUri, source, destination)
    } catch (_: FileAlreadyExistsException) {
        throw CompletedPdfRenameException("A PDF with this name already exists.")
    } finally {
        if (destinationCreated && !sourceDeleted) runCatching { Files.deleteIfExists(destination.toPath()) }
    }
}

private fun shareCompletedPdf(context: Context, pdf: CompletedPdf) {
    val intent = Intent(Intent.ACTION_SEND).apply {
        type = "application/pdf"
        putExtra(Intent.EXTRA_STREAM, pdf.uri)
        clipData = ClipData.newUri(context.contentResolver, pdf.file.name, pdf.uri)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    context.startActivity(Intent.createChooser(intent, "Share PDF"))
}

@Composable
internal fun CompletedPdfActionsDialog(
    contentUri: Uri,
    file: File,
    formattedSize: String,
    pageCount: Int,
    onOpenPdf: (Uri, String) -> Unit,
    onAskPdf: (Uri, String) -> Unit,
    onRenamed: (CompletedPdfRename) -> Unit,
    onDone: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val brand = LocalSwiffleColors.current
    var result by remember(contentUri, file) { mutableStateOf(CompletedPdf(contentUri, file)) }
    var renameOpen by remember { mutableStateOf(false) }
    var renameInput by remember { mutableStateOf("") }
    var renaming by remember { mutableStateOf(false) }
    var renameError by remember { mutableStateOf<String?>(null) }
    var shareError by remember { mutableStateOf(false) }

    if (renameOpen) {
        val filename = completedPdfFilename(renameInput)
        AlertDialog(
            onDismissRequest = { if (!renaming) renameOpen = false },
            title = { Text("Rename PDF", fontFamily = ClaudeSerif, color = brand.textPrimary) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = renameInput,
                        onValueChange = { renameInput = it.take(124); renameError = null },
                        enabled = !renaming,
                        label = { Text("File name") },
                        suffix = {
                            if (!renameInput.trimEnd().endsWith(".pdf", ignoreCase = true)) Text(".pdf")
                        },
                        isError = renameError != null || (renameInput.isNotEmpty() && filename == null),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("image_pdf_rename_input")
                    )
                    if (renameError != null) {
                        Text(renameError.orEmpty(), color = MaterialTheme.colorScheme.error)
                    } else if (renameInput.isNotEmpty() && filename == null) {
                        Text("Enter a valid file name without slashes.", color = MaterialTheme.colorScheme.error)
                    }
                    if (renaming) LinearProgressIndicator(Modifier.fillMaxWidth(), color = brand.primaryAccent)
                }
            },
            confirmButton = {
                Button(
                    enabled = !renaming && filename != null && filename != result.file.name,
                    onClick = {
                        val newName = filename ?: return@Button
                        val previous = result
                        renaming = true
                        renameError = null
                        scope.launch {
                            // Finish the file transaction and notify the screen even if it recomposes
                            // or the activity starts leaving while the disk operation is underway.
                            withContext(NonCancellable) {
                                try {
                                    val change = withContext(Dispatchers.IO) {
                                        performCompletedPdfRename(context.applicationContext, previous.file, previous.uri, newName)
                                    }
                                    result = CompletedPdf(change.newUri, change.newFile)
                                    renameOpen = false
                                    onRenamed(change)
                                } catch (error: CancellationException) {
                                    throw error
                                } catch (error: CompletedPdfRenameException) {
                                    renameError = error.message
                                } catch (_: Exception) {
                                    renameError = "Couldn’t rename this PDF. Check the file and available storage."
                                } finally {
                                    renaming = false
                                }
                            }
                        }
                    },
                    modifier = Modifier.heightIn(min = 48.dp).testTag("image_pdf_rename_confirm"),
                    colors = ButtonDefaults.buttonColors(containerColor = Maroon700, contentColor = Color.White)
                ) { Text("Rename") }
            },
            dismissButton = { TextButton(onClick = { renameOpen = false }, enabled = !renaming) { Text("Cancel") } },
            containerColor = brand.bgSurface
        )
    } else {
        AlertDialog(
            onDismissRequest = onDone,
            title = { Text("PDF created", fontFamily = ClaudeSerif, color = brand.textPrimary) },
            icon = { Icon(Icons.Filled.Check, null, tint = brand.primaryAccent) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        result.file.name, style = MaterialTheme.typography.bodyLarge, color = brand.textPrimary,
                        maxLines = 2, overflow = TextOverflow.Ellipsis
                    )
                    val pageLabel = if (pageCount == 1) "1 page" else "$pageCount pages"
                    Text("$pageLabel · $formattedSize", color = brand.textSecondary, style = MaterialTheme.typography.bodyMedium)
                    OutlinedButton(
                        onClick = { onAskPdf(result.uri, result.file.name) },
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("image_pdf_ask"),
                        shape = RoundedCornerShape(12.dp)
                    ) { Text("Ask about PDF") }
                    OutlinedButton(
                        onClick = {
                            renameInput = result.file.nameWithoutExtension
                            renameError = null
                            renameOpen = true
                        },
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("image_pdf_rename"),
                        shape = RoundedCornerShape(12.dp)
                    ) { Text("Rename PDF") }
                    OutlinedButton(
                        onClick = {
                            try {
                                shareCompletedPdf(context, result)
                                shareError = false
                            } catch (_: Exception) {
                                shareError = true
                            }
                        },
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("image_pdf_share"),
                        shape = RoundedCornerShape(12.dp)
                    ) { Text("Share PDF") }
                    if (shareError) Text("Couldn’t open the share sheet.", color = MaterialTheme.colorScheme.error)
                }
            },
            confirmButton = {
                Button(
                    onClick = { onOpenPdf(result.uri, result.file.name) },
                    colors = ButtonDefaults.buttonColors(containerColor = Maroon700, contentColor = Color.White),
                    modifier = Modifier.heightIn(min = 48.dp).testTag("image_pdf_open")
                ) { Text("Open PDF") }
            },
            dismissButton = { TextButton(onClick = onDone) { Text("Done") } },
            containerColor = brand.bgSurface
        )
    }
}
