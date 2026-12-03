package com.swiffle.app.ui.home

import android.content.Context
import android.content.Intent
import android.os.Build
import android.net.Uri
import android.provider.OpenableColumns
import android.text.format.DateUtils
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.testTag
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.swiffle.app.auth.OrigamiAuth
import com.swiffle.app.ui.canvas.PdfCanvasScreen
import com.swiffle.app.ui.canvas.PdfPreloader
import com.swiffle.app.ui.canvas.pdfOpeningBackdropTreatment
import com.swiffle.app.ui.viewer.UniversalDocumentViewerScreen
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

const val MAX_RECENT_FILES = 15

@Immutable
data class RecentFile(
    val uri: Uri,
    val name: String,
    val timestamp: Long,
    val size: Long
)

fun getFileName(context: Context, uri: Uri): String {
    var result: String? = null
    if (uri.scheme == "content") {
        val cursor = context.contentResolver.query(uri, null, null, null, null)
        try {
            if (cursor != null && cursor.moveToFirst()) {
                val index = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (index != -1) {
                    result = cursor.getString(index)
                }
            }
        } catch (_: Exception) {
        } finally {
            cursor?.close()
        }
    }
    if (result == null) {
        result = uri.path
        val cut = result?.lastIndexOf('/') ?: -1
        if (cut != -1) {
            result = result?.substring(cut + 1)
        }
    }
    return result ?: "Document.pdf"
}

fun getFileSize(context: Context, uri: Uri): Long {
    var size = 0L
    if (uri.scheme == "content") {
        val cursor = context.contentResolver.query(uri, null, null, null, null)
        try {
            if (cursor != null && cursor.moveToFirst()) {
                val index = cursor.getColumnIndex(OpenableColumns.SIZE)
                if (index != -1) {
                    size = cursor.getLong(index)
                }
            }
        } catch (_: Exception) {
        } finally {
            cursor?.close()
        }
    } else if (uri.scheme == "file" && uri.path != null) {
        try {
            size = File(uri.path!!).length()
        } catch (_: Exception) {}
    }
    return size
}

fun formatRecentTime(timestamp: Long): String {
    val now = System.currentTimeMillis()
    val diffSec = ((now - timestamp) / 1000L).coerceAtLeast(0L)
    return when {
        diffSec < 15 -> "Just now"
        diffSec < 60 -> "${diffSec}s ago"
        diffSec < 3600 -> "${diffSec / 60}m ago"
        diffSec < 86400 -> "${diffSec / 3600}h ago"
        diffSec < 7 * 86400 -> "${diffSec / 86400}d ago"
        else -> DateUtils.getRelativeTimeSpanString(
            timestamp,
            now,
            DateUtils.DAY_IN_MILLIS
        ).toString()
    }
}

private val SUPPORTED_DOC_MIME_TYPES = arrayOf(
    "application/pdf",
    "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
    "application/vnd.ms-excel",
    "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
    "application/msword",
    "text/markdown",
    "text/html",
    "*/*"
)

/**
 * Swiffle Home Screen & Navigation Drawer
 * Document workspace, with a solid Material hierarchy shared with Settings.
 */
@Composable
fun HomeScreen(
    externalPdfUri: Uri? = null,
    onConsumeExternalPdf: () -> Unit = {},
    onConvert: () -> Unit = {},
    onOpenSettings: () -> Unit = {},
    onOpenAiChat: () -> Unit = {},
    onLogout: () -> Unit = {}
) {
    val context = LocalContext.current
    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current
    val sharedPref = remember { context.getSharedPreferences("OrigamiPrefs", Context.MODE_PRIVATE) }
    val lifecycleOwner = LocalLifecycleOwner.current

    var selectedPdfData by remember { mutableStateOf<Pair<Uri, String>?>(null) }

    fun getEffectiveAvatar(): String? {
        val email = sharedPref.getString("google_user_email", null) ?: OrigamiAuth.getCurrentUserEmail(context)
        val isGoogleUser = email != null && sharedPref.getString("user_mode", "") != "guest"
        return if (isGoogleUser) {
            sharedPref.getString("google_user_avatar_url", null)
                ?: sharedPref.getString("google_user_avatar", null)
                ?: OrigamiAuth.getCurrentUserAvatarUrl(context)
        } else {
            val f = File(context.filesDir, "custom_profile_avatar.jpg")
            if (f.exists()) f.absolutePath
            else sharedPref.getString("google_user_avatar", null)
                ?: sharedPref.getString("google_user_avatar_url", null)
        }
    }

    var currentUserEmail by remember {
        mutableStateOf(sharedPref.getString("google_user_email", null) ?: OrigamiAuth.getCurrentUserEmail(context))
    }
    var currentUserAvatarUrl by remember { mutableStateOf(getEffectiveAvatar()) }
    var currentUserName by remember {
        val email = sharedPref.getString("google_user_email", null) ?: OrigamiAuth.getCurrentUserEmail(context)
        val isGoogleUser = email != null && sharedPref.getString("user_mode", "") != "guest"
        mutableStateOf(
            if (isGoogleUser) {
                sharedPref.getString("google_user_name", null)
                    ?: OrigamiAuth.getCurrentUserName(context)
                    ?: "User"
            } else {
                sharedPref.getString("google_user_name", "Guest User") ?: "Guest User"
            }
        )
    }

    fun refreshProfile() {
        currentUserAvatarUrl = getEffectiveAvatar()
        currentUserEmail = sharedPref.getString("google_user_email", null) ?: OrigamiAuth.getCurrentUserEmail(context)
        val isGoogleUser = currentUserEmail != null && sharedPref.getString("user_mode", "") != "guest"
        currentUserName = if (isGoogleUser) {
            sharedPref.getString("google_user_name", null)
                ?: OrigamiAuth.getCurrentUserName(context)
                ?: "User"
        } else {
            sharedPref.getString("google_user_name", "Guest User") ?: "Guest User"
        }
    }

    val authState by OrigamiAuth.authState.collectAsState()
    LaunchedEffect(Unit, authState) {
        refreshProfile()
    }

    fun loadRecentFiles(): List<RecentFile> {
        return try {
            val jsonStr = sharedPref.getString("recentFiles", "[]") ?: "[]"
            val array = JSONArray(jsonStr)
            val list = mutableListOf<RecentFile>()
            for (i in 0 until array.length()) {
                val obj = array.getJSONObject(i)
                val timestamp = if (obj.has("timestamp")) obj.optLong("timestamp", System.currentTimeMillis()) else System.currentTimeMillis()
                val size = if (obj.has("size")) {
                    when (val s = obj.opt("size")) {
                        is Number -> s.toLong()
                        is String -> s.toLongOrNull() ?: 0L
                        else -> 0L
                    }
                } else 0L
                list.add(RecentFile(Uri.parse(obj.getString("uri")), obj.getString("name"), timestamp, size))
            }
            list.sortedByDescending { it.timestamp }.take(MAX_RECENT_FILES)
        } catch (_: Exception) {
            emptyList()
        }
    }

    var showRecentDocs by remember {
        mutableStateOf(sharedPref.getBoolean("pref_show_recent_documents", true))
    }
    var askBeforeDelete by remember {
        mutableStateOf(sharedPref.getBoolean("pref_confirm_file_delete", true))
    }
    var filePendingDelete by remember { mutableStateOf<RecentFile?>(null) }
    var recentFiles by remember { mutableStateOf(loadRecentFiles()) }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                refreshProfile()
                showRecentDocs = sharedPref.getBoolean("pref_show_recent_documents", true)
                askBeforeDelete = sharedPref.getBoolean("pref_confirm_file_delete", true)
                recentFiles = loadRecentFiles()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    var starredUris by remember {
        mutableStateOf(
            try {
                (sharedPref.getStringSet("starred_files", emptySet()) ?: emptySet()).toSet()
            } catch (_: Exception) {
                emptySet()
            }
        )
    }

    fun toggleStar(uri: Uri) {
        val s = uri.toString()
        val next = if (starredUris.contains(s)) starredUris - s else starredUris + s
        starredUris = next
        sharedPref.edit().putStringSet("starred_files", next).apply()
    }

    fun persistRecentList(list: List<RecentFile>) {
        val array = JSONArray()
        list.take(MAX_RECENT_FILES).forEach {
            array.put(
                JSONObject().apply {
                    put("uri", it.uri.toString())
                    put("name", it.name)
                    put("timestamp", it.timestamp)
                    put("size", it.size)
                }
            )
        }
        sharedPref.edit().putString("recentFiles", array.toString()).apply()
    }

    fun deleteRecentFile(file: RecentFile) {
        val newList = recentFiles.filter { it.uri != file.uri }
        recentFiles = newList
        persistRecentList(newList)
    }

    fun addRecentFile(uri: Uri, name: String) {
        val now = System.currentTimeMillis()
        val existingFile = recentFiles.firstOrNull { it.uri == uri }
        val size = if (existingFile != null && existingFile.size > 0) {
            existingFile.size
        } else {
            val queried = getFileSize(context, uri)
            if (queried > 0) queried else (existingFile?.size ?: 0L)
        }
        val filtered = recentFiles.filter { it.uri != uri }
        val newList = (listOf(RecentFile(uri, name, now, size)) + filtered).take(MAX_RECENT_FILES)
        recentFiles = newList
        persistRecentList(newList)

        Thread {
            try {
                val vaultDir = File(context.filesDir, "recent_vault")
                if (!vaultDir.exists()) vaultDir.mkdirs()
                val vaultFile = File(vaultDir, "vault_${uri.hashCode().toUInt()}.pdf")
                if (!vaultFile.exists() || vaultFile.length() == 0L) {
                    context.contentResolver.openInputStream(uri)?.use { input ->
                        val tmp = File(vaultDir, "${vaultFile.name}.tmp")
                        tmp.outputStream().use { output -> input.copyTo(output) }
                        if (tmp.exists() && tmp.length() > 0) {
                            tmp.renameTo(vaultFile)
                        }
                    }
                }
            } catch (_: Exception) {}
        }.start()
    }

    LaunchedEffect(recentFiles) {
        if (recentFiles.isNotEmpty()) {
            val topDoc = recentFiles.first()
            PdfPreloader.preload(context, topDoc.uri, topDoc.name, 10)
        }
    }

    fun openDocument(uri: Uri, name: String) {
        selectedPdfData = uri to name
    }

    val pdfPickerLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) {
            try {
                context.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            } catch (_: Exception) {}

            val fileName = getFileName(context, uri)
            PdfPreloader.preload(context, uri, fileName, 10)
            addRecentFile(uri, fileName)
            openDocument(uri, fileName)
        }
    }

    LaunchedEffect(externalPdfUri) {
        if (externalPdfUri != null) {
            val fileName = getFileName(context, externalPdfUri)
            PdfPreloader.preload(context, externalPdfUri, fileName, 10)
            addRecentFile(externalPdfUri, fileName)
            openDocument(externalPdfUri, fileName)
            onConsumeExternalPdf()
        }
    }

    val document = selectedPdfData
    val isPdf = document != null && document.second.substringAfterLast('.', "").lowercase() !in
        listOf("xlsx", "xls", "csv", "docx", "doc", "md", "markdown", "html", "htm")
    var opening by remember(document) { mutableStateOf(isPdf) }
    fun openPicker() {
        focusManager.clearFocus()
        keyboardController?.hide()
        pdfPickerLauncher.launch(SUPPORTED_DOC_MIME_TYPES)
    }
    val workspaceState = rememberSaveableStateHolder()
    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface)) {
        if (document == null || opening) {
            workspaceState.SaveableStateProvider("workspace") {
                // The workspace owns the pixels behind the reader, not the transparent PDF canvas.
                val backdrop = pdfOpeningBackdropTreatment(
                    opening = opening,
                    blurAvailable = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                        LocalView.current.isHardwareAccelerated
                )
                Box(
                    Modifier.fillMaxSize()
                        .then(if (backdrop.blur) Modifier.blur(20.dp) else Modifier)
                        .then(if (opening) Modifier.clearAndSetSemantics {} else Modifier)
                ) {
                    QuietHomeWorkspace(
                        files = recentFiles,
                        starredUris = starredUris,
                        showRecentDocs = showRecentDocs,
                        userName = currentUserName,
                        userEmail = currentUserEmail,
                        avatarUrl = currentUserAvatarUrl,
                        onOpenPdf = ::openPicker,
                        onOpenTools = onConvert,
                        onOpenAi = onOpenAiChat,
                        onOpenSettings = onOpenSettings,
                        onLogout = onLogout,
                        onOpenDocument = { file ->
                            focusManager.clearFocus()
                            keyboardController?.hide()
                            addRecentFile(file.uri, file.name)
                            PdfPreloader.preload(context, file.uri, file.name, 10)
                            openDocument(file.uri, file.name)
                        },
                        onToggleStar = { toggleStar(it.uri) },
                        onRemove = { file ->
                            if (askBeforeDelete) filePendingDelete = file else deleteRecentFile(file)
                        }
                    )
                }
                if (opening) {
                    Box(
                        Modifier.matchParentSize().background(Color.Black.copy(alpha = backdrop.dimAmount))
                            .pointerInput(Unit) {
                                awaitPointerEventScope {
                                    while (true) awaitPointerEvent().changes.forEach { it.consume() }
                                }
                            }
                    )
                }
            }
            filePendingDelete?.let { target ->
                AlertDialog(
                    onDismissRequest = { filePendingDelete = null },
                    title = { Text("Remove from library?") },
                    text = { Text("“${target.name}” will no longer appear in recents. The original stays on your device.") },
                    confirmButton = {
                        TextButton(
                            onClick = { deleteRecentFile(target); filePendingDelete = null },
                            modifier = Modifier.testTag("confirm_delete_button")
                        ) { Text("Remove", color = MaterialTheme.colorScheme.error) }
                    },
                    dismissButton = {
                        TextButton(
                            onClick = { filePendingDelete = null },
                            modifier = Modifier.testTag("cancel_delete_button")
                        ) { Text("Cancel") }
                    }
                )
            }
        }
        if (document != null) {
            val close = { selectedPdfData = null; onConsumeExternalPdf(); Unit }
            if (isPdf) {
                PdfCanvasScreen(pdfUri = document.first, pdfTitle = document.second, onBack = close,
                    transparentOpening = true, onOpeningChanged = { opening = it })
            } else {
                UniversalDocumentViewerScreen(uri = document.first, fileName = document.second, onBack = close)
            }
        }
    }
}
