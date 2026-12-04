package com.swiffle.app.theme

import org.junit.Assert.assertEquals
import org.junit.Test

class ThemeModeTest {
    @Test fun newInstallsAndUnknownPreferencesUseSystem() {
        assertEquals(ThemeMode.SYSTEM, ThemeMode.fromKey(null))
        assertEquals(ThemeMode.SYSTEM, ThemeMode.fromKey("legacy"))
    }

    @Test fun savedExplicitOverridesAreNotReset() {
        assertEquals(ThemeMode.DARK, ThemeMode.fromKey("dark"))
        assertEquals(ThemeMode.LIGHT, ThemeMode.fromKey("light"))
        assertEquals(ThemeMode.SYSTEM, ThemeMode.fromKey("system"))
    }
}
