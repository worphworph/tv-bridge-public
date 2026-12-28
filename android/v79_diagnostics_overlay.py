"""Optional V79 diagnostics only; exact baseline playback, never chooses or restarts streams."""
import os
from pathlib import Path
def apply(root, here):
    changes = [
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
        "        if (state.firstFrame && pageUnder) {\n            showPageUnder(false)",
        "        if (state.firstFrame && pageUnder) {\n            traceSurface(\"firstFrameBeforeOverlay\")\n            diagnosticAttempt?.counters(\"firstFrameView\")\n            showPageUnder(false)\n            traceSurface(\"firstFrameAfterOverlay\")"
    ],
    [
        "app/src/main/java/com/phlox/tvwebbrowser/activity/main/view/PlayerScreenView.kt",
        "    private val start = PlayerStart(SystemClock::elapsedRealtime)",
        "    private val start = PlayerStart(SystemClock::elapsedRealtime)\n    private var diagnosticTrace: PlaybackTrace? = null\n    private var diagnosticAttempt: PlaybackTrace.Attempt? = null\n    private var diagnosticHolder: SurfaceHolder? = null\n    private val diagnosticSurfaceCallback = object : SurfaceHolder.Callback {\n        override fun surfaceCreated(holder: SurfaceHolder) = traceSurface(\"created\")\n        override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) =\n            traceSurface(\"changed\")\n        override fun surfaceDestroyed(holder: SurfaceHolder) = traceSurface(\"destroyed\")\n    }\n\n    private fun traceSurface(reason: String) {\n        val trace = diagnosticAttempt ?: return\n        val view = vb.vPlayer.videoSurfaceView\n        val surfaceView = view as? SurfaceView\n        val surface = surfaceView?.holder?.surface\n        val rect = surfaceView?.holder?.surfaceFrame\n        val detail = \"surface reason=$reason type=${if (surfaceView != null) \"SurfaceView\" else if (view != null) \"Other\" else \"None\"} valid=${surface?.isValid ?: false} object=${surface?.let { PlaybackTrace.objectId(it) } ?: \"-\"} \" +\n            \"attached=${view?.isAttachedToWindow ?: false} shown=${view?.isShown ?: false} visibility=${view?.visibility ?: -1} \" +\n            \"size=${view?.width ?: -1}x${view?.height ?: -1} holderSize=${rect?.width() ?: -1}x${rect?.height() ?: -1} \" +\n            \"playerShown=${vb.vPlayer.isShown} playerSize=${vb.vPlayer.width}x${vb.vPlayer.height} screenShown=$isShown \" +\n            \"windowVisibility=$windowVisibility alpha=${view?.alpha ?: -1f} z=${view?.z ?: -1f} mediaOverlayConfigured=${surfaceView != null} pageUnder=$pageUnder scrim=${vb.vStartScrim.isVisible}\"\n        if (reason.startsWith(\"noFrame\") || reason == \"reject\" || reason.startsWith(\"firstFrame\"))\n            trace.criticalUnique(\"surface_$reason\", detail)\n        else trace.unique(\"surface_$reason\", detail)\n    }\n\n    private fun beginTrace(trace: PlaybackTrace?, video: PageVideo) {\n        endTrace(\"replaced\")\n        diagnosticTrace = trace\n        diagnosticAttempt = trace?.begin(video, \"initial\")\n        if (diagnosticAttempt != null) {\n            diagnosticHolder = (vb.vPlayer.videoSurfaceView as? SurfaceView)?.holder\n            diagnosticHolder?.addCallback(diagnosticSurfaceCallback)\n            traceSurface(\"beforeShow\")\n        }\n    }\n\n    private fun endTrace(reason: String) {\n        traceSurface(\"end\")\n        diagnosticAttempt?.finish(reason)\n        diagnosticHolder?.removeCallback(diagnosticSurfaceCallback)\n        diagnosticHolder = null\n        diagnosticAttempt = null\n        diagnosticTrace = null\n    }"
    ],
    [
        "app/src/main/java/com/phlox/tvwebbrowser/activity/main/view/PlayerScreenView.kt",
        "import com.phlox.tvwebbrowser.player.PlayerStart",
        "import com.phlox.tvwebbrowser.player.PlayerStart\nimport com.phlox.tvwebbrowser.player.PlaybackTrace"
    ],
    [
        "app/src/main/java/com/phlox/tvwebbrowser/activity/main/view/PlayerScreenView.kt",
        "             title: String? = null, site: String? = null) {\n        showScreen(video, pageMedia, title, site)",
        "             title: String? = null, site: String? = null, trace: PlaybackTrace? = null) {\n        beginTrace(trace, video)\n        showScreen(video, pageMedia, title, site)\n        traceSurface(\"shown\")"
    ],
    [
        "app/src/main/java/com/phlox/tvwebbrowser/activity/main/TvShell.kt",
        "import com.phlox.tvwebbrowser.webengine.PageVideoMatch",
        "import com.phlox.tvwebbrowser.webengine.PageVideoMatch\nimport com.phlox.tvwebbrowser.webengine.siteView\nimport com.phlox.tvwebbrowser.player.PlaybackTrace"
    ],
    [
        "app/src/main/java/com/phlox/tvwebbrowser/activity/main/TvShell.kt",
        "            openBuiltInPlayer(video, if (playing) mediaPosition() else 0.0, pageMedia = playing)",
        "            val trace = PlaybackTrace.detected(currentEngine?.siteView?.view, video, playing)\n            openBuiltInPlayer(video, if (playing) mediaPosition() else 0.0, pageMedia = playing, diagnosticTrace = trace)"
    ],
    [
        "app/src/main/java/com/phlox/tvwebbrowser/activity/main/TvShell.kt",
        "    private fun openBuiltInPlayer(video: PageVideo, startPosition: Double, pageMedia: Boolean, auto: Boolean = false) {",
        "    private fun openBuiltInPlayer(video: PageVideo, startPosition: Double, pageMedia: Boolean, auto: Boolean = false,\n                                  diagnosticTrace: PlaybackTrace? = null) {"
    ],
    [
        "app/src/main/java/com/phlox/tvwebbrowser/activity/main/TvShell.kt",
        "        vb.vPlayerScreen.show(video, startPosition, pageMedia, auto, title = state.title, site = state.host)",
        "        vb.vPlayerScreen.show(video, startPosition, pageMedia, auto, title = state.title, site = state.host, trace = diagnosticTrace)"
    ],
    [
        "app/common/src/main/java/com/phlox/tvwebbrowser/webengine/PageVideos.kt",
        "        if (videos.isEmpty()) frames.remove(frame) else frames[frame] = videos\n        for (video in videos) if (video.url !in order) order[video.url] = order.size\n        return videos()",
        "        val diagnosticBefore = frames[frame].orEmpty()\n        if (videos.isEmpty()) frames.remove(frame) else frames[frame] = videos\n        for (video in videos) if (video.url !in order) order[video.url] = order.size\n        val updated = videos()\n        BridgeMetadataDiagnostics.record(frame, diagnosticBefore, videos, updated)\n        return updated"
    ]
]
    for filename, old, new in changes:
        path=Path(root)/filename
        text=path.read_text()
        if text.count(old)!=1: raise ValueError("V79 diagnostic anchor changed: "+filename+": "+old[:80])
        path.write_text(text.replace(old,new,1))
    flag=os.environ.get("TV_BRIDGE_PLAYBACK_DIAGNOSTICS","0")
    if flag not in ("0","1"): raise ValueError("invalid diagnostics flag")
    for src,dst in (("BridgePlaybackTrace.kt","app/src/main/java/com/phlox/tvwebbrowser/player/PlaybackTrace.kt"),
                    ("BridgeMetadataDiagnostics.kt","app/common/src/main/java/com/phlox/tvwebbrowser/webengine/BridgeMetadataDiagnostics.kt")):
        text=(Path(here)/src).read_text()
        if text.count("__BRIDGE_DIAGNOSTICS_ENABLED__")!=1: raise ValueError("diagnostic flag anchor")
        (Path(root)/dst).write_text(text.replace("__BRIDGE_DIAGNOSTICS_ENABLED__","true" if flag=="1" else "false"))
