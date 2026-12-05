package com.swiffle.app.ui.canvas

import android.content.Context
import android.graphics.BlendMode
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.os.Build
import android.os.SystemClock
import android.text.Layout
import android.text.Spannable
import android.text.SpannableStringBuilder
import android.text.style.LeadingMarginSpan
import android.text.style.LineHeightSpan
import android.text.style.ReplacementSpan
import android.util.TypedValue
import android.view.ActionMode
import android.view.Gravity
import android.view.InputDevice
import android.view.Menu
import android.view.MenuItem
import android.view.MotionEvent
import android.view.View
import android.widget.TextView
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.toArgb
import com.swiffle.app.R
import kotlin.math.roundToInt

internal class PdfNativeTextLayer private constructor(
    val page: Int,
    val model: PageTextModel,
    val text: CharSequence,
    val top: Int,
    val target: Offset,
    val pressedWord: TextWord,
    private val glyphs: List<MappedGlyph>,
    private val projection: PdfSelectionProjection,
) {
    private data class MappedGlyph(val offset: Int, val end: Int, val endpoint: Endpoint)

    fun range(start: Int, end: Int): Pair<Endpoint, Endpoint>? {
        val low = minOf(start, end)
        val high = maxOf(start, end)
        if (low < 0 || high <= low) return null
        val a = glyphs.firstOrNull { it.end > low && it.offset < high } ?: return null
        val b = glyphs.lastOrNull { it.end > low && it.offset < high } ?: return null
        return a.endpoint to b.endpoint
    }

    /** Android supplies the range; the PDF layer supplies only its ink bounds. */
    fun selectionBounds(start: Int, end: Int): List<Rect> {
        val (a, b) = range(start, end) ?: return emptyList()
        val (origin, sx, sy, clip) = projection
        return model.getHighlightBands(a, b).mapNotNull { band ->
            Rect(
                origin.x + band.left * sx,
                origin.y + band.top * sy,
                origin.x + band.right * sx,
                origin.y + band.bottom * sy,
            ).intersect(clip).takeUnless { it.isEmpty }
        }
    }

    companion object {
        fun build(
            model: PageTextModel,
            origin: Offset,
            sx: Float,
            sy: Float,
            width: Float,
            height: Float,
            target: Offset,
            visible: Rect,
        ): PdfNativeTextLayer? {
            if (!(sx > 0 && sy > 0 && width > 0 && height > 0) ||
                !origin.x.isFinite() || !origin.y.isFinite()
            ) return null
            val actualWord = findPressedWord(model, (target.x - origin.x) / sx, (target.y - origin.y) / sy)
                ?: return null
            data class Row(val line: TextLine, val top: Int, val bottom: Int, val glyphs: List<Int>)
            val clip = visible.intersect(Rect(0f, 0f, width, height))
            if (clip.isEmpty) return null
            val rows = model.lines.mapNotNull { line ->
                val top = maxOf(origin.y + line.top * sy, clip.top).roundToInt()
                val bottom = minOf(origin.y + line.bottom * sy, clip.bottom).roundToInt()
                if (bottom - top < 3) return@mapNotNull null
                val glyphs = (line.glyphStart..line.glyphEnd).filter { i ->
                    val glyph = model.glyphs[i]
                    val left = origin.x + glyph.left * sx
                    val right = origin.x + glyph.right * sx
                    left >= clip.left - 1f && right <= minOf(width - 3f, clip.right + 1f) && glyph.w > 0f && glyph.char.isNotEmpty()
                }
                if (glyphs.isEmpty()) null else Row(line, top, bottom, glyphs)
            }
            val active = rows.indexOfFirst { it.line.lineIndex == actualWord.lineIndex }
            if (active < 0) return null
            val pressed = rows[active]
            if (actualWord.glyphStart !in pressed.glyphs || actualWord.glyphEnd !in pressed.glyphs) return null
            val section = rows.subList((active - 30).coerceAtLeast(0), (active + 31).coerceAtMost(rows.size))
            // Leave transformed and bidi rows to the PDF-aware compatibility path.
            // A silently misplaced system handle isn't better than a local fallback.
            if (section.any { row ->
                row.glyphs.zipWithNext().any { (a, b) -> model.glyphs[b].left < model.glyphs[a].left } ||
                    row.glyphs.any { i -> model.glyphs[i].char.any { ch ->
                        val dir = Character.getDirectionality(ch)
                        dir == Character.DIRECTIONALITY_RIGHT_TO_LEFT ||
                            dir == Character.DIRECTIONALITY_RIGHT_TO_LEFT_ARABIC ||
                            ch == '\n' || ch == '\r'
                    } }
            } || section.zipWithNext().any { (a, b) -> b.top <= a.top }) return null
            val builder = SpannableStringBuilder()
            val mapped = ArrayList<MappedGlyph>()
            section.forEachIndexed { rowIndex, row ->
                val rowStart = builder.length
                val first = model.glyphs[row.glyphs.first()]
                val margin = (origin.x + first.left * sx).roundToInt().coerceAtLeast(0)
                val nextTop = section.getOrNull(rowIndex + 1)?.top
                val lineHeight = minOf(row.bottom, nextTop ?: row.bottom) - row.top
                if (lineHeight < 3) return null
                var visualX = margin
                row.glyphs.forEachIndexed { index, g ->
                    val glyph = model.glyphs[g]
                    val next = row.glyphs.getOrNull(index + 1)?.let(model.glyphs::get)
                    val endX = (origin.x + (next?.left ?: glyph.right) * sx).roundToInt()
                    val glyphWidth = (endX - visualX).coerceAtLeast(1)
                    visualX += glyphWidth
                    if (visualX >= width) return null
                    val a = builder.length
                    builder.append(glyph.char)
                    builder.setSpan(GlyphAdvance(glyphWidth), a, builder.length, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
                    if (!glyph.char.isBlank()) {
                        mapped.add(MappedGlyph(a, builder.length,
                            Endpoint(model.pageNum - 1, row.line.lineIndex, g - row.line.glyphStart)))
                    }
                }
                if (nextTop != null) builder.append('\n')
                builder.setSpan(LeadingMarginSpan.Standard(margin), rowStart, builder.length, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
                builder.setSpan(LineMetrics(lineHeight), rowStart, builder.length, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
                val gap = (nextTop ?: row.bottom) - (row.top + lineHeight)
                if (gap > 0) {
                    val a = builder.length
                    builder.append('\n')
                    builder.setSpan(LineMetrics(gap), a, builder.length, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
                }
            }
            val hitLeft = origin.x + model.glyphs[actualWord.glyphStart].left * sx
            val hitRight = origin.x + model.glyphs[actualWord.glyphEnd].right * sx
            val press = Offset(target.x.coerceIn(hitLeft + .5f, maxOf(hitLeft + .5f, hitRight - .5f)),
                (pressed.top + pressed.bottom) * .5f)
            return PdfNativeTextLayer(
                model.pageNum, model, builder, section.first().top, press, actualWord, mapped,
                PdfSelectionProjection(origin, sx, sy, clip),
            )
        }
    }
}

private class GlyphAdvance(private val pixels: Int) : ReplacementSpan() {
    override fun getSize(paint: Paint, text: CharSequence, start: Int, end: Int, fm: Paint.FontMetricsInt?): Int = pixels
    // PDF ink is already rendered by the reader; the TextView owns selection only.
    override fun draw(canvas: Canvas, text: CharSequence, start: Int, end: Int, x: Float,
                      top: Int, y: Int, bottom: Int, paint: Paint) = Unit
}

private class LineMetrics(private val pixels: Int) : LineHeightSpan {
    override fun chooseHeight(text: CharSequence, start: Int, end: Int, spanstartv: Int, v: Int,
                              fm: Paint.FontMetricsInt) {
        fm.descent = (pixels / 6).coerceAtLeast(0)
        fm.ascent = fm.descent - pixels
        fm.top = fm.ascent
        fm.bottom = fm.descent
    }
}

/** A real selectable Android TextView, projected over the existing PDF ink only for the active press. */
internal class PdfNativeSelectionView(
    context: Context,
    private val layer: PdfNativeTextLayer,
    private val onAsk: (String) -> Unit,
    private val onHighlight: (Endpoint, Endpoint) -> Unit,
    private val onClosed: (Boolean) -> Unit,
) : TextView(context) {
    private var openingStarted = false
    private var started = false
    internal var selectionMode: ActionMode? = null
        private set
    private var closed = false
    private val askMenu = PdfNativeAskMenu(context)
    private var paintedStart = -1
    private var paintedEnd = -1
    private var paintedBounds = emptyList<Rect>()
    private val selectionPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        // Match the XFA viewer’s cool text shade without painting PDF margins.
        color = 0xDBA6D9EF.toInt()
        if (Build.VERSION.SDK_INT >= 29) {
            blendMode = BlendMode.MULTIPLY
        } else {
            xfermode = PorterDuffXfermode(PorterDuff.Mode.DARKEN)
        }
    }
    private val selectionRadius = 1.5f * resources.displayMetrics.density

    init {
        setBackgroundColor(Color.TRANSPARENT)
        setTextColor(Color.TRANSPARENT)
        // Android's text layout paints intermediate lines to the view edges.
        // Keep its handles, selection and menu, but replace only that fill.
        highlightColor = Color.TRANSPARENT
        setTextSize(TypedValue.COMPLEX_UNIT_PX, 8f)
        includeFontPadding = false
        gravity = Gravity.TOP or Gravity.LEFT
        textDirection = View.TEXT_DIRECTION_LTR
        breakStrategy = Layout.BREAK_STRATEGY_SIMPLE
        hyphenationFrequency = Layout.HYPHENATION_FREQUENCY_NONE
        setPadding(0, layer.top, 0, 0)
        setTextIsSelectable(true)
        if (Build.VERSION.SDK_INT >= 29) {
            // Change only the end markers; TextView still owns both native drag gestures.
            val tint = ReaderChromeColors.Accent.toArgb()
            context.getDrawable(R.drawable.ic_pdf_selection_start)?.mutate()?.let {
                it.setTint(tint)
                setTextSelectHandleLeft(it)
            }
            context.getDrawable(R.drawable.ic_pdf_selection_end)?.mutate()?.let {
                it.setTint(tint)
                setTextSelectHandleRight(it)
            }
        }
        setText(layer.text, BufferType.SPANNABLE)
        customSelectionActionModeCallback = object : ActionMode.Callback {
            override fun onCreateActionMode(mode: ActionMode, menu: Menu): Boolean {
                askMenu.apply(menu)
                menu.add(Menu.NONE, 0x535702, 5, "Highlight")
                    .setShowAsAction(MenuItem.SHOW_AS_ACTION_NEVER)
                selectionMode = mode
                started = true
                return true
            }
            override fun onPrepareActionMode(mode: ActionMode, menu: Menu) = askMenu.apply(menu)
            override fun onActionItemClicked(mode: ActionMode, item: MenuItem): Boolean {
                val span = layer.range(selectionStart, selectionEnd) ?: return false
                when (item.itemId) {
                    ASK_SWIFFLE_SELECTION_ID -> onAsk(layer.model.getSelectedText(span.first, span.second))
                    0x535702 -> onHighlight(span.first, span.second)
                    else -> return false // Android handles Copy, Select all, Share and OEM actions.
                }
                mode.finish()
                return true
            }
            override fun onDestroyActionMode(mode: ActionMode) {
                selectionMode = null
                close(false)
            }
        }
    }

    override fun onSelectionChanged(selStart: Int, selEnd: Int) {
        super.onSelectionChanged(selStart, selEnd)
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        val start = selectionStart
        val end = selectionEnd
        if (paintedStart != start || paintedEnd != end) {
            paintedStart = start
            paintedEnd = end
            paintedBounds = layer.selectionBounds(start, end)
        }
        val save = canvas.save()
        // The PDF canvas is fixed behind this view. TextView's internal scroll
        // must not shift the projected highlight away from the painted glyphs.
        canvas.translate(scrollX.toFloat(), scrollY.toFloat())
        paintedBounds.forEach { rect ->
            canvas.drawRoundRect(
                rect.left, rect.top, rect.right, rect.bottom,
                selectionRadius, selectionRadius, selectionPaint,
            )
        }
        canvas.restoreToCount(save)
        super.onDraw(canvas)
    }

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        super.onLayout(changed, left, top, right, bottom)
        if (!openingStarted && layout != null && width > 0 && height > 0) {
            openingStarted = true
            post { handOffPress() }
        }
    }

    private fun handOffPress() {
        if (!isAttachedToWindow || closed) return
        // Do not depend on a Compose focusable: the platform Editor needs actual view focus.
        isFocusableInTouchMode = true
        requestFocus()
        val (x, y) = layer.target
        if (x !in 0f..width.toFloat() || y !in 0f..height.toFloat()) {
            close(true)
            return
        }
        val now = SystemClock.uptimeMillis()
        // Supply the original press position to TextView's editor. Its own
        // native long-click starts the range, handles, menu, and Copy behavior.
        val down = MotionEvent.obtain(now, now, MotionEvent.ACTION_DOWN, x, y, 0)
        val up = MotionEvent.obtain(now, now, MotionEvent.ACTION_UP, x, y, 0)
        try {
            down.source = InputDevice.SOURCE_TOUCHSCREEN
            up.source = InputDevice.SOURCE_TOUCHSCREEN
            onTouchEvent(down)
            performLongClick(x, y)
            onTouchEvent(up)
        } finally {
            down.recycle()
            up.recycle()
        }
        postDelayed({ if (!started && isAttachedToWindow) close(true) }, 1100)
    }

    fun close(fallback: Boolean) {
        if (closed) return
        closed = true
        onClosed(fallback)
    }
}
