package com.phlox.tvwebbrowser.player

/**
 * A page-to-player video transfer is successful only once a video frame exists.
 * READY with a selected audio track but no selected video (or no supported video
 * track) is definitive after a short grace period, not merely a buffering state.
 * The caller returns to the original site player once; it does not guess another
 * source or merge unrelated video/audio. Explicit audio playback is never watched.
 */
class VideoHandoffGuard(private val now: () -> Long) {
    var active: Boolean = false
        private set
    private var missingSince: Long? = null

    fun open(required: Boolean) {
        active = required
        missingSince = null
    }

    fun stop() {
        active = false
        missingSince = null
    }

    fun check(firstFrame: Boolean, ready: Boolean, videoPresent: Boolean,
              videoSupported: Boolean, videoSelected: Boolean, audioSelected: Boolean): Boolean {
        if (!active) return false
        if (firstFrame) {
            stop()
            return false
        }
        val missing = ready && ((videoPresent && !videoSupported) || (audioSelected && !videoSelected))
        if (!missing) {
            missingSince = null
            return false
        }
        val started = missingSince ?: now().also { missingSince = it }
        if (now() - started < GRACE_MS) return false
        stop()
        return true
    }

    companion object { const val GRACE_MS = 1200L }
}
