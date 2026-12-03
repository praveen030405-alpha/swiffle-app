package com.swiffle.app.ui.settings

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.contentColorFor
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.swiffle.app.theme.ThemeManager
import com.swiffle.app.ui.components.swiffleLiquidGlass

private fun Modifier.settingsGlass(shape: Shape, dark: Boolean, tint: Color): Modifier =
    swiffleLiquidGlass(shape, dark, readableBackdrop = true)
        .background(tint.copy(alpha = tint.alpha * if (dark) 0.16f else 0.12f), shape)

/** Keep the existing Material Surface interaction, semantics and content contrast. */
@Composable
internal fun SettingsGlassSurface(
    shape: Shape,
    color: Color,
    modifier: Modifier = Modifier,
    border: BorderStroke? = null,
    shadowElevation: Dp = 0.dp,
    content: @Composable () -> Unit
) {
    Surface(
        modifier = modifier.settingsGlass(shape, ThemeManager.isDarkThemeActive(), color),
        shape = shape,
        color = Color.Transparent,
        contentColor = contentColorFor(color),
        border = border,
        shadowElevation = shadowElevation,
        content = content
    )
}

@Composable
internal fun SettingsGlassSurface(
    onClick: () -> Unit,
    shape: Shape,
    color: Color,
    modifier: Modifier = Modifier,
    border: BorderStroke? = null,
    shadowElevation: Dp = 0.dp,
    content: @Composable () -> Unit
) {
    Surface(
        onClick = onClick,
        modifier = modifier.settingsGlass(shape, ThemeManager.isDarkThemeActive(), color),
        shape = shape,
        color = Color.Transparent,
        contentColor = contentColorFor(color),
        border = border,
        shadowElevation = shadowElevation,
        content = content
    )
}

/** Draw the finish under the editable text; Material keeps its focus and error indicators. */
@Composable
internal fun SettingsGlassTextField(
    value: String,
    onValueChange: (String) -> Unit,
    shape: Shape,
    modifier: Modifier = Modifier,
    label: (@Composable () -> Unit)? = null,
    placeholder: (@Composable () -> Unit)? = null,
    leadingIcon: (@Composable () -> Unit)? = null,
    singleLine: Boolean = false
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        modifier = modifier.settingsGlass(shape, ThemeManager.isDarkThemeActive(), Color.Transparent),
        shape = shape,
        label = label,
        placeholder = placeholder,
        leadingIcon = leadingIcon,
        singleLine = singleLine,
        colors = OutlinedTextFieldDefaults.colors(
            focusedContainerColor = Color.Transparent,
            unfocusedContainerColor = Color.Transparent,
            disabledContainerColor = Color.Transparent,
            errorContainerColor = Color.Transparent
        )
    )
}
