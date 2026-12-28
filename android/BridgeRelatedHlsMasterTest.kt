package com.phlox.tvwebbrowser.webengine

import org.junit.Assert.*
import org.junit.Test

class BridgeRelatedHlsMasterTest {
    private val frameUrl="https://example.test/player"
    private val selected=PageVideo("https://cdn.test/a.m3u8",PageVideo.Kind.HLS,pageUrl=frameUrl,userAgent="Android")
    private val master=PageVideo("https://cdn2.test/master.m3u8",PageVideo.Kind.HLS,pageUrl=frameUrl,userAgent="RecordedMaster")
    private val variant="https://cdn2.test/v.m3u8"
    private val known=mutableMapOf<String,HlsPlaylist>()
    private val list=PageVideoList<String>(playlists=known::get)

    @Test fun exactPositiveAudioRelationChoosesOnlyCapturedMastersOwnHeaders() {
        list.onFrameVideos("frame",listOf(selected,master))
        known[master.url]=HlsPlaylist.Master(setOf(selected.url,variant),
            audioOnlyUris=setOf(selected.url),videoVariants=setOf(variant))
        val actual=list.relatedVideoMaster(selected,audioOnly=true)
        assertEquals(master,actual)
        assertEquals("RecordedMaster",actual?.userAgent)
        assertEquals(frameUrl,actual?.pageUrl)
        assertTrue(list.hasCaptured("frame",selected))
    }

    @Test fun unknownFragmentedRenditionGetsRetryOnlyAfterActualTrackFailure() {
        list.onFrameVideos("frame",listOf(selected,master))
        known[master.url]=HlsPlaylist.Master(setOf(selected.url,variant),videoVariants=setOf(variant))
        known[selected.url]=HlsPlaylist.Media(30.0,true)
        assertNull(list.relatedVideoMaster(selected,audioOnly=true))
        assertEquals(master,list.relatedVideoMaster(selected,audioOnly=false))
    }

    @Test fun unrelatedOrUnverifiedOrAmbiguousMasterNeverUsed() {
        list.onFrameVideos("frame",listOf(selected,master))
        known[master.url]=HlsPlaylist.Master(setOf(variant),videoVariants=setOf(variant))
        assertNull(list.relatedVideoMaster(selected,false))
        known[master.url]=HlsPlaylist.Master(setOf(selected.url,variant))
        assertNull(list.relatedVideoMaster(selected,false))
        known[master.url]=HlsPlaylist.Master(setOf(selected.url,variant),videoVariants=setOf(variant))
        val other=master.copy(url="https://cdn.test/other.m3u8")
        known[other.url]=known[master.url]!!
        list.onFrameVideos("frame",listOf(selected,master,other))
        assertNull(list.relatedVideoMaster(selected,false))
        assertTrue(list.relatedProbeCandidates(selected).size<=8)
    }

    @Test fun crossFrameCaptureAndStalePageCannotProvideRelatedMaster() {
        known[master.url]=HlsPlaylist.Master(setOf(selected.url,variant),videoVariants=setOf(variant))
        list.onFrameVideos("one",listOf(selected))
        list.onFrameVideos("two",listOf(master))
        assertNull(list.relatedVideoMaster(selected,false))
        list.onFrameVideos("two",listOf(selected,master))
        assertNull(list.relatedVideoMaster(selected,false))
        assertFalse(list.hasCaptured("one",selected.copy(pageUrl="https://other.test/")))
        list.clear()
        assertNull(list.relatedVideoMaster(selected,false))
    }
}
