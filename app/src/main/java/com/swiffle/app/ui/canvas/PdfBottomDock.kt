package com.swiffle.app.ui.canvas

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.GridView
import androidx.compose.material.icons.outlined.Contrast
import androidx.compose.material.icons.rounded.ZoomIn
import androidx.compose.material.icons.rounded.ZoomOut
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.swiffle.app.theme.SwiffleMotion

internal val ReaderDockHitSize = 52.dp
internal val ReaderDockPillHeight = 42.dp
internal val ReaderDockBottomMargin = 6.dp
internal val ReaderDockSideMargin = 8.dp

@Composable
internal fun PdfBottomDock(
    visible: Boolean,
    isDark: Boolean,
    canZoomOut: Boolean = true,
    canZoomIn: Boolean = true,
    onZoomOut: () -> Unit = {},
    onZoomIn: () -> Unit = {},
    onOpenThumbnails: () -> Unit = {},
    modifier: Modifier = Modifier,
    modeActive: Boolean = false,
    onOpenReadingMode: () -> Unit = {},
) {
    val colors = ReaderPanelColors(isDark)

    AnimatedVisibility(
        visible, modifier,
        enter = fadeIn(tween(140)) + slideInVertically(tween(195, easing = SwiffleMotion.Standard)) { it },
        exit = fadeOut(tween(125)) + slideOutVertically(tween(170, easing = SwiffleMotion.Standard)) { it }
    ) {
        Row(
            Modifier.fillMaxWidth()
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom))
                .padding(start = ReaderDockSideMargin, end = ReaderDockSideMargin, bottom = ReaderDockBottomMargin)
                .testTag("pdf_reader_dock"),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ReaderDockPill(colors, "pdf_reader_unified_pill") {
                ReaderDockButton(Icons.Outlined.GridView, "Page navigator",
                    "pdf_reader_pages", true, colors, onOpenThumbnails)
                ReaderDockButton(Icons.Rounded.ZoomOut, "Zoom out",
                    "pdf_reader_zoom_out", canZoomOut, colors, onZoomOut)
                ReaderDockButton(Icons.Rounded.ZoomIn, "Zoom in",
                    "pdf_reader_zoom_in", canZoomIn, colors, onZoomIn)
                ReaderDockButton(Icons.Outlined.Contrast, "Reading mode",
                    "pdf_reader_mode", true, colors, onOpenReadingMode, active = modeActive)
            }
        }
    }
}

@Composable
private fun ReaderDockPill(
    colors: ReaderPanelColors,
    tag: String,
    content: @Composable RowScope.() -> Unit
) {
    // Draw only the rounded tint, not a sampled PDF crop or an elevated surface.
    // The transparent perimeter keeps the full-sized targets without painting a box.
    Row(
        Modifier.testTag(tag).drawBehind {
            val h = ReaderDockPillHeight.toPx()
            val x = 3.dp.toPx()
            val y = (size.height - h) / 2f
            val w = size.width - 2 * x
            val stroke = 1.dp.toPx()
            drawRoundRect(colors.surface.copy(alpha = .96f), Offset(x, y), Size(w, h), CornerRadius(h / 2))
            drawRoundRect(colors.line, Offset(x + stroke / 2, y + stroke / 2), Size(w - stroke, h - stroke),
                CornerRadius((h - stroke) / 2), style = Stroke(stroke))
        },
        verticalAlignment = Alignment.CenterVertically,
        content = content,
    )
}

@Composable
private fun ReaderDockButton(
    icon: ImageVector, description: String, tag: String, enabled: Boolean,
    colors: ReaderPanelColors, onClick: () -> Unit, active: Boolean = false,
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    Box(
        Modifier.size(ReaderDockHitSize).testTag(tag).clickable(
            interactionSource = interaction, indication = null, enabled = enabled,
            role = Role.Button, onClick = onClick,
        ),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, description, Modifier.size(21.dp), tint = when {
            !enabled -> colors.muted.copy(alpha = .55f)
            pressed || active -> colors.accent
            else -> colors.ink
        })
    }
}
