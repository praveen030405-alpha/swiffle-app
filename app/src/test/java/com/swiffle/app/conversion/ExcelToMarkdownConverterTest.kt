package com.swiffle.app.conversion

import java.io.File
import java.io.IOException
import org.apache.poi.hssf.usermodel.HSSFWorkbook
import org.apache.poi.ss.usermodel.Workbook
import org.apache.poi.xssf.usermodel.XSSFWorkbook
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class ExcelToMarkdownConverterTest {
    @Test
    fun xlsxAndXlsKeepSheetsDisplayedNumbersAndCachedFormulas() {
        checkWorkbook(XSSFWorkbook(), ".xlsx")
        checkWorkbook(HSSFWorkbook(), ".xls")
    }

    @Test
    fun markdownEscapesTableBoundariesAndDoesNotLetCellHtmlEscape() {
        assertEquals(
            "line 1<br>line 2<br>\\" + "| \\" + "*" + " &lt;script&gt; &amp; " + "\\\\",
            ExcelToMarkdownConverter.escape("line 1\r\nline 2\n| * <script> & \\")
        )
    }

    @Test
    fun rejectsASparseWorkbookThatWouldCreateAnExcessiveMarkdownTable() {
        XSSFWorkbook().use { workbook ->
            val sheet = workbook.createSheet("Sparse")
            sheet.createRow(0).createCell(0).setCellValue("First")
            sheet.createRow(100_000).createCell(100).setCellValue("Last")
            assertThrows(IOException::class.java) { ExcelToMarkdownConverter.convertWorkbook(workbook) }
        }
    }

    private fun checkWorkbook(workbook: Workbook, extension: String) {
        val file = File.createTempFile("swiffle-workbook-", extension)
        try {
            workbook.use {
                val sheet = workbook.createSheet("July #draft")
                val headers = sheet.createRow(2)
                headers.createCell(2).setCellValue("Item")
                headers.createCell(3).setCellValue("Amount")
                val detail = sheet.createRow(3)
                detail.createCell(2).setCellValue("Project | ABC\nReview")
                val amount = detail.createCell(3)
                amount.cellFormula = "10+2.5"
                amount.cellStyle = workbook.createCellStyle().apply {
                    dataFormat = workbook.createDataFormat().getFormat("0.00")
                }
                workbook.creationHelper.createFormulaEvaluator().evaluateFormulaCell(amount)
                workbook.createSheet("Empty")
                file.outputStream().use(workbook::write)
            }
            val result = ExcelToMarkdownConverter.convert(file)
            assertEquals(2, result.sheetCount)
            assertTrue(result.markdown.startsWith("## July " + "\\#draft" + "\n\n| Item | Amount |"))
            assertTrue(result.markdown.contains("| Project \\| ABC<br>Review | 12.50 |"))
            assertTrue(result.markdown.endsWith("## Empty\n\n_No data._\n"))
        } finally {
            file.delete()
        }
    }
}
