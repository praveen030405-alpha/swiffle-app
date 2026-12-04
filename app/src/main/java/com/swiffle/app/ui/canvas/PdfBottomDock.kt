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
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.ZoomIn
import androidx.compose.material.icons.rounded.ZoomOut
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.swiffle.app.theme.SwiffleMotion

@Composable
fun PdfBottomDock(
    visible: Boolean,
    currentPage: Int,
    pageCount: Int,
    isDark: Boolean,
    canZoomOut: Boolean = true,
    canZoomIn: Boolean = true,
    onZoomOut: () -> Unit = {},
    onZoomIn: () -> Unit = {},
    onOpenThumbnails: () -> Unit = {},
    onOpenJumpSheet: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val colors = ReaderPanelColors(isDark)
    val pageText = if (pageCount > 0) "$currentPage / $pageCount" else "–"
    val pageDescription = if (pageCount > 0) "Go to page, current page $currentPage of $pageCount" else "Go to page"

    AnimatedVisibility(
        visible, modifier,
        enter = fadeIn(tween(140)) + slideInVertically(tween(195, easing = SwiffleMotion.Standard)) { it },
        exit = fadeOut(tween(125)) + slideOutVertically(tween(170, easing = SwiffleMotion.Standard)) { it }
    ) {
        Box(Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 12.dp, vertical = 8.dp),
            contentAlignment = Alignment.Center) {
            Surface(
                modifier = Modifier.widthIn(max = 304.dp).fillMaxWidth().testTag("pdf_reader_dock"),
                shape = RoundedCornerShape(30.dp), color = colors.surface, contentColor = colors.ink,
                border = BorderStroke(1.dp, colors.line), shadowElevation = 3.dp
            ) {
                Row(Modifier.padding(horizontal = 4.dp, vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(
                        onClick = onOpenThumbnails,
                        modifier = Modifier.size(48.dp).testTag("pdf_reader_pages")
                    ) { Icon(Icons.Outlined.GridView, "Pages, show thumbnails", Modifier.size(20.dp)) }
                    VerticalDivider(Modifier.height(18.dp), color = colors.line)
                    Surface(
                        onClick = onOpenJumpSheet,
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                            .testTag("pdf_reader_goto").semantics { contentDescription = pageDescription },
                        shape = RoundedCornerShape(24.dp), color = Color.Transparent
                    ) {
                        Row(Modifier.padding(horizontal = 8.dp), horizontalArrangement = Arrangement.spacedBy(5.dp, Alignment.CenterHorizontally),
                            verticalAlignment = Alignment.CenterVertically) {
                            Text(pageText, modifier = Modifier.weight(1f, fill = false), fontWeight = FontWeight.SemiBold,
                                style = MaterialTheme.typography.labelLarge.copy(fontFeatureSettings = "tnum"),
                                maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Icon(Icons.Rounded.KeyboardArrowDown, null, Modifier.size(16.dp), tint = colors.muted)
                        }
                    }
                    VerticalDivider(Modifier.height(18.dp), color = colors.line)
                    IconButton(
                        enabled = canZoomOut,
                        onClick = onZoomOut,
                        modifier = Modifier.size(48.dp).testTag("pdf_reader_zoom_out")
                    ) {
                        Icon(Icons.Rounded.ZoomOut, "Zoom out", Modifier.size(22.dp))
                    }
                    IconButton(
                        enabled = canZoomIn,
                        onClick = onZoomIn,
                        modifier = Modifier.size(48.dp).testTag("pdf_reader_zoom_in")
                    ) {
                        Icon(Icons.Rounded.ZoomIn, "Zoom in", Modifier.size(22.dp))
                    }
                }
            }
        }
    }
}
