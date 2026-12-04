package com.swiffle.app.ui.components

import android.animation.ValueAnimator
import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.swiffle.app.R
import kotlin.math.PI
import kotlin.math.sin

/** A real Swiffle mark and a gentle orbit for work already in progress. Adds no waiting time. */
@Composable
fun SwiffleBrandedLoadingIndicator(
    modifier: Modifier = Modifier,
    size: Dp = 36.dp,
    label: String? = "Loading",
    tint: Color = MaterialTheme.colorScheme.primary
) {
    val motion = rememberSwiffleAnimatorState()
    val phase = if (motion.value) {
        rememberInfiniteTransition(label = "swiffle_loading").animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(tween(2000, easing = LinearEasing)),
            label = "swiffle_loading_orbit"
        )
    } else null
    Box(
        modifier = modifier
            .size(size)
            .testTag("swiffle_branded_loading")
            .semantics {
                progressBarRangeInfo = ProgressBarRangeInfo.Indeterminate
                if (!label.isNullOrBlank()) contentDescription = label
            },
        contentAlignment = Alignment.Center
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val side = this.size.minDimension
            if (side <= 0f) return@Canvas
            val width = (side * .052f).coerceAtLeast(1f)
            val radius = ((side - width) * .5f - width * .35f).coerceAtLeast(0f)
            val diameter = radius * 2f
            val inset = Offset(center.x - radius, center.y - radius)
            val style = Stroke(width = width, cap = StrokeCap.Round)
            val angle = -90f + (phase?.value ?: 0f) * 360f
            drawCircle(tint.copy(alpha = .20f), radius = radius, style = style)
            drawArc(
                color = tint.copy(alpha = .42f),
                startAngle = angle - 24f,
                sweepAngle = 32f,
                useCenter = false,
                topLeft = inset,
                size = Size(diameter, diameter),
                style = style
            )
            drawArc(
                color = tint,
                startAngle = angle,
                sweepAngle = 70f,
                useCenter = false,
                topLeft = inset,
                size = Size(diameter, diameter),
                style = style
            )
        }
        Image(
            painter = painterResource(R.drawable.ic_swiffle_logo),
            contentDescription = null,
            modifier = Modifier.size(size * .60f).graphicsLayer {
                val pulse = phase?.value?.let { sin(it * 2 * PI).toFloat() } ?: 0f
                scaleX = 1f + .027f * pulse
                scaleY = scaleX
                alpha = 1f - .07f * (1f - pulse) * (if (phase == null) 0f else 1f)
            }
        )
    }
}

@Composable
private fun rememberSwiffleAnimatorState(): State<Boolean> {
    val resolver = LocalContext.current.contentResolver
    val enabled = remember(resolver) { mutableStateOf(ValueAnimator.areAnimatorsEnabled()) }
    DisposableEffect(resolver) {
        val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) {
                enabled.value = ValueAnimator.areAnimatorsEnabled()
            }
        }
        val registered = runCatching {
            resolver.registerContentObserver(
                Settings.Global.getUriFor(Settings.Global.ANIMATOR_DURATION_SCALE), false, observer
            )
        }.isSuccess
        onDispose {
            if (registered) resolver.unregisterContentObserver(observer)
        }
    }
    return enabled
}
