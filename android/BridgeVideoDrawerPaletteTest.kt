package com.phlox.tvwebbrowser.activity.main

import android.graphics.Bitmap
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.graphics.drawable.StateListDrawable
import android.util.Base64
import android.view.ContextThemeWrapper
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.RelativeLayout
import android.widget.ScrollView
import android.widget.TextView
import com.phlox.tvwebbrowser.R
import com.phlox.tvwebbrowser.webengine.PageVideo
import java.io.ByteArrayOutputStream
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class BridgeVideoDrawerPaletteTest {
    private val green = BridgeAdaptivePalette.fromRgb(0x19bb43)
    private val violet = BridgeAdaptivePalette.fromRgb(0xd832aa)
    private fun context() = ContextThemeWrapper(RuntimeEnvironment.getApplication(), R.style.AppTheme)
    private fun fill(view: View): Int? = (view.background as GradientDrawable).color?.defaultColor
    private fun selectorFill(view: View, vararg states: Int): Int? {
        val selector = view.background as StateListDrawable
        selector.state = states
        val current = selector.current
        val shape = if (current is LayerDrawable) current.getDrawable(0) else current
        return (shape as GradientDrawable).color?.defaultColor
    }
    private fun rows(panel: LinearLayout) =
        ((panel.getChildAt(2) as ScrollView).getChildAt(0) as LinearLayout)

    @Test fun collapsedEdgeUpdatesNormalAndOfferTintAndRestoresManualTheme() {
        val root = RelativeLayout(context())
        val drawer = BridgeVideoDrawer(root, {}, {}, {}, {})
        val panel = root.getChildAt(0) as LinearLayout
        val handle = root.getChildAt(1) as FrameLayout
        val icon = handle.getChildAt(0) as ImageView
        val manualPanel = fill(panel)
        val manualHandle = selectorFill(handle)
        val manualTint = icon.colorFilter
        val shape = (handle.background as StateListDrawable).current as GradientDrawable
        val corners = shape.cornerRadii!!
        assertTrue(corners[0] > 0f && corners[6] > 0f)
        assertEquals(0f, corners[2], .001f)
        assertEquals(0f, corners[4], .001f)
        assertTrue(handle.elevation < 11 * handle.resources.displayMetrics.density)
        drawer.edgeVisible(true)
        drawer.applyPalette(green)
        assertEquals(green.menu, fill(panel))
        assertEquals(green.button, selectorFill(handle))
        assertEquals(PorterDuffColorFilter(green.text, PorterDuff.Mode.SRC_ATOP), icon.colorFilter)
        drawer.highlightOffer(true)
        assertEquals(PorterDuffColorFilter(green.accent, PorterDuff.Mode.SRC_ATOP), icon.colorFilter)
        drawer.applyPalette(violet)
        assertTrue(handle.isSelected)
        assertEquals(violet.selected, selectorFill(handle, android.R.attr.state_selected))
        assertEquals(PorterDuffColorFilter(violet.accent, PorterDuff.Mode.SRC_ATOP), icon.colorFilter)
        drawer.highlightOffer(false)
        drawer.applyPalette(null)
        assertEquals(manualPanel, fill(panel))
        assertEquals(manualHandle, selectorFill(handle))
        assertEquals(manualTint, icon.colorFilter)
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun visibleCardsAndNewRowsInheritPaletteWithoutReplacingThumbnailOrFocusSelector() {
        val root = RelativeLayout(context())
        val drawer = BridgeVideoDrawer(root, {}, {}, {}, {})
        val panel = root.getChildAt(0) as LinearLayout
        val thumbBitmap = Bitmap.createBitmap(2, 2, Bitmap.Config.ARGB_8888).apply { eraseColor(0xffe00000.toInt()) }
        val bytes = ByteArrayOutputStream().also { thumbBitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
        val image = Base64.encodeToString(bytes, Base64.NO_WRAP)
        drawer.render(listOf(PageVideo("https://example.invalid/movie.mp4", PageVideo.Kind.FILE,
            title = "Example", width = 1920, height = 1080, bridgePreview = image)))
        drawer.applyPalette(green)
        drawer.showPassive()
        val header = panel.getChildAt(0) as LinearLayout
        val title = header.getChildAt(0) as TextView
        val auto = panel.getChildAt(1)
        val card = rows(panel).getChildAt(0) as LinearLayout
        val preview = card.getChildAt(0) as FrameLayout
        val thumbnail = preview.getChildAt(0) as ImageView
        val thumbnailDrawable = thumbnail.drawable
        val play = preview.getChildAt(1) as TextView
        val resolution = preview.getChildAt(2) as TextView
        val cardTitle = card.getChildAt(1) as TextView
        val caption = card.getChildAt(2) as TextView
        val cardSelector = card.background
        val previewShape = preview.background
        val panelPadding = listOf(panel.paddingStart, panel.paddingTop, panel.paddingEnd, panel.paddingBottom)
        assertEquals(green.text, title.currentTextColor)
        assertEquals(green.button, selectorFill(auto))
        assertEquals(green.focused, selectorFill(card, android.R.attr.state_focused))
        assertEquals(green.toolbar, fill(preview))
        assertEquals(green.button, fill(play))
        assertEquals(green.text, resolution.currentTextColor)
        assertEquals(green.text, cardTitle.currentTextColor)
        assertEquals(green.secondary, caption.currentTextColor)
        drawer.applyPalette(violet)
        assertSame(card, rows(panel).getChildAt(0))
        assertSame(cardSelector, card.background)
        assertSame(previewShape, preview.background)
        assertSame(thumbnailDrawable, thumbnail.drawable)
        assertNull(thumbnail.colorFilter)
        assertEquals(violet.focused, selectorFill(card, android.R.attr.state_focused))
        assertEquals(violet.toolbar, fill(preview))
        assertEquals(violet.button, fill(play))
        assertEquals(violet.button, fill(resolution))
        assertEquals(violet.text, cardTitle.currentTextColor)
        assertEquals(violet.secondary, caption.currentTextColor)
        assertEquals(panelPadding, listOf(panel.paddingStart, panel.paddingTop, panel.paddingEnd, panel.paddingBottom))
        drawer.applyPalette(null)
        assertEquals(BridgeVideoDrawer.themeColor(card.context, R.attr.tbColorDsInk), cardTitle.currentTextColor)
        assertEquals(BridgeVideoDrawer.themeColor(card.context, R.attr.tbColorDsControl), selectorFill(card))
        drawer.hide(false)
        assertEquals(0, rows(panel).childCount)
        drawer.applyPalette(violet)
        drawer.showPassive()
        val reopened = rows(panel).getChildAt(0) as LinearLayout
        assertNotSame(card, reopened)
        assertEquals(violet.button, selectorFill(reopened))
    }

    @Test fun embeddedVideoButtonsKeepTheirNativeStateAndReset() {
        val tools = LinearLayout(context())
        tools.setBackgroundResource(R.drawable.ds_control_group_bg)
        val play = TextView(tools.context).apply { setBackgroundResource(R.drawable.ds_icon_button_bg) }
        val close = TextView(tools.context).apply { setBackgroundResource(R.drawable.ds_icon_button_bg) }
        play.setPaddingRelative(4, 5, 6, 7)
        tools.addView(play); tools.addView(close)
        BridgeVideoDrawer.paintEmbedded(tools, play, close, green)
        assertEquals(green.button, fill(tools))
        assertEquals(green.focused, selectorFill(play, android.R.attr.state_hovered))
        assertEquals(green.text, close.currentTextColor)
        BridgeVideoDrawer.paintEmbedded(tools, play, close, violet)
        assertEquals(violet.focused, selectorFill(play, android.R.attr.state_hovered))
        assertEquals(violet.text, close.currentTextColor)
        BridgeVideoDrawer.paintEmbedded(tools, play, close, null)
        assertEquals(BridgeVideoDrawer.themeColor(play.context, R.attr.tbColorDsIcon), play.currentTextColor)
        assertEquals(listOf(4,5,6,7), listOf(play.paddingStart,play.paddingTop,play.paddingEnd,play.paddingBottom))
    }
}
