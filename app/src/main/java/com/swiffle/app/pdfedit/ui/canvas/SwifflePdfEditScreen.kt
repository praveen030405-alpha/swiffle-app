package com.swiffle.app.pdfedit.ui.canvas

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.res.ResourcesCompat
import com.swiffle.app.R
import com.swiffle.app.pdfedit.markup.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.hypot
import kotlin.math.sqrt

private data class MarkupPage(val bitmap: Bitmap, val width: Float, val height: Float, val count: Int, val index: Int)
private val MarkupColors = listOf(
    "Cerise" to 0xffa92553.toInt(), "Amber" to 0xffce8305.toInt(),
    "Blue" to 0xff1d57a7.toInt(), "Green" to 0xff24724d.toInt(), "Ink" to 0xff271a25.toInt()
)

private fun loadMarkupPage(context: Context, uri: Uri, index: Int): MarkupPage {
    val descriptor = runCatching { context.contentResolver.openFileDescriptor(uri, "r") }.getOrNull()
        ?: markupFallback(context, uri)?.let { ParcelFileDescriptor.open(it, ParcelFileDescriptor.MODE_READ_ONLY) }
        ?: error("The source PDF could not be opened.")
    val renderer = try { PdfRenderer(descriptor) } catch (error: Exception) {
        descriptor.close()
        throw error
    }
    return renderer.use { pdf ->
        require(pdf.pageCount > 0) { "This PDF contains no pages." }
        val actual = index.coerceIn(0, pdf.pageCount - 1)
        pdf.openPage(actual).use { page ->
            val scale = minOf(2.6, sqrt(8_000_000.0 / (page.width.toDouble() * page.height)))
            val bitmap = Bitmap.createBitmap((page.width * scale).toInt().coerceAtLeast(1),
                (page.height * scale).toInt().coerceAtLeast(1), Bitmap.Config.ARGB_8888)
            bitmap.eraseColor(android.graphics.Color.WHITE)
            page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
            MarkupPage(bitmap, page.width.toFloat(), page.height.toFloat(), pdf.pageCount, actual)
        }
    }
}

private fun hitMark(mark: PdfMark, point: MarkupPoint): Boolean {
    val p = mark.points
    if (p.isEmpty()) return false
    val pad = .022f
    if (mark.tool == MarkupTool.TEXT) {
        val a = p.first()
        return point.x in (a.x - pad)..minOf(1f, a.x + (mark.text.take(40).length * .010f).coerceAtLeast(.07f)) &&
            point.y in (a.y - pad * 1.8f)..(a.y + pad)
    }
    if (mark.tool == MarkupTool.BOX || mark.tool == MarkupTool.HIGHLIGHT) {
        return point.x in (p.minOf { it.x } - pad)..(p.maxOf { it.x } + pad) &&
            point.y in (p.minOf { it.y } - pad)..(p.maxOf { it.y } + pad)
    }
    return p.zipWithNext().any { (a,b) ->
        val dx = b.x - a.x; val dy = b.y - a.y
        val distanceSquared = dx*dx + dy*dy
        val t = if (distanceSquared > 0) (((point.x-a.x)*dx+(point.y-a.y)*dy)/distanceSquared).coerceIn(0f,1f) else 0f
        hypot(point.x-a.x-dx*t, point.y-a.y-dy*t) <= pad
    }
}

/**
 * Separate, non-destructive Android PDF markup workspace.
 * [onSaved] is retained for existing callers but intentionally never invoked: its legacy
 * implementation copied the output over the original document URI and its local vault copy.
 */
@Suppress("UNUSED_PARAMETER")
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SwifflePdfEditScreen(
    pdfUri: Uri,
    initialPageIndex: Int = 0,
    onBack: () -> Unit,
    onSaved: (File) -> Unit = {}
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val font = remember(context) { ResourcesCompat.getFont(context, R.font.claude_sans) ?: Typeface.SANS_SERIF }
    var page by remember(pdfUri) { mutableIntStateOf(initialPageIndex.coerceAtLeast(0)) }
    var count by remember(pdfUri) { mutableIntStateOf(0) }
    var rendered by remember(pdfUri) { mutableStateOf<MarkupPage?>(null) }
    var loadError by remember(pdfUri) { mutableStateOf("") }
    var zoom by remember(pdfUri) { mutableFloatStateOf(1f) }
    var marks by remember(pdfUri) { mutableStateOf<List<PdfMark>>(emptyList()) }
    var past by remember(pdfUri) { mutableStateOf<List<List<PdfMark>>>(emptyList()) }
    var future by remember(pdfUri) { mutableStateOf<List<List<PdfMark>>>(emptyList()) }
    var lastExport by remember(pdfUri) { mutableStateOf<List<PdfMark>>(emptyList()) }
    var sequence by remember(pdfUri) { mutableLongStateOf(0L) }
    var selected by remember(pdfUri) { mutableStateOf<Long?>(null) }
    var active by remember(pdfUri) { mutableStateOf(MarkupTool.SELECT) }
    var inkColor by remember { mutableIntStateOf(MarkupColors.first().second) }
    var inkWidth by remember { mutableFloatStateOf(2f) }
    var labelPoint by remember { mutableStateOf<MarkupPoint?>(null) }
    var label by remember { mutableStateOf("") }
    var labelEditId by remember { mutableStateOf<Long?>(null) }
    var showStyle by remember { mutableStateOf(false) }
    var showIndex by remember { mutableStateOf(false) }
    var showRepeat by remember { mutableStateOf(false) }
    var repeatRange by remember { mutableStateOf("") }
    var repeatError by remember { mutableStateOf(false) }
    var showJump by remember { mutableStateOf(false) }
    var jumpValue by remember { mutableStateOf("") }
    var discard by remember { mutableStateOf(false) }
    var exporting by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf("") }
    var draft by remember(pdfUri, page, active) { mutableStateOf<List<MarkupPoint>>(emptyList()) }
    val selectedMark = marks.firstOrNull { it.id == selected }
    val primary = MaterialTheme.colorScheme.primary

    fun commit(next: List<PdfMark>) {
        past = (past + listOf(marks)).takeLast(36)
        marks = next
        future = emptyList()
    }
    fun add(tool: MarkupTool, points: List<MarkupPoint>, phrase: String = "") {
        if (marks.size >= 350) { message = "Export this draft before adding more marks."; return }
        val next = PdfMark(++sequence, page, tool, points, inkColor, inkWidth, phrase)
        commit(marks + next)
        selected = next.id
        message = "${tool.label} added to page ${page + 1}."
    }
    fun exit() {
        if (exporting) return
        if (marks != lastExport) discard = true else onBack()
    }
    BackHandler { exit() }
    val finish = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/pdf")) { destination ->
        if (destination == null) return@rememberLauncherForActivityResult
        val snapshot = marks.toList()
        scope.launch {
            exporting = true
            message = "Exporting a separate PDF…"
            try {
                withContext(Dispatchers.IO) { exportPdfMarks(context, pdfUri, destination, snapshot) }
                lastExport = snapshot
                message = "Marked PDF saved. The original is unchanged."
            } catch (error: Exception) {
                message = error.message ?: "PDF export failed. Your marks are still here."
            } finally { exporting = false }
        }
    }

    LaunchedEffect(pdfUri, page) {
        rendered = null; loadError = ""
        try {
            val next = withContext(Dispatchers.IO) { loadMarkupPage(context, pdfUri, page) }
            count = next.count
            if (next.index != page) page = next.index else rendered = next
        } catch (error: Exception) {
            if (error is kotlinx.coroutines.CancellationException) throw error
            loadError = error.message ?: "Could not render the page."
        }
    }

    Column(
        Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)
            .statusBarsPadding().navigationBarsPadding().testTag("pdf-markup-editor")
    ) {
        Surface(color = MaterialTheme.colorScheme.surface) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = { exit() }, enabled = !exporting) { Text("Back") }
                Column(Modifier.weight(1f).padding(horizontal = 6.dp)) {
                    Text("PDF editor", style = MaterialTheme.typography.titleMedium)
                    Text("Non-destructive markup", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Button(onClick = {
                    val name = pdfUri.lastPathSegment.orEmpty().substringAfterLast('/').substringAfterLast(':')
                        .substringBeforeLast('.').take(90).ifBlank { "Document" }
                    finish.launch("$name-marked.pdf")
                }, enabled = marks.isNotEmpty() && !exporting, modifier = Modifier.testTag("markup-export-copy")) {
                    Text(if (exporting) "Saving…" else "Export copy", maxLines = 1)
                }
            }
        }
        HorizontalDivider()
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 9.dp),
            horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = { page--; selected = null }, enabled = page > 0 && !exporting) { Text("‹") }
            AssistChip(onClick = { jumpValue = (page + 1).toString(); showJump = true }, enabled = count > 0, label = {
                Text("Page ${page + 1} / ${count.coerceAtLeast(1)}")
            })
            TextButton(onClick = { page++; selected = null }, enabled = page + 1 < count && !exporting) { Text("›") }
            TextButton(onClick = { zoom = (zoom - .25f).coerceAtLeast(1f) }, enabled = zoom > 1f) { Text("−") }
            TextButton(onClick = { zoom = 1f }, modifier = Modifier.semantics { contentDescription = "Fit page" }) { Text("${(zoom * 100).toInt()}%") }
            TextButton(onClick = { zoom = (zoom + .25f).coerceAtMost(2.5f) }, enabled = zoom < 2.5f) { Text("+") }
        }
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth().clipToBounds().background(MaterialTheme.colorScheme.surfaceVariant)) {
            val picture = rendered
            if (picture != null) {
                val scaleForPage = minOf((maxWidth - 20.dp).value / picture.width, (maxHeight - 18.dp).value / picture.height).coerceAtLeast(.05f)
                val w = (picture.width * scaleForPage * zoom).dp
                val h = (picture.height * scaleForPage * zoom).dp
                val pageMarks = marks.filter { it.page == picture.index }
                val canvasWidth = maxOf(w + 20.dp, maxWidth)
                val canvasHeight = maxOf(h + 18.dp, maxHeight)
                Box(Modifier.fillMaxSize().horizontalScroll(rememberScrollState()).verticalScroll(rememberScrollState())) {
                    Box(Modifier.width(canvasWidth).height(canvasHeight), contentAlignment = Alignment.Center) {
                        Box(Modifier.width(w).height(h).clipToBounds().background(Color.White).testTag("markup-page")) {
                            Image(picture.bitmap.asImageBitmap(), contentDescription = "PDF page ${picture.index + 1}",
                                contentScale = ContentScale.FillBounds, modifier = Modifier.fillMaxSize())
                            val marksNow by rememberUpdatedState(pageMarks)
                            val drawGesture = if (active == MarkupTool.SELECT || active == MarkupTool.TEXT) {
                                Modifier.pointerInput(active, picture.index, exporting) {
                                    detectTapGestures { point ->
                                        if (exporting) return@detectTapGestures
                                        val p = MarkupPoint(point.x / size.width, point.y / size.height).clamped()
                                        if (active == MarkupTool.TEXT) { label = ""; labelEditId = null; labelPoint = p }
                                        else selected = marksNow.lastOrNull { hitMark(it, p) }?.id
                                    }
                                }
                            } else Modifier.pointerInput(active, picture.index, exporting, inkColor, inkWidth) {
                                if (!exporting) detectDragGestures(
                                    onDragStart = { p -> draft = listOf(MarkupPoint(p.x / size.width, p.y / size.height).clamped()) },
                                    onDrag = { change, _ ->
                                        change.consume()
                                        val p = MarkupPoint(change.position.x / size.width, change.position.y / size.height).clamped()
                                        if (draft.isNotEmpty()) draft = if (active == MarkupTool.INK) {
                                            if (draft.size < 1400) draft + p else draft
                                        } else listOf(draft.first(), p)
                                    },
                                    onDragCancel = { draft = emptyList() },
                                    onDragEnd = {
                                        val trace = draft
                                        draft = emptyList()
                                        if (trace.size > 1 && (active == MarkupTool.INK ||
                                                hypot(trace.last().x - trace.first().x, trace.last().y - trace.first().y) > .006f)) {
                                            add(active, trace)
                                        }
                                    }
                                )
                            }
                            Canvas(Modifier.fillMaxSize().then(drawGesture).testTag("markup-mark-layer")) {
                                fun pos(p: MarkupPoint) = Offset(size.width * p.x, size.height * p.y)
                                fun trace(points: List<MarkupPoint>) = Path().apply {
                                    val a = pos(points.first()); moveTo(a.x, a.y)
                                    points.drop(1).forEach { p -> val b = pos(p); lineTo(b.x, b.y) }
                                }
                                val pixelsPerPoint = size.width / picture.width
                                val paths = pageMarks + if (draft.size > 1) listOf(PdfMark(-1, page, active, draft, inkColor, inkWidth)) else emptyList()
                                for (mark in paths) {
                                    val points = mark.points
                                    if (points.isEmpty()) continue
                                    val a = pos(points.first()); val b = pos(points.last())
                                    val color = Color(mark.color)
                                    val weight = (mark.width * pixelsPerPoint).coerceAtLeast(.7f)
                                    when (mark.tool) {
                                        MarkupTool.TEXT -> drawIntoCanvas { canvas ->
                                            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                                                this.color = mark.color
                                                typeface = font
                                                textSize = mark.fontSize * pixelsPerPoint
                                            }
                                            mark.text.lines().forEachIndexed { i, line ->
                                                canvas.nativeCanvas.drawText(line, a.x, a.y + i * paint.textSize * 1.23f, paint)
                                            }
                                        }
                                        MarkupTool.INK -> if (points.size > 1) drawPath(trace(points), color,
                                            style = Stroke(weight, cap = StrokeCap.Round, join = StrokeJoin.Round))
                                        MarkupTool.BOX, MarkupTool.HIGHLIGHT -> {
                                            val top = Offset(minOf(a.x,b.x), minOf(a.y,b.y))
                                            val extent = Size(kotlin.math.abs(a.x-b.x), kotlin.math.abs(a.y-b.y))
                                            if (mark.tool == MarkupTool.HIGHLIGHT) drawRect(color.copy(alpha = .28f), top, extent, blendMode = BlendMode.Multiply)
                                            else drawRect(color, top, extent, style = Stroke(weight))
                                        }
                                        MarkupTool.ARROW -> {
                                            drawLine(color, a, b, weight, StrokeCap.Round)
                                            arrowHead(points.first(), points.last(), picture.width, picture.height, mark.width)
                                                .forEach { tip -> drawLine(color, b, pos(tip), weight, StrokeCap.Round) }
                                        }
                                        MarkupTool.SELECT -> Unit
                                    }
                                    if (mark.id == selected && active == MarkupTool.SELECT) {
                                        val minX = points.minOf { it.x } * size.width - 6f
                                        val minY = points.minOf { it.y } * size.height - if (mark.tool == MarkupTool.TEXT) 19f else 6f
                                        val spanX = (points.maxOf { it.x } - points.minOf { it.x }) * size.width + 12f
                                        val spanY = (points.maxOf { it.y } - points.minOf { it.y }) * size.height + 12f
                                        drawRect(Color(0xFF8F2148), Offset(minX,minY), Size(spanX,spanY), style = Stroke(2f))
                                    }
                                }
                            }
                        }
                    }
                }
            } else if (loadError.isBlank()) {
                CircularProgressIndicator(Modifier.align(Alignment.Center))
            } else {
                Text("Page could not be opened. $loadError", Modifier.align(Alignment.Center).padding(22.dp),
                    color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
            }
        }
        Surface(color = MaterialTheme.colorScheme.surface, tonalElevation = 2.dp) {
            Column(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 3.dp)) {
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    for (tool in MarkupTool.entries) {
                        FilterChip(selected = active == tool, enabled = rendered != null && !exporting, onClick = {
                            active = tool
                            if (tool != MarkupTool.SELECT) selected = null
                        }, label = { Text(tool.label) }, modifier = Modifier.testTag("markup-tool-${tool.name.lowercase()}"))
                    }
                }
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = {
                        future = future + listOf(marks); marks = past.last(); past = past.dropLast(1); selected = null
                    }, enabled = past.isNotEmpty() && !exporting) { Text("Undo") }
                    TextButton(onClick = {
                        past = past + listOf(marks); marks = future.last(); future = future.dropLast(1); selected = null
                    }, enabled = future.isNotEmpty() && !exporting) { Text("Redo") }
                    TextButton(onClick = { if (selectedMark != null) inkWidth = selectedMark.width; showStyle = true }, enabled = !exporting) { Text("Style") }
                    TextButton(onClick = { showIndex = true }, enabled = marks.isNotEmpty()) { Text("Marks (${marks.size})") }
                    if (selectedMark != null && active == MarkupTool.SELECT) {
                        if (selectedMark.tool == MarkupTool.TEXT) {
                            TextButton(onClick = {
                                labelEditId = selectedMark.id; label = selectedMark.text; labelPoint = selectedMark.points.first()
                            }, enabled = !exporting) { Text("Edit label") }
                        }
                        TextButton(onClick = { repeatRange = ""; repeatError = false; showRepeat = true }, enabled = count > 1 && !exporting) { Text("Repeat") }
                        TextButton(onClick = { commit(marks.filterNot { it.id == selected }); selected = null }, enabled = !exporting) { Text("Remove") }
                    }
                }
                Text(message.ifBlank { if (active == MarkupTool.SELECT) "Select a mark, or choose a tool. Marks are not redactions." else if (active == MarkupTool.TEXT) "Tap the page to place text." else "Drag on the page to add ${active.label.lowercase()}." },
                    style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(start = 10.dp, bottom = 7.dp).testTag("markup-status"), maxLines = 3, overflow = TextOverflow.Ellipsis)
            }
        }
    }

    if (labelPoint != null) AlertDialog(
        onDismissRequest = { labelPoint = null }, title = { Text(if (labelEditId == null) "Place text" else "Edit label") },
        text = { OutlinedTextField(value = label, onValueChange = { label = it.take(350) }, label = { Text("Label") }, minLines = 2,
            modifier = Modifier.fillMaxWidth().testTag("markup-label-text")) },
        confirmButton = { TextButton(onClick = {
            val p = labelPoint ?: return@TextButton
            val id = labelEditId
            if (id == null) add(MarkupTool.TEXT, listOf(p), label.trim())
            else commit(marks.map { if (it.id == id) it.copy(text = label.trim()) else it })
            labelPoint = null; labelEditId = null
        }, enabled = label.isNotBlank()) { Text(if (labelEditId == null) "Add text" else "Update label") } },
        dismissButton = { TextButton(onClick = { labelPoint = null }) { Text("Cancel") } }
    )
    if (showStyle) AlertDialog(onDismissRequest = { showStyle = false }, title = { Text("Markup style") }, text = {
        Column {
            Text("Color", style = MaterialTheme.typography.labelMedium)
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                MarkupColors.forEach { (name, value) ->
                    FilterChip(selected = value == (selectedMark?.color ?: inkColor), onClick = {
                        inkColor = value
                        if (selectedMark != null) commit(marks.map { if (it.id == selectedMark.id) it.copy(color = value) else it })
                    }, label = { Text(name) }, leadingIcon = {
                        Box(Modifier.size(10.dp).background(Color(value), RoundedCornerShape(5.dp)))
                    })
                }
            }
            Text("Stroke")
            Slider(value = inkWidth, onValueChange = { inkWidth = it }, onValueChangeFinished = {
                if (selectedMark != null) commit(marks.map { if (it.id == selectedMark.id) it.copy(width = inkWidth) else it })
            }, valueRange = 1f..7f, steps = 5)
            if (selectedMark != null) {
                Text("Nudge selected mark")
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                    for ((direction, shift) in listOf(
                        "Left" to MarkupPoint(-.012f, 0f), "Up" to MarkupPoint(0f, -.012f),
                        "Down" to MarkupPoint(0f, .012f), "Right" to MarkupPoint(.012f,0f)
                    )) {
                        TextButton(onClick = {
                            val moving = selectedMark.points
                            val dx = shift.x.coerceIn(-moving.minOf { it.x }, 1f - moving.maxOf { it.x })
                            val dy = shift.y.coerceIn(-moving.minOf { it.y }, 1f - moving.maxOf { it.y })
                            if (dx != 0f || dy != 0f) commit(marks.map { mark ->
                                if (mark.id == selectedMark.id) mark.copy(points = moving.map { MarkupPoint(it.x + dx,it.y + dy) }) else mark
                            })
                        }, contentPadding = PaddingValues(3.dp)) { Text(direction, maxLines = 1) }
                    }
                }
            }
        }
    }, confirmButton = { TextButton(onClick = { showStyle = false }) { Text("Done") } })
    if (showIndex) AlertDialog(onDismissRequest = { showIndex = false }, title = { Text("Document marks") }, text = {
        Column(Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState())) {
            marks.forEach { mark ->
                TextButton(onClick = {
                    page = mark.page; selected = mark.id; active = MarkupTool.SELECT; showIndex = false
                }) { Text(if (mark.text.isBlank()) "${mark.tool.label} · Page ${mark.page + 1}" else "${mark.text.take(44)} · Page ${mark.page + 1}") }
            }
        }
    }, confirmButton = { TextButton(onClick = { showIndex = false }) { Text("Close") } })
    if (showRepeat && selectedMark != null) AlertDialog(onDismissRequest = { showRepeat = false }, title = { Text("Repeat mark on pages") }, text = {
        Column {
            Text("Use a range or a comma-separated list, such as 2, 4–6. The mark stays in the same relative position.")
            OutlinedTextField(value = repeatRange, onValueChange = { repeatRange = it.take(80); repeatError = false }, singleLine = true,
                isError = repeatError, label = { Text("Target pages") },
                supportingText = { if (repeatError) Text("Choose up to 50 other pages in this PDF.") })
        }
    }, confirmButton = { TextButton(onClick = {
        val targets = targetPages(repeatRange, count, selectedMark.page)
        if (targets.isNullOrEmpty() || targets.size + marks.size > 350) repeatError = true else {
            val added = targets.map { selectedMark.copy(id = ++sequence, page = it) }
            commit(marks + added); message = "Repeated on ${added.size} pages. Undo removes all copies."; showRepeat = false
        }
    }) { Text("Repeat mark") } }, dismissButton = { TextButton(onClick = { showRepeat = false }) { Text("Cancel") } })
    if (showJump) AlertDialog(onDismissRequest = { showJump = false }, title = { Text("Go to page") }, text = {
        OutlinedTextField(value = jumpValue, onValueChange = { jumpValue = it.filter(Char::isDigit).take(7) }, singleLine = true, label = { Text("Page number") })
    }, confirmButton = { TextButton(onClick = {
        page = (jumpValue.toIntOrNull() ?: 1).coerceIn(1, count.coerceAtLeast(1)) - 1
        selected = null; showJump = false
    }) { Text("Go") } })
    if (discard) AlertDialog(onDismissRequest = { discard = false }, title = { Text("Discard unexported marks?") },
        text = { Text("Your original document will not change.") },
        confirmButton = { TextButton(onClick = onBack) { Text("Discard") } },
        dismissButton = { TextButton(onClick = { discard = false }) { Text("Keep editing", color = primary) } })
}
