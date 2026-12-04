package com.swiffle.app.ui.convert

import com.swiffle.app.ui.components.SwiffleBrandedLoadingIndicator

import android.graphics.Bitmap
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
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
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

private val ReviewBackground = Color(0xFF101012)
private val ReviewInk = Color(0xFFF6F2F3)
private val ReviewMuted = Color(0xFFC3BBC1)
private val ReviewAccent = Color(0xFFFFACC4)
private val ReviewFill = Color(0xFFA71946)
private val ReviewDivider = Color(0xFF383439)
private val CornerLabels = listOf("Top left corner", "Top right corner", "Bottom right corner", "Bottom left corner")

@Composable
internal fun ScanPageReview(
    uri: Uri,
    onRetake: () -> Unit,
    onAddPage: (Uri) -> Unit,
    initialCorners: List<Offset>? = null,
    replacing: Boolean = false
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val latestAdd by rememberUpdatedState(onAddPage)
    var bitmap by remember(uri) { mutableStateOf<Bitmap?>(null) }
    var startingCorners by remember(uri) { mutableStateOf(ScanPerspective.fullFrame) }
    var corners by remember(uri) { mutableStateOf(ScanPerspective.fullFrame) }
    var busy by remember(uri) { mutableStateOf(false) }
    var error by remember(uri) { mutableStateOf<String?>(null) }

    LaunchedEffect(uri) {
        try {
            val photo = ScanPerspective.preview(context, uri)
            val suggested = initialCorners?.takeIf(ScanPerspective::valid) ?: try {
                ScanPerspective.suggestCorners(photo)?.takeIf(ScanPerspective::valid)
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

    fun commitCrop() {
        if (busy || bitmap == null || !ScanPerspective.valid(corners)) return
        val selected = corners
        if (selected == ScanPerspective.fullFrame) {
            commitOriginal()
            return
        }
        busy = true
        error = null
        scope.launch {
            val output = try {
                ScanPerspective.export(context, uri, selected)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                error = "Couldn’t apply the crop. Try adjusting the corners or use the original."
                busy = false
                return@launch
            }
            latestAdd(output)
        }
    }

    BackHandler { retake() }
    Surface(
        color = ReviewBackground, contentColor = ReviewInk,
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
                TextButton(onClick = { corners = startingCorners; error = null },
                    enabled = bitmap != null && !busy && corners != startingCorners,
                    colors = ButtonDefaults.textButtonColors(contentColor = ReviewAccent),
                    modifier = Modifier.heightIn(min = 48.dp).testTag("scan_reset_corners")) {
                    Text("Reset")
                }
            }
            HorizontalDivider(color = ReviewDivider)
            Text(
                if (replacing) "Adjust the corners. Your current page stays until you confirm."
                else "Drag the corners to frame the page.",
                Modifier.padding(start = 20.dp, end = 20.dp, top = 12.dp),
                style = MaterialTheme.typography.bodyMedium, color = ReviewMuted
            )

            Box(
                Modifier.fillMaxWidth().weight(1f).padding(vertical = 2.dp),
                contentAlignment = Alignment.Center
            ) {
                bitmap?.let { image ->
                    ScanCornerEditor(image, corners, enabled = !busy, onCornersChanged = { corners = it })
                } ?: if (error == null) {
                    SwiffleBrandedLoadingIndicator(size = 34.dp, label = "Opening scan preview", tint = ReviewAccent)
                } else Unit
            }

            error?.let {
                Text(it, Modifier.padding(horizontal = 20.dp, vertical = 4.dp)
                    .semantics { liveRegion = LiveRegionMode.Polite },
                    color = ReviewAccent, style = MaterialTheme.typography.bodySmall)
            }
            HorizontalDivider(color = ReviewDivider)
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(7.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                TextButton(
                    onClick = ::retake, enabled = !busy,
                    modifier = Modifier.weight(0.83f).heightIn(min = 48.dp).testTag("scan_review_retake"),
                    contentPadding = PaddingValues(horizontal = 4.dp),
                    colors = ButtonDefaults.textButtonColors(contentColor = ReviewInk)
                ) { Text("Retake") }
                TextButton(
                    onClick = ::commitOriginal, enabled = !busy && (bitmap != null || error != null),
                    modifier = Modifier.weight(1.14f).heightIn(min = 48.dp).testTag("scan_review_original"),
                    contentPadding = PaddingValues(horizontal = 4.dp),
                    colors = ButtonDefaults.textButtonColors(contentColor = ReviewInk)
                ) { Text(if (replacing) "Use photo" else "Use original") }
                Button(
                    onClick = ::commitCrop, enabled = bitmap != null && !busy,
                    modifier = Modifier.weight(1.2f).heightIn(min = 48.dp).testTag("scan_review_add"),
                    shape = RoundedCornerShape(12.dp), contentPadding = PaddingValues(horizontal = 6.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = ReviewFill, contentColor = Color.White)
                ) {
                    if (busy) CircularProgressIndicator(
                        modifier = Modifier.size(18.dp), color = ReviewAccent, strokeWidth = 2.dp
                    ) else {
                        Icon(Icons.Rounded.Check, null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(if (replacing) "Replace" else "Add page")
                    }
                }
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
    val hitTarget = 44.dp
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
            drawPath(outline, ReviewAccent, style = Stroke(1.5.dp.toPx()))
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
                Box(Modifier.size(16.dp).clip(CircleShape).background(ReviewAccent), contentAlignment = Alignment.Center) {
                    Box(Modifier.size(8.dp).clip(CircleShape).background(ReviewInk))
                }
            }
        }
    }
}
