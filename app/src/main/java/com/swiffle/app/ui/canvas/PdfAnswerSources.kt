package com.swiffle.app.ui.canvas

internal const val PDF_SOURCE_SECTION = "[[PDF SOURCES]]"

internal const val PDF_SOURCE_RULES = """
Only cite the PDF excerpts supplied for this request; conversation history is not PDF evidence.
After the answer, if you used PDF evidence, add a line exactly [[PDF SOURCES]], followed by up to
three lines like [p. 3] exact words copied from the supplied excerpt. Copy a short contiguous
verbatim quote (12 to 240 characters), not a paraphrase. Do not invent a page or quote. If the
excerpts don't support the answer, say that clearly and omit the source section.
"""

internal data class PdfAnswerSource(val page: Int, val quote: String)
internal data class ParsedPdfAnswer(val answer: String, val sources: List<PdfAnswerSource>)

private val sourceLine = Regex("""^\s*\[p\.\s*(\d{1,8})\]\s+(.{1,600})$""", RegexOption.IGNORE_CASE)
private val inlineReference = Regex("""[ \t]*\[(?i:p\.|page)\s*\d{1,8}\]""")
private val normalizedWhitespace = Regex("""[\s\p{Z}]+""")

private fun normalizedPdfText(text: String) = text
    .replace(normalizedWhitespace, " ").trim()

/** A known page number is insufficient: the supplied page also has to contain the quote. */
internal fun parsePdfAnswerSources(
    raw: String,
    evidence: Map<Int, List<String>>,
    preserveStreamingTail: Boolean = false,
): ParsedPdfAnswer {
    val lines = raw.lines()
    val cut = lines.indexOfFirst {
        val line = it.trim()
        line.equals(PDF_SOURCE_SECTION, ignoreCase = true) ||
            (line.length >= 2 && line.startsWith("[[") && PDF_SOURCE_SECTION.startsWith(line, ignoreCase = true))
    }
    // In-progress delimiters never surface as answer text.
    val contentLines = if (cut >= 0) lines.take(cut) else lines.dropLastWhile {
        it.trim().startsWith("[[") && PDF_SOURCE_SECTION.startsWith(it.trim(), ignoreCase = true)
    }
    val content = contentLines.joinToString("\n").replace(inlineReference, "")
    // A trailing space or newline can complete a readable unit before the next token arrives.
    val body = if (preserveStreamingTail) content.trimStart() else content.trim()
    if (cut < 0) return ParsedPdfAnswer(body, emptyList())

    val sources = lines.asSequence().drop(cut + 1).take(10).mapNotNull { line ->
        val match = sourceLine.matchEntire(line) ?: return@mapNotNull null
        val page = match.groupValues[1].toIntOrNull() ?: return@mapNotNull null
        val quote = normalizedPdfText(match.groupValues[2].trim().removeSurrounding("\"").removeSurrounding("“", "”"))
        if (quote.length !in 12..240 || quote.count { it.isLetterOrDigit() } < 8) return@mapNotNull null
        if (evidence[page].orEmpty().none { normalizedPdfText(it).contains(quote, ignoreCase = true) }) {
            return@mapNotNull null
        }
        PdfAnswerSource(page, quote)
    }.distinctBy { it.page }.take(3).toList()
    return ParsedPdfAnswer(body, sources)
}

/** Find the original character offset while tolerating line breaks created by PDF extraction. */
internal fun findPdfSourceOffset(page: String, quote: String): Int? {
    val needle = normalizedPdfText(quote)
    if (needle.isBlank()) return null
    val direct = page.indexOf(needle, ignoreCase = true)
    if (direct >= 0) return direct
    val normalized = StringBuilder()
    val indexes = ArrayList<Int>()
    page.forEachIndexed { index, ch ->
        if (ch.isWhitespace() || Character.isSpaceChar(ch)) {
            if (normalized.isNotEmpty() && normalized.last() != ' ') {
                normalized.append(' ')
                indexes.add(index)
            }
        } else {
            normalized.append(ch)
            indexes.add(index)
        }
    }
    val position = normalized.indexOf(needle, ignoreCase = true)
    return indexes.getOrNull(position)
}
