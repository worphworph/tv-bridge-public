"""v53: explicit user navigation target and secure same-tab generated boundary."""
from pathlib import Path

def replace(s, old, new):
    if s.count(old) != 1: raise SystemExit(f'navigation target: source anchor not unique {old[:100]!r}')
    return s.replace(old, new, 1)

def apply(root: Path, here: Path):
    pkg = root/'app/src/main/java/com/phlox/tvwebbrowser/activity/main'
    browser = root/'app/src/main/java/com/phlox/tvwebbrowser/browser'
    common = root/'app/common/src/main/java/com/phlox/tvwebbrowser'
    web = root/'app/src/main/java/com/phlox/tvwebbrowser/webengine/webview'
    def edit(p, old, new):
        p.write_text(replace(p.read_text(), old, new))
    (pkg/'BridgeNavigationTarget.kt').write_bytes((here/'BridgeNavigationTarget.kt').read_bytes())
    for variant,suffix in [('values',''),('values-pl','_pl')]:
        target=root/'app/src/main/res'/variant/'bridge_navigation.xml'
        target.parent.mkdir(parents=True, exist_ok=True)
        target.write_bytes((here/('bridge_navigation'+suffix+'.xml')).read_bytes())

    # Preference affects only explicit native user actions, not remote commands,
    # explicit new/background actions, history, system intents or Home button.
    settings = pkg/'SettingsNavigator.kt'
    s=settings.read_text()
    s=replace(s, '        SEARCH_ENGINE, SEARCH_URL,', '        BRIDGE_NAVIGATION_TARGET, SEARCH_ENGINE, SEARCH_URL,')
    s=replace(s, '        val homePageMode: Config.HomePageMode', '''        var bridgeNavigationTarget: BridgeNavigationTarget
            get() = BridgeNavigationTarget.DEFAULT
            set(value) {}
        val homePageMode: Config.HomePageMode''')
    s=replace(s, '            Key.SEARCH_ENGINE -> if (index == CUSTOM_SEARCH_ENGINE)', '''            Key.BRIDGE_NAVIGATION_TARGET -> BridgeNavigationTarget.entries.getOrNull(index)?.let { store.bridgeNavigationTarget = it }
            Key.SEARCH_ENGINE -> if (index == CUSTOM_SEARCH_ENGINE)''')
    s=replace(s, '        val mode = store.homePageMode\n        val home = arrayListOf<Row>', '''        search += Row.Choice(Key.BRIDGE_NAVIGATION_TARGET, string(R.string.bridge_navigation_target),
            string(R.string.bridge_navigation_target_summary),
            listOf(string(R.string.bridge_navigation_default), string(R.string.bridge_navigation_current),
                string(R.string.bridge_navigation_new)), store.bridgeNavigationTarget.ordinal, segmented = false)
        val mode = store.homePageMode
        val home = arrayListOf<Row>''')
    settings.write_text(s)
    edit(pkg/'AppSettings.kt', '    override val homePageLinksMode: Config.HomePageLinksMode get() = settingsModel.homePageLinksMode',
         '''    override var bridgeNavigationTarget: BridgeNavigationTarget
        get() = BridgeNavigationTarget.read(config.prefs)
        set(value) { BridgeNavigationTarget.write(config.prefs, value) }
    override val homePageLinksMode: Config.HomePageLinksMode get() = settingsModel.homePageLinksMode''')
    edit(pkg/'BrowserShell.kt', '        fun navigate(url: String)\n', '''        fun navigate(url: String)
        fun navigateUser(url: String) = navigate(url)
        fun bridgeNavigateCurrent(url: String): Boolean = false
''')
    edit(pkg/'MainActivity.kt', '    override fun search(text: String) {', '''    override fun bridgeNavigateCurrent(url: String): Boolean =
        controller.bridgeNavigateCurrent(url)

    override fun navigateUser(url: String) {
        if (controller.currentTab.value == null) openInNewTab(url, 0)
        else {
            val previous = controller.currentTab.value
            controller.navigateUser(url)
            if (controller.currentTab.value !== previous) shell.showPage()
        }
    }

    override fun search(text: String) {''')
    edit(pkg/'MainActivity.kt', '        navigate(url)\n    }\n\n    override fun toggleIncognitoMode()', '        navigateUser(url)\n    }\n\n    override fun toggleIncognitoMode()')
    edit(pkg/'TvShell.kt', '    override fun openUrl(url: String) = host.navigate(url)', '    override fun openUrl(url: String) = host.navigateUser(url)')
    edit(pkg/'TvShell.kt', '        override fun openBookmark(url: String) {\n            hideMenuOverlay()\n            host.navigate(url)', '        override fun openBookmark(url: String) {\n            hideMenuOverlay()\n            host.navigateUser(url)')
    edit(pkg/'PhoneShell.kt','        override fun openUrl(url: String) = host.navigate(url)','        override fun openUrl(url: String) = host.navigateUser(url)')
    edit(pkg/'PhoneShell.kt','        override fun openBookmark(url: String) = host.navigate(url)','        override fun openBookmark(url: String) = host.navigateUser(url)')

    # A generated user gesture is distinct from all regular popup/new-tab callbacks.
    edit(common/'webengine/WebEngineCallbacks.kt','    fun onOpenInNewTabRequested(url: String, navigateImmediately: Boolean): WebEngine?',
         '''    fun onOpenInNewTabRequested(url: String, navigateImmediately: Boolean): WebEngine?
    fun onGeneratedLinkRequested(url: String) { onOpenInNewTabRequested(url, true) }''')
    edit(web/'WebViewEx.kt','        fun onOpenInNewTabRequested(url: String)','''        fun onOpenInNewTabRequested(url: String)
        fun onGeneratedLinkRequested(url: String) = onOpenInNewTabRequested(url)''')
    edit(web/'WebViewEx.kt','if (generatedAsset === asset) callback.onOpenInNewTabRequested(url)',
         'if (generatedAsset === asset) callback.onGeneratedLinkRequested(url)')
    edit(web/'WebViewWebEngine.kt','        override fun onOpenInNewTabRequested(url: String) {',
         '''        override fun onGeneratedLinkRequested(url: String) {
            if (isolatedGenerated) callback?.onGeneratedLinkRequested(url)
        }
        override fun onOpenInNewTabRequested(url: String) {''')

    # Keep the database ID and BrowserTab object. Construct a replacement engine
    # before destroying the old one, never reuse a view across the private boundary.
    tab=common/'model/BrowserTab.kt'
    edit(tab,'    private val webEngineHolder = lazy { WebEngineFactory.createWebEngine(this) }',
         '''    private var webEngineHolder = lazy { WebEngineFactory.createWebEngine(this) }
    var bridgeEngineRevision = 0L
        private set

    data class BridgeHistorySegment(val url: String, val title: String, val state: Any?)
    private val bridgeBoundaryBack = ArrayDeque<BridgeHistorySegment>()
    private val bridgeBoundaryForward = ArrayDeque<BridgeHistorySegment>()
    private fun pushBoundary(stack: ArrayDeque<BridgeHistorySegment>, segment: BridgeHistorySegment) {
        while (stack.size >= 2) stack.removeFirst()
        stack.addLast(segment)
    }
    fun bridgeBackSegment(): BridgeHistorySegment? = bridgeBoundaryBack.lastOrNull()
    fun bridgeForwardSegment(): BridgeHistorySegment? = bridgeBoundaryForward.lastOrNull()
    fun bridgeRecordBoundary(segment: BridgeHistorySegment) {
        bridgeBoundaryForward.clear()
        pushBoundary(bridgeBoundaryBack, segment)
    }
    fun bridgeCommitBack(segment: BridgeHistorySegment) {
        bridgeBoundaryBack.removeLastOrNull()
        pushBoundary(bridgeBoundaryForward, segment)
    }
    fun bridgeCommitForward(segment: BridgeHistorySegment) {
        bridgeBoundaryForward.removeLastOrNull()
        pushBoundary(bridgeBoundaryBack, segment)
    }
    fun bridgeClearBoundaryForward() = bridgeBoundaryForward.clear()

    fun bridgeReplaceEngine(create: () -> Boolean): Boolean {
        val previous = webEngineHolder
        webEngineHolder = lazy { WebEngineFactory.createWebEngine(this) }
        val created = runCatching(create).getOrDefault(false)
        if (!created) {
            if (webEngineHolder.isInitialized())
                runCatching { webEngineHolder.value.onDetachFromWindow(completely = true, destroyTab = true) }
            webEngineHolder = previous
            return false
        }
        if (previous.isInitialized())
            previous.value.onDetachFromWindow(completely = true, destroyTab = true)
        bridgeEngineRevision++
        return true
    }''')

    edit(tab, '        savedState = null\n    }\n\n    fun onPause()', '''        savedState = null
        // Under memory pressure retain only navigation URLs/titles, not
        // native history bundles; selecting the entry reloads its own URL.
        val back = bridgeBoundaryBack.map { it.copy(state = null) }
        val forward = bridgeBoundaryForward.map { it.copy(state = null) }
        bridgeBoundaryBack.clear(); bridgeBoundaryBack.addAll(back)
        bridgeBoundaryForward.clear(); bridgeBoundaryForward.addAll(forward)
    }

    fun onPause()''')

    # Screen observers need to rebind media/cursor state after a replacement,
    # without pretending the logical tab identity changed.
    edit(browser/'BrowserState.kt','    val bridgeAdaptiveCommittedEpoch: Long = -1L','    val bridgeAdaptiveCommittedEpoch: Long = -1L,\n    val bridgeEngineRevision: Long = 0L')
    edit(pkg/'TvShell.kt','        val tabChanged = state.tabIdentity != renderedTabIdentity\n        renderedTabIdentity = state.tabIdentity',
         '''        val tabChanged = state.tabIdentity != renderedTabIdentity || state.bridgeEngineRevision != renderedEngineRevision
        renderedTabIdentity = state.tabIdentity
        renderedEngineRevision = state.bridgeEngineRevision''')
    s=(pkg/'TvShell.kt').read_text()
    anchor='    private var cursorModesJob: Job? = null'
    (pkg/'TvShell.kt').write_text(replace(s,anchor,'    private var renderedEngineRevision = 0L\n'+anchor))

    c=browser/'BrowserController.kt'
    s=c.read_text()
    s=replace(s,'    fun saveTab(tab: BrowserTab, withFiles: Boolean = true, withEngineState: Boolean = true): Job {',
        '    fun saveTab(tab: BrowserTab, withFiles: Boolean = true, withEngineState: Boolean = true, clearEngineState: Boolean = false): Job {')
    s=replace(s,'writeTab(tab, snapshot, files, generated, ordinaryThumbnail, key)', 'writeTab(tab, snapshot, files, generated, ordinaryThumbnail, key, clearEngineState)')
    s=replace(s,'                                 generatedSnapshot: Boolean, ordinaryThumbnail: Boolean, homeKey: String?) {',
        '                                 generatedSnapshot: Boolean, ordinaryThumbnail: Boolean, homeKey: String?, clearEngineState: Boolean) {')
    s=replace(s,'            oldStateFile to compatibleOld','            (if (clearEngineState) null else oldStateFile) to compatibleOld')
    s=replace(s,'                ?: oldStateFile\n            val thumbnailName', '                ?: (if (clearEngineState) null else oldStateFile)\n            val thumbnailName')
    s=replace(s,'            pending?.let(tab::thumbnailWriteFailed)\n            throw e','            if (clearEngineState) tab.wvStateFileName = oldStateFile\n            pending?.let(tab::thumbnailWriteFailed)\n            throw e')
    s=replace(s,'        if (oldThumbnail != null && oldThumbnail != thumbnailName)',
        '''        if (clearEngineState && oldStateFile != null && stateFile != oldStateFile)
            withContext(Dispatchers.IO) { tabFiles.removeFiles(oldStateFile, null) }
        if (oldThumbnail != null && oldThumbnail != thumbnailName)''')

    anchor='    /**\n     * Loads the url in the current tab or in a new tab if there is no current one.\n     */\n    fun navigate(url: String) {'
    s=replace(s,anchor,'''    /** Explicit native address, search and bookmark actions only. */
    fun navigateUser(url: String) {
        val target = com.phlox.tvwebbrowser.activity.main.BridgeNavigationTarget.read(config.prefs)
        when (target) {
            com.phlox.tvwebbrowser.activity.main.BridgeNavigationTarget.DEFAULT -> navigate(url)
            com.phlox.tvwebbrowser.activity.main.BridgeNavigationTarget.NEW -> openInNewTabAfterCurrent(url, true)
            com.phlox.tvwebbrowser.activity.main.BridgeNavigationTarget.CURRENT -> if(currentTab.value==null) navigate(url) else { bridgeNavigateCurrent(url) }
        }
    }

    /** Reuse the same secure generated/ordinary boundary path, without changing
     * the user's default navigation preference or opening an extra tab. */
    internal fun bridgeNavigateCurrent(url: String): Boolean {
        if (openedInApp(url)) return false
        val tab = currentTab.value ?: return false
        val resolved = HomePageUrl.resolve(url, config)
        if (bridgeGenerated(tab.url) != bridgeGenerated(resolved)) {
            val source = boundarySegment(tab)
            val destination = BrowserTab.BridgeHistorySegment(resolved,
                com.phlox.tvwebbrowser.BridgeGeneratedPreview.title(resolved) ?: "", null)
            if (!replaceBoundaryEngine(tab, destination)) return false
            tab.bridgeRecordBoundary(source)
            publishState()
        } else {
            tab.bridgeClearBoundaryForward()
            navigate(url)
        }
        return currentTab.value===tab
    }

    private fun bridgeGenerated(url: String) =
        com.phlox.tvwebbrowser.BridgeGeneratedPreview.isUrl(url)

    private fun boundarySegment(tab: BrowserTab): BrowserTab.BridgeHistorySegment {
        val source = tab.pageUrl ?: tab.url
        val state = if (bridgeGenerated(source)) null else runCatching {
            val snapshot = tab.webEngine.saveState()
            // Only a small ordinary Chromium history bundle is retained in memory.
            // A larger one safely falls back to reloading its last URL.
            if (snapshot is android.os.Bundle) {
                val parcel = android.os.Parcel.obtain()
                try { parcel.writeBundle(snapshot); snapshot.takeIf { parcel.dataSize() <= 512 * 1024 } }
                finally { parcel.recycle() }
            } else null
        }.getOrNull()
        return BrowserTab.BridgeHistorySegment(source, tab.title, state)
    }

    private fun replaceBoundaryEngine(tab: BrowserTab, destination: BrowserTab.BridgeHistorySegment): Boolean {
        val host = viewHost ?: return false
        if (currentTab.value !== tab || tab !in tabsStates || config.incognitoMode || AppContext.kidsProfile) return false
        val previousUrl = tab.url
        val previousTitle = tab.title
        tab.url = destination.url
        tab.title = destination.title
        if (!tab.bridgeReplaceEngine { host.createTabView(tab) != null }) {
            tab.url = previousUrl
            tab.title = previousTitle
            return false
        }
        tab.pageUrl = null
        tab.savedState = null
        tab.loading = true
        tab.certificateErrorHost = null
        tab.bridgeAdaptiveDocumentEpoch++
        tab.bridgeAdaptiveCommittedEpoch = -1L
        applySiteView(tab)
        tab.webEngine.bridgePrepareRestoredPage(destination.url)
        val destinationState = destination.state
        val restored = !bridgeGenerated(destination.url) && destinationState != null &&
            runCatching { tab.webEngine.restoreState(destinationState); true }.getOrDefault(false)
        tab.webEngine.onAttachToWindow(engineCallback(tab, host), host.tabsContainer)
        tab.webEngine.setNetworkAvailable(Utils.isNetworkConnected(AppContext.get()))
        // Discard any old persisted engine history across the private boundary.
        // Generated HTML remains only in the isolated view / memory; DB stores its alias.
        saveTab(tab, withFiles = false, withEngineState = false, clearEngineState = true)
        if (restored) {
            tab.pageUrl = destination.url
            tab.loading = false
            tab.bridgeAdaptiveCommittedEpoch = tab.bridgeAdaptiveDocumentEpoch
        } else tab.webEngine.loadUrl(destination.url)
        sendUiEvent(BrowserUiEvent.TabUpdated(tab))
        publishState()
        return true
    }

'''+anchor)
    s=replace(s,'        if (tab != null) {\n            tab.certificateErrorHost = null',
        '        if (tab != null) {\n            tab.bridgeClearBoundaryForward()\n            tab.certificateErrorHost = null')
    s=replace(s,'        if (!tab.webEngine.canGoBack()) return false\n        tab.bridgeAdaptiveCommittedEpoch = -1L',
        '''        if (!tab.webEngine.canGoBack()) {
            val previous = tab.bridgeBackSegment() ?: return false
            val source = boundarySegment(tab)
            if (!replaceBoundaryEngine(tab, previous)) return false
            tab.bridgeCommitBack(source)
            publishState()
            return true
        }
        tab.bridgeAdaptiveCommittedEpoch = -1L''')
    s=replace(s,'            tab.webEngine.goForward()\n        }\n    }\n\n    fun reload()', '''            tab.webEngine.goForward()
        } else {
            val next = tab.bridgeForwardSegment() ?: return
            val source = boundarySegment(tab)
            if (replaceBoundaryEngine(tab, next)) {
                tab.bridgeCommitForward(source)
                publishState()
            }
        }
    }

    fun reload()''')
    s=replace(s,'            canGoBack = tab.webEngine.canGoBack(),\n            canGoForward = tab.webEngine.canGoForward(),',
        '''            canGoBack = tab.webEngine.canGoBack() || tab.bridgeBackSegment() != null,
            canGoForward = tab.webEngine.canGoForward() || tab.bridgeForwardSegment() != null,''')
    s=replace(s,'            bridgeAdaptiveCommittedEpoch = tab.bridgeAdaptiveCommittedEpoch\n',
        '            bridgeAdaptiveCommittedEpoch = tab.bridgeAdaptiveCommittedEpoch,\n            bridgeEngineRevision = tab.bridgeEngineRevision\n')
    s=replace(s,'        private var siteViewCorrected = false\n\n        override fun onOpenInNewTabRequested',
        '''        private var siteViewCorrected = false
        private val bridgeEngineRevision = tab.bridgeEngineRevision

        override fun onGeneratedLinkRequested(url: String) {
            if (currentTab.value !== tab || tab !in tabsStates || tab.bridgeEngineRevision != bridgeEngineRevision ||
                !bridgeGenerated(tab.url) || !com.phlox.tvwebbrowser.BridgeGeneratedPreview.isWebUrl(url)) return
            if (com.phlox.tvwebbrowser.activity.main.BridgeNavigationTarget.read(config.prefs) ==
                com.phlox.tvwebbrowser.activity.main.BridgeNavigationTarget.CURRENT) navigateUser(url)
            else onOpenInNewTabRequested(url, true)
        }

        override fun onOpenInNewTabRequested''')
    c.write_text(s)
