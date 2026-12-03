package com.swiffle.app.ui.canvas

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import com.swiffle.app.theme.SwiffleMotion
import kotlinx.coroutines.flow.first

internal class ReaderPanelColors(dark: Boolean) {
    val surface = if (dark) Color(0xFF1C1C1F) else Color(0xFFFAF9F8)
    val control = if (dark) Color(0xFF2C2C30) else Color(0xFFF0EDEB)
    val ink = if (dark) Color(0xFFF3F1F2) else Color(0xFF222124)
    val muted = if (dark) Color(0xFFC2BDC3) else Color(0xFF655E65)
    val line = if (dark) Color(0xFF3D3A40) else Color(0xFFE4DFDF)
    val accent = ReaderChromeColors.foreground(dark)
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
    content: @Composable ColumnScope.(close: () -> Unit) -> Unit
) {
    val shown = remember { MutableTransitionState(false).apply { targetState = true } }
    val dismiss by rememberUpdatedState(onDismiss)
    val close: () -> Unit = { shown.targetState = false }
    val colors = ReaderPanelColors(isDark)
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
                    .semantics { contentDescription = "Dismiss $title" }.clickable(onClick = close)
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
                        modifier = modifier.widthIn(max = 560.dp).fillMaxWidth().heightIn(max = limit),
                        shape = shape, color = colors.surface.copy(alpha = 0.96f), contentColor = colors.ink
                    ) {
                        Column(Modifier.navigationBarsPadding()) {
                            Box(
                                Modifier.fillMaxWidth().height(22.dp).pointerInput(shown) {
                                    var traveled = 0f
                                    detectVerticalDragGestures(onDragStart = { traveled = 0f }, onDragEnd = {
                                        if (traveled >= 42.dp.toPx()) shown.targetState = false
                                    }) { change, delta ->
                                        change.consume()
                                        traveled = (traveled + delta).coerceAtLeast(0f)
                                    }
                                }, contentAlignment = Alignment.Center
                            ) {
                                Box(Modifier.size(32.dp, 3.dp).background(colors.muted.copy(alpha = 0.42f), RoundedCornerShape(2.dp)))
                            }
                            Row(
                                Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp, bottom = 6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(Modifier.weight(1f)) {
                                    Text(title, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
                                    subtitle?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = colors.muted) }
                                }
                                IconButton(onClick = close) {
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
