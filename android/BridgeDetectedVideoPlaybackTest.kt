package com.phlox.tvwebbrowser.activity.main

import com.phlox.tvwebbrowser.webengine.PageVideo
import com.phlox.tvwebbrowser.webengine.SiteView
import org.junit.Assert.*
import org.junit.Test

class BridgeDetectedVideoPlaybackTest {
    private val audio = PageVideo("https://example.test/audio.m3u8", PageVideo.Kind.HLS)
    private val master = PageVideo("https://example.test/master.m3u8", PageVideo.Kind.HLS)

    @Test fun actualDetectedRowFromActiveFilmUsesVideoGuardAndRelatedMaster() {
        for (mode in listOf(SiteView.MOBILE, SiteView.DESKTOP_ANDROID)) {
            val plan = DetectedVideoPlayback.plan(audio,mode,playing=true,pageHasVideo=true,
                inActiveFrame=true,pagePosition=47.0,relatedMaster={ master })
            assertEquals(master,plan.video)
            assertTrue(plan.requireVideo)
            assertTrue(plan.masterChosen)
            assertTrue(plan.pageMedia)
            assertEquals(47.0,plan.position,0.0)
        }
    }

    @Test fun ordinaryDesktopAndTabletNeverChangeDetectedEntryOrProbe() {
        for (mode in listOf(SiteView.DESKTOP, SiteView.TABLET)) {
            val plan = DetectedVideoPlayback.plan(audio,mode,true,true,true,10.0) {
                error("Unaffected mode must never resolve a related master")
            }
            assertEquals(audio,plan.video)
            assertFalse(plan.requireVideo)
            assertEquals(10.0,plan.position,0.0)
        }
    }

    @Test fun genuineAudioRowWithoutVideoEvidenceIsExplicitPlayback() {
        val plan=DetectedVideoPlayback.plan(audio,SiteView.MOBILE,false,false,false,0.0) {
            error("Standalone audio must never be redirected")
        }
        assertEquals(audio,plan.video)
        assertFalse(plan.requireVideo)
    }

    @Test fun detectedUnknownRenditionFromActiveVideoFrameStillGetsTrackCheck() {
        val plan=DetectedVideoPlayback.plan(audio,SiteView.DESKTOP_ANDROID,false,true,true,15.0) { null }
        assertTrue(plan.requireVideo)
        assertFalse(plan.pageMedia)
        assertEquals(0.0,plan.position,0.0)
        assertEquals(audio,plan.video)
    }

    @Test fun positiveDetectedVideoEvidenceDoesNotNeedActivePageMatch() {
        val selected=audio.copy(bridgeDrawerVideo=true)
        val plan=DetectedVideoPlayback.plan(selected,SiteView.MOBILE,false,false,false,0.0) { null }
        assertTrue(plan.requireVideo)
        assertEquals(selected,plan.video)
    }
}
