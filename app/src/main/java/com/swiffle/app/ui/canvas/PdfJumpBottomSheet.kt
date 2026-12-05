package com.swiffle.app.ui.canvas

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt

@Composable
fun PdfJumpBottomSheet(
    visible: Boolean,
    currentPage: Int,
    pageCount: Int,
    isDark: Boolean,
    onJumpToPage: (Int) -> Unit,
    onDismiss: () -> Unit
) {
    if (!visible) return
    val haptic = LocalHapticFeedback.current
    var input by remember(currentPage, pageCount) {
        mutableStateOf(if (pageCount > 0) currentPage.coerceIn(1, pageCount).toString() else "")
    }
    var showError by remember { mutableStateOf(false) }
    val target = input.toIntOrNull()?.takeIf { it in 1..pageCount }
    val preview = target ?: if (pageCount > 0) currentPage.coerceIn(1, pageCount) else 1
    val colors = ReaderPanelColors(isDark)

    fun setPage(page: Int) {
        if (pageCount <= 0) return
        val next = page.coerceIn(1, pageCount)
        if (next != input.toIntOrNull()) haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        input = next.toString()
        showError = false
    }

    fun submit(close: () -> Unit) {
        if (target == null) {
            showError = true
            return
        }
        onJumpToPage(target)
        close()
    }

    ReaderUtilitySheet(
        title = "Go to page", isDark = isDark, onDismiss = onDismiss,
        subtitle = if (pageCount > 0) "Current page: $currentPage of $pageCount" else null
    ) { close ->
        val dialogFocus = LocalFocusManager.current
        val dialogKeyboard = LocalSoftwareKeyboardController.current
        fun go() {
            if (target != null) {
                dialogKeyboard?.hide()
                dialogFocus.clearFocus()
            }
            submit(close)
        }
        Column(
            Modifier.weight(1f, fill = false).fillMaxWidth().verticalScroll(rememberScrollState())
                .padding(start = 20.dp, end = 20.dp, top = 5.dp, bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            if (pageCount <= 0) {
                Text("Page numbers aren’t available yet.", style = MaterialTheme.typography.bodyMedium, color = colors.muted)
            } else {
                Text("Page number", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Medium, color = colors.ink)
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = input,
                        onValueChange = { typed ->
                            input = typed.mapNotNull { it.digitToIntOrNull()?.digitToChar() }.take(10).joinToString("")
                            showError = false
                        },
                        modifier = Modifier.weight(1f).testTag("pdf_jump_page_input")
                            .semantics { contentDescription = "Page number" },
                        placeholder = { Text("1–$pageCount", color = colors.muted) },
                        textStyle = MaterialTheme.typography.titleMedium.copy(fontFeatureSettings = "tnum"),
                        shape = RoundedCornerShape(14.dp), singleLine = true, isError = showError,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Go),
                        keyboardActions = KeyboardActions(onGo = { go() }),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedTextColor = colors.ink, unfocusedTextColor = colors.ink, errorTextColor = colors.ink,
                            focusedBorderColor = colors.accent, unfocusedBorderColor = MaterialTheme.colorScheme.outline,
                            focusedContainerColor = colors.control, unfocusedContainerColor = colors.control,
                            errorContainerColor = colors.control,
                            cursorColor = colors.accent
                        )
                    )
                    Button(
                        onClick = { go() },
                        modifier = Modifier.heightIn(min = 54.dp).testTag("pdf_jump_submit"),
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = ReaderChromeColors.Fill, contentColor = Color.White)
                    ) { Text("Go") }
                }
                if (showError) {
                    Text("Enter a page from 1 to $pageCount.", color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall)
                }
                if (pageCount > 1) {
                    Slider(
                        modifier = Modifier.fillMaxWidth().testTag("pdf_jump_slider"),
                        value = preview.toFloat(), onValueChange = { setPage(it.roundToInt()) },
                        valueRange = 1f..pageCount.toFloat(),
                        colors = SliderDefaults.colors(thumbColor = colors.accent, activeTrackColor = colors.accent,
                            inactiveTrackColor = colors.line)
                    )
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("1", color = colors.muted, style = MaterialTheme.typography.labelMedium)
                        Text(pageCount.toString(), color = colors.muted, style = MaterialTheme.typography.labelMedium)
                    }
                }
            }
        }
    }
}
