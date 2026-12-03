package com.swiffle.app.ui.home

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.text.format.Formatter
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.HomeRepairService
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.StarBorder
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.swiffle.app.theme.LocalSwiffleColors
import com.swiffle.app.theme.Maroon700
import com.swiffle.app.ui.canvas.PdfSavedHighlights
import com.swiffle.app.ui.components.PdfThumbnailImage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

private enum class LibraryFilter(val label: String) {
    Recent("Recent"), Starred("Starred"), Annotated("Annotated")
}

private val groupShape = RoundedCornerShape(18.dp)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun QuietHomeWorkspace(
    files: List<RecentFile>,
    starredUris: Set<String>,
    showRecentDocs: Boolean,
    userName: String,
    userEmail: String?,
    avatarUrl: String?,
    onOpenPdf: () -> Unit,
    onOpenTools: () -> Unit,
    onOpenAi: () -> Unit,
    onOpenSettings: () -> Unit,
    onLogout: () -> Unit,
    onOpenDocument: (RecentFile) -> Unit,
    onToggleStar: (RecentFile) -> Unit,
    onRemove: (RecentFile) -> Unit
) {
    val colors = MaterialTheme.colorScheme
    val context = LocalContext.current
    val focus = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    var filter by rememberSaveable { mutableStateOf(LibraryFilter.Recent) }
    var query by rememberSaveable { mutableStateOf("") }
    var annotatedUris by remember { mutableStateOf<Set<String>?>(null) }
    LaunchedEffect(filter, files) {
        if (filter != LibraryFilter.Annotated) return@LaunchedEffect
        annotatedUris = null
        annotatedUris = withContext(Dispatchers.IO) {
            val bookmarks = context.getSharedPreferences("OrigamiBookmarks", Context.MODE_PRIVATE)
            files.mapNotNull { document ->
                val id = document.uri.toString()
                if (PdfSavedHighlights.read(context, id).isNotEmpty() ||
                    bookmarks.getStringSet("bookmarks_${document.uri.hashCode()}", null)?.isNotEmpty() == true
                ) id else null
            }.toSet()
        }
    }
    val results = remember(files, filter, query, starredUris, showRecentDocs, annotatedUris) {
        val term = query.trim()
        files.filter { document ->
            val id = document.uri.toString()
            val includesGroup = when (filter) {
                LibraryFilter.Recent -> showRecentDocs || term.isNotEmpty()
                LibraryFilter.Starred -> id in starredUris
                LibraryFilter.Annotated -> annotatedUris?.contains(id) == true
            }
            includesGroup && (term.isEmpty() || document.name.contains(term, ignoreCase = true))
        }
    }

    Scaffold(
        containerColor = colors.surface,
        contentWindowInsets = WindowInsets.safeDrawing,
        topBar = {
            Column {
                TopAppBar(
                    title = { Text("Workspace", modifier = Modifier.semantics { heading() }) },
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = colors.surface),
                    actions = {
                        IconButton(onClick = onOpenSettings, modifier = Modifier.testTag("home_settings_button")) {
                            Icon(Icons.Outlined.Settings, contentDescription = "Settings")
                        }
                        HomeAccountMenu(userName, userEmail, avatarUrl, onOpenSettings, onLogout)
                        Spacer(Modifier.width(6.dp))
                    }
                )
                HorizontalDivider(color = colors.outlineVariant)
            }
        }
    ) { padding ->
        Box(
            modifier = Modifier.fillMaxSize().padding(padding).consumeWindowInsets(padding).imePadding(),
            contentAlignment = Alignment.TopCenter
        ) {
            LazyColumn(
                modifier = Modifier.widthIn(max = 620.dp).fillMaxWidth().testTag("home_document_list"),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                item(key = "primary") {
                    Button(
                        onClick = onOpenPdf,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp).testTag("home_open_pdf"),
                        shape = groupShape,
                        colors = ButtonDefaults.buttonColors(containerColor = Maroon700, contentColor = colors.onPrimary)
                    ) {
                        Icon(Icons.Outlined.FolderOpen, contentDescription = null)
                        Spacer(Modifier.width(10.dp))
                        Text("Open PDF", style = MaterialTheme.typography.titleSmall)
                    }
                }
                item(key = "tools_heading") {
                    HomeHeading("Workspace tools", Modifier.padding(top = 12.dp))
                }
                item(key = "tools") {
                    Surface(
                        shape = groupShape,
                        color = colors.surfaceContainerLow,
                        border = BorderStroke(1.dp, colors.outlineVariant),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column {
                            HomeAction(Icons.Outlined.HomeRepairService, "Tools", "Convert and organise documents", onOpenTools)
                            HorizontalDivider(Modifier.padding(start = 52.dp), color = colors.outlineVariant)
                            HomeAction(Icons.Outlined.AutoAwesome, "Swiffle AI", "Ask questions and explain documents", onOpenAi)
                        }
                    }
                }
                item(key = "library_heading") {
                    HomeHeading("Documents", Modifier.padding(top = 12.dp))
                }
                item(key = "search") {
                    OutlinedTextField(
                        value = query,
                        onValueChange = { query = it },
                        modifier = Modifier.fillMaxWidth().testTag("home_search_input"),
                        label = { Text("Search documents") },
                        shape = RoundedCornerShape(14.dp),
                        singleLine = true,
                        leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                        trailingIcon = {
                            if (query.isNotEmpty()) {
                                IconButton(onClick = { query = "" }, modifier = Modifier.testTag("home_search_clear")) {
                                    Icon(Icons.Rounded.Close, contentDescription = "Clear search")
                                }
                            }
                        },
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(onSearch = {
                            focus.clearFocus()
                            keyboard?.hide()
                        })
                    )
                }
                item(key = "filters") {
                    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                        LibraryFilter.entries.forEachIndexed { index, candidate ->
                            SegmentedButton(
                                selected = candidate == filter,
                                onClick = { filter = candidate; focus.clearFocus(); keyboard?.hide() },
                                shape = SegmentedButtonDefaults.itemShape(index, LibraryFilter.entries.size),
                                icon = {},
                                label = { Text(candidate.label, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                            )
                        }
                    }
                }
                if (results.isEmpty()) {
                    item(key = "empty") {
                        val headline = when {
                            filter == LibraryFilter.Annotated && annotatedUris == null -> "Checking annotations…"
                            query.isNotBlank() -> "No matching documents"
                            filter == LibraryFilter.Starred -> "No starred documents"
                            filter == LibraryFilter.Annotated -> "No annotated documents"
                            !showRecentDocs -> "Recent documents are hidden"
                            else -> "No recent documents"
                        }
                        val detail = when {
                            filter == LibraryFilter.Annotated && annotatedUris == null -> null
                            query.isNotBlank() -> "Try another filename or a different filter."
                            filter == LibraryFilter.Starred -> "Star a document to keep it handy."
                            filter == LibraryFilter.Annotated -> "Saved highlights and bookmarks appear here."
                            !showRecentDocs -> "Change this in Settings → Reading & files."
                            else -> "Files you open will appear here."
                        }
                        Column(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 12.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(headline, style = MaterialTheme.typography.titleSmall)
                            detail?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant) }
                        }
                    }
                } else {
                    items(results, key = { it.uri.toString() }) { document ->
                        QuietRecentDocument(
                            document = document,
                            starred = document.uri.toString() in starredUris,
                            onOpen = { onOpenDocument(document) },
                            onStar = { onToggleStar(document) },
                            onRemove = { onRemove(document) },
                            modifier = Modifier.animateItem()
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun HomeHeading(text: String, modifier: Modifier = Modifier) {
    Text(
        text, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = modifier.padding(start = 4.dp).semantics { heading() }
    )
}

@Composable
private fun HomeAction(icon: ImageVector, title: String, description: String, onClick: () -> Unit) {
    Surface(onClick = onClick, color = MaterialTheme.colorScheme.surfaceContainerLow, modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.heightIn(min = 60.dp).padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, contentDescription = null, tint = LocalSwiffleColors.current.primaryAccent, modifier = Modifier.size(21.dp))
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleSmall)
                Text(description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Icon(Icons.Rounded.ChevronRight, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun HomeAccountMenu(userName: String, userEmail: String?, avatarUrl: String?, onSettings: () -> Unit, onLogout: () -> Unit) {
    var accountMenuExpanded by remember { mutableStateOf(false) }
    var confirmLogout by remember { mutableStateOf(false) }
    val colors = MaterialTheme.colorScheme
    Box {
        IconButton(onClick = { accountMenuExpanded = true }, modifier = Modifier.testTag("home_profile_button")
            .semantics { contentDescription = "Account menu" }) {
            Box(Modifier.size(34.dp).clip(CircleShape).background(colors.primaryContainer),
                contentAlignment = Alignment.Center) {
                if (avatarUrl.isNullOrBlank()) {
                    Text((userName.firstOrNull() ?: 'S').uppercase(),
                        style = MaterialTheme.typography.labelLarge, color = colors.onPrimaryContainer)
                } else {
                    AsyncImage(
                        model = if (avatarUrl.startsWith("http")) avatarUrl else File(avatarUrl),
                        contentDescription = null, contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                }
            }
        }
        DropdownMenu(expanded = accountMenuExpanded, onDismissRequest = { accountMenuExpanded = false }, shape = groupShape,
            containerColor = colors.surfaceContainerHigh, modifier = Modifier.widthIn(min = 196.dp, max = 260.dp)) {
            Column(Modifier.padding(horizontal = 14.dp, vertical = 8.dp)) {
                Text(userName, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(userEmail ?: "Local workspace", style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            HorizontalDivider(color = colors.outlineVariant)
            DropdownMenuItem(text = { Text("Settings") }, leadingIcon = { Icon(Icons.Outlined.Settings, null) },
                onClick = { accountMenuExpanded = false; onSettings() })
            DropdownMenuItem(text = { Text(if (userEmail == null) "Leave guest session" else "Sign out") },
                leadingIcon = { Icon(Icons.AutoMirrored.Rounded.Logout, null) },
                onClick = { accountMenuExpanded = false; confirmLogout = true })
        }
    }
    if (confirmLogout) {
        AlertDialog(
            onDismissRequest = { confirmLogout = false },
            title = { Text(if (userEmail == null) "Leave guest session?" else "Sign out?") },
            text = { Text("Your original files stay on this device.") },
            confirmButton = {
                TextButton(onClick = { confirmLogout = false; onLogout() }) {
                    Text(if (userEmail == null) "Leave session" else "Sign out")
                }
            },
            dismissButton = { TextButton(onClick = { confirmLogout = false }) { Text("Cancel") } }
        )
    }

}

@Composable
private fun QuietRecentDocument(
    document: RecentFile, starred: Boolean, onOpen: () -> Unit, onStar: () -> Unit, onRemove: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val colors = MaterialTheme.colorScheme
    var menu by remember { mutableStateOf(false) }
    val subtitle = remember(document.timestamp, document.size, context) {
        val date = formatRecentTime(document.timestamp)
        if (document.size > 0) "$date · ${Formatter.formatShortFileSize(context, document.size)}" else date
    }
    Surface(
        onClick = onOpen, shape = groupShape, color = colors.surfaceContainerLow,
        border = BorderStroke(1.dp, colors.outlineVariant),
        modifier = modifier.fillMaxWidth().testTag("document_row_${document.name}")
    ) {
        Row(Modifier.padding(start = 12.dp, end = 5.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(width = 36.dp, height = 46.dp).clip(RoundedCornerShape(8.dp))
                .background(colors.surfaceContainerHighest), contentAlignment = Alignment.Center) {
                if (document.name.endsWith(".pdf", ignoreCase = true)) {
                    PdfThumbnailImage(document.uri, Modifier.fillMaxSize(), cornerRadius = 8.dp)
                } else Icon(Icons.Outlined.Description, contentDescription = null, tint = colors.onSurfaceVariant)
            }
            Spacer(Modifier.width(11.dp))
            Column(Modifier.weight(1f)) {
                Text(document.name, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(subtitle, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
            }
            IconButton(onClick = onStar, modifier = Modifier.testTag("star_btn_${document.name}")) {
                Icon(if (starred) Icons.Rounded.Star else Icons.Outlined.StarBorder,
                    contentDescription = if (starred) "Remove star" else "Star document",
                    tint = if (starred) LocalSwiffleColors.current.primaryAccent else colors.onSurfaceVariant,
                    modifier = Modifier.size(21.dp))
            }
            Box {
                IconButton(onClick = { menu = true }, modifier = Modifier.testTag("more_btn_${document.name}")) {
                    Icon(Icons.Rounded.MoreVert, contentDescription = "Document options", modifier = Modifier.size(21.dp))
                }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }, shape = groupShape,
                    containerColor = colors.surfaceContainerHigh) {
                    DropdownMenuItem(text = { Text("Open") }, leadingIcon = { Icon(Icons.Outlined.FolderOpen, null) },
                        onClick = { menu = false; onOpen() })
                    DropdownMenuItem(text = { Text("Share file") }, leadingIcon = { Icon(Icons.Outlined.Share, null) },
                        onClick = {
                            menu = false
                            runCatching {
                                val intent = Intent(Intent.ACTION_SEND).apply {
                                    type = context.contentResolver.getType(document.uri) ?: "application/octet-stream"
                                    putExtra(Intent.EXTRA_STREAM, document.uri)
                                    clipData = ClipData.newRawUri("Document", document.uri)
                                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                }
                                context.startActivity(Intent.createChooser(intent, "Share document"))
                            }
                                .onFailure { Toast.makeText(context, "Could not open the share menu.", Toast.LENGTH_SHORT).show() }
                        })
                    DropdownMenuItem(text = { Text("Remove from library", color = colors.error) },
                        leadingIcon = { Icon(Icons.Rounded.DeleteOutline, null, tint = colors.error) },
                        onClick = { menu = false; onRemove() })
                }
            }
        }
    }
}
