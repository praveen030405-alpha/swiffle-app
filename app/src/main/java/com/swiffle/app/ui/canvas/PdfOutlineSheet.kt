package com.swiffle.app.ui.canvas

import android.graphics.Bitmap
import android.util.LruCache
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.swiffle.app.theme.GoogleSans
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

internal enum class PdfNavigatorTab { PAGES, BOOKMARKS }

private data class NavigatorBitmapKey(val page: Int, val raster: Int, val generation: Int, val edge: Int)
private val navigatorPreviewDispatcher = Dispatchers.Default.limitedParallelism(2)

private class NavigatorPreviewCache : LruCache<NavigatorBitmapKey, Bitmap>(4 * 1024 * 1024) {
    override fun sizeOf(key: NavigatorBitmapKey, value: Bitmap): Int = value.allocationByteCount
}

@Composable
private fun navigatorPreview(page: Int, bitmap: Bitmap?, edge: Int, cache: NavigatorPreviewCache): Bitmap? {
    if (bitmap == null || bitmap.isRecycled) return null
    val longest = maxOf(bitmap.width, bitmap.height)
    if (longest <= edge) return bitmap

    val key = remember(page, bitmap, edge) {
        NavigatorBitmapKey(page, System.identityHashCode(bitmap), bitmap.generationId, edge)
    }
    val scaled by produceState<Bitmap?>(cache.get(key), key, bitmap) {
        value = withContext(navigatorPreviewDispatcher) {
            cache.get(key) ?: try {
                val ratio = edge.toFloat() / longest
                Bitmap.createScaledBitmap(
                    bitmap, (bitmap.width * ratio).roundToInt().coerceAtLeast(1),
                    (bitmap.height * ratio).roundToInt().coerceAtLeast(1), true
                ).also { cache.put(key, it) }
            } catch (_: IllegalArgumentException) {
                null
            } catch (_: OutOfMemoryError) {
                null
            }
        }
    }
    return scaled
}

@Composable
fun PdfOutlineSheet(
    visible: Boolean,
    pageCount: Int,
    currentPage: Int,
    pageAspectRatio: Float,
    isDark: Boolean,
    thumbBitmaps: Map<Int, Bitmap>,
    bookmarkedPages: List<Int>,
    pageDimensions: List<Pair<Float, Float>> = emptyList(),
    pageCrops: Map<Int, PageCrop> = emptyMap(),
    isSmartCropEnabled: Boolean = true,
    onSelectPage: (Int) -> Unit,
    onDismiss: () -> Unit,
    onRequestThumbnail: ((Int) -> Unit)? = null,
    modifier: Modifier = Modifier,
    initialBookmarks: Boolean = false
) {
    if (!visible) return
    var bookmarks by rememberSaveable(initialBookmarks) { mutableStateOf(initialBookmarks) }
    val validBookmarks = remember(bookmarkedPages, pageCount) {
        bookmarkedPages.filter { it in 0 until pageCount }.distinct().sorted()
    }
    val count = if (bookmarks) validBookmarks.size else pageCount.coerceAtLeast(0)
    val currentIndex = (currentPage - 1).coerceAtLeast(0)
    val pagesState = rememberLazyGridState(initialFirstVisibleItemIndex = currentIndex.coerceAtMost((pageCount - 1).coerceAtLeast(0)))
    val bookmarksState = rememberLazyGridState()
    val gridState = if (bookmarks) bookmarksState else pagesState
    val previews = remember { NavigatorPreviewCache() }
    val request by rememberUpdatedState(onRequestThumbnail)
    val latestThumbnails by rememberUpdatedState(thumbBitmaps)
    LaunchedEffect(gridState, count, bookmarks) {
        if (count == 0) return@LaunchedEffect
        snapshotFlow { gridState.layoutInfo.visibleItemsInfo.mapNotNull { it.key as? Int } }
            .collectLatest { visiblePages ->
                if (visiblePages.isEmpty() || request == null) return@collectLatest
                // Flinging needn't rasterize each row passed along the way.
                delay(44)
                visiblePages.asReversed().forEach { pageIndex ->
                    if (latestThumbnails[pageIndex]?.isRecycled != false) request?.invoke(pageIndex)
                }
            }
    }
    val colors = ReaderPanelColors(isDark)
    val accent = colors.accent

    ReaderUtilitySheet(
        title = "Page navigator",
        isDark = isDark,
        onDismiss = onDismiss,
        modifier = modifier,
        subtitle = if (pageCount == 1) "1 page" else "$pageCount pages",
        navigator = true
    ) { close ->
        val subtle = colors.muted
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp).selectableGroup(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            NavigatorTab(
                label = "Pages", selected = !bookmarks, alert = accent, inactive = subtle,
                modifier = Modifier.weight(1f).testTag("pdf_outline_pages"),
                onSelect = { bookmarks = false }
            )
            NavigatorTab(
                label = "Bookmarks", selected = bookmarks, alert = accent, inactive = subtle,
                modifier = Modifier.weight(1f).testTag("pdf_outline_bookmarks"),
                onSelect = { bookmarks = true }
            )
        }
        HorizontalDivider(Modifier.padding(horizontal = 20.dp), color = colors.line)

        if (count == 0) {
            Column(
                Modifier.weight(1f, fill = false).fillMaxWidth().padding(horizontal = 20.dp, vertical = 32.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(7.dp, Alignment.CenterVertically)
            ) {
                if (bookmarks) {
                    Icon(Icons.Outlined.BookmarkBorder, contentDescription = null, tint = accent)
                }
                Text(
                    if (bookmarks) "No bookmarks yet" else "No pages available",
                    style = MaterialTheme.typography.titleMedium,
                    textAlign = TextAlign.Center
                )
                if (bookmarks) Text(
                    "Tap the bookmark icon while reading to save a page.",
                    color = subtle,
                    style = MaterialTheme.typography.bodyMedium,
                    textAlign = TextAlign.Center
                )
            }
        } else {
            val thumbnail: @Composable (Int, Int) -> Unit = { pageIndex, previewEdge ->
                val bitmap = navigatorPreview(pageIndex, thumbBitmaps[pageIndex], previewEdge, previews)
                val dimensions = pageDimensions.getOrNull(pageIndex)
                val crop = if (isSmartCropEnabled) pageCrops[pageIndex] ?: pageCrops[0] else null
                val nativeRatio = dimensions?.let { (width, height) ->
                    if (width > 0f && height > 0f) {
                        val cropFactor = if (crop != null && crop.width > 0f && crop.height > 0f) {
                            crop.width / crop.height
                        } else 1f
                        width / height * cropFactor
                    } else null
                }
                val ratio = (nativeRatio ?: pageAspectRatio).takeIf { it.isFinite() && it > 0f } ?: 0.707f
                NavigatorThumbnail(
                    label = pageIndex + 1,
                    active = pageIndex == currentIndex,
                    ratio = ratio,
                    thumbnail = bitmap,
                    accent = accent,
                    isDark = isDark,
                    onClick = {
                        onSelectPage(pageIndex)
                        close()
                    }
                )
            }
            // Don't swap datasets and scroll state within a single lazy layout.
            // A prefetched page from Pages must never index into a smaller Bookmarks list.
            if (bookmarks) {
                NavigatorGrid(bookmarksState, Modifier.weight(1f, fill = false)) { previewEdge ->
                    items(validBookmarks, key = { it }, contentType = { "thumbnail" }) { pageIndex ->
                        thumbnail(pageIndex, previewEdge)
                    }
                }
            } else {
                NavigatorGrid(pagesState, Modifier.weight(1f, fill = false)) { previewEdge ->
                    items(count = count, key = { it }, contentType = { "thumbnail" }) { pageIndex ->
                        thumbnail(pageIndex, previewEdge)
                    }
                }
            }
        }
    }
}

@Composable
private fun NavigatorGrid(
    state: LazyGridState,
    modifier: Modifier,
    content: androidx.compose.foundation.lazy.grid.LazyGridScope.(Int) -> Unit
) {
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val density = LocalDensity.current
        val edge = with(density) {
            val available = (maxWidth.roundToPx() - 40.dp.roundToPx()).coerceAtLeast(1)
            val minCell = 88.dp.roundToPx().coerceAtLeast(1)
            val spacing = 10.dp.roundToPx()
            val columns = ((available + spacing) / (minCell + spacing)).coerceAtLeast(1)
            val cellWidth = ((available - spacing * (columns - 1)) / columns - 12.dp.roundToPx()).coerceAtLeast(1)
            (cellWidth / 0.76f).roundToInt().coerceIn(144, 420)
        }
        LazyVerticalGrid(
            columns = GridCells.Adaptive(88.dp),
            state = state,
            modifier = Modifier.fillMaxWidth().testTag("pdf_outline_grid"),
            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            content = { content(edge) }
        )
    }
}

@Composable
private fun NavigatorTab(
    label: String,
    selected: Boolean,
    alert: Color,
    inactive: Color,
    modifier: Modifier,
    onSelect: () -> Unit
) {
    Box(
        modifier = modifier.heightIn(min = 48.dp)
            .selectable(selected = selected, onClick = onSelect, role = Role.Tab),
        contentAlignment = Alignment.Center
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                label,
                color = if (selected) alert else inactive,
                modifier = Modifier.padding(vertical = 11.dp),
                textAlign = TextAlign.Center,
                style = MaterialTheme.typography.labelLarge,
                fontFamily = GoogleSans,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium
            )
            HorizontalDivider(Modifier.width(26.dp), thickness = 2.dp, color = if (selected) alert else Color.Transparent)
        }
    }
}

@Composable
private fun NavigatorThumbnail(
    label: Int,
    active: Boolean,
    ratio: Float,
    thumbnail: Bitmap?,
    accent: Color,
    isDark: Boolean,
    onClick: () -> Unit
) {
    val colors = ReaderPanelColors(isDark)
    val pageShape = RoundedCornerShape(6.dp)
    Surface(
        onClick = onClick, shape = RoundedCornerShape(9.dp), color = Color.Transparent,
        modifier = Modifier.fillMaxWidth().semantics {
            contentDescription = if (active) "Page $label, current page" else "Page $label"
        }
    ) {
        Column(Modifier.padding(2.dp), horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Surface(
                modifier = Modifier.fillMaxWidth().aspectRatio(0.76f),
                shape = pageShape, color = colors.control,
                border = androidx.compose.foundation.BorderStroke(if (active) 2.dp else 1.dp, if (active) accent else colors.line)
            ) {
                Box(Modifier.fillMaxSize().padding(4.dp), contentAlignment = Alignment.Center) {
                    if (thumbnail != null && !thumbnail.isRecycled) {
                        val image = remember(thumbnail) { thumbnail.asImageBitmap() }
                        Image(
                            bitmap = image, contentDescription = null, contentScale = ContentScale.Fit,
                            modifier = Modifier.fillMaxSize()
                        )
                    } else {
                        Box(Modifier.fillMaxWidth().aspectRatio(ratio.coerceIn(0.6f, 1.65f))
                            .heightIn(max = 68.dp), contentAlignment = Alignment.Center) {
                            Text("PDF", color = colors.muted, style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }
            }
            Text(label.toString(), color = if (active) accent else colors.muted,
                style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                modifier = Modifier.padding(vertical = 2.dp))
        }
    }
}
