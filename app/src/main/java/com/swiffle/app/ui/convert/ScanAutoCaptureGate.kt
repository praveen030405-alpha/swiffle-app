package com.swiffle.app.ui.convert

import androidx.compose.ui.geometry.Offset

internal fun DetectedQuad.points(): List<Offset> = listOf(pTL, pTR, pBR, pBL)
private fun DetectedQuad.distanceTo(other: DetectedQuad): Float = maxOf(
    (pTL - other.pTL).getDistance(), (pTR - other.pTR).getDistance(),
    (pBR - other.pBR).getDistance(), (pBL - other.pBL).getDistance()
)

internal enum class ScanReadiness { SEEKING, STEADY, CAPTURE, CHANGE_PAGE }

/** Frame-driven scan hysteresis. Coordinates are normalized visible preview coordinates. */
internal class ScanAutoCaptureGate {
    private var anchor: DetectedQuad? = null
    private var previous: DetectedQuad? = null
    private var since = 0L
    private var lastFrame = 0L
    private var frames = 0
    private var captured: DetectedQuad? = null
    private var departureSince: Long? = null
    private var readyAfter = 0L

    fun resetHold() {
        anchor = null
        previous = null
        since = 0L
        lastFrame = 0L
        frames = 0
    }

    fun captured(frame: DetectedQuad?, now: Long) {
        captured = frame?.takeIf { it.isDetected }
        departureSince = null
        readyAfter = now + 500
        resetHold()
    }

    fun retake(now: Long) = captured(null, now)

    fun observe(frame: DetectedQuad?, now: Long): ScanReadiness {
        val valid = frame?.takeIf { it.isDetected && it.points().all { p ->
            p.x.isFinite() && p.y.isFinite() && p.x in .018f..0.982f && p.y in .018f..0.982f
        } }
        captured?.let { prior ->
            val departing = valid == null || valid.distanceTo(prior) > .085f
            if (!departing) departureSince = null
            else {
                val started = departureSince
                if (started == null) departureSince = now
                else if (now - started >= 320) {
                    captured = null
                    departureSince = null
                    resetHold()
                }
            }
            if (captured != null) return ScanReadiness.CHANGE_PAGE
        }
        if (valid == null || now < readyAfter) {
            resetHold()
            return ScanReadiness.SEEKING
        }
        val first = anchor
        val last = previous
        if (first == null || last == null || now <= lastFrame || now - lastFrame > 210 ||
            valid.distanceTo(last) > .019f || valid.distanceTo(first) > .036f
        ) {
            anchor = valid
            since = now
            frames = 0
        }
        previous = valid
        lastFrame = now
        frames++
        val held = now - since
        return when {
            held >= 570 && frames >= 6 -> ScanReadiness.CAPTURE
            held >= 220 && frames >= 3 -> ScanReadiness.STEADY
            else -> ScanReadiness.SEEKING
        }
    }
}
