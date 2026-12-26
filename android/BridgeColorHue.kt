package com.phlox.tvwebbrowser.activity.main

import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Pure ARGB/HSV editor state. ARGB input is authoritative; no HSV round-trip
 * occurs until the user deliberately chooses Hue. Hue-only moves retain the
 * original continuous S/V, so repeated moves do not accumulate RGB rounding.
 */
internal class BridgeColorHue(initialArgb: Int) {
    var argb: Int = initialArgb
        private set

    var hue: Int = 0
        private set

    private var saturation = 0.0
    private var value = 0.0

    init { updateHsv() }

    /** Channels are alpha, red, green, blue in the editor's existing order. */
    fun channel(index: Int): Int {
        require(index in 0..3)
        return (argb ushr ((3 - index) * 8)) and 255
    }

    fun setChannel(index: Int, next: Int) {
        require(index in 0..3 && next in 0..255)
        if (channel(index) == next) return
        val shift = (3 - index) * 8
        argb = (argb and (255 shl shift).inv()) or (next shl shift)
        // Alpha never changes the RGB-derived hue or saturation/brightness.
        if (index != 0) updateHsv()
    }

    fun setArgb(next: Int) {
        if (argb == next) return
        val rgbChanged = (argb and 0xffffff) != (next and 0xffffff)
        argb = next
        if (rgbChanged) updateHsv()
    }

    fun setHue(next: Int) {
        require(next in 0..359)
        if (hue == next && saturation > 0.0 && value > 0.0) return
        hue = next
        // A deliberate hue choice should actually colour a neutral swatch.
        // Keep the original brightness of non-black greys; only black needs
        // a visible value. Opacity, including zero alpha, is never changed.
        if (saturation == 0.0) saturation = 1.0
        if (value == 0.0) value = 1.0
        val chroma = value * saturation
        val sector = hue / 60.0
        val x = chroma * (1.0 - abs(sector % 2.0 - 1.0))
        val m = value - chroma
        val (r, g, b) = when (hue / 60) {
            0 -> Triple(chroma, x, 0.0)
            1 -> Triple(x, chroma, 0.0)
            2 -> Triple(0.0, chroma, x)
            3 -> Triple(0.0, x, chroma)
            4 -> Triple(x, 0.0, chroma)
            else -> Triple(chroma, 0.0, x)
        }
        fun byte(component: Double) = ((component + m) * 255.0).roundToInt().coerceIn(0, 255)
        argb = (argb and 0xff000000.toInt()) or (byte(r) shl 16) or (byte(g) shl 8) or byte(b)
    }

    private fun updateHsv() {
        val r = channel(1)
        val g = channel(2)
        val b = channel(3)
        val high = maxOf(r, g, b)
        val low = minOf(r, g, b)
        val delta = high - low
        value = high / 255.0
        saturation = if (high == 0) 0.0 else delta.toDouble() / high
        // A grey/black/white RGB or HEX edit remains exactly what was typed,
        // and remembers the last useful hue instead of silently recolouring.
        if (delta == 0) return
        val degrees = 60.0 * when (high) {
            r -> (g - b).toDouble() / delta
            g -> (b - r).toDouble() / delta + 2.0
            else -> (r - g).toDouble() / delta + 4.0
        }
        hue = ((degrees + 360.0) % 360.0).roundToInt() % 360
    }
}
