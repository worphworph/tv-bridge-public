"""Pinned TV Bro fullscreen UI overlay, adapted from Sofa's behavior; no Sofa source copied."""
PATCHES = {
  "VideoModeController.kt": [
    [
      "val upHint: String? = null)",
      "val upHint: String? = null, val bridgeSelection: Int? = null)"
    ],
    [
      "    private var cursorRequested = false",
      "    private var cursorRequested = false\n\n    // Sofa-style TV bar: logical selection, not Android focus transfer into a WebView.\n    var bridgeSofaControls = false\n    private var bridgeSelection = 1\n    private var bridgeBarVisible = false\n    private var bridgeDismissed = false\n\n    fun bridgeDismissBar(): Boolean {\n        if (!bridgeSofaControls || !isActive || !bridgeBarVisible) return false\n        endSeek(apply = true)\n        osdUntil = 0L\n        seekShownUntil = 0L\n        seekTarget = null\n        bridgeDismissed = true\n        renderOsd()\n        return true\n    }\n\n    private fun bridgeShowBar(selection: Int = 1) {\n        bridgeSelection = selection\n        bridgeDismissed = false\n        showOsd(5000L)\n    }\n\n    private fun bridgeBarKey(event: KeyEvent, media: MediaState): Boolean {\n        val code = event.keyCode\n        if (code !in VIDEO_KEYS) return false\n        if (event.action != KeyEvent.ACTION_DOWN) return true\n        swallowedKeys.add(code)\n        val left = code == KeyEvent.KEYCODE_DPAD_LEFT\n        val right = code == KeyEvent.KEYCODE_DPAD_RIGHT\n        val up = code == KeyEvent.KEYCODE_DPAD_UP\n        val down = code == KeyEvent.KEYCODE_DPAD_DOWN\n        if (left || right) {\n            if (!bridgeBarVisible || bridgeSelection == -1 || seekKey == code) {\n                if (!bridgeBarVisible) bridgeShowBar(-1)\n                onSeekKeyDown(event, media)\n            } else if (event.repeatCount == 0) {\n                val available = listOf(0, 1, 2) + listOfNotNull(3.takeIf { upHint != null }, 4.takeIf { hint != null })\n                val current = available.indexOf(bridgeSelection).coerceAtLeast(0)\n                bridgeSelection = available[(current + if (left) -1 else 1).coerceIn(0, available.lastIndex)]\n                bridgeShowBar(bridgeSelection)\n            }\n        } else if (event.repeatCount == 0) {\n            endSeek(apply = true)\n            if (up || down) {\n                if (!bridgeBarVisible) bridgeShowBar()\n                else bridgeShowBar(if (up) -1 else if (bridgeSelection == -1) 1 else bridgeSelection)\n            } else if (!bridgeBarVisible) {\n                bridgeShowBar()\n            } else {\n                when (bridgeSelection) {\n                    -1 -> bridgeShowBar()\n                    0, 2 -> {\n                        val delta = if (bridgeSelection == 0) -STEP else STEP\n                        if (media.duration != null) host.seekTo(media.clamp(media.positionAt(SystemClock.elapsedRealtime()) + delta))\n                        else host.seekBy(delta)\n                        bridgeShowBar(bridgeSelection)\n                    }\n                    1 -> { host.togglePlayback(); bridgeShowBar(1) }\n                    3, 4 -> {\n                        val settings = bridgeSelection == 4\n                        bridgeDismissBar()\n                        if (!host.onUpDown(settings)) {\n                            cursorRequested = true\n                            update()\n                        }\n                    }\n                }\n            }\n        }\n        return true\n    }"
    ],
    [
      "            cursorRequested = false\n            update()\n        }\n    }\n\n    // the seek in progress",
      "            if (bridgeDismissBar()) return\n            cursorRequested = false\n            update()\n        }\n    }\n\n    // the seek in progress"
    ],
    [
      "        this.fullscreen = fullscreen\n        cursorRequested = false",
      "        this.fullscreen = fullscreen\n        bridgeDismissed = false\n        bridgeSelection = 1\n        bridgeBarVisible = false\n        cursorRequested = false"
    ],
    [
      "        if (event.action != KeyEvent.ACTION_DOWN) return isVideoKey(keyCode)",
      "        if (bridgeSofaControls) return bridgeBarKey(event, media)\n        if (event.action != KeyEvent.ACTION_DOWN) return isVideoKey(keyCode)"
    ],
    [
      "        osdUntil = max(osdUntil, SystemClock.elapsedRealtime() + duration)",
      "        bridgeDismissed = false\n        val visibleMs = if (bridgeSofaControls) 5000L else duration\n        osdUntil = max(osdUntil, SystemClock.elapsedRealtime() + visibleMs)"
    ],
    [
      "                showOsd(if (hint != null) HINT_SHOWN_MS else OSD_SHOWN_MS)",
      "                bridgeSelection = 1\n                showOsd(if (hint != null) HINT_SHOWN_MS else OSD_SHOWN_MS)"
    ],
    [
      "        if (!isActive || media == null) {\n            host.renderOsd(null)",
      "        if (!isActive || media == null) {\n            bridgeBarVisible = false\n            if (bridgeSofaControls) backCallback.isEnabled = fullscreen && cursorRequested && !suspended\n            host.renderOsd(null)"
    ],
    [
      "        if (media.playing && target == null && now >= osdUntil) {\n            host.renderOsd(null)",
      "        if ((bridgeSofaControls && (bridgeDismissed || (target == null && now >= osdUntil))) ||\n            (!bridgeSofaControls && media.playing && target == null && now >= osdUntil)) {\n            bridgeBarVisible = false\n            if (bridgeSofaControls) backCallback.isEnabled = false\n            host.renderOsd(null)"
    ],
    [
      "        host.renderOsd(Osd(media, target, target?.let { it - seekStart }, hint, upHint))",
      "        bridgeBarVisible = bridgeSofaControls\n        if (bridgeSofaControls) backCallback.isEnabled = true\n        host.renderOsd(Osd(media, target, target?.let { it - seekStart }, hint, upHint,\n            if (bridgeSofaControls) bridgeSelection else null))"
    ]
  ],
  "view/VideoOsdView.kt": [
    [
      "    private val tick = object : Runnable {",
      "    private val bridgeControls = android.widget.LinearLayout(context).apply {\n        orientation = android.widget.LinearLayout.HORIZONTAL\n        gravity = android.view.Gravity.CENTER_VERTICAL\n        visibility = View.GONE\n    }\n    private val bridgeButtons = listOf(\"−10 s\", \"▶\", \"+10 s\", \"Kursor\", \"Opcje\").map { label ->\n        android.widget.TextView(context).apply {\n            text = label\n            textSize = 15f\n            gravity = android.view.Gravity.CENTER\n            val density = resources.displayMetrics.density\n            setPadding((16*density).toInt(), (8*density).toInt(), (16*density).toInt(), (8*density).toInt())\n            isFocusable = false\n            isClickable = false\n            setTextColor(android.graphics.Color.WHITE)\n        }.also { bridgeControls.addView(it, android.widget.LinearLayout.LayoutParams(0,\n            ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = 8 }) }\n    }\n\n    private var bridgeLastSelection: Int? = null\n    private var bridgeLastActive = false\n    private val bridgeGradient = android.graphics.drawable.GradientDrawable(\n        android.graphics.drawable.GradientDrawable.Orientation.TOP_BOTTOM,\n        intArrayOf(android.graphics.Color.TRANSPARENT, 0xCC000000.toInt()))\n\n    private fun bridgeControlStyle(selected: Boolean) =\n        android.graphics.drawable.GradientDrawable().apply {\n            cornerRadius = 8f * resources.displayMetrics.density\n            setColor(if (selected) android.graphics.Color.WHITE else 0x44333333)\n        }\n\n    private val tick = object : Runnable {"
    ],
    [
      "        vb.tvCaption.isVisible = false\n    }",
      "        vb.tvCaption.isVisible = false\n        vb.llContent.addView(bridgeControls, vb.llContent.childCount - 1)\n    }"
    ],
    [
      "        val duration = media.duration\n        vb.llHint.isVisible = osd.hint != null || osd.upHint != null",
      "        val duration = media.duration\n        val selected = osd.bridgeSelection\n        bridgeControls.isVisible = selected != null\n        if (bridgeLastActive != (selected != null)) {\n            bridgeLastActive = selected != null\n            if (bridgeLastActive) background = bridgeGradient else setBackgroundResource(R.drawable.ds_video_scrim)\n        }\n        vb.ivState.isVisible = selected == null\n        if (selected != null) {\n            bridgeButtons[1].text = if (media.playing) \"Ⅱ\" else \"▶\"\n            bridgeButtons[3].text = osd.upHint ?: \"Kursor\"\n            bridgeButtons[4].text = osd.hint ?: \"Opcje\"\n            bridgeButtons[3].isVisible = osd.upHint != null\n            bridgeButtons[4].isVisible = osd.hint != null\n            if (bridgeLastSelection != selected) {\n                bridgeButtons.forEachIndexed { i, button ->\n                    val focused = i == selected\n                    button.background = bridgeControlStyle(focused)\n                    button.setTextColor(if (focused) android.graphics.Color.BLACK else android.graphics.Color.WHITE)\n                }\n            }\n            vb.vProgress.alpha = if (selected == -1) 1f else 0.8f\n        } else vb.vProgress.alpha = 1f\n        bridgeLastSelection = selected\n        vb.llHint.isVisible = selected == null && (osd.hint != null || osd.upHint != null)"
    ]
  ],
  "view/PlayerScreenView.kt": [
    [
      "if (vb.vPanel.isOpen) vb.vPanel.back() else close(Exit.BACK)",
      "if (vb.vPanel.isOpen) vb.vPanel.back() else if (vb.flError.isVisible || !keys.bridgeDismissBar()) close(Exit.BACK)"
    ],
    [
      "    }).apply { hint = context.getString(R.string.player_menu_hint) }",
      "    }).apply { bridgeSofaControls = true; hint = context.getString(R.string.player_menu_hint) }"
    ]
  ]
}
def prepare(pkg, replace):
    result = []
    for rel, changes in PATCHES.items():
        path = pkg / rel
        content = path.read_text()
        for old, new in changes:
            content = replace(content, old, new)
        result.append((path, content))
    return result
