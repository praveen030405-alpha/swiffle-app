package com.swiffle.app.ui.canvas

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.GridView
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.ZoomIn
import androidx.compose.material.icons.rounded.ZoomOut
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.swiffle.app.theme.SwiffleMotion

@Composable
internal fun PdfBottomDock(
    visible: Boolean,
    currentPage: Int,
    pageCount: Int,
    isDark: Boolean,
    canZoomOut: Boolean = true,
    canZoomIn: Boolean = true,
    onPreviousPage: () -> Unit = {},
    onNextPage: () -> Unit = {},
    onZoomOut: () -> Unit = {},
    onZoomIn: () -> Unit = {},
    onOpenThumbnails: () -> Unit = {},
    modifier: Modifier = Modifier,
    backdrop: PdfPillBackdrop? = null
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
                .padding(horizontal = 12.dp, vertical = 8.dp)
                .testTag("pdf_reader_dock"),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ReaderDockPill(colors, "pdf_reader_page_controls", backdrop) {
                ReaderDockButton(Icons.AutoMirrored.Rounded.ArrowBack, "Previous page",
                    "pdf_reader_previous", currentPage > 1, onPreviousPage)
                ReaderDockButton(Icons.Outlined.GridView, "Page navigator",
                    "pdf_reader_pages", pageCount > 0, onOpenThumbnails)
                ReaderDockButton(Icons.AutoMirrored.Rounded.ArrowForward, "Next page",
                    "pdf_reader_next", currentPage < pageCount, onNextPage)
            }
            ReaderDockPill(colors, "pdf_reader_zoom_controls") {
                ReaderDockButton(Icons.Rounded.ZoomOut, "Zoom out",
                    "pdf_reader_zoom_out", canZoomOut, onZoomOut)
                ReaderDockButton(Icons.Rounded.ZoomIn, "Zoom in",
                    "pdf_reader_zoom_in", canZoomIn, onZoomIn)
            }
        }
    }
}

@Composable
private fun ReaderDockPill(
    colors: ReaderPanelColors,
    tag: String,
    backdrop: PdfPillBackdrop? = null,
    content: @Composable RowScope.() -> Unit
) {
    val shape = RoundedCornerShape(50)
    val glass = if (backdrop == null) Modifier else Modifier.clip(shape).then(backdrop.cropBehind(blurRadius = 8.dp))
    Surface(
        modifier = Modifier.testTag(tag).then(glass),
        shape = shape,
        color = colors.surface.copy(alpha = if (backdrop == null) .94f else .82f),
        contentColor = colors.ink,
        border = BorderStroke(1.dp, colors.line),
        shadowElevation = 2.dp,
    ) {
        Row(
            Modifier.padding(horizontal = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            content = content,
        )
    }
}

@Composable
private fun ReaderDockButton(icon: ImageVector, description: String, tag: String, enabled: Boolean, onClick: () -> Unit) {
    IconButton(onClick = onClick, enabled = enabled, modifier = Modifier.size(48.dp).testTag(tag)) {
        Icon(icon, description, Modifier.size(21.dp))
    }
}
