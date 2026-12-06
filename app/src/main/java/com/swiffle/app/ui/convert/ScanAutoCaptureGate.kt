package com.swiffle.app.ui.convert

import androidx.compose.ui.geometry.Offset

internal fun DetectedQuad.points(): List<Offset> = listOf(pTL, pTR, pBR, pBL)
private fun DetectedQuad.distanceTo(other: DetectedQuad): Float = maxOf(
    (pTL - other.pTL).getDistance(), (pTR - other.pTR).getDistance(),
    (pBR - other.pBR).getDistance(), (pBL - other.pBL).getDistance()
)

private fun DetectedQuad.center(): Offset = (pTL + pTR + pBR + pBL) * .25f

internal enum class ScanReadiness { SEEKING, STEADY, CAPTURE, CHANGE_PAGE }

/**
 * Track the page across short detector dropouts. Display can coast briefly, but only a
 * fresh, sharp observation can fire the shutter. Reject drift separately from small tremor.
 */
internal class ScanAutoCaptureGate {
    private var anchor: DetectedQuad? = null
    private var previous: DetectedQuad? = null
    private var since = 0L
    private var lastFrame = 0L
    private var frames = 0
    private var missed = 0
    private var earlyCenterSum = Offset.Zero
    private val recentCenters = ArrayDeque<Offset>(3)
    private val recentSharp = ArrayDeque<Boolean>(3)
    private var captured: DetectedQuad? = null
    private var departureSince: Long? = null
    private var readyAfter = 0L

    var displayedQuad: DetectedQuad? = null
        private set

    fun resetHold() {
        anchor = null
        previous = null
        since = 0L
        lastFrame = 0L
        frames = 0
        missed = 0
        displayedQuad = null
        earlyCenterSum = Offset.Zero
        recentCenters.clear()
        recentSharp.clear()
    }

    fun captured(frame: DetectedQuad?, now: Long) {
        captured = frame?.takeIf { it.isDetected }
        departureSince = null
        readyAfter = now + 500
        resetHold()
    }

    fun retake(now: Long) = captured(null, now)

    fun observe(frame: DetectedQuad?, now: Long, autoEnabled: Boolean = true): ScanReadiness {
        val valid = frame?.takeIf { q -> q.isDetected && q.points().all { p ->
            p.x.isFinite() && p.y.isFinite() && p.x in .006f..0.994f && p.y in .006f..0.994f
        } }
        val last = previous
        val first = anchor
        if (valid == null) {
            missed++
            if (last == null || missed > 2 || now - lastFrame > 185L) resetHold()
        } else {
            if (first == null || last == null || now <= lastFrame || now - lastFrame > 245L ||
                valid.distanceTo(last) > .055f || valid.distanceTo(first) > .063f
            ) {
                resetHold()
                anchor = valid
                since = now
            }
            previous = valid
            lastFrame = now
            missed = 0
            frames++
            val center = valid.center()
            if (frames <= 3) earlyCenterSum += center
            if (recentCenters.size == 3) recentCenters.removeFirst()
            recentCenters.addLast(center)
            val clean = valid.edgeSharpness >= .60f && valid.points().all {
                it.x in .012f..0.988f && it.y in .012f..0.988f
            }
            if (recentSharp.size == 3) recentSharp.removeFirst()
            recentSharp.addLast(clean)
            val shown = displayedQuad
            displayedQuad = if (frames < 2) null else if (shown == null) valid else {
                fun follow(a: Offset, b: Offset) = a + (b - a) * .44f
                valid.copy(
                    pTL = follow(shown.pTL, valid.pTL), pTR = follow(shown.pTR, valid.pTR),
                    pBR = follow(shown.pBR, valid.pBR), pBL = follow(shown.pBL, valid.pBL),
                )
            }
        }

        captured?.let { prior ->
            val departing = valid == null || valid.distanceTo(prior) > .085f
            if (!departing) departureSince = null
            else {
                val started = departureSince
                if (started == null) departureSince = now
                else if (now - started >= 320L) {
                    captured = null
                    departureSince = null
                    resetHold()
                }
            }
            if (captured != null && autoEnabled) return ScanReadiness.CHANGE_PAGE
        }
        if (!autoEnabled || valid == null || now < readyAfter || frames < 3) return ScanReadiness.SEEKING

        val recentCenter = recentCenters.fold(Offset.Zero) { sum, value -> sum + value } / recentCenters.size.toFloat()
        val drift = (recentCenter - earlyCenterSum / 3f).getDistance()
        val hasSharpEvidence = recentSharp.lastOrNull() == true && recentSharp.count { it } >= 2
        val held = now - since
        return when {
            held >= 500L && frames >= 6 && drift <= .037f && hasSharpEvidence -> ScanReadiness.CAPTURE
            held >= 200L && drift <= .043f && hasSharpEvidence -> ScanReadiness.STEADY
            else -> ScanReadiness.SEEKING
        }
    }
}
