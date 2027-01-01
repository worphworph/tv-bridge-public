package com.phlox.tvwebbrowser.activity.main

import android.media.AudioManager
import android.content.Context
import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.phlox.tvwebbrowser.BridgeAudioMute
import com.phlox.tvwebbrowser.player.NativePlayer
import com.phlox.tvwebbrowser.player.PlayerTracks
import com.phlox.tvwebbrowser.webengine.PageVideo
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.concurrent.atomic.AtomicInteger

@RunWith(AndroidJUnit4::class)
class BridgeNativeOutputTest {
    private val inst = InstrumentationRegistry.getInstrumentation()
    private val ctx = inst.targetContext
    private fun ui(block: () -> Unit) = inst.runOnMainSync(block)
    private fun waitFor(label: String, condition: () -> Boolean) {
        val end = android.os.SystemClock.elapsedRealtime() + 20000L
        while (android.os.SystemClock.elapsedRealtime() < end) {
            var ready = false
            ui { ready = condition() }
            if (ready) return
            Thread.sleep(100)
        }
        fail("Timed out: " + label)
    }

    @Test fun realNativeFileMuteBeforeLaunchAndLiveToggle() {
        val fixture = File(ctx.cacheDir, "native-mute-fixture.mp4")
        inst.context.assets.open("native-mute-fixture.mp4").use { input ->
            fixture.outputStream().use { input.copyTo(it) }
        }
        val native = NativePlayer(ctx)
        val am = ctx.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val initialVolume = am.getStreamVolume(AudioManager.STREAM_MUSIC)
        val focusLoss = AtomicInteger(0)
        val otherFocus = AudioManager.OnAudioFocusChangeListener { if (it < 0) focusLoss.incrementAndGet() }
        ui { assertEquals(AudioManager.AUDIOFOCUS_REQUEST_GRANTED, am.requestAudioFocus(otherFocus, AudioManager.STREAM_MUSIC, AudioManager.AUDIOFOCUS_GAIN)) }
        fun open() = native.open(PageVideo(fixture.toURI().toString(), PageVideo.Kind.FILE), null)
        fun selectedAudio() = native.exoPlayer!!.currentTracks.isTypeSelected(C.TRACK_TYPE_AUDIO)
        fun selectedVideo() = native.exoPlayer!!.currentTracks.isTypeSelected(C.TRACK_TYPE_VIDEO)
        try {
            ui { assertTrue(BridgeAudioMute.setMuted(ctx, true).allApplied); open() }
            waitFor("muted player video timeline playing") {
                val p = native.exoPlayer!!
                p.isPlaying && p.currentPosition > 300 && selectedVideo()
            }
            ui {
                val p = native.exoPlayer!!
                assertTrue(p.currentTracks.isTypeSupported(C.TRACK_TYPE_AUDIO))
                assertFalse("audio renderer must have no selected track", selectedAudio())
                assertTrue(C.TRACK_TYPE_AUDIO in p.trackSelectionParameters.disabledTrackTypes)
                assertEquals(0f, p.volume, 0f)
                assertEquals(initialVolume, am.getStreamVolume(AudioManager.STREAM_MUSIC))
                assertEquals("muted start must not steal another audio focus", 0, focusLoss.get())
            }
            ui { BridgeAudioMute.setMuted(ctx, false) }
            waitFor("audio track restored while video plays") { selectedAudio() && native.exoPlayer!!.isPlaying }
            waitFor("unmuted playback asks for audio focus") { focusLoss.get() > 0 }
            ui { assertEquals(1f, native.exoPlayer!!.volume, 0f) }
            ui { BridgeAudioMute.setMuted(ctx, true) }
            waitFor("audio track deselected by live mute") { !selectedAudio() && selectedVideo() && native.exoPlayer!!.isPlaying }
            ui { native.release(); open() }
            waitFor("new player honors persisted mute") { !selectedAudio() && selectedVideo() && native.exoPlayer!!.isPlaying }
            ui {
                // User independently selects Off while globally muted; toggling global mute
                // off must not overwrite that setting.
                native.choose(C.TRACK_TYPE_AUDIO, PlayerTracks.Choice.Off)
                BridgeAudioMute.setMuted(ctx, false)
                assertTrue(C.TRACK_TYPE_AUDIO in native.exoPlayer!!.trackSelectionParameters.disabledTrackTypes)
                assertFalse(selectedAudio())
                assertEquals(initialVolume, am.getStreamVolume(AudioManager.STREAM_MUSIC))
            }
        } finally {
            ui { native.release(); BridgeAudioMute.setMuted(ctx, false); am.abandonAudioFocus(otherFocus) }
            fixture.delete()
        }
    }
}
