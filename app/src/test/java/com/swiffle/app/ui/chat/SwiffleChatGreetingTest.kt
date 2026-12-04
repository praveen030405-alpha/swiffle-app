package com.swiffle.app.ui.chat

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class SwiffleChatGreetingTest {
    @Test fun greetsKnownUserByFirstNameAndTimeOfDay() {
        assertEquals("Good morning, Moonlit. What’s on your mind?", swiffleChatGreeting("  Moonlit Sky  ", 7))
        assertEquals("Hey Moonlit, what’s going on?", swiffleChatGreeting("Moonlit", 16))
        assertEquals("Hey Moonlit, what’s on your mind?", swiffleChatGreeting("Moonlit", 22))
    }

    @Test fun greetsGuestsWithoutGuessingTheirName() {
        assertEquals("What can I do for you today?", swiffleChatGreeting(null, 7))
        assertEquals("What are we working on today?", swiffleChatGreeting("  ", 14))
        assertFalse(swiffleChatGreeting("moonlit@example.test", 14).contains("moonlit"))
        assertFalse(swiffleChatGreeting("Moonlit123", 14, "moonlit123@example.test").contains("Moonlit123"))
        assertFalse(swiffleChatGreeting("Moonlit\nInjected", 14).contains("Injected"))
    }
}
