package com.swiffle.app.ui.canvas

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.swiffle.app.theme.GoogleSans
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import android.os.SystemClock
import kotlinx.coroutines.delay
import kotlin.math.abs

@Composable
internal fun PdfSearchOverlay(
    visible: Boolean,
    documentKey: Any?,
    currentPage: Int,
    pageCount: Int,
    isDark: Boolean,
    onClose: () -> Unit,
    currentMatchIndex: Int,
    onNavigateToMatch: (matchIndex: Int) -> Unit,
    onMatchesUpdated: (List<PdfFindMatch>) -> Unit,
    modifier: Modifier = Modifier,
    openSearch: () -> PdfFindSource?,
) {
    val haptic = LocalHapticFeedback.current
    val keyboardController = LocalSoftwareKeyboardController.current
    val focusRequester = remember { FocusRequester() }

    var searchQuery by remember { mutableStateOf("") }
    var isSearching by remember { mutableStateOf(false) }
    var searchMatchesList by remember { mutableStateOf<List<PdfFindMatch>>(emptyList()) }
    var searchUnavailable by remember { mutableStateOf(false) }

    val accentRed = ReaderChromeColors.foreground(isDark)
    val pillText = if (isDark) Color.White else Color.Black

    val publishResults by rememberUpdatedState(onMatchesUpdated)
    val navigate by rememberUpdatedState(onNavigateToMatch)
    val openSource by rememberUpdatedState(openSearch)
    val query = searchQuery.trim()

    fun step(delta: Int): Boolean {
        val count = searchMatchesList.size
        if (count <= 1) return false
        keyboardController?.hide()
        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        val active = currentMatchIndex.coerceIn(0, count - 1)
        navigate((active + count + delta) % count)
        return true
    }

    LaunchedEffect(visible) {
        if (visible) focusRequester.requestFocus() else searchQuery = ""
    }

    // Scope a separate descriptor to each debounced search; nothing can publish
    // after the query, document, password, or search visibility changes.
    LaunchedEffect(query, visible, documentKey, pageCount) {
        searchMatchesList = emptyList()
        publishResults(emptyList())
        searchUnavailable = false
        isSearching = visible && query.isNotEmpty() && documentKey != null && pageCount > 0
        if (!isSearching) return@LaunchedEffect
        delay(130)

        val startPage = currentPage.coerceIn(1, pageCount)
        withContext(Dispatchers.IO) {
            val matches = mutableListOf<PdfFindMatch>()
            var publishedCount = 0
            var lastPublish = 0L
            var searchedPages = 0
            try {
                openSource()?.use { source ->
                    for (offset in 0 until pageCount) {
                        if (!isActive || matches.size >= 10_000) break
                        val page = ((startPage - 1L + offset) % pageCount).toInt() + 1
                        val found = try {
                            source.find(page, query).also { searchedPages++ }
                        } catch (cancelled: kotlinx.coroutines.CancellationException) {
                            throw cancelled
                        } catch (_: Exception) { emptyList() }
                        matches += found.take(10_000 - matches.size)
                        if (matches.size > publishedCount &&
                            (publishedCount == 0 || SystemClock.uptimeMillis() - lastPublish >= 64L)
                        ) {
                            val firstBatch = publishedCount == 0
                            val batch = matches.toList()
                            withContext(Dispatchers.Main) {
                                searchMatchesList = batch
                                publishResults(batch)
                                if (firstBatch) navigate(0)
                            }
                            publishedCount = batch.size
                            lastPublish = SystemClock.uptimeMillis()
                        }
                    }
                }
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (_: Exception) { /* Keep any results already found. */ }
            withContext(Dispatchers.Main) {
                if (matches.size > publishedCount) {
                    val batch = matches.toList()
                    searchMatchesList = batch
                    publishResults(batch)
                }
                searchUnavailable = searchedPages == 0
                isSearching = false
            }
        }
    }

    AnimatedVisibility(
        visible = visible,
        enter = fadeIn() + slideInVertically(initialOffsetY = { -it / 2 }),
        exit = fadeOut() + slideOutVertically(targetOffsetY = { -it / 2 }),
        modifier = modifier
    ) {
        val density = LocalDensity.current
        val config = androidx.compose.ui.platform.LocalConfiguration.current
        val isLandscape = config.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE

        val statusBarTop: Dp = with(density) { WindowInsets.statusBars.asPaddingValues().calculateTopPadding() }
        val cutoutStart: Dp = with(density) { WindowInsets.displayCutout.asPaddingValues().calculateStartPadding(LayoutDirection.Ltr) }
        val cutoutEnd: Dp = with(density) { WindowInsets.displayCutout.asPaddingValues().calculateEndPadding(LayoutDirection.Ltr) }

        val effectiveTopPadding: Dp = if (isLandscape) {
            if (statusBarTop > 0.dp) statusBarTop + 4.dp else 8.dp
        } else {
            if (statusBarTop > 0.dp) statusBarTop + 8.dp else 12.dp
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = effectiveTopPadding, start = 8.dp + cutoutStart, end = 8.dp + cutoutEnd),
            contentAlignment = Alignment.Center
        ) {
            Row(
                modifier = Modifier
                    .widthIn(max = 560.dp)
                    .fillMaxWidth()
                    .onPreviewKeyEvent { event ->
                        if (event.type != KeyEventType.KeyUp) false
                        else when (event.key) {
                            Key.F3 -> step(if (event.isShiftPressed) -1 else 1)
                            Key.Escape -> {
                                keyboardController?.hide()
                                onClose()
                                true
                            }
                            else -> false
                        }
                    }
                    .clip(RoundedCornerShape(23.dp))
                    .background(if (isDark) Color(0xFF141414) else Color(0xFFFFFFFF))
                    .border(
                        1.dp,
                        if (isDark) Color(0x33FFFFFF) else Color(0x18000000),
                        RoundedCornerShape(23.dp)
                    )
                    .padding(
                        horizontal = 6.dp,
                        vertical = if (isLandscape) 5.dp else 6.dp
                    ),
                verticalAlignment = Alignment.CenterVertically
            ) {
                // Back / Close Search Button
                val backInteraction = remember { MutableInteractionSource() }
                val backPressed by backInteraction.collectIsPressedAsState()
                val backScale by animateFloatAsState(
                    if (backPressed) 0.85f else 1f,
                    animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy),
                    label = "searchBackScale"
                )
                Box(
                    modifier = Modifier
                        .graphicsLayer { scaleX = backScale; scaleY = backScale }
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(if (isDark) Color.White.copy(0.05f) else Color.Black.copy(0.03f))
                        .clickable(interactionSource = backInteraction, indication = null) {
                            keyboardController?.hide()
                            onClose()
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = "Close find",
                        tint = if (isDark) Color.White else Color.Black,
                        modifier = Modifier.size(22.dp)
                    )
                }

                Spacer(modifier = Modifier.width(8.dp))

                // Text Field Input
                BasicTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    modifier = Modifier
                        .weight(1f)
                        .focusRequester(focusRequester)
                        .testTag("pdf_search_input"),
                    textStyle = androidx.compose.ui.text.TextStyle(
                        color = pillText,
                        fontSize = 16.sp,
                        fontFamily = GoogleSans
                    ),
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = {
                        keyboardController?.hide()
                        if (searchMatchesList.isNotEmpty()) navigate(currentMatchIndex.coerceIn(searchMatchesList.indices))
                    }),
                    decorationBox = { innerTextField ->
                        Box(contentAlignment = Alignment.CenterStart) {
                            if (searchQuery.isEmpty()) {
                                Text(
                                    "Find in PDF",
                                    color = Color.Gray,
                                    fontSize = 16.sp,
                                    fontFamily = GoogleSans
                                )
                            }
                            innerTextField()
                        }
                    }
                )

                if (searchQuery.isNotEmpty()) {
                    androidx.compose.material3.IconButton(
                        onClick = {
                            searchQuery = ""
                            searchMatchesList = emptyList()
                            publishResults(emptyList())
                            focusRequester.requestFocus()
                            keyboardController?.show()
                        },
                        modifier = Modifier.size(44.dp).testTag("pdf_search_clear"),
                    ) {
                        Icon(Icons.Filled.Clear, "Clear search", Modifier.size(18.dp), tint = pillText)
                    }
                }
                if (query.isNotEmpty()) {
                    val countSemantics = Modifier.testTag("pdf_search_count").semantics {
                        if (!isSearching) liveRegion = LiveRegionMode.Polite
                    }
                    when {
                        searchMatchesList.isNotEmpty() -> {
                            val count = searchMatchesList.size
                            val active = currentMatchIndex.coerceIn(0, count - 1)
                            Text(
                                "${active + 1} of $count${if (isSearching || count >= 10_000) "+" else ""}",
                                color = accentRed,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Bold,
                                fontFamily = GoogleSans,
                                modifier = countSemantics,
                            )
                            androidx.compose.material3.IconButton(
                                onClick = { step(-1) },
                                modifier = Modifier.size(44.dp).testTag("pdf_search_previous"),
                                enabled = count > 1,
                            ) {
                                Icon(Icons.Filled.KeyboardArrowUp, "Previous match", tint = accentRed)
                            }
                            androidx.compose.material3.IconButton(
                                onClick = { step(1) },
                                modifier = Modifier.size(44.dp).testTag("pdf_search_next"),
                                enabled = count > 1,
                            ) {
                                Icon(Icons.Filled.KeyboardArrowDown, "Next match", tint = accentRed)
                            }
                        }
                        isSearching -> com.swiffle.app.ui.components.StockMaterialLoadingIndicator(
                            size = 20.dp, strokeWidth = 2.5.dp, useGoogleColors = true
                        )
                        else -> Text(
                            if (searchUnavailable || documentKey == null) "Text search unavailable" else "No matches",
                            color = Color.Gray, fontSize = 13.sp, fontFamily = GoogleSans,
                            modifier = countSemantics,
                        )
                    }
                }
            }
        }
    }
}

/**
 * Vertical Document Heatmap Strip on right edge showing search match distribution
 */
@Composable
internal fun SearchHeatmapStrip(
    matches: List<PdfFindMatch>,
    pageCount: Int,
    activePage: Int?,
    onPageSelected: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (matches.isEmpty() || pageCount <= 0) return

    val pages = remember(matches) { matches.map { it.page }.distinct().sorted().toIntArray() }
    val latestTap by rememberUpdatedState(onPageSelected)
    val configuration = androidx.compose.ui.platform.LocalConfiguration.current
    val isLandscape = configuration.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE
    val insets = WindowInsets.safeDrawing.asPaddingValues()
    val direction = androidx.compose.ui.platform.LocalLayoutDirection.current
    val yInset = if (isLandscape) 58.dp else 116.dp
    Canvas(
        modifier = modifier
            .padding(top = yInset, bottom = yInset, end = insets.calculateEndPadding(direction))
            .width(12.dp)
            .fillMaxHeight()
            .pointerInput(pages, pageCount) {
                detectTapGestures { at ->
                    if (size.height <= 0) return@detectTapGestures
                    val approximate = 1f + (at.y / size.height).coerceIn(0f, 1f) * (pageCount - 1)
                    val nearest = pages.minByOrNull { abs(it - approximate) } ?: return@detectTapGestures
                    val pxPerPage = size.height.toFloat() / (pageCount - 1).coerceAtLeast(1)
                    if (abs(nearest - approximate) * pxPerPage <= 18.dp.toPx()) latestTap(nearest)
                }
            }
            .testTag("pdf_search_marks"),
    ) {
        val line = 2.dp.toPx()
        val travel = (size.height - 4.dp.toPx()).coerceAtLeast(0f)
        fun drawMarker(page: Int, active: Boolean) {
            val width = (if (active) 9.dp else 5.dp).toPx()
            val height = if (active) line * 2 else line
            val y = (page - 1f) / (pageCount - 1).coerceAtLeast(1) * travel
            drawRect(
                if (active) PdfFindActiveColor else Color(0xFFE1AC21),
                topLeft = Offset(size.width - width, y),
                size = Size(width, height),
            )
        }
        pages.forEach { if (it != activePage) drawMarker(it, false) }
        activePage?.let { drawMarker(it, true) }
    }
}
