package com.phlox.tvwebbrowser.activity.main

import android.content.Context
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.FrameLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import com.phlox.tvwebbrowser.BridgeAudioMute
import com.phlox.tvwebbrowser.R
import com.phlox.tvwebbrowser.activity.main.view.PopupMenuView
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w960dp-h540dp-xhdpi")
class BridgeAudioMuteTest {
    private val activity = Robolectric.buildActivity(AppCompatActivity::class.java)
        .also { it.get().setTheme(R.style.AppTheme) }.setup().get()
    private val root = FrameLayout(activity)
    private val anchor = Button(activity)
    private val menu = PopupMenuView(activity)
    private val registered = mutableListOf<BridgeAudioMute.Target>()

    init {
        BridgeAudioMute.setMuted(activity, false)
        root.addView(anchor, FrameLayout.LayoutParams(200, 100).apply { topMargin = 300 })
        root.addView(menu, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        activity.setContentView(root)
        shadowOf(Looper.getMainLooper()).idle()
    }

    private class Target(private val supported: Boolean = true) : BridgeAudioMute.Target {
        val applied = mutableListOf<Boolean>()
        override fun applyAudioMuted(muted: Boolean): Boolean {
            applied.add(muted)
            return supported
        }
    }

    private fun register(target: Target): Boolean {
        registered.add(target)
        return BridgeAudioMute.register(activity, target)
    }

    @After
    fun clean() {
        registered.forEach { BridgeAudioMute.unregister(it) }
        BridgeAudioMute.setMuted(activity, false)
    }

    private fun clickLastMenuRow(expectedLabel: Int) {
        val item = BridgeAudioMuteMenu.item(activity)
        assertEquals(activity.getString(expectedLabel), item.label)
        menu.show(anchor, listOf(PopupMenuView.Item(R.drawable.ic_close, "Other action") {}, item), alignEnd = false)
        shadowOf(Looper.getMainLooper()).idle()
        val list = menu.findViewById<ViewGroup>(R.id.llMenu)
        val row = (0 until list.childCount).map { list.getChildAt(it) }.last { it.isFocusable }
        row.requestFocus()
        shadowOf(Looper.getMainLooper()).idle()
        assertTrue(row.isFocused)
        assertEquals(activity.getString(expectedLabel), row.findViewById<TextView>(R.id.tvLabel).text.toString())
        assertTrue(row.performClick())
        shadowOf(Looper.getMainLooper()).idle()
    }

    @Test
    fun menuMutesExistingAndFutureTargetsAndRestoresSound() {
        val existingPage = Target()
        val player = Target()
        assertTrue(register(existingPage))
        assertTrue(register(player))
        assertFalse(BridgeAudioMute.isMuted(activity))
        clickLastMenuRow(R.string.bridge_audio_mute)
        assertTrue(BridgeAudioMute.isMuted(activity))
        assertTrue(activity.applicationContext.getSharedPreferences("tv_bridge_audio_v1", Context.MODE_PRIVATE)
            .getBoolean("muted", false))
        assertEquals(listOf(false, true), existingPage.applied)
        assertEquals(listOf(false, true), player.applied)
        val newlyOpenedPage = Target()
        assertTrue(register(newlyOpenedPage))
        assertEquals(listOf(true), newlyOpenedPage.applied)
        BridgeAudioMute.unregister(player)
        clickLastMenuRow(R.string.bridge_audio_unmute)
        assertFalse(BridgeAudioMute.isMuted(activity))
        assertEquals(listOf(false, true, false), existingPage.applied)
        assertEquals(listOf(true, false), newlyOpenedPage.applied)
        assertEquals(listOf(false, true), player.applied)
    }

    @Test
    fun unsupportedTargetDoesNotSkipOtherTargets() {
        val unsupported = Target(false)
        val supported = Target()
        assertFalse(register(unsupported))
        assertTrue(register(supported))
        val result = BridgeAudioMute.setMuted(activity, true)
        assertTrue(result.saved)
        assertFalse(result.allApplied)
        assertEquals(listOf(false, true), supported.applied)
    }

    @Test
    fun nativePlayerSilencesBeforeReleasingFocusAndClaimsBeforeUnmuting() {
        val actions = mutableListOf<String>()
        BridgeAudioMute.applyNative(true, { actions.add("volume:$it") }, { actions.add("focus:$it") })
        assertEquals(listOf("volume:0.0", "focus:false"), actions)
        actions.clear()
        BridgeAudioMute.applyNative(false, { actions.add("volume:$it") }, { actions.add("focus:$it") })
        assertEquals(listOf("focus:true", "volume:1.0"), actions)
    }
}
