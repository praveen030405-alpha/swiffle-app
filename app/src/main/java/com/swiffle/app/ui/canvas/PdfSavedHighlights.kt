package com.swiffle.app.ui.canvas

import android.content.Context
import org.json.JSONArray
import java.security.MessageDigest

/** Local reader highlights. The source PDF and its signatures are never changed. */
internal object PdfSavedHighlights {
    private const val MaxMarks = 100
    private const val MaxBands = 150
    data class Mark(val page: Int, val bands: List<HighlightBand>)

    private fun key(uri: String): String = MessageDigest.getInstance("SHA-256")
        .digest(uri.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }

    fun read(context: Context, uri: String): List<Mark> = runCatching {
        val json = context.getSharedPreferences("pdf-reader-highlights", Context.MODE_PRIVATE)
            .getString(key(uri), null) ?: return emptyList()
        val marks = JSONArray(json)
        buildList {
            for (i in 0 until minOf(marks.length(), MaxMarks)) {
                val mark = marks.getJSONArray(i)
                val page = mark.getInt(0)
                if (page < 1) continue
                val rows = mark.getJSONArray(1)
                val bands = buildList {
                    for (j in 0 until minOf(rows.length(), MaxBands)) {
                        val row = rows.getJSONArray(j)
                        val band = HighlightBand(row.getInt(0), row.getDouble(1).toFloat(), row.getDouble(2).toFloat(),
                            row.getDouble(3).toFloat(), row.getDouble(4).toFloat())
                        if (valid(band)) add(band)
                    }
                }
                if (bands.isNotEmpty()) add(Mark(page, bands))
            }
        }
    }.getOrElse { emptyList() }

    fun write(context: Context, uri: String, marks: List<Mark>) {
        val json = JSONArray()
        for (mark in marks) {
            val bands = JSONArray()
            for (band in mark.bands) {
                bands.put(JSONArray().put(band.lineIndex).put(band.left.toDouble()).put(band.top.toDouble())
                    .put(band.right.toDouble()).put(band.bottom.toDouble()))
            }
            json.put(JSONArray().put(mark.page).put(bands))
        }
        context.getSharedPreferences("pdf-reader-highlights", Context.MODE_PRIVATE)
            .edit().putString(key(uri), json.toString()).apply()
    }

    fun overlapping(marks: List<Mark>, page: Int, bands: List<HighlightBand>): List<Mark> =
        marks.filter { mark ->
            mark.page == page && mark.bands.any { a ->
                bands.any { b -> a.lineIndex == b.lineIndex && a.left < b.right && b.left < a.right }
            }
        }

    fun add(marks: List<Mark>, page: Int, bands: List<HighlightBand>): List<Mark>? {
        if (marks.size >= MaxMarks || bands.size > MaxBands || bands.isEmpty() || bands.any { !valid(it) }) return null
        return marks + Mark(page, bands)
    }

    private fun valid(b: HighlightBand) = b.left.isFinite() && b.top.isFinite() &&
        b.right.isFinite() && b.bottom.isFinite() && b.width > 0f && b.height > 0f
}
