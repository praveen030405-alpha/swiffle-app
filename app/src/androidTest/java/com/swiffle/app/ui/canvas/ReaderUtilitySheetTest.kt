package com.swiffle.app.ui.canvas

import android.net.Uri
import androidx.activity.ComponentActivity
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import com.swiffle.app.theme.OrigamiPDFTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class ReaderUtilitySheetTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun jumpShowsAnErrorWithoutDismissingAndThenAcceptsValidPage() {
        val visible = mutableStateOf(true)
        var jumpedTo = 0
        compose.setContent {
            OrigamiPDFTheme(darkTheme = true) {
                PdfJumpBottomSheet(visible.value, 1, 3, true,
                    onJumpToPage = { jumpedTo = it }, onDismiss = { visible.value = false })
            }
        }
        compose.onNodeWithText("Go to page").assertIsDisplayed()
        compose.onNodeWithTag("pdf_jump_page_input").assertIsDisplayed().performTextReplacement("999")
        compose.onNodeWithTag("pdf_jump_submit").performClick()
        compose.onNodeWithText("Enter a page from 1 to 3.").assertExists()
        compose.runOnIdle { assertEquals(0, jumpedTo) }
        compose.onNodeWithTag("pdf_jump_page_input").performTextReplacement("2")
        compose.onNodeWithTag("pdf_jump_submit").performClick()
        compose.onNodeWithText("Go to page").assertDoesNotExist()
        compose.runOnIdle { assertEquals(2, jumpedTo) }
    }

    @Test
    fun dockKeepsPageAndZoomControlsReachableAndRoutesActions() {
        var action = ""
        val page = mutableStateOf(12)
        compose.setContent {
            OrigamiPDFTheme(darkTheme = true) {
                PdfBottomDock(true, page.value, 250, true,
                    onOpenThumbnails = { action = "pages" },
                    onPreviousPage = { action = "previous" },
                    onNextPage = { action = "next" },
                    onZoomIn = { action = "in" },
                    onZoomOut = { action = "out" })
            }
        }
        compose.onNodeWithTag("pdf_reader_page_controls").assertIsDisplayed()
        compose.onNodeWithTag("pdf_reader_zoom_controls").assertIsDisplayed()
        compose.onNodeWithText("12 / 250").assertDoesNotExist()
        compose.onNodeWithTag("pdf_reader_goto").assertDoesNotExist()
        compose.onNodeWithTag("pdf_reader_previous").assertIsDisplayed().performClick()
        compose.runOnIdle { assertEquals("previous", action) }
        compose.onNodeWithTag("pdf_reader_pages").assertIsDisplayed().performClick()
        compose.runOnIdle { assertEquals("pages", action) }
        compose.onNodeWithTag("pdf_reader_next").assertIsDisplayed().performClick()
        compose.runOnIdle { assertEquals("next", action) }
        compose.onNodeWithTag("pdf_reader_zoom_in").assertIsDisplayed().performClick()
        compose.runOnIdle { assertEquals("in", action) }
        compose.onNodeWithTag("pdf_reader_zoom_out").assertIsDisplayed().performClick()
        compose.runOnIdle { assertEquals("out", action) }
        compose.runOnIdle { page.value = 1 }
        compose.onNodeWithTag("pdf_reader_previous").assertIsNotEnabled()
        compose.runOnIdle { page.value = 250 }
        compose.onNodeWithTag("pdf_reader_next").assertIsNotEnabled()
    }

    @Test
    fun overflowHandsOffOnceToThePageScopedAskSheet() {
        val opened = mutableStateOf(false)
        val loading = mutableStateOf(true)
        var count = 0
        compose.setContent {
            OrigamiPDFTheme(darkTheme = false) {
                PdfHeaderToolbar(
                    "Reader test.pdf", Uri.EMPTY, visible = true, isDark = false,
                    onBack = {}, onOpenSearch = {}, onOpenGodVoice = {},
                    onOpenBookmarks = {}, onOpenToolkit = {}, onOpenDetails = {},
                    onOpenAskSwiffle = { count++; opened.value = true },
                )
                AskSwiffleBottomSheet(
                    visible = opened.value, selectedText = if (loading.value) "" else "Known page text",
                    isDark = false, activeSourcePage = 2, pageTextLoading = loading.value,
                    onDismiss = { opened.value = false }, onReadAloud = {},
                )
            }
        }
        repeat(2) {
            compose.runOnIdle { loading.value = true }
            compose.onNodeWithTag("pdf_reader_overflow").performClick()
            compose.onNodeWithTag("pdf_reader_ask").assertIsDisplayed().performClick()
            compose.onNodeWithTag("pdf_reader_ask").assertDoesNotExist()
            compose.onNodeWithTag("pdf_ask_sheet").assertIsDisplayed()
            compose.onNodeWithText("Preparing the active page…").assertIsDisplayed()
            compose.runOnIdle { loading.value = false }
            compose.onNodeWithText("Ask about the text on page 2.").assertIsDisplayed()
            compose.onNodeWithText("Summarize this document").assertDoesNotExist()
            compose.onNodeWithContentDescription("Close Ask Swiffle").performClick()
            compose.onNodeWithTag("pdf_ask_sheet").assertDoesNotExist()
        }
        compose.runOnIdle { assertEquals(2, count) }
    }

    @Test
    fun bookmarksTabStaysOpenWhenChangingFromManyPagesToOneSavedPage() {
        var selected = -1
        var dismissed = false
        compose.setContent {
            OrigamiPDFTheme(darkTheme = true) {
                PdfOutlineSheet(true, 180, 87, 0.71f, true, emptyMap(),
                    listOf(0, 2, 2, -1, 181), onSelectPage = { selected = it },
                    onDismiss = { dismissed = true })
            }
        }
        repeat(3) {
            compose.onNodeWithTag("pdf_outline_bookmarks").performClick()
            compose.onNodeWithContentDescription("Page 3").assertIsDisplayed()
            compose.onNodeWithContentDescription("Page 87, current page").assertDoesNotExist()
            compose.runOnIdle { assertEquals(false, dismissed) }
            compose.onNodeWithTag("pdf_outline_pages").performClick()
            compose.onNodeWithContentDescription("Page 87, current page").assertIsDisplayed()
        }
        compose.onNodeWithTag("pdf_outline_bookmarks").performClick()
        compose.onNodeWithContentDescription("Page 3").performClick()
        compose.runOnIdle {
            assertEquals(2, selected)
            assertEquals(true, dismissed)
        }
    }

    @Test
    fun detailsAndBookmarksAreReachableAndDismissBackToTheHost() {
        val open = mutableStateOf(1)
        compose.setContent {
            OrigamiPDFTheme(darkTheme = false) {
                PdfDetailsBottomSheet(open.value == 1, "Audit sample.pdf", Uri.EMPTY,
                    3, 595f, 842f, 0.71f, false, onDismiss = { open.value = 2 })
                PdfOutlineSheet(visible = open.value == 2, pageCount = 3, currentPage = 1,
                    pageAspectRatio = 0.71f, isDark = false, thumbBitmaps = emptyMap(),
                    bookmarkedPages = emptyList(), initialBookmarks = true,
                    onSelectPage = {}, onDismiss = { open.value = 0 })
            }
        }
        compose.onNodeWithText("Document details").assertIsDisplayed()
        compose.onNodeWithText("Audit sample.pdf").assertIsDisplayed()
        compose.onNodeWithContentDescription("Close Document details").performClick()
        compose.onNodeWithText("No bookmarks yet", substring = true).assertIsDisplayed()
        compose.onNodeWithContentDescription("Close Page navigator").performClick()
        compose.onNodeWithText("Page navigator").assertDoesNotExist()
    }
}
