"""Synthetic pre-overlay source anchors for v53 navigation target.

Call augment after the existing v52 and v53 fixture augmenters, then verify
after apply_patch. This is only structural fixture coverage, not Kotlin/Android
execution; the independent pinned upstream overlay still needs preflight.
"""
def _add(path, text):
    path.parent.mkdir(parents=True, exist_ok=True)
    old = path.read_text() if path.exists() else ''
    if text not in old:
        path.write_text(old + '\n' + text + '\n')


def _change_once(path, old, new):
    text = path.read_text()
    if new in text:
        return
    if text.count(old) != 1:
        raise RuntimeError(f'navigation fixture unexpected existing anchor: {old[:80]!r}')
    path.write_text(text.replace(old, new, 1))


def augment(root):
    app = root/'app/src/main/java/com/phlox/tvwebbrowser'
    common = root/'app/common/src/main/java/com/phlox/tvwebbrowser'
    pkg = app/'activity/main'
    browser = app/'browser'
    web = app/'webengine/webview'

    # Source anchors which are not already supplied by the prior fixtures.
    for path, snippets in [
        (pkg/'SettingsNavigator.kt', [
            '        SEARCH_ENGINE, SEARCH_URL,',
            '        val homePageMode: Config.HomePageMode',
            '            Key.SEARCH_ENGINE -> if (index == CUSTOM_SEARCH_ENGINE)',
            '        val mode = store.homePageMode\n        val home = arrayListOf<Row>',
        ]),
        (pkg/'AppSettings.kt', [
            '    override val homePageLinksMode: Config.HomePageLinksMode get() = settingsModel.homePageLinksMode',
        ]),
        (pkg/'BrowserShell.kt', ['        fun navigate(url: String)\n']),
        (pkg/'MainActivity.kt', [
            '    override fun search(text: String) {\n        navigate(url)\n    }\n\n    override fun toggleIncognitoMode()',
        ]),
        (pkg/'TvShell.kt', [
            '    override fun openUrl(url: String) = host.navigate(url)',
            '        override fun openBookmark(url: String) {\n            hideMenuOverlay()\n            host.navigate(url)',
            '        val tabChanged = state.tabIdentity != renderedTabIdentity\n        renderedTabIdentity = state.tabIdentity',
            '    private var cursorModesJob: Job? = null',
        ]),
        (pkg/'PhoneShell.kt', [
            '        override fun openUrl(url: String) = host.navigate(url)',
            '        override fun openBookmark(url: String) = host.navigate(url)',
        ]),
        (common/'webengine/WebEngineCallbacks.kt', [
            '    fun onOpenInNewTabRequested(url: String, navigateImmediately: Boolean): WebEngine?',
        ]),
        (web/'WebViewEx.kt', ['        fun onOpenInNewTabRequested(url: String)']),
        (web/'WebViewWebEngine.kt', ['        override fun onOpenInNewTabRequested(url: String) {']),
        (common/'model/BrowserTab.kt', [
            '    private val webEngineHolder = lazy { WebEngineFactory.createWebEngine(this) }',
            '        savedState = null\n    }\n\n    fun onPause()',
        ]),
        (browser/'BrowserController.kt', [
            '    /**\n     * Loads the url in the current tab or in a new tab if there is no current one.\n     */\n    fun navigate(url: String) {',
            '            canGoBack = tab.webEngine.canGoBack(),\n            canGoForward = tab.webEngine.canGoForward(),',
        ]),
    ]:
        for snippet in snippets:
            _add(path, snippet)

    # The existing v52 fixture puts reload above goForward, unlike real
    # upstream. Reorder its exact existing anchors instead of duplicating them,
    # so adaptive_lifecycle_overlay can still transform each once and the
    # v53 navigation overlay sees the real adjacent forward/reload functions.
    controller = browser/'BrowserController.kt'
    reload = '''    fun reload() {
        currentTab.value?.webEngine?.reload()
    }'''
    forward = '''    fun goForward() {
        val tab = currentTab.value ?: return
        if (tab.webEngine.canGoForward()) {
            tab.webEngine.goForward()
        }
    }'''
    _change_once(controller, reload+'\n'+forward, forward+'\n\n'+reload)
    # tab_restore_fixture supplied this method already. Add its preceding
    # actual class field without creating a second callback anchor.
    old = '        override fun onOpenInNewTabRequested(url: String, navigateImmediately: Boolean): WebEngine? {'
    _change_once(controller, old, '        private var siteViewCorrected = false\n\n'+old)


def verify(root):
    app = root/'app/src/main/java/com/phlox/tvwebbrowser'
    common = root/'app/common/src/main/java/com/phlox/tvwebbrowser'
    pkg = app/'activity/main'
    ctl = (app/'browser/BrowserController.kt').read_text()
    tab = (common/'model/BrowserTab.kt').read_text()
    shell = (pkg/'TvShell.kt').read_text()
    native = (pkg/'MainActivity.kt').read_text()
    callback = (app/'webengine/webview/WebViewEx.kt').read_text()
    preference = (pkg/'BridgeNavigationTarget.kt').read_text()
    settings = (pkg/'SettingsNavigator.kt').read_text()
    assert 'DEFAULT, CURRENT, NEW' in preference
    assert '?: DEFAULT' in preference
    assert 'Key.BRIDGE_NAVIGATION_TARGET' in settings
    assert 'store.bridgeNavigationTarget.ordinal' in settings
    assert 'fun navigateUser(url: String)' in ctl
    assert 'BridgeNavigationTarget.DEFAULT -> navigate(url)' in ctl
    assert 'BridgeNavigationTarget.NEW -> openInNewTabAfterCurrent(url, true)' in ctl
    assert 'tab.bridgeReplaceEngine { host.createTabView(tab) != null }' in ctl
    assert 'clearEngineState = true' in ctl
    assert 'tab.bridgeBackSegment()' in ctl and 'tab.bridgeForwardSegment()' in ctl
    assert 'while (stack.size >= 2)' in tab
    assert 'bridgeEngineRevision++' in tab
    assert 'state.bridgeEngineRevision != renderedEngineRevision' in shell
    assert 'override fun openUrl(url: String) = host.navigateUser(url)' in shell
    assert 'override fun navigateUser(url: String)' in native
    assert 'if (generatedAsset === asset) callback.onGeneratedLinkRequested(url)' in callback
    for variant in ('values','values-pl'):
        assert (root/'app/src/main/res'/variant/'bridge_navigation.xml').exists()
