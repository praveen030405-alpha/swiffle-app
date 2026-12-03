package com.swiffle.app.ui.convert

import android.content.Context
import android.net.Uri
import android.os.Environment
import androidx.core.content.FileProvider
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.swiffle.app.conversion.ImageToExcelConverter
import com.swiffle.app.conversion.ImageToPdfConverter
import com.swiffle.app.conversion.PdfToExcelConverter
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

// ── State ───────────────────────────────────────────────────────────────────

sealed class ConversionState {
    data object Idle : ConversionState()
    data class Converting(val progress: String) : ConversionState()
    data class Success(
        val outputFile: File,
        val contentUri: Uri,
        val message: String,
        val formattedSize: String,
        val isPdf: Boolean
    ) : ConversionState()
    data class Error(val message: String) : ConversionState()
}

data class ImageItem(
    val uri: Uri,
    val id: Long = System.nanoTime(),
    val rotationDegrees: Float = 0f
)

data class RecentConversionItem(
    val uri: Uri,
    val file: File,
    val name: String,
    val timestamp: Long,
    val sizeBytes: Long,
    val formattedSize: String,
    val formattedDate: String
)

data class ScanDraftStatus(
    val isRestoring: Boolean = false,
    val pendingOperations: Int = 0,
    val message: String? = null
)

// ── ViewModel ───────────────────────────────────────────────────────────────

class ConversionViewModel : ViewModel() {

    private val _images = MutableStateFlow<List<ImageItem>>(emptyList())
    val images: StateFlow<List<ImageItem>> = _images.asStateFlow()

    private val _conversionState = MutableStateFlow<ConversionState>(ConversionState.Idle)
    val conversionState: StateFlow<ConversionState> = _conversionState.asStateFlow()

    private val _quality = MutableStateFlow(ImageToPdfConverter.Quality.ULTRA)
    val quality: StateFlow<ImageToPdfConverter.Quality> = _quality.asStateFlow()

    private val _recentConversions = MutableStateFlow<List<RecentConversionItem>>(emptyList())
    val recentConversions: StateFlow<List<RecentConversionItem>> = _recentConversions.asStateFlow()

    private val _recentExcelConversions = MutableStateFlow<List<RecentConversionItem>>(emptyList())
    val recentExcelConversions: StateFlow<List<RecentConversionItem>> = _recentExcelConversions.asStateFlow()

    private val _scanDraftStatus = MutableStateFlow(ScanDraftStatus())
    val scanDraftStatus: StateFlow<ScanDraftStatus> = _scanDraftStatus.asStateFlow()
    private var scanDraft: ScanDraftStore? = null
    private var scanDraftContext: Context? = null

    val hasScanPagesOrPending: Boolean
        get() = _images.value.isNotEmpty() || _scanDraftStatus.value.pendingOperations > 0

    // Shared by different instances only during navigation back into Image to PDF.
    // The Excel/OCR tool retains its original independent in-memory selection.
    private companion object {
        val scanDraftLock = Mutex()
    }

    fun initializeScanDraft(context: Context) {
        if (scanDraft != null) return
        val app = context.applicationContext
        val store = ScanDraftStore(File(app.noBackupFilesDir, "scan-draft"))
        scanDraft = store
        scanDraftContext = app
        _scanDraftStatus.update { it.copy(isRestoring = true, message = null) }
        viewModelScope.launch {
            try {
                scanDraftLock.withLock {
                    val pages = withContext(Dispatchers.IO) { store.read() }
                    _images.value = toImageItems(store, pages)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                _scanDraftStatus.update { it.copy(message = "Couldn’t restore this scan draft. Its files were not deleted.") }
            } finally {
                _scanDraftStatus.update { it.copy(isRestoring = false) }
            }
        }
    }

    fun dismissScanDraftMessage() {
        _scanDraftStatus.update { it.copy(message = null) }
    }

    private fun toImageItems(store: ScanDraftStore, pages: List<ScanDraftPage>): List<ImageItem> =
        pages.map { ImageItem(Uri.fromFile(store.file(it)), it.id, it.rotationDegrees) }

    /** True if this ViewModel has opted in to persistence and consumed the edit. */
    private fun editScanDraft(
        error: String,
        change: (ScanDraftStore, List<ScanDraftPage>, Context) -> List<ScanDraftPage>
    ): Boolean {
        val store = scanDraft ?: return false
        val app = scanDraftContext ?: return true
        if (_conversionState.value is ConversionState.Converting) return true
        _scanDraftStatus.update { it.copy(pendingOperations = it.pendingOperations + 1, message = null) }
        viewModelScope.launch {
            try {
                scanDraftLock.withLock {
                    val pages = withContext(Dispatchers.IO) { change(store, store.read(), app) }
                    _images.value = toImageItems(store, pages)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: ScanDraftLimit) {
                _scanDraftStatus.update { it.copy(message = e.message ?: error) }
            } catch (_: Exception) {
                _scanDraftStatus.update { it.copy(message = error) }
            } finally {
                _scanDraftStatus.update { it.copy(pendingOperations = (it.pendingOperations - 1).coerceAtLeast(0)) }
            }
        }
        return true
    }

    // ── Image list management ───────────────────────────────────────────────

    fun addImages(uris: List<Uri>) {
        if (uris.isEmpty()) return
        if (editScanDraft("Couldn’t save the selected images. Your existing draft is unchanged.") { store, pages, app ->
                store.append(pages, uris.map { uri -> { app.contentResolver.openInputStream(uri) } })
            }) return
        _images.value = _images.value + uris.map { ImageItem(it) }
    }

    fun addImage(uri: Uri) = addImages(listOf(uri))

    fun removeImage(id: Long) {
        if (editScanDraft("Couldn’t remove this page.") { store, pages, _ ->
                store.commit(pages.filterNot { it.id == id })
            }) return
        _images.value = _images.value.filterNot { it.id == id }
    }

    fun rotateImage(id: Long) {
        if (editScanDraft("Couldn’t save this page rotation.") { store, pages, _ ->
                store.commit(pages.map {
                    if (it.id == id) it.copy(rotationDegrees = (it.rotationDegrees + 90f) % 360f) else it
                })
            }) return
        _images.value = _images.value.map {
            if (it.id == id) it.copy(rotationDegrees = (it.rotationDegrees + 90f) % 360f)
            else it
        }
    }

    fun replaceImage(id: Long, newUri: Uri) {
        if (editScanDraft("Couldn’t save the crop. The previous page is still in your draft.") { store, pages, app ->
                store.replace(pages, id) { app.contentResolver.openInputStream(newUri) }
            }) return
        _images.value = _images.value.map {
            if (it.id == id) it.copy(uri = newUri, rotationDegrees = 0f)
            else it
        }
    }

    /** Drag-reorder: move the displayed page at [from] to [to]. */
    fun reorderImages(from: Int, to: Int) {
        val visible = _images.value
        if (from !in visible.indices || to !in visible.indices || from == to) return
        val movingId = visible[from].id
        val anchorId = visible[to].id
        if (editScanDraft("Couldn’t save the new page order.") { store, pages, _ ->
                val ordered = pages.toMutableList()
                val sourceIndex = ordered.indexOfFirst { it.id == movingId }
                val anchorIndex = ordered.indexOfFirst { it.id == anchorId }
                if (sourceIndex < 0 || anchorIndex < 0) pages
                else {
                    ordered.add(anchorIndex, ordered.removeAt(sourceIndex))
                    store.commit(ordered)
                }
            }) return
        val list = visible.toMutableList()
        list.add(to, list.removeAt(from))
        _images.value = list
    }

    fun clearImages() {
        if (editScanDraft("Couldn’t clear the saved draft. Its pages are still available.") { store, _, _ ->
                store.commit(emptyList())
            }) return
        _images.value = emptyList()
    }

    fun setQuality(q: ImageToPdfConverter.Quality) {
        _quality.value = q
    }

    fun resetState() {
        _conversionState.value = ConversionState.Idle
    }

    // ── Helper: Output Directory ─────────────────────────────────────────────

    private fun getPublicOutputDir(context: Context): File {
        return try {
            val docsDir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOCUMENTS)
            val swiffleDir = File(docsDir, "Swiffle")
            if (!swiffleDir.exists()) {
                swiffleDir.mkdirs()
            }
            val testFile = File(swiffleDir, ".write_test_${System.currentTimeMillis()}")
            if (testFile.createNewFile()) {
                testFile.delete()
                swiffleDir
            } else {
                File(context.getExternalFilesDir(Environment.DIRECTORY_DOCUMENTS), "Swiffle").apply { mkdirs() }
            }
        } catch (_: Exception) {
            File(context.getExternalFilesDir(Environment.DIRECTORY_DOCUMENTS), "Swiffle").apply { mkdirs() }
        }
    }

    private fun recordRecentFile(context: Context, uri: Uri, fileName: String, sizeBytes: Long) {
        try {
            val sharedPref = context.getSharedPreferences("SwifflePrefs", Context.MODE_PRIVATE)
            val existingJson = sharedPref.getString("recentFiles", "[]") ?: "[]"
            val currentArray = JSONArray(existingJson)

            val newArray = JSONArray()
            val newObj = JSONObject().apply {
                put("uri", uri.toString())
                put("name", fileName)
                put("timestamp", System.currentTimeMillis())
                put("size", sizeBytes)
            }
            newArray.put(newObj)

            for (i in 0 until currentArray.length()) {
                val item = currentArray.getJSONObject(i)
                if (item.optString("name") != fileName && newArray.length() < 15) {
                    newArray.put(item)
                }
            }
            sharedPref.edit().putString("recentFiles", newArray.toString()).apply()
        } catch (_: Exception) {}
    }

    internal fun onCompletedPdfRenamed(context: Context, change: CompletedPdfRename) {
        val current = _conversionState.value as? ConversionState.Success
        if (current != null && current.isPdf &&
            (current.contentUri == change.oldUri || current.outputFile.absolutePath == change.oldFile.absolutePath)
        ) {
            _conversionState.value = current.copy(outputFile = change.newFile, contentUri = change.newUri)
        }
        val app = context.applicationContext
        viewModelScope.launch(Dispatchers.IO) {
            runCatching {
                val prefs = app.getSharedPreferences("SwifflePrefs", Context.MODE_PRIVATE)
                val rows = JSONArray(prefs.getString("recentFiles", "[]") ?: "[]")
                var updated = false
                for (index in 0 until rows.length()) {
                    val row = rows.optJSONObject(index) ?: continue
                    if (row.optString("uri") == change.oldUri.toString()) {
                        row.put("uri", change.newUri.toString()).put("name", change.newFile.name)
                        updated = true
                    }
                }
                if (updated) prefs.edit().putString("recentFiles", rows.toString()).apply()
            }
            loadRecentConversions(app)
        }
    }

    private fun formatBytes(bytes: Long): String {
        return when {
            bytes >= 1024 * 1024 -> String.format(Locale.US, "%.1f MB", bytes.toDouble() / (1024 * 1024))
            bytes >= 1024        -> String.format(Locale.US, "%.0f KB", bytes.toDouble() / 1024)
            else                 -> "$bytes B"
        }
    }

    fun loadRecentConversions(context: Context) {
        viewModelScope.launch(Dispatchers.IO) {
            val outDir = getPublicOutputDir(context)
            val files = outDir.listFiles { f -> f.extension.equals("pdf", ignoreCase = true) }
                ?.sortedByDescending { it.lastModified() }
                ?.take(15) ?: emptyList()

            val sdf = SimpleDateFormat("MMM d, yyyy · h:mm a", Locale.getDefault())
            val items = files.mapNotNull { file ->
                try {
                    val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
                    RecentConversionItem(
                        uri = uri,
                        file = file,
                        name = file.name,
                        timestamp = file.lastModified(),
                        sizeBytes = file.length(),
                        formattedSize = formatBytes(file.length()),
                        formattedDate = sdf.format(Date(file.lastModified()))
                    )
                } catch (_: Exception) {
                    null
                }
            }
            _recentConversions.value = items
        }
    }

    fun loadRecentExcelConversions(context: Context) {
        viewModelScope.launch(Dispatchers.IO) {
            val outDir = getPublicOutputDir(context)
            val files = outDir.listFiles { f -> f.extension.equals("xlsx", ignoreCase = true) || f.extension.equals("xls", ignoreCase = true) }
                ?.sortedByDescending { it.lastModified() }
                ?.take(15) ?: emptyList()

            val sdf = SimpleDateFormat("MMM d, yyyy · h:mm a", Locale.getDefault())
            val items = files.mapNotNull { file ->
                try {
                    val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
                    RecentConversionItem(
                        uri = uri,
                        file = file,
                        name = file.name,
                        timestamp = file.lastModified(),
                        sizeBytes = file.length(),
                        formattedSize = formatBytes(file.length()),
                        formattedDate = sdf.format(Date(file.lastModified()))
                    )
                } catch (_: Exception) {
                    null
                }
            }
            _recentExcelConversions.value = items
        }
    }

    // ── Conversion actions ──────────────────────────────────────────────────

    fun convertImagesToPdf(
        context: Context,
        customName: String? = null,
        isLossless: Boolean = true,
        password: String? = null,
        enableAiOcr: Boolean = true
    ) {
        if (_scanDraftStatus.value.let { it.isRestoring || it.pendingOperations > 0 }) return
        if (_conversionState.value is ConversionState.Converting) return
        val currentImages = _images.value
        if (currentImages.isEmpty()) {
            _conversionState.value = ConversionState.Error("Add at least one photo or scan to convert.")
            return
        }
        val pages = currentImages.map { ImageToPdfConverter.PageInput(it.uri, it.rotationDegrees) }
        val quality = if (isLossless) ImageToPdfConverter.Quality.ULTRA else ImageToPdfConverter.Quality.STANDARD

        viewModelScope.launch {
            _conversionState.value = ConversionState.Converting("Initializing AI Neural OCR & PDF Stream…")
            val ts = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
            val baseName = if (!customName.isNullOrBlank()) {
                customName.trim().removeSuffix(".pdf").removeSuffix(".PDF")
            } else {
                "Swiffle_Scan_${ts}"
            }
            val outDir = getPublicOutputDir(context)
            val outFile = File(outDir, "${baseName}.pdf")

            val result = ImageToPdfConverter.convertPages(
                pages = pages,
                context = context,
                outputFile = outFile,
                quality = quality,
                password = password,
                enableAiOcr = enableAiOcr,
                onProgress = { cur, total, stage ->
                    _conversionState.value = ConversionState.Converting("Page $cur of $total: $stage")
                }
            )
            result.fold(
                onSuccess = { r ->
                    val contentUri = FileProvider.getUriForFile(
                        context,
                        "${context.packageName}.fileprovider",
                        r.file
                    )
                    val sizeFormatted = formatBytes(r.fileSizeBytes)
                    recordRecentFile(context, contentUri, r.file.name, r.fileSizeBytes)
                    loadRecentConversions(context)

                    _conversionState.value = ConversionState.Success(
                        outputFile = r.file,
                        contentUri = contentUri,
                        message = "PDF created successfully with ${r.pageCount} page(s).",
                        formattedSize = sizeFormatted,
                        isPdf = true
                    )
                },
                onFailure = { e ->
                    _conversionState.value = ConversionState.Error(e.message ?: "PDF generation failed. Please try again.")
                }
            )
        }
    }

    fun convertImagesToExcel(context: Context) {
        val uris = _images.value.map { it.uri }
        if (uris.isEmpty()) {
            _conversionState.value = ConversionState.Error("Select at least one document photo for OCR.")
            return
        }
        viewModelScope.launch {
            _conversionState.value = ConversionState.Converting("Extracting text and tables via ML OCR…")
            val ts = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
            val outDir = getPublicOutputDir(context)
            val outFile = File(outDir, "Swiffle_Table_${ts}.xlsx")

            val result = ImageToExcelConverter.convert(
                uris = uris,
                context = context,
                outputFile = outFile,
                onProgress = { cur, total ->
                    _conversionState.value = ConversionState.Converting("OCR: processing page $cur of $total…")
                }
            )
            result.fold(
                onSuccess = { r ->
                    val contentUri = FileProvider.getUriForFile(
                        context,
                        "${context.packageName}.fileprovider",
                        r.file
                    )
                    val sizeFormatted = formatBytes(r.file.length())
                    recordRecentFile(context, contentUri, r.file.name, r.file.length())
                    loadRecentExcelConversions(context)

                    _conversionState.value = ConversionState.Success(
                        outputFile = r.file,
                        contentUri = contentUri,
                        message = "Excel table ready — ${r.rowCount} rows across ${r.sheetCount} sheet(s).",
                        formattedSize = sizeFormatted,
                        isPdf = false
                    )
                },
                onFailure = { e ->
                    _conversionState.value = ConversionState.Error(e.message ?: "Excel extraction failed")
                }
            )
        }
    }

    fun convertPdfToExcel(context: Context, pdfUri: Uri) {
        viewModelScope.launch {
            _conversionState.value = ConversionState.Converting("Rendering PDF vector pages…")
            val ts = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
            val outDir = getPublicOutputDir(context)
            val outFile = File(outDir, "Swiffle_Extracted_${ts}.xlsx")

            val result = PdfToExcelConverter.convert(
                pdfUri = pdfUri,
                context = context,
                outputFile = outFile,
                onProgress = { cur, total ->
                    _conversionState.value = ConversionState.Converting("OCR extraction: page $cur of $total…")
                }
            )
            result.fold(
                onSuccess = { r ->
                    val contentUri = FileProvider.getUriForFile(
                        context,
                        "${context.packageName}.fileprovider",
                        r.file
                    )
                    val sizeFormatted = formatBytes(r.file.length())
                    recordRecentFile(context, contentUri, r.file.name, r.file.length())
                    loadRecentExcelConversions(context)

                    _conversionState.value = ConversionState.Success(
                        outputFile = r.file,
                        contentUri = contentUri,
                        message = "Excel created — ${r.rowCount} rows across ${r.sheetCount} sheet(s).",
                        formattedSize = sizeFormatted,
                        isPdf = false
                    )
                },
                onFailure = { e ->
                    _conversionState.value = ConversionState.Error(e.message ?: "PDF to Excel conversion failed")
                }
            )
        }
    }
}
