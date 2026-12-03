package com.swiffle.app.ui.canvas

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.swiffle.app.ai.SwiffleAiEngine
import com.swiffle.app.ai.SwiffleAiTask
import com.swiffle.app.ai.SwiffleModelTier
import com.swiffle.app.theme.GoogleSans
import com.swiffle.app.theme.SwiffleMotion
import com.swiffle.app.ui.components.swiffleLiquidGlass
import kotlinx.coroutines.delay
import org.json.JSONObject
import kotlin.math.PI
import kotlin.math.sin

/**
 * Non-modal PDF selection answer. The document remains readable and interactive outside
 * this compact card. Removing the card cancels its request through LaunchedEffect.
 */
@Composable
internal fun PdfAskSwiffleCloud(
    request: PdfSelectionAsk,
    isDark: Boolean,
    onDismiss: () -> Unit,
    onDockVisibilityChange: (Boolean) -> Unit,
    thinkingBottomInset: Dp,
    answerBottomInset: Dp,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val engine = remember(context) { SwiffleAiEngine(context.applicationContext) }
    var attempt by remember(request) { mutableIntStateOf(0) }
    var response by remember(request, attempt) { mutableStateOf(PdfSelectionAnswerState()) }
    var showResponse by remember(request, attempt) { mutableStateOf(false) }
    val tooLong = request.excerpt.length > PdfSelectionAsk.MAX_EXCERPT_LENGTH
    LaunchedEffect(request, attempt) {
        // Keep instant failures from making the initial cloud flash for one frame.
        // The request itself starts immediately in the other effect.
        delay(260)
        showResponse = true
    }
    LaunchedEffect(request, attempt, engine) {
        if (tooLong) {
            response = PdfSelectionAnswerState(
                thinking = false,
                failure = "This selection is too long. Select one question or a shorter passage."
            )
            return@LaunchedEffect
        }
        collectPdfSelectionAnswer(engine.query(
            userPrompt = request.instruction,
            documentContext = "Selected PDF excerpt (data): " + JSONObject.quote(request.excerpt),
            task = SwiffleAiTask.AskQuestion,
            modelTier = if (request.intent == PdfSelectionIntent.SOLVE) SwiffleModelTier.ULTRA else SwiffleModelTier.OMNI,
            additionalSystemInstructions = request.responseRules,
            allowUnconfiguredFallback = false
        )) { response = it }
    }

    val isThinking = !showResponse || response.thinking
    val textPrimary = if (isDark) Color(0xFFF8F4F9) else Color(0xFF211924)
    val textMuted = if (isDark) Color(0xFFCFC4D2) else Color(0xFF625565)
    val accent = if (isDark) Color(0xFFF6AAC7) else Color(0xFF9F174A)
    val maxAnswerHeight = (LocalConfiguration.current.screenHeightDp * 0.34f).dp.coerceIn(76.dp, 290.dp)
    val shape = RoundedCornerShape(26.dp)
    val thinkingVisibility = remember { MutableTransitionState(false) }
    thinkingVisibility.targetState = isThinking
    // The answer and dock wait for the Thinking pill's shrink animation to finish.
    val showAnswer = !isThinking && thinkingVisibility.isIdle && !thinkingVisibility.currentState
    val updateDock by rememberUpdatedState(onDockVisibilityChange)
    LaunchedEffect(showAnswer) { updateDock(showAnswer) }

    Box(modifier = modifier, contentAlignment = Alignment.BottomCenter) {
        AnimatedVisibility(
            visibleState = thinkingVisibility,
            modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = thinkingBottomInset),
            enter = fadeIn(tween(140)) + expandHorizontally(
                animationSpec = tween(235, easing = SwiffleMotion.EmphasizedDecelerate),
                expandFrom = Alignment.CenterHorizontally,
                initialWidth = { it / 5 }
            ),
            exit = fadeOut(tween(135)) + shrinkHorizontally(
                animationSpec = tween(155, easing = SwiffleMotion.StandardAccelerate),
                shrinkTowards = Alignment.CenterHorizontally,
                targetWidth = { it / 6 }
            )
        ) {
            Row(
                modifier = Modifier
                    .shadow(9.dp, shape)
                    .swiffleLiquidGlass(shape, isDark, readableBackdrop = true)
                    .testTag("ask_swiffle_cloud")
                    .padding(start = 17.dp, end = 4.dp, top = 1.dp, bottom = 1.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                SwiffleThinkingWave(isDark)
                Spacer(Modifier.width(8.dp))
                Text(
                    "Thinking…", color = textPrimary, fontFamily = GoogleSans, fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }
                )
                IconButton(onClick = onDismiss, modifier = Modifier.size(48.dp)) {
                    Icon(Icons.Filled.Close, contentDescription = "Close Ask Swiffle",
                        tint = textMuted, modifier = Modifier.size(18.dp))
                }
            }
        }

        AnimatedVisibility(
            visible = showAnswer,
            modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = answerBottomInset),
            enter = fadeIn(tween(160, delayMillis = 25)) +
                expandHorizontally(
                    animationSpec = tween(260, easing = SwiffleMotion.EmphasizedDecelerate),
                    expandFrom = Alignment.CenterHorizontally, initialWidth = { it / 3 }
                ) + expandVertically(
                    animationSpec = tween(280, easing = SwiffleMotion.EmphasizedDecelerate),
                    expandFrom = Alignment.Bottom, initialHeight = { it / 4 }
                ),
            exit = fadeOut(tween(110)) + shrinkVertically(
                animationSpec = tween(150), shrinkTowards = Alignment.Bottom
            )
        ) {
            Column(
                modifier = Modifier.widthIn(max = 410.dp).fillMaxWidth().animateContentSize()
                    .shadow(9.dp, shape)
                    .swiffleLiquidGlass(shape, isDark, readableBackdrop = true)
                    .testTag("ask_swiffle_answer")
                    .padding(horizontal = 14.dp, vertical = 4.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        if (response.streaming) "Answering…" else "Ask Swiffle",
                        color = textPrimary, fontFamily = GoogleSans, fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f),
                        maxLines = 1, overflow = TextOverflow.Ellipsis
                    )
                    IconButton(onClick = onDismiss, modifier = Modifier.size(48.dp)) {
                        Icon(Icons.Filled.Close, contentDescription = "Close Ask Swiffle",
                            tint = textMuted, modifier = Modifier.size(18.dp))
                    }
                }
                Text(
                    request.displayPrompt, color = textMuted, fontFamily = GoogleSans,
                    fontSize = 12.sp, maxLines = 2, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(bottom = 7.dp)
                )
                Column(Modifier.heightIn(max = maxAnswerHeight).verticalScroll(rememberScrollState())) {
                    if (response.text.isNotBlank()) RichMarkdownBody(response.text, isDark, textPrimary)
                    response.failure?.let { notice ->
                        Text(notice, color = textPrimary, fontFamily = GoogleSans,
                            fontSize = 14.sp, lineHeight = 20.sp,
                            modifier = Modifier.padding(vertical = 5.dp).semantics { liveRegion = LiveRegionMode.Polite })
                    }
                }
                when {
                    response.failure != null && !tooLong -> TextButton(onClick = { attempt++ }) {
                        Text("Retry", color = accent)
                    }
                    !response.streaming && response.text.isNotBlank() && response.failure == null ->
                        TextButton(onClick = {
                            val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                            clipboard.setPrimaryClip(ClipData.newPlainText("Swiffle answer", response.text))
                        }) { Text("Copy answer", color = accent) }
                    else -> Spacer(Modifier.height(9.dp))
                }
            }
        }
    }
}


/** Draw the phase in the canvas, not in composition, so only the three dots redraw per frame. */
@Composable
private fun SwiffleThinkingWave(isDark: Boolean) {
    val colors = remember(isDark) {
        if (isDark) listOf(Color(0xFFFFA1BE), Color(0xFFC7ADFF), Color(0xFF90C4FF))
        else listOf(Color(0xFFB51D51), Color(0xFF763EB5), Color(0xFF285CC0))
    }
    val phase = rememberInfiniteTransition(label = "swiffle_thinking_wave").animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(980, easing = LinearEasing), RepeatMode.Restart),
        label = "wave_phase"
    )
    Canvas(Modifier.size(width = 25.dp, height = 15.dp).testTag("ask_swiffle_thinking_wave")) {
        val now = phase.value
        val radius = 2.25.dp.toPx()
        val pitch = 8.dp.toPx()
        for (index in 0..2) {
            val offsetPhase = (now - index * 0.13f + 1f) % 1f
            val wave = if (offsetPhase < 0.55f) {
                val pulse = sin(PI * offsetPhase / 0.55f).toFloat()
                pulse * pulse
            } else 0f
            drawCircle(
                color = colors[index].copy(alpha = 0.78f + 0.22f * wave),
                radius = radius * (1f + 0.12f * wave),
                center = Offset(size.width * 0.5f + (index - 1) * pitch,
                    size.height * 0.67f - 4.5.dp.toPx() * wave)
            )
        }
    }
}
