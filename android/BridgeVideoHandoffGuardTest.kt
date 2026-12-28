package com.phlox.tvwebbrowser.player

import org.junit.Assert.*
import org.junit.Test

class BridgeVideoHandoffGuardTest {
    private var time = 0L
    private val guard = VideoHandoffGuard { time }

    @Test fun fragmentedAudioIsRejectedOnlyAfterStableReadyAndOnlyOnce() {
        guard.open(true)
        assertFalse(guard.check(false, false, false, false, false, true))
        time = 4000
        assertFalse(guard.check(false, true, false, false, false, true))
        time += 1199
        assertFalse(guard.check(false, true, false, false, false, true))
        time++
        assertTrue(guard.check(false, true, false, false, false, true))
        assertFalse(guard.check(false, true, false, false, false, true))
    }

    @Test fun mixedStreamWithLateVideoSurvivesGraceAndFirstFrame() {
        guard.open(true)
        assertFalse(guard.check(false, true, false, false, false, true))
        time = 700
        assertFalse(guard.check(false, true, true, true, true, true))
        time = 1600
        assertFalse(guard.check(true, true, true, true, true, true))
        time = 5000
        assertFalse(guard.check(false, true, false, false, false, true))
    }

    @Test fun unsupportedVideoAndAudioOnlySelectionsFallback() {
        guard.open(true)
        assertFalse(guard.check(false, true, true, false, false, true))
        time = 1200
        assertTrue(guard.check(false, true, true, false, false, true))
        guard.open(true)
        assertFalse(guard.check(false, true, true, true, false, true))
        time = 2400
        assertTrue(guard.check(false, true, true, true, false, true))
    }

    @Test fun explicitAudioAndUnaffectedModesNeverFallback() {
        guard.open(false)
        assertFalse(guard.check(false, true, false, false, false, true))
        time = 3000
        assertFalse(guard.check(false, true, false, false, false, true))
    }

    @Test fun bufferingOrPauseResetsGraceAndClosedPlaybackCannotRetry() {
        guard.open(true)
        assertFalse(guard.check(false, true, false, false, false, true))
        time = 1000
        assertFalse(guard.check(false, false, false, false, false, true))
        time = 2500
        assertFalse(guard.check(false, true, false, false, false, true))
        guard.stop()
        time = 6000
        assertFalse(guard.check(false, true, false, false, false, true))
    }
}
