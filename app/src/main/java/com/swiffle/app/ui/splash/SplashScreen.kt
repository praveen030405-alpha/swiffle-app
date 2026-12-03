package com.swiffle.app.ui.splash

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.swiffle.app.R
import com.swiffle.app.theme.ClaudeSerif
import com.swiffle.app.ui.components.MaroonIvoryText
import com.swiffle.app.ui.components.SplashCerise

private const val BLACK_AT = 0.66f

internal fun launchSplashBackground(progress: Float): Color = when {
    progress <= 0f -> SplashCerise
    progress >= BLACK_AT -> Color.Black
    else -> lerp(SplashCerise, Color.Black, progress / BLACK_AT)
}

internal fun launchSplashOpacity(progress: Float): Float =
    1f - ((progress - BLACK_AT) / (1f - BLACK_AT)).coerceIn(0f, 1f)

/**
 * One launch clock: match the Android starting window, transition the cover to black,
 * then dissolve it over the already laid-out first screen. Reading progress in draw
 * and layer scopes avoids recomposing the destination every frame.
 */
@Composable
internal fun SplashScreen(progress: () -> Float, onFirstDraw: () -> Unit) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .clearAndSetSemantics {}
            .drawBehind {
                val p = progress()
                drawRect(launchSplashBackground(p), alpha = launchSplashOpacity(p))
                if (p == 0f) onFirstDraw()
            }
            .pointerInput(Unit) {
                // Don't let an unseen destination accept a tap through the launch cover.
                awaitPointerEventScope {
                    while (true) {
                        awaitPointerEvent(PointerEventPass.Initial).changes.forEach { it.consume() }
                    }
                }
            },
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp)
                .graphicsLayer {
                    val reveal = ((progress() - 0.46f) / 0.48f).coerceIn(0f, 1f)
                    alpha = 1f - reveal
                    translationY = -8.dp.toPx() * reveal
                }
        ) {
            Image(
                painter = painterResource(id = R.drawable.ic_swiffle_logo),
                contentDescription = null,
                modifier = Modifier.size(84.dp)
            )
            Spacer(Modifier.height(18.dp))
            Text(
                text = "Swiffle",
                color = MaroonIvoryText,
                fontSize = 40.sp,
                lineHeight = 48.sp,
                letterSpacing = (-0.4).sp,
                fontWeight = FontWeight.SemiBold,
                fontFamily = ClaudeSerif
            )

        }
    }
}
