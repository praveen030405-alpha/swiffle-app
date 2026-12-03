package com.swiffle.app.ui.canvas

import android.content.Context
import android.net.Uri
import org.json.JSONObject
import java.security.MessageDigest

internal data class PdfReadingPosition(val page: Int, val pageCount: Int)

internal fun initialPdfPage(explicitPage: Int, totalPages: Int, saved: PdfReadingPosition?): Int {
    if (explicitPage in 1..totalPages) return explicitPage
    return saved?.page?.takeIf { saved.pageCount == totalPages && it in 1..totalPages } ?: 1
}

/** Positions stay on-device and are bounded; don't store PDF names, URIs, or extracted text. */
internal class PdfReadingPositions(context: Context) {
    private val preferences = context.applicationContext.getSharedPreferences("swiffle_pdf_positions", Context.MODE_PRIVATE)

    fun keyFor(uri: Uri): String = MessageDigest.getInstance("SHA-256")
        .digest(uri.toString().toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it.toInt() and 255) }

    fun load(key: String): PdfReadingPosition? = synchronized(lock) {
        val record = records().optJSONObject(key) ?: return@synchronized null
        val pages = record.optInt("pages")
        val page = record.optInt("page")
        if (page in 1..pages) PdfReadingPosition(page, pages) else null
    }

    fun save(key: String, page: Int, pageCount: Int) = synchronized(lock) {
        if (page !in 1..pageCount) return@synchronized
        val all = records()
        val old = all.optJSONObject(key)
        if (old != null && old.optInt("page") == page && old.optInt("pages") == pageCount) return@synchronized
        all.put(key, JSONObject().put("page", page).put("pages", pageCount).put("saved", System.currentTimeMillis()))
        val excess = all.length() - 180
        if (excess > 0) {
            all.keys().asSequence().sortedBy { all.optJSONObject(it)?.optLong("saved") ?: 0L }
                .take(excess).toList().forEach { all.remove(it) }
        }
        preferences.edit().putString("positions", all.toString()).apply()
    }

    private fun records(): JSONObject =
        runCatching { JSONObject(preferences.getString("positions", "{}") ?: "{}") }.getOrElse { JSONObject() }

    private companion object { val lock = Any() }
}
