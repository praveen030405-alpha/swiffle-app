package com.swiffle.app.ai

/**
 * The Developer API catalog tells us which IDs support text generation for a key,
 * but does not include prices. Intersect it with the official Standard Free Tier
 * text pricing list, never automatically opt a key in to a paid-only model.
 * https://aistudio.google.com/api-reference/models
 * https://aistudio.google.com/docs/pricing
 */
internal object GeminiTextRouting {
    const val MAX_CANDIDATES = 12
    private val standardText = listOf(
        "gemini-3.8-flash",
        "gemini-4-hydrogen",
        "gemini-3.6-flash",
        "gemini-3.5-flash-lite",
        "gemini-3.1-flash-lite",
        "gemini-3-flash-preview",
        "gemini-2.5-flash-lite"
    )

    /** A null catalog means discovery was temporarily unavailable, not no models. */
    fun candidates(catalog: Set<String>?, tier: SwiffleModelTier?, task: SwiffleAiTask): List<String> {
        val preference = when {
            tier == SwiffleModelTier.ULTRA ->
                listOf("gemini-4-hydrogen", "gemini-3.8-flash")
            tier == SwiffleModelTier.FLASH ||
                (tier == null && task in listOf(SwiffleAiTask.Translate, SwiffleAiTask.Explain)) ->
                listOf("gemini-3.5-flash-lite", "gemini-3.1-flash-lite")
            else -> emptyList()
        }
        return (preference + standardText).distinct()
            .filter { catalog == null || it in catalog }
            .take(MAX_CANDIDATES)
    }
}
