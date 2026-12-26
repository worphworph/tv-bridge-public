package com.phlox.tvwebbrowser.activity.main

import android.graphics.Color
import androidx.core.graphics.ColorUtils
import kotlin.math.roundToInt

/** Source RGB, not reconstructed HSL: ATBC-style relative contrast tones over an OLED-safe base. */
internal data class BridgeAdaptivePalette(
    val toolbar: Int, val menu: Int, val panel: Int, val button: Int,
    val focused: Int, val selected: Int, val focusBorder: Int,
    val text: Int, val secondary: Int, val line: Int, val accent: Int
) {
    companion object {
        fun fromRgb(rgb: Int): BridgeAdaptivePalette {
            val seed = ColorUtils.setAlphaComponent(rgb, 255)
            val primary = 0xfff5f5f5.toInt()
            val secondary = 0xffdedede.toInt()

            // Preserve an already dark page color exactly. Only attenuate a
            // brighter color, without forcing its hue/saturation to another HSL.
            // At 1.48:1 against black the base luminance is at most 0.024.
            val toolbar = if (contrast(seed, Color.BLACK) <= 1.48) seed else {
                var lo = 0f
                var hi = 1f
                repeat(12) {
                    val mid = (lo + hi) / 2f
                    val candidate = ColorUtils.blendARGB(seed, Color.BLACK, mid)
                    if (contrast(candidate, Color.BLACK) <= 1.48) hi = mid else lo = mid
                }
                ColorUtils.blendARGB(seed, Color.BLACK, hi)
            }

            // ATBC-style white mix; round to the closest RGB byte rather than
            // truncate (e.g. #1B141F at 15% -> #3D3741).
            fun shade(amount: Float): Int {
                fun channel(c: Int) = (c + (255 - c) * amount).roundToInt()
                return Color.rgb(channel(Color.red(toolbar)), channel(Color.green(toolbar)), channel(Color.blue(toolbar)))
            }
            fun readable(c: Int) = contrast(primary, c) >= 4.5 && contrast(secondary, c) >= 4.5
            fun surface(amount: Float): Int {
                val candidate = shade(amount)
                if (readable(candidate)) return candidate
                var lo = 0f
                var hi = amount
                repeat(10) {
                    val mid = (lo + hi) / 2f
                    if (readable(shade(mid))) lo = mid else hi = mid
                }
                return shade(lo)
            }
            val menu = surface(.08f)
            val panel = surface(.05f) // address field, +5% from base
            val button = surface(.05f)
            val selected = surface(.15f) // active tab, +15% from base
            val focused = surface(.25f)
            val line = shade(.18f)

            // The focus border keeps the source tint, increasing only its
            // brightness by mixing with white until it passes native WCAG
            // non-text contrast on every relevant background.
            val baseAccent = shade(.55f)
            fun borderReadable(c: Int) = listOf(toolbar, menu, panel, button, focused, selected)
                .all { contrast(c, it) >= 3.0 }
            val border = if (borderReadable(baseAccent)) baseAccent else {
                var lo = 0f
                var hi = 1f
                repeat(12) {
                    val mid = (lo + hi) / 2f
                    if (borderReadable(ColorUtils.blendARGB(baseAccent, Color.WHITE, mid))) hi = mid else lo = mid
                }
                ColorUtils.blendARGB(baseAccent, Color.WHITE, hi)
            }
            return BridgeAdaptivePalette(toolbar, menu, panel, button, focused, selected, border,
                primary, secondary, line, border)
        }

        internal fun contrast(a: Int,b: Int): Double = ColorUtils.calculateContrast(a,b)
    }
}
