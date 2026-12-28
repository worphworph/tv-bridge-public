package com.phlox.tvwebbrowser.player

import android.os.SystemClock
import android.util.Log
import android.view.Surface
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.PlaybackException
import androidx.media3.common.Tracks
import androidx.media3.common.VideoSize
import androidx.media3.datasource.HttpDataSource
import androidx.media3.exoplayer.DecoderCounters
import androidx.media3.exoplayer.DecoderReuseEvaluation
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.media3.exoplayer.source.LoadEventInfo
import androidx.media3.exoplayer.source.MediaLoadData
import com.phlox.tvwebbrowser.webengine.PageVideo
import com.phlox.tvwebbrowser.webengine.SiteView
import java.io.IOException
import java.util.concurrent.atomic.AtomicLong

/**
 * Opt-in diagnostic build only. IDs are process-local counters, not URLs, accounts, or persisted identifiers.
 * No request data or exception messages are read/logged. All callbacks are observations, never playback actions.
 */
class PlaybackTrace private constructor(private val id: Long) {
    private var attemptCount = 0
    fun note(message: String) = Log.i(TAG, "id=$id session $message")
    fun begin(video: PageVideo, reason: String): Attempt = Attempt(id, ++attemptCount).also {
        it.event("open reason=$reason kind=${video.kind} advertised=${video.width ?: -1}x${video.height ?: -1}")
    }

    class Attempt internal constructor(private val id: Long, private val attempt: Int) {
        private var closed = false
        private var events = 0
        private var criticalEvents = 0
        private val last = LinkedHashMap<String, String>()
        private var snapshots = 0
        private var dropped = 0L
        private var loadErrors = 0
        private var videoCounters: DecoderCounters? = null
        private var lastPosition: Long? = null
        private var lastAt = 0L
        private var advancing = 0L
        private var movementLogged = false

        fun event(message: String) {
            if (closed || events >= MAX_EVENTS) return
            events++
            Log.i(TAG, "id=$id attempt=$attempt $message")
        }

        fun critical(message: String) {
            if (closed || criticalEvents >= MAX_CRITICAL_EVENTS) return
            criticalEvents++
            Log.i(TAG, "id=$id attempt=$attempt $message")
        }

        fun criticalUnique(key: String, value: String) {
            val k = "critical_$key"
            if (closed || last[k] == value) return
            last[k] = value
            critical(value)
        }

        fun unique(key: String, value: String) {
            if (closed || last[key] == value || (key !in last && last.size >= MAX_KEYS)) return
            last[key] = value
            event(value)
        }

        fun state(player: Player, firstFrame: Boolean) {
            if (closed) return
            val state = when (player.playbackState) {
                Player.STATE_IDLE -> "IDLE"
                Player.STATE_BUFFERING -> "BUFFERING"
                Player.STATE_READY -> "READY"
                Player.STATE_ENDED -> "ENDED"
                else -> "UNKNOWN"
            }
            val playing = player.isPlaying
            unique("state", "state=$state playing=$playing playWhenReady=${player.playWhenReady} firstFrame=$firstFrame")
            if (!playing || player.playbackState != Player.STATE_READY) {
                lastPosition = null
                advancing = 0L
                return
            }
            val now = SystemClock.elapsedRealtime()
            val position = player.currentPosition
            val previous = lastPosition
            val elapsed = now - lastAt
            lastAt = now
            lastPosition = position
            if (movementLogged || previous == null || elapsed <= 0) return
            val delta = position - previous
            val maxDelta = (elapsed * player.playbackParameters.speed.coerceIn(0.1f, 4f)).toLong() + 800L
            if (delta < -100 || delta > maxDelta) advancing = 0
            else advancing += delta.coerceAtLeast(0)
            if (advancing >= 1200L) {
                movementLogged = true
                event("positionAdvancedMs=$advancing actualPlaying=true")
            }
        }

        fun tracks(tracks: Tracks) {
            if (closed) return
            val groups = tracks.groups
            val selected = ArrayList<String>()
            for ((groupIndex, group) in groups.withIndex()) {
                if (group.type != C.TRACK_TYPE_VIDEO && group.type != C.TRACK_TYPE_AUDIO) continue
                for (index in 0 until group.length) {
                    if (selected.size >= 4) break
                    if (group.isTrackSelected(index)) selected += "g=$groupIndex i=$index type=${trackType(group.type)} supported=${group.isTrackSupported(index)} ${formatInfo(group.getTrackFormat(index))}"
                }
            }
            // Preserve the decisive selection/availability transition even after detailed adaptive snapshots are capped.
            criticalUnique("selection", "selection videoGroups=${groups.count { it.type == C.TRACK_TYPE_VIDEO }} selectedVideo=${groups.any { it.type == C.TRACK_TYPE_VIDEO && it.isSelected }} ${selected.joinToString(" | ")}")
            if (snapshots >= MAX_TRACK_SNAPSHOTS) return
            val rows = ArrayList<String>()
            // Prioritize selected tracks even if the source advertises many adaptive renditions.
            for (selectedPass in listOf(true, false)) {
                for ((groupIndex, group) in groups.withIndex()) {
                    if (group.type != C.TRACK_TYPE_VIDEO && group.type != C.TRACK_TYPE_AUDIO) continue
                    for (index in 0 until group.length) {
                        if (rows.size >= MAX_TRACK_ROWS) break
                        if (group.isTrackSelected(index) != selectedPass) continue
                        val f = group.getTrackFormat(index)
                        rows += "group=$groupIndex index=$index type=${trackType(group.type)} selected=$selectedPass supported=${group.isTrackSupported(index)} ${formatInfo(f)}"
                    }
                }
            }
            val summary = "groups=${groups.size} audioGroups=${groups.count { it.type == C.TRACK_TYPE_AUDIO }} videoGroups=${groups.count { it.type == C.TRACK_TYPE_VIDEO }} selectedVideo=${groups.any { it.type == C.TRACK_TYPE_VIDEO && it.isSelected }} rows=${rows.size}"
            val fingerprint = summary + rows.joinToString("|")
            if (last["tracksFingerprint"] == fingerprint) return
            last["tracksFingerprint"] = fingerprint
            snapshots++
            event("tracks snapshot=$snapshots $summary")
            rows.forEach { event("track $it") }
        }

        fun videoEnabled(counters: DecoderCounters) {
            videoCounters = counters
            unique("videoEnabled", "videoRendererEnabled=true")
        }

        fun counters(reason: String) {
            val counters = videoCounters ?: return
            counters.ensureUpdated()
            unique("counters_$reason", "counters reason=$reason queued=${counters.queuedInputBufferCount} rendered=${counters.renderedOutputBufferCount} skipped=${counters.skippedOutputBufferCount} dropped=${counters.droppedBufferCount}")
        }

        fun drops(count: Int) {
            if (count <= 0) return
            dropped += count
            unique("drops", "videoDropsObserved=true")
        }

        fun loadError(data: MediaLoadData, error: IOException, canceled: Boolean) {
            loadErrors++
            val http = httpStatus(error)
            val name = errorKind(error)
            unique("loadErr_${data.dataType}_${data.trackType}_${http}_$name",
                "loadError dataType=${dataType(data.dataType)} trackType=${trackType(data.trackType)} category=$name http=$http canceled=$canceled")
        }

        fun finish(reason: String) {
            if (closed) return
            counters("finish")
            Log.i(TAG, "id=$id attempt=$attempt end reason=$reason events=$events criticalEvents=$criticalEvents droppedTotal=$dropped loadErrors=$loadErrors truncated=${events >= MAX_EVENTS || criticalEvents >= MAX_CRITICAL_EVENTS}")
            closed = true
        }
    }

    class Analytics(private val trace: Attempt) : AnalyticsListener {
        override fun onVideoEnabled(eventTime: AnalyticsListener.EventTime, decoderCounters: DecoderCounters) {
            trace.videoEnabled(decoderCounters)
        }
        override fun onVideoDecoderInitialized(eventTime: AnalyticsListener.EventTime, decoderName: String,
            initializedTimestampMs: Long, initializationDurationMs: Long) {
            trace.critical("videoDecoder=${token(decoderName)} initMs=$initializationDurationMs")
        }
        override fun onAudioDecoderInitialized(eventTime: AnalyticsListener.EventTime, decoderName: String,
            initializedTimestampMs: Long, initializationDurationMs: Long) {
            trace.critical("audioDecoder=${token(decoderName)} initMs=$initializationDurationMs")
        }
        override fun onVideoInputFormatChanged(eventTime: AnalyticsListener.EventTime, format: Format,
            decoderReuseEvaluation: DecoderReuseEvaluation?) {
            trace.unique("videoInput", "videoInput ${formatInfo(format)}")
        }
        override fun onAudioInputFormatChanged(eventTime: AnalyticsListener.EventTime, format: Format,
            decoderReuseEvaluation: DecoderReuseEvaluation?) {
            trace.unique("audioInput", "audioInput ${formatInfo(format)}")
        }
        override fun onVideoSizeChanged(eventTime: AnalyticsListener.EventTime, videoSize: VideoSize) {
            trace.unique("videoSize", "videoSize=${videoSize.width}x${videoSize.height}")
        }
        override fun onSurfaceSizeChanged(eventTime: AnalyticsListener.EventTime, width: Int, height: Int) {
            trace.unique("nativeSurfaceSize", "nativeSurfaceSize=${width}x$height")
        }
        override fun onRenderedFirstFrame(eventTime: AnalyticsListener.EventTime, output: Any, renderTimeMs: Long) {
            val surface = output as? Surface
            trace.critical("renderedFirstFrame=true outputSurface=${surface != null} valid=${surface?.isValid ?: false} surfaceObject=${surface?.let { objectId(it) } ?: "-"}")
            trace.counters("firstFrame")
        }
        override fun onDroppedVideoFrames(eventTime: AnalyticsListener.EventTime, droppedFrames: Int, elapsedMs: Long) {
            trace.drops(droppedFrames)
        }
        override fun onVideoDecoderReleased(eventTime: AnalyticsListener.EventTime, decoderName: String) {
            trace.critical("videoDecoderReleased=${token(decoderName)}")
        }
        override fun onVideoDisabled(eventTime: AnalyticsListener.EventTime, decoderCounters: DecoderCounters) {
            trace.counters("videoDisabled")
        }
        override fun onVideoCodecError(eventTime: AnalyticsListener.EventTime, videoCodecError: Exception) {
            trace.criticalUnique("codecError", "videoCodecError=${errorKind(videoCodecError)}")
            trace.counters("codecError")
        }
        override fun onPlayerError(eventTime: AnalyticsListener.EventTime, error: PlaybackException) {
            trace.criticalUnique("playerError", "playerError code=${error.errorCode} name=${token(error.errorCodeName)} category=${errorKind(error.cause ?: error)} http=${httpStatus(error)}")
            trace.counters("playerError")
        }
        override fun onMediaItemTransition(eventTime: AnalyticsListener.EventTime, mediaItem: MediaItem?, reason: Int) {
            trace.unique("mediaTransition", "mediaItemTransition reason=$reason")
        }
        override fun onPositionDiscontinuity(eventTime: AnalyticsListener.EventTime, oldPosition: Player.PositionInfo,
            newPosition: Player.PositionInfo, reason: Int) {
            trace.unique("discontinuity", "positionDiscontinuity reason=$reason oldAd=${oldPosition.adGroupIndex >= 0} newAd=${newPosition.adGroupIndex >= 0}")
        }
        override fun onDownstreamFormatChanged(eventTime: AnalyticsListener.EventTime, mediaLoadData: MediaLoadData) {
            val f = mediaLoadData.trackFormat ?: return
            trace.unique("downstream_${mediaLoadData.trackType}", "downstream type=${trackType(mediaLoadData.trackType)} ${formatInfo(f)}")
        }
        override fun onLoadCompleted(eventTime: AnalyticsListener.EventTime, loadEventInfo: LoadEventInfo,
            mediaLoadData: MediaLoadData) {
            val kind = "load_${mediaLoadData.dataType}_${mediaLoadData.trackType}"
            trace.unique(kind, "loadCompleted dataType=${dataType(mediaLoadData.dataType)} trackType=${trackType(mediaLoadData.trackType)}")
        }
        override fun onLoadError(eventTime: AnalyticsListener.EventTime, loadEventInfo: LoadEventInfo,
            mediaLoadData: MediaLoadData, error: IOException, wasCanceled: Boolean) {
            trace.loadError(mediaLoadData, error, wasCanceled)
        }
    }

    companion object {
        const val ENABLED = __BRIDGE_DIAGNOSTICS_ENABLED__
        private const val TAG = "BridgePlaybackDiag"
        private const val MAX_EVENTS = 64
        private const val MAX_CRITICAL_EVENTS = 32
        private const val MAX_KEYS = 48
        private const val MAX_TRACK_SNAPSHOTS = 3
        private const val MAX_TRACK_ROWS = 12
        private val IDS = AtomicLong()

        fun detected(mode: SiteView?, requested: PageVideo, chosen: PageVideo, expected: Boolean,
                     pageMedia: Boolean, activeFrame: Boolean, pageVideo: Boolean,
                     relatedMaster: Boolean): PlaybackTrace? {
            if (!ENABLED) return null
            return PlaybackTrace(IDS.incrementAndGet()).also {
                it.note("origin=detected mode=${mode?.name ?: "UNKNOWN"} requestedKind=${requested.kind} chosenKind=${chosen.kind} advertised=${requested.width ?: -1}x${requested.height ?: -1} expectedVideo=$expected pageMedia=$pageMedia activeFrame=$activeFrame pageVideo=$pageVideo relatedMaster=$relatedMaster")
            }
        }

        fun objectId(obj: Any): String = Integer.toHexString(System.identityHashCode(obj))
        private fun token(value: String?): String = value?.takeIf {
            it.length in 1..80 && it.all { c -> c in 'a'..'z' || c in 'A'..'Z' || c in '0'..'9' || c in "._,+-/" }
        } ?: "-"
        private fun formatInfo(f: Format): String = "mime=${token(f.sampleMimeType)} container=${token(f.containerMimeType)} codecs=${token(f.codecs)} size=${f.width}x${f.height} channels=${f.channelCount} sampleRate=${f.sampleRate}"
        private fun dataType(type: Int): String = when (type) {
            C.DATA_TYPE_MANIFEST -> "MANIFEST"
            C.DATA_TYPE_MEDIA -> "MEDIA"
            C.DATA_TYPE_MEDIA_INITIALIZATION -> "INITIALIZATION"
            C.DATA_TYPE_DRM -> "DRM"
            C.DATA_TYPE_AD -> "AD"
            else -> "OTHER_$type"
        }
        private fun trackType(type: Int): String = when (type) {
            C.TRACK_TYPE_VIDEO -> "VIDEO"
            C.TRACK_TYPE_AUDIO -> "AUDIO"
            C.TRACK_TYPE_TEXT -> "TEXT"
            else -> "OTHER"
        }
        private fun errorKind(error: Throwable): String = when (error) {
            is HttpDataSource.InvalidResponseCodeException -> "http_response"
            is HttpDataSource.HttpDataSourceException -> "http_io"
            is java.net.SocketTimeoutException -> "timeout"
            is IOException -> "io"
            else -> token(error.javaClass.simpleName)
        }
        private fun httpStatus(error: Throwable): Int {
            var cause: Throwable? = error
            repeat(5) {
                val current = cause ?: return -1
                if (current is HttpDataSource.InvalidResponseCodeException) return current.responseCode
                cause = current.cause
            }
            return -1
        }
    }
}
