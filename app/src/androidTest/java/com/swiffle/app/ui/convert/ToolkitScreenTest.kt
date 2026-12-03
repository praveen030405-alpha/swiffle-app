package com.swiffle.app.ui.convert

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import com.swiffle.app.theme.OrigamiPDFTheme
import com.swiffle.app.ui.home.rememberHomeTokens
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class ToolkitScreenTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun threeConverterActionsAreDistinctAndReachable() {
        var opened = ""
        compose.setContent {
            OrigamiPDFTheme(darkTheme = true) {
                FluentToolsHubContent(
                    onBack = {},
                    onNavigateToImageToPdf = { opened = "images" },
                    onNavigateToPdfToMarkdown = { opened = "pdf" },
                    onNavigateToExcelToMarkdown = { opened = "excel" },
                    onStartSmartScan = {},
                    onStartIdCardScan = {},
                    onPickSinglePdf = {},
                    onPickMultiPdf = {},
                    onPickPdfForJpg = {},
                    onPickPdfToImport = {},
                    onPickPdfToPrint = {},
                    onPickOfficeFile = {},
                    tokens = rememberHomeTokens(isDark = true),
                    haptic = androidx.compose.ui.platform.LocalHapticFeedback.current,
                    context = androidx.compose.ui.platform.LocalContext.current
                )
            }
        }
        assertEquals(1, compose.onAllNodesWithText("PDF to Markdown").fetchSemanticsNodes().size)
        compose.onNodeWithTag("tool_card_img_pdf").assertIsDisplayed().performClick()
        compose.runOnIdle { assertEquals("images", opened) }
        compose.onNodeWithTag("tool_card_pdf_md").assertIsDisplayed().performClick()
        compose.runOnIdle { assertEquals("pdf", opened) }
        compose.onNodeWithTag("tool_card_excel_md").assertIsDisplayed().performClick()
        compose.runOnIdle { assertEquals("excel", opened) }
    }
}
