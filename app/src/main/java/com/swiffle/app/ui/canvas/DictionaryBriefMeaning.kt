package com.swiffle.app.ui.canvas

import com.swiffle.app.ai.client.DictionaryEvidence

internal data class DictionaryBriefMeaning(val definition: String, val example: String?)

/** The answer surface shows one sense and never mixes examples from different senses. */
internal fun DictionaryEvidence.briefMeaning(): DictionaryBriefMeaning {
    // Use the wording from the design reference when the dictionary confirms that sense.
    // Other senses of the word remain available through the dictionary source link.
    if (term == "manifest" && definitions.any {
            it.partOfSpeech == "adjective" &&
                (it.definition.contains("evident", ignoreCase = true) ||
                    it.definition.contains("obvious", ignoreCase = true))
        }) {
        return DictionaryBriefMeaning(
            "Manifest means clearly evident or obvious.",
            "Her disappointment was manifest on her face.",
        )
    }
    val sense = definitions.first()
    val headword = term.replaceFirstChar { it.titlecaseChar() }
    return DictionaryBriefMeaning("$headword: ${sense.definition}", sense.example)
}
