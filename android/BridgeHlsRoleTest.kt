package com.phlox.tvwebbrowser.webengine

import org.junit.Assert.*
import org.junit.Test

class BridgeHlsRoleTest {
    private val source = MediaSource(null, true)
    private val audio = PageVideo("https://example.test/hls/a.m3u8", PageVideo.Kind.HLS)
    private val mixed = PageVideo("https://example.test/hls/movie.m3u8", PageVideo.Kind.HLS)

    @Test fun masterDeclaresFragmentedAudioByRoleNotFilename() {
        val master = HlsPlaylist.parse("""
            #EXTM3U
            #EXT-X-MEDIA:TYPE=AUDIO,GROUP-ID="a",NAME="English",URI="a.m3u8"
            #EXT-X-STREAM-INF:BANDWIDTH=1000000,CODECS="avc1.4d401f,mp4a.40.2",AUDIO="a"
            v.m3u8
        """.trimIndent(), mixed.url) as HlsPlaylist.Master
        assertEquals(setOf(audio.url), master.audioOnlyUris)
        assertEquals(setOf("https://example.test/hls/v.m3u8"), master.videoVariants)
        assertFalse(master.audioOnly)
        val fragmented = HlsPlaylist.parse("#EXTM3U\n#EXT-X-MAP:URI=init.mp4\n#EXTINF:6,\nseg.m4s", audio.url)
        assertFalse((fragmented as HlsPlaylist.Media).audioOnly) // unknown alone, not guessed
        val known = mapOf(mixed.url to master, audio.url to fragmented)
        assertEquals(mixed, PageVideoMatch.of(source,listOf(audio,mixed),playlists=known::get,videoHandoff=true).video)
    }

    @Test fun masterWithOnlyExplicitAudioCodecsIsNeverAutomaticVideo() {
        val master = HlsPlaylist.parse("""
            #EXTM3U
            #EXT-X-STREAM-INF:BANDWIDTH=96000,CODECS="mp4a.40.2"
            a-audio.m3u8
            #EXT-X-STREAM-INF:BANDWIDTH=128000,CODECS="ec-3"
            a-other.m3u8
        """.trimIndent(), audio.url) as HlsPlaylist.Master
        assertTrue(master.audioOnly)
        val known = mapOf(audio.url to master)
        assertNull(PageVideoMatch.of(source,listOf(audio),playlists=known::get,videoHandoff=true).video)
        assertEquals(audio, PageVideoMatch.of(source,listOf(audio),playlists=known::get).video)
        assertEquals(audio, PageVideoMatch.of(MediaSource(audio.url,false),listOf(audio),playlists=known::get).video)
    }

    @Test fun unknownCodecsAndNormalVideoAreNeverClassifiedAsAudioOnly() {
        val master = HlsPlaylist.parse("""
            #EXTM3U
            #EXT-X-STREAM-INF:BANDWIDTH=96000,CODECS="mp4a.40.2,future.codec"
            uncertain.m3u8
            #EXT-X-STREAM-INF:BANDWIDTH=1000000,RESOLUTION=854x480
            v.m3u8
        """.trimIndent(), mixed.url) as HlsPlaylist.Master
        assertFalse(master.audioOnly)
        assertTrue(master.audioOnlyUris.isEmpty())
        assertEquals(setOf("https://example.test/hls/v.m3u8"),master.videoVariants)
    }

    @Test fun onlyRequestedModesAreGuarded() {
        assertTrue(SiteView.MOBILE.videoHandoffGuardEnabled)
        assertTrue(SiteView.DESKTOP_ANDROID.videoHandoffGuardEnabled)
        assertFalse(SiteView.TABLET.videoHandoffGuardEnabled)
        assertFalse(SiteView.DESKTOP.videoHandoffGuardEnabled)
    }
}
