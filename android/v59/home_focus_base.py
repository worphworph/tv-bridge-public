from pathlib import Path
import sys,shutil
root=Path(sys.argv[1]).resolve(); here=Path(__file__).resolve().parent
base='app/src/main/java/com/phlox/tvwebbrowser/'
def change(path,pairs):
    p=root/path;s=p.read_text()
    for a,b in pairs:
        assert s.count(a)==1,(path,a,s.count(a))
        s=s.replace(a,b)
    p.write_text(s)
shutil.copyfile(here/'BridgeHomeCursorGate.kt',root/(base+'activity/main/BridgeHomeCursorGate.kt'))
change(base+'webengine/webview/WebViewEx.kt',[
('    val generatedLogicalUrl: String? get() = generatedAsset?.logicalUrl','''    val generatedLogicalUrl: String? get() = generatedAsset?.logicalUrl
    internal fun isCurrentGeneratedDocument(expected: String): Boolean =
        generatedAsset?.let { it.logicalUrl == expected && it.isDocumentUrl(url) } == true''')
])
change(base+'activity/main/TvShell.kt',[
('    private var tabForSearchBarCursor: BrowserTab? = null','''    private var tabForSearchBarCursor: BrowserTab? = null
    private val bridgeHomeCursorGate = BridgeHomeCursorGate<BrowserTab>()

    private fun bridgeObserveHomeCursor() {
        val tab = controller.currentTab.value
        val url = tab?.url
        bridgeHomeCursorGate.observe(tab,url) {
            if (tab == null || url == null || tab.incognito || policy.kids ||
                BridgeEngineSelection.active != BridgeEngineSelection.CHROMIUM) false
            else com.phlox.tvwebbrowser.BridgeGeneratedPreview.isUrl(url) &&
                settingsModel.homePageMode == Config.HomePageMode.HOME_PAGE &&
                com.phlox.tvwebbrowser.BridgeGeneratedPreview.homeUrl(activity) == url
        }
    }

    private fun bridgePlaceHomeCursor() {
        if (!bridgeHomeCursorGate.waiting()) return
        val tab = controller.currentTab.value ?: return
        if (tab.incognito || policy.kids || tab.loading || !tab.isWebEngineCreated ||
            tab.pageUrl != tab.url || tab.bridgeAdaptiveCommittedEpoch < 0 ||
            tab.bridgeAdaptiveCommittedEpoch != tab.bridgeAdaptiveDocumentEpoch ||
            isPageCovered() || bridgeDrawer?.opened == true || !activity.hasWindowFocus() ||
            cursorModes.directNavigation || cursorModes.grab) return
        val engine = tab.webEngine as? com.phlox.tvwebbrowser.webengine.webview.WebViewWebEngine ?: return
        val view = engine.getView() ?: return
        if (!view.isShown || view.width <= 0 || view.height <= 0 || !engine.isVirtualCursorMode()) return
        val url = tab.url
        val epoch = tab.bridgeAdaptiveCommittedEpoch
        val token = bridgeHomeCursorGate.take(tab,url) ?: return
        val session = HomeLogicalSession(tab,url,epoch,engine)
        if (!homeLogicalEligible(session)) {
            bridgeHomeCursorGate.rearmActiveHome()
            return
        }
        clearHomeLogicalFocus()
        homeLogicalSession = session
        requestHomeLogicalFocus(session,0)
    }'''),
('    private fun goHome() {\n        hideMenuOverlay()','    private fun goHome() {\n        bridgeHomeCursorGate.rearmActiveHome()\n        hideMenuOverlay()'),
('    override fun dispatchKeyEvent(event: KeyEvent): Boolean {\n        if (dispatchBridgeTabMove(event))','    override fun dispatchKeyEvent(event: KeyEvent): Boolean {\n        if (dispatchHomeLogicalKey(event)) return true\n        if (dispatchBridgeTabMove(event))'),
('''        val old = bridgeRenderedState
        bridgeRenderedState = state''','''        val old = bridgeRenderedState
        bridgeRenderedState = state
        bridgeObserveHomeCursor()'''),
('''        bridgeDrawerReconcile()
    }

    private var renderedEngineRevision''','''        bridgeDrawerReconcile()
        bridgePlaceHomeCursor()
    }

    private var renderedEngineRevision'''),
('''                vb.vPlayerScreen.onResume()
                updatePageCovered()''','''                vb.vPlayerScreen.onResume()
                updatePageCovered()
                vb.root.post { bridgePlaceHomeCursor() }'''),
('''            if (bottom - top != oldBottom - oldTop && vb.rlActionBar.isVisible) {
                vb.root.post { fitPageUnderMenu() }
            }''','''            if (bottom - top != oldBottom - oldTop && vb.rlActionBar.isVisible) {
                vb.root.post { fitPageUnderMenu() }
            }
            if (bridgeHomeCursorGate.waiting()) vb.root.post { bridgePlaceHomeCursor() }'''),
('''                    if (findInPage.isOpen) vb.vFindBar.focusField() else focusPage()
                }''','''                    if (findInPage.isOpen) vb.vFindBar.focusField() else focusPage()
                    bridgePlaceHomeCursor()
                }''')
])
change(base+'activity/main/TvShell.kt',[
('    private val bridgeHomeCursorGate = BridgeHomeCursorGate<BrowserTab>()','''    private val bridgeHomeCursorGate = BridgeHomeCursorGate<BrowserTab>()
    private val bridgeHomeWindowFocus = ViewTreeObserver.OnWindowFocusChangeListener { focused ->
        if (focused && bridgeHomeCursorGate.waiting()) bridgePlaceHomeCursor()
    }'''),
('''                NotificationView.dismiss(vb.rlRoot)
                BridgeAdaptiveMenus.detach(activity)''','''                NotificationView.dismiss(vb.rlRoot)
                bridgeHomeCursorGate.cancel()
                if (vb.rlRoot.viewTreeObserver.isAlive)
                    vb.rlRoot.viewTreeObserver.removeOnWindowFocusChangeListener(bridgeHomeWindowFocus)
                BridgeAdaptiveMenus.detach(activity)'''),
('''        vb.rlRoot.viewTreeObserver.addOnPreDrawListener(pageCoveredDrawListener)''','''        vb.rlRoot.viewTreeObserver.addOnPreDrawListener(pageCoveredDrawListener)
        vb.rlRoot.viewTreeObserver.addOnWindowFocusChangeListener(bridgeHomeWindowFocus)''')
])
