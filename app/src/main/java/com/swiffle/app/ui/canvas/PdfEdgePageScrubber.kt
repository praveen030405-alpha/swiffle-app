package com.swiffle.app.ui.canvas

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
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
 * The handle owns drag gestures. Its adjacent page number opens the standard Go to page sheet.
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
    modifier: Modifier = Modifier
) {
    if (!visible || pageCount <= 1) return

    val jump by rememberUpdatedState(onJumpToPage)
    val actual = currentPage.coerceIn(1, pageCount)
    val actualPage by rememberUpdatedState(actual)
    var dragging by remember(pageCount) { mutableStateOf(false) }
    var displayed by remember(pageCount) { mutableFloatStateOf(edgeScrubFraction(actual, pageCount)) }
    val preview = if (dragging) edgeScrubPage(displayed, pageCount) else actual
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
        val fraction = if (dragging) displayed else edgeScrubFraction(actual, pageCount)
        val y = (fraction * travel).roundToInt()
        val pillShape = RoundedCornerShape(50)
        Box(
            Modifier.offset { IntOffset(0, y) }.padding(end = 20.dp)
                .widthIn(min = 48.dp).height(thumbHeight)
                .clip(RoundedCornerShape(12.dp))
                .testTag("pdf-edge-scrubber-label")
                .clickable(enabled = !dragging, role = Role.Button, onClickLabel = "Go to page", onClick = onOpenJumpSheet)
                .semantics { stateDescription = "Page $preview of $pageCount" },
            contentAlignment = Alignment.CenterEnd
        ) {
            Text(
                text = preview.toString(),
                color = labelInk,
                fontWeight = FontWeight.SemiBold,
                fontSize = 12.sp,
                softWrap = false,
                maxLines = 1,
                modifier = Modifier
                    .background(labelBg, pillShape)
                    .border(1.dp, labelBorder, pillShape)
                    .padding(horizontal = 7.dp, vertical = 4.dp)
            )
        }
        Box(
            Modifier.offset { IntOffset(0, y) }.size(width = 20.dp, height = thumbHeight)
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
                },
            contentAlignment = Alignment.Center
        ) {
            Box(
                Modifier.size(width = if (dragging) 8.dp else 5.dp, height = if (dragging) 39.dp else 31.dp)
                    .background(thumbColor.copy(alpha = if (dragging) .96f else .80f), RoundedCornerShape(12.dp))
            )
        }
    }
}
