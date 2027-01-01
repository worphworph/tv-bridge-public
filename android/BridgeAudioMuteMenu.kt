package com.phlox.tvwebbrowser.activity.main

import android.content.Context
import android.widget.Toast
import com.phlox.tvwebbrowser.BridgeAudioMute
import com.phlox.tvwebbrowser.R
import com.phlox.tvwebbrowser.activity.main.view.PopupMenuView

/** Single action appended to the end of the existing TV three-dot menu. */
internal object BridgeAudioMuteMenu {
    fun item(context: Context): PopupMenuView.Item {
        val muted = BridgeAudioMute.isMuted(context)
        return PopupMenuView.Item(
            if (muted) R.drawable.ic_bridge_audio_muted else R.drawable.ic_bridge_audio_on,
            context.getString(if (muted) R.string.bridge_audio_unmute else R.string.bridge_audio_mute),
        ) {
            val result = BridgeAudioMute.setMuted(context, !BridgeAudioMute.isMuted(context))
            if (!result.saved) {
                Toast.makeText(context, R.string.bridge_audio_save_failed, Toast.LENGTH_SHORT).show()
            } else if (!result.allApplied) {
                Toast.makeText(context, R.string.bridge_audio_unavailable, Toast.LENGTH_LONG).show()
            }
        }
    }
}
