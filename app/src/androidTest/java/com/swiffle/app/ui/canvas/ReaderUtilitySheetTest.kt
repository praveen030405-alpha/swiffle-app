package com.swiffle.app.ui.canvas

import android.net.Uri
import androidx.activity.ComponentActivity
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.unit.dp
import com.swiffle.app.ai.SwiffleAiStreamEvent
import kotlinx.coroutines.flow.flowOf
import com.swiffle.app.theme.OrigamiPDFTheme
import com.swiffle.app.ui.settings.AboutSwiffleSubpage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class ReaderUtilitySheetTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun wordAnswerShowsGeneralMeaningAndKeepsTheDocumentChatWhenMinimized() {
        val request = mutableStateOf(requireNotNull(PdfSelectionAsk.from("manifest")).copy(sourcePage = 2))
        val minimized = mutableStateOf(false)
        val history = mutableStateListOf<PdfSelectionExchange>()
        val queries = mutableListOf<PdfSelectionModelInput>()
        compose.setContent {
            OrigamiPDFTheme(darkTheme = false) {
                key(request.value) {
                    val current = request.value
                    PdfAskSwiffleCloud(
                        current, backdrop = null, minimized = minimized.value,
                        onMinimize = { minimized.value = true }, onRestore = { minimized.value = false },
                        onDockVisibilityChange = {}, thinkingBottomInset = 0.dp, answerBottomInset = 0.dp,
                        history = history,
                        queryModel = { input ->
                            queries.add(input)
                            val answer = if (current.excerpt == "manifest")
                                "Clearly evident or obvious.\n\n**Example:** Her disappointment was manifest on her face."
                            else "Done carefully and with great attention to detail."
                            flowOf(SwiffleAiStreamEvent.Completed(answer, "mock", 1))
                        },
                    )
                }
            }
        }
        compose.onNodeWithTag("ask_swiffle_definition_term").assertIsDisplayed()
        compose.onNodeWithText("Clearly evident or obvious.", substring = true).assertIsDisplayed()
        compose.onNodeWithText("Wiktionary source").assertDoesNotExist()
        compose.onNodeWithContentDescription("Minimize Swiffle AI").performClick()
        compose.onNodeWithTag("ask_swiffle_resume").assertIsDisplayed()
        compose.onNodeWithTag("ask_swiffle_definition_term").assertDoesNotExist()
        compose.onNodeWithTag("ask_swiffle_resume").performClick()
        compose.onNodeWithTag("ask_swiffle_definition_term").assertIsDisplayed()
        compose.runOnIdle { assertEquals(1, queries.size) }
        compose.onNodeWithContentDescription("Minimize Swiffle AI").performClick()
        compose.runOnIdle {
            request.value = requireNotNull(PdfSelectionAsk.from("meticulous")).copy(sourcePage = 4)
            minimized.value = false
        }
        compose.onNodeWithText("Done carefully and with great attention to detail.", substring = true).assertIsDisplayed()
        compose.onNodeWithText("Earlier in this chat").assertExists()
        compose.runOnIdle {
            assertEquals(2, history.size)
            assertEquals(2, queries.size)
            assertTrue(queries.all { it.documentContext == null })
            assertTrue(queries.last().prompt.endsWith("meticulous"))
            assertTrue(!queries.last().prompt.contains("manifest"))
        }
    }

    @Test
    fun dictionaryCreditsAreAvailableInAbout() {
        compose.setContent {
            OrigamiPDFTheme(darkTheme = false) {
                AboutSwiffleSubpage(onBack = {})
            }
        }
        compose.onNodeWithText("Dictionary credits").assertIsDisplayed()
        compose.onNodeWithText("CC BY-SA license").assertIsDisplayed()
    }

    @Test
    fun selectingASentenceOffersActionsBeforeAskingAnyProvider() {
        val request = requireNotNull(PdfSelectionAsk.from("The updated policy applies to all staff."))
        compose.setContent {
            OrigamiPDFTheme(darkTheme = false) {
                PdfAskSwiffleCloud(
                    request, backdrop = null, minimized = false, onMinimize = {},
                    onDockVisibilityChange = {}, thinkingBottomInset = 0.dp, answerBottomInset = 0.dp,
                )
            }
        }
        compose.onNodeWithText("What would you like to do with this text?").assertIsDisplayed()
        compose.onNodeWithText("Explain").assertIsDisplayed()
        compose.onNodeWithText("Summarize").assertIsDisplayed()
        compose.onNodeWithText("Swiffle AI is thinking").assertDoesNotExist()
    }

    @Test
    fun checkingCurrentRulesShowsTheEditableQueryBeforeSending() {
        val text = "Calculate the GST payable on ₹20,000."
        val request = requireNotNull(PdfSelectionAsk.from(text))
        compose.setContent {
            OrigamiPDFTheme(darkTheme = false) {
                PdfAskSwiffleCloud(
                    request, backdrop = null, minimized = false, onMinimize = {},
                    onDockVisibilityChange = {}, thinkingBottomInset = 0.dp, answerBottomInset = 0.dp,
                )
            }
        }
        compose.onNodeWithText("Check current rules").performClick()
        compose.onNodeWithTag("ask_swiffle_provision_query").assertIsDisplayed()
        compose.onNodeWithText("Cancel").performClick()
        compose.onNodeWithTag("ask_swiffle_provision_query").assertDoesNotExist()
        compose.onNodeWithText("Use given rules").assertIsDisplayed()
    }

    @Test
    fun replyAuroraHoldsFiveSecondsAndFadesOverTheNextFive() {
        val request = mutableStateOf(PdfResponseAuroraPhase.Streaming)
        lateinit var opacity: androidx.compose.runtime.State<Float>
        compose.mainClock.autoAdvance = false
        try {
            compose.setContent {
                opacity = rememberPdfResponseAuroraOpacity(0, request.value, motionEnabled = true)
            }
            compose.mainClock.advanceTimeByFrame()
            compose.runOnIdle { assertEquals(1f, opacity.value, .01f) }
            compose.runOnIdle { request.value = PdfResponseAuroraPhase.Complete }
            compose.mainClock.advanceTimeBy(4_920)
            compose.runOnIdle { assertEquals(1f, opacity.value, .01f) }
            compose.mainClock.advanceTimeBy(2_580)
            compose.runOnIdle { assertTrue(opacity.value > .01f && opacity.value < .99f) }
            compose.mainClock.advanceTimeBy(2_700)
            compose.runOnIdle { assertEquals(0f, opacity.value, .01f) }
        } finally {
            compose.mainClock.autoAdvance = true
        }
    }

    @Test
    fun managedAiParsesRealSseRecordsWithoutLeakingProviderMetadata() {
        val raw = """
            : ping
            event: status
            data: {"phase":"reasoning"}

            event: delta
            data: {"text":
            data: "Grounded answer"}

            event: done
            data: {"finishReason":"stop"}

        """.trimIndent() + "\n\n"
        val events = mutableListOf<String>()
        com.swiffle.app.ai.client.readManagedAiSse(raw.reader().buffered()) { type, data ->
            events.add(type + ":" + when (type) {
                "status" -> data.getString("phase")
                "delta" -> data.getString("text")
                else -> data.getString("finishReason")
            })
            true
        }
        assertEquals(listOf("status:reasoning", "delta:Grounded answer", "done:stop"), events)
    }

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
        compose.setContent {
            OrigamiPDFTheme(darkTheme = true) {
                PdfBottomDock(true, true,
                    onOpenThumbnails = { action = "pages" },
                    onZoomIn = { action = "in" },
                    onZoomOut = { action = "out" },
                    onOpenReadingMode = { action = "mode" })
            }
        }
        compose.onNodeWithTag("pdf_reader_unified_pill").assertIsDisplayed()
        compose.onNodeWithTag("pdf_reader_page_controls").assertDoesNotExist()
        compose.onNodeWithTag("pdf_reader_zoom_controls").assertDoesNotExist()
        compose.onNodeWithText("12 / 250").assertDoesNotExist()
        compose.onNodeWithTag("pdf_reader_goto").assertDoesNotExist()
        compose.onNodeWithTag("pdf_reader_previous").assertDoesNotExist()
        compose.onNodeWithTag("pdf_reader_pages").assertIsDisplayed().performClick()
        compose.runOnIdle { assertEquals("pages", action) }
        compose.onNodeWithTag("pdf_reader_next").assertDoesNotExist()
        compose.onNodeWithTag("pdf_reader_zoom_in").assertIsDisplayed().performClick()
        compose.runOnIdle { assertEquals("in", action) }
        compose.onNodeWithTag("pdf_reader_zoom_out").assertIsDisplayed().performClick()
        compose.runOnIdle { assertEquals("out", action) }
        compose.onNodeWithTag("pdf_reader_mode").assertIsDisplayed().performClick()
        compose.runOnIdle { assertEquals("mode", action) }
    }

    @Test
    fun readingModeSheetAppliesAndReopensWithTheSelectedChoice() {
        val open = mutableStateOf(false)
        val mode = mutableStateOf(PdfReadingMode.ORIGINAL)
        compose.setContent {
            OrigamiPDFTheme(darkTheme = false) {
                PdfBottomDock(visible = !open.value, isDark = false,
                    onOpenReadingMode = { open.value = true })
                PdfReadingModeSheet(open.value, mode.value, false,
                    onSelect = { mode.value = it }, onDismiss = { open.value = false })
            }
        }
        compose.onNodeWithTag("pdf_reader_mode").performClick()
        compose.onNodeWithTag("pdf_reading_mode_original").assertIsSelected()
        compose.onNodeWithTag("pdf_reading_mode_night").assertIsDisplayed().performClick()
        compose.onNodeWithTag("pdf_reading_mode_sheet").assertDoesNotExist()
        compose.runOnIdle { assertEquals(PdfReadingMode.NIGHT, mode.value) }
        compose.onNodeWithTag("pdf_reader_mode").performClick()
        compose.onNodeWithTag("pdf_reading_mode_night").assertIsSelected()
        compose.onNodeWithTag("pdf_reading_mode_sepia").performClick()
        compose.runOnIdle { assertEquals(PdfReadingMode.SEPIA, mode.value) }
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
        compose.onNodeWithContentDescription("Close Page navigator").assertDoesNotExist()
        compose.onNodeWithContentDescription("Dismiss Page navigator").performClick()
        compose.onNodeWithText("Page navigator").assertDoesNotExist()
    }

    @Test
    fun navigatorKeepsGridScrollingAndTracksTheHandleBeforeTheFingerLifts() {
        val visible = mutableStateOf(true)
        compose.setContent {
            OrigamiPDFTheme(darkTheme = true) {
                PdfOutlineSheet(visible.value, 180, 1, 0.71f, true, emptyMap(), emptyList(),
                    onSelectPage = {}, onDismiss = { visible.value = false })
            }
        }
        compose.onNodeWithContentDescription("Close Page navigator").assertDoesNotExist()
        val viewport = compose.onNodeWithTag("pdf_outline_grid")
        viewport.assertIsDisplayed().performTouchInput { swipeUp() }
        compose.onNodeWithContentDescription("Page 1, current page").assertDoesNotExist()

        val sheet = compose.onNodeWithTag("pdf_outline_sheet")
        val handle = compose.onNodeWithTag("pdf_outline_drag_handle")
        val restingTop = sheet.fetchSemanticsNode().positionInRoot.y
        val moveDistance = with(compose.density) { 108.dp.toPx() }
        val movementFloor = with(compose.density) { 36.dp.toPx() }
        handle.performTouchInput {
            down(center)
            moveBy(Offset(0f, moveDistance), delayMillis = 120)
        }
        assertTrue(sheet.fetchSemanticsNode().positionInRoot.y > restingTop + movementFloor)
        assertTrue(visible.value)
        handle.performTouchInput { up() }
        sheet.assertDoesNotExist()
    }

}
