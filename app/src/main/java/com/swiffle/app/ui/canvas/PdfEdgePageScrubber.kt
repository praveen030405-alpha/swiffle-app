package com.swiffle.app.ui.canvas

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.height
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
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.draw.clip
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
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.roundToInt

internal fun edgeScrubPage(fraction: Float, pageCount: Int): Int {
    if (pageCount <= 1 || !fraction.isFinite()) return 1
    return (fraction.coerceIn(0f, 1f).toDouble() * (pageCount - 1L)).roundToInt() + 1
}

internal fun edgeScrubFraction(page: Int, count: Int): Float =
    if (count <= 1) 0f else (page.coerceIn(1, count) - 1).toFloat() / (count - 1)

/**
 * Dragging updates the overlay alone, and deliberately does not render or seek until release.
 * The shared surface has two touch areas: the number opens Go to page, and the grip scrubs.
 * Outside those two touch targets the edge gutter still belongs to the reader.
 */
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
    pageAtScrollProgress: ((Float) -> Int)? = null
) {
    if (!visible || pageCount <= 1) return

    val jump by rememberUpdatedState(onJumpToPage)
    val actual = currentPage.coerceIn(1, pageCount)
    val actualPage by rememberUpdatedState(actual)
    val latestScrollProgress by rememberUpdatedState(scrollProgress)
    val latestPageAtProgress by rememberUpdatedState(pageAtScrollProgress)
    var dragging by remember(pageCount) { mutableStateOf(false) }
    var displayed by remember(pageCount) { mutableFloatStateOf(edgeScrubFraction(actual, pageCount)) }
    fun pageAtFraction(fraction: Float): Int =
        latestPageAtProgress?.invoke(fraction)?.coerceIn(1, pageCount) ?: edgeScrubPage(fraction, pageCount)
    val preview = if (dragging) pageAtFraction(displayed) else actual
    val density = LocalDensity.current
    val labelBg = if (isDark) Color(0xFF372631) else Color(0xFFFFF9FB)
    val labelInk = if (isDark) Color(0xFFFFE6EE) else Color(0xFF532438)
    val labelBorder = if (isDark) Color(0xFF70485A) else Color(0xFFDDC0CD)
    val thumbColor = if (isDark) Color(0xFFF192B1) else Color(0xFF963253)
    val thumbHeight = 48.dp

    BoxWithConstraints(
        modifier = modifier.width(100.dp),
        contentAlignment = Alignment.TopEnd
    ) {
        val travel = with(density) { (maxHeight - thumbHeight).toPx().coerceAtLeast(0f) }
        if (travel <= 1f) return@BoxWithConstraints
        fun currentFraction(): Float {
            val progress = latestScrollProgress()
            return if (progress.isFinite()) progress.coerceIn(0f, 1f) else edgeScrubFraction(actualPage, pageCount)
        }
        Row(
            // Observe live scroll only in placement; digit changes still recompose discretely.
            Modifier.offset {
                val fraction = if (dragging) displayed else currentFraction()
                IntOffset(0, (fraction * travel).roundToInt())
            }
                .drawBehind {
                    // Draw one continuous surface rather than laying out two visual pills.
                    val visibleHeight = (if (dragging) 39.dp else 33.dp).toPx()
                    val top = (size.height - visibleHeight) / 2f
                    val radius = visibleHeight / 2f
                    val line = 1.dp.toPx()
                    drawRoundRect(labelBg, Offset(0f, top), Size(size.width, visibleHeight),
                        CornerRadius(radius))
                    drawRoundRect(labelBorder, Offset(line / 2f, top + line / 2f),
                        Size(size.width - line, visibleHeight - line),
                        CornerRadius(radius - line / 2f), style = Stroke(line))
                },
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                Modifier.widthIn(min = 48.dp).height(thumbHeight)
                    .clip(RoundedCornerShape(12.dp))
                    .testTag("pdf-edge-scrubber-label")
                    .clickable(enabled = !dragging, role = Role.Button, onClickLabel = "Go to page", onClick = onOpenJumpSheet)
                    .semantics { stateDescription = "Page $preview of $pageCount" },
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = preview.toString(),
                    color = labelInk,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 12.sp,
                    softWrap = false,
                    maxLines = 1,
                    modifier = Modifier.padding(horizontal = 8.dp)
                )
            }
            Box(
                Modifier.size(width = 24.dp, height = thumbHeight)
                    .testTag("pdf-edge-scrubber")
                    .semantics {
                        contentDescription = "Page scrubber"
                        stateDescription = "Page $preview of $pageCount"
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
                            onVerticalDrag = { change, amount ->
                                change.consume()
                                position = (position + amount).coerceIn(0f, travel)
                                displayed = position / travel
                            },
                            onDragEnd = {
                                val page = pageAtFraction(position / travel)
                                dragging = false
                                if (page != actualPage) jump(page)
                            },
                            onDragCancel = {
                                dragging = false
                                displayed = currentFraction()
                            }
                        )
                    },
                contentAlignment = Alignment.Center
            ) {
                Box(
                    Modifier.size(width = if (dragging) 5.dp else 4.dp, height = if (dragging) 23.dp else 17.dp)
                        .background(thumbColor.copy(alpha = if (dragging) .96f else .80f), RoundedCornerShape(12.dp))
                )
            }
        }
    }
}
