package com.swiffle.app.ui.convert

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.swiffle.app.theme.OrigamiPDFTheme
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class ScanPageReviewTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun allReviewActionsAreVisibleAndChromeFollowsLightAndDarkAtLargeFont() {
        val demo = Bitmap.createBitmap(80, 100, Bitmap.Config.ARGB_8888).apply {
            eraseColor(android.graphics.Color.WHITE)
        }
        val file = File.createTempFile("scan_review_readability", ".jpg", compose.activity.cacheDir)
        file.outputStream().use { demo.compress(Bitmap.CompressFormat.JPEG, 95, it) }
        demo.recycle()
        val dark = mutableStateOf(false)
        try {
            compose.setContent {
                val density = LocalDensity.current.density
                CompositionLocalProvider(LocalDensity provides Density(density, 1.6f)) {
                    OrigamiPDFTheme(darkTheme = dark.value) {
                        Box(Modifier.width(320.dp).fillMaxHeight()) {
                            ScanPageReview(Uri.fromFile(file), onRetake = {}, onAddPage = {},
                                initialCorners = ScanPerspective.fullFrame)
                        }
                    }
                }
            }
            val review = compose.onNodeWithTag("scan_page_review")
            compose.onNodeWithTag("scan_review_retake").assertIsDisplayed()
            compose.onNodeWithTag("scan_review_original").assertIsDisplayed()
            compose.onNodeWithTag("scan_review_add").assertIsDisplayed()
            assertTrue(review.captureToImage().toPixelMap()[1, 32].red > 0.85f)
            compose.runOnIdle { dark.value = true }
            compose.onNodeWithTag("scan_review_add").assertIsDisplayed()
            assertTrue(review.captureToImage().toPixelMap()[1, 32].red < 0.20f)
        } finally {
            file.delete()
        }
    }

    @Test
    fun cameraOpensWithCroppedPreviewAndStillAllowsExpansionAndResize() {
        val photo = File.createTempFile("scan_review_tracked", ".jpg", compose.activity.cacheDir)
        val source = Uri.fromFile(photo)
        val image = Bitmap.createBitmap(1200, 1600, Bitmap.Config.ARGB_8888)
        image.eraseColor(android.graphics.Color.WHITE) // Weak edges: retain the shutter observation.
        photo.outputStream().use { image.compress(Bitmap.CompressFormat.JPEG, 95, it) }
        image.recycle()
        val accepted = java.util.concurrent.atomic.AtomicReference<Uri?>()
        try {
            compose.setContent {
                OrigamiPDFTheme {
                    ScanPageReview(source, onRetake = {}, onAddPage = { accepted.set(it) },
                        shutterCorners = listOf(Offset(.2f, .2f), Offset(.8f, .2f),
                            Offset(.8f, .8f), Offset(.2f, .8f)), startWithPreview = true)
                }
            }
            compose.waitUntil(5_000) {
                runCatching { compose.onNodeWithTag("scan_edited_preview").assertIsDisplayed() }.isSuccess
            }
            compose.onNodeWithTag("scan_tool_crop").performClick()
            compose.onNodeWithTag("scan_crop_full_page").assertIsEnabled()
            compose.onNodeWithTag("scan_tool_size").performClick()
            compose.onNodeWithTag("scan_size_compact").performScrollTo().performClick()
            compose.onNodeWithTag("scan_review_add").performClick()
            compose.waitUntil(8_000) { accepted.get() != null }
            val output = requireNotNull(accepted.get())
            assertTrue(output != source)
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            compose.activity.contentResolver.openInputStream(output).use { BitmapFactory.decodeStream(it, null, bounds) }
            assertTrue(bounds.outWidth in 718..722)
            assertTrue(bounds.outHeight in 958..962)
            assertTrue(photo.exists())
        } finally {
            accepted.get()?.takeIf { it != source }?.let { compose.activity.contentResolver.delete(it, null, null) }
            photo.delete()
        }
    }

    @Test
    fun fullPageExpandsBeyondTheSuggestionAndKeepsTheOriginalImage() {
        val photo = File.createTempFile("scan_review_full", ".jpg", compose.activity.cacheDir)
        val image = Bitmap.createBitmap(80, 100, Bitmap.Config.ARGB_8888)
        photo.outputStream().use { image.compress(Bitmap.CompressFormat.JPEG, 95, it) }
        image.recycle()
        val source = Uri.fromFile(photo)
        var accepted: Uri? = null
        try {
            compose.setContent {
                OrigamiPDFTheme {
                    ScanPageReview(source, onRetake = {}, onAddPage = { accepted = it },
                        initialCorners = listOf(Offset(.15f, .15f), Offset(.85f, .15f), Offset(.85f, .85f), Offset(.15f, .85f)))
                }
            }
            val full = compose.onNodeWithTag("scan_crop_full_page")
            compose.waitUntil(5_000) { runCatching { full.assertIsEnabled() }.isSuccess }
            full.performClick()
            compose.onNodeWithTag("scan_review_add").performClick()
            compose.runOnIdle { assertEquals(source, accepted) }
        } finally { photo.delete() }
    }

    @Test
    fun cameraReviewAppliesChosenFilterAndSizeToThePageItAdds() {
        val photo = File.createTempFile("scan_review_finishing", ".jpg", compose.activity.cacheDir)
        val image = Bitmap.createBitmap(1800, 900, Bitmap.Config.ARGB_8888).apply {
            eraseColor(android.graphics.Color.rgb(195, 62, 94))
        }
        photo.outputStream().use { image.compress(Bitmap.CompressFormat.JPEG, 95, it) }
        image.recycle()
        val source = Uri.fromFile(photo)
        val accepted = java.util.concurrent.atomic.AtomicReference<Uri?>()
        try {
            compose.setContent {
                OrigamiPDFTheme {
                    ScanPageReview(source, onRetake = {}, onAddPage = { accepted.set(it) },
                        initialCorners = ScanPerspective.fullFrame)
                }
            }
            val filters = compose.onNodeWithTag("scan_tool_filters")
            compose.waitUntil(5_000) { runCatching { filters.assertIsEnabled() }.isSuccess }
            filters.performClick()
            // The filter strip can scroll, but Grayscale need not be visible on narrow screens.
            compose.onNodeWithTag("scan_filter_grayscale").performScrollTo().performClick()
            compose.onNodeWithTag("scan_tool_size").performClick()
            compose.onNodeWithTag("scan_size_compact").performScrollTo().performClick()
            compose.waitUntil(5_000) {
                runCatching { compose.onNodeWithTag("scan_edited_preview").assertIsDisplayed() }.isSuccess
            }
            compose.onNodeWithTag("scan_review_add").performClick()
            compose.waitUntil(8_000) { accepted.get() != null }
            val output = requireNotNull(accepted.get())
            val decoded = compose.activity.contentResolver.openInputStream(output).use { BitmapFactory.decodeStream(it) }!!
            try {
                assertEquals(1600, decoded.width)
                assertEquals(800, decoded.height)
                val center = decoded.getPixel(800, 400)
                assertTrue(kotlin.math.abs(android.graphics.Color.red(center) - android.graphics.Color.green(center)) < 3)
                assertTrue(photo.exists())
            } finally { decoded.recycle() }
        } finally {
            accepted.get()?.takeIf { it != source }?.let { compose.activity.contentResolver.delete(it, null, null) }
            photo.delete()
        }
    }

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
