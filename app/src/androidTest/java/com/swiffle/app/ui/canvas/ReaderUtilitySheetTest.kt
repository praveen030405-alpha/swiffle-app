package com.swiffle.app.ui.canvas

import android.net.Uri
import androidx.activity.ComponentActivity
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertIsDisplayed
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
    fun dockKeepsAllThreeControlsReachableAndRoutesActions() {
        var action = ""
        val editing = mutableStateOf(false)
        compose.setContent {
            OrigamiPDFTheme(darkTheme = true) {
                PdfBottomDock(true, 12, 250, true, isEditMode = editing.value,
                    onOpenThumbnails = { action = "pages" },
                    onOpenJumpSheet = { action = "jump" },
                    onToggleEditMode = { editing.value = !editing.value })
            }
        }
        compose.onNodeWithTag("pdf_reader_pages").assertIsDisplayed().performClick()
        compose.runOnIdle { assertEquals("pages", action) }
        compose.onNodeWithTag("pdf_reader_goto").assertIsDisplayed().performClick()
        compose.runOnIdle { assertEquals("jump", action) }
        compose.onNodeWithTag("pdf_reader_edit").assertIsDisplayed().performClick()
        compose.onNodeWithContentDescription("Exit PDF editing").assertIsDisplayed()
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
