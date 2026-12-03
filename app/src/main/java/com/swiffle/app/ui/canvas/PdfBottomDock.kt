package com.swiffle.app.ui.canvas

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.GridView
import androidx.compose.material.icons.rounded.UnfoldMore
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.swiffle.app.theme.GoogleSans
import com.swiffle.app.theme.SwiffleMotion

/** Calm, document-first controls. Drawing and PDF pixel fidelity stay in the reader canvas. */
@Suppress("UNUSED_PARAMETER")
@Composable
fun PdfBottomDock(
    visible: Boolean,
    currentPage: Int,
    pageCount: Int,
    isDark: Boolean,
    isTtsPlaying: Boolean = false,
    isEditMode: Boolean = false,
    onToggleEditMode: () -> Unit = {},
    onToggleTts: () -> Unit = {},
    onOpenTtsSheet: () -> Unit = {},
    onOpenThumbnails: () -> Unit = {},
    onOpenJumpSheet: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val insets = WindowInsets.navigationBars.asPaddingValues()
    val layout = LocalLayoutDirection.current
    val sheet = if (isDark) Color(0xFF191719) else Color(0xFFFCFAFB)
    val line = if (isDark) Color(0xFF383339) else Color(0xFFE6DEE2)
    val text = if (isDark) Color(0xFFF8EFF3) else Color(0xFF272125)
    val selected = if (isDark) Color(0xFF40202C) else Color(0xFFF6E4EB)
    val accent = ReaderChromeColors.foreground(isDark)
    val pageText = if (pageCount > 0) "$currentPage / $pageCount" else "–"
    val pageDescription = if (pageCount > 0) "Go to page, current page $currentPage of $pageCount" else "Go to page"

    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(tween(140)) + slideInVertically(tween(190, easing = SwiffleMotion.Standard)) { it / 2 },
        exit = fadeOut(tween(125)) + slideOutVertically(tween(170, easing = SwiffleMotion.Standard)) { it / 2 },
        modifier = modifier
    ) {
        Box(
            modifier = Modifier.fillMaxWidth().padding(
                start = 16.dp + insets.calculateStartPadding(layout),
                end = 16.dp + insets.calculateEndPadding(layout),
                bottom = 14.dp + insets.calculateBottomPadding()
            ),
            contentAlignment = Alignment.BottomCenter
        ) {
            Surface(
                modifier = Modifier.widthIn(max = 324.dp).fillMaxWidth().testTag("pdf_reader_dock"),
                shape = RoundedCornerShape(20.dp),
                color = sheet,
                border = BorderStroke(1.dp, line),
                shadowElevation = 3.dp
            ) {
                Row(
                    Modifier.padding(4.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    ReaderDockAction(
                        icon = Icons.Outlined.GridView, label = "Pages", spoken = "Pages, show thumbnails",
                        fill = Color.Transparent, ink = text, onClick = onOpenThumbnails,
                        modifier = Modifier.weight(1f).testTag("pdf_reader_pages")
                    )
                    ReaderDockAction(
                        icon = Icons.Rounded.UnfoldMore, label = pageText, spoken = pageDescription,
                        fill = selected, ink = accent, onClick = onOpenJumpSheet,
                        modifier = Modifier.weight(1.28f).testTag("pdf_reader_goto")
                    )
                    ReaderDockAction(
                        icon = Icons.Outlined.Edit, label = if (isEditMode) "Done" else "Edit",
                        spoken = if (isEditMode) "Exit PDF editing" else "Edit PDF",
                        fill = if (isEditMode) selected else Color.Transparent,
                        ink = if (isEditMode) accent else text, onClick = onToggleEditMode,
                        modifier = Modifier.weight(1f).testTag("pdf_reader_edit")
                    )
                }
            }
        }
    }
}

@Composable
private fun ReaderDockAction(
    icon: ImageVector,
    label: String,
    spoken: String,
    fill: Color,
    ink: Color,
    onClick: () -> Unit,
    modifier: Modifier
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(15.dp),
        color = fill,
        modifier = modifier.heightIn(min = 48.dp).semantics {
            contentDescription = spoken
            role = Role.Button
        }
    ) {
        Column(
            Modifier.padding(horizontal = 3.dp, vertical = 4.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(2.dp, Alignment.CenterVertically)
        ) {
            Icon(icon, contentDescription = null, tint = ink, modifier = Modifier.size(18.dp))
            Text(
                label, fontFamily = GoogleSans, color = ink, fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis
            )
        }
    }
}
