"""Event-driven native adaptation, applied after the v49 functional overlay."""
def apply(root, here):
    app=root/'app/src/main/java/com/phlox/tvwebbrowser'
    common=root/'app/common/src/main/java/com/phlox/tvwebbrowser'
    tests=root/'app/src/test/java/com/phlox/tvwebbrowser'
    def edit(path, replacements):
        text=path.read_text()
        for old,new in replacements:
            if text.count(old)!=1:
                raise RuntimeError(f"{path}: unique anchor {old[:100]!r} x{text.count(old)}")
            text=text.replace(old,new,1)
        path.write_text(text)
    edit(common/'model/BrowserTab.kt',[
        ('    var loading = false',
         '''    var loading = false
    // Ephemeral main-document identity only. Not stored in the database.
    var bridgeAdaptiveDocumentEpoch = 0L
    var bridgeAdaptiveCommittedEpoch = -1L''')
    ])
    edit(app/'browser/BrowserState.kt',[
        ('    val siteDataClearable: Boolean = false',
         '''    val siteDataClearable: Boolean = false,
    // Forces an actual commit to publish even if progress already reached 100.
    val bridgeAdaptiveCommittedEpoch: Long = -1L''')
    ])
    edit(app/'browser/BrowserController.kt',[
        ('''            if (!needReloadUrl) newTab.pageUrl = newTab.url''',
         '''            if (!needReloadUrl) {
                newTab.pageUrl = newTab.url
                // RestoreState succeeded for this exact tab. The isolated
                // transport may need its bounded readiness retry.
                newTab.bridgeAdaptiveDocumentEpoch++
                newTab.bridgeAdaptiveCommittedEpoch = newTab.bridgeAdaptiveDocumentEpoch
            }'''),
        ('''            siteDataClearable = WebEngineFactory.supportsSiteDataClearing()''',
         '''            siteDataClearable = WebEngineFactory.supportsSiteDataClearing(),
            bridgeAdaptiveCommittedEpoch = tab.bridgeAdaptiveCommittedEpoch'''),
        ('''        override fun onPageStarted(url: String?) {
            updateUrl(url)''',
         '''        override fun onPageStarted(url: String?) {
            if (currentTab.value === tab) {
                tab.bridgeAdaptiveDocumentEpoch++
                tab.bridgeAdaptiveCommittedEpoch = -1L
            }
            updateUrl(url)'''),
        ('''            updateUrl(url)
            publishState()

            //keep only the thumbnail of this tab in memory''',
         '''            updateUrl(url)
            // An actual completed main document, not progress=100 or UI focus.
            // Duplicate onPageFinished for the same navigation is idempotent.
            if (currentTab.value === tab && (url == null || tab.pageUrl == url))
                tab.bridgeAdaptiveCommittedEpoch = tab.bridgeAdaptiveDocumentEpoch
            publishState()

            //keep only the thumbnail of this tab in memory'''),
        ('''            tab.url = url
            applySiteView(tab)''',
         '''            tab.bridgeAdaptiveCommittedEpoch = -1L
            tab.url = url
            applySiteView(tab)'''),
        ('''        if (!tab.webEngine.canGoBack()) return false
        tab.webEngine.goBack()''',
         '''        if (!tab.webEngine.canGoBack()) return false
        tab.bridgeAdaptiveCommittedEpoch = -1L
        tab.webEngine.goBack()'''),
        ('''    fun reload() {
        currentTab.value?.webEngine?.reload()
    }''',
         '''    fun reload() {
        currentTab.value?.let {
            it.bridgeAdaptiveCommittedEpoch = -1L
            it.webEngine.reload()
        }
    }'''),
        ('''    fun goForward() {
        val tab = currentTab.value ?: return
        if (tab.webEngine.canGoForward()) {
            tab.webEngine.goForward()
        }
    }''',
         '''    fun goForward() {
        val tab = currentTab.value ?: return
        if (tab.webEngine.canGoForward()) {
            tab.bridgeAdaptiveCommittedEpoch = -1L
            tab.webEngine.goForward()
        }
    }''')
    ])
    # The host callback is detached on hidden tabs. Keep document epochs from
    # native finish events without sampling or binding hidden content.
    edit(app/'webengine/webview/WebViewWebEngine.kt',[
        ("        override fun onPageStarted(url: String?) {","""        override fun onPageStarted(url: String?) {
            if (callback == null) {
                tab.bridgeAdaptiveDocumentEpoch++
                tab.bridgeAdaptiveCommittedEpoch = -1L
            }"""),
        ("        override fun onPageFinished(url: String?) {","""        override fun onPageFinished(url: String?) {
            if (callback == null && url != null && url == this@WebViewWebEngine.url) {
                tab.bridgeAdaptiveCommittedEpoch = tab.bridgeAdaptiveDocumentEpoch
                tab.pageUrl = url
            }""")
    ])
    edit(root/'app/gecko/src/main/java/com/phlox/tvwebbrowser/webengine/gecko/delegates/MyProgressDelegate.kt',[
        ("        startedUrl = url","""        startedUrl = url
        if (geckoWebEngine.callback == null) {
            geckoWebEngine.tab.bridgeAdaptiveDocumentEpoch++
            geckoWebEngine.tab.bridgeAdaptiveCommittedEpoch = -1L
        }"""),
        ("        geckoWebEngine.callback?.onPageFinished(geckoWebEngine.url)","""        if (geckoWebEngine.callback == null && success) {
            geckoWebEngine.url?.let { url ->
                geckoWebEngine.tab.bridgeAdaptiveCommittedEpoch = geckoWebEngine.tab.bridgeAdaptiveDocumentEpoch
                geckoWebEngine.tab.pageUrl = url
            }
        }
        geckoWebEngine.callback?.onPageFinished(geckoWebEngine.url)""")
    ])
    edit(tests/'browser/BrowserControllerEventsTest.kt',[
        ('''    @Test
    fun pageStartUpdatesTheUrlAndResetsCounters()''',
         '''    @Test
    fun adaptiveDocumentCommitsOnceAfterFinishNotProgressOrRepeatedCallbacks() {
        val tab = open("https://a.com/")
        tab.callback.onPageStarted("https://a.com/")
        assertEquals(-1L,state.bridgeAdaptiveCommittedEpoch)
        tab.callback.onProgressChanged(100)
        assertEquals(-1L,state.bridgeAdaptiveCommittedEpoch)
        tab.callback.onPageFinished("https://a.com/")
        val first = state.bridgeAdaptiveCommittedEpoch
        assertTrue(first > 0L)
        tab.callback.onPageFinished("https://a.com/")
        assertEquals(first,state.bridgeAdaptiveCommittedEpoch)
        tab.callback.onPageStarted("https://a.com/")
        assertEquals(-1L,state.bridgeAdaptiveCommittedEpoch)
        tab.callback.onPageFinished("https://a.com/")
        assertTrue(state.bridgeAdaptiveCommittedEpoch > first)
    }

    @Test
    fun pageStartUpdatesTheUrlAndResetsCounters()''')
    ])
    edit(app/'activity/main/TvShell.kt',[
        ('''        if (event is BrowserUiEvent.ThumbnailUpdated) bridgeAdaptiveChrome.onThumbnail(event.tab)
''','')
    ])
    for name in ('BridgeAdaptivePageState.kt',):
        (app/'activity/main'/name).write_bytes((here/name).read_bytes())
    (tests/'activity/main/BridgeAdaptivePageStateTest.kt').write_bytes((here/'BridgeAdaptivePageStateTest.kt').read_bytes())
