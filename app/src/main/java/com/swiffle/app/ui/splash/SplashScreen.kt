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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.swiffle.app.R
import com.swiffle.app.theme.ClaudeSans
import com.swiffle.app.theme.ClaudeSerif
import com.swiffle.app.ui.components.MaroonIvoryText
import com.swiffle.app.ui.components.SplashCerise

/**
 * One launch clock: match the Android starting window, transition the cover to black,
 * then dissolve it over the already laid-out first screen. Reading progress in draw
 * and layer scopes avoids recomposing the destination every frame.
 */
@Composable
internal fun SplashScreen(progress: () -> Float) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .clearAndSetSemantics {}
            .drawBehind {
                val p = progress()
                val toBlack = (p / 0.57f).coerceIn(0f, 1f)
                val coverAlpha = 1f - ((p - 0.57f) / 0.43f).coerceIn(0f, 1f)
                drawRect(lerp(SplashCerise, Color.Black, toBlack), alpha = coverAlpha)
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
                    val reveal = ((progress() - 0.30f) / 0.56f).coerceIn(0f, 1f)
                    alpha = 1f - reveal
                    translationY = -8.dp.toPx() * reveal
                }
        ) {
            Image(
                painter = painterResource(id = R.drawable.ic_swiffle_logo),
                contentDescription = null,
                modifier = Modifier.size(112.dp)
            )
            Spacer(Modifier.height(24.dp))
            Text(
                text = "Swiffle",
                color = MaroonIvoryText,
                fontSize = 42.sp,
                lineHeight = 50.sp,
                letterSpacing = (-0.4).sp,
                fontWeight = FontWeight.SemiBold,
                fontFamily = ClaudeSerif
            )
            // Reserve the same vertical space as the first onboarding header.
            Spacer(Modifier.height(8.dp))
            Text(
                text = "Speed, clarity, and intelligence in every page.",
                fontFamily = ClaudeSans,
                fontSize = 16.sp,
                lineHeight = 24.sp,
                color = Color.Transparent,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(horizontal = 24.dp)
            )
        }
    }
}
