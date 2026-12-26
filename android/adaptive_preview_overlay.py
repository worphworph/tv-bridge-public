"""Race-safe miniature rendering and cached adaptive palette presentation."""
def apply(root, here):
    app = root/'app/src/main/java/com/phlox/tvwebbrowser'
    common = root/'app/common/src/main/java/com/phlox/tvwebbrowser'
    tests = root/'app/src/test/java/com/phlox/tvwebbrowser'
    def edit(path, pairs):
        text = path.read_text()
        for old, new in pairs:
            if text.count(old) != 1:
                raise RuntimeError(f"{path}: unique anchor {old[:100]!r} x{text.count(old)}")
            text = text.replace(old,new,1)
        path.write_text(text)
    edit(app/'activity/main/TvShell.kt', [
        ('''    private val displayThumbnailRunnable = object : Runnable {''',
         '''    private val bridgePreviewRequest = BridgeThumbnailPreviewRequest<BrowserTab>()
    private var bridgePreviewJob: Job? = null
    private var bridgeDisplayedPreviewTab: BrowserTab? = null
    private var bridgeDisplayedPreviewBitmap: android.graphics.Bitmap? = null

    private fun clearBridgeDisplayedPreview() {
        if (bridgeDisplayedPreviewBitmap != null) vb.ivMiniatures.setImageResource(0)
        bridgeDisplayedPreviewTab = null
        bridgeDisplayedPreviewBitmap = null
    }

    private fun cancelBridgePreviewLoad() {
        bridgePreviewRequest.invalidate()
        bridgePreviewJob?.cancel()
        bridgePreviewJob = null
    }

    private val displayThumbnailRunnable = object : Runnable {'''),
        ('''            uiHandler.removeCallbacks(displayThumbnailRunnable)
            displayThumbnailRunnable.tabState = tab''',
         '''            cancelBridgePreviewLoad()
            uiHandler.removeCallbacks(displayThumbnailRunnable)
            displayThumbnailRunnable.tabState = tab'''),
        ('''        applyBarLayout()
        menuOverlayCapture?.cancel()''',
         '''        applyBarLayout()
        cancelBridgePreviewLoad()
        bridgeAdaptiveChrome.clearPreview()
        menuOverlayCapture?.cancel()'''),
        ('''    private fun showPreview(tab: BrowserTab?) {
        when {''',
         '''    private fun showPreview(tab: BrowserTab?) {
        cancelBridgePreviewLoad()
        when {'''),
        ('''            tab == null -> {
                vb.llMiniaturePlaceholder.visibility = View.VISIBLE
                vb.ivMiniatures.setImageResource(0)''',
         '''            tab == null -> {
                bridgeAdaptiveChrome.clearPreview()
                vb.llMiniaturePlaceholder.visibility = View.VISIBLE
                clearBridgeDisplayedPreview()'''),
        ('''            tab == controller.currentTab.value -> {
                vb.llMiniaturePlaceholder.visibility = View.INVISIBLE
                vb.ivMiniatures.setImageResource(0)''',
         '''            tab == controller.currentTab.value -> {
                bridgeAdaptiveChrome.clearPreview()
                vb.llMiniaturePlaceholder.visibility = View.INVISIBLE
                clearBridgeDisplayedPreview()'''),
        ('''                vb.ivMiniatures.setImageResource(0)
                lifecycleScope.launch {
                    val thumbnail = controller.loadThumbnail(tab)
                    if (tabByTitleIndex(vb.vTabs.current) == tab && vb.ivMiniatures.isVisible) {
                        vb.ivMiniatures.setImageBitmap(thumbnail)
                    }
                }''',
         '''                if (bridgeDisplayedPreviewTab !== tab) {
                    clearBridgeDisplayedPreview()
                    // Retain palette until exact matching pixels and RGB arrive.
                    bridgeAdaptiveChrome.awaitPreview(tab)
                }
                val ticket = bridgePreviewRequest.begin(tab)
                bridgePreviewJob = lifecycleScope.launch {
                    val thumbnail = controller.loadThumbnail(tab)
                    if (bridgePreviewRequest.isCurrent(ticket) &&
                        vb.rlActionBar.isVisible && !menuOverlayClosing && menuOverlayCapture == null &&
                        tab in controller.tabsStates && tabByTitleIndex(vb.vTabs.current) === tab &&
                        controller.currentTab.value !== tab && vb.ivMiniatures.isVisible) {
                        if (thumbnail != null && !thumbnail.isRecycled) {
                            if (bridgeDisplayedPreviewBitmap !== thumbnail) vb.ivMiniatures.setImageBitmap(thumbnail)
                            bridgeDisplayedPreviewTab = tab
                            bridgeDisplayedPreviewBitmap = thumbnail
                            // Publish cached colour together with the matching miniature.
                            bridgeAdaptiveChrome.showPreview(tab, thumbnail)
                        } else if (bridgeDisplayedPreviewTab !== tab) {
                            bridgeAdaptiveChrome.showMissingPreview(tab)
                        } // keep last-good thumbnail and its palette on a same-tab failure
                    }
                }'''),
        ('''        menuOverlayClosing = true
        bridgeHidePageTools()
        uiHandler.removeCallbacks(displayThumbnailRunnable)''',
         '''        menuOverlayClosing = true
        bridgeHidePageTools()
        cancelBridgePreviewLoad()
        bridgeAdaptiveChrome.clearPreview()
        uiHandler.removeCallbacks(displayThumbnailRunnable)'''),
        ('''        vb.ivMiniatures.visibility = View.INVISIBLE
        vb.ivMiniatures.setImageResource(0)
        vb.flWebViewContainer.visibility = View.VISIBLE''',
         '''        vb.ivMiniatures.visibility = View.INVISIBLE
        clearBridgeDisplayedPreview()
        vb.flWebViewContainer.visibility = View.VISIBLE'''),
        ('''            is BrowserUiEvent.TabUpdated -> vb.vTabs.onTabUpdated(event.tab)''',
         '''            is BrowserUiEvent.TabUpdated -> vb.vTabs.onTabUpdated(event.tab)
            is BrowserUiEvent.ThumbnailUpdated -> {
                if (bridgePreviewRequest.isShowing(event.tab) && event.tab !== controller.currentTab.value)
                    displayThumbnail(event.tab)
            }'''),
    ])
