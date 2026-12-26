package com.phlox.tvwebbrowser.activity.main

import android.content.Context
import android.os.Looper
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.SeekBar
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import com.phlox.tvwebbrowser.R
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowDialog

@RunWith(RobolectricTestRunner::class)
class BridgeColorHueDialogTest {
    private fun descendants(view: View): Sequence<View> = sequence {
        yield(view)
        if (view is ViewGroup) {
            for (i in 0 until view.childCount) yieldAll(descendants(view.getChildAt(i)))
        }
    }

    @Test fun nativeHueControlIsFirstAndSynchronizesRgbHexAlphaWithoutChangingCancel() {
        val activity = Robolectric.buildActivity(AppCompatActivity::class.java)
            .also { it.get().setTheme(R.style.AppTheme) }.setup().get()
        val prefs = RuntimeEnvironment.getApplication().getSharedPreferences("bridge-hue-dialog-test", Context.MODE_PRIVATE)
        prefs.edit().clear().commit()
        val store = BridgeColorProfiles(prefs)
        val initial = 0x42808080
        store.set(BridgeColorRole.ACCENT, initial)
        var completions = 0
        BridgeColorsDialog.edit(activity, prefs, BridgeColorRole.ACCENT.name) { completions++ }
        val dialog = ShadowDialog.getLatestDialog() as AlertDialog
        shadowOf(Looper.getMainLooper()).idle()
        val controls = descendants(dialog.window!!.decorView).toList()
        val bars = controls.filterIsInstance<SeekBar>()
        assertEquals(5, bars.size)
        val hue = bars.first()
        assertEquals(activity.getString(R.string.bridge_colors_hue), hue.contentDescription)
        assertEquals(359, hue.max)
        assertEquals(1, hue.keyProgressIncrement)
        assertTrue(hue.isFocusable)
        assertNotNull(hue.progressDrawable)
        hue.requestFocus()
        val hex = controls.filterIsInstance<EditText>().single()
        fun channels() = bars.drop(1).map { it.progress }

        // Native D-pad logic advances one degree (not one RGB channel).
        assertTrue(hue.onKeyDown(KeyEvent.KEYCODE_DPAD_RIGHT,
            KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_RIGHT)))
        assertEquals(1, hue.progress)
        hue.progress = 120
        assertEquals(listOf(66, 0, 128, 0), channels())
        assertEquals("#42008000", hex.text.toString())

        val apply = controls.filterIsInstance<Button>()
            .single { it.text.toString() == activity.getString(R.string.bridge_colors_hex_apply) }
        hex.setText("#00112233")
        apply.performClick()
        assertEquals(210, hue.progress)
        assertEquals(listOf(0, 17, 34, 51), channels())
        hex.setText("#40777777")
        apply.performClick()
        assertEquals(210, hue.progress)
        assertEquals(listOf(64, 119, 119, 119), channels())
        hue.requestFocus()
        hue.progress = 60
        assertEquals(listOf(64, 119, 119, 0), channels())
        assertEquals("#40777700", hex.text.toString())

        dialog.getButton(AlertDialog.BUTTON_NEGATIVE).performClick()
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(initial, store.state().working[BridgeColorRole.ACCENT])
        assertEquals(0, completions)

        BridgeColorsDialog.edit(activity, prefs, BridgeColorRole.ACCENT.name) { completions++ }
        val saved = ShadowDialog.getLatestDialog() as AlertDialog
        val savedHue = descendants(saved.window!!.decorView).filterIsInstance<SeekBar>().first()
        savedHue.progress = 240
        saved.getButton(AlertDialog.BUTTON_POSITIVE).performClick()
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(0x42000080, store.state().working[BridgeColorRole.ACCENT])
        assertEquals(1, completions)
    }
}
