"""Synthetic-only anchors for actual upstream preview overlay. No production skips."""
ANCHORS = ['    private val displayThumbnailRunnable = object : Runnable {', '            uiHandler.removeCallbacks(displayThumbnailRunnable)\n            displayThumbnailRunnable.tabState = tab', '        applyBarLayout()\n        menuOverlayCapture?.cancel()', '    private fun showPreview(tab: BrowserTab?) {\n        when {', '            tab == null -> {\n                vb.llMiniaturePlaceholder.visibility = View.VISIBLE\n                vb.ivMiniatures.setImageResource(0)', '            tab == controller.currentTab.value -> {\n                vb.llMiniaturePlaceholder.visibility = View.INVISIBLE\n                vb.ivMiniatures.setImageResource(0)', '                vb.ivMiniatures.setImageResource(0)\n                lifecycleScope.launch {\n                    val thumbnail = controller.loadThumbnail(tab)\n                    if (tabByTitleIndex(vb.vTabs.current) == tab && vb.ivMiniatures.isVisible) {\n                        vb.ivMiniatures.setImageBitmap(thumbnail)\n                    }\n                }', '        vb.ivMiniatures.visibility = View.INVISIBLE\n        vb.ivMiniatures.setImageResource(0)\n        vb.flWebViewContainer.visibility = View.VISIBLE', '            is BrowserUiEvent.TabUpdated -> vb.vTabs.onTabUpdated(event.tab)']
def augment(root):
    path=root/'app/src/main/java/com/phlox/tvwebbrowser/activity/main/TvShell.kt'
    with path.open('a') as out:
        for anchor in ANCHORS:
            if anchor not in path.read_text():
                out.write('\n'+anchor)

def verify(root):
    base=root/'app/src/main/java/com/phlox/tvwebbrowser/activity/main'
    shell=(base/'TvShell.kt').read_text()
    chrome=(base/'BridgeAdaptiveChrome.kt').read_text()
    assert 'bridgePreviewRequest.isCurrent(ticket)' in shell
    assert 'bridgeDisplayedPreviewBitmap' in shell
    assert 'bridgeSnapshotAdaptiveRgb' in chrome
    assert 'bridgeRecordAdaptiveSample' in chrome

    assert 'bridgeAdaptiveChrome.awaitPreview(tab)' in shell
    assert 'if (tab.compatibleThumbnail() == null) bridgeAdaptiveChrome.clearPreview()' not in shell
    assert 'tab.compatibleThumbnail() == null && tab.thumbnailHash == null' in chrome
    assert 'applyResult(presentation.missing(tab))' in chrome
    assert 'bridgeAdaptiveChrome.showMissingPreview(tab)' in shell
    assert 'if (switchedTab) applyResult(presentation.active(BridgeAdaptivePageState.Result(null,"manual")))' in chrome
    assert 'cachedCommitted(selected) ?: BridgeAdaptivePageState.Result(null,"manual")' in chrome
    assert 'else presentation.await(tab)' in chrome
