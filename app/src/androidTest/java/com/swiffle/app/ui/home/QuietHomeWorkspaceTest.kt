package com.swiffle.app.ui.home

import android.net.Uri
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import com.swiffle.app.theme.OrigamiPDFTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class QuietHomeWorkspaceTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun primaryAndToolsDispatchExistingActionsAndStarredFiltersLibrary() {
        val note = RecentFile(Uri.parse("content://test/notes.docx"), "Notes.docx", 0, 0L)
        val draft = RecentFile(Uri.parse("content://test/draft.docx"), "Draft.docx", 0, 0L)
        val opened = mutableListOf<String>()
        compose.setContent {
            OrigamiPDFTheme(darkTheme = false) {
                QuietHomeWorkspace(
                    files = listOf(note, draft), starredUris = setOf(note.uri.toString()), showRecentDocs = true,
                    userName = "Test", userEmail = null, avatarUrl = null,
                    onOpenPdf = { opened += "picker" }, onOpenTools = { opened += "tools" },
                    onOpenAi = {}, onOpenSettings = {}, onLogout = {},
                    onOpenDocument = { opened += it.name }, onToggleStar = {}, onRemove = {}
                )
            }
        }
        compose.onNodeWithTag("home_open_pdf").assertIsDisplayed().performClick()
        compose.onNodeWithText("Tools").performClick()
        compose.onNodeWithTag("home_document_list").performScrollToNode(hasText("Starred"))
        compose.onNodeWithText("Starred").performClick()
        compose.onNodeWithTag("home_document_list").performScrollToNode(hasText("Notes.docx"))
        compose.onNodeWithText("Draft.docx").assertDoesNotExist()
        compose.onNodeWithTag("document_row_Notes.docx").performClick()
        compose.runOnIdle { assertEquals(listOf("picker", "tools", "Notes.docx"), opened) }
    }

    @Test fun darkWorkplaceSearchExpandsFromHeaderAndCanBeClearedAndClosed() {
        val notes = RecentFile(Uri.parse("content://test/notes.docx"), "Notes.docx", 0, 0L)
        val draft = RecentFile(Uri.parse("content://test/draft.docx"), "Draft.docx", 0, 0L)
        compose.setContent {
            OrigamiPDFTheme(darkTheme = true) {
                QuietHomeWorkspace(listOf(notes, draft), setOf(notes.uri.toString()), true,
                    "Test", null, null, {}, {}, {}, {}, {}, {}, {}, {})
            }
        }
        val list = compose.onNodeWithTag("home_document_list")
        val search = compose.onNodeWithTag("home_search_input")
        compose.onNodeWithText("Swiffle Workplace").assertIsDisplayed()
        compose.onNodeWithTag("home_open_pdf").assertIsDisplayed()
        search.assertDoesNotExist()
        compose.onNodeWithTag("home_search_button").performClick()
        search.assertIsDisplayed().performTextInput("draft")
        search.performImeAction()
        list.performScrollToNode(hasText("Draft.docx"))
        compose.onNodeWithText("Notes.docx").assertDoesNotExist()
        compose.onNodeWithTag("home_search_clear").performClick()
        search.performImeAction()
        list.performScrollToNode(hasText("Notes.docx"))
        compose.onNodeWithTag("home_search_button").performClick()
        search.assertDoesNotExist()
        compose.onNodeWithText("Annotated").assertDoesNotExist()
    }
}
