package com.swiffle.app.ui.canvas

internal enum class AiTableAlignment { START, CENTER, END }

internal data class AiMarkdownTable(
    val header: List<String>,
    val rows: List<List<String>>,
    val alignment: List<AiTableAlignment>,
)

private val tableSeparator = Regex("^:?-{3,}:?$")
private val numericCell = Regex(
    """(?i)^[+-]?\s*(?:[₹$€£¥]|(?:INR|USD|EUR|GBP)\s*)?\s*(?:\d[\d,]*(?:\.\d+)?|\.\d+)(?:\s*(?:%|[₹$€£¥]|INR|USD|EUR|GBP))?$"""
)

internal fun markdownTableRow(line: String): List<String>? {
    val trimmed = line.trim()
    val cells = ArrayList<String>()
    val cell = StringBuilder()
    var delimiters = 0
    var index = 0
    var endsWithDelimiter = false
    while (index < trimmed.length) {
        val ch = trimmed[index++]
        endsWithDelimiter = false
        when {
            ch == '\\' && index < trimmed.length && trimmed[index] in charArrayOf('|', '\\') ->
                cell.append(trimmed[index++])
            ch == '|' -> {
                cells.add(cell.toString().trim())
                cell.clear()
                delimiters++
                endsWithDelimiter = true
            }
            else -> cell.append(ch)
        }
    }
    if (delimiters == 0) return null
    cells.add(cell.toString().trim())
    if (trimmed.startsWith('|')) cells.removeAt(0)
    if (endsWithDelimiter) cells.removeAt(cells.lastIndex)
    return cells
}

internal fun hasAiMarkdownTableHeader(header: String, separator: String): Boolean {
    val cells = markdownTableRow(header) ?: return false
    val columns = markdownTableRow(separator) ?: return false
    return cells.isNotEmpty() && cells.any(String::isNotBlank) && cells.size == columns.size &&
        columns.all(tableSeparator::matches)
}

internal fun parseAiMarkdownTable(lines: List<String>): AiMarkdownTable? {
    if (lines.size < 2 || !hasAiMarkdownTableHeader(lines[0], lines[1])) return null
    val header = markdownTableRow(lines[0]) ?: return null
    val separator = markdownTableRow(lines[1]) ?: return null
    val rows = lines.drop(2).mapNotNull(::markdownTableRow).filter { row ->
        row.any(String::isNotBlank) && !row.all(tableSeparator::matches)
    }.map { row -> List(header.size) { row.getOrElse(it) { "" } } }
    val alignment = separator.mapIndexed { index, value ->
        val cells = rows.map { it[index].replace("**", "").replace("`", "").trim() }.filter(String::isNotEmpty)
        when {
            value.startsWith(':') && value.endsWith(':') -> AiTableAlignment.CENTER
            value.endsWith(':') -> AiTableAlignment.END
            value.startsWith(':') -> AiTableAlignment.START
            cells.isNotEmpty() && cells.all(numericCell::matches) -> AiTableAlignment.END
            else -> AiTableAlignment.START
        }
    }
    return AiMarkdownTable(header, rows, alignment)
}
