package com.swiffle.app.ui.canvas

private val pdfAnswerList = Regex("""^(?:[-+*•]\s+|\d+[.)]\s+)""")
private val pdfAnswerHeading = Regex("""^(?:#{1,6}\s+.+|\*\*.+:\*\*)$""")
private val answerSentenceBoundary = Regex("""[.!?。！？]["'”’)]?(?=[ \t])""")
private val sentenceAbbreviation = Regex(
    """(?i)(?:\b(?:Mr|Mrs|Ms|Dr|Prof|St|Sr|Jr|vs|etc|e\.g|i\.e|no|fig|sec|para|approx|inc|ltd|rs)\.|\b[A-Z]\.|\.\.\.)$"""
)
private val proseLead = Regex("""^[\p{L}\p{N}][^*_`~|\[\]<>]+$""")
private val newlineOrAnswerBoundary = Regex("""\n|[.!?。！？]["'”’)]?[ \t]""")

/** Can the incoming text expose a newly readable unit? Only inspect the delta and its overlap. */
internal fun pdfAnswerDeltaMayReveal(text: CharSequence, appendAt: Int): Boolean =
    newlineOrAnswerBoundary.findAll(text, (appendAt - 2).coerceAtLeast(0))
        .any { it.range.last >= appendAt }

private fun firstProseSentenceEnd(line: String): Int? {
    if (line.isEmpty() || pdfAnswerList.containsMatchIn(line)) return null
    return answerSentenceBoundary.findAll(line).firstOrNull { match ->
        val lead = line.substring(0, match.range.last + 1)
        proseLead.matches(lead) &&
            !sentenceAbbreviation.containsMatchIn(lead.trimEnd('"', '\'', '”', '’', ')'))
    }?.let { it.range.last + 1 }
}

private val pdfInlinePair = Regex("""(?<!\\)(\*{2,3}|_{2,3}|`+|\]\()""")

/**
 * Publish complete prose lines as soon as their newline arrives. Tables, fenced code, lists
 * and headings with their first answer keep their structure and are published together.
 * Earlier published units are append-only, so later tokens never refade a prior line.
 */
internal fun pdfAnswerBlocks(
    source: String,
    finished: Boolean,
    revealOpeningSentence: Boolean = false,
): List<String> {
    val blocks = mutableListOf<String>()
    val pending = mutableListOf<String>()
    val inline = mutableSetOf<String>()
    var fence: Char? = null
    var fenceLength = 0
    var collection = false
    var headerOnly = false

    fun commit() {
        val unit = pending.joinToString("\n").trimEnd()
        if (unit.isNotBlank()) blocks.add(unit)
        pending.clear()
        inline.clear()
        headerOnly = false
        collection = false
    }

    fun consume(line: String, tableLine: Boolean = false) {
        val trimmed = line.trim()
        val marker = trimmed.firstOrNull()
        val run = if (marker == '`' || marker == '~') trimmed.takeWhile { it == marker }.length else 0
        if (fence != null) {
            pending.add(line)
            if (marker == fence && run >= fenceLength && run == trimmed.length) {
                fence = null
                commit()
            }
            return
        }
        if (trimmed.isEmpty()) {
            if (headerOnly || inline.isNotEmpty()) {
                if (pending.lastOrNull()?.isNotBlank() == true) pending.add("")
            } else commit()
            return
        }
        if (run >= 3) {
            if (collection) commit()
            pending.add(line)
            fence = marker
            fenceLength = run
            headerOnly = false
            return
        }
        if (tableLine || trimmed.startsWith("|") || pdfAnswerList.containsMatchIn(trimmed) || trimmed.startsWith("> ")) {
            pending.add(line)
            collection = true
            headerOnly = false
            return
        }
        if (collection) {
            // A list/quote may continue across lines. Wait for its block boundary.
            pending.add(line)
            return
        }
        if (inline.isNotEmpty() && pending.lastOrNull()?.isNotBlank() == true) {
            pending[pending.lastIndex] += " " + trimmed
        } else pending.add(line)
        if (inline.isEmpty() && pdfAnswerHeading.matches(trimmed)) {
            headerOnly = true
            return
        }
        headerOnly = false
        for (match in pdfInlinePair.findAll(line)) {
            val token = match.value
            if (token == "](") {
                if (!line.substring(match.range.last + 1).contains(')')) inline.add(token)
            } else if (!inline.add(token)) {
                inline.remove(token)
            }
        }
        if (")" in line && pdfInlinePair.findAll(line).none { it.value == "](" }) inline.remove("](")
        if (inline.isEmpty()) commit()
    }

    // A streaming model may emit a long paragraph without any newline. Reveal
    // its opening sentence once, then keep the normal structured-line batching.
    // Apply the same split to the completed response so the opening never refades.
    var start = 0
    if (revealOpeningSentence) {
        firstProseSentenceEnd(source.substringBefore('\n'))?.let { end ->
            consume(source.substring(0, end))
            start = end
            while (start < source.length && (source[start] == ' ' || source[start] == '\t')) start++
        }
    }
    var tableColumns = 0
    while (start < source.length) {
        val newline = source.indexOf('\n', start)
        if (newline == -1) {
            if (finished) consume(source.substring(start), tableLine = tableColumns > 0)
            break
        }
        val line = source.substring(start, newline)
        val row = markdownTableRow(line)
        if (tableColumns > 0 && row == null) tableColumns = 0
        // Hold a possible borderless header until the next line can confirm it.
        // Once published, completed reader blocks should not flash or be replaced.
        if (fence == null && tableColumns == 0 && row != null && row.size >= 2 && !line.trimStart().startsWith("|")) {
            val lookahead = source.indexOf('\n', newline + 1)
            if (lookahead == -1 && !finished) break
            if (hasAiMarkdownTableHeader(line, source.substring(newline + 1, if (lookahead == -1) source.length else lookahead))) {
                tableColumns = row.size
            }
        }
        consume(line, tableLine = tableColumns > 0 && row != null)
        start = newline + 1
    }
    if (finished) commit()
    return blocks
}


private val plainAnswerLead = Regex(
    "^(?:Yes|No)(?=$|[,!;]|\\.(?!\\s*(?:[a-z]|[0-9])))"
)
private val plainAnswerLabel = Regex("^(?:Answer|Result|Conclusion)(?=:)")

/** Emphasize what the answer actually says, never infer or synthesize a verdict. */
internal fun emphasizePdfAnswerLead(markdown: String): String {
    val match = plainAnswerLead.find(markdown) ?: plainAnswerLabel.find(markdown) ?: return markdown
    return "**${match.value}**" + markdown.substring(match.range.last + 1)
}
