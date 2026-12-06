package com.swiffle.app.ui.canvas

import com.swiffle.app.ai.client.DictionaryDefinition
import com.swiffle.app.ai.client.DictionaryEvidence
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DictionaryBriefMeaningTest {
    @Test fun oneMeaningWithItsOwnExample() {
        val entry = DictionaryEvidence("bank", listOf(
            DictionaryDefinition("noun", "The edge of a river.", "We sat on the bank."),
            DictionaryDefinition("noun", "A financial institution.", "I visited the bank."),
        ), "https://en.wiktionary.org/wiki/bank", null)
        assertEquals(DictionaryBriefMeaning("Bank: The edge of a river.", "We sat on the bank."), entry.briefMeaning())
    }

    @Test fun missingExampleDoesNotBorrowOneFromAnotherSense() {
        val entry = DictionaryEvidence("bank", listOf(
            DictionaryDefinition("noun", "The edge of a river."),
            DictionaryDefinition("noun", "A financial institution.", "I visited the bank."),
        ), "https://en.wiktionary.org/wiki/bank", null)
        assertNull(entry.briefMeaning().example)
    }
}
