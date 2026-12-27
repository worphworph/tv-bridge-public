"""One removable adapter for grouped settings and native menu navigation."""
from pathlib import Path
def apply(root,here):
    base=root/'app/src/main/java/com/phlox/tvwebbrowser/activity/main'
    def update(p,old,new):
        s=p.read_text()
        assert s.count(old)==1,(str(p),old,s.count(old))
        p.write_text(s.replace(old,new,1))
    (base/'BrowserAiControl.kt').write_bytes((here/'BrowserAiControl.kt').read_bytes())
    update(base/'SettingsNavigator.kt','    private fun sectionsOf(category: Category): List<Section> = when (category) {','''    internal fun browserAiSections(category: Category): List<Section> = sectionsOf(category)

    private fun sectionsOf(category: Category): List<Section> = when (category) {''')
    update(base/'view/SettingsScreenView.kt','    fun show(category: Category? = null) {','''    internal fun browserAiSettings(args: org.json.JSONObject): org.json.JSONObject =
        if (::navigator.isInitialized) com.phlox.tvwebbrowser.activity.main.BrowserAiControl.settings(navigator,args)
        else com.phlox.tvwebbrowser.activity.main.BrowserAiControl.rejection("settings_unavailable")

    fun show(category: Category? = null) {''')
    update(base/'BrowserShell.kt','    fun showPage()','''    fun bridgeAiControl(args: org.json.JSONObject): org.json.JSONObject =
        BrowserAiControl.rejection("interface_unavailable")

    fun showPage()''')
    update(base/'TvShell.kt','    override fun bridgeReaderReady(): Boolean =','''    override fun bridgeAiControl(args: org.json.JSONObject): org.json.JSONObject {
        if (!policy.settings) return BrowserAiControl.rejection("settings_unavailable")
        if (args.optString("mode") != "open") return vb.vSettingsScreen.browserAiSettings(args)
        val target = args.optString("target")
        if (target !in BrowserAiControl.menuTargets) return BrowserAiControl.rejection("invalid_target")
        val keys=args.keys().asSequence().toSet()
        if(keys != (when(target) { "settings" -> setOf("mode","target","group"); "site","site_data" -> setOf("mode","target","expected_url"); else -> setOf("mode","target") }))
            return BrowserAiControl.rejection("invalid_args")
        when(target) {
            "main" -> showMenuOverlay()
            "lower" -> showMenuOverlay { bridgePageTools.getChildAt(0)?.requestFocus() }
            "settings" -> showSettings(BrowserAiControl.category(args.optString("group"))
                ?: return BrowserAiControl.rejection("invalid_group"))
            "site" -> {
                if(controller.currentTabState.value.host.isBlank())return BrowserAiControl.rejection("site_unavailable")
                inBar { showSitePanel() }
            }
            "adblock" -> bridgeShowAdBlock()
            "filters" -> bridgeShowFilterLists()
            "bookmarks" -> inBar { showFavorites() }
            "downloads" -> inBar { showDownloads() }
            "history" -> showHistory()
            "site_data" -> {
                if(!controller.currentTabState.value.siteDataClearable)return BrowserAiControl.rejection("site_unavailable")
                host.clearSiteData()
            }
        }
        return BrowserAiControl.requested(target)
    }

    override fun bridgeReaderReady(): Boolean =''')
