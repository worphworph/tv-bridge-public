"""v53: discreet non-focusable indicator of the actual tab preview state."""
def apply(root, here):
    pkg=root/'app/src/main/java/com/phlox/tvwebbrowser/activity/main'
    shell=pkg/'TvShell.kt'
    text=shell.read_text()
    def replace(old,new):
        nonlocal text
        if text.count(old)!=1: raise SystemExit(f'preview status: source anchor not unique {old[:100]!r}')
        text=text.replace(old,new,1)
    (pkg/'BridgeTabPreviewStatus.kt').write_bytes((here/'BridgeTabPreviewStatus.kt').read_bytes())
    test=root/'app/src/test/java/com/phlox/tvwebbrowser/activity/main/BridgeTabPreviewStatusTest.kt'
    test.parent.mkdir(parents=True,exist_ok=True)
    test.write_bytes((here/'BridgeTabPreviewStatusTest.kt').read_bytes())
    for variant,suffix in [('values',''),('values-pl','_pl')]:
        path=root/'app/src/main/res'/variant/'bridge_preview_status.xml'
        path.parent.mkdir(parents=True,exist_ok=True)
        path.write_bytes((here/('bridge_preview_status'+suffix+'.xml')).read_bytes())

    replace('    private val bridgePreviewRequest = BridgeThumbnailPreviewRequest<BrowserTab>()',
        '''    // One label in the preview plane, outside the tabs themselves. It is
    // deliberately non-focusable, and never participates in palette sampling.
    private var bridgeStatusTab: BrowserTab? = null
    private var bridgePreviewStatusView: android.widget.TextView? = null
    private var bridgeShownPreviewStatus: BridgeTabPreviewStatus? = null

    private fun hideBridgePreviewStatus() {
        bridgeStatusTab = null
        bridgeShownPreviewStatus = null
        bridgePreviewStatusView?.visibility = View.GONE
    }

    private fun updateBridgePreviewStatus(tab: BrowserTab?) {
        if (tab == null || tab !in controller.tabsStates || !vb.rlActionBar.isVisible ||
            menuOverlayClosing || menuOverlayCapture != null) {
            hideBridgePreviewStatus()
            return
        }
        val displayed = bridgeDisplayedPreviewTab === tab &&
            bridgeDisplayedPreviewBitmap?.isRecycled == false
        val status = BridgeTabPreviewStatus.of(tab === controller.currentTab.value, tab.loading,
            displayed, tab.isWebEngineCreated)
        val label = bridgePreviewStatusView ?: android.widget.TextView(activity).apply {
            val density = resources.displayMetrics.density
            isFocusable = false
            isFocusableInTouchMode = false
            isClickable = false
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            textSize = 12f
            maxLines = 1
            setTextColor(BridgeVideoDrawer.themeColor(activity, R.attr.tbColorDsInk))
            background = activity.getDrawable(R.drawable.ds_hint_bg)
            setPadding((10*density).toInt(), (5*density).toInt(), (10*density).toInt(), (5*density).toInt())
            elevation = 6*density
            visibility = View.GONE
            val params = android.widget.RelativeLayout.LayoutParams(-2,-2).apply {
                addRule(android.widget.RelativeLayout.ALIGN_PARENT_END)
                // Existing page toolbar is created before showPreview; do not
                // create or focus any toolbar or WebEngine for this indicator.
                val toolsId = bridgePageToolsView?.id ?: View.NO_ID
                if (toolsId != View.NO_ID) addRule(android.widget.RelativeLayout.ABOVE, toolsId)
                else addRule(android.widget.RelativeLayout.ALIGN_PARENT_BOTTOM)
                marginEnd = (16*density).toInt()
                bottomMargin = (8*density).toInt()
            }
            vb.rlRoot.addView(this, params)
        }.also {
            bridgePreviewStatusView = it
            paintBridgePreviewStatusPalette(it, bridgeTopBottomPalette)
        }
        if (status != bridgeShownPreviewStatus) {
            label.setText(when (status) {
                BridgeTabPreviewStatus.LIVE -> R.string.bridge_tab_status_live
                BridgeTabPreviewStatus.LOADING -> R.string.bridge_tab_status_loading
                BridgeTabPreviewStatus.PREVIEW -> R.string.bridge_tab_status_preview
                BridgeTabPreviewStatus.NOT_LOADED -> R.string.bridge_tab_status_not_loaded
                BridgeTabPreviewStatus.UNAVAILABLE -> R.string.bridge_tab_status_unavailable
            })
            bridgeShownPreviewStatus = status
        }
        if (label.visibility != View.VISIBLE) label.visibility = View.VISIBLE
    }

    private val bridgePreviewRequest = BridgeThumbnailPreviewRequest<BrowserTab>()''')
    replace('    private fun showPreview(tab: BrowserTab?) {\n        cancelBridgePreviewLoad()',
        '''    private fun showPreview(tab: BrowserTab?) {
        cancelBridgePreviewLoad()
        bridgeStatusTab = tab
        updateBridgePreviewStatus(tab)''')
    # Existing generation/identity checks guard this async branch. Never say
    # preview until its matching image has actually been installed.
    replace('                            bridgeAdaptiveChrome.showPreview(tab, thumbnail)',
        '''                            bridgeAdaptiveChrome.showPreview(tab, thumbnail)
                            updateBridgePreviewStatus(tab)''')
    # Existing active-tab state flow, not a new observer, timer or poll.
    replace('        bridgeAdaptiveChrome.onState(state)\n',
        '''        bridgeAdaptiveChrome.onState(state)
        bridgeStatusTab?.takeIf { it === controller.currentTab.value }?.let(::updateBridgePreviewStatus)
''')
    # Hide immediately before a real screen thumbnail is captured or the menu
    # starts closing, so this UI label can never be baked into a saved image.
    replace('        applyBarLayout()\n        cancelBridgePreviewLoad()\n        bridgeAdaptiveChrome.clearPreview()',
        '''        applyBarLayout()
        hideBridgePreviewStatus()
        cancelBridgePreviewLoad()
        bridgeAdaptiveChrome.clearPreview()''')
    replace('        bridgeHidePageTools()\n        cancelBridgePreviewLoad()',
        '''        bridgeHidePageTools()
        hideBridgePreviewStatus()
        cancelBridgePreviewLoad()''')
    # Bind the label to the existing adaptive callback, including palette-off.
    # Creation uses the current palette even when no new callback is emitted.
    replace('    private fun applyBridgeTopBottomPalette(palette: BridgeAdaptivePalette?) {',
        '''    private fun paintBridgePreviewStatusPalette(label: android.widget.TextView, palette: BridgeAdaptivePalette?) {
        BridgeAdaptiveTopBottom.paintBackground(label, BridgeAdaptiveTopBottom.Background.HINT, palette)
        BridgeAdaptiveTopBottom.paintText(label, palette?.text, R.attr.tbColorDsInk)
    }

    private fun applyBridgeTopBottomPalette(palette: BridgeAdaptivePalette?) {''')
    replace('        vb.vTabs.setBridgeAdaptivePalette(palette)\n',
        '''        vb.vTabs.setBridgeAdaptivePalette(palette)
        bridgePreviewStatusView?.let { paintBridgePreviewStatusPalette(it, palette) }
''')
    shell.write_text(text)
