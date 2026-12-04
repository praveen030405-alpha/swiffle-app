package com.swiffle.app.theme

import android.content.res.Configuration
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.Density
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import kotlin.math.max
import kotlin.math.min

class SystemAppearanceTest {
    @get:Rule val compose = createComposeRule()

    @Test fun followsUpdatedSystemAppearanceAndPreservesLargeText() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val previous = ThemeManager.themeMode.value
        val night = mutableStateOf(false)
        val found = mutableListOf<Triple<Boolean, Float, Float>>()
        try {
            ThemeManager.setThemeMode(context, ThemeMode.SYSTEM)
            compose.setContent {
                val config = Configuration(LocalConfiguration.current).apply {
                    uiMode = (uiMode and Configuration.UI_MODE_NIGHT_MASK.inv()) or
                        (if (night.value) Configuration.UI_MODE_NIGHT_YES else Configuration.UI_MODE_NIGHT_NO)
                }
                CompositionLocalProvider(LocalConfiguration provides config, LocalDensity provides Density(2f, 1.5f)) {
                    OrigamiPDFTheme {
                        val font = LocalDensity.current.fontScale
                        val fg = MaterialTheme.colorScheme.onPrimary.luminance()
                        val bg = MaterialTheme.colorScheme.primary.luminance()
                        val contrast = (max(fg, bg) + .05f) / (min(fg, bg) + .05f)
                        val actual = SwiffleTheme.colors.isDark
                        SideEffect { found.add(Triple(actual, font, contrast)) }
                    }
                }
            }
            compose.runOnIdle {
                assertEquals(false, found.last().first)
                assertEquals(1.5f, found.last().second, .001f)
                assertTrue(found.last().third >= 4.5f)
                night.value = true
            }
            compose.runOnIdle {
                assertEquals(true, found.last().first)
                assertTrue(found.last().third >= 4.5f)
                ThemeManager.setThemeMode(context, ThemeMode.LIGHT)
            }
            compose.runOnIdle { assertEquals(false, found.last().first) }
        } finally {
            ThemeManager.setThemeMode(context, previous)
        }
    }
}
