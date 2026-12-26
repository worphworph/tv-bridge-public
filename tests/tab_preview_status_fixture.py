"""No new upstream anchors: existing v52 adaptive preview fixtures supply all."""
def augment(root):
    pass

def verify(root):
    pkg=root/'app/src/main/java/com/phlox/tvwebbrowser/activity/main'
    shell=(pkg/'TvShell.kt').read_text()
    status=(pkg/'BridgeTabPreviewStatus.kt').read_text()
    assert 'private var bridgeStatusTab: BrowserTab? = null' in shell
    assert 'displayed, tab.isWebEngineCreated)' in shell
    assert 'bridgeDisplayedPreviewTab === tab' in shell
    assert 'bridgeAdaptiveChrome.showPreview(tab, thumbnail)\n                            updateBridgePreviewStatus(tab)' in shell
    assert 'hideBridgePreviewStatus()\n        cancelBridgePreviewLoad()' in shell
    assert 'isFocusable = false' in shell and 'R.string.bridge_tab_status_live' in shell
    assert 'paintBridgePreviewStatusPalette(it, bridgeTopBottomPalette)' in shell
    assert 'bridgePreviewStatusView?.let { paintBridgePreviewStatusPalette(it, palette) }' in shell
    assert 'paintBackground(label, BridgeAdaptiveTopBottom.Background.HINT, palette)' in shell
    assert 'paintText(label, palette?.text, R.attr.tbColorDsInk)' in shell
    assert 'displayedImage -> PREVIEW' in status
    assert '!engineCreated -> NOT_LOADED' in status
    for variant in ('values','values-pl'):
        assert (root/'app/src/main/res'/variant/'bridge_preview_status.xml').exists()
