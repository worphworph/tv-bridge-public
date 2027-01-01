"""Global browser mute; native engine APIs only, no system audio volume changes."""
from pathlib import Path
import re
import shutil

def once(s, old, new):
    if s.count(old) != 1:
        raise ValueError(f"Audio mute anchor count: {s.count(old)}: {old[:100]!r}")
    return s.replace(old, new, 1)

def apply(root, here):
    root = Path(root)
    common = root / 'app/common/src/main/java/com/phlox/tvwebbrowser'
    app = root / 'app/src/main/java/com/phlox/tvwebbrowser'
    gecko = root / 'app/gecko/src/main/java/com/phlox/tvwebbrowser/webengine/gecko'
    shutil.copyfile(here/'BridgeAudioMute.kt', common/'BridgeAudioMute.kt')
    shutil.copyfile(here/'BridgeAudioMuteMenu.kt', app/'activity/main/BridgeAudioMuteMenu.kt')
    shutil.copyfile(here/'BridgeAudioMuteTest.kt', root/'app/src/test/java/com/phlox/tvwebbrowser/activity/main/BridgeAudioMuteTest.kt')
    resources = root/'app/src/main/res'
    for source, destination in [
        ('bridge_audio_mute.xml', 'values/bridge_audio_mute.xml'),
        ('bridge_audio_mute_pl.xml', 'values-pl/bridge_audio_mute.xml'),
        ('ic_bridge_audio_on.xml', 'drawable/ic_bridge_audio_on.xml'),
        ('ic_bridge_audio_muted.xml', 'drawable/ic_bridge_audio_muted.xml'),
    ]:
        shutil.copyfile(here/source, resources/destination)

    shell = app/'activity/main/TvShell.kt'
    s = shell.read_text()
    s = once(s, '        vb.vPopupMenu.show(vb.vActionBar.moreButton, items + readerItems, alignEnd = true, endAlignTo = vb.vActionBar.functionsGroup,',
        '''        val muteItems = if (!policy.kids) listOf(BridgeAudioMuteMenu.item(activity)) else emptyList()
        vb.vPopupMenu.show(vb.vActionBar.moreButton, items + readerItems + muteItems, alignEnd = true, endAlignTo = vb.vActionBar.functionsGroup,''')
    shell.write_text(s)

    # GeckoView's MediaSession mute command works on the whole session, even if inactive.
    # Its protected constructor makes a command facade for this existing GeckoSession; it
    # neither opens a new tab nor installs a second delegate.
    p = gecko/'GeckoWebEngine.kt'
    s = p.read_text()
    s = once(s, 'import com.phlox.tvwebbrowser.AppContext', 
        'import com.phlox.tvwebbrowser.AppContext\nimport com.phlox.tvwebbrowser.BridgeAudioMute\nimport org.mozilla.geckoview.MediaSession')
    s = once(s, '    MediaPlaybackSupport, PageVideosSupport, FindInPageSupport, CursorDrawerDelegate.Callback {',
        '    MediaPlaybackSupport, PageVideosSupport, FindInPageSupport, CursorDrawerDelegate.Callback, BridgeAudioMute.Target {')
    s = once(s, '    private var sessionLost = false', '''    private lateinit var bridgeAudioSession: MediaSession

    override fun applyAudioMuted(muted: Boolean): Boolean {
        // Gecko's dispatcher can queue commands until the session is open; apply again
        // on open/page start to cover restored or Gecko-opened popup sessions.
        bridgeAudioSession.muteAudio(muted)
        return true
    }

    private fun bridgeAudioApplyCurrent() {
        runCatching { applyAudioMuted(BridgeAudioMute.isMuted(AppContext.get())) }
            .onFailure { Log.w(TAG, "Session mute unavailable", it) }
    }

    private var sessionLost = false''')
    s = once(s, '        session.mediaSessionDelegate = mediaSessionDelegate',
        '''        session.mediaSessionDelegate = mediaSessionDelegate
        bridgeAudioSession = object : MediaSession(session) {}
        BridgeAudioMute.register(AppContext.get(), this)''')
    s = once(s, '    fun onPageStartedForFrames() {', '''    fun onPageStartedForFrames() {
        bridgeAudioApplyCurrent()''')
    # Every explicit session.open in this pinned upstream is guarded before navigation.
    s, count = re.subn(r'(?m)^([ \t]*)session\.open\(runtime\)$',
        r'\1session.open(runtime)\n\1bridgeAudioApplyCurrent()', s)
    if count != 4:
        raise ValueError(f'Unexpected Gecko session open count: {count}')
    s = once(s, '        if (!session.isOpen) session.open(runtime)',
        '''        if (!session.isOpen) {
            session.open(runtime)
            bridgeAudioApplyCurrent()
        }''')
    s = once(s, '            Log.d(TAG, "Closing session completely")',
        '''            Log.d(TAG, "Closing session completely")
            BridgeAudioMute.unregister(this)''')
    p.write_text(s)
    p = gecko/'delegates/MyMediaSessionDelegate.kt'
    s = once(p.read_text(), '        this.mediaSession = mediaSession',
        '''        this.mediaSession = mediaSession
        // Also honor the choice on the first media activation from a popup or a new page.
        if (com.phlox.tvwebbrowser.BridgeAudioMute.isMuted(com.phlox.tvwebbrowser.AppContext.get())) {
            mediaSession.muteAudio(true)
        }''')
    p.write_text(s)

    # Chromium's per-WebView mute applies to all frames/Web Audio. Use AndroidX's
    # capability check instead of assuming that an old system WebView supports it.
    p = app/'webengine/webview/WebViewEx.kt'
    s = p.read_text()
    s = once(s, 'import com.phlox.tvwebbrowser.R', 'import com.phlox.tvwebbrowser.R\nimport com.phlox.tvwebbrowser.BridgeAudioMute')
    s = once(s, ': WebView(context) {', ': WebView(context), BridgeAudioMute.Target {')
    s = once(s, '    init {\n        //Widevine of sites that ask for more than the L3 of WebView', '''    override fun applyAudioMuted(muted: Boolean): Boolean {
        if (!WebViewFeature.isFeatureSupported(WebViewFeature.MUTE_AUDIO)) return !muted
        WebViewCompat.setAudioMuted(this, muted)
        return true
    }

    override fun destroy() {
        BridgeAudioMute.unregister(this)
        super.destroy()
    }

    init {
        if (!BridgeAudioMute.register(context, this) && BridgeAudioMute.isMuted(context)) {
            android.widget.Toast.makeText(context, R.string.bridge_audio_unavailable,
                android.widget.Toast.LENGTH_LONG).show()
        }
        //Widevine of sites that ask for more than the L3 of WebView''')
    p.write_text(s)

    # Built-in Media3 player (including PiP adopted and returned from the same player).
    # Audio focus is configured before prepare/play and relinquished on a live mute.
    p = app/'player/NativePlayer.kt'
    s = once(p.read_text(), 'class NativePlayer(context: Context) {', '''class NativePlayer(context: Context) : com.phlox.tvwebbrowser.BridgeAudioMute.Target {
    private val bridgeAudioAttributes = AudioAttributes.Builder().setUsage(C.USAGE_MEDIA)
        .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build()
    // null while unmuted; otherwise preserve the user's own audio-track choice
    private var bridgeAudioDisabledBeforeMute: Boolean? = null

    override fun applyAudioMuted(muted: Boolean): Boolean {
        val player = player ?: return true
        if (muted) {
            player.volume = 0f
            player.setAudioAttributes(bridgeAudioAttributes, false)
            if (bridgeAudioDisabledBeforeMute == null) {
                bridgeAudioDisabledBeforeMute = C.TRACK_TYPE_AUDIO in player.trackSelectionParameters.disabledTrackTypes
            }
            // HDMI encoded passthrough may ignore a scalar volume of zero.
            // Do not feed any audio track to the sink in mute mode.
            player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
                .setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, true).build()
        } else {
            bridgeAudioDisabledBeforeMute?.let { disabled ->
                player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
                    .setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, disabled).build()
            }
            bridgeAudioDisabledBeforeMute = null
            player.setAudioAttributes(bridgeAudioAttributes, true)
            player.volume = 1f
        }
        return true
    }''')
    s = once(s, '''            .setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_MEDIA)
                .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build(), true)''',
        '''            .setAudioAttributes(bridgeAudioAttributes, !com.phlox.tvwebbrowser.BridgeAudioMute.isMuted(context))''')
    s = once(s, '        this.player = player', '''        this.player = player
        com.phlox.tvwebbrowser.BridgeAudioMute.register(context, this)''')
    s = once(s, '    fun release() {', '''    fun release() {
        com.phlox.tvwebbrowser.BridgeAudioMute.unregister(this)''')
    s = once(s, '        val parameters = player.trackSelectionParameters.buildUpon()', '''        val parameters = player.trackSelectionParameters.buildUpon()
        bridgeAudioDisabledBeforeMute?.let { parameters.setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, it) }''')
    s = once(s, '        player.trackSelectionParameters = parameters.build()', '''        if (bridgeAudioDisabledBeforeMute != null) {
            bridgeAudioDisabledBeforeMute = C.TRACK_TYPE_AUDIO in parameters.build().disabledTrackTypes
            parameters.setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, true)
        }
        player.trackSelectionParameters = parameters.build()''')
    s = once(s, '        player = null\n        video = null', '''        player = null
        bridgeAudioDisabledBeforeMute = null
        video = null''')
    p.write_text(s)

    # The optional local/remote reader must not make sound or reclaim focus
    # while the global mute is selected. Stop existing speech, never restart it
    # automatically as a side effect of turning the sound back on.
    p = app/'activity/main/BridgeTts.kt'
    s = once(p.read_text(), 'internal class BridgeTts(context: Context) {', '''internal class BridgeTts(context: Context) : com.phlox.tvwebbrowser.BridgeAudioMute.Target {
    override fun applyAudioMuted(muted: Boolean): Boolean {
        if (muted) stop()
        return true
    }''')
    s = once(s, '    private fun requestFocus(): Boolean {\n        if (focus) return true',
        '''    private fun requestFocus(): Boolean {
        if (com.phlox.tvwebbrowser.BridgeAudioMute.isMuted(app)) return false
        if (focus) return true''')
    s = once(s, '        require(text.isNotBlank() && text.length <= 60000)',
        '''        check(!com.phlox.tvwebbrowser.BridgeAudioMute.isMuted(app)) { "browser_muted" }
        com.phlox.tvwebbrowser.BridgeAudioMute.register(app, this)
        require(text.isNotBlank() && text.length <= 60000)''')
    s = once(s, '    fun close() { stop();engine?.shutdown();engine=null;init=null }',
        '''    fun close() {
        com.phlox.tvwebbrowser.BridgeAudioMute.unregister(this)
        stop();engine?.shutdown();engine=null;init=null
    }''')
    p.write_text(s)
