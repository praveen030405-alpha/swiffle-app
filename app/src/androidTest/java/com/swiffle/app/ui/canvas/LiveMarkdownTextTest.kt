package com.swiffle.app.ui.canvas

import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import kotlin.math.abs

@OptIn(ExperimentalTestApi::class)
class LiveMarkdownTextTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun appendedGlyphIsImmediatelyVisibleAndFadesWithoutDimmingExistingText() {
        val reply = mutableStateOf("M")
        compose.mainClock.autoAdvance = false
        compose.setContent {
            MaterialTheme {
                LiveMarkdownText(
                    reveal = true,
                    text = AnnotatedString(reply.value),
                    color = Color.Black,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 48.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.testTag(Reply).background(Color.White)
                )
            }
        }
        // Let the initial chunk reach full opacity before simulating the next token.
        compose.mainClock.advanceTimeBy(240)
        val first = compose.onNodeWithTag(Reply).captureToImage()
        val initialInk = first.darkestInk(0, first.width)

        compose.runOnIdle { reply.value = "MM" }
        // One frame to recompose the new token and another to start its animation.
        repeat(2) { compose.mainClock.advanceTimeByFrame() }
        val early = compose.onNodeWithTag(Reply).captureToImage()

        compose.mainClock.advanceTimeBy(240)
        val settled = compose.onNodeWithTag(Reply).captureToImage()

        val boundary = first.width
        val earlyPrefix = early.darkestInk(0, boundary)
        val earlySuffix = early.darkestInk(boundary, early.width)
        val finalPrefix = settled.darkestInk(0, boundary)
        val finalSuffix = settled.darkestInk(boundary, settled.width)

        assertTrue("Fixture glyph should be fully legible; contrast=$initialInk", initialInk > 0.85f)
        assertTrue("Previous glyph dimmed when a token arrived: $initialInk -> $earlyPrefix",
            abs(initialInk - earlyPrefix) < 0.08f)
        assertTrue("Appended glyph should be visible immediately; contrast=$earlySuffix",
            earlySuffix > 0.25f)
        assertTrue("Appended glyph should fade independently; early=$earlySuffix final=$finalSuffix",
            finalSuffix - earlySuffix > 0.12f)
        assertTrue("Appended glyph did not settle to the previous glyph's opacity: $finalSuffix vs $finalPrefix",
            finalSuffix > 0.85f && abs(finalPrefix - finalSuffix) < 0.08f)
        assertTrue("Previous glyph changed as the next token settled: $earlyPrefix -> $finalPrefix",
            abs(earlyPrefix - finalPrefix) < 0.08f)
    }

    @Test
    fun completedReplyParagraphsAppearTogetherWithoutCharacterFlashes() {
        val reply = mutableStateOf("First paragraph. ")
        compose.mainClock.autoAdvance = false
        compose.setContent {
            MaterialTheme {
                androidx.compose.foundation.layout.Box(Modifier.background(Color.White)) {
                    PdfAnswerBlockContent(
                        pdfAnswerBlocks(reply.value, finished = false, revealOpeningSentence = true),
                        isDark = false, textPrimary = Color.Black, accent = Color.Black
                    )
                }
            }
        }

        compose.mainClock.advanceTimeBy(240)
        val initial = compose.onNodeWithText("First paragraph.").captureToImage()
        val firstInk = initial.darkestInk(0, initial.width)
        compose.runOnIdle { reply.value = "First paragraph. Second par" }
        compose.mainClock.advanceTimeByFrame()
        compose.onNodeWithText("Second par").assertDoesNotExist()

        compose.runOnIdle { reply.value = "First paragraph. Second paragraph.\n\n" }
        repeat(2) { compose.mainClock.advanceTimeByFrame() }
        val early = compose.onNodeWithText("Second paragraph.").captureToImage()
        val retained = compose.onNodeWithText("First paragraph.").captureToImage()
        compose.mainClock.advanceTimeBy(240)
        val final = compose.onNodeWithText("Second paragraph.").captureToImage()

        val earlyInk = early.darkestInk(0, early.width)
        val finalInk = final.darkestInk(0, final.width)
        assertTrue("Completed paragraph didn't fade: $earlyInk -> $finalInk",
            earlyInk > 0.15f && finalInk - earlyInk > 0.10f)
        assertTrue("Earlier paragraph changed during the next reveal",
            abs(retained.darkestInk(0, retained.width) - firstInk) < 0.08f)
    }

    private fun ImageBitmap.darkestInk(fromX: Int, untilX: Int): Float {
        require(fromX >= 0 && untilX <= width && fromX < untilX) {
            "Expected the glyph region to be inside the image: [$fromX, $untilX) of $width"
        }
        val pixels = toPixelMap()
        var darkest = 0f
        for (y in 0 until height) {
            for (x in fromX until untilX) darkest = maxOf(darkest, 1f - pixels[x, y].red)
        }
        return darkest
    }

    private companion object {
        const val Reply = "live-reply"
    }
}
