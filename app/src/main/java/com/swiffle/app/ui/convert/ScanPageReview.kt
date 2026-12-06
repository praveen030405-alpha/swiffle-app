package com.swiffle.app.ui.convert

import com.swiffle.app.ui.components.SwiffleBrandedLoadingIndicator
import com.swiffle.app.theme.LocalSwiffleColors

import android.graphics.Bitmap
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay

private val CropHandleInk = Color(0xFFF6F2F3)
private val CropOverlayAccent = Color(0xFFFFACC4)
private val ReviewFill = Color(0xFFA71946)
private enum class ScanReviewTool(val label: String) { PREVIEW("Preview"), CROP("Crop"), FILTERS("Filters"), SIZE("Size") }
private val CornerLabels = listOf("Top left corner", "Top right corner", "Bottom right corner", "Bottom left corner")

@Composable
internal fun ScanPageReview(
    uri: Uri,
    onRetake: () -> Unit,
    onAddPage: (Uri) -> Unit,
    initialCorners: List<Offset>? = null,
    replacing: Boolean = false,
    shutterCorners: List<Offset>? = null,
    startWithPreview: Boolean = false,
) {
    val brand = LocalSwiffleColors.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val latestAdd by rememberUpdatedState(onAddPage)
    var bitmap by remember(uri) { mutableStateOf<Bitmap?>(null) }
    var startingCorners by remember(uri) { mutableStateOf(ScanPerspective.fullFrame) }
    var corners by remember(uri) { mutableStateOf(ScanPerspective.fullFrame) }
    var tool by remember(uri) { mutableStateOf(if (startWithPreview) ScanReviewTool.PREVIEW else ScanReviewTool.CROP) }
    var filter by remember(uri) { mutableStateOf(ScanFilter.ORIGINAL) }
    var outputSize by remember(uri) { mutableStateOf(ScanSize.DETAIL) }
    var renderedPreview by remember(uri) { mutableStateOf<Bitmap?>(null) }
    var previewUnavailable by remember(uri) { mutableStateOf(false) }
    var busy by remember(uri) { mutableStateOf(false) }
    var showCaptureMark by remember(uri) { mutableStateOf(false) }
    var error by remember(uri) { mutableStateOf<String?>(null) }

    LaunchedEffect(uri) {
        try {
            val photo = ScanPerspective.preview(context, uri)
            val suggested = initialCorners?.takeIf(ScanPerspective::valid) ?: try {
                if (startWithPreview) ScanPerspective.captureCorners(photo, shutterCorners)
                else ScanPerspective.suggestCorners(photo)?.takeIf(ScanPerspective::valid)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            }
            val established = suggested ?: ScanPerspective.fullFrame
            startingCorners = established
            corners = established
            bitmap = photo
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            error = "Couldn’t open the preview. You can retake or keep the original."
        }
    }

    LaunchedEffect(bitmap, corners, filter, outputSize, tool) {
        val photo = bitmap ?: return@LaunchedEffect
        if (tool == ScanReviewTool.CROP) return@LaunchedEffect
        previewUnavailable = false
        try {
            renderedPreview = ScanPerspective.previewEdits(photo, corners, filter, outputSize)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            renderedPreview = null
            previewUnavailable = true
        }
    }

    LaunchedEffect(bitmap) {
        if (bitmap != null) {
            showCaptureMark = true
            delay(650)
            showCaptureMark = false
        }
    }

    fun retake() {
        if (busy) return
        busy = true
        onRetake()
    }

    fun commitOriginal() {
        if (busy) return
        busy = true
        latestAdd(uri)
    }

    fun commitEdits() {
        if (busy || bitmap == null || !ScanPerspective.valid(corners)) return
        val selected = corners
        if (selected == ScanPerspective.fullFrame && filter == ScanFilter.ORIGINAL && outputSize == ScanSize.DETAIL) {
            commitOriginal()
            return
        }
        val selectedFilter = filter
        val selectedSize = outputSize
        busy = true
        error = null
        scope.launch {
            val output = try {
                ScanPerspective.export(context, uri, selected, selectedFilter, selectedSize)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                error = "Couldn’t apply the edits. Try again or use the original."
                busy = false
                return@launch
            }
            latestAdd(output)
        }
    }

    BackHandler { retake() }
    Surface(
        color = brand.bgPage, contentColor = brand.textPrimary,
        modifier = Modifier.fillMaxSize().testTag("scan_page_review")
    ) {
        Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
            Row(
                Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(horizontal = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = ::retake, enabled = !busy) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Retake photo")
                }
                Text(
                    if (replacing) "Check the replacement" else "Check your scan",
                    Modifier.weight(1f).padding(start = 4.dp).semantics { heading() },
                    style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold
                )
                TextButton(onClick = {
                    when (tool) {
                        ScanReviewTool.PREVIEW, ScanReviewTool.CROP -> corners = startingCorners
                        ScanReviewTool.FILTERS -> filter = ScanFilter.ORIGINAL
                        ScanReviewTool.SIZE -> outputSize = ScanSize.DETAIL
                    }
                    error = null
                }, enabled = bitmap != null && !busy && when (tool) {
                    ScanReviewTool.PREVIEW, ScanReviewTool.CROP -> corners != startingCorners
                    ScanReviewTool.FILTERS -> filter != ScanFilter.ORIGINAL
                    ScanReviewTool.SIZE -> outputSize != ScanSize.DETAIL
                },
                    colors = ButtonDefaults.textButtonColors(contentColor = brand.primaryAccent),
                    modifier = Modifier.heightIn(min = 48.dp).testTag("scan_reset_corners")) {
                    Text("Reset")
                }
            }
            HorizontalDivider(color = brand.borderDefault)
            val scrollTools = startWithPreview && LocalDensity.current.fontScale > 1.2f
            Row(Modifier.fillMaxWidth().let { if (scrollTools) it.horizontalScroll(rememberScrollState()) else it }
                .padding(horizontal = 12.dp, vertical = 2.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                ScanReviewTool.entries.filter { startWithPreview || it != ScanReviewTool.PREVIEW }.forEach { item ->
                    FilterChip(
                        selected = item == tool, enabled = bitmap != null && !busy,
                        onClick = { tool = item; error = null },
                        label = { Text(item.label) },
                        modifier = (if (scrollTools) Modifier else Modifier.weight(1f)).heightIn(min = 48.dp)
                            .testTag("scan_tool_${item.name.lowercase()}"),
                    )
                }
            }
            if (tool == ScanReviewTool.CROP) {
                Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 12.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        if (replacing) "Adjust the corners. Your current page stays until you confirm."
                        else "Drag the corners to frame the page.",
                        Modifier.weight(1f).padding(vertical = 6.dp),
                        style = MaterialTheme.typography.bodyMedium, color = brand.textSecondary
                    )
                    TextButton(
                        onClick = { corners = ScanPerspective.fullFrame; error = null },
                        enabled = bitmap != null && !busy && corners != ScanPerspective.fullFrame,
                        modifier = Modifier.heightIn(min = 48.dp).testTag("scan_crop_full_page"),
                        colors = ButtonDefaults.textButtonColors(contentColor = brand.primaryAccent)
                    ) { Text("Full page") }
                }
            }

            Box(
                Modifier.fillMaxWidth().weight(1f).padding(vertical = 2.dp),
                contentAlignment = Alignment.Center
            ) {
                val image = bitmap
                val edited = renderedPreview
                when {
                    image == null && error == null ->
                        SwiffleBrandedLoadingIndicator(size = 34.dp, label = "Opening scan preview", tint = brand.primaryAccent)
                    image != null && tool == ScanReviewTool.CROP ->
                        ScanCornerEditor(image, corners, enabled = !busy, onCornersChanged = { corners = it })
                    edited != null ->
                        Image(remember(edited) { edited.asImageBitmap() }, "Edited page preview",
                            Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 8.dp).testTag("scan_edited_preview"),
                            contentScale = ContentScale.Fit)
                    image != null && !previewUnavailable ->
                        SwiffleBrandedLoadingIndicator(size = 34.dp, label = "Updating preview", tint = brand.primaryAccent)
                    previewUnavailable ->
                        Text("Couldn’t display the edited preview.", color = brand.textSecondary)
                }
                ScanCaptureMark(showCaptureMark, Modifier.align(Alignment.TopEnd).padding(top = 10.dp, end = 14.dp))
            }
            if (tool == ScanReviewTool.FILTERS) {
                ScanFinishingOptions(
                    values = ScanFilter.entries, selected = filter, enabled = !busy, label = { it.label },
                    detail = filter.description, tag = "filter", onSelect = { filter = it },
                )
            } else if (tool == ScanReviewTool.SIZE) {
                ScanFinishingOptions(
                    values = ScanSize.entries, selected = outputSize, enabled = !busy, label = { it.label },
                    detail = "${outputSize.detail} Proportions stay the same.", tag = "size",
                    onSelect = { outputSize = it },
                )
            }

            error?.let {
                Text(it, Modifier.padding(horizontal = 20.dp, vertical = 4.dp)
                    .semantics { liveRegion = LiveRegionMode.Polite },
                    color = brand.error, style = MaterialTheme.typography.bodySmall)
            }
            HorizontalDivider(color = brand.borderDefault)
            BoxWithConstraints(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp)) {
                val widerControls = maxWidth < 345.dp || LocalDensity.current.fontScale > 1.3f
                val retakeAction: @Composable (Modifier) -> Unit = { buttonModifier ->
                    TextButton(
                        onClick = ::retake, enabled = !busy,
                        modifier = buttonModifier.heightIn(min = 48.dp).testTag("scan_review_retake"),
                        contentPadding = PaddingValues(horizontal = 6.dp),
                        colors = ButtonDefaults.textButtonColors(contentColor = brand.textPrimary)
                    ) { Text("Retake", textAlign = TextAlign.Center) }
                }
                val originalAction: @Composable (Modifier) -> Unit = { buttonModifier ->
                    TextButton(
                        onClick = ::commitOriginal, enabled = !busy && (bitmap != null || error != null),
                        modifier = buttonModifier.heightIn(min = 48.dp).testTag("scan_review_original"),
                        contentPadding = PaddingValues(horizontal = 6.dp),
                        colors = ButtonDefaults.textButtonColors(contentColor = brand.textPrimary)
                    ) { Text(if (replacing) "Use photo" else "Use original", textAlign = TextAlign.Center) }
                }
                val applyAction: @Composable (Modifier) -> Unit = { buttonModifier ->
                    Button(
                        onClick = ::commitEdits, enabled = bitmap != null && !busy,
                        modifier = buttonModifier.heightIn(min = 48.dp).testTag("scan_review_add"),
                        shape = RoundedCornerShape(12.dp), contentPadding = PaddingValues(horizontal = 8.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = ReviewFill, contentColor = Color.White)
                    ) {
                        if (busy) CircularProgressIndicator(
                            modifier = Modifier.size(18.dp), color = brand.primaryAccent, strokeWidth = 2.dp
                        ) else {
                            Icon(Icons.Rounded.Check, null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(if (replacing) "Replace" else "Add page", textAlign = TextAlign.Center)
                        }
                    }
                }
                if (widerControls) {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            retakeAction(Modifier.weight(1f)); originalAction(Modifier.weight(1f))
                        }
                        applyAction(Modifier.fillMaxWidth())
                    }
                } else {
                    Row(
                        Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(7.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        retakeAction(Modifier.weight(0.83f))
                        originalAction(Modifier.weight(1.14f))
                        applyAction(Modifier.weight(1.2f))
                    }
                }
            }
        }
    }
}

@Composable
private fun <T : Enum<T>> ScanFinishingOptions(
    values: List<T>,
    selected: T,
    enabled: Boolean,
    label: (T) -> String,
    detail: String,
    tag: String,
    onSelect: (T) -> Unit,
) {
    val brand = LocalSwiffleColors.current
    Column(Modifier.fillMaxWidth().padding(bottom = 8.dp)) {
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            values.forEach { option ->
                FilterChip(selected = option == selected, onClick = { onSelect(option) },
                    enabled = enabled, label = { Text(label(option)) },
                    modifier = Modifier.heightIn(min = 48.dp).testTag("scan_${tag}_${option.name.lowercase()}"))
            }
        }
        Text(detail, Modifier.padding(start = 16.dp, end = 16.dp, top = 2.dp),
            style = MaterialTheme.typography.bodySmall, color = brand.textSecondary)
    }
}

@Composable
private fun ScanCaptureMark(visible: Boolean, modifier: Modifier = Modifier) {
    AnimatedVisibility(
        visible = visible,
        modifier = modifier,
        enter = fadeIn(tween(100)) + scaleIn(tween(170), initialScale = .76f),
        exit = fadeOut(tween(150))
    ) {
        Surface(shape = CircleShape, color = Color(0xFF193C2B), contentColor = Color(0xFFCDF4DE)) {
            Box(Modifier.size(38.dp), contentAlignment = Alignment.Center) {
                Icon(Icons.Rounded.Check, contentDescription = "Photo captured", modifier = Modifier.size(22.dp))
            }
        }
    }
}

@Composable
internal fun ScanCornerEditor(
    bitmap: Bitmap,
    corners: List<Offset>,
    enabled: Boolean,
    onCornersChanged: (List<Offset>) -> Unit
) {
    val image = remember(bitmap) { bitmap.asImageBitmap() }
    val currentCorners by rememberUpdatedState(corners)
    val onChange by rememberUpdatedState(onCornersChanged)
    val density = LocalDensity.current
    val hitTarget = 48.dp
    BoxWithConstraints(Modifier.fillMaxSize().testTag("scan_corner_editor")) {
        val availableWidth = (maxWidth - hitTarget).coerceAtLeast(0.dp)
        val availableHeight = (maxHeight - hitTarget).coerceAtLeast(0.dp)
        val aspect = bitmap.width.toFloat() / bitmap.height.coerceAtLeast(1)
        val width = minOf(availableWidth, availableHeight * aspect)
        val height = width / aspect
        if (width <= 0.dp || height <= 0.dp) return@BoxWithConstraints
        val left = (maxWidth - width) / 2
        val top = (maxHeight - height) / 2
        val pxWidth = with(density) { width.toPx() }
        val pxHeight = with(density) { height.toPx() }
        val pxLeft = with(density) { left.toPx() }
        val pxTop = with(density) { top.toPx() }

        fun setCorner(index: Int, target: Offset): Boolean {
            val proposed = currentCorners.toMutableList()
            proposed[index] = Offset(target.x.coerceIn(0f, 1f), target.y.coerceIn(0f, 1f))
            if (!ScanPerspective.valid(proposed)) return false
            onChange(proposed)
            return true
        }

        Image(
            image, "Captured page", Modifier.align(Alignment.Center).size(width, height),
            contentScale = ContentScale.FillBounds
        )

        Canvas(Modifier.fillMaxSize()) {
            val screenCorners = corners.map { Offset(pxLeft + it.x * pxWidth, pxTop + it.y * pxHeight) }
            val outline = Path().apply {
                moveTo(screenCorners[0].x, screenCorners[0].y)
                screenCorners.drop(1).forEach { lineTo(it.x, it.y) }
                close()
            }
            clipPath(outline, ClipOp.Difference) {
                drawRect(Color.Black.copy(alpha = 0.40f), Offset(pxLeft, pxTop),
                    androidx.compose.ui.geometry.Size(pxWidth, pxHeight))
            }
            drawPath(outline, Color.Black.copy(alpha = 0.60f), style = Stroke(3.dp.toPx()))
            drawPath(outline, CropOverlayAccent, style = Stroke(1.5.dp.toPx()))
        }

        corners.forEachIndexed { index, point ->
            Box(
                Modifier.absoluteOffset(left + width * point.x - hitTarget / 2, top + height * point.y - hitTarget / 2)
                    .size(hitTarget).testTag("scan_corner_$index")
                    .semantics {
                        contentDescription = CornerLabels[index]
                        if (enabled) {
                            val step = 0.018f
                            customActions = listOf(
                                CustomAccessibilityAction("Move left") { setCorner(index, currentCorners[index] - Offset(step, 0f)) },
                                CustomAccessibilityAction("Move right") { setCorner(index, currentCorners[index] + Offset(step, 0f)) },
                                CustomAccessibilityAction("Move up") { setCorner(index, currentCorners[index] - Offset(0f, step)) },
                                CustomAccessibilityAction("Move down") { setCorner(index, currentCorners[index] + Offset(0f, step)) }
                            )
                        }
                    }
                    .pointerInput(index, enabled, pxWidth, pxHeight) {
                        if (enabled) {
                            var target = Offset.Zero
                            detectDragGestures(
                                onDragStart = { target = currentCorners[index] },
                                onDrag = { change, amount ->
                                    change.consume()
                                    val next = target + Offset(amount.x / pxWidth, amount.y / pxHeight)
                                    target = Offset(next.x.coerceIn(0f, 1f), next.y.coerceIn(0f, 1f))
                                    setCorner(index, target)
                                }
                            )
                        }
                    },
                contentAlignment = Alignment.Center
            ) {
                Box(Modifier.size(20.dp).clip(CircleShape).background(Color(0xFF161619)), contentAlignment = Alignment.Center) {
                    Box(Modifier.size(16.dp).clip(CircleShape).background(CropOverlayAccent), contentAlignment = Alignment.Center) {
                        Box(Modifier.size(8.dp).clip(CircleShape).background(CropHandleInk))
                    }
                }
            }
        }
    }
}
