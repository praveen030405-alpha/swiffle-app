package com.swiffle.app.ui.convert

import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class ScanPageReviewTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun dragCornerChangesOnlyItsNormalizedPositionAndKeepsQuadValid() {
        val demo = Bitmap.createBitmap(200, 300, Bitmap.Config.ARGB_8888)
        var updated: List<Offset>? = null
        compose.setContent {
            Box(Modifier.size(270.dp, 380.dp)) {
                var corners by remember { mutableStateOf(ScanPerspective.fullFrame) }
                ScanCornerEditor(demo, corners, enabled = true, onCornersChanged = {
                    corners = it
                    updated = it
                })
            }
        }
        compose.onNodeWithTag("scan_corner_0").assertIsDisplayed().performTouchInput {
            swipe(center, center + Offset(38f, 48f), durationMillis = 220)
        }
        compose.runOnIdle {
            val actual = requireNotNull(updated)
            assertTrue(actual.first().x > 0f && actual.first().y > 0f)
            assertTrue(actual.drop(1) == ScanPerspective.fullFrame.drop(1))
            assertTrue(ScanPerspective.valid(actual))
        }
    }
}
