package com.phlox.tvwebbrowser.activity.main

import android.content.Context
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.RelativeLayout
import android.widget.TextView
import com.phlox.tvwebbrowser.R

/** Only constructed while an actual incoming transfer is active; no icon, focus or polling. */
internal class BridgeTransferIndicator(private val parent: RelativeLayout, private val chrome: View) {
    private val context: Context get() = parent.context
    private fun dp(n: Int) = (n * context.resources.displayMetrics.density + .5f).toInt()
    private val frame = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.START
        isFocusable = false
        isClickable = false
        descendantFocusability = android.view.ViewGroup.FOCUS_BLOCK_DESCENDANTS
        elevation = dp(8).toFloat()
        setBackgroundResource(R.drawable.ds_control_group_bg)
        setPadding(dp(12), dp(8), dp(12), dp(8))
    }
    private val filename = TextView(context).apply {
        textSize = 13f; maxLines = 2; ellipsize = TextUtils.TruncateAt.END
        isFocusable = false
    }
    private val status = TextView(context).apply {
        textSize = 12f; maxLines = 2; isFocusable = false
        accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
    }
    private val bar = ProgressBar(context, null, android.R.attr.progressBarStyleHorizontal).apply {
        max = 100; isIndeterminate = false; isFocusable = false
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
    }
    init {
        frame.addView(filename, LinearLayout.LayoutParams(-1,-2))
        frame.addView(status, LinearLayout.LayoutParams(-1,-2))
        frame.addView(bar, LinearLayout.LayoutParams(-1,dp(6)).apply { topMargin = dp(5) })
        parent.addView(frame, params())
    }
    private fun params() = RelativeLayout.LayoutParams(dp(270),-2).apply {
        addRule(RelativeLayout.ALIGN_PARENT_END)
        if (chrome.id != View.NO_ID && chrome.parent === parent && chrome.visibility == View.VISIBLE)
            addRule(RelativeLayout.BELOW, chrome.id)
        else addRule(RelativeLayout.ALIGN_PARENT_TOP)
        topMargin = dp(12); marginEnd = dp(12)
    }
    fun position() { frame.layoutParams = params() }
    fun palette(value: BridgeAdaptivePalette?) {
        with(BridgeAdaptiveTopBottom) {
            paintBackground(frame, BridgeAdaptiveTopBottom.Background.GROUP, value)
            paintText(filename, value?.text, R.attr.tbColorDsInk)
            paintText(status, value?.secondary, R.attr.tbColorDsInkFaint)
            paintProgress(bar, value)
        }
    }
    fun render(value: BridgeTransferProgress.Snapshot) {
        val name = BridgeDisplayText.label(value.name)
        if (filename.text.toString() != name) filename.text = name
        val text = when(value.stage) {
            BridgeTransferProgress.Stage.RECEIVING -> context.getString(
                R.string.bridge_transfer_receiving, value.percent,
                android.text.format.Formatter.formatFileSize(context, value.written),
                android.text.format.Formatter.formatFileSize(context, value.total))
            BridgeTransferProgress.Stage.VERIFYING -> context.getString(R.string.bridge_transfer_verifying)
            BridgeTransferProgress.Stage.SAVING -> context.getString(R.string.bridge_transfer_saving)
        }
        if (status.text.toString() != text) status.text = text
        if (bar.progress != value.percent) bar.progress = value.percent
    }
    fun close() { parent.removeView(frame) }
}
