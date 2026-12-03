package com.swiffle.app.conversion

import java.io.File
import java.io.IOException
import java.util.zip.ZipFile
import org.apache.poi.ss.usermodel.Cell
import org.apache.poi.ss.usermodel.CellType
import org.apache.poi.ss.usermodel.DataFormatter
import org.apache.poi.ss.usermodel.Workbook
import org.apache.poi.ss.usermodel.WorkbookFactory

internal data class ExcelMarkdownDocument(
    val markdown: String,
    val sheetCount: Int
)

/** Converts displayed Excel values to GFM tables without executing workbook formulas or macros. */
internal object ExcelToMarkdownConverter {
    const val MaxInputBytes = 10L * 1024 * 1024
    private const val MaxExpandedWorkbookBytes = 64L * 1024 * 1024
    private const val MaxCells = 1_000_000L
    private const val MaxOutputChars = 8_000_000

    fun convert(file: File): ExcelMarkdownDocument {
        if (file.length() > MaxInputBytes) throw IOException("Choose a workbook under 10 MB.")
        preflightZip(file)
        return WorkbookFactory.create(file, null, true).use(::convertWorkbook)
    }

    private fun preflightZip(file: File) {
        val zipSignature = file.inputStream().use { it.read() == 'P'.code && it.read() == 'K'.code }
        if (!zipSignature) return // Legacy .xls uses a compound-file container.
        ZipFile(file).use { archive ->
            val entries = archive.entries()
            var expandedBytes = 0L
            while (entries.hasMoreElements()) {
                val bytes = entries.nextElement().size
                if (bytes < 0 || bytes > MaxExpandedWorkbookBytes - expandedBytes) {
                    throw IOException("This workbook expands beyond the on-device limit.")
                }
                expandedBytes += bytes
            }
        }
    }

    internal fun convertWorkbook(workbook: Workbook): ExcelMarkdownDocument {
        val formatter = DataFormatter().apply { setUseCachedValuesForFormulaCells(true) }
        val output = StringBuilder()
        var cellsEmitted = 0L

        fun append(value: String) {
            if (value.length > MaxOutputChars - output.length) {
                throw IOException("The Markdown output is too large. Try splitting the workbook.")
            }
            output.append(value)
        }

        fun displayed(cell: Cell): String = formatter.formatCellValue(cell)

        for (sheetIndex in 0 until workbook.numberOfSheets) {
            val sheet = workbook.getSheetAt(sheetIndex)
            if (sheetIndex > 0) append("\n")
            append("## ${escape(sheet.sheetName)}\n\n")

            var firstRow = Int.MAX_VALUE
            var lastRow = -1
            var firstColumn = Int.MAX_VALUE
            var lastColumn = -1
            var populated = 0L
            for (row in sheet) {
                for (cell in row) {
                    if (cell.cellType == CellType.BLANK) continue
                    if (++populated > MaxCells) {
                        throw IOException("This worksheet is too large. Try splitting the workbook.")
                    }
                    if (displayed(cell).isBlank()) continue
                    firstRow = minOf(firstRow, row.rowNum)
                    lastRow = maxOf(lastRow, row.rowNum)
                    firstColumn = minOf(firstColumn, cell.columnIndex)
                    lastColumn = maxOf(lastColumn, cell.columnIndex)
                }
            }
            if (lastRow < 0) {
                append("_No data._\n")
                continue
            }

            val usedCells = (lastRow - firstRow + 1L) * (lastColumn - firstColumn + 1L)
            if (usedCells > MaxCells - cellsEmitted) {
                throw IOException("This workbook is too wide or long for one table. Try splitting it.")
            }
            cellsEmitted += usedCells

            for (rowIndex in firstRow..lastRow) {
                val row = sheet.getRow(rowIndex)
                append("|")
                for (columnIndex in firstColumn..lastColumn) {
                    val value = row?.getCell(columnIndex)?.let(::displayed).orEmpty()
                    append(" ${escape(value)} |")
                }
                append("\n")
                if (rowIndex == firstRow) {
                    append("|")
                    repeat(lastColumn - firstColumn + 1) { append(" --- |") }
                    append("\n")
                }
            }
        }
        if (workbook.numberOfSheets == 0) throw IOException("There are no worksheets to convert.")
        return ExcelMarkdownDocument(output.toString(), workbook.numberOfSheets)
    }

    internal fun escape(value: String): String = buildString(value.length) {
        var cursor = 0
        while (cursor < value.length) {
            val ch = value[cursor++]
            when (ch) {
                '\r' -> {
                    if (value.getOrNull(cursor) == '\n') cursor++
                    append("<br>")
                }
                '\n' -> append("<br>")
                '&' -> append("&amp;")
                '<' -> append("&lt;")
                '>' -> append("&gt;")
                '\\', '|', '`', '*', '_', '~', '[', ']', '#', '!' -> append('\\').append(ch)
                else -> append(ch)
            }
        }
    }
}
