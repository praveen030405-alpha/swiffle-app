package com.swiffle.app.ui.canvas

import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.swiffle.app.ui.components.swiffleLiquidGlass

/** The glass draws the only visible surface; the native popup handles positioning and dismissal. */
@Composable
internal fun PdfReaderOverflowMenu(
    expanded: Boolean,
    onDismissRequest: () -> Unit,
    isDark: Boolean,
    minWidth: Dp = 188.dp,
    content: @Composable ColumnScope.() -> Unit
) {
    val shape = RoundedCornerShape(24.dp)
    DropdownMenu(
        expanded = expanded,
        onDismissRequest = onDismissRequest,
        shape = shape,
        containerColor = Color.Transparent,
        tonalElevation = 0.dp,
        shadowElevation = 0.dp,
        border = null,
        modifier = Modifier.widthIn(min = minWidth, max = 280.dp)
            .swiffleLiquidGlass(shape, isDark, readableBackdrop = true),
        content = content
    )
}
