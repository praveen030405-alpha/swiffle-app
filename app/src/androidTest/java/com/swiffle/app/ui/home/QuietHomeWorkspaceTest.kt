package com.swiffle.app.ui.home

import android.net.Uri
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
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
}
