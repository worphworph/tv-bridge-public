"""One transactional-intent site group; reuse repository setters and reload once."""
def apply(root,here):
    p=root/'app/src/main/java/com/phlox/tvwebbrowser/browser/BrowserController.kt'
    s=p.read_text()
    anchor='    fun setSiteAdBlock(tab: BrowserTab, enabled: Boolean): Job? {'
    assert s.count(anchor)==1
    s=s.replace(anchor,'''    suspend fun bridgeAiApplySite(tab: BrowserTab, ads: Boolean?, popup: Int?,
                                 view: SiteView?, player: FullscreenPlayer?,
                                 clear: Set<SiteDataKind>, valid: () -> Boolean) {
        val host=hostNameOf(tab) ?: error("site_unavailable")
        fun checkSite() { require(valid() && currentTab.value===tab && hostNameOf(tab)==host) { "site_changed" } }
        checkSite()
        var reload=false
        if(popup!=null) {
            com.phlox.tvwebbrowser.activity.main.BridgeSiteLeases.clear(tab,"popups")
            com.phlox.tvwebbrowser.activity.main.BridgeSiteLeases.clear(tab,"dialogs")
            hostConfigs.setPopupBlockLevel(host,popup)
        }
        checkSite()
        if(player!=null)hostConfigs.setPlayer(host,player.takeUnless { it==config.defaultPlayer })
        checkSite()
        if(ads!=null) {
            if(tab.isWebEngineCreated)tab.webEngine.flushBlockedRequests()
            com.phlox.tvwebbrowser.activity.main.BridgeSiteLeases.clear(tab,"adblock")
            hostConfigs.setAdBlock(host,ads.takeUnless { it==config.adBlockEnabled })
            reload=true
        }
        checkSite()
        if(view!=null) {
            hostConfigs.setSiteView(host,view.takeUnless { it==defaultSiteViewOf(host) })
            reload=applySiteView(tab)||reload
        }
        checkSite()
        if(clear.isNotEmpty()) {
            WebEngineFactory.clearSiteData(AppContext.get(),host,clear)
            reload=true
        }
        publishState()
        checkSite()
        if(reload&&tab.isWebEngineCreated)tab.webEngine.reload()
    }

'''+anchor,1)
    p.write_text(s)
