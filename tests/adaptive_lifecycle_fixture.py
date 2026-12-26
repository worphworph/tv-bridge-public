def augment(root):
    app=root/'app/src/main/java/com/phlox/tvwebbrowser'
    common=root/'app/common/src/main/java/com/phlox/tvwebbrowser'
    target=common/'model/BrowserTab.kt'
    target.parent.mkdir(parents=True,exist_ok=True)
    target.write_text('    var loading = false')
    with (app/'browser/BrowserState.kt').open('a') as f:
        f.write('\n    val siteDataClearable: Boolean = false')
    with (app/'browser/BrowserController.kt').open('a') as f:
        f.write("""
            if (!needReloadUrl) newTab.pageUrl = newTab.url
            siteDataClearable = WebEngineFactory.supportsSiteDataClearing()
        override fun onPageStarted(url: String?) {
            updateUrl(url)
            updateUrl(url)
            publishState()

            //keep only the thumbnail of this tab in memory
            tab.url = url
            applySiteView(tab)
        if (!tab.webEngine.canGoBack()) return false
        tab.webEngine.goBack()
    fun reload() {
        currentTab.value?.webEngine?.reload()
    }
    fun goForward() {
        val tab = currentTab.value ?: return
        if (tab.webEngine.canGoForward()) {
            tab.webEngine.goForward()
        }
    }
""")
    with (common/'singleton/FaviconsPool.kt').open('a') as f:
        f.write('\n    /** The icon of a host ("example.com") or of a page (an http or https url), null if none is found */')

    with (root/'app/src/test/java/com/phlox/tvwebbrowser/browser/BrowserControllerEventsTest.kt').open('a') as f:
        f.write('\n    @Test\n    fun pageStartUpdatesTheUrlAndResetsCounters()')

    gecko=root/'app/gecko/src/main/java/com/phlox/tvwebbrowser/webengine/gecko/delegates/MyProgressDelegate.kt'
    gecko.parent.mkdir(parents=True,exist_ok=True)
    gecko.write_text('        startedUrl = url\n        geckoWebEngine.callback?.onPageFinished(geckoWebEngine.url)')
    with (app/'webengine/webview/WebViewWebEngine.kt').open('a') as f:
        f.write('\n        override fun onPageFinished(url: String?) {')
