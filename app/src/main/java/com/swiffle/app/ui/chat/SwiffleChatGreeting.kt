package com.swiffle.app.ui.chat

/** A single, stable greeting for a new session. No greeting becomes a chat message. */
internal fun swiffleChatGreeting(displayName: String?, hour: Int, email: String? = null): String {
    val safeName = displayName?.trim()?.takeUnless {
        it.isBlank() || '@' in it || it.equals(email?.substringBefore('@'), ignoreCase = true) ||
            it.any { ch -> ch.isISOControl() || Character.getType(ch) == Character.FORMAT.toInt() }
    }
    val firstName = safeName?.split(Regex("\\s+"), limit = 2)?.firstOrNull()
        ?.takeIf { it.length <= 30 && it.any(Char::isLetter) }
    return when (hour) {
        in 5..11 -> firstName?.let { "Good morning, $it. What’s on your mind?" }
            ?: "What can I do for you today?"
        in 12..17 -> firstName?.let { "Hey $it, what’s going on?" }
            ?: "What are we working on today?"
        else -> firstName?.let { "Hey $it, what’s on your mind?" }
            ?: "What’s on your mind?"
    }
}
