package com.swiffle.app.ui.canvas

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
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
    backdrop: PdfPillBackdrop? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    val shape = RoundedCornerShape(24.dp)
    val glass = if (backdrop != null) {
        // Popup owns its own Android window; screen coordinates align the crop with the PDF.
        Modifier.clip(shape).then(backdrop.cropBehind(onScreen = true))
            .background(if (isDark) Color(0xD9181719) else Color(0xC9FFFCFD))
    } else {
        Modifier.swiffleLiquidGlass(shape, isDark, readableBackdrop = true)
    }
    DropdownMenu(
        expanded = expanded,
        onDismissRequest = onDismissRequest,
        shape = shape,
        containerColor = Color.Transparent,
        tonalElevation = 0.dp,
        shadowElevation = 0.dp,
        border = null,
        modifier = Modifier.widthIn(min = minWidth, max = 280.dp)
            .then(glass),
        content = content
    )
}
