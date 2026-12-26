package com.phlox.tvwebbrowser.activity.main

import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.graphics.drawable.StateListDrawable
import android.view.View
import android.widget.ImageView
import android.widget.TextView
import com.phlox.tvwebbrowser.R
import com.phlox.tvwebbrowser.utils.themeColor
import java.util.WeakHashMap

/**
 * Explicit semantic bindings for the TV toolbar, page tools and tab strip.
 * Each attached view owns one adaptive drawable with fixed geometry. Palette
 * updates only mutate its changed fill/stroke values; no layout/padding work.
 * The original XML role is restored when adaptive mode is turned off.
 */
internal object BridgeAdaptiveTopBottom {
    enum class Background(val resource: Int) {
        SEGMENT(R.drawable.ds_control_bg),
        STANDALONE(R.drawable.ds_icon_button_bg),
        FIELD_BUTTON(R.drawable.ds_field_button_bg),
        GROUP(R.drawable.ds_control_group_bg),
        ADDRESS(R.drawable.ds_address_field_bg),
        TAB(R.drawable.ds_tab_bg),
        NEW_TAB(R.drawable.ds_new_tab_button_bg),
        BADGE(R.drawable.ds_badge_bg),
        HINT(R.drawable.ds_hint_bg)
    }

    // UI-thread only; weak keys and view-owned drawables, not a cache of old palettes/tabs.
    private val backgrounds = WeakHashMap<View, BackgroundBinding>()
    private class IconBinding(val color: Int, val filter: PorterDuffColorFilter)
    private val icons = WeakHashMap<ImageView, IconBinding>()

    private class ShapeBinding(
        val shape: GradientDrawable,
        val fill: (BridgeAdaptivePalette) -> Int,
        val strokeWidth: Int,
        val stroke: (BridgeAdaptivePalette) -> Int,
        private var strokeColor: Int
    ) {
        fun apply(p: BridgeAdaptivePalette) {
            val color = fill(p)
            if (shape.color?.defaultColor != color) shape.setColor(color)
            if (strokeWidth > 0) {
                val next = stroke(p)
                if (strokeColor != next) {
                    shape.setStroke(strokeWidth, next)
                    strokeColor = next
                }
            }
        }
    }

    private class BackgroundBinding(
        val role: Background,
        val drawable: Drawable,
        val shapes: List<ShapeBinding>,
        private var palette: BridgeAdaptivePalette
    ) {
        fun apply(p: BridgeAdaptivePalette) {
            if (palette == p) return
            shapes.forEach { it.apply(p) }
            palette = p
        }
    }

    fun paintBackground(view: View, role: Background, palette: BridgeAdaptivePalette?) {
        val previous = backgrounds[view]
        if (palette == null && previous == null) return
        if (palette != null && previous != null && previous.role == role && view.background === previous.drawable) {
            previous.apply(palette)
            return
        }

        // A new role, new view, external background replacement, or disable.
        // Preserve padding only if replacing the background actually changed it.
        val start = view.paddingStart
        val top = view.paddingTop
        val end = view.paddingEnd
        val bottom = view.paddingBottom
        if (palette == null) {
            backgrounds.remove(view)
            view.setBackgroundResource(role.resource)
        } else {
            val binding = createBinding(view, role, palette)
            backgrounds[view] = binding
            view.background = binding.drawable
        }
        if (view.paddingStart != start || view.paddingTop != top ||
            view.paddingEnd != end || view.paddingBottom != bottom)
            view.setPaddingRelative(start, top, end, bottom)
    }

    fun paintSurface(view: View, color: Int?, normalAttr: Int) {
        val next = color ?: view.context.themeColor(normalAttr)
        val background = view.background
        if (background is ColorDrawable) {
            if (background.color != next) (background.mutate() as ColorDrawable).color = next
        } else view.setBackgroundColor(next)
    }

    fun paintText(view: TextView, color: Int?, normalAttr: Int) {
        val next = color ?: view.context.themeColor(normalAttr)
        if (view.textColors.isStateful || view.currentTextColor != next) view.setTextColor(next)
    }

    fun paintHint(view: TextView, color: Int?, normalAttr: Int) {
        val next = color ?: view.context.themeColor(normalAttr)
        if (view.hintTextColors?.isStateful != false || view.currentHintTextColor != next)
            view.setHintTextColor(next)
    }

    fun paintIcon(view: ImageView, color: Int?) {
        if (color == null) {
            icons.remove(view)
            if (view.colorFilter != null) view.clearColorFilter()
            return
        }
        val previous = icons[view]
        val filter = if (previous != null && previous.color == color) previous.filter else PorterDuffColorFilter(color, PorterDuff.Mode.SRC_IN)
        if (previous?.color != color) icons[view] = IconBinding(color, filter)
        // Compare actual property too: another semantic update may have changed it.
        if (view.colorFilter != filter) view.colorFilter = filter
    }

    /** Used only for the programmatic bottom page-tools icons, which have no XML tint. */
    fun paintPageToolIcon(view: ImageView, palette: BridgeAdaptivePalette?) {
        paintIcon(view, palette?.text ?: view.context.themeColor(R.attr.tbColorDsIcon))
    }

    fun paintProgress(view: android.widget.ProgressBar, palette: BridgeAdaptivePalette?) {
        val next = palette?.accent ?: view.context.themeColor(R.attr.tbColorProgress)
        val tint = view.progressTintList
        if (tint == null || tint.isStateful || tint.defaultColor != next)
            view.progressTintList = ColorStateList.valueOf(next)
    }

    /** Same sizes, corners, inset and precedence as the original design-system backgrounds. */
    internal fun drawable(view: View, role: Background, p: BridgeAdaptivePalette): Drawable =
        createBinding(view, role, p).drawable

    private fun createBinding(view: View, role: Background, p: BridgeAdaptivePalette): BackgroundBinding {
        val res = view.resources
        val radius = res.getDimension(R.dimen.ds_radius_control)
        val hairline = res.getDimensionPixelSize(R.dimen.ds_border_hairline)
        val focus = res.getDimensionPixelSize(R.dimen.ds_focus_outline)
        val selectedStroke = res.getDimensionPixelSize(R.dimen.ds_border_selected)
        val shapes = mutableListOf<ShapeBinding>()
        fun shape(fill: (BridgeAdaptivePalette) -> Int, round: Float = 0f, stroke: Int = 0,
                  strokeColor: (BridgeAdaptivePalette) -> Int = { Color.TRANSPARENT },
                  topOnly: Boolean = false): Drawable {
            val shape = GradientDrawable()
            shape.shape = GradientDrawable.RECTANGLE
            shape.setColor(fill(p))
            if (topOnly) {
                shape.cornerRadii = floatArrayOf(round, round, round, round, 0f, 0f, 0f, 0f)
            } else if (round > 0f) shape.cornerRadius = round
            val initialStroke = strokeColor(p)
            if (stroke > 0) shape.setStroke(stroke, initialStroke)
            if (!topOnly) {
                shapes.add(ShapeBinding(shape, fill, stroke, strokeColor, initialStroke))
                return shape
            }
            // The tab overlaps the edge separator exactly as in ds_tab_bg.xml.
            val inset = (2f * res.displayMetrics.density + .5f).toInt()
            val layer = LayerDrawable(arrayOf<Drawable>(shape)).apply {
                setLayerInset(0, 0, 0, 0, -inset)
            }
            // StateListDrawable takes ownership by mutating each state drawable.
            // LayerDrawable.mutate() can replace its nested GradientDrawable.
            // Mutate first and bind the child it actually owns, not the original
            // constructor argument (a later idempotent mutate cannot detach it).
            layer.mutate()
            val ownedShape = layer.getDrawable(0) as GradientDrawable
            shapes.add(ShapeBinding(ownedShape, fill, stroke, strokeColor, initialStroke))
            return layer
        }
        fun selector(focused: () -> Drawable, resting: () -> Drawable, selected: (() -> Drawable)? = null,
                     selectedFirst: Boolean = false): Drawable {
            return StateListDrawable().apply {
                fun addSelected() {
                    selected?.let {
                        addState(intArrayOf(android.R.attr.state_activated), it())
                        addState(intArrayOf(android.R.attr.state_selected), it())
                    }
                }
                if (selectedFirst) addSelected()
                addState(intArrayOf(android.R.attr.state_focused), focused())
                addState(intArrayOf(android.R.attr.state_hovered), focused())
                if (!selectedFirst) addSelected()
                addState(intArrayOf(), resting())
            }
        }
        val d = when (role) {
            Background.SEGMENT -> selector({ shape({ it.focused }, stroke = focus, strokeColor = { it.focusBorder }) },
                { shape({ it.button }) }, { shape({ it.selected }) })
            Background.STANDALONE -> selector({ shape({ it.focused }, radius, focus, { it.focusBorder }) },
                { shape({ it.button }, radius, hairline, { it.line }) }, { shape({ it.selected }, radius, hairline, { it.line }) })
            Background.FIELD_BUTTON -> selector({ shape({ it.focused }, stroke = focus, strokeColor = { it.focusBorder }) },
                { shape({ Color.TRANSPARENT }) })
            Background.GROUP -> shape({ it.button }, radius, hairline, { it.line })
            Background.ADDRESS -> selector({ shape({ it.focused }, radius, focus, { it.focusBorder }) },
                { shape({ it.panel }, radius, hairline, { it.line }) }, { shape({ it.panel }, radius, selectedStroke, { it.accent }) }, true)
            Background.TAB -> selector({ shape({ it.focused }, radius, focus, { it.focusBorder }, true) },
                { shape({ it.toolbar }, radius, hairline, { it.line }, true) }, { shape({ it.selected }, radius, hairline, { it.line }, true) })
            Background.NEW_TAB -> selector({ shape({ it.focused }, radius, focus, { it.focusBorder }, true) },
                { shape({ it.toolbar }, radius, hairline, { it.line }, true) })
            Background.BADGE -> shape({ it.accent }, res.getDimension(R.dimen.ds_size_badge_height))
            Background.HINT -> shape({ it.menu }, radius, hairline, { it.line })
        }
        return BackgroundBinding(role, d, shapes, p)
    }
}
