"""Event-driven TV transfer indicator; existing file receive lane owns all progress."""
def once(s,a,b):
    if s.count(a)!=1: raise ValueError("transfer indicator anchor missing/ambiguous: "+a[:100])
    return s.replace(a,b)

def shell(s):
    s=once(s,'    private var bridgeTopBottomPalette: BridgeAdaptivePalette? = null','''    private var bridgeTransferIndicator: BridgeTransferIndicator? = null
    private fun bridgeRenderTransfer(value: BridgeTransferProgress.Snapshot?) {
        if (value == null || policy.kids || controller.currentTab.value?.incognito != false ||
            !activity.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
            bridgeTransferIndicator?.close()
            bridgeTransferIndicator = null
            return
        }
        val indicator = bridgeTransferIndicator ?: BridgeTransferIndicator(vb.rlRoot, vb.rlActionBar).also {
            bridgeTransferIndicator = it
            it.palette(bridgeTopBottomPalette)
        }
        indicator.render(value)
    }

    private var bridgeTopBottomPalette: BridgeAdaptivePalette? = null''')
    s=once(s,'        bridgeTopBottomPalette = palette\n        vb.vActionBar.setBridgeAdaptivePalette(palette)','''        bridgeTopBottomPalette = palette
        bridgeTransferIndicator?.palette(palette)
        vb.vActionBar.setBridgeAdaptivePalette(palette)''')
    s=once(s,'            override fun onPause(owner: LifecycleOwner) {\n                NotificationView.dismiss(vb.rlRoot)','''            override fun onPause(owner: LifecycleOwner) {
                bridgeRenderTransfer(null)
                NotificationView.dismiss(vb.rlRoot)''')
    s=once(s,'            override fun onResume(owner: LifecycleOwner) {\n                vb.vPlayerScreen.onResume()','''            override fun onResume(owner: LifecycleOwner) {
                bridgeRenderTransfer(BridgeTransferUi.progress.state.value)
                vb.vPlayerScreen.onResume()''')
    s=once(s,'            override fun onDestroy(owner: LifecycleOwner) {\n                NotificationView.dismiss(vb.rlRoot)','''            override fun onDestroy(owner: LifecycleOwner) {
                bridgeRenderTransfer(null)
                NotificationView.dismiss(vb.rlRoot)''')
    s=once(s,'        lifecycleScope.launch { downloadsModel.events.collect(::onDownloadEvent) }','''        lifecycleScope.launch { downloadsModel.events.collect(::onDownloadEvent) }
        lifecycleScope.launch { BridgeTransferUi.progress.state.collect(::bridgeRenderTransfer) }''')
    s=once(s,'        bridgeRenderedState = state','''        bridgeRenderedState = state
        if (state.tabIdentity != old?.tabIdentity)
            bridgeRenderTransfer(BridgeTransferUi.progress.state.value)''')
    s=once(s,'        vb.rlActionBar.visibility = View.VISIBLE\n        vb.rlActionBar.translationY','''        vb.rlActionBar.visibility = View.VISIBLE
        bridgeTransferIndicator?.position()
        vb.rlActionBar.translationY''')
    return once(s,'                    vb.rlActionBar.visibility = View.INVISIBLE','''                    vb.rlActionBar.visibility = View.INVISIBLE
                    bridgeTransferIndicator?.position()''')

def apply(root, here):
    src=root/'app/src/main/java/com/phlox/tvwebbrowser/activity/main'
    path=src/'TvShell.kt'
    path.write_text(shell(path.read_text()))
    for name in ('BridgeTransferUi.kt','BridgeTransferIndicator.kt'):
        (src/name).write_bytes((here/name).read_bytes())
    for locale,suffix in [('values',''),('values-pl','_pl')]:
        (root/'app/src/main/res'/locale/'bridge_transfer_progress.xml').write_bytes(
            (here/('bridge_transfer_progress'+suffix+'.xml')).read_bytes())
    test=root/'app/src/test/java/com/phlox/tvwebbrowser/activity/main'
    (test/'BridgeTransferProgressTest.kt').write_bytes((here/'BridgeTransferProgressTest.kt').read_bytes())
