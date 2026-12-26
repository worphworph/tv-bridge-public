package com.phlox.tvwebbrowser.activity.main

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BridgeColorHueTest {
    @Test fun arbitraryRgbAndHexInputAreExactAndAlphaIsIndependent() {
        val state = BridgeColorHue(0x0173b69c)
        assertEquals(0x0173b69c, state.argb)
        assertEquals(1, state.channel(0))
        assertEquals(0x73, state.channel(1))
        state.setChannel(2, 0x29)
        assertEquals(0x0173299c, state.argb)
        val hue = state.hue
        state.setChannel(0, 0)
        assertEquals(0x0073299c, state.argb)
        assertEquals(hue, state.hue)
        state.setArgb(0x80112233.toInt())
        assertEquals(0x80112233.toInt(), state.argb)
        assertEquals(210, state.hue)
    }

    @Test fun changingHueKeepsSaturationValueAndAlphaAndDoesNotAccumulateRounding() {
        val state = BridgeColorHue(0x40c86432)
        val originalHue = state.hue
        state.setHue(120)
        assertEquals(0x4032c832, state.argb)
        state.setHue(240)
        assertEquals(0x403232c8, state.argb)
        repeat(10) {
            for (h in 0..359) state.setHue(h)
        }
        state.setHue(originalHue)
        assertEquals(0x40c86432, state.argb)
    }

    @Test fun greyWhiteAndBlackAcquireHueOnlyWhenHueIsChosen() {
        val grey = BridgeColorHue(0x42808080)
        grey.setHue(180)
        assertEquals(0x42008080, grey.argb)
        grey.setArgb(0x42777777)
        assertEquals(0x42777777, grey.argb)
        assertEquals(180, grey.hue)
        grey.setChannel(0, 0)
        assertEquals(0x00777777, grey.argb)
        grey.setHue(60)
        assertEquals(0x00777700, grey.argb)

        val white = BridgeColorHue(0x7fffffff)
        white.setHue(240)
        assertEquals(0x7f0000ff, white.argb)
        val black = BridgeColorHue(0x12000000)
        black.setHue(120)
        assertEquals(0x1200ff00, black.argb)
    }

    @Test fun hueEndpointsStayInRangeAndNeutralRgbEditsDontRecolour() {
        val state = BridgeColorHue(0xff0000ff.toInt())
        assertEquals(240, state.hue)
        state.setChannel(3, 0)
        assertEquals(0xff000000.toInt(), state.argb)
        assertEquals(240, state.hue)
        state.setHue(359)
        assertEquals(0xffff0004.toInt(), state.argb)
        assertTrue(state.hue in 0..359)
        state.setHue(0)
        assertEquals(0xffff0000.toInt(), state.argb)
    }
}
