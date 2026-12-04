package com.swiffle.app.ui.canvas

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customAccessibilityActions
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

internal fun edgeScrubPage(fraction: Float, pageCount: Int): Int {
    if (pageCount <= 1 || !fraction.isFinite()) return 1
    return (fraction.coerceIn(0f, 1f).toDouble() * (pageCount - 1L)).roundToInt() + 1
}

internal fun edgeScrubFraction(page: Int, count: Int): Float =
    if (count <= 1) 0f else (page.coerceIn(1, count) - 1).toFloat() / (count - 1)

/**
 * Dragging updates the overlay alone, and deliberately does not render or seek until release.
 * Only the handle owns pointer input: elsewhere in the edge gutter the reader still scrolls.
 * Labels appear briefly after a page change; no animation or motion setting is required.
 */
@Composable
fun PdfEdgePageScrubber(
    currentPage: Int,
    pageCount: Int,
    visible: Boolean,
    isDark: Boolean,
    onJumpToPage: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    if (!visible || pageCount <= 1) return

    val jump by rememberUpdatedState(onJumpToPage)
    val actual = currentPage.coerceIn(1, pageCount)
    val actualPage by rememberUpdatedState(actual)
    var dragging by remember(pageCount) { mutableStateOf(false) }
    var displayed by remember(pageCount) { mutableFloatStateOf(edgeScrubFraction(actual, pageCount)) }
    var showLabel by remember(pageCount) { mutableStateOf(false) }
    LaunchedEffect(actual, dragging) {
        if (!dragging) displayed = edgeScrubFraction(actual, pageCount)
        showLabel = true
        if (!dragging) {
            delay(850)
            showLabel = false
        }
    }

    val preview = if (dragging) edgeScrubPage(displayed, pageCount) else actual
    val density = LocalDensity.current
    val labelBg = if (isDark) Color(0xFF372631) else Color(0xFFFFF9FB)
    val labelInk = if (isDark) Color(0xFFFFE6EE) else Color(0xFF532438)
    val labelBorder = if (isDark) Color(0xFF70485A) else Color(0xFFDDC0CD)
    val thumbColor = if (isDark) Color(0xFFF192B1) else Color(0xFF963253)
    val thumbHeight = 48.dp

    BoxWithConstraints(
        modifier = modifier.width(112.dp),
        contentAlignment = Alignment.TopEnd
    ) {
        val travel = with(density) { (maxHeight - thumbHeight).toPx().coerceAtLeast(0f) }
        if (travel <= 1f) return@BoxWithConstraints
        val y = (displayed * travel).roundToInt()
        if (showLabel || dragging) {
            Box(
                Modifier.offset { IntOffset(0, y) }.padding(end = 43.dp)
                    .size(width = 66.dp, height = thumbHeight)
                    .clearAndSetSemantics { },
                contentAlignment = Alignment.CenterEnd
            ) {
                Text(
                    text = "$preview / $pageCount",
                    color = labelInk,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 11.sp,
                    softWrap = false,
                    maxLines = 1,
                    modifier = Modifier
                        .background(labelBg, RoundedCornerShape(14.dp))
                        .border(1.dp, labelBorder, RoundedCornerShape(14.dp))
                        .padding(horizontal = 6.dp, vertical = 5.dp)
                        .testTag("pdf-edge-scrubber-label")
                )
            }
        }
        // Visible affordance stays subtle when idle, but a minimum 48dp touch target remains.
        Box(
            Modifier.offset { IntOffset(0, y) }.size(width = 48.dp, height = thumbHeight)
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
                    customAccessibilityActions = buildList {
                        if (actual > 1) add(CustomAccessibilityAction("Previous page") { jump(actualPage - 1); true })
                        if (actual < pageCount) add(CustomAccessibilityAction("Next page") { jump(actualPage + 1); true })
                    }
                }
                .pointerInput(travel, pageCount) {
                    var position = 0f
                    detectVerticalDragGestures(
                        onDragStart = {
                            position = edgeScrubFraction(actualPage, pageCount) * travel
                            displayed = position / travel
                            dragging = true
                        },
                        onVerticalDrag = { change, amount ->
                            change.consume()
                            position = (position + amount).coerceIn(0f, travel)
                            displayed = position / travel
                        },
                        onDragEnd = {
                            val page = edgeScrubPage(position / travel, pageCount)
                            dragging = false
                            if (page != actualPage) jump(page)
                        },
                        onDragCancel = {
                            dragging = false
                            displayed = edgeScrubFraction(actualPage, pageCount)
                        }
                    )
                }
                .padding(end = 3.dp),
            contentAlignment = Alignment.CenterEnd
        ) {
            Box(
                Modifier.size(width = if (dragging) 8.dp else 5.dp, height = if (dragging) 39.dp else 31.dp)
                    .background(thumbColor.copy(alpha = if (dragging || showLabel) .96f else .52f), RoundedCornerShape(12.dp))
            )
        }
    }
}
