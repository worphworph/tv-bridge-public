"""Track-aware page-to-native video handoff, restricted to Mobile/Desktop Android."""
from pathlib import Path
import shutil

def apply(root, here):
    changes = [
        [
            "app/common/src/main/java/com/phlox/tvwebbrowser/webengine/HlsPlaylists.kt",
            "    data class Master(val playlists: Set<String>) : HlsPlaylist()",
            "    data class Master(\n        val playlists: Set<String>,\n        val audioOnlyUris: Set<String> = emptySet(),\n        val videoVariants: Set<String> = emptySet(),\n        val audioOnly: Boolean = false,\n    ) : HlsPlaylist()"
        ],
        [
            "app/common/src/main/java/com/phlox/tvwebbrowser/webengine/HlsPlaylists.kt",
            "            var otherSegments = 0",
            "            var otherSegments = 0\n            val audioOnlyUris = LinkedHashSet<String>()\n            val videoVariants = LinkedHashSet<String>()\n            var pendingRole = VariantRole.UNKNOWN\n            var variants = 0\n            var audioVariants = 0"
        ],
        [
            "app/common/src/main/java/com/phlox/tvwebbrowser/webengine/HlsPlaylists.kt",
            "                    line.startsWith(\"#EXT-X-STREAM-INF\") -> streamInf = true\n                    line.startsWith(\"#EXT-X-MEDIA:\") || line.startsWith(\"#EXT-X-I-FRAME-STREAM-INF\") ->\n                        URI_ATTRIBUTE.find(line)?.let { resolve(url, it.groupValues[1]) }?.let { playlists += it }",
            "                    line.startsWith(\"#EXT-X-STREAM-INF\") -> {\n                        streamInf = true\n                        pendingRole = variantRole(line)\n                    }\n                    line.startsWith(\"#EXT-X-MEDIA:\") -> {\n                        URI_ATTRIBUTE.find(line)?.let { resolve(url, it.groupValues[1]) }?.let {\n                            playlists += it\n                            if (attributes(line)[\"TYPE\"] == \"AUDIO\") audioOnlyUris += it\n                        }\n                    }\n                    line.startsWith(\"#EXT-X-I-FRAME-STREAM-INF\") ->\n                        URI_ATTRIBUTE.find(line)?.let { resolve(url, it.groupValues[1]) }?.let { playlists += it }"
        ],
        [
            "app/common/src/main/java/com/phlox/tvwebbrowser/webengine/HlsPlaylists.kt",
            "                    streamInf -> {\n                        resolve(url, line)?.let { playlists += it }\n                        streamInf = false\n                    }",
            "                    streamInf -> {\n                        resolve(url, line)?.let {\n                            playlists += it\n                            variants++\n                            when (pendingRole) {\n                                VariantRole.AUDIO -> { audioOnlyUris += it; audioVariants++ }\n                                VariantRole.VIDEO -> videoVariants += it\n                                VariantRole.UNKNOWN -> Unit\n                            }\n                        }\n                        streamInf = false\n                    }"
        ],
        [
            "app/common/src/main/java/com/phlox/tvwebbrowser/webengine/HlsPlaylists.kt",
            "            return if (playlists.isNotEmpty() && !segments) Master(playlists)",
            "            return if (playlists.isNotEmpty() && !segments)\n                Master(playlists, audioOnlyUris, videoVariants, variants > 0 && variants == audioVariants)"
        ],
        [
            "app/common/src/main/java/com/phlox/tvwebbrowser/webengine/HlsPlaylists.kt",
            "        private fun resolve(base: String, address: String): String? = try {",
            "        // Quoted attributes may contain commas (notably CODECS); unknown codecs never imply audio-only.\n        private val ATTRIBUTES = Regex(\"\"\"(?:^|,)([A-Z0-9-]+)=(\"([^\"]*)\"|([^,]*))\"\"\")\n        private fun attributes(line: String): Map<String, String> =\n            ATTRIBUTES.findAll(line.substringAfter(':', \"\")).associate {\n                it.groupValues[1] to it.groupValues[3].ifEmpty { it.groupValues[4] }\n            }\n\n        private enum class VariantRole { VIDEO, AUDIO, UNKNOWN }\n        private val VIDEO_CODECS = setOf(\"avc1\", \"avc3\", \"hvc1\", \"hev1\", \"av01\", \"vp09\", \"vp08\", \"vp9\", \"vp8\",\n            \"dvhe\", \"dvh1\", \"dva1\", \"dvav\", \"mp4v\", \"theora\")\n        private val AUDIO_CODECS = setOf(\"mp4a\", \"aac\", \"ac-3\", \"ec-3\", \"ac-4\", \"opus\", \"flac\", \"alac\", \"mp3\",\n            \"mha1\", \"mhm1\", \"dtsc\", \"dtse\", \"dtsh\", \"dtsl\")\n        private fun variantRole(line: String): VariantRole {\n            val attrs = attributes(line)\n            val codecs = attrs[\"CODECS\"].orEmpty().split(',').map { it.trim().substringBefore('.').lowercase() }\n                .filter { it.isNotEmpty() }\n            val resolution = attrs[\"RESOLUTION\"]?.split('x', 'X')\n            if (resolution != null && resolution.size == 2 && resolution.all { (it.toIntOrNull() ?: 0) > 0 }) return VariantRole.VIDEO\n            if (codecs.any { it in VIDEO_CODECS }) return VariantRole.VIDEO\n            if (codecs.isNotEmpty() && codecs.all { it in AUDIO_CODECS }) return VariantRole.AUDIO\n            return VariantRole.UNKNOWN\n        }\n\n        private fun resolve(base: String, address: String): String? = try {"
        ],
        [
            "app/common/src/main/java/com/phlox/tvwebbrowser/webengine/PageVideos.kt",
            "        fun of(source: MediaSource?, frameVideos: List<PageVideo>, duration: Double? = null,\n               playlists: (String) -> HlsPlaylist? = { null }): PageVideoMatch {",
            "        fun of(source: MediaSource?, frameVideos: List<PageVideo>, duration: Double? = null,\n               playlists: (String) -> HlsPlaylist? = { null }): PageVideoMatch =\n            of(source, frameVideos, duration, playlists, videoHandoff = false)\n\n        fun of(source: MediaSource?, frameVideos: List<PageVideo>, duration: Double? = null,\n               playlists: (String) -> HlsPlaylist? = { null }, videoHandoff: Boolean): PageVideoMatch {"
        ],
        [
            "app/common/src/main/java/com/phlox/tvwebbrowser/webengine/PageVideos.kt",
            "            val streams = frameVideos.filter { it.kind != PageVideo.Kind.FILE }",
            "            // Only Mobile/Desktop Android handoffs of a real video use this stricter view.\n            // Explicit panel opens and other site-view modes retain their original candidates.\n            val knownAudio = if (videoHandoff) frameVideos.flatMapTo(HashSet<String>()) {\n                (playlists(it.url) as? HlsPlaylist.Master)?.audioOnlyUris.orEmpty()\n            } else emptySet()\n            val streams = frameVideos.filter { stream ->\n                stream.kind != PageVideo.Kind.FILE && (!videoHandoff || (\n                    stream.url !in knownAudio && when (val playlist = playlists(stream.url)) {\n                        is HlsPlaylist.Master -> !playlist.audioOnly\n                        is HlsPlaylist.Media -> !playlist.audioOnly\n                        else -> true // actual decoded track validation happens in the player\n                    }\n                ))\n            }"
        ],
        [
            "app/gecko/src/main/java/com/phlox/tvwebbrowser/webengine/gecko/GeckoWebEngine.kt",
            "            PageVideoMatch.of(mediaSources[it], videos.videosOf(it), mediaFrames.targetMedia()?.duration, playlists::get)",
            "            PageVideoMatch.of(mediaSources[it], videos.videosOf(it), mediaFrames.targetMedia()?.duration, playlists::get,\n                videoHandoff = view.videoHandoffGuardEnabled && mediaFrames.targetMedia()?.bridgeVideoContent == true)"
        ],
        [
            "app/gecko/src/main/java/com/phlox/tvwebbrowser/webengine/gecko/GeckoWebEngine.kt",
            "import com.phlox.tvwebbrowser.webengine.SiteViewSupport",
            "import com.phlox.tvwebbrowser.webengine.SiteViewSupport\nimport com.phlox.tvwebbrowser.webengine.videoHandoffGuardEnabled"
        ],
        [
            "app/src/main/java/com/phlox/tvwebbrowser/webengine/webview/WebViewMediaControls.kt",
            "                                    private val onMediaVideoChanged: (PageVideoMatch) -> Unit, private val enableBridges: Boolean = true) {",
            "                                    private val onMediaVideoChanged: (PageVideoMatch) -> Unit,\n                                    private val enableBridges: Boolean = true,\n                                    private val videoHandoffEnabled: () -> Boolean = { false }) {"
        ],
        [
            "app/src/main/java/com/phlox/tvwebbrowser/webengine/webview/WebViewMediaControls.kt",
            "            PageVideoMatch.of(sources[it], videos.videosOf(it), frames.targetMedia()?.duration, playlists::get)",
            "            PageVideoMatch.of(sources[it], videos.videosOf(it), frames.targetMedia()?.duration, playlists::get,\n                videoHandoff = videoHandoffEnabled() && frames.targetMedia()?.bridgeVideoContent == true)"
        ],
        [
            "app/src/main/java/com/phlox/tvwebbrowser/webengine/webview/WebViewEx.kt",
            "import com.phlox.tvwebbrowser.webengine.SiteView",
            "import com.phlox.tvwebbrowser.webengine.SiteView\nimport com.phlox.tvwebbrowser.webengine.videoHandoffGuardEnabled"
        ],
        [
            "app/src/main/java/com/phlox/tvwebbrowser/webengine/webview/WebViewEx.kt",
            "    private val mediaControls = WebViewMediaControls(this, WebViewProfiles.cookieManager(profile), { callback.onMediaStateChanged(it) },\n        { callback.onPageVideosChanged(it) }, { callback.onMediaVideoChanged(it) }, !isolatedGenerated)",
            "    private var bridgeSiteView = SiteView.MOBILE\n    private val mediaControls = WebViewMediaControls(this, WebViewProfiles.cookieManager(profile), { callback.onMediaStateChanged(it) },\n        { callback.onPageVideosChanged(it) }, { callback.onMediaVideoChanged(it) }, !isolatedGenerated,\n        videoHandoffEnabled = { bridgeSiteView.videoHandoffGuardEnabled })"
        ],
        [
            "app/src/main/java/com/phlox/tvwebbrowser/webengine/webview/WebViewEx.kt",
            "    fun setSiteView(view: SiteView, userAgent: String?) {",
            "    /** Selected site-view setting, even when a built-in site exception forces a mobile viewport. */\n    fun setVideoHandoffMode(view: SiteView) { bridgeSiteView = view }\n\n    fun setSiteView(view: SiteView, userAgent: String?) {"
        ],
        [
            "app/common/src/main/java/com/phlox/tvwebbrowser/webengine/SiteViewSupport.kt",
            "/** Null if the engine shows pages only one way */",
            "/** The two Android-identity modes that need verified page-to-native video handoff. */\nval SiteView.videoHandoffGuardEnabled: Boolean\n    get() = this == SiteView.MOBILE || this == SiteView.DESKTOP_ANDROID\n\n/** Null if the engine shows pages only one way */"
        ],
        [
            "app/src/main/java/com/phlox/tvwebbrowser/player/NativePlayer.kt",
            "        val firstFrame: Boolean = false,\n    )",
            "        val firstFrame: Boolean = false,\n        /** Track discovery has completed and the media source is ready to play. */\n        val ready: Boolean = false,\n    )"
        ],
        [
            "app/src/main/java/com/phlox/tvwebbrowser/player/NativePlayer.kt",
            "            firstFrame = firstFrame,\n        )",
            "            firstFrame = firstFrame,\n            ready = player.playbackState == Player.STATE_READY,\n        )"
        ],
        [
            "app/src/main/java/com/phlox/tvwebbrowser/activity/main/TvShell.kt",
            "import com.phlox.tvwebbrowser.webengine.PageVideoMatch",
            "import com.phlox.tvwebbrowser.webengine.PageVideoMatch\nimport com.phlox.tvwebbrowser.webengine.siteView\nimport com.phlox.tvwebbrowser.webengine.videoHandoffGuardEnabled"
        ],
        [
            "app/src/main/java/com/phlox/tvwebbrowser/activity/main/TvShell.kt",
            "    private fun openBuiltInPlayer(video: PageVideo, startPosition: Double, pageMedia: Boolean, auto: Boolean = false) {",
            "    private fun openBuiltInPlayer(video: PageVideo, startPosition: Double, pageMedia: Boolean, auto: Boolean = false,\n                                  transferVideo: Boolean = false) {"
        ],
        [
            "app/src/main/java/com/phlox/tvwebbrowser/activity/main/TvShell.kt",
            "        //one video at a time: it ends the picture-in-picture window\n        PictureInPicturePlayback.end()\n        coverPageWithPlayer()\n        val state = controller.currentTabState.value\n        vb.vPlayerScreen.show(video, startPosition, pageMedia, auto, title = state.title, site = state.host)",
            "        // Only page-to-native handoffs in the affected Android identity modes, not explicit panel opens.\n        val requiresVideo = transferVideo && currentEngine?.siteView?.view?.videoHandoffGuardEnabled == true &&\n            (fullscreen || media?.bridgeVideoContent == true || (video.height ?: 0) > 0)\n        //one video at a time: it ends the picture-in-picture window\n        PictureInPicturePlayback.end()\n        coverPageWithPlayer()\n        val state = controller.currentTabState.value\n        vb.vPlayerScreen.show(video, startPosition, pageMedia, auto, title = state.title, site = state.host,\n            requireVideo = requiresVideo)"
        ],
        [
            "app/src/main/java/com/phlox/tvwebbrowser/activity/main/TvShell.kt",
            "            this@TvShell.openBuiltInPlayer(video, position, pageMedia = true, auto = true)",
            "            this@TvShell.openBuiltInPlayer(video, position, pageMedia = true, auto = true, transferVideo = true)"
        ],
        [
            "app/src/main/java/com/phlox/tvwebbrowser/activity/main/TvShell.kt",
            "        openBuiltInPlayer(video, mediaPosition(), pageMedia = true)",
            "        openBuiltInPlayer(video, mediaPosition(), pageMedia = true, transferVideo = true)"
        ],
        [
            "app/src/main/java/com/phlox/tvwebbrowser/activity/main/TvShell.kt",
            "                openBuiltInPlayer(video, position, pageMedia = true)",
            "                openBuiltInPlayer(video, position, pageMedia = true, transferVideo = true)"
        ],
        [
            "app/src/main/java/com/phlox/tvwebbrowser/activity/main/view/PlayerScreenView.kt",
            "import com.phlox.tvwebbrowser.player.PlayerStart",
            "import com.phlox.tvwebbrowser.player.PlayerStart\nimport com.phlox.tvwebbrowser.player.VideoHandoffGuard"
        ],
        [
            "app/src/main/java/com/phlox/tvwebbrowser/activity/main/view/PlayerScreenView.kt",
            "    private val start = PlayerStart(SystemClock::elapsedRealtime)",
            "    private val start = PlayerStart(SystemClock::elapsedRealtime)\n    private val videoHandoff = VideoHandoffGuard(SystemClock::elapsedRealtime)\n    private var handoffStartPosition: Double? = null"
        ],
        [
            "app/src/main/java/com/phlox/tvwebbrowser/activity/main/view/PlayerScreenView.kt",
            "             title: String? = null, site: String? = null) {\n        showScreen(video, pageMedia, title, site)",
            "             title: String? = null, site: String? = null, requireVideo: Boolean = false) {\n        showScreen(video, pageMedia, title, site)\n        videoHandoff.open(requireVideo)\n        handoffStartPosition = startPosition.takeIf { requireVideo }"
        ],
        [
            "app/src/main/java/com/phlox/tvwebbrowser/activity/main/view/PlayerScreenView.kt",
            "        showScreen(video, pageMedia, title, site)\n        //it shows its frame at once: no page under it meanwhile",
            "        showScreen(video, pageMedia, title, site)\n        videoHandoff.stop()\n        handoffStartPosition = null\n        //it shows its frame at once: no page under it meanwhile"
        ],
        [
            "app/src/main/java/com/phlox/tvwebbrowser/activity/main/view/PlayerScreenView.kt",
            "        val position = if (pageMedia) player.state.value?.media?.positionAt(SystemClock.elapsedRealtime()) else null",
            "        // An incorrect audio-only source may have a different timeline. Restore the original page position.\n        val position = if (pageMedia) {\n            if (exit == Exit.FAILED && handoffStartPosition != null && player.state.value?.firstFrame != true)\n                handoffStartPosition\n            else player.state.value?.media?.positionAt(SystemClock.elapsedRealtime())\n        } else null\n        videoHandoff.stop()\n        handoffStartPosition = null"
        ],
        [
            "app/src/main/java/com/phlox/tvwebbrowser/activity/main/view/PlayerScreenView.kt",
            "        if (state == null) return\n        if (start.check(state.firstFrame, state.error != null)) {",
            "        if (state == null) return\n        if (videoHandoff.active) {\n            val videos = state.tracks.groups.filter { it.type == C.TRACK_TYPE_VIDEO }\n            val audioSelected = state.tracks.groups.any { it.type == C.TRACK_TYPE_AUDIO && it.isSelected }\n            val supported = videos.any { group -> (0 until group.length).any { group.isTrackSupported(it) } }\n            val selected = videos.any { it.isSelected }\n            if ((!state.firstFrame && state.error != null) || videoHandoff.check(state.firstFrame, state.ready && state.media.playing,\n                    videos.isNotEmpty(), supported, selected, audioSelected)) {\n                // No safe related video source is available here: never guess another stream or pair unrelated audio.\n                // Existing FAILED exit resumes the site's own player and inhibits automatic reopening.\n                close(Exit.FAILED)\n                return\n            }\n        }\n        if (state.firstFrame) handoffStartPosition = null\n        if (start.check(state.firstFrame, state.error != null)) {"
        ],
        [
            "app/src/main/java/com/phlox/tvwebbrowser/webengine/webview/WebViewWebEngine.kt",
            "    private fun applySiteView(url: String?): Boolean {\n        if (isolatedGenerated) return false\n        if (!changesSiteView(url, hostView)) return false",
            "    private fun applySiteView(url: String?): Boolean {\n        if (isolatedGenerated) return false\n        webView?.setVideoHandoffMode(hostView)\n        if (!changesSiteView(url, hostView)) return false"
        ],
        [
            "app/common/src/test/java/com/phlox/tvwebbrowser/webengine/HlsPlaylistsTest.kt",
            "            \"https://cdn.com/hls/720/index.m3u8?token=1\", \"https://cdn.com/iframes.m3u8\")),\n            HlsPlaylist.parse(master, \"https://cdn.com/hls/master.m3u8?t=5\"))",
            "            \"https://cdn.com/hls/720/index.m3u8?token=1\", \"https://cdn.com/iframes.m3u8\"),\n            audioOnlyUris = setOf(\"https://cdn.com/hls/audio/ua.m3u8\"),\n            videoVariants = setOf(\"https://other.cdn/video1/hls/1080/t/index.m3u8\", \"https://cdn.com/hls/720/index.m3u8?token=1\")),\n            HlsPlaylist.parse(master, \"https://cdn.com/hls/master.m3u8?t=5\"))"
        ]
    ]
    for filename, old, new in changes:
        path = Path(root) / filename
        text = path.read_text()
        if text.count(old) != 1:
            raise ValueError("V74 video handoff anchor changed: " + filename + ": " + old[:80])
        path.write_text(text.replace(old, new, 1))
    for source, destination in [["BridgeVideoHandoffGuard.kt","app/src/main/java/com/phlox/tvwebbrowser/player/VideoHandoffGuard.kt"],["BridgeVideoHandoffGuardTest.kt","app/src/test/java/com/phlox/tvwebbrowser/player/BridgeVideoHandoffGuardTest.kt"],["BridgeHlsRoleTest.kt","app/common/src/test/java/com/phlox/tvwebbrowser/webengine/BridgeHlsRoleTest.kt"]]:
        shutil.copyfile(Path(here) / source, Path(root) / destination)
