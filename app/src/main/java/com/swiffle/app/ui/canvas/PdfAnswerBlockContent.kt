package com.swiffle.app.ui.canvas

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import com.swiffle.app.theme.SwiffleMotion

/** Entries arrive fully laid out. Neither previous blocks nor individual characters animate. */
@Composable
internal fun PdfAnswerBlockContent(
    blocks: List<String>,
    isDark: Boolean,
    textPrimary: Color,
    accent: Color
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        for ((index, block) in blocks.withIndex()) {
            key(index, block) {
                val opacity = remember { Animatable(0.52f) }
                LaunchedEffect(opacity) {
                    opacity.animateTo(1f, tween(155, easing = SwiffleMotion.Standard))
                }
                Box(Modifier.graphicsLayer { alpha = opacity.value }) {
                    RichMarkdownBody(block, isDark, textPrimary, accent = accent)
                }
            }
        }
    }
}
