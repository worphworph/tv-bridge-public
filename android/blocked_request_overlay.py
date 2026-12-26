"""Source-only coalescing for the proven Chromium blocked-request ANR path."""
def apply(root, here):
    app=root/'app/src/main/java/com/phlox/tvwebbrowser'
    common=root/'app/common/src/main/java/com/phlox/tvwebbrowser/webengine'
    web=app/'webengine/webview'
    def edit(path,pairs):
        s=path.read_text()
        for old,new in pairs:
            if s.count(old)!=1: raise RuntimeError((str(path),old[:130],s.count(old)))
            s=s.replace(old,new,1)
        path.write_text(s)
    def copy(name, dest):
        (dest/name).write_bytes((here/name).read_bytes())
    copy('BridgeBlockedRequests.kt',common)
    copy('BridgeBlockedRequestsTest.kt',root/'app/common/src/test/java/com/phlox/tvwebbrowser/webengine')
    edit(common/'WebEngineCallbacks.kt',[
        ('    fun onBlockedAd(uri: String)', '''    fun onBlockedAd(uri: String)
    /** One document-local aggregate from Chromium; no raw request URLs. */
    fun onBlockedAds(batch: BridgeBlockedRequests.Batch) {}'''),
    ])
    edit(common/'WebEngine.kt',[
        ('    fun getView(): View?', '''    fun getView(): View?
    /** Explicit reads/teardown flush any already observed blocked requests. */
    fun flushBlockedRequests() {}'''),
    ])
    edit(web/'WebViewEx.kt',[
        ('    @Volatile private var released = false', '''    @Volatile private var released = false
    private val blockedFlush: Runnable = Runnable { flushBlockedRequests() }
    private val blockedRequests: com.phlox.tvwebbrowser.webengine.BridgeBlockedRequests = com.phlox.tvwebbrowser.webengine.BridgeBlockedRequests(
        { uiHandler.postDelayed(blockedFlush, 250L) },
        { uiHandler.removeCallbacks(blockedFlush) })
    private fun deliverBlocked(batch: com.phlox.tvwebbrowser.webengine.BridgeBlockedRequests.Batch?) {
        if (!released && batch != null) callback.onBlockedAds(batch)
    }
    fun attachBlockedRequests(knownHosts: Set<String>) { blockedRequests.attach(knownHosts) }
    fun flushBlockedRequests() { deliverBlocked(blockedRequests.drain()) }
    fun detachBlockedRequests() { deliverBlocked(blockedRequests.detach()) }
    private fun countBlocked(ticket: Long?, url: Uri) {
        val host = if (profile == null && !isolatedGenerated)
            url.host?.lowercase(java.util.Locale.ROOT)?.takeIf { it.length <= 253 }
        else null
        blockedRequests.record(ticket, host)
    }'''),
        ('        fun onBlockedAd(url: Uri)', '''        fun onBlockedAds(batch: com.phlox.tvwebbrowser.webengine.BridgeBlockedRequests.Batch)'''),
        ('                    callback.onBlockedAd(request.url)', '                    countBlocked(blockedRequests.ticket(), request.url)'),
        ('                val currentPageUrl = currentOriginalUrl\n\n                if (currentPageUrl', '''                val blockedTicket = blockedRequests.ticket()
                val currentPageUrl = currentOriginalUrl

                if (currentPageUrl'''),
        ('                    postWhileOwned { callback.onBlockedAd(request.url) }', '                    countBlocked(blockedTicket, request.url)'),
        ('                super.onPageStarted(view, url, favicon)', '''                deliverBlocked(blockedRequests.newDocument())
                super.onPageStarted(view, url, favicon)'''),
        ('                super.onPageFinished(view, url)', '''                flushBlockedRequests()
                super.onPageFinished(view, url)'''),
        ('        released = true\n        uiHandler.removeCallbacksAndMessages(null)', '''        deliverBlocked(blockedRequests.retire())
        released = true
        uiHandler.removeCallbacksAndMessages(null)'''),
    ])
    edit(web/'WebViewWebEngine.kt',[
        ('        this.callback = callback\n        val cursorLayout', '''        this.callback = callback
        webView?.attachBlockedRequests(com.phlox.tvwebbrowser.activity.main.BridgeAdStats.blockedHostKeys(tab))
        val cursorLayout'''),
        ('        callback = null\n        if (completely)', '''        webView?.detachBlockedRequests()
        callback = null
        if (completely)'''),
        ('    override fun trimMemory() {', '''    override fun flushBlockedRequests() { webView?.flushBlockedRequests() }

    override fun trimMemory() {'''),
        ('''        override fun onBlockedAd(url: Uri) {
            callback?.onBlockedAd(url.toString())
        }''','''        override fun onBlockedAds(batch: com.phlox.tvwebbrowser.webengine.BridgeBlockedRequests.Batch) {
            callback?.onBlockedAds(batch)
        }'''),
        ('''            if (callback == null) {
                tab.bridgeAdaptiveDocumentEpoch++''','''            if (callback == null) {
                com.phlox.tvwebbrowser.activity.main.BridgeAdStats.reset(tab)
                tab.blockedAds = 0
                tab.bridgeAdaptiveDocumentEpoch++'''),
    ])
    edit(app/'activity/main/BridgeAdStats.kt',[
        ('    // Reuse the immutable status already maintained', '''    @Synchronized fun blockedHostKeys(tab: BrowserTab): Set<String> =
        if (tab.incognito || AppContext.kidsProfile) emptySet() else pages[tab]?.hosts?.keys?.toSet() ?: emptySet()

    @Synchronized fun blockedBatch(tab: BrowserTab, batch: com.phlox.tvwebbrowser.webengine.BridgeBlockedRequests.Batch) {
        if (tab.incognito || AppContext.kidsProfile) return
        val counts = pages.getOrPut(tab) { Counts() }
        for ((host, count) in batch.hosts) {
            if (host in counts.hosts || counts.hosts.size < LIMIT)
                counts.hosts[host] = (counts.hosts[host] ?: 0) + count
            else counts.other += count
        }
        counts.other += batch.other
    }
    // Reuse the immutable status already maintained'''),
    ])
    edit(app/'browser/BrowserController.kt',[
        ('''        override fun onBlockedAd(uri: String) {
            //the engine may still report requests blocked before the setting changed''','''        override fun onBlockedAds(batch: com.phlox.tvwebbrowser.webengine.BridgeBlockedRequests.Batch) {
            if (currentTab.value !== tab || tab !in tabsStates || tab.bridgeEngineRevision != bridgeEngineRevision ||
                !policies.isAdBlockingEnabled()) return
            com.phlox.tvwebbrowser.activity.main.BridgeAdStats.blockedBatch(tab, batch)
            tab.blockedAds += batch.count
            // Only this count changed. Do not re-query engine navigation,
            // certificate, host preferences or other status for each batch.
            val state = _currentTabState.value
            if (state.hasTab && state.tabIdentity == System.identityHashCode(tab))
                _currentTabState.value = state.copy(blockedAds = tab.blockedAds)
        }

        override fun onBlockedAd(uri: String) {
            //the engine may still report requests blocked before the setting changed'''),
        ('''        com.phlox.tvwebbrowser.activity.main.BridgeSiteLeases.clear(tab,"adblock")
        val host = hostNameOf(tab)''','''        if (tab.isWebEngineCreated) tab.webEngine.flushBlockedRequests()
        com.phlox.tvwebbrowser.activity.main.BridgeSiteLeases.clear(tab,"adblock")
        val host = hostNameOf(tab)'''),
    ])
    edit(app/'activity/main/view/SitePanelView.kt',[
        ('    fun show(anchor: View) {','''    private var latestState: CurrentTabState? = null

    fun show(anchor: View) {
        latestState?.let(vb.vSiteSettings::render)'''),
        ('    fun render(state: CurrentTabState) = vb.vSiteSettings.render(state)', '''    fun render(state: CurrentTabState) {
        latestState = state
        if (isOpen) vb.vSiteSettings.render(state)
    }'''),
    ])
    edit(app/'activity/main/view/SiteSettingsView.kt',[
        ('    fun render(state: CurrentTabState) {', '''    private var renderedState: CurrentTabState? = null
    fun render(state: CurrentTabState) {
        val old = renderedState
        renderedState = state
        if (old != null &&
            old.host == state.host && old.connection == state.connection &&
            old.adBlockEnabled == state.adBlockEnabled && old.popupBlockLevel == state.popupBlockLevel &&
            old.siteViewAvailable == state.siteViewAvailable && old.siteView == state.siteView &&
            old.siteViewIsDefault == state.siteViewIsDefault && old.player == state.player &&
            old.playerIsDefault == state.playerIsDefault && old.siteDataClearable == state.siteDataClearable) {
            if (old.blockedAds != state.blockedAds) vb.tvAdBlockCount.text =
                resources.getQuantityString(R.plurals.blocked_on_page,state.blockedAds,state.blockedAds)
            if (old.blockedPopups != state.blockedPopups) vb.tvPopupsCount.text =
                resources.getQuantityString(R.plurals.blocked_on_page,state.blockedPopups,state.blockedPopups)
            return
        }'''),
    ])
    edit(app/'activity/main/TvShell.kt',[
        ('        vb.vSitePanel.show(vb.vActionBar.anchorOf(BrowserAction.SITE_SETTINGS).view)', '''        controller.currentTab.value?.takeIf { it.isWebEngineCreated }?.webEngine?.flushBlockedRequests()
        vb.vSitePanel.render(controller.currentTabState.value)
        vb.vSitePanel.show(vb.vActionBar.anchorOf(BrowserAction.SITE_SETTINGS).view)'''),
        ('        val details = BridgeAdStats.snapshot(tab)', '''        tab.webEngine.flushBlockedRequests()
        val details = BridgeAdStats.snapshot(tab)'''),
        ('    override fun render(state: CurrentTabState) {\n        bridgeAdaptiveChrome.onState(state)', '''    private var bridgeRenderedState: CurrentTabState? = null
    override fun render(state: CurrentTabState) {
        val old = bridgeRenderedState
        bridgeRenderedState = state
        if (old != null && old.copy(blockedAds=state.blockedAds,blockedPopups=state.blockedPopups) == state) {
            vb.vSitePanel.render(state)
            return
        }
        bridgeAdaptiveChrome.onState(state)'''),
    ])
    edit(app/'activity/main/MainActivity.kt',[
        ('                            "adblock.metrics" -> out.put("metrics",BridgeAdStats.snapshot(tab))', '''                            "adblock.metrics" -> out.put("metrics",BridgeAdStats.snapshot(tab.also { it.webEngine.flushBlockedRequests() }))'''),
        ('                        val state = controller.currentTabState.value\n                        require(state.host == host)', '''                        if (tab.isWebEngineCreated) tab.webEngine.flushBlockedRequests()
                        val state = controller.currentTabState.value
                        require(state.host == host)'''),
        ('                        out.put("page", safePage(tab)).put("tab_count", controller.tabsStates.size)', '''                        if (tab.isWebEngineCreated) tab.webEngine.flushBlockedRequests()
                        out.put("page", safePage(tab)).put("tab_count", controller.tabsStates.size)'''),
    ])
    edit(root/'app/src/test/java/com/phlox/tvwebbrowser/browser/BrowserControllerEventsTest.kt',[
        ('    fun blockedAdsAreCountedWhenAdBlockingIsEnabled() {', '''    fun blockedRequestBatchUpdatesCountAndRejectsStaleTab() {
        config.adBlockEnabled = true
        val tab = open("https://a.com/")
        val oldCallback = tab.callback
        val batch = com.phlox.tvwebbrowser.webengine.BridgeBlockedRequests.Batch(1000,mapOf("ads.example" to 1000),0)
        oldCallback.onBlockedAds(batch)
        assertEquals(1000,tab.blockedAds)
        assertEquals(1000,state.blockedAds)
        val hosts = com.phlox.tvwebbrowser.activity.main.BridgeAdStats.snapshot(tab).getJSONArray("blocked_hosts")
        assertEquals(1000,hosts.getJSONObject(0).getInt("blocked_requests"))
        val next = open("https://b.com/")
        oldCallback.onBlockedAds(batch)
        assertEquals(1000,tab.blockedAds)
        assertEquals(0,next.blockedAds)
        assertEquals(0,state.blockedAds)
    }

    @Test
    fun blockedAdsAreCountedWhenAdBlockingIsEnabled() {'''),
    ])
