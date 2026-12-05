package com.swiffle.app.ui.canvas

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AiMarkdownTableTest {
    @Test fun headerRequiresACompleteMatchingDelimiter() {
        assertNull(parseAiMarkdownTable(listOf("| Plan | Total |")))
        assertNull(parseAiMarkdownTable(listOf("| Plan | Total |", "| --- |")))
        assertNull(parseAiMarkdownTable(listOf("| Plan | Total |", "| --- | -- |")))
        assertTrue(hasAiMarkdownTableHeader("Plan | Total", "--- | ---:"))
    }

    @Test fun escapedPipesAndMissingFieldsDoNotShiftColumns() {
        val table = requireNotNull(parseAiMarkdownTable(listOf(
            "| Feature | Qty | Status |", "| --- | --- | :---: |",
            "| Edit \\| preview | 2 | Ready |", "| Export | 1 |"
        )))
        assertEquals(listOf("Edit | preview", "2", "Ready"), table.rows.first())
        assertEquals(listOf("Export", "1", ""), table.rows.last())
        assertEquals(listOf(AiTableAlignment.START, AiTableAlignment.END, AiTableAlignment.CENTER), table.alignment)
    }

    @Test fun explicitAlignmentWinsAndPlainNumericColumnsAreRightAligned() {
        val table = requireNotNull(parseAiMarkdownTable(listOf(
            "Rank | Amount | Change", ":--- | --- | ---:",
            "1 | ₹1,234.50 | +7%", "2 | INR 500 | -3%"
        )))
        assertEquals(listOf(AiTableAlignment.START, AiTableAlignment.END, AiTableAlignment.END), table.alignment)
    }

    @Test fun borderlessTableIsNotPublishedAsStrayLinesInPdfReply() {
        val lead = "Here is the comparison.\n"
        val header = "Plan | Total\n"
        val table = header + "--- | ---:\nBasic | 15\n"
        assertEquals(listOf(lead.trim()), pdfAnswerBlocks(lead + header, finished = false))
        assertEquals(listOf(lead.trim()), pdfAnswerBlocks(lead + table, finished = false))
        assertEquals(listOf(lead.trim(), table.trim()), pdfAnswerBlocks(lead + table + "\n", finished = false))
        assertEquals(listOf(lead.trim(), table.trim()), pdfAnswerBlocks(lead + table, finished = true))
    }
}
