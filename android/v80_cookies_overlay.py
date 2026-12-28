"""V80: third-party WebView cookies, global opt-in and exact-host overrides."""
from pathlib import Path
import shutil

def apply(root, here):
    app=Path(root)/'app/src/main'
    pkg=app/'java/com/phlox/tvwebbrowser'
    def patch(path, old, new):
        src=path.read_text()
        if src.count(old)!=1: raise ValueError('V80 cookie anchor changed: '+str(path)+': '+old[:100])
        path.write_text(src.replace(old,new,1))
    web=pkg/'webengine/webview/WebViewEx.kt'
    patch(web,'    init {\n        with(settings) {','    init {\n        BridgeThirdPartyCookies.bind(this, profile, isolatedGenerated)\n        with(settings) {')
    patch(web,'    private fun loadBridgeUrl(url: String) {\n        bridgeScriptlets.prepare(url)','    private fun loadBridgeUrl(url: String) {\n        BridgeThirdPartyCookies.applyFor(this, url)\n        bridgeScriptlets.prepare(url)')
    patch(web,'    override fun reload() {\n        bridgeScriptlets.prepare(url)','    override fun reload() {\n        BridgeThirdPartyCookies.applyFor(this, url)\n        bridgeScriptlets.prepare(url)')
    patch(web,'    override fun goBack() {\n        val history = copyBackForwardList()','    override fun goBack() {\n        val history = copyBackForwardList()\n        BridgeThirdPartyCookies.applyFor(this, if (history.currentIndex > 0) history.getItemAtIndex(history.currentIndex - 1)?.url else url)')
    patch(web,'    override fun goForward() {\n        val history = copyBackForwardList()','    override fun goForward() {\n        val history = copyBackForwardList()\n        BridgeThirdPartyCookies.applyFor(this, if (history.currentIndex + 1 < history.size) history.getItemAtIndex(history.currentIndex + 1)?.url else url)')
    patch(web,'    fun bridgePrepareRestoredPage(url: String) {\n        val restored = Uri.parse(url)','    fun bridgePrepareRestoredPage(url: String) {\n        BridgeThirdPartyCookies.applyFor(this, url)\n        val restored = Uri.parse(url)')
    patch(web,'                if (request.isForMainFrame) bridgeScriptlets.prepare(url)','                if (request.isForMainFrame) {\n                    BridgeThirdPartyCookies.applyFor(this@WebViewEx, url)\n                    bridgeScriptlets.prepare(url)\n                }')
    patch(web,'                super.onPageStarted(view, url, favicon)','                BridgeThirdPartyCookies.applyFor(this@WebViewEx, url)\n                super.onPageStarted(view, url, favicon)')
    patch(web,'        val result = super.restoreState(inState)','        BridgeThirdPartyCookies.applyFor(this, null)\n        val result = super.restoreState(inState)\n        BridgeThirdPartyCookies.applyFor(this, url)')
    shutil.copyfile(Path(here)/'BridgeThirdPartyCookies.kt',web.parent/'BridgeThirdPartyCookies.kt')
    # Explicit engine capability, no change to Gecko policy or exhaustive enum consumers.
    factory=Path(root)/'app/common/src/main/java/com/phlox/tvwebbrowser/webengine/WebEngineFactory.kt'
    patch(factory,'    fun supportsIncognito(): Boolean = selectedProvider()?.callback?.supportsIncognito() == true','    fun supportsThirdPartyCookies(): Boolean = selectedProvider()?.name == "WebView"\n\n    fun supportsIncognito(): Boolean = selectedProvider()?.callback?.supportsIncognito() == true')
    settings=pkg/'activity/main/SettingsNavigator.kt'
    patch(settings,'AD_BLOCK, TRACKING_PROTECTION, FILTER_LIST','AD_BLOCK, TRACKING_PROTECTION, THIRD_PARTY_COOKIES, FILTER_LIST')
    patch(settings,'            Key.TRACKING_PROTECTION -> store.trackingProtection = !store.trackingProtection','''            Key.TRACKING_PROTECTION -> store.trackingProtection = !store.trackingProtection
            Key.THIRD_PARTY_COOKIES -> {
                val cookies = com.phlox.tvwebbrowser.webengine.webview.BridgeThirdPartyCookies
                if (com.phlox.tvwebbrowser.webengine.WebEngineFactory.supportsThirdPartyCookies() && !cookies.privateMode())
                    cookies.setGlobal(context, !cookies.global(context))
            }''')
    patch(settings,'        if (!tvUi && store.adBlockEnabled) sections += Section(string(R.string.settings_group_filter_lists), filterListRows())','''        val cookiePolicy = com.phlox.tvwebbrowser.webengine.webview.BridgeThirdPartyCookies
        val cookieRow = if (com.phlox.tvwebbrowser.webengine.WebEngineFactory.supportsThirdPartyCookies()) {
            if (cookiePolicy.privateMode()) Row.Info(Key.THIRD_PARTY_COOKIES, string(R.string.bridge_third_party_cookies), string(R.string.bridge_cookies_private))
            else Row.Toggle(Key.THIRD_PARTY_COOKIES, string(R.string.bridge_third_party_cookies),
                string(R.string.bridge_cookies_global_summary), cookiePolicy.global(context))
        } else Row.Info(Key.THIRD_PARTY_COOKIES, string(R.string.bridge_third_party_cookies), string(R.string.bridge_cookies_unsupported))
        sections += Section(string(R.string.bridge_cookies_section), listOf(cookieRow))
        if (!tvUi && store.adBlockEnabled) sections += Section(string(R.string.settings_group_filter_lists), filterListRows())''')
    # Reuse exactly the native site-view row design, immediately before Clear site data.
    layout=app/'res/layout/view_site_settings.xml'
    import copy, xml.etree.ElementTree as ET
    A='{http://schemas.android.com/apk/res/android}'
    for prefix, uri in [('android',A[1:-1]),('app','http://schemas.android.com/apk/res-auto'),('tools','http://schemas.android.com/tools')]:
        ET.register_namespace(prefix,uri)
    tree=ET.parse(layout,parser=ET.XMLParser(target=ET.TreeBuilder(insert_comments=True)))
    rows=next(e for e in tree.getroot().iter() if e.attrib.get(A+'id')=='@+id/llRows')
    for sourceId in ('vSiteViewSeparator','llSiteView'):
        row=copy.deepcopy(next(e for e in rows if e.attrib.get(A+'id')=='@+id/'+sourceId))
        for elem in row.iter():
            for key,value in list(elem.attrib.items()):
                elem.attrib[key]=value.replace('SiteView','ThirdPartyCookies').replace('@string/site_view','@string/bridge_third_party_cookies') if value=='@string/site_view' else value.replace('SiteView','ThirdPartyCookies').replace('@drawable/ic_site_view','@drawable/ic_lock').replace('@string/site_view_default','@string/bridge_cookies_inherit')
                if value=='Desktop': elem.attrib[key]='@string/bridge_cookies_block'
        rows.append(row)
    # The upstream Clear-data section had a thick 4dp divider, not a
    # duplicated cookie divider. Match the exact native single-line role.
    rootView=tree.getroot()
    clearDivider=next(e for e in rootView if e.attrib.get(A+'id')=='@+id/vClearDataSeparator')
    single=copy.deepcopy(next(e for e in rows if e.attrib.get(A+'id')=='@+id/vSiteViewSeparator'))
    single.attrib[A+'id']='@+id/vClearDataSeparator'
    position=list(rootView).index(clearDivider)
    rootView.remove(clearDivider);rootView.insert(position,single)
    tree.write(layout,encoding='utf-8',xml_declaration=True)
    view=pkg/'activity/main/view/SiteSettingsView.kt'
    patch(view,'        fun chooseSiteView()','        fun chooseSiteView()\n        fun chooseThirdPartyCookies(host: String, onSaved: (com.phlox.tvwebbrowser.webengine.webview.BridgeThirdPartyCookies.Choice, Boolean) -> Unit) {}')
    for old,new in [
      ('vb.llSiteView, vb.llPlayer, vb.llClearData','vb.llSiteView, vb.llPlayer, vb.llThirdPartyCookies, vb.llClearData'),
      ('vb.ivSiteView, vb.ivPlayer, vb.ivClearData','vb.ivSiteView, vb.ivPlayer, vb.ivThirdPartyCookies, vb.ivClearData'),
      ('vb.llSiteViewText, vb.llPlayerText,','vb.llSiteViewText, vb.llPlayerText, vb.llThirdPartyCookiesText,'),
      ('vb.tvSiteViewTitle, vb.tvPlayerTitle,','vb.tvSiteViewTitle, vb.tvPlayerTitle, vb.tvThirdPartyCookiesTitle,'),
      ('vb.tvSiteViewCaption, vb.tvPlayerCaption,','vb.tvSiteViewCaption, vb.tvPlayerCaption, vb.tvThirdPartyCookiesCaption,'),
      ('vb.tvSiteViewValue, vb.tvPlayerValue)','vb.tvSiteViewValue, vb.tvPlayerValue, vb.tvThirdPartyCookiesValue)'),
      ('vb.ivSiteViewChevron, vb.ivPlayerChevron)','vb.ivSiteViewChevron, vb.ivPlayerChevron, vb.ivThirdPartyCookiesChevron)'),
      ('        vb.llPlayer.setOnClickListener { callback?.chooseSitePlayer() }','        vb.llPlayer.setOnClickListener { callback?.chooseSitePlayer() }\n        vb.llThirdPartyCookies.setOnClickListener {\n            val host = renderedCookieHost ?: return@setOnClickListener\n            callback?.chooseThirdPartyCookies(host) { choice, global ->\n                if (renderedCookieHost == host) {\n                    val matches = renderCookieMode(host, true, false, global, choice)\n                    com.phlox.tvwebbrowser.activity.main.view.BridgeCookieChoiceDialog.recordRender(choice, matches, isAttachedToWindow, isShown)\n                }\n            }\n        }'),
      ('        val clearData = if (state.siteDataClearable','''        refreshCookieMode(state.host, state.tabIdentity)
        val clearData = if (state.siteDataClearable'''),
      ('val shown = rows.filter { it.visibility == VISIBLE }','val shown = rows.filter { it.visibility == VISIBLE && it.isFocusable }'),
      ('row == vb.llSiteView || row == vb.llPlayer)','row == vb.llSiteView || row == vb.llPlayer || row == vb.llThirdPartyCookies)')
    ]: patch(view,old,new)
    # Explicit render contract used by the real click->store->row integration test.
    patch(view,'    /** "Connection is secure"', '''    private var renderedCookieHost: String? = null
    private var renderedCookieTabIdentity: Int? = null
    fun refreshCookieMode(host: String, tabIdentity: Int, force: Boolean = false) {
        val cookies = com.phlox.tvwebbrowser.webengine.webview.BridgeThirdPartyCookies
        val key = cookies.hostKey(host)
        if (!force && renderedCookieHost == key && renderedCookieTabIdentity == tabIdentity) return
        renderedCookieTabIdentity = tabIdentity
        val supported = com.phlox.tvwebbrowser.webengine.WebEngineFactory.supportsThirdPartyCookies()
        val privateMode = cookies.privateMode()
        renderCookieMode(host, supported, privateMode, cookies.global(context), cookies.choice(context, key))
    }

    fun renderCookieMode(host: String, supported: Boolean, privateMode: Boolean, global: Boolean,
                         choice: com.phlox.tvwebbrowser.webengine.webview.BridgeThirdPartyCookies.Choice): Boolean {
        val cookies = com.phlox.tvwebbrowser.webengine.webview.BridgeThirdPartyCookies
        renderedCookieHost = cookies.hostKey(host)
        val showCookies = variant == Variant.PANEL && renderedCookieHost != null
        BridgeAdaptiveMenus.setVisibility(vb.llThirdPartyCookies, if (showCookies) VISIBLE else GONE)
        BridgeAdaptiveMenus.setVisibility(vb.vThirdPartyCookiesSeparator, vb.llThirdPartyCookies.visibility)
        val effective = cookies.effective(global, choice, privateMode, showCookies)
        val policyText = if (effective) R.string.bridge_cookies_allow else R.string.bridge_cookies_block
        val selectedText = when {
            privateMode -> R.string.bridge_cookies_block
            choice == com.phlox.tvwebbrowser.webengine.webview.BridgeThirdPartyCookies.Choice.INHERIT -> R.string.bridge_cookies_global_value
            choice == com.phlox.tvwebbrowser.webengine.webview.BridgeThirdPartyCookies.Choice.ALLOW -> R.string.bridge_cookies_allow
            else -> R.string.bridge_cookies_block
        }
        vb.tvThirdPartyCookiesValue.setText(selectedText)
        vb.tvThirdPartyCookiesCaption.text = when {
            !supported -> context.getString(R.string.bridge_cookies_unsupported)
            privateMode -> context.getString(R.string.bridge_cookies_private)
            choice == com.phlox.tvwebbrowser.webengine.webview.BridgeThirdPartyCookies.Choice.INHERIT ->
                context.getString(R.string.bridge_cookies_inherited_effect, context.getString(policyText))
            else -> context.getString(R.string.site_view_of_site)
        }
        if (!supported) vb.tvThirdPartyCookiesValue.text = "—"
        vb.llThirdPartyCookies.isEnabled = supported && !privateMode
        vb.llThirdPartyCookies.isFocusable = supported && !privateMode
        vb.tvThirdPartyCookiesValue.requestLayout()
        vb.tvThirdPartyCookiesValue.invalidate()
        vb.llThirdPartyCookies.requestLayout()
        vb.llThirdPartyCookies.postInvalidateOnAnimation()
        return vb.tvThirdPartyCookiesValue.text.toString() == (if (supported) context.getString(selectedText) else "—")
    }

    /** "Connection is secure"''')
    # Preserve compact normal row heights, but do not compress text in a short viewport.
    patch(view,'            Variant.PANEL -> {}','''            Variant.PANEL -> {
                val rowInset = (4 * resources.displayMetrics.density + .5f).toInt()
                val bottomInset = (6 * resources.displayMetrics.density + .5f).toInt()
                setPaddingRelative(paddingStart, paddingTop, paddingEnd, paddingBottom + bottomInset)
                for (row in rows) {
                    row.minimumHeight = px(R.dimen.ds_panel_row_height)
                    row.updateLayoutParams { height = android.view.ViewGroup.LayoutParams.WRAP_CONTENT }
                    row.setPaddingRelative(row.paddingStart, rowInset, row.paddingEnd, rowInset)
                }
            }''')
    # A wrap-content ScrollView retains the exact natural height when space is
    # available and measures its contents without squeezing the last rows when not.
    panelLayout=app/'res/layout/view_site_panel.xml'
    tree=ET.parse(panelLayout,parser=ET.XMLParser(target=ET.TreeBuilder(insert_comments=True)))
    rootView=tree.getroot()
    original=next(e for e in rootView if e.attrib.get(A+'id')=='@+id/vSiteSettings')
    pos=list(rootView).index(original)
    wrapper=ET.Element('ScrollView',{
        A+'id':'@+id/svSiteSettings',A+'layout_width':original.attrib[A+'layout_width'],
        A+'layout_height':'wrap_content',A+'background':original.attrib.pop(A+'background'),
        A+'elevation':original.attrib.pop(A+'elevation'),A+'clickable':'true',
        A+'focusable':'false',A+'descendantFocusability':'afterDescendants',
        A+'fillViewport':'false',A+'clipToOutline':'true',A+'scrollbars':'none',
        A+'overScrollMode':'never'})
    original.attrib[A+'layout_width']='match_parent'
    # Move adaptive background binding onto the wrapper with its original drawable.
    for tag in list(original):
        if tag.tag=='tag' and tag.attrib.get(A+'id')=='@id/bridge_adaptive_menu_roles':
            original.remove(tag);wrapper.append(tag)
    rootView.remove(original);wrapper.append(original);rootView.insert(pos,wrapper)
    tree.write(panelLayout,encoding='utf-8',xml_declaration=True)
    panel=pkg/'activity/main/view/SitePanelView.kt'
    patch(panel,'override val panel: View get() = vb.vSiteSettings','override val panel: View get() = vb.svSiteSettings')
    patch(panel,'        showUnder(anchor, resources.getDimensionPixelSize(R.dimen.ds_site_panel_gap), vb.vSiteSettings.firstRow)',
        '''        vb.svSiteSettings.scrollTo(0, 0)
        val bottomMargin = (6 * resources.displayMetrics.density + .5f).toInt()
        showUnder(anchor, resources.getDimensionPixelSize(R.dimen.ds_site_panel_gap), vb.vSiteSettings.firstRow, bottomMargin = bottomMargin)''')
    # Prior adaptive/overlay code may wrap the render delegation. Append a
    # separate event entry point without replacing that existing implementation.
    panelSource=panel.read_text()
    lastBrace=panelSource.rfind('}')
    if lastBrace<0 or panelSource[lastBrace+1:].strip(): raise ValueError('V83 panel class anchor')
    panel.write_text(panelSource[:lastBrace]+'    fun refreshCookieMode(host: String, tabIdentity: Int) = vb.vSiteSettings.refreshCookieMode(host, tabIdentity, force = true)\n'+panelSource[lastBrace:])
    shell=pkg/'activity/main/TvShell.kt'
    patch(shell,'        vb.vSitePanel.show(vb.vActionBar.anchorOf(BrowserAction.SITE_SETTINGS).view)',
        '        vb.vSitePanel.refreshCookieMode(controller.currentTabState.value.host, controller.currentTabState.value.tabIdentity)\n        vb.vSitePanel.show(vb.vActionBar.anchorOf(BrowserAction.SITE_SETTINGS).view)')
    patch(shell,'        override fun chooseSitePlayer() = this@TvShell.chooseSitePlayer()','''        override fun chooseSitePlayer() = this@TvShell.chooseSitePlayer()

        override fun chooseThirdPartyCookies(host: String, onSaved: (com.phlox.tvwebbrowser.webengine.webview.BridgeThirdPartyCookies.Choice, Boolean) -> Unit) {
            val cookies = com.phlox.tvwebbrowser.webengine.webview.BridgeThirdPartyCookies
            if (!com.phlox.tvwebbrowser.webengine.WebEngineFactory.supportsThirdPartyCookies() || cookies.privateMode()) return
            val tab = controller.currentTab.value ?: return
            val target = cookies.hostKey(host) ?: return
            if (cookies.hostKey(controller.currentTabState.value.host) != target) return
            val initial = cookies.choice(activity, target)
            com.phlox.tvwebbrowser.activity.main.view.BridgeCookieChoiceDialog.show(activity, initial) { selected ->
                // Persist the host the user actually selected, never a later redirect's host.
                val saved = !cookies.privateMode() && cookies.setChoice(activity, target, selected)
                val persisted = cookies.choice(activity, target)
                val current = controller.currentTabState.value
                val active = controller.currentTab.value === tab && cookies.hostKey(current.host) == target
                com.phlox.tvwebbrowser.activity.main.view.BridgeCookieChoiceDialog.record(initial, selected, persisted, saved, active)
                if (saved && active) {
                    // The native policy was already reapplied to the actual WebView; update the label now.
                    onSaved(persisted, cookies.global(activity))
                } else if (!saved) android.widget.Toast.makeText(activity, R.string.bridge_cookies_save_failed,
                    android.widget.Toast.LENGTH_SHORT).show()
            }
        }''')
    for locale, strings in {
      'values': {'bridge_third_party_cookies':'Third-party cookies','bridge_cookies_section':'Cookies','bridge_cookies_global_summary':'Allow third-party cookies in normal browsing. Individual sites can override this.','bridge_cookies_private':'Blocked in private profiles','bridge_cookies_unsupported':'Not supported by this engine','bridge_cookies_inherit':'Use global setting','bridge_cookies_global_value':'Global','bridge_cookies_inherited_effect':'Global: %1$s','bridge_cookies_save_failed':'Could not save the site setting','bridge_cookies_allow':'Allow','bridge_cookies_block':'Block'},
      'values-pl': {'bridge_third_party_cookies':'Ciasteczka stron trzecich','bridge_cookies_section':'Ciasteczka','bridge_cookies_global_summary':'Zezwalaj na ciasteczka stron trzecich w zwykłym trybie. Witryna może mieć własne ustawienie.','bridge_cookies_private':'Zablokowane w trybie prywatnym','bridge_cookies_unsupported':'Silnik nie obsługuje tej opcji','bridge_cookies_inherit':'Ustawienie globalne','bridge_cookies_global_value':'Globalne','bridge_cookies_inherited_effect':'Globalnie: %1$s','bridge_cookies_save_failed':'Nie udało się zapisać ustawienia witryny','bridge_cookies_allow':'Zezwalaj','bridge_cookies_block':'Blokuj'}
    }.items():
        path=app/'res'/locale/'strings.xml'
        extra=''.join('    <string name="'+k+'">'+v+'</string>\n' for k,v in strings.items())
        patch(path,'</resources>',extra+'</resources>')
    test=Path(root)/'app/src/test/java/com/phlox/tvwebbrowser/webengine/webview'
    test.mkdir(parents=True,exist_ok=True)
    shutil.copyfile(Path(here)/'BridgeThirdPartyCookiesTest.kt',test/'BridgeThirdPartyCookiesTest.kt')
    shutil.copyfile(Path(here)/'BridgeSitePanelLayoutTest.kt',test/'BridgeSitePanelLayoutTest.kt')
    shutil.copyfile(Path(here)/'BridgeCookieChoiceDialog.kt',view.parent/'BridgeCookieChoiceDialog.kt')
    shutil.copyfile(Path(here)/'BridgeCookieChoiceUiTest.kt',test/'BridgeCookieChoiceUiTest.kt')
