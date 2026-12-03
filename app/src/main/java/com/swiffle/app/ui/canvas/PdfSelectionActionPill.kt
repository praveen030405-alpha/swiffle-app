package com.swiffle.app.ui.canvas

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.scaleIn
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.ChatBubbleOutline
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Highlight
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.SelectAll
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.swiffle.app.theme.GoogleSans
import com.swiffle.app.ui.components.swiffleLiquidGlass

/** The PDF selection toolbar keeps three primary controls visible without horizontal scrolling. */
@Composable
internal fun PdfSelectionActionPill(
    modifier: Modifier,
    isDark: Boolean,
    maxWidth: Dp,
    overflowExpanded: Boolean,
    onOverflowChange: (Boolean) -> Unit,
    removeHighlight: Boolean,
    canHighlight: Boolean,
    onCopy: () -> Unit,
    onAsk: () -> Unit,
    onHighlight: () -> Unit,
    onSelectAll: () -> Unit,
    onOpenLink: (() -> Unit)?,
    onEdit: () -> Unit,
    onReadAloud: () -> Unit,
    onShare: () -> Unit
) {
    val textColor = if (isDark) Color(0xFFF7EFF3) else Color(0xFF2B1924)
    val askColor = if (isDark) Color(0xFFFFB3C9) else Color(0xFFA91850)
    val askFill = if (isDark) Color(0x32FF8BB5) else Color(0x17B71A51)
    val fontScale = LocalDensity.current.fontScale
    val labelsFit = maxWidth >= 344.dp && fontScale <= 1.2f
    val askLabelFits = maxWidth >= 275.dp && fontScale <= 1.45f
    val inlineHighlight = canHighlight && maxWidth >= 212.dp
    val appear = remember { MutableTransitionState(false).apply { targetState = true } }
    val highlightLabel = if (removeHighlight) "Remove highlight" else "Highlight"
    AnimatedVisibility(
        visibleState = appear,
        modifier = modifier,
        enter = scaleIn(initialScale = 0.93f, animationSpec = tween(165)) + fadeIn(tween(125))
    ) {
        Row(
            modifier = Modifier
                .shadow(elevation = 8.dp, shape = CircleShape)
                .swiffleLiquidGlass(CircleShape, isDark, readableBackdrop = true)
                .padding(horizontal = 4.dp, vertical = 2.dp)
                .testTag("pdf_selection_actions"),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            SelectionPillAction("Copy", Icons.Filled.ContentCopy, onCopy, textColor, labelsFit)
            SelectionPillAction("Ask Swiffle", Icons.Filled.ChatBubbleOutline, onAsk, askColor, askLabelFits, askFill)
            if (inlineHighlight) {
                SelectionPillAction(
                    highlightLabel, Icons.Filled.Highlight, onHighlight, textColor, labelsFit && !removeHighlight
                )
            }
            Box {
                IconButton(onClick = { onOverflowChange(true) }, modifier = Modifier.size(48.dp)) {
                    Icon(Icons.Filled.MoreVert, "More selection actions", tint = textColor, modifier = Modifier.size(20.dp))
                }
                val menuShape = RoundedCornerShape(24.dp)
                DropdownMenu(
                    expanded = overflowExpanded,
                    onDismissRequest = { onOverflowChange(false) },
                    modifier = Modifier.swiffleLiquidGlass(menuShape, isDark, readableBackdrop = true),
                    shape = menuShape,
                    containerColor = Color.Transparent,
                    tonalElevation = 0.dp
                ) {
                    fun invoke(action: () -> Unit) {
                        onOverflowChange(false)
                        action()
                    }
                    if (canHighlight && !inlineHighlight) {
                        SelectionMenuAction(highlightLabel, Icons.Filled.Highlight, textColor) { invoke(onHighlight) }
                    }
                    SelectionMenuAction("Select all", Icons.Filled.SelectAll, textColor) { invoke(onSelectAll) }
                    if (onOpenLink != null) {
                        SelectionMenuAction("Open link", Icons.AutoMirrored.Filled.OpenInNew, textColor) {
                            invoke(onOpenLink)
                        }
                    }
                    SelectionMenuAction("Edit text", Icons.Filled.Edit, textColor) { invoke(onEdit) }
                    SelectionMenuAction("Read aloud", Icons.Filled.GraphicEq, textColor) { invoke(onReadAloud) }
                    SelectionMenuAction("Share text", Icons.Filled.Share, textColor) { invoke(onShare) }
                }
            }
        }
    }
}

@Composable
private fun SelectionPillAction(
    label: String,
    icon: ImageVector,
    onClick: () -> Unit,
    tint: Color,
    showLabel: Boolean,
    fill: Color = Color.Transparent
) {
    if (!showLabel) {
        IconButton(
            onClick = onClick,
            modifier = Modifier.size(48.dp),
            colors = IconButtonDefaults.iconButtonColors(containerColor = fill, contentColor = tint)
        ) {
            Icon(icon, label, modifier = Modifier.size(17.dp))
        }
        return
    }
    TextButton(
        onClick = onClick,
        modifier = Modifier.widthIn(min = 48.dp).heightIn(min = 48.dp),
        shape = CircleShape,
        colors = ButtonDefaults.textButtonColors(containerColor = fill, contentColor = tint),
        contentPadding = PaddingValues(horizontal = 8.dp)
    ) {
        Icon(icon, null, modifier = Modifier.size(17.dp))
        Spacer(Modifier.width(5.dp))
        Text(
            label, maxLines = 1, overflow = TextOverflow.Ellipsis,
            fontFamily = GoogleSans, fontSize = 13.sp, fontWeight = FontWeight.SemiBold
        )
    }
}

@Composable
private fun SelectionMenuAction(
    label: String,
    icon: ImageVector,
    tint: Color,
    onClick: () -> Unit
) {
    DropdownMenuItem(
        text = { Text(label, fontFamily = GoogleSans, fontSize = 14.sp, color = tint) },
        leadingIcon = { Icon(icon, null, tint = tint, modifier = Modifier.size(19.dp)) },
        onClick = onClick
    )
}
