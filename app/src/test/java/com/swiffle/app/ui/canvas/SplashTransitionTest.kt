package com.swiffle.app.ui.canvas

import androidx.compose.ui.graphics.Color
import com.swiffle.app.ui.components.SplashCerise
import com.swiffle.app.ui.splash.launchSplashBackground
import com.swiffle.app.ui.splash.launchSplashOpacity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SplashTransitionTest {
    @Test
    fun startsAtNativeCeriseAndFadesToOpaqueBlackBeforeRevealingDestination() {
        assertEquals(SplashCerise, launchSplashBackground(0f))
        val midColor = launchSplashBackground(0.33f)
        assertTrue(midColor.red > Color.Black.red && midColor.red < SplashCerise.red)
        assertEquals(Color.Black, launchSplashBackground(0.66f))
        assertEquals(1f, launchSplashOpacity(0.33f), 0.001f)
        assertEquals(1f, launchSplashOpacity(0.66f), 0.001f)
        assertTrue(launchSplashOpacity(0.83f) in 0.49f..0.51f)
        assertEquals(0f, launchSplashOpacity(1f), 0.001f)
    }
}
