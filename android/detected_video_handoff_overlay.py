"""V75: track-aware actual detected-video entrypoint and exact related HLS master."""
from pathlib import Path
import shutil

def apply(root, here):
    changes = [
        [
            "app/common/src/main/java/com/phlox/tvwebbrowser/webengine/PageVideos.kt",
            "    val mediaVideo: StateFlow<PageVideoMatch>\n}",
            "    val mediaVideo: StateFlow<PageVideoMatch>\n\n    /** Exact captured frame and manifest evidence for a detected-film handoff, never URL guesses. */\n    fun isInActiveMediaFrame(video: PageVideo): Boolean = false\n    fun prepareRelatedVideoMaster(video: PageVideo) {}\n    fun relatedVideoMaster(video: PageVideo, audioOnly: Boolean): PageVideo? = null\n}"
        ],
        [
            "app/common/src/main/java/com/phlox/tvwebbrowser/webengine/PageVideos.kt",
            "    fun videosOf(frame: F): List<PageVideo> = withoutVariants(resolved(frames[frame] ?: emptyList()))",
            "    fun videosOf(frame: F): List<PageVideo> = withoutVariants(resolved(frames[frame] ?: emptyList()))\n\n    fun hasCaptured(frame: F, selected: PageVideo): Boolean =\n        frames[frame].orEmpty().any { it.url == selected.url &&\n            (selected.pageUrl == null || it.pageUrl == selected.pageUrl) }\n\n    /** Unfiltered captures belonging to one exact frame; ambiguity across frames is unsafe. */\n    private fun capturedFrame(selected: PageVideo): List<PageVideo>? =\n        frames.values.filter { items ->\n            items.any { it.url == selected.url &&\n                (selected.pageUrl == null || it.pageUrl == selected.pageUrl) }\n        }.singleOrNull()\n\n    /** Bounded manifest reads; the existing HlsPlaylists limit/credentials remain authoritative. */\n    fun relatedProbeCandidates(selected: PageVideo): List<PageVideo> =\n        capturedFrame(selected).orEmpty().filter { it.kind == PageVideo.Kind.HLS }\n            .distinctBy { it.url }.take(8)\n\n    /**\n     * Select only a unique parent master explicitly referencing this exact URI and declaring a video variant.\n     * Before playback we replace only positively audio-only renditions, not a deliberate video-quality choice.\n     * After Media3 proves the chosen source lacks video, the same relation may justify one retry.\n     */\n    fun relatedVideoMaster(selected: PageVideo, audioOnly: Boolean): PageVideo? {\n        val items = capturedFrame(selected) ?: return null\n        return items.filter { candidate ->\n            if (candidate.kind != PageVideo.Kind.HLS || candidate.url == selected.url) return@filter false\n            val master = playlists(candidate.url) as? HlsPlaylist.Master ?: return@filter false\n            val audioEvidence = selected.url in master.audioOnlyUris ||\n                (playlists(selected.url) as? HlsPlaylist.Media)?.audioOnly == true\n            selected.url in master.playlists && master.videoVariants.isNotEmpty() && !master.audioOnly &&\n                (!audioOnly || audioEvidence)\n        }.distinctBy { it.url }.singleOrNull()\n    }"
        ],
        [
            "app/gecko/src/main/java/com/phlox/tvwebbrowser/webengine/gecko/GeckoWebEngine.kt",
            "    override val mediaVideo: StateFlow<PageVideoMatch> = _mediaVideo.asStateFlow()",
            "    override val mediaVideo: StateFlow<PageVideoMatch> = _mediaVideo.asStateFlow()\n    override fun isInActiveMediaFrame(video: PageVideo): Boolean =\n        mediaFrames.target()?.let { videos.hasCaptured(it, video) } == true\n    override fun prepareRelatedVideoMaster(video: PageVideo) = playlists.read(videos.relatedProbeCandidates(video))\n    override fun relatedVideoMaster(video: PageVideo, audioOnly: Boolean): PageVideo? =\n        videos.relatedVideoMaster(video, audioOnly)"
        ],
        [
            "app/src/main/java/com/phlox/tvwebbrowser/webengine/webview/WebViewMediaControls.kt",
            "    private val videos: PageVideoList<JavaScriptReplyProxy> = PageVideoList(playlists = playlists::get)",
            "    private val videos: PageVideoList<JavaScriptReplyProxy> = PageVideoList(playlists = playlists::get)\n    fun isInActiveMediaFrame(video: PageVideo): Boolean =\n        frames.target()?.let { videos.hasCaptured(it, video) } == true\n    fun prepareRelatedVideoMaster(video: PageVideo) = playlists.read(videos.relatedProbeCandidates(video))\n    fun relatedVideoMaster(video: PageVideo, audioOnly: Boolean): PageVideo? =\n        videos.relatedVideoMaster(video, audioOnly)"
        ],
        [
            "app/src/main/java/com/phlox/tvwebbrowser/webengine/webview/WebViewEx.kt",
            "    fun mediaCommand(command: MediaCommand) = mediaControls.command(command)",
            "    fun isInActiveMediaFrame(video: PageVideo): Boolean = mediaControls.isInActiveMediaFrame(video)\n    fun prepareRelatedVideoMaster(video: PageVideo) = mediaControls.prepareRelatedVideoMaster(video)\n    fun relatedVideoMaster(video: PageVideo, audioOnly: Boolean): PageVideo? =\n        mediaControls.relatedVideoMaster(video, audioOnly)\n    fun mediaCommand(command: MediaCommand) = mediaControls.command(command)"
        ],
        [
            "app/src/main/java/com/phlox/tvwebbrowser/webengine/webview/WebViewWebEngine.kt",
            "    override val mediaVideo: StateFlow<PageVideoMatch> = _mediaVideo.asStateFlow()",
            "    override val mediaVideo: StateFlow<PageVideoMatch> = _mediaVideo.asStateFlow()\n    override fun isInActiveMediaFrame(video: PageVideo): Boolean = webView?.isInActiveMediaFrame(video) == true\n    override fun prepareRelatedVideoMaster(video: PageVideo) { webView?.prepareRelatedVideoMaster(video) }\n    override fun relatedVideoMaster(video: PageVideo, audioOnly: Boolean): PageVideo? =\n        webView?.relatedVideoMaster(video, audioOnly)"
        ],
        [
            "app/src/main/java/com/phlox/tvwebbrowser/activity/main/TvShell.kt",
            "            val playing = isPageMedia(video)\n            openBuiltInPlayer(video, if (playing) mediaPosition() else 0.0, pageMedia = playing)",
            "            val playing = isPageMedia(video)\n            val support = currentEngine?.pageVideosSupport\n            val mode = currentEngine?.siteView?.view\n            val pageVideoEvidence = media?.bridgeVideoContent == true || media?.bridgeVideoRect != null ||\n                ((mediaVideo?.width ?: 0) > 8 && (mediaVideo?.height ?: 0) > 8)\n            val activeFrame = support?.isInActiveMediaFrame(video) == true\n            val plan = DetectedVideoPlayback.plan(video, mode, playing,\n                pageHasVideo = pageVideoEvidence,\n                inActiveFrame = activeFrame,\n                pagePosition = if (playing) mediaPosition() else 0.0,\n                relatedMaster = { selected ->\n                    support?.prepareRelatedVideoMaster(selected)\n                    support?.relatedVideoMaster(selected, audioOnly = true)\n                })\n            if (mode?.videoHandoffGuardEnabled == true)\n                Log.i(\"BridgeVideoHandoff\", \"origin=detected mode=$mode kind=${video.kind} expectedVideo=${plan.requireVideo} activeFrame=$activeFrame pageVideo=$pageVideoEvidence matched=$playing relatedMaster=${plan.masterChosen}\")\n            openBuiltInPlayer(plan.video, plan.position, pageMedia = plan.pageMedia, detectedVideo = plan.requireVideo)"
        ],
        [
            "app/src/main/java/com/phlox/tvwebbrowser/activity/main/TvShell.kt",
            "                                  transferVideo: Boolean = false) {",
            "                                  transferVideo: Boolean = false, detectedVideo: Boolean = false) {"
        ],
        [
            "app/src/main/java/com/phlox/tvwebbrowser/activity/main/TvShell.kt",
            "        val requiresVideo = transferVideo && currentEngine?.siteView?.view?.videoHandoffGuardEnabled == true &&\n            (fullscreen || media?.bridgeVideoContent == true || (video.height ?: 0) > 0)",
            "        val requiresVideo = currentEngine?.siteView?.view?.videoHandoffGuardEnabled == true &&\n            (detectedVideo || (transferVideo &&\n                (fullscreen || media?.bridgeVideoContent == true || (video.height ?: 0) > 0)))"
        ],
        [
            "app/src/main/java/com/phlox/tvwebbrowser/activity/main/TvShell.kt",
            "            requireVideo = requiresVideo)",
            "            requireVideo = requiresVideo, allowRelatedRetry = detectedVideo && requiresVideo)"
        ],
        [
            "app/src/main/java/com/phlox/tvwebbrowser/activity/main/TvShell.kt",
            "        override fun cookies(url: String): String? = controller.currentTab.value?.webEngine?.getCookies(url)",
            "        override fun cookies(url: String): String? = controller.currentTab.value?.webEngine?.getCookies(url)\n\n        override fun relatedVideoMaster(video: PageVideo): PageVideo? {\n            if (currentEngine?.siteView?.view?.videoHandoffGuardEnabled != true) return null\n            val candidate = currentEngine?.pageVideosSupport?.relatedVideoMaster(video, audioOnly = false) ?: return null\n            val filter = WebEngineFactory.siteFilter\n            if (filter != null && filter.active && filter.check(Uri.parse(candidate.url), false,\n                    controller.currentTab.value?.url?.let(Uri::parse)) != null) return null\n            return candidate\n        }\n\n        override fun onDetectedVideoUnavailable(noFirstFrame: Boolean) {\n            inBar(::showPageVideos)\n            NotificationView.show(vb.rlRoot, R.drawable.ic_video,\n                activity.getString(if (noFirstFrame) R.string.bridge_video_no_frame else R.string.bridge_video_no_track), top = true)\n        }"
        ],
        [
            "app/src/main/java/com/phlox/tvwebbrowser/activity/main/view/PlayerScreenView.kt",
            "        fun cookies(url: String): String?",
            "        fun cookies(url: String): String?\n        fun relatedVideoMaster(video: PageVideo): PageVideo? = null\n        fun onDetectedVideoUnavailable(noFirstFrame: Boolean = false) {}"
        ],
        [
            "app/src/main/java/com/phlox/tvwebbrowser/activity/main/view/PlayerScreenView.kt",
            "    private var handoffStartPosition: Double? = null",
            "    private var handoffStartPosition: Double? = null\n    private var retryRelatedMaster = false\n    private var detectedHandoff = false\n    private val frameWatch = VideoPresentationWatch(SystemClock::elapsedRealtime)"
        ],
        [
            "app/src/main/java/com/phlox/tvwebbrowser/activity/main/view/PlayerScreenView.kt",
            "             title: String? = null, site: String? = null, requireVideo: Boolean = false) {\n        showScreen(video, pageMedia, title, site)\n        videoHandoff.open(requireVideo)\n        handoffStartPosition = startPosition.takeIf { requireVideo }",
            "             title: String? = null, site: String? = null, requireVideo: Boolean = false,\n             allowRelatedRetry: Boolean = false) {\n        showScreen(video, pageMedia, title, site)\n        videoHandoff.open(requireVideo)\n        handoffStartPosition = startPosition.takeIf { requireVideo }\n        detectedHandoff = requireVideo && allowRelatedRetry\n        retryRelatedMaster = detectedHandoff\n        frameWatch.open(requireVideo)"
        ],
        [
            "app/src/main/java/com/phlox/tvwebbrowser/activity/main/view/PlayerScreenView.kt",
            "        videoHandoff.stop()\n        handoffStartPosition = null\n        //it shows its frame at once: no page under it meanwhile",
            "        videoHandoff.stop()\n        handoffStartPosition = null\n        retryRelatedMaster = false\n        detectedHandoff = false\n        frameWatch.stop()\n        //it shows its frame at once: no page under it meanwhile"
        ],
        [
            "app/src/main/java/com/phlox/tvwebbrowser/activity/main/view/PlayerScreenView.kt",
            "        videoHandoff.stop()\n        handoffStartPosition = null\n        vb.vPanel.close()",
            "        videoHandoff.stop()\n        handoffStartPosition = null\n        retryRelatedMaster = false\n        detectedHandoff = false\n        frameWatch.stop()\n        vb.vPanel.close()"
        ],
        [
            "app/src/main/java/com/phlox/tvwebbrowser/activity/main/view/PlayerScreenView.kt",
            "import android.os.SystemClock",
            "import android.os.SystemClock\nimport android.util.Log\nimport com.phlox.tvwebbrowser.player.VideoPresentationWatch"
        ],
        [
            "app/src/main/java/com/phlox/tvwebbrowser/activity/main/view/PlayerScreenView.kt",
            "            if ((!state.firstFrame && state.error != null) || videoHandoff.check(state.firstFrame, state.ready && state.media.playing,\n                    videos.isNotEmpty(), supported, selected, audioSelected)) {\n                // No safe related video source is available here: never guess another stream or pair unrelated audio.\n                // Existing FAILED exit resumes the site's own player and inhibits automatic reopening.\n                close(Exit.FAILED)\n                return\n            }\n        }\n        if (state.firstFrame) handoffStartPosition = null",
            "            if ((!state.firstFrame && state.error != null) || videoHandoff.check(state.firstFrame, state.ready && state.media.playing,\n                    videos.isNotEmpty(), supported, selectedSupported, audioSelected)) {\n                Log.i(\"BridgeVideoHandoff\", \"reject kind=${state.video.kind} ready=${state.ready} videoGroups=${videos.size} supported=$supported selected=$selected selectedSupported=$selectedSupported audio=$audioSelected\")\n                val related = if (retryRelatedMaster) callback.relatedVideoMaster(state.video) else null\n                retryRelatedMaster = false\n                if (related != null && related.url != state.video.url) {\n                    // Same frame, exact manifest relation, one retry at the original position with its own headers.\n                    Log.i(\"BridgeVideoHandoff\", \"retry relatedMaster kind=${related.kind}\")\n                    vb.vPlayer.player = null\n                    showPageUnder(true)\n                    captionHeight = null\n                    start.stop()\n                    removeCallbacks(startCheck)\n                    videoHandoff.open(true)\n                    frameWatch.open(true)\n                    player.open(related, callback.cookies(related.url), handoffStartPosition ?: 0.0,\n                        ownFrameRate = matchFrameRate)\n                    bindPlayer()\n                    return\n                }\n                // A detected row not known to be the page's active film goes back to the list, not a different video.\n                if (detectedHandoff && !pageMedia) {\n                    close(Exit.BACK)\n                    callback.onDetectedVideoUnavailable()\n                } else close(Exit.FAILED)\n                return\n            }\n            when (frameWatch.check(state.firstFrame, state.ready && state.media.playing && state.media.rate > 0.0,\n                    selectedSupported, state.media.position, state.media.rate)) {\n                VideoPresentationWatch.Event.DIAGNOSTIC -> Log.i(\"BridgeVideoHandoff\",\n                    \"selectedVideo=true firstFrame=false playbackAdvancing=true kind=${state.video.kind}\")\n                VideoPresentationWatch.Event.FALLBACK -> {\n                    // This is not an audio-only source diagnosis. A selected video advanced without a frame;\n                    // do not guess alternative manifests, return safely to the page/list.\n                    Log.i(\"BridgeVideoHandoff\", \"selectedVideo=true firstFrameTimeout=true playbackAdvancing=true kind=${state.video.kind}\")\n                    retryRelatedMaster = false\n                    if (detectedHandoff && !pageMedia) {\n                        close(Exit.BACK)\n                        callback.onDetectedVideoUnavailable(noFirstFrame = true)\n                    } else close(Exit.FAILED)\n                    return\n                }\n                VideoPresentationWatch.Event.NONE -> Unit\n            }\n            if (state.firstFrame) Log.i(\"BridgeVideoHandoff\", \"accepted videoFrame=true kind=${state.video.kind}\")\n        }\n        if (state.firstFrame) {\n            handoffStartPosition = null\n            retryRelatedMaster = false\n        }"
        ],
        [
            "app/src/main/res/values/strings.xml",
            "</resources>",
            "    <string name=\"bridge_video_no_track\">The selected stream has no playable video track.</string>\n    <string name=\"bridge_video_no_frame\">Playback advanced, but no video frame was rendered.</string>\n</resources>"
        ],
        [
            "app/src/main/res/values-pl/strings.xml",
            "</resources>",
            "    <string name=\"bridge_video_no_track\">Wybrany strumień nie zawiera dostępnej ścieżki obrazu.</string>\n    <string name=\"bridge_video_no_frame\">Odtwarzanie trwało, ale obraz nie został wyświetlony.</string>\n</resources>"
        ],
        [
            "app/src/main/java/com/phlox/tvwebbrowser/activity/main/view/PlayerScreenView.kt",
            "            val selected = videos.any { it.isSelected }",
            "            val selected = videos.any { it.isSelected }\n            val selectedSupported = videos.any { group ->\n                (0 until group.length).any { group.isTrackSupported(it) && group.isTrackSelected(it) }\n            }"
        ]
    ]
    for filename, old, new in changes:
        path = Path(root) / filename
        text = path.read_text()
        if text.count(old) != 1:
            raise ValueError("V75 detected handoff anchor changed: " + filename + ": " + old[:80])
        path.write_text(text.replace(old, new, 1))
    for source, destination in [["BridgeDetectedVideoPlayback.kt","app/src/main/java/com/phlox/tvwebbrowser/activity/main/DetectedVideoPlayback.kt"],["BridgeDetectedVideoPlaybackTest.kt","app/src/test/java/com/phlox/tvwebbrowser/activity/main/BridgeDetectedVideoPlaybackTest.kt"],["BridgeRelatedHlsMasterTest.kt","app/common/src/test/java/com/phlox/tvwebbrowser/webengine/BridgeRelatedHlsMasterTest.kt"],["BridgeVideoPresentationWatch.kt","app/src/main/java/com/phlox/tvwebbrowser/player/VideoPresentationWatch.kt"],["BridgeVideoPresentationWatchTest.kt","app/src/test/java/com/phlox/tvwebbrowser/player/BridgeVideoPresentationWatchTest.kt"]]:
        shutil.copyfile(Path(here) / source, Path(root) / destination)
