package com.swiffle.app.ui.convert

import androidx.compose.ui.geometry.Offset
import java.nio.ByteBuffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ScanAutoCaptureTest {
    private val page = DetectedQuad(Offset(.2f, .2f), Offset(.8f, .2f), Offset(.8f, .8f), Offset(.2f, .8f), true)
    private fun move(x: Float): DetectedQuad {
        val delta = Offset(x, 0f)
        return DetectedQuad(page.pTL + delta, page.pTR + delta, page.pBR + delta, page.pBL + delta, true)
    }

    @Test fun unchangedPageOrTinyJitterEventuallyCaptures() {
        for (useJitter in listOf(false, true)) {
            val gate = ScanAutoCaptureGate()
            val decisions = (0..12).map { i ->
                gate.observe(if (useJitter) move(if (i % 2 == 0) .005f else -.005f) else page, i * 66L)
            }
            assertFalse(decisions.take(8).contains(ScanReadiness.CAPTURE))
            assertTrue(decisions.contains(ScanReadiness.CAPTURE))
        }
    }

    @Test fun handheldTremorWithIntermittentDetectorMissesKeepsCornersAndCaptures() {
        val gate = ScanAutoCaptureGate()
        val jitter = listOf(.014f, -.013f, .018f, -.009f, 0f, .012f, -.014f, .010f, -.017f, 0f, .012f)
        var captures = 0
        jitter.forEachIndexed { i, shift ->
            // Simulates partial losses as specular glare or mild shake crosses a corner.
            val frame = if (i == 4 || i == 9) null else move(shift)
            val decision = gate.observe(frame, 1_000L + i * 62L)
            if (i == 4 || i == 9) {
                assertTrue("A one-frame miss must not erase tracked corners", gate.displayedQuad != null)
                assertTrue("Never fire on cached geometry", decision != ScanReadiness.CAPTURE)
            }
            if (decision == ScanReadiness.CAPTURE) captures++
        }
        assertTrue("Alternating mild tremor and a missed frame should not prevent capture", captures > 0)
    }

    @Test fun softOrClippedEdgesCannotAutoCaptureAndLongLossClearsTracking() {
        val blurred = ScanAutoCaptureGate()
        val clipped = ScanAutoCaptureGate()
        val manual = ScanAutoCaptureGate()
        for (i in 0..12) {
            val now = 1_000L + i * 65L
            assertTrue(blurred.observe(page.copy(edgeSharpness = .41f), now) != ScanReadiness.CAPTURE)
            assertTrue(clipped.observe(move(-.191f), now) != ScanReadiness.CAPTURE)
            assertTrue(manual.observe(page, now, autoEnabled = false) != ScanReadiness.CAPTURE)
        }
        assertTrue(blurred.displayedQuad != null)
        for (i in 0..4) blurred.observe(null, 1_870L + i * 65L)
        assertEquals(null, blurred.displayedQuad)
    }

    @Test fun rotatedPaddedLumaFramesExerciseDetectionAndCaptureTogether() {
        val gate = ScanAutoCaptureGate()
        val width = 160
        val height = 120
        val rowStride = 176
        var observed = 0
        var captured = false
        // Paper text, camera row padding, rotation, translation, and two dropped edges.
        for (i in 0..13) {
            val jitter = if (i % 2 == 0) 2 else -2
            val data = ByteArray(rowStride * height) { index ->
                val x = index % rowStride
                val y = index / rowStride
                val lighting = y / 8 + (i % 3) * 2
                val inside = x in 26 + jitter..133 + jitter && y in 22..97
                val simulatedText = inside && x in 46..110 && y in 40..80 && y % 7 == 0
                (lighting + when {
                    x >= width -> 0
                    i == 4 || i == 8 -> 45
                    simulatedText -> 58
                    inside -> 180
                    else -> 40
                }).toByte()
            }
            val frame = analyzeFrameForDocument(ByteBuffer.wrap(data), width, height, rowStride, 1, 90)
            if (frame.isDetected) {
                observed++
                assertTrue(frame.edgeSharpness >= .60f)
            }
            if (gate.observe(frame, 1_000L + i * 65L) == ScanReadiness.CAPTURE) captured = true
        }
        assertTrue(observed >= 10)
        assertTrue(captured)
    }

    @Test fun shakeAndSlowDriftDoNotSettle() {
        val moving = ScanAutoCaptureGate()
        val shaking = ScanAutoCaptureGate()
        for (i in 0..22) {
            assertTrue(moving.observe(move(i * .004f), i * 40L) != ScanReadiness.CAPTURE)
            assertTrue(shaking.observe(move(if (i % 2 == 0) .045f else -.045f), i * 60L) != ScanReadiness.CAPTURE)
        }
    }

    @Test fun duplicateRemainsBlockedUntilThereIsASustainedDeparture() {
        val gate = ScanAutoCaptureGate()
        gate.captured(page, 1_000)
        for (i in 0..20) assertEquals(ScanReadiness.CHANGE_PAGE, gate.observe(page, 1_030 + i * 30L))
        assertEquals(ScanReadiness.CHANGE_PAGE, gate.observe(null, 1_700))
        assertEquals(ScanReadiness.CHANGE_PAGE, gate.observe(page, 1_770))
        for (i in 0..16) gate.observe(null, 1_810 + i * 30L)
        assertTrue((0..21).map { gate.observe(page, 2_350 + it * 30L) }.contains(ScanReadiness.CAPTURE))
    }

    @Test fun detectorRejectsBlankOrBlurredViewAndFindsFourDocumentEdges() {
        fun detect(sharp: Boolean): DetectedQuad {
            val side = 120
            val bytes = ByteArray(side * side) { i ->
                val x = i % side; val y = i / side
                val depth = minOf(x - 24, 95 - x, y - 24, 95 - y)
                if (sharp) (if (depth >= 0) 210 else 25).toByte()
                else ((depth + 12).coerceIn(0, 24) * 185 / 24 + 25).toByte()
            }
            return analyzeFrameForDocument(ByteBuffer.wrap(bytes), side, side, side, 1, 0)
        }
        val find = detect(true)
        assertTrue(find.isDetected)
        assertTrue(find.pTL.x in 0.17f..0.23f && find.pBR.y in 0.77f..0.83f)
        assertFalse(detect(false).isDetected)
        assertFalse(analyzeFrameForDocument(ByteBuffer.wrap(ByteArray(120 * 120)), 120, 120, 120, 1, 0).isDetected)
    }
}
