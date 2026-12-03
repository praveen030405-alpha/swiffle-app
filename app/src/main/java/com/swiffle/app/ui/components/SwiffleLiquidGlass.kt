package com.swiffle.app.ui.components

import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.dp

/**
 * The Swiffle model picker's liquid-glass material. Apply to the popup, not its backdrop.
 * Larger surfaces use a neutral underlay to keep the text legible over unpredictable PDFs.
 */
internal fun Modifier.swiffleLiquidGlass(
    shape: Shape,
    isDark: Boolean,
    accentRose: Color = Color(0xFFDE3163),
    readableBackdrop: Boolean = false,
    coolNavy: Boolean = false
): Modifier {
    val glassFill = if (isDark) {
        Brush.verticalGradient(
            0f to Color.White.copy(alpha = 0.20f),
            0.28f to Color.White.copy(alpha = 0.09f),
            0.72f to Color.White.copy(alpha = 0.045f),
            1f to Color.White.copy(alpha = 0.11f)
        )
    } else {
        Brush.verticalGradient(
            0f to Color.White.copy(alpha = 0.84f),
            0.40f to Color(if (coolNavy) 0xFFF4F8FE else 0xFFFDF8FA).copy(alpha = 0.72f),
            1f to Color(if (coolNavy) 0xFFE6EFFC else 0xFFF3E9ED).copy(alpha = 0.78f)
        )
    }
    val depthVeil = if (isDark) Color(if (coolNavy) 0xFF070F1D else 0xFF0A070C).copy(alpha = 0.34f) else Color.White.copy(alpha = 0.14f)
    val rim = Brush.linearGradient(listOf(
        Color.White.copy(alpha = if (isDark) 0.44f else 0.92f),
        accentRose.copy(alpha = if (isDark) 0.32f else 0.20f),
        if (isDark) Color.White.copy(alpha = 0.12f) else Color.Black.copy(alpha = 0.08f),
        Color.White.copy(alpha = if (isDark) 0.30f else 0.72f)
    ))
    val underlay = if (isDark) Color(if (coolNavy) 0xFF0B1931 else 0xFF100C15).copy(alpha = 0.89f) else Color.White.copy(alpha = 0.36f)
    return clip(shape)
        .then(if (readableBackdrop) Modifier.background(underlay) else Modifier)
        .background(depthVeil)
        .background(glassFill)
        .drawWithCache {
            val top = Offset(size.width * 0.18f, 0f)
            val bottom = Offset(size.width * 0.88f, size.height * 0.96f)
            val topRadius = (size.width * 0.78f).coerceAtLeast(1f)
            val bottomRadius = (size.width * 0.65f).coerceAtLeast(1f)
            val sheen = Brush.radialGradient(
                listOf(Color.White.copy(alpha = if (isDark) 0.18f else 0.55f), Color.Transparent),
                center = top, radius = topRadius
            )
            val bounce = Brush.radialGradient(
                listOf(accentRose.copy(alpha = if (isDark) 0.14f else 0.08f), Color.Transparent),
                center = bottom, radius = bottomRadius
            )
            onDrawBehind {
                drawCircle(sheen, radius = topRadius, center = top)
                drawCircle(bounce, radius = bottomRadius, center = bottom)
            }
        }
        .border(1.dp, rim, shape)
}

/** Blur only the obscured content layer, never the popup or PDF render cache. */
internal fun Modifier.swifflePopupBackdrop(visible: Boolean): Modifier =
    if (visible && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) blur(16.dp) else this
