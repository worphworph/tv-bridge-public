package com.phlox.tvwebbrowser.activity.main

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.PorterDuffColorFilter
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.graphics.drawable.StateListDrawable
import android.view.ContextThemeWrapper
import android.view.View
import android.widget.ImageButton
import com.phlox.tvwebbrowser.R
import com.phlox.tvwebbrowser.utils.themeColor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class BridgeAdaptiveTopBottomTest {
    private val p = BridgeAdaptivePalette.fromRgb(0x19bb43)
    private fun view(): View = View(ContextThemeWrapper(
        org.robolectric.RuntimeEnvironment.getApplication(), R.style.AppTheme))
    private fun fill(d: StateListDrawable, vararg states: Int): Int? {
        d.setState(states)
        val current = d.current
        val shape = if (current is LayerDrawable) current.getDrawable(0) else current
        return (shape as GradientDrawable).color?.defaultColor
    }

    @Test fun toolbarAndBottomSegmentsHonorFocusAndSelectedPrecedence() {
        val d = BridgeAdaptiveTopBottom.drawable(view(), BridgeAdaptiveTopBottom.Background.SEGMENT, p) as StateListDrawable
        assertEquals(p.button, fill(d))
        assertEquals(p.selected, fill(d, android.R.attr.state_selected))
        assertEquals(p.selected, fill(d, android.R.attr.state_activated))
        assertEquals(p.focused, fill(d, android.R.attr.state_focused, android.R.attr.state_activated))
        assertEquals(p.focused, fill(d, android.R.attr.state_hovered))
    }

    @Test fun tabAndAddressBindingsFollowOriginalSelectedAndEditingRules() {
        val tab = BridgeAdaptiveTopBottom.drawable(view(), BridgeAdaptiveTopBottom.Background.TAB, p) as StateListDrawable
        assertEquals(p.toolbar, fill(tab))
        assertEquals(p.selected, fill(tab, android.R.attr.state_activated))
        assertEquals(p.focused, fill(tab, android.R.attr.state_focused, android.R.attr.state_activated))
        val address = BridgeAdaptiveTopBottom.drawable(view(), BridgeAdaptiveTopBottom.Background.ADDRESS, p) as StateListDrawable
        assertEquals(p.panel, fill(address))
        assertEquals(p.focused, fill(address, android.R.attr.state_focused))
        // Activated is the address being edited, even while it also has focus.
        assertEquals(p.panel, fill(address, android.R.attr.state_activated, android.R.attr.state_focused))
    }

    @Test fun paletteOffRestoresOriginalResourceAndDynamicBottomIconTintWithoutChangingPadding() {
        val v = view()
        v.setPaddingRelative(11,22,33,44)
        BridgeAdaptiveTopBottom.paintBackground(v, BridgeAdaptiveTopBottom.Background.SEGMENT, p)
        BridgeAdaptiveTopBottom.paintBackground(v, BridgeAdaptiveTopBottom.Background.SEGMENT, null)
        assertEquals(listOf(11,22,33,44), listOf(v.paddingStart,v.paddingTop,v.paddingEnd,v.paddingBottom))
        assertEquals(v.context.themeColor(R.attr.tbColorDsControl), fill(v.background as StateListDrawable))
        val icon = ImageButton(v.context)
        BridgeAdaptiveTopBottom.paintPageToolIcon(icon, p)
        assertNotNull(icon.colorFilter)
        assertEquals(PorterDuffColorFilter(p.text, android.graphics.PorterDuff.Mode.SRC_IN), icon.colorFilter)
        BridgeAdaptiveTopBottom.paintPageToolIcon(icon,null)
        assertEquals(PorterDuffColorFilter(v.context.themeColor(R.attr.tbColorDsIcon), android.graphics.PorterDuff.Mode.SRC_IN), icon.colorFilter)
    }

    private class LayoutTrackingView(context: android.content.Context) : View(context) {
        var layouts = 0
        override fun requestLayout() {
            layouts++
            super.requestLayout()
        }
    }

    @Test fun eachViewKeepsItsSelectorAcrossSameAndDifferentPalettes() {
        val v = LayoutTrackingView(view().context)
        v.setPaddingRelative(13,23,33,43)
        val role = BridgeAdaptiveTopBottom.Background.SEGMENT
        BridgeAdaptiveTopBottom.paintBackground(v, role, p)
        val d = v.background as StateListDrawable
        assertEquals(p.button, fill(d))
        val resting = d.current
        val layouts = v.layouts
        BridgeAdaptiveTopBottom.paintBackground(v, role, p)
        assertSame(d, v.background)
        assertSame(resting, d.current)
        val next = BridgeAdaptivePalette.fromRgb(0xd832aa)
        BridgeAdaptiveTopBottom.paintBackground(v, role, next)
        assertSame(d, v.background)
        assertSame(resting, d.current)
        assertEquals(layouts, v.layouts)
        assertEquals(next.button, fill(d))
        assertEquals(next.focused, fill(d, android.R.attr.state_focused))
        assertEquals(next.selected, fill(d, android.R.attr.state_activated))
        assertEquals(listOf(13,23,33,43), listOf(v.paddingStart,v.paddingTop,v.paddingEnd,v.paddingBottom))
        // External replacement must not cause the binder to skip rebuilding its role.
        v.background = android.graphics.drawable.ColorDrawable(0)
        BridgeAdaptiveTopBottom.paintBackground(v, role, next)
        assertNotSame(d, v.background)
        assertEquals(next.button, fill(v.background as StateListDrawable))
        BridgeAdaptiveTopBottom.paintBackground(v, role, null)
        val manual = v.background
        BridgeAdaptiveTopBottom.paintBackground(v, role, null)
        assertSame(manual, v.background)
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun tabAndNewTabUpdateEveryOwnedStateAcrossTwoPaletteChangesWithoutReplacingDrawables() {
        val palettes = listOf(p, BridgeAdaptivePalette.fromRgb(0x235cdd), BridgeAdaptivePalette.fromRgb(0xd832aa))
        val focused = intArrayOf(android.R.attr.state_focused)
        val hovered = intArrayOf(android.R.attr.state_hovered)
        val activated = intArrayOf(android.R.attr.state_activated)
        val selected = intArrayOf(android.R.attr.state_selected)
        val focusedActivated = intArrayOf(android.R.attr.state_focused, android.R.attr.state_activated)
        val rest = intArrayOf()
        for (role in listOf(BridgeAdaptiveTopBottom.Background.TAB, BridgeAdaptiveTopBottom.Background.NEW_TAB)) {
            val v = LayoutTrackingView(view().context)
            v.setPaddingRelative(13,23,33,43)
            BridgeAdaptiveTopBottom.paintBackground(v, role, palettes.first())
            val d = v.background as StateListDrawable
            val states = listOf(rest, focused, hovered, activated, selected, focusedActivated)
            val owners = states.map { state ->
                d.state = state
                d.current as LayerDrawable
            }
            val shapes = owners.map { it.getDrawable(0) as GradientDrawable }
            val layouts = v.layouts
            for (palette in palettes) {
                BridgeAdaptiveTopBottom.paintBackground(v, role, palette)
                assertSame(d, v.background)
                val isTab = role == BridgeAdaptiveTopBottom.Background.TAB
                val resting = palette.toolbar
                val active = if (isTab) palette.selected else resting
                val expected = listOf(resting, palette.focused, palette.focused, active, active, palette.focused)
                states.forEachIndexed { i, state ->
                    // Inspect the exact state and nested shape being rendered, rather
                    // than the GradientDrawable originally passed to LayerDrawable.
                    assertEquals(expected[i], fill(d, *state))
                    assertSame(owners[i], d.current)
                    assertSame(shapes[i], (d.current as LayerDrawable).getDrawable(0))
                    val image = Bitmap.createBitmap(128, 64, Bitmap.Config.ARGB_8888)
                    try {
                        d.setBounds(0, 0, image.width, image.height)
                        d.draw(Canvas(image))
                        assertEquals(expected[i], image.getPixel(64, 32))
                        val border = if (i == 1 || i == 2 || i == 5) palette.focusBorder else palette.line
                        // Straight horizontal top stroke, away from rounded corners.
                        val strokeWidth = v.resources.getDimensionPixelSize(
                            if (i == 1 || i == 2 || i == 5) R.dimen.ds_focus_outline else R.dimen.ds_border_hairline)
                        assertTrue((0 until strokeWidth).any { y -> image.getPixel(64, y) == border })
                    } finally {
                        image.recycle()
                    }
                }
                assertEquals(layouts, v.layouts)
                assertEquals(listOf(13,23,33,43), listOf(v.paddingStart,v.paddingTop,v.paddingEnd,v.paddingBottom))
            }
        }
    }

    @Test fun sameColorFilterIsReusedAndActualExternalChangeRepaired() {
        val icon = ImageButton(view().context)
        BridgeAdaptiveTopBottom.paintIcon(icon, p.text)
        val filter = icon.colorFilter
        repeat(10) { BridgeAdaptiveTopBottom.paintIcon(icon, p.text) }
        assertSame(filter, icon.colorFilter)
        icon.setColorFilter(0xff00ff00.toInt())
        BridgeAdaptiveTopBottom.paintIcon(icon, p.text)
        assertSame(filter, icon.colorFilter)
        BridgeAdaptiveTopBottom.paintIcon(icon, null)
        assertNull(icon.colorFilter)
        BridgeAdaptiveTopBottom.paintPageToolIcon(icon, null)
        val manual = icon.colorFilter
        repeat(10) { BridgeAdaptiveTopBottom.paintPageToolIcon(icon, null) }
        assertSame(manual, icon.colorFilter)
    }
}
