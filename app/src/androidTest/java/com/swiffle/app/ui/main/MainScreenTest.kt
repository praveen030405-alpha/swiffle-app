package com.swiffle.app.ui.main

import androidx.activity.ComponentActivity
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import com.swiffle.app.theme.Maroon500
import com.swiffle.app.theme.OrigamiPDFTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

/** Smoke test for the shared app theme in an Android window. */
class MainScreenTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun sharedThemeUsesReadableCeriseAndRendersContent() {
        var primary = androidx.compose.ui.graphics.Color.Unspecified
        compose.setContent {
            OrigamiPDFTheme(darkTheme = false) {
                primary = MaterialTheme.colorScheme.primary
                Text("Swiffle")
            }
        }
        compose.onNodeWithText("Swiffle").assertExists()
        compose.runOnIdle { assertEquals(Maroon500, primary) }
    }
}
