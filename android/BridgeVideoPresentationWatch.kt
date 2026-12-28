package com.phlox.tvwebbrowser.player

/**
 * Distinguish an audio-only source from a selected video decoder that advances without a rendered frame.
 * Uses actual player.currentPosition, not extrapolated position, and resets on seeking/buffering.
 * Never diagnoses no-frame playback without monotonically advancing samples.
 */
class VideoPresentationWatch(private val now: () -> Long) {
    enum class Event { NONE, DIAGNOSTIC, FALLBACK }
    private var active = false
    private var diagnosed = false
    private var since: Long? = null
    private var lastAt: Long? = null
    private var lastPosition = 0.0
    private var advance = 0.0

    fun open(required: Boolean) {
        active = required
        diagnosed = false
        clear()
    }

    fun stop() {
        active = false
        clear()
    }

    private fun clear() {
        since = null
        lastAt = null
        advance = 0.0
    }

    fun check(firstFrame: Boolean, advancingReady: Boolean, selectedSupportedVideo: Boolean,
              position: Double, rate: Double): Event {
        if (!active) return Event.NONE
        if (firstFrame) {
            stop()
            return Event.NONE
        }
        if (!advancingReady || !selectedSupportedVideo || !position.isFinite() || !rate.isFinite() || rate <= 0.0) {
            clear()
            return Event.NONE
        }
        val time = now()
        val previous = lastAt
        if (previous == null) {
            since = time
            lastAt = time
            lastPosition = position
            return Event.NONE
        }
        val elapsed = (time - previous).coerceAtLeast(0L)
        val delta = position - lastPosition
        lastAt = time
        lastPosition = position
        // A seek or discontinuity is not evidence of playback. Allow small timing jitter only.
        if (delta < -0.1 || delta > elapsed / 1000.0 * rate.coerceAtMost(4.0) + 0.8) {
            since = time
            advance = 0.0
            return Event.NONE
        }
        advance += delta.coerceAtLeast(0.0)
        val stableFor = time - (since ?: time)
        if (stableFor >= FALLBACK_MS && advance >= 3.0) {
            stop()
            return Event.FALLBACK
        }
        if (!diagnosed && stableFor >= DIAGNOSTIC_MS && advance >= 1.2) {
            diagnosed = true
            return Event.DIAGNOSTIC
        }
        return Event.NONE
    }

    companion object {
        const val DIAGNOSTIC_MS = 2500L
        const val FALLBACK_MS = 6500L
    }
}
