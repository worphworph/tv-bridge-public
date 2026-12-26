package com.phlox.tvwebbrowser.activity.main

import android.content.Context
import android.content.SharedPreferences
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.drawable.GradientDrawable
import android.text.InputFilter
import android.text.InputType
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.graphics.ColorUtils
import com.phlox.tvwebbrowser.R

/** Always uses a fixed readable editor theme, even for a fully transparent custom UI. */
internal object BridgeColorsDialog {
    private fun dialog(activity: AppCompatActivity) = AlertDialog.Builder(activity, R.style.BridgeColorEditorDialog)
    private fun Context.dp(value: Int) = (value * resources.displayMetrics.density).toInt()
    private fun label(context: Context, text: CharSequence) = TextView(context).apply {
        this.text = text
        setTextColor(Color.WHITE)
        textSize = 16f
    }
    private fun stack(context: Context) = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(context.dp(18), context.dp(6), context.dp(18), context.dp(6))
    }
    private fun warning(color: Int): Boolean =
        ColorUtils.calculateContrast(ColorUtils.compositeColors(color, Color.WHITE), Color.WHITE) < 3.0 ||
        ColorUtils.calculateContrast(ColorUtils.compositeColors(color, Color.rgb(28, 32, 38)), Color.rgb(28, 32, 38)) < 3.0

    fun edit(activity: AppCompatActivity, prefs: SharedPreferences, roleId: String, onDone: () -> Unit) {
        val role = BridgeColorRole.entries.firstOrNull { it.name == roleId } ?: return
        val store = BridgeColorProfiles(prefs)
        val builder = dialog(activity)
        val context = builder.context
        val body = stack(context)
        val initial = store.state().working[role] ?: BridgeNativeColors.defaultColor(activity, role)
        val state = BridgeColorHue(initial)
        val labels = intArrayOf(R.string.bridge_colors_alpha, R.string.bridge_colors_red, R.string.bridge_colors_green, R.string.bridge_colors_blue)
        val channelLabels = ArrayList<TextView>()
        val bars = ArrayList<SeekBar>()
        val preview = Preview(context)
        val caution = label(context, context.getString(R.string.bridge_colors_contrast_warning))
        caution.setTextColor(Color.rgb(255, 196, 110))
        val hex = EditText(context).apply {
            isSingleLine = true
            setTextColor(Color.WHITE)
            setHintTextColor(Color.LTGRAY)
            hint = context.getString(R.string.bridge_colors_hex)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS
            filters = arrayOf(InputFilter.LengthFilter(9))
        }
        // Programmatic changes from Hue/RGB/HEX synchronize the controls without
        // re-entering the model or replacing its exact ARGB input.
        var updating = true
        var renderedOnce = false
        val hueText = label(context, "")
        val hueBar = SeekBar(context).apply {
            max = 359
            progress = state.hue
            keyProgressIncrement = 1
            isFocusable = true
            layoutDirection = View.LAYOUT_DIRECTION_LTR
            contentDescription = context.getString(R.string.bridge_colors_hue)
            // Static full-spectrum native track; the regular SeekBar thumb,
            // focus handling, D-pad stepping and accessibility stay intact.
            progressDrawable = GradientDrawable(
                GradientDrawable.Orientation.LEFT_RIGHT,
                intArrayOf(Color.RED, Color.YELLOW, Color.GREEN, Color.CYAN, Color.BLUE, Color.MAGENTA, Color.RED)
            ).apply {
                setSize(context.dp(240), context.dp(6))
                cornerRadius = context.dp(3).toFloat()
                setUseLevel(false)
            }
            progressTintList = null
            progressBackgroundTintList = null
            secondaryProgressTintList = null
        }

        fun updateLabel(view: TextView, text: String) {
            if (view.text.toString() != text) view.text = text
        }
        fun refresh() {
            if (updating) return
            updating = true
            try {
                val color = state.argb
                if (!renderedOnce || preview.color != color) {
                    preview.color = color
                    preview.invalidate()
                    val visibility = if (warning(color)) View.VISIBLE else View.GONE
                    if (caution.visibility != visibility) caution.visibility = visibility
                    renderedOnce = true
                }
                updateLabel(hueText, context.getString(R.string.bridge_colors_hue) + ": " + state.hue + "°")
                if (hueBar.progress != state.hue) hueBar.progress = state.hue
                channelLabels.forEachIndexed { index, view ->
                    val value = state.channel(index)
                    updateLabel(view, context.getString(labels[index]) + ": " + value)
                    if (bars[index].progress != value) bars[index].progress = value
                }
                if (!hex.isFocused) {
                    val text = BridgeColorProfiles.hex(color)
                    if (hex.text.toString() != text) hex.setText(text)
                }
            } finally {
                updating = false
            }
        }
        fun addChannelLabel(view: TextView) {
            view.isSingleLine = true
            // A fixed one-line height derived from actual scaled font metrics
            // prevents a moving number from resizing the editor every key press.
            val metrics = view.paint.fontMetricsInt
            val height = maxOf(context.dp(24), metrics.bottom - metrics.top)
            body.addView(view, LinearLayout.LayoutParams(-1, height))
        }
        body.addView(label(context, context.getString(R.string.bridge_colors_preview)))
        body.addView(preview, LinearLayout.LayoutParams(-1, context.dp(52)))
        body.addView(caution)
        addChannelLabel(hueText)
        body.addView(hueBar, LinearLayout.LayoutParams(-1, context.dp(36)))
        hueBar.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                if (updating) return
                state.setHue(progress)
                refresh()
            }
            override fun onStartTrackingTouch(seekBar: SeekBar?) {}
            override fun onStopTrackingTouch(seekBar: SeekBar?) {}
        })
        for (i in labels.indices) {
            val text = label(context, "")
            channelLabels += text
            addChannelLabel(text)
            val bar = SeekBar(context).apply {
                max = 255
                progress = state.channel(i)
                keyProgressIncrement = 1
                isFocusable = true
                contentDescription = context.getString(labels[i])
                setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                        if (updating) return
                        state.setChannel(i, progress)
                        refresh()
                    }
                    override fun onStartTrackingTouch(seekBar: SeekBar?) {}
                    override fun onStopTrackingTouch(seekBar: SeekBar?) {}
                })
            }
            bars += bar
            body.addView(bar, LinearLayout.LayoutParams(-1, context.dp(36)))
        }
        val line = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        line.addView(hex, LinearLayout.LayoutParams(0, context.dp(48), 1f))
        line.addView(Button(context).apply {
            text = context.getString(R.string.bridge_colors_hex_apply)
            setOnClickListener {
                val parsed = BridgeColorProfiles.parse(hex.text.toString())
                if (parsed == null) hex.error = context.getString(R.string.bridge_colors_invalid_hex)
                else {
                    state.setArgb(parsed)
                    val canonical = BridgeColorProfiles.hex(parsed)
                    if (hex.text.toString() != canonical) hex.setText(canonical)
                    refresh()
                }
            }
        })
        body.addView(line)
        updating = false
        refresh()
        val scroll = ScrollView(context).apply {
            isFillViewport = false
            addView(body)
            isFocusable = false
        }
        val result = builder.setTitle(role.label).setView(scroll)
            .setPositiveButton(R.string.bridge_colors_save) { _, _ -> store.set(role, state.argb); onDone() }
            .setNeutralButton(R.string.bridge_colors_default) { _, _ -> store.set(role, null); onDone() }
            .setNegativeButton(android.R.string.cancel, null).create()
        result.setOnShowListener { hueBar.requestFocus() }
        result.show()
    }

    fun reset(activity: AppCompatActivity, prefs: SharedPreferences, onDone: () -> Unit) {
        dialog(activity).setTitle(R.string.bridge_colors_reset_all).setMessage(R.string.bridge_colors_reset_question)
            .setPositiveButton(android.R.string.ok) { _, _ -> BridgeColorProfiles(prefs).reset(); onDone() }
            .setNegativeButton(android.R.string.cancel, null).show()
    }

    fun profiles(activity: AppCompatActivity, prefs: SharedPreferences, onDone: () -> Unit) {
        val store = BridgeColorProfiles(prefs)
        val names = store.state().profiles.keys.sortedBy { it.lowercase() }
        val options = listOf(activity.getString(R.string.bridge_colors_save_as)) + names
        dialog(activity).setTitle(R.string.bridge_colors_profiles)
            .setItems(options.toTypedArray()) { _, index ->
                if (index == 0) saveAs(activity, store, onDone)
                else profileAction(activity, store, names[index - 1], onDone)
            }.setNegativeButton(android.R.string.cancel, null).show()
    }

    private fun profileAction(activity: AppCompatActivity, store: BridgeColorProfiles, name: String, onDone: () -> Unit) {
        val options = arrayOf(activity.getString(R.string.bridge_colors_load), activity.getString(R.string.bridge_colors_delete))
        dialog(activity).setTitle(name).setItems(options) { _, which ->
            if (which == 0) { if (store.load(name)) onDone() }
            else dialog(activity).setTitle(name).setMessage(R.string.bridge_colors_delete_question)
                .setPositiveButton(R.string.bridge_colors_delete) { _, _ -> if (store.delete(name)) onDone() }
                .setNegativeButton(android.R.string.cancel, null).show()
        }.setNegativeButton(android.R.string.cancel, null).show()
    }

    private fun saveAs(activity: AppCompatActivity, store: BridgeColorProfiles, onDone: () -> Unit) {
        val builder = dialog(activity)
        val field = EditText(builder.context).apply {
            isSingleLine = true
            setTextColor(Color.WHITE)
            hint = builder.context.getString(R.string.bridge_colors_profile_name)
            filters = arrayOf(InputFilter.LengthFilter(48))
            setText(store.state().name.orEmpty())
        }
        val result = builder.setTitle(R.string.bridge_colors_save_as).setView(field)
            .setPositiveButton(R.string.bridge_colors_save, null).setNegativeButton(android.R.string.cancel, null).create()
        result.setOnShowListener {
            result.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val name = field.text.toString().trim()
                if (!BridgeColorProfiles.validName(name)) {
                    field.error = activity.getString(R.string.bridge_colors_invalid_name)
                } else if (name in store.state().profiles) {
                    dialog(activity).setTitle(name).setMessage(R.string.bridge_colors_overwrite_question)
                        .setPositiveButton(R.string.bridge_colors_save) { _, _ ->
                            if (store.save(name, overwrite = true)) { result.dismiss(); onDone() }
                        }.setNegativeButton(android.R.string.cancel, null).show()
                } else if (store.save(name)) { result.dismiss(); onDone() }
                else field.error = activity.getString(R.string.bridge_colors_invalid_name)
            }
        }
        result.show()
    }

    private class Preview(context: Context) : View(context) {
        var color: Int = Color.TRANSPARENT
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val half = width / 2f
            paint.color = Color.WHITE
            canvas.drawRect(0f, 0f, half, height.toFloat(), paint)
            paint.color = Color.rgb(28, 32, 38)
            canvas.drawRect(half, 0f, width.toFloat(), height.toFloat(), paint)
            val inset = 8f * context.resources.displayMetrics.density
            paint.color = color
            canvas.drawRect(inset, inset, half - inset, height - inset, paint)
            canvas.drawRect(half + inset, inset, width - inset, height - inset, paint)
        }
    }
}
