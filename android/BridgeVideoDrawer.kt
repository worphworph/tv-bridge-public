package com.phlox.tvwebbrowser.activity.main

import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.RelativeLayout
import android.widget.ScrollView
import android.widget.TextView
import com.phlox.tvwebbrowser.R
import com.phlox.tvwebbrowser.webengine.PageVideo
import com.phlox.tvwebbrowser.utils.ExternalVideoPlayer

/** One pending automatic offer per document; callbacks must recheck eligibility. */
internal class BridgeDrawerAutoGate {
    private var pending: String? = null
    fun schedule(page: String?): Boolean {
        if (page == null || pending != null) return false
        pending = page
        return true
    }
    fun cancel(): Boolean {
        val hadPending = pending != null
        pending = null
        return hadPending
    }
    fun consume(page: String?, eligible: Boolean): Boolean {
        val expected = pending
        pending = null
        return expected != null && expected == page && eligible
    }
}

/** The visual tab, its tight approach bands and release hysteresis are distinct. */
internal data class BridgeDrawerEdgeRegion(
    val left: Float, val top: Float, val width: Float, val height: Float,
    val approachWidth: Float, val approachHeight: Float, val hitSlop: Float, val releaseSlop: Float
) {
    private val right get() = left + width
    private val bottom get() = top + height
    fun hit(x: Float, y: Float): Boolean = x >= left - hitSlop && x < right + hitSlop &&
        y >= top - hitSlop && y < bottom + hitSlop
    fun approach(x: Float, y: Float): Boolean =
        (x >= left - approachWidth && x <= right + hitSlop &&
            y >= top - hitSlop && y <= bottom + hitSlop) ||
        (x >= left - hitSlop && x <= right + hitSlop &&
            y >= top - approachHeight && y <= bottom + approachHeight)
    fun held(x: Float, y: Float): Boolean =
        x >= left - approachWidth - releaseSlop && x <= right + hitSlop + releaseSlop &&
        y >= top - approachHeight - releaseSlop && y <= bottom + approachHeight + releaseSlop

    // Slab intersection of the actual cursor movement, not a large speculative hover band.
    private fun crosses(x0: Float, y0: Float, x1: Float, y1: Float,
                        l: Float, t: Float, r: Float, b: Float): Boolean {
        var enter = 0f
        var exit = 1f
        fun clip(start: Float, end: Float, lo: Float, hi: Float): Boolean {
            val delta = end - start
            if (delta == 0f) return start in lo..hi
            val a = (lo - start) / delta
            val z = (hi - start) / delta
            enter = maxOf(enter, minOf(a, z))
            exit = minOf(exit, maxOf(a, z))
            return enter <= exit
        }
        return clip(x0, x1, l, r) && clip(y0, y1, t, b)
    }

    fun entered(x0: Float, y0: Float, x1: Float, y1: Float): Boolean {
        // Horizontal approach must head into the tab; vertical approach uses the
        // actual tab column, so ordinary scrolling a little farther left cannot open it.
        val horizontal = (x0 < left && x1 > x0 || x0 > right && x1 < x0) &&
            crosses(x0, y0, x1, y1, left - approachWidth, top - hitSlop, right + hitSlop, bottom + hitSlop)
        val vertical = (y0 < top && y1 > y0 || y0 > bottom && y1 < y0) &&
            crosses(x0, y0, x1, y1, left - hitSlop, top - approachHeight, right + hitSlop, bottom + approachHeight)
        return horizontal || vertical
    }
}

/** Observe real cursor travel from any side; one opening until the pointer leaves the hysteresis zone. */
internal class BridgeDrawerEdgeGate {
    var latched = false
        private set
    private var lastRegion: BridgeDrawerEdgeRegion? = null
    private var lastX = 0f
    private var lastY = 0f
    fun observe(region: BridgeDrawerEdgeRegion, x: Float, y: Float, moving: Boolean): Boolean {
        val previous = lastRegion
        val x0 = lastX
        val y0 = lastY
        lastRegion = region
        lastX = x
        lastY = y
        if (latched) {
            if (!region.held(x, y)) latched = false
            return false
        }
        if (!moving || previous != region || !region.entered(x0, y0, x, y)) return false
        latched = true
        return true
    }
    fun forgetPosition() { lastRegion = null }
    fun latch() { latched = true; forgetPosition() }
    fun reset() { latched = false; forgetPosition() }
}

/** Additional list, independent of the original toolbar Videos panel. */
internal class BridgeVideoDrawer(
    private val root: RelativeLayout,
    private val play: (PageVideo) -> Unit, private val close: () -> Unit,
    private val toggle: () -> Unit, private val reopen: () -> Unit
) {
    private val context = root.context
    private var palette: BridgeAdaptivePalette? = null
    // Explicit per-card style bindings only. No view scans or thumbnail tinting.
    private val rowPaint = ArrayList<() -> Unit>()
    private fun dp(n: Int) = (n * context.resources.displayMetrics.density + .5f).toInt()
    companion object {
        fun themeColor(context: android.content.Context, attr: Int): Int {
            val values = context.obtainStyledAttributes(intArrayOf(attr))
            return try { values.getColor(0, android.graphics.Color.GRAY) } finally { values.recycle() }
        }
        fun paletteColor(context: android.content.Context, attr: Int, p: BridgeAdaptivePalette?): Int =
            if (p == null) themeColor(context, attr) else when (attr) {
                R.attr.tbColorDsBgChrome -> p.toolbar
                R.attr.tbColorDsControl -> p.button
                R.attr.tbColorDsInk, R.attr.tbColorDsIcon -> p.text
                R.attr.tbColorDsInkFaint -> p.secondary
                R.attr.tbColorDsSelected -> p.accent
                else -> themeColor(context, attr)
            }
        /** The two embedded video buttons use the same exact native shapes as the drawer. */
        fun paintEmbedded(tools: View, play: View?, close: View?, p: BridgeAdaptivePalette?) {
            BridgeAdaptiveTopBottom.paintBackground(tools, BridgeAdaptiveTopBottom.Background.GROUP, p)
            for (control in listOfNotNull(play, close)) {
                BridgeAdaptiveTopBottom.paintBackground(control, BridgeAdaptiveTopBottom.Background.STANDALONE, p)
                if (control is TextView) {
                    val tint = paletteColor(control.context, R.attr.tbColorDsIcon, p)
                    if (control.currentTextColor != tint) control.setTextColor(tint)
                }
            }
        }
    }
    private fun color(attr: Int) = paletteColor(context, attr, palette)
    private fun rounded(fill: Int) = android.graphics.drawable.GradientDrawable().apply {
        setColor(fill)
        cornerRadius = context.resources.getDimension(R.dimen.ds_radius_control)
    }
    private fun focusBackground() = context.getDrawable(R.drawable.ds_icon_button_bg)
    private fun paintText(view: TextView, attr: Int) {
        val tint = color(attr)
        if (view.currentTextColor != tint) view.setTextColor(tint)
    }
    private fun bindRowText(view: TextView, attr: Int) {
        paintText(view, attr)
        rowPaint.add { paintText(view, attr) }
    }
    private fun bindRowRounded(view: View, attr: Int) {
        val shape = rounded(color(attr))
        view.background = shape
        rowPaint.add {
            val fill = color(attr)
            if (shape.color?.defaultColor != fill) shape.setColor(fill)
        }
    }
    private fun bindRowControl(view: View) {
        BridgeAdaptiveTopBottom.paintBackground(view, BridgeAdaptiveTopBottom.Background.STANDALONE, palette)
        rowPaint.add { BridgeAdaptiveTopBottom.paintBackground(view, BridgeAdaptiveTopBottom.Background.STANDALONE, palette) }
    }
    private fun releaseRows() {
        rowPaint.clear()
        rows.removeAllViews()
    }
    private fun button(label: String, action: () -> Unit) = Button(context).apply {
        text = label
        isAllCaps = false
        textSize = 15f
        isFocusable = true
        minimumHeight = dp(48)
        setTextColor(color(R.attr.tbColorDsInk))
        background = focusBackground()
        setPadding(dp(10), dp(6), dp(10), dp(6))
        setOnClickListener { action() }
    }
    private val title = TextView(context).apply {
        textSize = 20f
        setTextColor(color(R.attr.tbColorDsInk))
        setTypeface(typeface, android.graphics.Typeface.BOLD)
        setPadding(dp(12), dp(12), dp(12), dp(12))
    }
    private val dismiss = button("×", close).apply { contentDescription = "Zamknij panel filmów" }
    private val auto = button("Auto dla witryny", toggle)
    private val rows = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
    private val panel = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        elevation = dp(9).toFloat()
        background = context.getDrawable(R.drawable.ds_menu_bg)
        setPadding(dp(12), dp(12), dp(12), dp(12))
        clipToOutline = true
        visibility = View.GONE
        addView(LinearLayout(context).apply {
            gravity = Gravity.CENTER_VERTICAL
            addView(title, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            addView(dismiss, LinearLayout.LayoutParams(dp(48), dp(48)))
        })
        addView(auto, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(48)).apply {
            bottomMargin = dp(10)
        })
        addView(ScrollView(context).apply {
            isFocusable = false
            addView(rows)
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
    }
    private val edge = android.widget.ImageView(context).apply {
        setImageResource(R.drawable.ic_bridge_edge_chevron)
        scaleType = android.widget.ImageView.ScaleType.FIT_CENTER
        setColorFilter(color(R.attr.tbColorDsIcon))
    }
    private val edgeTab = android.widget.FrameLayout(context).apply {
        isFocusable = false
        isClickable = true
        background = edgeBackground()
        contentDescription = "Otwórz listę filmów"
        addView(edge, android.widget.FrameLayout.LayoutParams(dp(14), dp(14), Gravity.CENTER))
        setOnClickListener { reopen() }
        elevation = dp(2).toFloat()
        visibility = View.GONE
    }
    private var items = emptyList<PageVideo>()
    private var renderedItems = emptyList<PageVideo>()
    private var rowsDirty = true
    private val pressed = mutableSetOf<Int>()
    private var selectedOnDown: View? = null
    var opened = false
        private set
    var interactive = false
        private set
    init {
        root.addView(panel, RelativeLayout.LayoutParams(dp(320), ViewGroup.LayoutParams.MATCH_PARENT).apply {
            addRule(RelativeLayout.ALIGN_PARENT_END)
            topMargin = dp(8)
            bottomMargin = dp(8)
            marginEnd = dp(6)
        })
        root.addView(edgeTab, RelativeLayout.LayoutParams(dp(18), dp(48)).apply {
            addRule(RelativeLayout.ALIGN_PARENT_END)
            addRule(RelativeLayout.CENTER_VERTICAL)
        })
    }
    /** Palette-only refresh; never repopulates cards, decodes thumbnails, changes focus or media state. */
    fun applyPalette(next: BridgeAdaptivePalette?) {
        if (palette == next) return
        val previous = palette
        palette = next
        val currentBackground = panel.background
        if (next == null || previous == null || currentBackground == null ||
            !BridgeAdaptiveMenuDrawables.retint(context, "ds_menu_bg", currentBackground, next, previous)) {
            val relative = panel.isPaddingRelative
            val left = panel.paddingLeft; val top = panel.paddingTop
            val right = panel.paddingRight; val bottom = panel.paddingBottom
            val start = panel.paddingStart; val end = panel.paddingEnd
            panel.background = next?.let { BridgeAdaptiveMenuDrawables.themed(context, "ds_menu_bg", it) }
                ?: context.getDrawable(R.drawable.ds_menu_bg)
            if (panel.paddingLeft != left || panel.paddingTop != top || panel.paddingRight != right || panel.paddingBottom != bottom) {
                if (relative) panel.setPaddingRelative(start, top, end, bottom)
                else panel.setPadding(left, top, right, bottom)
            }
        }
        paintText(title, R.attr.tbColorDsInk)
        for (control in listOf(dismiss, auto)) {
            paintText(control, R.attr.tbColorDsInk)
            BridgeAdaptiveTopBottom.paintBackground(control, BridgeAdaptiveTopBottom.Background.STANDALONE, next)
        }
        edgeTab.background = edgeBackground()
        paintEdge()
        rowPaint.forEach { it() }
    }
    private fun edgeBackground(): android.graphics.drawable.StateListDrawable {
        val p = palette
        val normal = p?.button ?: themeColor(context, R.attr.tbColorDsControl)
        val selected = p?.selected ?: themeColor(context, R.attr.tbColorDsControlSelected)
        val focused = p?.focused ?: themeColor(context, R.attr.tbColorDsControlFocused)
        val line = p?.line ?: themeColor(context, R.attr.tbColorDsLine)
        val focus = p?.focusBorder ?: themeColor(context, R.attr.tbColorDsFocus)
        val hairline = context.resources.getDimensionPixelSize(R.dimen.ds_border_hairline)
        val focusWidth = context.resources.getDimensionPixelSize(R.dimen.ds_focus_outline)
        val r = dp(10).toFloat()
        fun shape(fill: Int, stroke: Int, width: Int) = android.graphics.drawable.GradientDrawable().apply {
            // Left outline is rounded; the right edge is attached flush to the page edge.
            cornerRadii = floatArrayOf(r, r, 0f, 0f, 0f, 0f, r, r)
            setColor(fill)
            setStroke(width, stroke)
        }
        return android.graphics.drawable.StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_focused), shape(focused, focus, focusWidth))
            addState(intArrayOf(android.R.attr.state_hovered), shape(focused, focus, focusWidth))
            addState(intArrayOf(android.R.attr.state_selected), shape(selected, line, hairline))
            addState(intArrayOf(android.R.attr.state_activated), shape(selected, line, hairline))
            addState(intArrayOf(), shape(normal, line, hairline))
        }
    }
    private fun paintEdge() {
        val tint = if (edgeTab.isSelected) color(R.attr.tbColorDsSelected) else color(R.attr.tbColorDsIcon)
        edge.setColorFilter(tint)
    }
    fun render(videos: List<PageVideo>) {
        if (items == videos) return
        items = videos
        rowsDirty = true
        // A closed drawer retains metadata only, not views or decoded bitmaps.
        // While visible, keep the current cards/focus stable until the next open.
        if (!opened && renderedItems.isNotEmpty()) {
            releaseRows()
            renderedItems = emptyList()
        }
    }
    private fun renderRows() {
        if (!rowsDirty) return
        rowsDirty = false
        val videos = items
        val focused = panel.findFocus()
        val previous = focused?.tag
        selectedOnDown = null
        renderedItems = videos
        releaseRows()
        title.text = "Filmy na stronie · " + videos.size
        for (video in videos) {
            val card = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                isFocusable = true
                isClickable = true
                tag = video.url
                background = focusBackground()
                bindRowControl(this)
                setPadding(dp(8), dp(8), dp(8), dp(8))
                val preview = android.widget.FrameLayout(context).apply {
                    bindRowRounded(this, R.attr.tbColorDsBgChrome)
                    clipToOutline = true
                }
                val bitmap = video.bridgePreview?.let { data ->
                    runCatching {
                        val bytes = android.util.Base64.decode(data.substringAfter(','), android.util.Base64.DEFAULT)
                        val bounds = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
                        android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
                        if (bounds.outWidth !in 1..192 || bounds.outHeight !in 1..108) null
                        else android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                    }.getOrNull()
                }
                if (bitmap == null) preview.addView(TextView(context).apply {
                    text = "Brak podglądu"
                    textSize = 12f
                    gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
                    setPadding(dp(8), dp(4), dp(8), dp(8))
                    bindRowText(this, R.attr.tbColorDsInkFaint)
                }, android.widget.FrameLayout.LayoutParams(-1, -1))
                if (bitmap != null) preview.addView(android.widget.ImageView(context).apply {
                    scaleType = android.widget.ImageView.ScaleType.CENTER_CROP
                    setImageBitmap(bitmap)
                }, android.widget.FrameLayout.LayoutParams(-1, -1))
                preview.addView(TextView(context).apply {
                    text = "▶"
                    textSize = 22f
                    gravity = Gravity.CENTER
                    bindRowText(this, R.attr.tbColorDsInk)
                    bindRowRounded(this, R.attr.tbColorDsControl)
                }, android.widget.FrameLayout.LayoutParams(dp(44), dp(44), Gravity.CENTER))
                val resolution = if ((video.width ?: 0) > 0 && (video.height ?: 0) > 0)
                    "${video.width} × ${video.height}" else null
                if (resolution != null) preview.addView(TextView(context).apply {
                    text = resolution
                    textSize = 12f
                    bindRowText(this, R.attr.tbColorDsInk)
                    bindRowRounded(this, R.attr.tbColorDsControl)
                    setPadding(dp(6), dp(3), dp(6), dp(3))
                }, android.widget.FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM or Gravity.END).apply {
                    setMargins(dp(4), dp(4), dp(6), dp(6))
                })
                addView(preview, LinearLayout.LayoutParams(-1, dp(110)))
                addView(TextView(context).apply {
                    text = ExternalVideoPlayer.title(video)
                    bindRowText(this, R.attr.tbColorDsInk)
                    setTypeface(typeface, android.graphics.Typeface.BOLD)
                    textSize = 15f
                    maxLines = 2
                    ellipsize = android.text.TextUtils.TruncateAt.END
                    setPadding(dp(4), dp(8), dp(4), dp(2))
                })
                addView(TextView(context).apply {
                    text = if (video.bridgeDrawerVideo == true && ((video.width ?: 0) <= 0 || (video.height ?: 0) <= 0))
                        "Wykryty · metadane niewczytane"
                    else PageVideoRowText.caption(video)
                    bindRowText(this, R.attr.tbColorDsInkFaint)
                    textSize = 12f
                    maxLines = 2
                    ellipsize = android.text.TextUtils.TruncateAt.END
                    setPadding(dp(4), 0, dp(4), dp(4))
                })
                setOnClickListener { if (interactive) items.firstOrNull { it.url == video.url }?.let(play) }
            }
            rows.addView(card, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(10) })
        }
        if (interactive) (when (focused) {
            dismiss -> dismiss
            auto -> auto
            else -> rows.findViewWithTag<View>(previous ?: "") ?: rows.getChildAt(0) ?: dismiss
        }).requestFocus()
    }
    fun setAuto(siteEnabled: Boolean) {
        val label = if (siteEnabled) "Auto witryny: wł." else "Auto witryny: wył."
        if (auto.text != label) auto.text = label
    }
    fun highlightOffer(highlight: Boolean) {
        if (edgeTab.isSelected != highlight) {
            edgeTab.isSelected = highlight
            paintEdge()
        }
    }
    fun edgeVisible(show: Boolean) {
        val v = if (show && !opened) View.VISIBLE else View.GONE
        if (edgeTab.visibility != v) edgeTab.visibility = v
        if (v != View.VISIBLE) edgeTab.isHovered = false
    }
    fun edgeHover(hovered: Boolean) {
        if (edgeTab.isHovered != hovered) edgeTab.isHovered = hovered
    }
    fun edgeRegion(): BridgeDrawerEdgeRegion? {
        if (!edgeTab.isShown || edgeTab.width <= 0 || edgeTab.height <= 0) return null
        val loc = IntArray(2)
        edgeTab.getLocationOnScreen(loc)
        // Tight approach bands; actual cursor travel is swept between frames.
        return BridgeDrawerEdgeRegion(loc[0].toFloat(), loc[1].toFloat(),
            edgeTab.width.toFloat(), edgeTab.height.toFloat(), dp(26).toFloat(), dp(16).toFloat(), dp(6).toFloat(), dp(14).toFloat())
    }
    fun atEdge(x: Float, y: Float): Boolean = edgeRegion()?.hit(x, y) == true
    // Automatic opening changes only the opacity of this native overlay; no WebView motion or focus transfer.
    fun showPassive() {
        if (opened || items.isEmpty()) return
        interactive = false
        panel.descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
        panel.isFocusable = false
        renderRows()
        opened = true
        panel.animate().cancel()
        panel.alpha = 0f
        panel.visibility = View.VISIBLE
        panel.animate().alpha(1f).setDuration(160L).start()
        edgeVisible(false)
    }
    // Auto, hover and explicit opening all transfer focus through this path.
    fun engage() {
        if (!opened) showPassive()
        if (!opened || interactive) return
        interactive = true
        edgeVisible(false)
        panel.descendantFocusability = ViewGroup.FOCUS_AFTER_DESCENDANTS
        renderRows()
        val first = rows.getChildAt(0) ?: dismiss
        if (!first.requestFocus()) panel.post {
            if (opened && interactive && panel.findFocus() == null)
                (rows.getChildAt(0) ?: dismiss).requestFocus()
        }
    }
    fun hide(animated: Boolean) {
        if (!opened) return
        opened = false
        interactive = false
        panel.descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
        selectedOnDown = null
        panel.animate().cancel()
        // Hide before releasing views; no empty animated panel or stale end callback.
        panel.visibility = View.GONE
        panel.alpha = 1f
        // Release all card views and decoded bitmaps as soon as the panel is hidden.
        releaseRows()
        renderedItems = emptyList()
        rowsDirty = true
    }
    fun key(event: android.view.KeyEvent): Boolean {
        val code = event.keyCode
        if (!interactive) {
            if (event.action == android.view.KeyEvent.ACTION_UP) return pressed.remove(code)
            return code in pressed
        }
        val down = android.view.KeyEvent.KEYCODE_DPAD_DOWN
        val up = android.view.KeyEvent.KEYCODE_DPAD_UP
        val center = android.view.KeyEvent.KEYCODE_DPAD_CENTER
        val enter = android.view.KeyEvent.KEYCODE_ENTER
        if (code !in listOf(down, up, center, enter, android.view.KeyEvent.KEYCODE_DPAD_LEFT,
                android.view.KeyEvent.KEYCODE_DPAD_RIGHT)) return false
        if (event.action == android.view.KeyEvent.ACTION_DOWN) {
            if (event.repeatCount == 0) {
                pressed.add(code)
                if (code == center || code == enter) selectedOnDown = panel.findFocus()
            }
            if (code == down || code == up) {
                selectedOnDown = null
                val all = listOf<View>(dismiss, auto) + (0 until rows.childCount).map { rows.getChildAt(it) }
                val i = all.indexOf(panel.findFocus())
                all[(i + if (code == down) 1 else -1).coerceIn(0, all.lastIndex)].requestFocus()
            }
        } else if (event.action == android.view.KeyEvent.ACTION_UP) {
            val wasPressed = pressed.remove(code)
            if (code == center || code == enter) {
                val selected = selectedOnDown
                selectedOnDown = null
                if (wasPressed && !event.isCanceled && selected != null &&
                    selected === panel.findFocus() && selected.isShown && selected.isEnabled) selected.performClick()
            }
        }
        return true
    }
}
