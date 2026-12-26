package com.phlox.tvwebbrowser.activity.main

import org.junit.Assert.*
import org.junit.Test

@org.junit.runner.RunWith(org.robolectric.RobolectricTestRunner::class)
class BridgeAdaptivePaletteTest {
    @Test fun darkSurfacesReadableLabelsAndVisibleFocusAcrossRgbCube() {
        for (r in 0..255 step 17) for(g in 0..255 step 17) for(b in 0..255 step 17){
            val p=BridgeAdaptivePalette.fromRgb((r shl 16) or (g shl 8) or b)
            for(surface in listOf(p.toolbar,p.menu,p.panel,p.button,p.focused,p.selected)){
                assertEquals(255,surface ushr 24)
                assertTrue("primary contrast",BridgeAdaptivePalette.contrast(p.text,surface)>=4.5)
                assertTrue("secondary contrast",BridgeAdaptivePalette.contrast(p.secondary,surface)>=4.5)
            }
            assertTrue(BridgeAdaptivePalette.contrast(0xff000000.toInt(),p.toolbar)<1.5)
            assertTrue(BridgeAdaptivePalette.contrast(p.focusBorder,p.focused)>=3.0)
            assertTrue(BridgeAdaptivePalette.contrast(p.focusBorder,p.button)>=3.0)
        }
    }
    @Test fun measuredDarkSourceColorsKeepTheirExactBaseAndRelativeAtbcTones() {
        fun checked(rgb: Int, expectedSelected: Int, expectedAddress: Int) {
            val palette = BridgeAdaptivePalette.fromRgb(rgb)
            assertEquals(rgb or 0xff000000.toInt(), palette.toolbar)
            assertEquals(expectedSelected or 0xff000000.toInt(), palette.selected)
            assertEquals(expectedAddress or 0xff000000.toInt(), palette.panel)
            assertEquals(expectedAddress or 0xff000000.toInt(), palette.button)
        }
        checked(0x1b141f, 0x3d3741, 0x26202a)
        checked(0x121214, 0x363637, 0x1e1e20)
        checked(0x000000, 0x262626, 0x0d0d0d)
    }

    @Test fun neutralStaysNeutralAndHueIsNotDiscarded() {
        val neutral=BridgeAdaptivePalette.fromRgb(0x808080)
        for(c in listOf(neutral.toolbar,neutral.menu,neutral.panel,neutral.accent)){
            assertEquals(c ushr 16 and 255,c ushr 8 and 255)
            assertEquals(c ushr 8 and 255,c and 255)
        }
        val red=BridgeAdaptivePalette.fromRgb(0xff0000)
        val blue=BridgeAdaptivePalette.fromRgb(0x0000ff)
        assertNotEquals(red.toolbar,blue.toolbar)
        assertTrue((red.toolbar ushr 16 and 255)>(red.toolbar and 255))
        assertTrue((blue.toolbar and 255)>(blue.toolbar ushr 16 and 255))
    }
}
