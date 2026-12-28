package com.phlox.tvwebbrowser.webengine
import org.junit.Assert.*
import org.junit.Test

class BridgeVideoMetadataTest {
    @Test fun displayOnlyDoesNotMutateOriginalCandidate() {
        val base = PageVideo("https://example.test/master.m3u8", PageVideo.Kind.HLS)
        val v = base.copy(bridgeMetadata = BridgeVideoMetadata(1,"complete",100,1024,1,1920,1080,71.5,true))
        assertEquals(base.url,v.url)
        assertEquals(base.kind,v.kind)
        assertNull(v.width); assertNull(v.height); assertNull(v.duration)
        assertEquals("≤1920×1080",v.bridgeDisplayResolution())
        assertEquals(71.5,v.bridgeDisplayDuration()!!,0.0)
        val loaded=v.copy(width=1280,height=720,duration=70.0)
        assertEquals("1280×720",loaded.bridgeDisplayResolution())
        assertEquals(70.0,loaded.bridgeDisplayDuration()!!,0.0)
    }
    @Test fun failedOrPendingProbeNeverInventsMetadata() {
        val v=PageVideo("https://example.test/file.mp4",PageVideo.Kind.FILE,
            bridgeMetadata=BridgeVideoMetadata(1,"started",0,0,0,null,null,null,false))
        assertNull(v.bridgeDisplayResolution()); assertNull(v.bridgeDisplayDuration())
    }
    @Test fun skippedDiagnosticDoesNotInventDisplayFields() {
        val base = PageVideo("https://example.test/file.mp4",PageVideo.Kind.FILE,
            bridgeMetadata=BridgeVideoMetadata(0,"skip_frame_budget",0,0,0,null,null,null,false))
        assertNull(base.bridgeDisplayResolution()); assertNull(base.bridgeDisplayDuration())
    }
    @Test fun selectionMatchingDoesNotReceiveDisplayFields() {
        val v=PageVideo("https://example.test/file.mp4",PageVideo.Kind.FILE,
            bridgeMetadata=BridgeVideoMetadata(1,"complete",10,200,1,640,360,60.0,false))
        val list=PageVideoList<String>()
        assertEquals(v,list.onFrameVideos("frame",listOf(v)).single())
        assertNull(list.videosOf("frame").single().bridgeMetadata)
    }
    @Test fun cachedHlsMetadataDoesNotChangeManifestSelection() {
        val url="https://example.test/master.m3u8"
        val child="https://example.test/hd.m3u8"
        val manifest=HlsPlaylist.parse("#EXTM3U\n#EXT-X-STREAM-INF:BANDWIDTH=1,RESOLUTION=1280x720\nhd.m3u8",url)
        assertEquals(HlsPlaylist.Master(setOf(child)),manifest)
        val map=mapOf(url to manifest, child to HlsPlaylist.Media(80.0,true))
        val v=PageVideo(url,PageVideo.Kind.HLS)
        val list=PageVideoList<String>(playlists={map[it]})
        val shown=list.onFrameVideos("frame",listOf(v)).single()
        assertEquals("≤1280×720",shown.bridgeDisplayResolution())
        assertEquals(80.0,shown.bridgeDisplayDuration()!!,0.0)
        assertEquals(v,list.videosOf("frame").single())
    }
}
