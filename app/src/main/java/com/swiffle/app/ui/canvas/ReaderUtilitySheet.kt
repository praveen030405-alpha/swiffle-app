package com.swiffle.app.ui.canvas

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.dismiss
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import com.swiffle.app.theme.SwiffleMotion
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

internal class ReaderPanelColors(dark: Boolean) {
    val surface = if (dark) Color(0xFF1C1C1F) else Color(0xFFFAF9F8)
    val control = if (dark) Color(0xFF2C2C30) else Color(0xFFF0EDEB)
    val ink = if (dark) Color(0xFFF3F1F2) else Color(0xFF222124)
    val muted = if (dark) Color(0xFFC2BDC3) else Color(0xFF655E65)
    val line = if (dark) Color(0xFF3D3A40) else Color(0xFFE4DFDF)
    val accent = ReaderChromeColors.foreground(dark)
}

/** The navigator tracks only unconsumed downward drag; the grid owns ordinary scrolling. */
private class ReaderNavigatorDrag {
    var offset by mutableFloatStateOf(0f)
        private set
    private var settling: Job? = null

    fun shift(delta: Float): Float {
        settling?.cancel()
        val previous = offset
        offset = (offset + delta).coerceAtLeast(0f)
        return offset - previous
    }

    fun release(scope: kotlinx.coroutines.CoroutineScope, threshold: Float, velocity: Float, velocityThreshold: Float, close: () -> Unit) {
        if (offset <= 0f) return
        if (offset >= threshold || (offset >= threshold * 0.32f && velocity >= velocityThreshold)) {
            close()
        } else {
            settling?.cancel()
            settling = scope.launch {
                animate(offset, 0f, animationSpec = tween(durationMillis = 180, easing = SwiffleMotion.Standard)) { value, _ ->
                    offset = value
                }
            }
        }
    }
}

/** Bottom-anchored dialog. Height is driven by content, with a viewport cap for scrolling. */
@Composable
internal fun ReaderUtilitySheet(
    title: String,
    isDark: Boolean,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    navigator: Boolean = false,
    navigatorSheetTag: String = "pdf_outline_sheet",
    navigatorHandleTag: String = "pdf_outline_drag_handle",
    content: @Composable ColumnScope.(close: () -> Unit) -> Unit
) {
    val shown = remember { MutableTransitionState(false).apply { targetState = true } }
    val dismiss by rememberUpdatedState(onDismiss)
    val close: () -> Unit = { shown.targetState = false }
    val colors = ReaderPanelColors(isDark)
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val dismissDistance = with(density) { 58.dp.toPx() }
    val dismissVelocity = with(density) { 850.dp.toPx() }
    val drag = remember { ReaderNavigatorDrag() }
    val grab = rememberDraggableState { delta -> if (shown.targetState) drag.shift(delta) }
    val nestedDrag = remember(drag, shown, scope, dismissDistance, dismissVelocity) {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                // Once revealed, push the panel back into place before scrolling the grid up.
                if (!shown.targetState || source != NestedScrollSource.UserInput || drag.offset <= 0f || available.y >= 0f) return Offset.Zero
                return Offset(0f, drag.shift(available.y))
            }

            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                // The grid consumes down-scroll until it reaches the first row.
                if (!shown.targetState || source != NestedScrollSource.UserInput || available.y <= 0f) return Offset.Zero
                return Offset(0f, drag.shift(available.y))
            }

            override suspend fun onPreFling(available: Velocity): Velocity {
                if (drag.offset <= 0f || !shown.targetState) return Velocity.Zero
                drag.release(scope, dismissDistance, available.y, dismissVelocity, close)
                return Velocity(0f, available.y)
            }
        }
    }
    LaunchedEffect(shown) {
        snapshotFlow { shown.isIdle && !shown.currentState && !shown.targetState }.first { it }
        dismiss()
    }
    Dialog(
        onDismissRequest = close,
        properties = DialogProperties(
            dismissOnClickOutside = false, usePlatformDefaultWidth = false, decorFitsSystemWindows = false
        )
    ) {
        val view = LocalView.current
        SideEffect { (view.parent as? DialogWindowProvider)?.window?.setDimAmount(0f) }
        Box(Modifier.fillMaxSize()) {
            val dim by animateFloatAsState(
                if (shown.targetState) (if (isDark) 0.46f else 0.32f) else 0f,
                tween(180), label = "reader sheet dim"
            )
            Box(
                Modifier.matchParentSize().background(Color.Black.copy(alpha = dim))
                    .semantics { contentDescription = if (navigator) "Outside $title" else "Dismiss $title" }
                    .clickable(onClick = close)
            )
            BoxWithConstraints(
                modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                    .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))
                    .imePadding().padding(top = 8.dp),
                contentAlignment = Alignment.BottomCenter
            ) {
                val limit = (maxHeight * (if (navigator) 0.80f else 0.96f))
                    .coerceAtMost(if (navigator) 620.dp else 460.dp)
                val expanded = maxWidth >= 600.dp
                val shape = if (expanded) RoundedCornerShape(24.dp) else RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)
                AnimatedVisibility(
                    visibleState = shown,
                    enter = fadeIn(tween(160)) + slideInVertically(tween(260, easing = SwiffleMotion.Standard)) { it },
                    exit = fadeOut(tween(170)) + slideOutVertically(tween(205, easing = SwiffleMotion.Standard)) { it }
                ) {
                    Surface(
                        modifier = modifier.widthIn(max = 560.dp).fillMaxWidth().heightIn(max = limit)
                            .then(if (navigator) Modifier.offset { IntOffset(0, drag.offset.roundToInt()) }
                                .nestedScroll(nestedDrag).testTag(navigatorSheetTag)
                                .semantics { dismiss { close(); true } }
                            else Modifier),
                        shape = shape, color = colors.surface.copy(alpha = 0.96f), contentColor = colors.ink
                    ) {
                        Column(Modifier.navigationBarsPadding()) {
                            val navigatorHandle = if (navigator) Modifier.draggable(
                                state = grab,
                                orientation = Orientation.Vertical,
                                enabled = shown.targetState,
                                onDragStopped = { velocity -> drag.release(scope, dismissDistance, velocity, dismissVelocity, close) }
                            ).clickable(
                                interactionSource = null,
                                indication = null,
                                onClickLabel = "Dismiss $title",
                                onClick = close,
                            ).testTag(navigatorHandleTag).semantics {
                                contentDescription = "Dismiss $title"
                            } else Modifier.pointerInput(shown) {
                                var traveled = 0f
                                detectVerticalDragGestures(onDragStart = { traveled = 0f }, onDragEnd = {
                                    if (traveled >= 42.dp.toPx()) shown.targetState = false
                                }) { change, delta ->
                                    change.consume()
                                    traveled = (traveled + delta).coerceAtLeast(0f)
                                }
                            }
                            Box(
                                Modifier.fillMaxWidth().height(if (navigator) 28.dp else 22.dp).then(navigatorHandle),
                                contentAlignment = Alignment.Center
                            ) {
                                Box(Modifier.size(32.dp, 3.dp).background(colors.muted.copy(alpha = 0.42f), RoundedCornerShape(2.dp)))
                            }
                            Row(
                                Modifier.fillMaxWidth().padding(start = 20.dp, end = if (navigator) 20.dp else 8.dp, bottom = 6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(Modifier.weight(1f)) {
                                    Text(title, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
                                    subtitle?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = colors.muted) }
                                }
                                if (!navigator) IconButton(onClick = close) {
                                    Icon(Icons.Filled.Close, "Close $title", modifier = Modifier.size(20.dp), tint = colors.muted)
                                }
                            }
                            content(close)
                        }
                    }
                }
            }
        }
    }
}
