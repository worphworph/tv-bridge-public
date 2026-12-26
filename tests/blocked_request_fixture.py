"""Anchors and assertions for coalesced blocked requests; actual generated v55 checked separately."""
def augment(root):
    app=root/'app/src/main/java/com/phlox/tvwebbrowser'
    common=root/'app/common/src/main/java/com/phlox/tvwebbrowser/webengine'
    web=app/'webengine/webview'
    def supply(path,*anchors):
        path.parent.mkdir(parents=True,exist_ok=True)
        s=path.read_text() if path.exists() else ''
        for anchor in anchors:
            if anchor not in s:s+='\n'+anchor
        path.write_text(s)
    supply(common/'WebEngineCallbacks.kt','    fun onBlockedAd(uri: String)')
    supply(common/'WebEngine.kt','    fun getView(): View?')
    ex=web/'WebViewEx.kt'
    text=ex.read_text()
    text=text.replace('\nuiHandler.post { callback.onBlockedAd(request.url) }','\n                    uiHandler.post { callback.onBlockedAd(request.url) }')
    ex.write_text(text)
    supply(ex,'        fun onBlockedAd(url: Uri)',
        '                    callback.onBlockedAd(request.url)',
        '                val currentPageUrl = currentOriginalUrl\n\n                if (currentPageUrl',
        '                super.onPageStarted(view, url, favicon)',
        '                super.onPageFinished(view, url)')
    supply(web/'WebViewWebEngine.kt','        this.callback = callback\n        val cursorLayout',
        '        callback = null\n        if (completely)',
        '    override fun trimMemory() {',
        '        override fun onBlockedAd(url: Uri) {\n            callback?.onBlockedAd(url.toString())\n        }')
    # generated lifecycle overlay adds epoch increment under callback == null
    core=app/'browser/BrowserController.kt'
    signature='    fun setSiteAdBlock(tab: BrowserTab, enabled: Boolean): Job? {'
    body=core.read_text()
    assert body.count(signature)==1
    core.write_text(body.replace(signature,signature+'\n        val host = hostNameOf(tab)',1))
    supply(core,'        override fun onBlockedAd(uri: String) {\n            //the engine may still report requests blocked before the setting changed')
    supply(app/'activity/main/view/SitePanelView.kt','    fun show(anchor: View) {','    fun render(state: CurrentTabState) = vb.vSiteSettings.render(state)')
    supply(app/'activity/main/view/SiteSettingsView.kt','    fun render(state: CurrentTabState) {')
    supply(app/'activity/main/TvShell.kt',
        '        vb.vSitePanel.show(vb.vActionBar.anchorOf(BrowserAction.SITE_SETTINGS).view)')
    supply(root/'app/src/test/java/com/phlox/tvwebbrowser/browser/BrowserControllerEventsTest.kt','    fun blockedAdsAreCountedWhenAdBlockingIsEnabled() {')
    # Other anchors already supplied and transformed by earlier overlays.

def verify(root):
    app=root/'app/src/main/java/com/phlox/tvwebbrowser'
    web=app/'webengine/webview'
    ex=(web/'WebViewEx.kt').read_text()
    core=(app/'browser/BrowserController.kt').read_text()
    assert 'postWhileOwned { callback.onBlockedAd(request.url) }' not in ex
    assert 'countBlocked(blockedTicket, request.url)' in ex
    assert 'postDelayed(blockedFlush, 250L)' in ex
    assert 'deliverBlocked(blockedRequests.newDocument())' in ex
    assert 'deliverBlocked(blockedRequests.retire())' in ex
    assert 'state.copy(blockedAds = tab.blockedAds)' in core
    assert 'if (isOpen) vb.vSiteSettings.render(state)' in (app/'activity/main/view/SitePanelView.kt').read_text()
    assert 'old.copy(blockedAds=state.blockedAds,blockedPopups=state.blockedPopups) == state' in (app/'activity/main/TvShell.kt').read_text()
