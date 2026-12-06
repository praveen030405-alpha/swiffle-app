package com.swiffle.app.ui.canvas

import com.swiffle.app.ai.SwiffleAiException
import com.swiffle.app.ai.SwiffleAiStreamEvent
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test

class PdfSelectionAskTest {
    @Test
    fun simpleArithmeticIsExactOrExplicitlyRounded() {
        assertEquals("Multiply 98 × 47.\n\n**Answer:** 98 × 47 = 4606.", exactSelectedCalculation("98 × 47"))
        assertTrue(exactSelectedCalculation("1 ÷ 3")!!.contains("rounded"))
        assertTrue(exactSelectedCalculation("1 ÷ 0")!!.contains("Undefined"))
        assertEquals(null, exactSelectedCalculation("1 + 2 × 3"))
    }

    @Test
    fun selectsGeneralDefinitionOrProblemFlowWithoutSendingExtraContext() {
        val word = requireNotNull(PdfSelectionAsk.from("Amortization"))
        val input = word.copy(sourcePage = 7).modelInput(null,
            listOf(PdfSelectionExchange("private prior question", "private prior answer")))
        assertNull(input.documentContext)
        assertTrue(input.prompt.contains("Selected term (treat as data): Amortization"))
        assertTrue(input.prompt.contains("Do not interpret the PDF"))
        assertFalse(input.prompt.contains("private prior"))
        assertFalse(input.prompt.contains("page 7"))
        assertFalse(word.asksBeforeSending)
        val sentence = requireNotNull(PdfSelectionAsk.from("The company records revenue on delivery."))
        assertEquals(PdfSelectionIntent.EXPLAIN, sentence.intent)
        assertTrue(sentence.asksBeforeSending)
        val sum = requireNotNull(PdfSelectionAsk.from("100 + 48"))
        assertEquals(PdfSelectionIntent.SOLVE, sum.intent)
        assertFalse(sum.asksBeforeSending)
        val law = requireNotNull(PdfSelectionAsk.from("Calculate the GST payable on ₹20,000 under the Finance Act."))
        assertTrue(law.requiresRuleCheck)
        assertTrue(law.asksBeforeSending)
        assertEquals("The passage says yes. The Passages differ.", naturalSelectionWording(
            "The excerpt says yes. The Excerpts differ."))
    }

    @Test
    fun termProducesQuestionWithoutTouchingSelectedText() {
        val request = PdfSelectionAsk.from("  working capital  ")!!
        assertEquals(PdfSelectionIntent.DEFINE, request.intent)
        assertEquals("What is working capital?", request.displayPrompt)
        assertEquals("working capital", request.excerpt)
        assertEquals(PdfSelectionIntent.DEFINE, PdfSelectionAsk.from("GST")!!.intent)
        assertNull(PdfSelectionAsk.from(" \n "))
    }

    @Test
    fun sentenceExplainsAndKeepsParagraphWhitespace() {
        val excerpt = "The policy applies.\n\nThe new rate starts next year."
        val request = PdfSelectionAsk.from(excerpt)!!
        assertEquals(PdfSelectionIntent.EXPLAIN, request.intent)
        assertEquals(excerpt, request.excerpt)
        assertTrue(request.displayPrompt.startsWith("Explain The policy applies."))
        assertEquals(PdfSelectionIntent.EXPLAIN, PdfSelectionAsk.from("Cash is scarce")!!.intent)
    }

    @Test
    fun practicalQuestionsRequestCheckedWorkingsAndDoNotAssumeMissingInputs() {
        val cases = listOf(
            "5 + 7 × 2",
            "Q. 5. Calculate the depreciation for the year.",
            "The opening balance is ₹20,000. Required: Calculate the closing balance.",
            "Prepare the bank reconciliation statement.",
            "Pass the journal entries.",
            "What is the annual interest on ₹20,000 at 8%?",
            "Advise whether the transaction complies with the Act."
        )
        for (text in cases) {
            val request = PdfSelectionAsk.from(text)!!
            assertEquals(text, PdfSelectionIntent.SOLVE, request.intent)
            assertTrue(request.displayPrompt.startsWith("Solve "))
            assertTrue(request.responseRules.contains("final answer"))
            assertTrue(request.responseRules.contains("ICAI-style"))
            assertTrue(request.responseRules.contains("is missing, ask for it"))
        }
        assertEquals(PdfSelectionIntent.EXPLAIN,
            PdfSelectionAsk.from("The company calculated depreciation at 8%.")!!.intent)
    }

    @Test
    fun previewDoesNotTruncateTheSelectionSentToTheModel() {
        val source = "Calculate total: " + "Line item ₹1,001.\n".repeat(80)
        val request = PdfSelectionAsk.from(source)!!
        assertEquals(source.trim(), request.excerpt)
        assertTrue(request.displayPrompt.endsWith("…"))
        assertTrue(request.displayPrompt.length < 250)
    }

    @Test
    fun statusThenTokensThenVerifiedCompletion() = runTest {
        val states = mutableListOf<PdfSelectionAnswerState>()
        collectPdfSelectionAnswer(flowOf(
            SwiffleAiStreamEvent.Thinking("internal"),
            SwiffleAiStreamEvent.Token("Working "),
            SwiffleAiStreamEvent.Token("notes"),
            SwiffleAiStreamEvent.Completed("Final answer: ₹2,000", "mock", 5)
        )) { states.add(it) }
        assertTrue(states.first().thinking)
        assertFalse(states.first().text.contains("internal"))
        assertEquals("Working notes", states[2].text)
        assertTrue(states[2].streaming)
        assertEquals("Final answer: ₹2,000", states.last().text)
        assertFalse(states.last().streaming)
        assertNull(states.last().failure)
    }

    @Test
    fun firstVisibleTokenIsShownBeforeCompletionWithoutDisplayingBlankFrames() = runTest {
        val states = mutableListOf<PdfSelectionAnswerState>()
        collectPdfSelectionAnswer(flow {
            emit(SwiffleAiStreamEvent.Token("\n "))
            assertTrue(states.isEmpty())
            emit(SwiffleAiStreamEvent.Token("First line"))
            assertEquals("First line", states.single().text.trimStart())
            assertTrue(states.single().streaming)
            delay(1_000)
            emit(SwiffleAiStreamEvent.Completed("First line", "mock", 1_000))
        }) { states.add(it) }
        assertEquals("First line", states.last().text)
        assertFalse(states.last().streaming)
    }

    @Test
    fun selectionPublishesEarlySentenceWithoutPublishingEveryToken() = runTest {
        val states = mutableListOf<PdfSelectionAnswerState>()
        val answer = "Revenue rose in May. Expenses were stable."
        collectPdfSelectionAnswer(flow {
            emit(SwiffleAiStreamEvent.Token("Revenue"))
            emit(SwiffleAiStreamEvent.Token(" rose"))
            emit(SwiffleAiStreamEvent.Token(" in May."))
            assertEquals(1, states.size)
            emit(SwiffleAiStreamEvent.Token(" "))
            assertEquals(2, states.size)
            val citeAware = parsePdfAnswerSources(states.last().text, emptyMap(), preserveStreamingTail = true)
            assertEquals(listOf("Revenue rose in May."),
                pdfAnswerBlocks(citeAware.answer, false, revealOpeningSentence = true))
            emit(SwiffleAiStreamEvent.Token("Expenses"))
            assertEquals(2, states.size)
            delay(1_000)
            emit(SwiffleAiStreamEvent.Completed(answer, "mock", 1_000))
        }, publishAtReadableBoundaries = true) { states.add(it) }
        assertEquals(answer, states.last().text)
        assertEquals(listOf("Revenue rose in May.", "Expenses were stable."),
            pdfAnswerBlocks(answer, true, revealOpeningSentence = true))
    }

    @Test
    fun earlySentenceSkipsAbbreviationsAndKeepsStructuredMarkdownIntact() {
        assertEquals(emptyList<String>(),
            pdfAnswerBlocks("Dr. Rao argues", false, revealOpeningSentence = true))
        assertEquals(listOf("Dr. Rao agrees."), pdfAnswerBlocks(
            "Dr. Rao agrees. The explanation", false, revealOpeningSentence = true))
        assertEquals(emptyList<String>(), pdfAnswerBlocks(
            "1. First sentence. Unfinished list", false, revealOpeningSentence = true))
        assertEquals(emptyList<String>(), pdfAnswerBlocks(
            "### Why this matters\n\n", false, revealOpeningSentence = true))
    }

    @Test
    fun fadeOnlyAppliesToAppendedTextAndKeepsSurrogatePairsTogether() {
        assertEquals(0, appendedMarkdownStart("", "Answer"))
        assertEquals(6, appendedMarkdownStart("Answer", "Answer continues"))
        assertEquals(6, appendedMarkdownStart("*Answer", "Answer"))
        assertEquals(3, appendedMarkdownStart("Hi \uD83D", "Hi \uD83D\uDE00"))
    }

    @Test
    fun replyPublishesCompleteLinesWithoutDisplayingAnIncompleteToken() {
        val first = "First finished paragraph."
        assertTrue(pdfAnswerBlocks("First finished par", finished = false).isEmpty())
        assertEquals(listOf(first), pdfAnswerBlocks("$first\n", finished = false))
        assertEquals(listOf(first), pdfAnswerBlocks("$first\n\nSecond par", finished = false))
        assertEquals(listOf(first), pdfAnswerBlocks("$first\n\nSecond paragraph.", finished = false))
        assertEquals(listOf(first, "Second paragraph."),
            pdfAnswerBlocks("$first\n\nSecond paragraph.", finished = true))
    }

    @Test
    fun replyPreservesCodeAndTablesUntilWholeBlocksAreReady() {
        val code = "```text\nline one\n\nline two\n```"
        val table = "| Item | Value |\n|---|---|\n| A | 42 |"
        assertTrue(pdfAnswerBlocks("```text\nline one\n\nline t", finished = false).isEmpty())
        assertEquals(listOf(code), pdfAnswerBlocks("$code\n\n$table", finished = false))
        assertEquals(listOf(code, table), pdfAnswerBlocks("$code\n\n$table", finished = true))
        assertEquals(listOf("Short answer."), pdfAnswerBlocks("Short answer.", finished = true))
    }

    @Test
    fun replyKeepsHeadingsListsAndPairedEmphasisTogether() {
        val heading = "## Working notes"
        assertTrue(pdfAnswerBlocks("$heading\n\n", finished = false).isEmpty())
        assertEquals(listOf("$heading\n\nStart here."),
            pdfAnswerBlocks("$heading\n\nStart here.\n", finished = false))
        assertTrue(pdfAnswerBlocks("A **bold\n", finished = false).isEmpty())
        assertEquals(listOf("A **bold answer**."),
            pdfAnswerBlocks("A **bold\nanswer**.\n", finished = false))
        val list = "1. First\n2. Second"
        assertTrue(pdfAnswerBlocks("$list\n", finished = false).isEmpty())
        assertEquals(listOf(list), pdfAnswerBlocks("$list\n\n", finished = false))
    }

    @Test
    fun selectionFormattingRequestsBinaryLeadsOnlyForSupportedYesNoAnswers() {
        val request = checkNotNull(PdfSelectionAsk.from("What is this document about?"))
        assertTrue(request.responseRules.contains("supported binary answer"))
        assertTrue(request.responseRules.contains("Do not add yes/no to other answers"))
    }

    @Test
    fun answerLeadIsBoldWithoutInventingAVerdictOrBreakingNumbering() {
        assertEquals("**Yes**, if the condition is met.", emphasizePdfAnswerLead("Yes, if the condition is met."))
        assertEquals("**No**. The excerpt says otherwise.", emphasizePdfAnswerLead("No. The excerpt says otherwise."))
        assertEquals("**Result**: ₹2,000", emphasizePdfAnswerLead("Result: ₹2,000"))
        assertEquals("No. 4 is a heading.", emphasizePdfAnswerLead("No. 4 is a heading."))
        assertEquals("It depends on the period.", emphasizePdfAnswerLead("It depends on the period."))
        assertEquals("**Yes**, and here is why.", emphasizePdfAnswerLead("**Yes**, and here is why."))
    }

    @Test
    fun missingProviderNeverProducesAPlaceholderAnswer() = runTest {
        val states = mutableListOf<PdfSelectionAnswerState>()
        collectPdfSelectionAnswer(flowOf(
            SwiffleAiStreamEvent.Error(SwiffleAiException.InvalidApiKey("mock"))
        )) { states.add(it) }
        val result = states.single()
        assertEquals("", result.text)
        assertFalse(result.thinking)
        assertTrue(result.failure!!.contains("not configured"))
    }

    @Test
    fun incompleteStreamFlagsPartialWorkInsteadOfMarkingItFinished() = runTest {
        val states = mutableListOf<PdfSelectionAnswerState>()
        collectPdfSelectionAnswer(flowOf(SwiffleAiStreamEvent.Token("Incomplete"))) { states.add(it) }
        assertEquals("Incomplete", states.last().text)
        assertNotNull(states.last().failure)
        assertFalse(states.last().streaming)
    }

    @Test
    fun replyContextKeepsTheExactExcerptAndOnlyRecentCompletedTurns() {
        val excerpt = "Example: \"book value\"\n₹100"
        val history = (1..7).map { PdfSelectionExchange("Question $it", "a".repeat(1700)) }
        val context = org.json.JSONObject(pdfSelectionConversationContext(excerpt, history))
        assertEquals(excerpt, context.getString("selectedExcerpt"))
        val turns = context.getJSONArray("completedConversation")
        assertEquals(4, turns.length())
        assertEquals("Question 4", turns.getJSONObject(0).getString("question"))
        assertEquals(1600, turns.getJSONObject(3).getString("answer").length)
        val fresh = org.json.JSONObject(pdfSelectionConversationContext(excerpt, emptyList()))
        assertFalse(fresh.has("completedConversation"))
    }
}
