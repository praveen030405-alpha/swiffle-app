package com.swiffle.app.ui.chat

/** Keeps the selected excerpts bounded while the PDF reader visits each physical page once. */
internal class PdfChatPassages(question: String, private val pageCount: Int) {
    private val pagePattern = Regex("""(?i)\b(?:page|p\.)\s*(\d+)\b""")
    private val requested = pagePattern.findAll(question).mapNotNull { it.groupValues[1].toIntOrNull() }.toSet()
    private val wordPattern = Regex("""[\p{L}\p{N}]+""")
    private val ignored = setOf("the", "and", "what", "this", "that", "please", "document", "page")
    private val terms = wordPattern.findAll(question.lowercase()).map { it.value }
        .filter { it.length > 2 && it !in ignored }.toSet()
    private data class Passage(val page: Int, val offset: Int, val score: Int, val text: String)
    private val selected = mutableListOf<Passage>()
    private val order = compareByDescending<Passage> { it.score }.thenBy { it.page }.thenBy { it.offset }

    fun add(page: Int, text: String) {
        if (requested.isNotEmpty() && page !in requested) return
        for (offset in text.indices step 1100) {
            val part = text.substring(offset, minOf(offset + 1200, text.length)).trim()
            if (part.isEmpty()) continue
            val matches = wordPattern.findAll(part.lowercase()).map { it.value }.filter { it in terms }.distinct().count()
            val samplePage = (0..5).any { page == 1 + (pageCount - 1) * it / 5 }
            val score = matches * 10 + if (samplePage && offset == 0) 1 else 0
            selected.add(Passage(page, offset, score, part))
            selected.sortWith(order)
            if (selected.size > 8) selected.removeAt(selected.lastIndex)
        }
    }

    fun evidenceByPage(): Map<Int, List<String>> = selected.groupBy({ it.page }, { it.text })

    fun pageNumbers() = selected.map { it.page }.distinct().sorted()

    fun context(): String {
        if (selected.isEmpty()) return if (requested.any { it !in 1..pageCount })
            "This PDF has $pageCount pages. The requested page is outside that range."
        else "No readable text was found on the selected PDF pages. A scan may need OCR."
        return selected.sortedWith(compareBy<Passage> { it.page }.thenBy { it.offset }).joinToString(
            separator = "\n\n", prefix = "Excerpts from a $pageCount-page PDF. Use the exact physical page labels shown. If the excerpts do not answer the question, say so.\n\n"
        ) { "[p. ${it.page}] ${it.text}" }
    }
}
