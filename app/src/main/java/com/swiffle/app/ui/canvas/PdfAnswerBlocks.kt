package com.swiffle.app.ui.canvas

/**
 * Publish complete Markdown blocks, not provider chunks. An unfinished paragraph, table row,
 * list, or fenced code stays offscreen until its terminating blank line or the completed reply.
 */
internal fun pdfAnswerBlocks(source: String, finished: Boolean): List<String> {
    val blocks = mutableListOf<String>()
    var start = 0
    var lineStart = 0
    var fence: Char? = null
    var fenceLength = 0

    fun commit(end: Int) {
        val block = source.substring(start, end).trimEnd()
        if (block.isNotBlank()) blocks.add(block)
    }

    while (lineStart < source.length) {
        val newline = source.indexOf('\n', lineStart)
        // An incomplete last line is not enough evidence to close a block.
        if (newline == -1) break
        val line = source.substring(lineStart, newline).trim()
        val mark = line.firstOrNull()
        if (mark == '`' || mark == '~') {
            val count = line.indexOfFirst { it != mark }.let { if (it < 0) line.length else it }
            if (count >= 3 && fence == null) {
                fence = mark
                fenceLength = count
            } else if (fence == mark && count >= fenceLength && line.length == count) {
                fence = null
                fenceLength = 0
            }
        }
        if (line.isEmpty() && fence == null) {
            commit(lineStart)
            start = newline + 1
        }
        lineStart = newline + 1
    }

    if (finished) commit(source.length)
    return blocks
}
