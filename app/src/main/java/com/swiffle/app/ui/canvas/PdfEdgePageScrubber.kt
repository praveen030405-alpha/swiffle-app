package com.swiffle.app.ui.canvas

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.flow.collect
import kotlin.math.roundToInt

internal fun edgeScrubPage(fraction: Float, pageCount: Int): Int {
    if (pageCount <= 1 || !fraction.isFinite()) return 1
    return (fraction.coerceIn(0f, 1f).toDouble() * (pageCount - 1L)).roundToInt() + 1
}

internal fun edgeScrubFraction(page: Int, count: Int): Float =
    if (count <= 1) 0f else (page.coerceIn(1, count) - 1).toFloat() / (count - 1)

internal val ReaderScrubberHitHeight = 48.dp
internal val ReaderScrubberPillHeight = 30.dp
internal val ReaderScrubberVisualInset = (ReaderScrubberHitHeight - ReaderScrubberPillHeight) / 2

/** One compact target: taps open the jump sheet and vertical drags move through the document. */
@Composable
fun PdfEdgePageScrubber(
    currentPage: Int,
    pageCount: Int,
    visible: Boolean,
    isDark: Boolean,
    onJumpToPage: (Int) -> Unit,
    onOpenJumpSheet: () -> Unit,
    modifier: Modifier = Modifier,
    scrollProgress: () -> Float = { Float.NaN },
    pageAtScrollProgress: ((Float) -> Int)? = null,
    onScrubProgress: ((Float) -> Unit)? = null,
    onScrubFinished: (() -> Unit)? = null
) {
    if (!visible || pageCount <= 1) return

    val jump by rememberUpdatedState(onJumpToPage)
    val actual = currentPage.coerceIn(1, pageCount)
    val actualPage by rememberUpdatedState(actual)
    val latestScrollProgress by rememberUpdatedState(scrollProgress)
    val latestPageAtProgress by rememberUpdatedState(pageAtScrollProgress)
    val updateScrub by rememberUpdatedState(onScrubProgress)
    val finishScrub by rememberUpdatedState(onScrubFinished)
    var dragging by remember(pageCount) { mutableStateOf(false) }
    var displayed by remember(pageCount) { mutableFloatStateOf(edgeScrubFraction(actual, pageCount)) }

    fun pageAtFraction(fraction: Float): Int =
        latestPageAtProgress?.invoke(fraction)?.coerceIn(1, pageCount) ?: edgeScrubPage(fraction, pageCount)
    fun currentFraction(): Float {
        val progress = latestScrollProgress()
        return if (progress.isFinite()) progress.coerceIn(0f, 1f) else edgeScrubFraction(actualPage, pageCount)
    }

    // Drop intermediate pointer samples between frames, not resulting PDF positions.
    LaunchedEffect(pageCount) {
        var sent = Float.NaN
        snapshotFlow { if (dragging) displayed else null }.collect { sample ->
            if (sample == null) {
                sent = Float.NaN
            } else if (updateScrub != null) {
                withFrameNanos {
                    if (dragging && displayed != sent) {
                        sent = displayed
                        updateScrub?.invoke(sent)
                    }
                }
            }
        }
    }
    DisposableEffect(pageCount) {
        onDispose { if (dragging) finishScrub?.invoke() }
    }

    val preview = if (dragging) pageAtFraction(displayed) else actual
    val density = LocalDensity.current
    val surface = if (isDark) Color(0xFF372631) else Color(0xFFFFF9FB)
    val ink = if (isDark) Color(0xFFFFE6EE) else Color(0xFF532438)
    val border = if (isDark) Color(0xFF70485A) else Color(0xFFDDC0CD)
    val grip = if (isDark) Color(0xFFF192B1) else Color(0xFF963253)
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()

    BoxWithConstraints(modifier.width(72.dp), contentAlignment = Alignment.TopEnd) {
        val travel = with(density) { (maxHeight - ReaderScrubberHitHeight).toPx().coerceAtLeast(0f) }
        if (travel <= 1f) return@BoxWithConstraints
        Box(
            Modifier.offset {
                // Scroll updates move the pill during placement, without recomposing the reader.
                IntOffset(0, ((if (dragging) displayed else currentFraction()) * travel).roundToInt())
            }
                .widthIn(min = 48.dp).height(ReaderScrubberHitHeight)
                .drawWithCache {
                    val h = ReaderScrubberPillHeight.toPx()
                    val x = 3.dp.toPx()
                    val y = (size.height - h) / 2f
                    val line = 1.dp.toPx()
                    // Two filled paths make the tab continuous right up to the edge.
                    // No stroke, ripple, or shadow is drawn outside the rounded face.
                    fun edgePath(left: Float, top: Float, bottom: Float) = Path().apply {
                        val curve = CornerRadius((bottom - top) / 2f)
                        addRoundRect(RoundRect(
                            rect = Rect(left, top, size.width, bottom),
                            topLeft = curve, topRight = CornerRadius.Zero,
                            bottomRight = CornerRadius.Zero, bottomLeft = curve,
                        ))
                    }
                    val outline = edgePath(x, y, y + h)
                    val fill = edgePath(x + line, y + line, y + h - line)
                    onDrawBehind {
                        drawPath(outline, if (pressed || dragging) grip else border)
                        drawPath(fill, surface)
                    }
                }
                .testTag("pdf-edge-scrubber")
                .clickable(interactionSource = interaction, indication = null,
                    role = Role.Button, onClickLabel = "Go to page", onClick = onOpenJumpSheet)
                .semantics {
                    contentDescription = "Go to page, current page $preview of $pageCount"
                    progressBarRangeInfo = ProgressBarRangeInfo(preview.toFloat(), 1f..pageCount.toFloat())
                    setProgress { value ->
                        if (!value.isFinite()) false else {
                            val page = value.roundToInt().coerceIn(1, pageCount)
                            if (page == actualPage) false else { jump(page); true }
                        }
                    }
                    customActions = buildList {
                        if (actual > 1) add(CustomAccessibilityAction("Previous page") { jump(actualPage - 1); true })
                        if (actual < pageCount) add(CustomAccessibilityAction("Next page") { jump(actualPage + 1); true })
                    }
                }
                .pointerInput(travel, pageCount) {
                    var position = 0f
                    detectVerticalDragGestures(
                        onDragStart = {
                            position = currentFraction() * travel
                            displayed = position / travel
                            dragging = true
                        },
                        onVerticalDrag = { change, delta ->
                            change.consume()
                            position = (position + delta).coerceIn(0f, travel)
                            displayed = position / travel
                        },
                        onDragEnd = {
                            val fraction = position / travel
                            dragging = false
                            val update = updateScrub
                            if (update != null) {
                                update(fraction)
                                finishScrub?.invoke()
                            } else {
                                val page = pageAtFraction(fraction)
                                if (page != actualPage) jump(page)
                            }
                        },
                        onDragCancel = {
                            dragging = false
                            finishScrub?.invoke()
                            displayed = currentFraction()
                        }
                    )
                },
            contentAlignment = Alignment.Center
        ) {
            Row(Modifier.padding(horizontal = 7.dp), horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = preview.toString(), color = ink, fontWeight = FontWeight.SemiBold,
                    fontSize = 12.sp, softWrap = false, maxLines = 1
                )
                Box(Modifier.size(3.dp, if (dragging) 16.dp else 12.dp)
                    .background(grip, RoundedCornerShape(2.dp)))
            }
        }
    }
}
