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

/** Additional list, independent of the original toolbar Videos panel. */
internal class BridgeVideoDrawer(
    private val root: RelativeLayout,
    private val play: (PageVideo) -> Unit, private val close: () -> Unit,
    private val toggle: () -> Unit, private val reopen: () -> Unit
) {
    private val context = root.context
    private fun dp(n: Int) = (n * context.resources.displayMetrics.density + .5f).toInt()
    companion object {
        fun themeColor(context: android.content.Context, attr: Int): Int {
            val values = context.obtainStyledAttributes(intArrayOf(attr))
            return try { values.getColor(0, android.graphics.Color.GRAY) } finally { values.recycle() }
        }
    }
    private fun color(attr: Int) = themeColor(context, attr)
    private fun rounded(fill: Int) = android.graphics.drawable.GradientDrawable().apply {
        setColor(fill)
        cornerRadius = context.resources.getDimension(R.dimen.ds_radius_control)
    }
    private fun focusBackground() = context.getDrawable(R.drawable.ds_icon_button_bg)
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
        setImageResource(R.drawable.ic_chevron_down)
        rotation = 90f
        scaleType = android.widget.ImageView.ScaleType.FIT_CENTER
        setColorFilter(color(R.attr.tbColorDsIcon))
    }
    private val edgeTab = android.widget.FrameLayout(context).apply {
        isFocusable = false
        isClickable = true
        background = context.getDrawable(R.drawable.ds_control_group_bg)
        contentDescription = "Otwórz listę filmów"
        addView(edge, android.widget.FrameLayout.LayoutParams(dp(16), dp(16), Gravity.CENTER))
        setOnClickListener { reopen() }
        elevation = dp(11).toFloat()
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
        root.addView(edgeTab, RelativeLayout.LayoutParams(dp(20), dp(56)).apply {
            addRule(RelativeLayout.ALIGN_PARENT_END)
            addRule(RelativeLayout.CENTER_VERTICAL)
        })
    }
    fun render(videos: List<PageVideo>) {
        if (items == videos) return
        items = videos
        rowsDirty = true
        // A closed drawer retains metadata only, not views or decoded bitmaps.
        // While visible, keep the current cards/focus stable until the next open.
        if (!opened && renderedItems.isNotEmpty()) {
            rows.removeAllViews()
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
        rows.removeAllViews()
        title.text = "Filmy na stronie · " + videos.size
        for (video in videos) {
            val card = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                isFocusable = true
                isClickable = true
                tag = video.url
                background = focusBackground()
                setPadding(dp(8), dp(8), dp(8), dp(8))
                val preview = android.widget.FrameLayout(context).apply {
                    background = rounded(color(R.attr.tbColorDsBgChrome))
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
                    setTextColor(color(R.attr.tbColorDsInkFaint))
                }, android.widget.FrameLayout.LayoutParams(-1, -1))
                if (bitmap != null) preview.addView(android.widget.ImageView(context).apply {
                    scaleType = android.widget.ImageView.ScaleType.CENTER_CROP
                    setImageBitmap(bitmap)
                }, android.widget.FrameLayout.LayoutParams(-1, -1))
                preview.addView(TextView(context).apply {
                    text = "▶"
                    textSize = 22f
                    gravity = Gravity.CENTER
                    setTextColor(color(R.attr.tbColorDsInk))
                    background = rounded(color(R.attr.tbColorDsControl))
                }, android.widget.FrameLayout.LayoutParams(dp(44), dp(44), Gravity.CENTER))
                val resolution = if ((video.width ?: 0) > 0 && (video.height ?: 0) > 0)
                    "${video.width} × ${video.height}" else null
                if (resolution != null) preview.addView(TextView(context).apply {
                    text = resolution
                    textSize = 12f
                    setTextColor(color(R.attr.tbColorDsInk))
                    background = rounded(color(R.attr.tbColorDsControl))
                    setPadding(dp(6), dp(3), dp(6), dp(3))
                }, android.widget.FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM or Gravity.END).apply {
                    setMargins(dp(4), dp(4), dp(6), dp(6))
                })
                addView(preview, LinearLayout.LayoutParams(-1, dp(110)))
                addView(TextView(context).apply {
                    text = ExternalVideoPlayer.title(video)
                    setTextColor(color(R.attr.tbColorDsInk))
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
                    setTextColor(color(R.attr.tbColorDsInkFaint))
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
        val tint = if (highlight) color(R.attr.tbColorDsSelected) else color(R.attr.tbColorDsIcon)
        if (edgeTab.isSelected != highlight) {
            edgeTab.isSelected = highlight
            edge.setColorFilter(tint)
        }
    }
    fun edgeVisible(show: Boolean) {
        val v = if (show && !opened) View.VISIBLE else View.GONE
        if (edgeTab.visibility != v) edgeTab.visibility = v
    }
    fun atEdge(x: Float, y: Float): Boolean {
        if (!edgeTab.isShown) return false
        val loc = IntArray(2)
        edgeTab.getLocationOnScreen(loc)
        return x >= loc[0] - dp(28) && x < loc[0] + edgeTab.width + dp(8) &&
            y >= loc[1] - dp(30) && y < loc[1] + edgeTab.height + dp(30)
    }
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
        rows.removeAllViews()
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
