package com.swiffle.app.ui.canvas

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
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
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt

@OptIn(ExperimentalLayoutApi::class)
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
    val focus = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    val haptic = LocalHapticFeedback.current
    var input by remember(currentPage, pageCount) {
        mutableStateOf(if (pageCount > 0) currentPage.coerceIn(1, pageCount).toString() else "")
    }
    var showError by remember { mutableStateOf(false) }
    val target = input.toIntOrNull()?.takeIf { it in 1..pageCount }
    val preview = target ?: if (pageCount > 0) currentPage.coerceIn(1, pageCount) else 1
    val accent = ReaderChromeColors.foreground(isDark)

    fun setPage(page: Int) {
        if (pageCount <= 0) return
        val next = page.coerceIn(1, pageCount)
        if (next != input.toIntOrNull()) haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        input = next.toString()
        showError = false
    }

    fun submit() {
        if (target == null) {
            showError = true
            return
        }
        keyboard?.hide()
        focus.clearFocus()
        onJumpToPage(target)
        onDismiss()
    }

    ReaderUtilitySheet(title = "Go to page", isDark = isDark, onDismiss = onDismiss) {
        Column(
            modifier = Modifier.weight(1f, fill = false).fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(start = 18.dp, end = 18.dp, top = 4.dp, bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            if (pageCount <= 0) {
                Text("Page numbers aren’t available yet.", style = MaterialTheme.typography.bodyMedium)
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.Top
                ) {
                    OutlinedTextField(
                        value = input,
                        onValueChange = { typed ->
                            input = typed.mapNotNull { it.digitToIntOrNull()?.digitToChar() }
                                .take(10).joinToString("")
                            showError = false
                        },
                        modifier = Modifier.weight(1f).testTag("pdf_jump_page_input"),
                        label = { Text("Page number") },
                        singleLine = true,
                        isError = showError,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Go),
                        keyboardActions = KeyboardActions(onGo = { submit() }),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = accent, focusedLabelColor = accent, cursorColor = accent
                        )
                    )
                    Button(
                        onClick = { submit() },
                        modifier = Modifier.heightIn(min = 48.dp).padding(top = 6.dp).testTag("pdf_jump_submit"),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = ReaderChromeColors.Fill,
                            contentColor = Color.White
                        )
                    ) { Text("Go") }
                }
                Text(
                    text = if (showError) "Enter a page from 1 to $pageCount." else "Current page: $currentPage of $pageCount",
                    color = if (showError) MaterialTheme.colorScheme.error else LocalContentColor.current.copy(alpha = 0.72f),
                    style = MaterialTheme.typography.bodySmall
                )
                if (pageCount > 1) {
                    Slider(
                        modifier = Modifier.fillMaxWidth().testTag("pdf_jump_slider"),
                        value = preview.toFloat(),
                        onValueChange = { setPage(it.roundToInt()) },
                        valueRange = 1f..pageCount.toFloat(),
                        colors = SliderDefaults.colors(thumbColor = accent, activeTrackColor = accent)
                    )
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        OutlinedButton(enabled = preview > 1, onClick = { setPage(1) }) { Text("First") }
                        OutlinedButton(enabled = preview > 1, onClick = { setPage(preview - 10) }) { Text("−10") }
                        OutlinedButton(enabled = preview < pageCount, onClick = {
                            setPage((preview.toLong() + 10).coerceAtMost(pageCount.toLong()).toInt())
                        }) { Text("+10") }
                        OutlinedButton(enabled = preview < pageCount, onClick = { setPage(pageCount) }) { Text("Last") }
                    }
                }
            }
        }
    }
}
