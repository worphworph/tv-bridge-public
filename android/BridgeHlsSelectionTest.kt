package com.phlox.tvwebbrowser.webengine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BridgeHlsSelectionTest {
    @Test fun audioFirstCannotHideMasterInSameFolder() {
        val audio = PageVideo("https://example.test/hls/audio.m3u8", PageVideo.Kind.HLS)
        val master = PageVideo("https://example.test/hls/master.m3u8", PageVideo.Kind.HLS)
        val known = mutableMapOf<String, HlsPlaylist>()
        val list = PageVideoList<String>(playlists = { known[it] })
        list.onFrameVideos("frame", listOf(audio, master))
        assertEquals(listOf(audio, master), list.unclearStreams())
        known[master.url] = HlsPlaylist.Master(setOf(audio.url, "https://example.test/hls/video.m3u8"))
        assertEquals(listOf(master), list.videosOf("frame"))
        assertEquals(master, PageVideoMatch.of(MediaSource(null, true), list.videosOf("frame")).video)
    }

    @Test fun identifiedMasterSurvivesEarlierUnrelatedCandidate() {
        val other = PageVideo("https://example.test/hls/other.m3u8", PageVideo.Kind.HLS)
        val master = PageVideo("https://example.test/hls/master.m3u8", PageVideo.Kind.HLS)
        val known = mapOf(master.url to HlsPlaylist.Master(setOf("https://example.test/hls/video.m3u8")))
        val list = PageVideoList<String>(playlists = { known[it] })
        list.onFrameVideos("f", listOf(other, master))
        assertTrue(master in list.videosOf("f"))
    }

    @Test fun explicitAudioSegmentsAreNotOfferedAsVideo() {
        val audio = PageVideo("https://example.test/hls/audio.m3u8", PageVideo.Kind.HLS)
        val video = PageVideo("https://example.test/hls/video.m3u8", PageVideo.Kind.HLS)
        val known = mapOf(
            audio.url to HlsPlaylist.parse("#EXTM3U\n#EXTINF:5,\na.aac?token=1\n#EXT-X-ENDLIST", audio.url),
            video.url to HlsPlaylist.parse("#EXTM3U\n#EXTINF:5,\nv.ts\n#EXT-X-ENDLIST", video.url))
        val list = PageVideoList<String>(playlists = { known[it] })
        list.onFrameVideos("f", listOf(audio, video))
        assertEquals(listOf(video), list.videosOf("f"))
        assertEquals(HlsPlaylist.Media(5.0, true, true), known[audio.url])
        assertEquals(HlsPlaylist.Media(5.0, true), known[video.url])
    }
}
