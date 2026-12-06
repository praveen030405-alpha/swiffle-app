package com.swiffle.app.ui.canvas

import android.animation.ValueAnimator
import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.swiffle.app.R
import com.swiffle.app.ai.SwiffleAiConfig
import com.swiffle.app.ai.SwiffleAiEngine
import com.swiffle.app.ai.client.SelectionWebEvidenceClient
import com.swiffle.app.ai.SwiffleAiTask
import com.swiffle.app.ai.SwiffleModelTier
import com.swiffle.app.theme.GoogleSans
import com.swiffle.app.theme.SwiffleMotion
import com.swiffle.app.theme.ThemeManager
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import com.swiffle.app.ai.SwiffleAiStreamEvent
import androidx.compose.runtime.snapshots.SnapshotStateList
import kotlin.math.PI
import kotlin.math.hypot
import kotlin.math.sin

private data class SelectionTurn(val id: Int = 0, val followUp: String? = null, val verify: Boolean = false)

internal fun showPdfSelectionReply(
    response: PdfSelectionAnswerState,
    closing: Boolean,
    tooLong: Boolean,
): Boolean = !response.thinking && !closing && !tooLong

/** Minimize the visible card without cancelling the current turn or clearing its draft. */
@Composable
internal fun PdfAskSwiffleCloud(
    request: PdfSelectionAsk,
    backdrop: PdfPillBackdrop?,
    minimized: Boolean,
    onMinimize: () -> Unit,
    onDockVisibilityChange: (Boolean) -> Unit,
    thinkingBottomInset: Dp,
    answerBottomInset: Dp,
    modifier: Modifier = Modifier,
    onRestore: () -> Unit = {},
    history: SnapshotStateList<PdfSelectionExchange> = remember { mutableStateListOf() },
    queryModel: ((PdfSelectionModelInput) -> Flow<SwiffleAiStreamEvent>)? = null,
    onOpenSource: (PdfAnswerSource) -> Unit = {}
) {
    val context = LocalContext.current
    val focusManager = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    val engine = remember(context) { SwiffleAiEngine(context.applicationContext) }
    val web = remember { SelectionWebEvidenceClient() }
    val uriHandler = LocalUriHandler.current
    var turn by remember(request) { mutableStateOf(SelectionTurn()) }
    val tooLong = request.excerpt.length > PdfSelectionAsk.MAX_EXCERPT_LENGTH
    val choosing = !tooLong && turn.followUp == null && request.asksBeforeSending
    var response by remember(request, turn.id) { mutableStateOf(PdfSelectionAnswerState(thinking = !choosing)) }
    var draft by remember(request) { mutableStateOf("") }
    var queryToApprove by remember(request) { mutableStateOf<String?>(null) }
    var provision by remember(request, turn.id) {
        mutableStateOf<com.swiffle.app.ai.client.ProvisionEvidence?>(null)
    }
    val definitionTurn = request.intent == PdfSelectionIntent.DEFINE && turn.followUp == null
    val evidence = remember(request, definitionTurn) {
        if (!definitionTurn && request.sourcePage > 0) mapOf(request.sourcePage to listOf(request.excerpt)) else emptyMap()
    }
    val priorHistory = remember(request, turn.id) { history.toList() }
    var showEarlier by remember(request, turn.id) { mutableStateOf(false) }
    fun recordAnswer(prompt: String, answer: String) {
        if (answer.isBlank()) return
        history.add(PdfSelectionExchange(boundedPdfReply(prompt), answer.take(1_600)))
        while (history.size > MAX_PDF_SELECTION_HISTORY) history.removeAt(0)
    }
    val appear = remember { MutableTransitionState(false) }
    LaunchedEffect(minimized) {
        if (minimized) {
            focusManager.clearFocus()
            keyboard?.hide()
            queryToApprove = null
        }
        appear.targetState = !minimized
    }
    LaunchedEffect(request, turn, engine) {
        if (choosing) return@LaunchedEffect
        if (tooLong) {
            response = PdfSelectionAnswerState(
                thinking = false,
                failure = "This selection is too long. Select one question or a shorter passage."
            )
            return@LaunchedEffect
        }
        val active = turn
        if (active.verify) {
            val key = SwiffleAiConfig.getGeminiApiKey(context).first()
            if (key.isBlank() || key.startsWith("AQ.")) {
                response = PdfSelectionAnswerState(thinking = false, failure =
                    "This check needs a Google Gemini API key with Search access. Set it in AI providers and retry, or work from the given rules.")
            } else {
                val result = web.verifyIndianProvision(active.followUp.orEmpty(), key)
                provision = result
                response = if (result == null) PdfSelectionAnswerState(thinking = false, failure =
                    "I couldn’t confirm an applicable rule from an official source. Check the jurisdiction and period, or work from the given rules.")
                else PdfSelectionAnswerState(text = result.answer, thinking = false).also {
                    recordAnswer(active.followUp.orEmpty(), result.answer)
                }
            }
            return@LaunchedEffect
        }
        if (active.followUp == null) {
            exactSelectedCalculation(request.excerpt)?.let { exact ->
                response = PdfSelectionAnswerState(text = exact, thinking = false)
                recordAnswer(request.displayPrompt, exact)
                return@LaunchedEffect
            }
        }
        val input = request.modelInput(active.followUp, priorHistory)
        collectPdfSelectionAnswer(
            queryModel?.invoke(input) ?: engine.query(
                userPrompt = input.prompt,
                documentContext = input.documentContext,
                task = SwiffleAiTask.AskQuestion,
                modelTier = if (request.intent == PdfSelectionIntent.SOLVE ||
                    active.followUp?.let { PdfSelectionAsk.from(it)?.intent == PdfSelectionIntent.SOLVE } == true
                ) SwiffleModelTier.ULTRA else SwiffleModelTier.FLASH,
                additionalSystemInstructions = if (evidence.isNotEmpty()) input.rules + "\n" + PDF_SOURCE_RULES else input.rules,
                allowUnconfiguredFallback = false,
                geminiDiscoveryBudgetMs = 1_500L
            ),
            publishAtReadableBoundaries = true,
        ) { state ->
            if (!state.thinking && !state.streaming && state.failure == null && state.text.isNotBlank()) {
                val clean = if (evidence.isNotEmpty()) parsePdfAnswerSources(state.text, evidence).answer else state.text
                recordAnswer(active.followUp ?: request.displayPrompt, clean)
            }
            response = state
        }
    }
    val parsed = remember(response.text, evidence, response.streaming, provision) {
        if (evidence.isEmpty() || provision != null) ParsedPdfAnswer(response.text, emptyList())
        else parsePdfAnswerSources(
            response.text,
            if (response.streaming) emptyMap() else evidence,
            preserveStreamingTail = response.streaming,
        )
    }
    val blocks = remember(parsed.answer, response.streaming, provision) {
        val answer = if (provision != null) parsed.answer else naturalSelectionWording(parsed.answer)
        pdfAnswerBlocks(answer.trimStart(), finished = !response.streaming, revealOpeningSentence = true)
    }
    val expanded = !response.thinking &&
        (blocks.isNotEmpty() || response.failure != null || !response.streaming)
    val updateDock by rememberUpdatedState(onDockVisibilityChange)
    LaunchedEffect(expanded, minimized) { updateDock(expanded || minimized) }

    val keyboardVisible = WindowInsets.ime.getBottom(LocalDensity.current) > 0
    val inset by animateDpAsState(
        targetValue = if (!expanded) thinkingBottomInset else if (keyboardVisible) 12.dp else answerBottomInset,
        animationSpec = tween(260, easing = SwiffleMotion.Standard),
        label = "pdf_reply_anchor"
    )
    val isDark = ThemeManager.isDarkThemeActive()
    val textPrimary = if (isDark) Color(0xFFFFF5F7) else Color(0xFF231A1D)
    val textMuted = if (isDark) Color(0xFFD9C7CE) else Color(0xFF503F48)
    val accent = if (isDark) Color(0xFFFFAEC7) else Color(0xFF971939)
    val glassRim = if (isDark) Color.White.copy(alpha = 0.17f) else Color(0xFFD6BBC4).copy(alpha = 0.68f)
    val rimAlpha by animateFloatAsState(
        targetValue = if (expanded) 0f else 1f,
        animationSpec = tween(155, easing = SwiffleMotion.Standard),
        label = "thinking_rim_fade"
    )
    val sampledBackdrop = if (backdrop != null) backdrop.cropBehind() else Modifier
    val glassFill = remember(backdrop, isDark) {
        if (isDark) {
            Brush.verticalGradient(
                0f to Color(0xFF08080A).copy(alpha = if (backdrop == null) 0.95f else 0.64f),
                0.55f to Color(0xFF0B090C).copy(alpha = if (backdrop == null) 0.96f else 0.78f),
                1f to Color(0xFF030304).copy(alpha = if (backdrop == null) 0.98f else 0.87f)
            )
        } else {
            Brush.verticalGradient(
                0f to Color.White.copy(alpha = if (backdrop == null) 0.98f else 0.80f),
                0.62f to Color(0xFFFFFDFE).copy(alpha = if (backdrop == null) 0.97f else 0.73f),
                1f to Color(0xFFFAF4F6).copy(alpha = if (backdrop == null) 0.98f else 0.84f)
            )
        }
    }
    val maxAnswerHeight = (LocalConfiguration.current.screenHeightDp *
        if (keyboardVisible) 0.17f else 0.29f).dp.coerceIn(54.dp, 245.dp)
    val shape = RoundedCornerShape(26.dp)
    val motionEnabled = rememberAskSwiffleMotionEnabled()
    val thinkingRim = if (!expanded || rimAlpha > 0f) {
        thinkingAuroraRim(rimAlpha, motionEnabled)
    } else Modifier
    val busy = response.thinking || response.streaming || minimized
    val auroraPhase = when {
        !expanded || minimized || response.failure != null -> PdfResponseAuroraPhase.Hidden
        response.streaming -> PdfResponseAuroraPhase.Streaming
        response.text.isNotBlank() -> PdfResponseAuroraPhase.Complete
        else -> PdfResponseAuroraPhase.Hidden
    }
    val auroraOpacity = rememberPdfResponseAuroraOpacity(turn.id, auroraPhase, motionEnabled)
    val hasAurora by remember(auroraOpacity) { derivedStateOf { auroraOpacity.value > 0f } }
    val responseAurora = if (hasAurora && auroraPhase != PdfResponseAuroraPhase.Hidden) {
        responseAuroraFill(isDark, motionEnabled, auroraOpacity)
    } else Modifier
    val showReply = showPdfSelectionReply(response, minimized, tooLong)
    val useGivenRules = "Solve the selected problem step by step using only the figures and rules provided. " +
        "State missing inputs. Do not present a rule as current or claim you checked the web."
    val onSend: () -> Unit = {
        val clean = draft.trim()
        if (!busy && !tooLong && clean.isNotEmpty()) {
            focusManager.clearFocus()
            keyboard?.hide()
            draft = ""
            if (PdfSelectionAsk.from(clean)?.requiresRuleCheck == true) {
                queryToApprove = clean.take(SelectionWebEvidenceClient.MAX_PROVISION_QUERY_CHARS)
            } else {
                turn = SelectionTurn(turn.id + 1, clean)
            }
        }
    }

    if (!minimized) queryToApprove?.let { approved ->
        AlertDialog(
            onDismissRequest = { queryToApprove = null },
            title = { Text("Check current Indian rules?") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Only the text below goes to Google Gemini Search. Remove any private details. Google may charge for this lookup.")
                    OutlinedTextField(
                        value = approved, onValueChange = {
                            queryToApprove = it.take(SelectionWebEvidenceClient.MAX_PROVISION_QUERY_CHARS)
                        },
                        label = { Text("Review the question") }, minLines = 2, maxLines = 5,
                        modifier = Modifier.fillMaxWidth().testTag("ask_swiffle_provision_query"),
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    queryToApprove = null
                    turn = SelectionTurn(turn.id + 1, approved.trim(), verify = true)
                }, enabled = approved.isNotBlank()) { Text("Check official sources") }
            },
            dismissButton = { TextButton(onClick = { queryToApprove = null }) { Text("Cancel") } },
        )
    }

    Box(modifier = modifier.fillMaxWidth().imePadding(), contentAlignment = Alignment.BottomCenter) {
        AnimatedVisibility(
            visibleState = appear,
            modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = inset),
            enter = fadeIn(tween(140)) + expandHorizontally(
                animationSpec = tween(235, easing = SwiffleMotion.EmphasizedDecelerate),
                expandFrom = Alignment.CenterHorizontally, initialWidth = { it / 5 }
            ),
            // Scale the actual rounded surface so the trailing corners never get squared off by clipping.
            exit = fadeOut(tween(175)) + scaleOut(
                targetScale = 0.24f,
                transformOrigin = TransformOrigin(1f, 1f),
                animationSpec = tween(200, easing = SwiffleMotion.Standard)
            ) + slideOutHorizontally(tween(200, easing = SwiffleMotion.Standard)) { it / 4 }
        ) {
            Column(
                modifier = Modifier.widthIn(max = 410.dp)
                    // Draw the rounded glass around the *animated* bounds, not the final child.
                    .clip(shape)
                    .then(sampledBackdrop)
                    .background(glassFill)
                    .then(responseAurora)
                    .border(1.dp, glassRim, shape)
                    .then(thinkingRim)
                    .animateContentSize(
                        animationSpec = tween(300, easing = SwiffleMotion.Standard),
                        alignment = Alignment.BottomCenter
                    )
                    .then(if (expanded) Modifier.fillMaxWidth() else Modifier)
                    .testTag("ask_swiffle_cloud")
                    .padding(start = if (expanded) 14.dp else 17.dp, end = if (expanded) 8.dp else 4.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (expanded) {
                        Text(
                            (turn.followUp ?: if (choosing) request.selectionPreview else request.displayPrompt),
                            color = textMuted, fontFamily = GoogleSans,
                            fontSize = 12.sp, maxLines = 2, overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                    } else {
                        SwiffleThinkingWave(isDark = isDark, motionEnabled = motionEnabled)
                        Spacer(Modifier.width(8.dp))
                        Text(
                            "Swiffle AI is thinking", color = textPrimary, fontFamily = GoogleSans,
                            fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1,
                            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }
                        )
                    }
                    IconButton(
                        onClick = { onMinimize() },
                        enabled = !minimized,
                        modifier = Modifier.size(48.dp).testTag("ask_swiffle_close")
                    ) {
                        Icon(Icons.Filled.Close, contentDescription = "Minimize Swiffle AI",
                            tint = textMuted, modifier = Modifier.size(18.dp))
                    }
                }
                if (expanded) {
                    Column(Modifier.padding(end = 6.dp, bottom = 10.dp).testTag("ask_swiffle_answer")) {
                        if (choosing) {
                            Text(
                                if (request.requiresRuleCheck)
                                    "This problem may depend on a current rule. Check official Indian sources or use the rules given in the question."
                                else "What would you like to do with this text?",
                                color = textPrimary, fontFamily = GoogleSans, fontSize = 14.sp,
                                modifier = Modifier.testTag("ask_swiffle_choose_action"),
                            )
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                if (request.requiresRuleCheck) {
                                    TextButton(onClick = {
                                        queryToApprove = request.excerpt.take(SelectionWebEvidenceClient.MAX_PROVISION_QUERY_CHARS)
                                    }) { Text("Check current rules", color = accent) }
                                    TextButton(onClick = { turn = SelectionTurn(turn.id + 1, useGivenRules) }) {
                                        Text("Use given rules", color = accent)
                                    }
                                } else {
                                    TextButton(onClick = {
                                        turn = SelectionTurn(turn.id + 1, "Explain the selected text in plain language.")
                                    }) { Text("Explain", color = accent) }
                                    TextButton(onClick = {
                                        turn = SelectionTurn(turn.id + 1, "Summarize the selected text without adding facts.")
                                    }) { Text("Summarize", color = accent) }
                                }
                            }
                        }
                        if (blocks.isNotEmpty() || response.failure != null) {
                            key(turn.id) {
                                Column(Modifier.heightIn(max = maxAnswerHeight).verticalScroll(rememberScrollState())) {
                                    if (blocks.isNotEmpty()) {
                                        if (definitionTurn) {
                                            Text(request.selectionPreview, color = textPrimary, fontFamily = GoogleSans,
                                                fontWeight = FontWeight.Bold, fontSize = 16.sp,
                                                modifier = Modifier.padding(bottom = 8.dp).testTag("ask_swiffle_definition_term"))
                                        }
                                        PdfAnswerBlockContent(blocks, isDark, textPrimary, accent)
                                    }
                                    provision?.let { grounded ->
                                        Text("Checked on ${grounded.checkedOn}. An AI answer can still misapply a rule.",
                                            color = textMuted, fontFamily = GoogleSans, fontSize = 12.sp)
                                        grounded.sources.forEach { source ->
                                            TextButton(onClick = { runCatching { uriHandler.openUri(source.url) } }) {
                                                Text(source.title, color = accent)
                                            }
                                        }
                                        ProvisionSearchSuggestions(grounded.searchSuggestionsHtml)
                                    }
                                    if (parsed.sources.isNotEmpty() && !response.streaming && response.failure == null) {
                                        PdfSourceLinks(parsed.sources) { source ->
                                            onMinimize()
                                            onOpenSource(source)
                                        }
                                    }
                                    if (priorHistory.isNotEmpty() && !response.thinking && !response.streaming) {
                                        TextButton(onClick = { showEarlier = !showEarlier }) {
                                            Text(if (showEarlier) "Hide earlier messages" else "Earlier in this chat", color = accent)
                                        }
                                        if (showEarlier) priorHistory.asReversed().forEach { previous ->
                                            Text(previous.question, fontFamily = GoogleSans, fontWeight = FontWeight.Bold,
                                                color = textPrimary, fontSize = 13.sp, modifier = Modifier.padding(top = 8.dp))
                                            PdfAnswerBlockContent(
                                                pdfAnswerBlocks(previous.answer, finished = true),
                                                isDark, textPrimary, accent,
                                            )
                                        }
                                    }
                                    response.failure?.let { notice ->
                                        Text(notice, color = textPrimary, fontFamily = GoogleSans,
                                            fontSize = 14.sp, lineHeight = 20.sp,
                                            modifier = Modifier.padding(vertical = 5.dp)
                                                .semantics { liveRegion = LiveRegionMode.Polite })
                                    }
                                }
                            }
                        }
                        when {
                            response.failure != null && !tooLong -> Row {
                                TextButton(onClick = {
                                    if (turn.verify) queryToApprove = turn.followUp
                                    else turn = turn.copy(id = turn.id + 1)
                                }) { Text("Retry", color = accent) }
                                if (turn.verify) {
                                    TextButton(onClick = {
                                        turn = SelectionTurn(turn.id + 1, useGivenRules)
                                    }) { Text("Use given rules", color = accent) }
                                }
                            }
                            else -> Spacer(Modifier.height(6.dp))
                        }
                        if (showReply) {
                            ReplySwifflePill(
                                draft = draft,
                                onDraftChange = { draft = boundedPdfReply(it) },
                                sendEnabled = !busy && draft.isNotBlank(),
                                onSend = onSend,
                                isDark = isDark,
                                textPrimary = textPrimary,
                                textMuted = textMuted,
                                accent = accent
                            )
                        }
                    }
                }
            }
        }
        AnimatedVisibility(
            visible = minimized && appear.isIdle && !appear.currentState,
            modifier = Modifier.align(Alignment.BottomEnd).padding(bottom = answerBottomInset, end = 6.dp),
            enter = fadeIn(tween(160)) + scaleIn(tween(200), initialScale = 0.5f) +
                slideInHorizontally(tween(200, easing = SwiffleMotion.Standard)) { it / 3 },
            exit = fadeOut(tween(110)),
        ) {
            Surface(
                onClick = onRestore,
                modifier = Modifier.size(52.dp).testTag("ask_swiffle_resume"),
                shape = CircleShape,
                color = if (isDark) Color(0xFF18161B) else Color(0xFFFFF8FA),
                border = androidx.compose.foundation.BorderStroke(1.dp, glassRim),
                shadowElevation = 5.dp,
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(painterResource(R.drawable.ic_swiffle_selection_logo),
                        contentDescription = "Resume Swiffle AI chat", tint = accent, modifier = Modifier.size(27.dp))
                    Box(Modifier.align(Alignment.BottomEnd).padding(7.dp).size(10.dp)
                        .background(Color(0xFF20CC71), CircleShape)
                        .border(1.dp, if (isDark) Color(0xFF18161B) else Color.White, CircleShape))
                }
            }
        }
    }
}

/** A moving gradient inside an even-odd one-pixel ring, never over the text. */
@Composable
private fun thinkingAuroraRim(alpha: Float, motionEnabled: Boolean): Modifier {
    val rotation = if (motionEnabled) {
        rememberInfiniteTransition(label = "thinking_aurora").animateFloat(
            initialValue = 0f,
            targetValue = 360f,
            animationSpec = infiniteRepeatable(tween(2900, easing = LinearEasing)),
            label = "aurora_phase"
        )
    } else null
    return Modifier.drawWithCache {
        val stroke = 1.dp.toPx()
        val radius = minOf(26.dp.toPx(), size.minDimension / 2f)
        val outline = Path().apply {
            fillType = PathFillType.EvenOdd
            addRoundRect(RoundRect(0f, 0f, size.width, size.height, CornerRadius(radius)))
            if (size.width > stroke * 2 && size.height > stroke * 2) {
                addRoundRect(RoundRect(
                    stroke, stroke, size.width - stroke, size.height - stroke,
                    CornerRadius((radius - stroke).coerceAtLeast(0f))
                ))
            }
        }
        val aurora = Brush.sweepGradient(
            colors = listOf(Color.Transparent, Color(0xFFF75276), Color(0xFFFFB397),
                Color(0xFFF39AE4), Color.Transparent),
            center = Offset(size.width / 2f, size.height / 2f)
        )
        val fieldRadius = hypot(size.width, size.height) / 2f + stroke
        onDrawWithContent {
            drawContent()
            if (alpha > 0f) {
                clipPath(outline) {
                    rotate(rotation?.value ?: 0f) { drawCircle(aurora, radius = fieldRadius, alpha = alpha * 0.88f) }
                }
            }
        }
    }
}

private const val ReplyAuroraHoldMillis = 5_000
private const val ReplyAuroraFadeMillis = 5_000

internal enum class PdfResponseAuroraPhase { Hidden, Streaming, Complete }

/** Fresh opacity per reply. Dismissal or a new turn cancels the previous afterglow. */
@Composable
internal fun rememberPdfResponseAuroraOpacity(
    turnId: Int,
    phase: PdfResponseAuroraPhase,
    motionEnabled: Boolean,
): State<Float> {
    val opacity = remember(turnId) { Animatable(0f) }
    LaunchedEffect(opacity, phase, motionEnabled) {
        when (phase) {
            PdfResponseAuroraPhase.Hidden -> opacity.snapTo(0f)
            PdfResponseAuroraPhase.Streaming -> opacity.snapTo(1f)
            PdfResponseAuroraPhase.Complete -> if (motionEnabled) {
                opacity.snapTo(1f)
                opacity.animateTo(0f, tween(
                    durationMillis = ReplyAuroraFadeMillis,
                    delayMillis = ReplyAuroraHoldMillis,
                    easing = SwiffleMotion.Standard,
                ))
            } else {
                // No post-answer decorative motion when system animations are disabled.
                opacity.snapTo(0f)
            }
        }
    }
    return opacity.asState()
}

/** Soft bands travel inside the glass and are always drawn underneath the answer. */
@Composable
private fun responseAuroraFill(isDark: Boolean, motionEnabled: Boolean, opacity: State<Float>): Modifier {
    val phase = if (motionEnabled) {
        rememberInfiniteTransition(label = "ask_response_aurora").animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(tween(4200, easing = LinearEasing)),
            label = "response_aurora_phase"
        )
    } else null
    return Modifier.drawWithCache {
        if (size.minDimension <= 0f) return@drawWithCache onDrawBehind {}
        val span = size.width
        val depth = size.height
        val intensity = if (isDark) 0.19f else 0.24f
        val radius = maxOf(span * 0.57f, depth * 0.70f)
        val glow = Brush.radialGradient(
            0f to Color(0xFFFF5E9D).copy(alpha = intensity),
            0.42f to Color(0xFF9B72F6).copy(alpha = intensity * 0.79f),
            0.72f to Color(0xFF3BC9DB).copy(alpha = intensity * 0.58f),
            1f to Color.Transparent,
            center = Offset.Zero,
            radius = radius
        )
        val reflectedRadius = radius * 0.88f
        val reflection = Brush.radialGradient(
            0f to Color(0xFF52DDB8).copy(alpha = intensity * 0.64f),
            0.46f to Color(0xFF597DF3).copy(alpha = intensity * 0.43f),
            1f to Color.Transparent,
            center = Offset.Zero,
            radius = reflectedRadius
        )
        onDrawBehind {
            // Read animation state only during drawing; answer text does not recompose per frame.
            val alpha = opacity.value
            if (alpha <= 0f) return@onDrawBehind
            val angle = (phase?.value ?: 0.24f) * 2f * PI
            val wave = sin(angle).toFloat()
            val drift = sin(angle + PI / 2).toFloat()
            translate(left = span * (0.34f + 0.26f * wave), top = depth * (0.10f + 0.22f * drift)) {
                drawCircle(glow, radius = radius, center = Offset.Zero, alpha = alpha)
            }
            translate(left = span * (0.76f - 0.27f * wave), top = depth * (0.85f - 0.18f * drift)) {
                drawCircle(reflection, radius = reflectedRadius, center = Offset.Zero, alpha = alpha)
            }
        }
    }
}

@Composable
private fun rememberAskSwiffleMotionEnabled(): Boolean {
    val resolver = LocalContext.current.contentResolver
    var enabled by remember(resolver) { mutableStateOf(ValueAnimator.areAnimatorsEnabled()) }
    DisposableEffect(resolver) {
        val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) {
                enabled = ValueAnimator.areAnimatorsEnabled()
            }
        }
        val registered = runCatching {
            resolver.registerContentObserver(
                Settings.Global.getUriFor(Settings.Global.ANIMATOR_DURATION_SCALE), false, observer
            )
        }.isSuccess
        enabled = ValueAnimator.areAnimatorsEnabled()
        onDispose { if (registered) resolver.unregisterContentObserver(observer) }
    }
    return enabled
}

@Composable
private fun ReplySwifflePill(
    draft: String,
    onDraftChange: (String) -> Unit,
    sendEnabled: Boolean,
    onSend: () -> Unit,
    isDark: Boolean,
    textPrimary: Color,
    textMuted: Color,
    accent: Color
) {
    val tint = if (isDark) Color.White.copy(alpha = 0.08f) else Color(0xFFA21E47).copy(alpha = 0.055f)
    Row(
        modifier = Modifier.fillMaxWidth().clip(CircleShape).background(tint)
            .border(1.dp, textMuted.copy(alpha = 0.24f), CircleShape),
        verticalAlignment = Alignment.CenterVertically
    ) {
        BasicTextField(
            value = draft,
            onValueChange = onDraftChange,
            singleLine = true,
            textStyle = TextStyle(color = textPrimary, fontSize = 14.sp, fontFamily = GoogleSans),
            cursorBrush = SolidColor(accent),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
            keyboardActions = KeyboardActions(onSend = { if (sendEnabled) onSend() }),
            modifier = Modifier.weight(1f).padding(start = 15.dp)
                .semantics { contentDescription = "Reply Swiffle" }.testTag("swiffle_reply_input"),
            decorationBox = { inner ->
                Box(contentAlignment = Alignment.CenterStart) {
                    if (draft.isEmpty()) Text("Reply Swiffle", color = textMuted, fontFamily = GoogleSans, fontSize = 14.sp)
                    inner()
                }
            }
        )
        IconButton(
            onClick = onSend,
            enabled = sendEnabled,
            modifier = Modifier.size(48.dp).testTag("swiffle_reply_send")
        ) {
            Box(
                Modifier.size(32.dp).clip(CircleShape)
                    .background(if (sendEnabled) accent else Color.Transparent),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    Icons.AutoMirrored.Filled.Send,
                    contentDescription = "Send reply",
                    tint = if (!sendEnabled) textMuted.copy(alpha = 0.66f)
                        else if (isDark) Color(0xFF421223) else Color.White,
                    modifier = Modifier.size(17.dp)
                )
            }
        }
    }
}

/** Draw the phase in the canvas, not in composition, so only the three dots redraw per frame. */
@Composable
private fun SwiffleThinkingWave(isDark: Boolean, motionEnabled: Boolean) {
    val colors = remember(isDark) {
        if (isDark) listOf(Color(0xFFFFAEC7), Color(0xFFFF759D), Color(0xFFF35B82))
        else listOf(Color(0xFF941635), Color(0xFFBC2350), Color(0xFFC8295A))
    }
    val phase = if (motionEnabled) {
        rememberInfiniteTransition(label = "swiffle_thinking_wave").animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(tween(980, easing = LinearEasing), RepeatMode.Restart),
            label = "wave_phase"
        )
    } else null
    Canvas(Modifier.size(width = 25.dp, height = 15.dp).testTag("ask_swiffle_thinking_wave")) {
        val now = phase?.value ?: 0f
        val radius = 2.25.dp.toPx()
        val pitch = 8.dp.toPx()
        for (index in 0..2) {
            val offsetPhase = (now - index * 0.13f + 1f) % 1f
            val wave = if (phase != null && offsetPhase < 0.55f) {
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
