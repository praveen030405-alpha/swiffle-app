package com.swiffle.app.ui.canvas

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.swiffle.app.theme.GoogleSans
import com.swiffle.app.ui.components.swiffleLiquidGlass

/** Sheet contents retain a single system inset boundary; only the page backdrop blurs. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ReaderUtilitySheet(
    title: String,
    isDark: Boolean,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    fillsAvailableHeight: Boolean = false,
    content: @Composable ColumnScope.() -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val window = LocalConfiguration.current
    val sheetHeight = (window.screenHeightDp * if (fillsAvailableHeight) 0.88f else 0.82f).dp
    val shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        modifier = modifier.swiffleLiquidGlass(
            shape, isDark, ReaderChromeColors.Accent, readableBackdrop = true
        ),
        shape = shape,
        sheetMaxWidth = 640.dp,
        containerColor = Color.Transparent,
        contentColor = if (isDark) Color(0xFFFFF5F8) else Color(0xFF24171D),
        tonalElevation = 0.dp,
        scrimColor = Color.Black.copy(alpha = if (isDark) 0.34f else 0.24f),
        // ModalBottomSheet itself handles IME resize and consumes its top offset.
        contentWindowInsets = { WindowInsets.safeDrawing },
        dragHandle = {
            BottomSheetDefaults.DragHandle(
                modifier = Modifier.padding(vertical = 6.dp),
                color = if (isDark) Color.White.copy(alpha = 0.38f) else Color.Black.copy(alpha = 0.26f)
            )
        }
    ) {
        Column(
            Modifier.fillMaxWidth().heightIn(max = sheetHeight)
                .then(if (fillsAvailableHeight) Modifier.fillMaxHeight() else Modifier)
        ) {
            Row(
                Modifier.fillMaxWidth().padding(start = 18.dp, end = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    title,
                    Modifier.weight(1f),
                    style = MaterialTheme.typography.titleLarge,
                    fontFamily = GoogleSans,
                    fontWeight = FontWeight.SemiBold
                )
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Filled.Close, contentDescription = "Close $title")
                }
            }
            content()
        }
    }
}
