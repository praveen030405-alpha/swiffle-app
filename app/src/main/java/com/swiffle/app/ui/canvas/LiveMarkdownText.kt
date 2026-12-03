package com.swiffle.app.ui.canvas

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.TextUnit

/** Only newly appended glyphs fade. Text is laid out immediately and remains readable. */
@Composable
internal fun LiveMarkdownText(
    reveal: Boolean,
    text: AnnotatedString,
    color: Color,
    fontFamily: FontFamily,
    fontSize: TextUnit,
    modifier: Modifier = Modifier,
    fontWeight: FontWeight? = null,
    fontStyle: FontStyle? = null,
    lineHeight: TextUnit = TextUnit.Unspecified,
    textAlign: TextAlign = TextAlign.Unspecified,
    style: TextStyle = LocalTextStyle.current,
    lineRevealDelay: Int? = null
) {
    var measuredLines by remember(text.text) { mutableStateOf(emptyList<IntRange>()) }
    val displayText = if (lineRevealDelay != null) {
        val clock = remember { Animatable(0f) }
        LaunchedEffect(clock) {
            clock.animateTo(245f, tween(245, delayMillis = lineRevealDelay, easing = LinearEasing))
        }
        val progress = clock.value
        if (progress >= 244f || text.isEmpty()) text else {
            val lines = measuredLines.ifEmpty { listOf(0 until text.length) }
            remember(text, color, lines, progress) {
                withVisualLineReveal(text, color, lines, progress)
            }
        }
    } else if (reveal) {
        val plain = text.text
        val previous = remember { LastRenderedText() }
        val start = remember(plain) { appendedMarkdownStart(previous.value, plain) }
        SideEffect { previous.value = plain }
        val opacity = remember(plain) { Animatable(if (start < plain.length) 0.46f else 1f) }
        LaunchedEffect(opacity) {
            if (start < plain.length) opacity.animateTo(1f, tween(145, easing = LinearOutSlowInEasing))
        }
        val alpha = opacity.value
        if (start < plain.length && alpha < 0.999f) {
            remember(text, start, color, alpha) { fadedMarkdownSuffix(text, start, color, alpha) }
        } else text
    } else text

    Text(
        text = displayText, modifier = modifier, color = color,
        fontSize = fontSize, fontFamily = fontFamily, fontWeight = fontWeight,
        fontStyle = fontStyle, lineHeight = lineHeight, textAlign = textAlign,
        style = style,
        onTextLayout = { layout: TextLayoutResult ->
            if (lineRevealDelay != null) {
                val lines = List(layout.lineCount) { i ->
                    layout.getLineStart(i) until layout.getLineEnd(i)
                }
                if (measuredLines != lines) measuredLines = lines
            }
        }
    )
}

/** Give each actual wrapped line its own brief fade, keeping geometry and styles intact. */
private fun withVisualLineReveal(
    text: AnnotatedString,
    foreground: Color,
    lines: List<IntRange>,
    elapsed: Float
): AnnotatedString = buildAnnotatedString {
    append(text)
    lines.forEachIndexed { i, range ->
        if (range.isEmpty()) return@forEachIndexed
        val alpha = 0.30f + 0.70f * ((elapsed - i.coerceAtMost(4) * 22f) / 150f).coerceIn(0f, 1f)
        if (alpha >= 0.999f) return@forEachIndexed
        fun fade(color: Color) = SpanStyle(color = color.copy(alpha = color.alpha * alpha))
        addStyle(fade(foreground), range.first, range.last + 1)
        for ((style, from, to) in text.spanStyles) {
            val start = maxOf(range.first, from)
            val end = minOf(range.last + 1, to)
            if (style.color != Color.Unspecified && start < end) addStyle(fade(style.color), start, end)
        }
    }
}

/** Use colored spans, not a graphics layer: the prefix never goes through the fade. */
private fun fadedMarkdownSuffix(
    text: AnnotatedString,
    start: Int,
    foreground: Color,
    alpha: Float
): AnnotatedString = buildAnnotatedString {
    append(text)
    fun fade(color: Color) = SpanStyle(color = color.copy(alpha = color.alpha * alpha))
    addStyle(fade(foreground), start = start, end = text.length)
    for ((style, from, to) in text.spanStyles) {
        // Restore custom link / inline-code hues while retaining the same fade.
        if (style.color != Color.Unspecified && to > start && from < to) {
            addStyle(fade(style.color), start = maxOf(start, from), end = to)
        }
    }
}

private class LastRenderedText(var value: String = "")

/** Reformatting existing Markdown isn't new content; fade only a real append. */
internal fun appendedMarkdownStart(previous: String, next: String): Int {
    if (!next.startsWith(previous)) return next.length
    val boundary = previous.length
    // A provider can split a UTF-16 surrogate pair across streamed chunks.
    return if (boundary in 1 until next.length &&
        next[boundary - 1].isHighSurrogate() && next[boundary].isLowSurrogate()
    ) boundary - 1 else boundary
}
