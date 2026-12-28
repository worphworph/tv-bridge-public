"""Bounded opt-in Media3/surface diagnostics; no playback behavior changes."""
import os
from pathlib import Path

def apply(root, here):
    changes = [
        [
            "app/src/main/java/com/phlox/tvwebbrowser/activity/main/TvShell.kt",
            "import com.phlox.tvwebbrowser.webengine.PageVideoMatch",
            "import com.phlox.tvwebbrowser.webengine.PageVideoMatch\nimport com.phlox.tvwebbrowser.player.PlaybackTrace"
        ],
        [
            "app/src/main/java/com/phlox/tvwebbrowser/activity/main/TvShell.kt",
            "            if (mode?.videoHandoffGuardEnabled == true)\n                Log.i(\"BridgeVideoHandoff\", \"origin=detected mode=$mode kind=${video.kind} expectedVideo=${plan.requireVideo} activeFrame=$activeFrame pageVideo=$pageVideoEvidence matched=$playing relatedMaster=${plan.masterChosen}\")\n            openBuiltInPlayer(plan.video, plan.position, pageMedia = plan.pageMedia, detectedVideo = plan.requireVideo)",
            "            val trace = PlaybackTrace.detected(mode, video, plan.video, plan.requireVideo,\n                playing, activeFrame, pageVideoEvidence, plan.masterChosen)\n            openBuiltInPlayer(plan.video, plan.position, pageMedia = plan.pageMedia,\n                detectedVideo = plan.requireVideo, diagnosticTrace = trace)"
        ],
        [
            "app/src/main/java/com/phlox/tvwebbrowser/activity/main/TvShell.kt",
            "                                  transferVideo: Boolean = false, detectedVideo: Boolean = false) {",
            "                                  transferVideo: Boolean = false, detectedVideo: Boolean = false,\n                                  diagnosticTrace: PlaybackTrace? = null) {"
        ],
        [
            "app/src/main/java/com/phlox/tvwebbrowser/activity/main/TvShell.kt",
            "            if (!auto) NotificationView.show(vb.rlRoot, R.drawable.ic_video,\n                activity.getString(com.phlox.tvwebbrowser.common.R.string.site_blocked_title))",
            "            diagnosticTrace?.note(\"blockedBySiteFilter=true\")\n            if (!auto) NotificationView.show(vb.rlRoot, R.drawable.ic_video,\n                activity.getString(com.phlox.tvwebbrowser.common.R.string.site_blocked_title))"
        ],
        [
            "app/src/main/java/com/phlox/tvwebbrowser/activity/main/TvShell.kt",
            "            requireVideo = requiresVideo, allowRelatedRetry = detectedVideo && requiresVideo)",
            "            requireVideo = requiresVideo, allowRelatedRetry = detectedVideo && requiresVideo,\n            trace = diagnosticTrace)"
        ],
        [
            "app/src/main/java/com/phlox/tvwebbrowser/player/NativePlayer.kt",
            "    private var firstFrame = false",
            "    private var firstFrame = false\n    private var diagnostic: PlaybackTrace.Attempt? = null"
        ],
        [
            "app/src/main/java/com/phlox/tvwebbrowser/player/NativePlayer.kt",
            "    fun open(video: PageVideo, cookies: String?, startPosition: Double = 0.0, ownFrameRate: Boolean = false) {\n        release()\n        this.video = video",
            "    fun open(video: PageVideo, cookies: String?, startPosition: Double = 0.0, ownFrameRate: Boolean = false,\n             trace: PlaybackTrace.Attempt? = null) {\n        release()\n        diagnostic = trace\n        this.video = video"
        ],
        [
            "app/src/main/java/com/phlox/tvwebbrowser/player/NativePlayer.kt",
            "        player.addListener(listener)\n        val item = MediaItem.Builder()",
            "        player.addListener(listener)\n        trace?.let { player.addAnalyticsListener(PlaybackTrace.Analytics(it)) }\n        val item = MediaItem.Builder()"
        ],
        [
            "app/src/main/java/com/phlox/tvwebbrowser/player/NativePlayer.kt",
            "        player?.removeListener(listener)\n        player?.release()",
            "        player?.removeListener(listener)\n        diagnostic?.counters(\"nativeRelease\")\n        player?.release()\n        diagnostic = null"
        ],
        [
            "app/src/main/java/com/phlox/tvwebbrowser/player/NativePlayer.kt",
            "            if (events.contains(Player.EVENT_RENDERED_FIRST_FRAME)) firstFrame = true\n            update()",
            "            if (events.contains(Player.EVENT_RENDERED_FIRST_FRAME)) firstFrame = true\n            if (events.contains(Player.EVENT_TRACKS_CHANGED)) diagnostic?.tracks(player.currentTracks)\n            update()"
        ],
        [
            "app/src/main/java/com/phlox/tvwebbrowser/player/NativePlayer.kt",
            "        val video = video ?: return\n        val duration = player.duration",
            "        val video = video ?: return\n        diagnostic?.state(player, firstFrame)\n        val duration = player.duration"
        ],
        [
            "app/src/main/java/com/phlox/tvwebbrowser/activity/main/view/PlayerScreenView.kt",
            "import android.view.SurfaceView",
            "import android.view.SurfaceView\nimport android.view.SurfaceHolder"
        ],
        [
            "app/src/main/java/com/phlox/tvwebbrowser/activity/main/view/PlayerScreenView.kt",
            "import com.phlox.tvwebbrowser.player.VideoPresentationWatch",
            "import com.phlox.tvwebbrowser.player.VideoPresentationWatch\nimport com.phlox.tvwebbrowser.player.PlaybackTrace"
        ],
        [
            "app/src/main/java/com/phlox/tvwebbrowser/activity/main/view/PlayerScreenView.kt",
            "    private val frameWatch = VideoPresentationWatch(SystemClock::elapsedRealtime)",
            "    private val frameWatch = VideoPresentationWatch(SystemClock::elapsedRealtime)\n    private var diagnosticTrace: PlaybackTrace? = null\n    private var diagnosticAttempt: PlaybackTrace.Attempt? = null\n    private var diagnosticHolder: SurfaceHolder? = null\n    private val diagnosticSurfaceCallback = object : SurfaceHolder.Callback {\n        override fun surfaceCreated(holder: SurfaceHolder) = traceSurface(\"created\")\n        override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) =\n            traceSurface(\"changed\")\n        override fun surfaceDestroyed(holder: SurfaceHolder) = traceSurface(\"destroyed\")\n    }\n\n    private fun traceSurface(reason: String) {\n        val trace = diagnosticAttempt ?: return\n        val view = vb.vPlayer.videoSurfaceView\n        val surfaceView = view as? SurfaceView\n        val surface = surfaceView?.holder?.surface\n        val rect = surfaceView?.holder?.surfaceFrame\n        val detail = \"surface reason=$reason type=${if (surfaceView != null) \"SurfaceView\" else if (view != null) \"Other\" else \"None\"} valid=${surface?.isValid ?: false} object=${surface?.let { PlaybackTrace.objectId(it) } ?: \"-\"} \" +\n            \"attached=${view?.isAttachedToWindow ?: false} shown=${view?.isShown ?: false} visibility=${view?.visibility ?: -1} \" +\n            \"size=${view?.width ?: -1}x${view?.height ?: -1} holderSize=${rect?.width() ?: -1}x${rect?.height() ?: -1} \" +\n            \"playerShown=${vb.vPlayer.isShown} playerSize=${vb.vPlayer.width}x${vb.vPlayer.height} screenShown=$isShown \" +\n            \"windowVisibility=$windowVisibility alpha=${view?.alpha ?: -1f} z=${view?.z ?: -1f} mediaOverlayConfigured=${surfaceView != null} pageUnder=$pageUnder scrim=${vb.vStartScrim.isVisible}\"\n        if (reason.startsWith(\"noFrame\") || reason == \"reject\" || reason.startsWith(\"firstFrame\"))\n            trace.criticalUnique(\"surface_$reason\", detail)\n        else trace.unique(\"surface_$reason\", detail)\n    }\n\n    private fun beginTrace(trace: PlaybackTrace?, video: PageVideo) {\n        endTrace(\"replaced\")\n        diagnosticTrace = trace\n        diagnosticAttempt = trace?.begin(video, \"initial\")\n        if (diagnosticAttempt != null) {\n            diagnosticHolder = (vb.vPlayer.videoSurfaceView as? SurfaceView)?.holder\n            diagnosticHolder?.addCallback(diagnosticSurfaceCallback)\n            traceSurface(\"beforeShow\")\n        }\n    }\n\n    private fun endTrace(reason: String) {\n        traceSurface(\"end\")\n        diagnosticAttempt?.finish(reason)\n        diagnosticHolder?.removeCallback(diagnosticSurfaceCallback)\n        diagnosticHolder = null\n        diagnosticAttempt = null\n        diagnosticTrace = null\n    }"
        ],
        [
            "app/src/main/java/com/phlox/tvwebbrowser/activity/main/view/PlayerScreenView.kt",
            "             allowRelatedRetry: Boolean = false) {\n        showScreen(video, pageMedia, title, site)",
            "             allowRelatedRetry: Boolean = false, trace: PlaybackTrace? = null) {\n        beginTrace(trace, video)\n        showScreen(video, pageMedia, title, site)\n        traceSurface(\"shown\")"
        ],
        [
            "app/src/main/java/com/phlox/tvwebbrowser/activity/main/view/PlayerScreenView.kt",
            "        player.open(video, callback.cookies(video.url), startPosition, ownFrameRate = matchFrameRate)",
            "        player.open(video, callback.cookies(video.url), startPosition, ownFrameRate = matchFrameRate, trace = diagnosticAttempt)"
        ],
        [
            "app/src/main/java/com/phlox/tvwebbrowser/activity/main/view/PlayerScreenView.kt",
            "    fun adopt(player: NativePlayer, pageMedia: Boolean = false, title: String? = null, site: String? = null) {",
            "    fun adopt(player: NativePlayer, pageMedia: Boolean = false, title: String? = null, site: String? = null) {\n        endTrace(\"adopt\")"
        ],
        [
            "app/src/main/java/com/phlox/tvwebbrowser/activity/main/view/PlayerScreenView.kt",
            "        vb.vStartScrim.isVisible = under\n    }",
            "        vb.vStartScrim.isVisible = under\n        diagnosticAttempt?.unique(\"pageOverlay\", \"pageOverlay under=$under scrim=${vb.vStartScrim.isVisible}\")\n        traceSurface(if (under) \"pageUnder\" else \"pageHidden\")\n    }"
        ],
        [
            "app/src/main/java/com/phlox/tvwebbrowser/activity/main/view/PlayerScreenView.kt",
            "        vb.vPlayer.player = player.exoPlayer\n        keys.setFullscreen(true)",
            "        vb.vPlayer.player = player.exoPlayer\n        traceSurface(\"bound\")\n        keys.setFullscreen(true)"
        ],
        [
            "app/src/main/java/com/phlox/tvwebbrowser/activity/main/view/PlayerScreenView.kt",
            "        callback.onClosed(Exit.ELSEWHERE, null)\n        callback.openPictureInPicture()",
            "        endTrace(\"pip\")\n        callback.onClosed(Exit.ELSEWHERE, null)\n        callback.openPictureInPicture()"
        ],
        [
            "app/src/main/java/com/phlox/tvwebbrowser/activity/main/view/PlayerScreenView.kt",
            "        callback.onClosed(exit, position)\n    }",
            "        endTrace(\"close_${exit.name}\")\n        callback.onClosed(exit, position)\n    }"
        ],
        [
            "app/src/main/java/com/phlox/tvwebbrowser/activity/main/view/PlayerScreenView.kt",
            "        vb.vPlayer.isVisible = false\n    }\n\n    private fun hideError()",
            "        vb.vPlayer.isVisible = false\n        traceSurface(\"hidden\")\n    }\n\n    private fun hideError()"
        ],
        [
            "app/src/main/java/com/phlox/tvwebbrowser/activity/main/view/PlayerScreenView.kt",
            "    fun onPause() {\n        player.pause()",
            "    fun onPause() {\n        traceSurface(\"pause\")\n        player.pause()"
        ],
        [
            "app/src/main/java/com/phlox/tvwebbrowser/activity/main/view/PlayerScreenView.kt",
            "    fun onResume() = frameRates.resume()",
            "    fun onResume() {\n        frameRates.resume()\n        traceSurface(\"resume\")\n    }"
        ],
        [
            "app/src/main/java/com/phlox/tvwebbrowser/activity/main/view/PlayerScreenView.kt",
            "                Log.i(\"BridgeVideoHandoff\", \"reject kind=${state.video.kind} ready=${state.ready} videoGroups=${videos.size} supported=$supported selected=$selected selectedSupported=$selectedSupported audio=$audioSelected\")",
            "                diagnosticAttempt?.critical(\"reject kind=${state.video.kind} ready=${state.ready} videoGroups=${videos.size} supported=$supported selected=$selected selectedSupported=$selectedSupported audio=$audioSelected\")\n                diagnosticAttempt?.counters(\"reject\")\n                traceSurface(\"reject\")"
        ],
        [
            "app/src/main/java/com/phlox/tvwebbrowser/activity/main/view/PlayerScreenView.kt",
            "                    Log.i(\"BridgeVideoHandoff\", \"retry relatedMaster kind=${related.kind}\")\n                    vb.vPlayer.player = null",
            "                    diagnosticAttempt?.critical(\"retry relatedMaster=true kind=${related.kind}\")\n                    diagnosticAttempt?.finish(\"retry\")\n                    diagnosticAttempt = diagnosticTrace?.begin(related, \"relatedMaster\")\n                    vb.vPlayer.player = null"
        ],
        [
            "app/src/main/java/com/phlox/tvwebbrowser/activity/main/view/PlayerScreenView.kt",
            "                    player.open(related, callback.cookies(related.url), handoffStartPosition ?: 0.0,\n                        ownFrameRate = matchFrameRate)",
            "                    player.open(related, callback.cookies(related.url), handoffStartPosition ?: 0.0,\n                        ownFrameRate = matchFrameRate, trace = diagnosticAttempt)"
        ],
        [
            "app/src/main/java/com/phlox/tvwebbrowser/activity/main/view/PlayerScreenView.kt",
            "                VideoPresentationWatch.Event.DIAGNOSTIC -> Log.i(\"BridgeVideoHandoff\",\n                    \"selectedVideo=true firstFrame=false playbackAdvancing=true kind=${state.video.kind}\")",
            "                VideoPresentationWatch.Event.DIAGNOSTIC -> {\n                    diagnosticAttempt?.event(\"selectedVideo=true firstFrame=false playbackAdvancing=true kind=${state.video.kind}\")\n                    diagnosticAttempt?.counters(\"noFrame\")\n                    traceSurface(\"noFrame\")\n                }"
        ],
        [
            "app/src/main/java/com/phlox/tvwebbrowser/activity/main/view/PlayerScreenView.kt",
            "                    Log.i(\"BridgeVideoHandoff\", \"selectedVideo=true firstFrameTimeout=true playbackAdvancing=true kind=${state.video.kind}\")",
            "                    diagnosticAttempt?.critical(\"selectedVideo=true firstFrameTimeout=true playbackAdvancing=true kind=${state.video.kind}\")\n                    diagnosticAttempt?.counters(\"noFrameTimeout\")\n                    traceSurface(\"noFrameTimeout\")"
        ],
        [
            "app/src/main/java/com/phlox/tvwebbrowser/activity/main/view/PlayerScreenView.kt",
            "            if (state.firstFrame) Log.i(\"BridgeVideoHandoff\", \"accepted videoFrame=true kind=${state.video.kind}\")",
            "            if (state.firstFrame) diagnosticAttempt?.event(\"accepted videoFrame=true kind=${state.video.kind}\")"
        ],
        [
            "app/src/main/java/com/phlox/tvwebbrowser/activity/main/view/PlayerScreenView.kt",
            "        if (state.firstFrame && pageUnder) {\n            showPageUnder(false)",
            "        if (state.firstFrame && pageUnder) {\n            traceSurface(\"firstFrameBeforeOverlay\")\n            diagnosticAttempt?.counters(\"firstFrameView\")\n            showPageUnder(false)\n            traceSurface(\"firstFrameAfterOverlay\")"
        ]
    ]
    for filename, old, new in changes:
        path = Path(root) / filename
        text = path.read_text()
        if text.count(old) != 1:
            raise ValueError("V75 playback diagnostics anchor changed: " + filename + ": " + old[:80])
        path.write_text(text.replace(old, new, 1))
    enabled = os.environ.get("TV_BRIDGE_PLAYBACK_DIAGNOSTICS", "0")
    if enabled not in ("0", "1"):
        raise ValueError("Invalid playback diagnostics flag")
    source = (Path(here) / "BridgePlaybackTrace.kt").read_text()
    if source.count("__BRIDGE_DIAGNOSTICS_ENABLED__") != 1:
        raise ValueError("Playback diagnostics flag anchor changed")
    (Path(root) / "app/src/main/java/com/phlox/tvwebbrowser/player/PlaybackTrace.kt").write_text(
        source.replace("__BRIDGE_DIAGNOSTICS_ENABLED__", "true" if enabled == "1" else "false"))
