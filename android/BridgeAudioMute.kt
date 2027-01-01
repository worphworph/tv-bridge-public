package com.phlox.tvwebbrowser

import android.content.Context
import android.util.Log
import java.util.WeakHashMap

/** Application-local audio state. All targets are main-thread media objects, never system volume. */
object BridgeAudioMute {
    private const val PREFS = "tv_bridge_audio_v1"
    private const val KEY = "muted"

    interface Target {
        /** False means the target could not honor the requested mute state. */
        fun applyAudioMuted(muted: Boolean): Boolean
    }

    data class Result(val saved: Boolean, val allApplied: Boolean)
    private val targets = WeakHashMap<Target, Unit>()

    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    fun isMuted(context: Context): Boolean = prefs(context).getBoolean(KEY, false)

    private fun apply(target: Target, muted: Boolean): Boolean =
        runCatching { target.applyAudioMuted(muted) }
            .onFailure { Log.w("BridgeAudioMute", "Audio mute target unavailable", it) }
            .getOrDefault(false)

    /** New or reopened tabs/players read the persisted state before starting playback. */
    fun register(context: Context, target: Target): Boolean {
        targets[target] = Unit
        return apply(target, isMuted(context))
    }

    fun unregister(target: Target) {
        targets.remove(target)
    }

    fun setMuted(context: Context, muted: Boolean): Result {
        if (!prefs(context).edit().putBoolean(KEY, muted).commit()) return Result(false, false)
        // Never skip remaining targets if one engine does not implement muting.
        var allApplied = true
        for (target in targets.keys.toList()) {
            if (!apply(target, muted)) allApplied = false
        }
        return Result(true, allApplied)
    }

    /** In mute mode release audio focus after silencing; when enabling sound claim focus first. */
    fun applyNative(muted: Boolean, setVolume: (Float) -> Unit, setFocusHandling: (Boolean) -> Unit) {
        if (muted) {
            setVolume(0f)
            setFocusHandling(false)
        } else {
            setFocusHandling(true)
            setVolume(1f)
        }
    }
}
