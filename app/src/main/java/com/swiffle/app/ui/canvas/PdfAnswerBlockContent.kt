package com.swiffle.app.ui.canvas

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

private const val MAX_REVEAL_UNITS = 4
private class PreviouslyVisibleUnits(var count: Int = 0)

/** Layout all published content immediately. Only the newest short run of lines animates. */
@Composable
internal fun PdfAnswerBlockContent(
    blocks: List<String>,
    isDark: Boolean,
    textPrimary: Color,
    accent: Color
) {
    val seen = remember { PreviouslyVisibleUnits() }
    val firstNew = maxOf(seen.count, blocks.size - MAX_REVEAL_UNITS)
    SideEffect { seen.count = blocks.size }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        for ((index, block) in blocks.withIndex()) {
            key(index, block) {
                // The value is fixed when this unit first appears. Later tokens cannot refade it.
                val lineDelay = remember { if (index >= firstNew) (index - firstNew) * 26 else null }
                val styledBlock = remember(block, index) { if (index == 0) emphasizePdfAnswerLead(block) else block }
                RichMarkdownBody(styledBlock, isDark, textPrimary, accent = accent, lineRevealDelay = lineDelay)
            }
        }
    }
}
