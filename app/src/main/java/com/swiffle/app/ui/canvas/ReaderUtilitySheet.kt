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
import com.swiffle.app.theme.GoogleSans
import com.swiffle.app.theme.SwiffleMotion
import com.swiffle.app.ui.components.swiffleLiquidGlass
import kotlinx.coroutines.flow.first

/**
 * A bounded real dialog instead of a dynamically measured anchored sheet. A small
 * panel can never get stuck at a hidden anchor with only its scrim on screen.
 */
@Composable
internal fun ReaderUtilitySheet(
    title: String,
    isDark: Boolean,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    fillsAvailableHeight: Boolean = false,
    content: @Composable ColumnScope.() -> Unit
) {
    val visible = remember { MutableTransitionState(false).apply { targetState = true } }
    val dismiss by rememberUpdatedState(onDismiss)
    fun close() {
        visible.targetState = false
    }
    LaunchedEffect(visible) {
        snapshotFlow { visible.isIdle && !visible.currentState && !visible.targetState }
            .first { it }
        dismiss()
    }
    val shape = RoundedCornerShape(24.dp)
    Dialog(
        onDismissRequest = ::close,
        properties = DialogProperties(
            dismissOnBackPress = true,
            dismissOnClickOutside = false,
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false
        )
    ) {
        val view = LocalView.current
        SideEffect { (view.parent as? DialogWindowProvider)?.window?.setDimAmount(0f) }
        Box(Modifier.fillMaxSize()) {
            val scrimAlpha by animateFloatAsState(
                if (!visible.targetState) 0f else if (isDark) 0.36f else 0.23f,
                tween(150), label = "reader_sheet_scrim"
            )
            Box(
                Modifier.fillMaxSize().background(Color.Black.copy(alpha = scrimAlpha))
                    .semantics { contentDescription = "Dismiss $title" }
                    .clickable(onClick = ::close)
            )
            BoxWithConstraints(
                modifier = Modifier.align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .windowInsetsPadding(WindowInsets.safeDrawing)
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                contentAlignment = Alignment.BottomCenter
            ) {
                val height = if (fillsAvailableHeight) {
                    (maxHeight * 0.84f).coerceAtMost(650.dp)
                } else {
                    // Keep enough space for a numeric field/metadata rows, without obscuring
                    // the document. In landscape or with the keyboard, the content can scroll.
                    (maxHeight * 0.82f).coerceAtMost(355.dp)
                }
                AnimatedVisibility(
                    visibleState = visible,
                    enter = fadeIn(tween(140)) + slideInVertically(tween(214, easing = SwiffleMotion.Standard)) { it / 3 },
                    exit = fadeOut(tween(140)) + slideOutVertically(tween(185, easing = SwiffleMotion.Standard)) { it / 3 }
                ) {
                    Surface(
                        modifier = modifier.widthIn(max = 620.dp).fillMaxWidth().height(height)
                            .swiffleLiquidGlass(shape, isDark, ReaderChromeColors.Accent, readableBackdrop = true),
                        shape = shape,
                        color = Color.Transparent,
                        contentColor = if (isDark) Color(0xFFFFF5F8) else Color(0xFF24171D),
                        tonalElevation = 0.dp
                    ) {
                        Column {
                            Row(
                                Modifier.fillMaxWidth().padding(start = 18.dp, end = 8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    title,
                                    Modifier.weight(1f).semantics { heading() },
                                    style = MaterialTheme.typography.titleLarge,
                                    fontFamily = GoogleSans,
                                    fontWeight = FontWeight.SemiBold
                                )
                                IconButton(onClick = ::close) {
                                    Icon(Icons.Filled.Close, contentDescription = "Close $title")
                                }
                            }
                            content()
                        }
                    }
                }
            }
        }
    }
}
