package com.swiffle.app.ui.canvas

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.scaleIn
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Highlight
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.SelectAll
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.ButtonDefaults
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.swiffle.app.R
import com.swiffle.app.theme.GoogleSans

/** A single native-like row, with secondary actions in overflow as space permits. */
@Composable
internal fun PdfSelectionActionPill(
    modifier: Modifier,
    isDark: Boolean,
    growsAboveText: Boolean,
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
    val textColor = if (isDark) Color(0xFFF7F3F4) else Color(0xFF282127)
    val surfaceColor = if (isDark) Color(0xFF242226) else Color(0xFFFFFAFC)
    val outlineColor = if (isDark) Color(0x24FFFFFF) else Color(0x180F0308)
    val fontScale = LocalDensity.current.fontScale
    val labelsFit = maxWidth >= (205 + 52 * (fontScale - 1f).coerceAtLeast(0f)).dp
    val readAloudFits = labelsFit && maxWidth >=
        (315 + 170 * (fontScale - 1f).coerceAtLeast(0f)).dp
    val appear = remember { MutableTransitionState(false).apply { targetState = true } }
    val highlightLabel = if (removeHighlight) "Remove highlight" else "Highlight"
    AnimatedVisibility(
        visibleState = appear,
        modifier = modifier,
        enter = scaleIn(
            initialScale = 0.95f,
            transformOrigin = TransformOrigin(0.5f, if (growsAboveText) 1f else 0f),
            animationSpec = tween(120, easing = FastOutSlowInEasing)
        ) + fadeIn(tween(82))
    ) {
        Row(
            modifier = Modifier
                .shadow(elevation = 8.dp, shape = CircleShape)
                .clip(CircleShape)
                .background(surfaceColor)
                .border(1.dp, outlineColor, CircleShape)
                .padding(horizontal = 4.dp, vertical = 2.dp)
                .testTag("pdf_selection_actions"),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            SelectionPillAction("Copy", onCopy, textColor, labelsFit, showIconWithLabel = false) { description ->
                Icon(Icons.Filled.ContentCopy, description, modifier = Modifier.size(17.dp))
            }
            SelectionPillAction("Ask Swiffle", onAsk, textColor, labelsFit) { description ->
                Image(
                    painterResource(R.drawable.ic_swiffle_logo),
                    contentDescription = description,
                    modifier = Modifier.size(17.dp)
                )
            }
            if (readAloudFits) SelectionPillAction("Read aloud", onReadAloud, textColor, showLabel = true)
            Box {
                IconButton(onClick = { onOverflowChange(true) }, modifier = Modifier.size(48.dp)) {
                    Icon(Icons.Filled.MoreVert, "More selection actions", tint = textColor, modifier = Modifier.size(20.dp))
                }
                PdfReaderOverflowMenu(
                    expanded = overflowExpanded,
                    onDismissRequest = { onOverflowChange(false) },
                    isDark = isDark
                ) {
                    fun invoke(action: () -> Unit) {
                        onOverflowChange(false)
                        action()
                    }
                    if (canHighlight) {
                        SelectionMenuAction(highlightLabel, Icons.Filled.Highlight, textColor) { invoke(onHighlight) }
                    }
                    SelectionMenuAction("Select all", Icons.Filled.SelectAll, textColor) { invoke(onSelectAll) }
                    if (onOpenLink != null) {
                        SelectionMenuAction("Open link", Icons.AutoMirrored.Filled.OpenInNew, textColor) {
                            invoke(onOpenLink)
                        }
                    }
                    SelectionMenuAction("Edit text", Icons.Filled.Edit, textColor) { invoke(onEdit) }
                    if (!readAloudFits) {
                        SelectionMenuAction("Read aloud", Icons.Filled.GraphicEq, textColor) { invoke(onReadAloud) }
                    }
                    SelectionMenuAction("Share text", Icons.Filled.Share, textColor) { invoke(onShare) }
                }
            }
        }
    }
}

@Composable
private fun SelectionPillAction(
    label: String,
    onClick: () -> Unit,
    tint: Color,
    showLabel: Boolean,
    showIconWithLabel: Boolean = true,
    contentIcon: (@Composable (String?) -> Unit)? = null
) {
    if (!showLabel) {
        IconButton(
            onClick = onClick,
            modifier = Modifier.size(48.dp),
            colors = IconButtonDefaults.iconButtonColors(contentColor = tint)
        ) {
            contentIcon?.invoke(label)
        }
        return
    }
    TextButton(
        onClick = onClick,
        modifier = Modifier.widthIn(min = 48.dp).heightIn(min = 48.dp),
        shape = CircleShape,
        colors = ButtonDefaults.textButtonColors(contentColor = tint),
        contentPadding = PaddingValues(horizontal = 8.dp)
    ) {
        if (showIconWithLabel && contentIcon != null) {
            contentIcon(null)
            Spacer(Modifier.width(4.dp))
        }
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
