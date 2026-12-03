package com.swiffle.app.ui.canvas

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.text.AnnotatedString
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
    style: TextStyle = LocalTextStyle.current
) {
    var onLayout: (TextLayoutResult) -> Unit = {}
    var textModifier = modifier
    if (reveal) {
        val plain = text.text
        val previous = remember { LastRenderedText() }
        val start = remember(plain) { appendedMarkdownStart(previous.value, plain) }
        SideEffect { previous.value = plain }
        val opacity = remember(plain) { Animatable(if (start < plain.length) 0.46f else 1f) }
        LaunchedEffect(opacity) {
            if (start < plain.length) opacity.animateTo(1f, tween(145, easing = LinearOutSlowInEasing))
        }
        var layout by remember { mutableStateOf<TextLayoutResult?>(null) }
        val paint = remember { Paint() }
        onLayout = { layout = it }
        textModifier = textModifier.drawWithCache {
            val current = layout
            val suffix = if (start < plain.length && current != null && current.layoutInput.text.text == plain) {
                current.getPathForRange(start, plain.length)
            } else null
            val bounds = Rect(0f, 0f, size.width, size.height)
            onDrawWithContent {
                val alpha = opacity.value
                if (alpha >= 0.999f || suffix == null) {
                    drawContent()
                } else {
                    if (start > 0) clipPath(suffix, clipOp = ClipOp.Difference) { this@onDrawWithContent.drawContent() }
                    clipPath(suffix) {
                        val canvas = drawContext.canvas
                        paint.alpha = alpha
                        canvas.saveLayer(bounds, paint)
                        try {
                            this@onDrawWithContent.drawContent()
                        } finally {
                            canvas.restore()
                        }
                    }
                }
            }
        }
    }

    Text(
        text = text, modifier = textModifier, color = color,
        fontSize = fontSize, fontFamily = fontFamily, fontWeight = fontWeight,
        fontStyle = fontStyle, lineHeight = lineHeight, textAlign = textAlign,
        style = style, onTextLayout = onLayout
    )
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
