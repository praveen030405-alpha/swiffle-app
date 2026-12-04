package com.swiffle.app.ui.main

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertHasNoClickAction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import com.swiffle.app.theme.OrigamiPDFTheme
import com.swiffle.app.ui.chat.ObsidianChatHeroView
import com.swiffle.app.ui.chat.swiffleChatGreeting
import com.swiffle.app.ui.home.rememberHomeTokens
import org.junit.Rule
import org.junit.Test

class SwiffleChatWelcomeTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Test fun openingIsOneGreetingAndNotARequestShortcut() {
        val greeting = swiffleChatGreeting("Moonlit", 14)
        compose.setContent {
            OrigamiPDFTheme(darkTheme = false) {
                ObsidianChatHeroView(greeting = greeting, tokens = rememberHomeTokens(isDark = false))
            }
        }
        compose.onNodeWithTag("chat_welcome_greeting")
            .assertIsDisplayed().assertTextEquals("Hey Moonlit, what’s going on?").assertHasNoClickAction()
        compose.onNodeWithTag("chat_suggestion_summarize").assertDoesNotExist()
        compose.onNodeWithText("Extract and format document tables into clean data").assertDoesNotExist()
    }
}
