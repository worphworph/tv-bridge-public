package com.phlox.tvwebbrowser.player

import org.junit.Assert.*
import org.junit.Test
import com.phlox.tvwebbrowser.player.VideoPresentationWatch.Event

class BridgeVideoPresentationWatchTest {
    private var time = 0L
    private val watch=VideoPresentationWatch { time }
    private fun sample(at: Long, position: Double, ready: Boolean=true, video: Boolean=true,
                       firstFrame: Boolean=false): Event {
        time=at
        return watch.check(firstFrame,ready,video,position,1.0)
    }

    @Test fun stableAdvancingSelectedVideoReportsOnceThenFallsBack() {
        watch.open(true)
        assertEquals(Event.NONE,sample(0,20.0))
        assertEquals(Event.NONE,sample(1000,21.0))
        assertEquals(Event.NONE,sample(2000,22.0))
        assertEquals(Event.DIAGNOSTIC,sample(3000,23.0))
        assertEquals(Event.NONE,sample(4000,24.0))
        assertEquals(Event.NONE,sample(5000,25.0))
        assertEquals(Event.NONE,sample(6000,26.0))
        assertEquals(Event.FALLBACK,sample(7000,27.0))
        assertEquals(Event.NONE,sample(8000,28.0))
    }

    @Test fun noAdvancementOrUnsupportedVideoNeverClaimsPresentationFailure() {
        watch.open(true)
        assertEquals(Event.NONE,sample(0,20.0))
        assertEquals(Event.NONE,sample(8000,20.0))
        assertEquals(Event.NONE,sample(9000,21.0,video=false))
        assertEquals(Event.NONE,sample(18000,30.0,video=false))
    }

    @Test fun seekAndBufferResetProgress() {
        watch.open(true)
        assertEquals(Event.NONE,sample(0,0.0))
        assertEquals(Event.NONE,sample(1000,1.0))
        assertEquals(Event.NONE,sample(2000,100.0))
        assertEquals(Event.NONE,sample(3000,100.0,ready=false))
        assertEquals(Event.NONE,sample(7000,101.0))
        assertEquals(Event.NONE,sample(8000,102.0))
    }

    @Test fun firstFrameOrExplicitAudioDisarmsWatch() {
        watch.open(true)
        assertEquals(Event.NONE,sample(0,0.0))
        assertEquals(Event.NONE,sample(1000,1.0,firstFrame=true))
        assertEquals(Event.NONE,sample(9000,9.0))
        watch.open(false)
        assertEquals(Event.NONE,sample(10000,10.0))
        assertEquals(Event.NONE,sample(20000,20.0))
    }
}
