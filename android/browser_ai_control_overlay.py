"""One removable adapter for grouped settings and native menu navigation."""
from pathlib import Path
def apply(root,here):
    base=root/'app/src/main/java/com/phlox/tvwebbrowser/activity/main'
    def update(p,old,new):
        s=p.read_text()
        assert s.count(old)==1,(str(p),old,s.count(old))
        p.write_text(s.replace(old,new,1))
    (base/'BrowserAiControl.kt').write_bytes((here/'BrowserAiControl.kt').read_bytes())
    # Permit only the native protected request in a private Chromium tab,
    # using the same isolated document adapter (not an extra WebView).
    webview=root/'app/src/main/java/com/phlox/tvwebbrowser/webengine/webview/WebViewWebEngine.kt'
    update(webview,'        if (tab.incognito || tab.loading || !tab.selected || com.phlox.tvwebbrowser.AppContext.kidsProfile)\n            return org.json.JSONObject().put("error", "document_unavailable")',
        '        val privateKeyAction=request.optString("action") in setOf("prepare_api_key","local_api_key","prepare_api_keys","local_api_keys")\n        if (tab.incognito != privateKeyAction || tab.loading || !tab.selected || com.phlox.tvwebbrowser.AppContext.kidsProfile)\n            return org.json.JSONObject().put("error", "document_unavailable")')
    update(webview,'            if (!tab.incognito && !com.phlox.tvwebbrowser.AppContext.kidsProfile &&\n                (!isolatedGenerated || com.phlox.tvwebbrowser.activity.main.BridgeConfig.read(activityContext)?.browserAiControl == true))\n                bridgeDocumentPort = com.phlox.tvwebbrowser.activity.main.BridgeWebViewDocument(webView)',
        '            if (!com.phlox.tvwebbrowser.AppContext.kidsProfile &&\n                ((!tab.incognito && !isolatedGenerated) || com.phlox.tvwebbrowser.activity.main.BridgeConfig.read(activityContext)?.browserAiControl == true))\n                bridgeDocumentPort = com.phlox.tvwebbrowser.activity.main.BridgeWebViewDocument(webView,tab.incognito)')

    controller=root/'app/src/main/java/com/phlox/tvwebbrowser/browser/BrowserController.kt'
    update(controller,'    private fun pageZoomOf(host: String): Int =','''    internal fun bridgeStoredPageZoom(tab: BrowserTab): Int? = pageHostOf(tab)?.let(::pageZoomOf)

    private fun pageZoomOf(host: String): Int =''')
    update(base/'SettingsNavigator.kt','    private fun sectionsOf(category: Category): List<Section> = when (category) {','''    internal fun browserAiSections(category: Category): List<Section> = sectionsOf(category)

    private fun sectionsOf(category: Category): List<Section> = when (category) {''')
    update(base/'view/SettingsScreenView.kt','    fun show(category: Category? = null) {','''    internal fun browserAiSettings(args: org.json.JSONObject): org.json.JSONObject =
        if (::navigator.isInitialized) com.phlox.tvwebbrowser.activity.main.BrowserAiControl.settings(navigator,args)
        else com.phlox.tvwebbrowser.activity.main.BrowserAiControl.rejection("settings_unavailable")

    fun show(category: Category? = null) {''')
    inline=base/'view/InlineAddressCompletion.kt'
    update(inline,'    fun replaceText(text: String) {','    fun replaceText(text: String, notifyTyped: Boolean = true) {')
    update(inline,'        if (active) onTyped(text)','        if (active && notifyTyped) onTyped(text)')
    suggestions=base/'AddressSuggestions.kt'
    update(suggestions,'    /** The text of the field changed: the rows follow it */','''    /** Remote edits are exact drafts, not typing: clear stale suggestion work without discarding history. */
    internal fun quietDraft(text: String) {
        searchJob?.cancel()
        suggestJob?.cancel()
        initialText = text
        query = text
        pages = emptyList()
        searches = emptyList()
        asking = false
        render(emptyList())
    }

    /** The text of the field changed: the rows follow it */''')
    # Test the actual upstream completion/suggestion classes on the pinned source.
    testbase=root/'app/src/test/java/com/phlox/tvwebbrowser/activity/main'
    update(testbase/'view/InlineAddressCompletionTest.kt','    @Test\n    fun theRestOfTheAddressIsAddedAndSelected() {','''    @Test
    fun remoteDraftIsExactAndDoesNotTriggerSuggestions() {
        completion.start()
        type("yo")
        val before=typed.toList()
        completion.replaceText("https://example.org",notifyTyped=false)
        idle()
        assertField("https://example.org",19,19)
        assertEquals(before,typed)
        assertNull(completion.urlFor("https://example.org"))
        type("/test")
        assertEquals("https://example.org/test",typed.last())
    }

    @Test
    fun theRestOfTheAddressIsAddedAndSelected() {''')
    update(testbase/'AddressSuggestionsTest.kt','    @Test\n    fun visitsOfAUrlMakeOneEntryWithTheLatestTitle() {','''    @Test
    fun remoteDraftClearsSuggestionsWithoutAskingEngine() {
        val engine=FakeEngine { listOf(it+" test") }
        val suggestions=suggestions(engine,visit("https://example.org","Example Domain"))
        suggestions.start("")
        suggestions.query("example")
        val asked=engine.asked.toList()
        suggestions.quietDraft("https://example.org")
        assertEquals(asked,engine.asked)
        assertTrue(rendered.last().isEmpty())
        suggestions.query("alpha")
        assertTrue("alpha" in engine.asked)
        suggestions.stop()
    }

    @Test
    fun visitsOfAUrlMakeOneEntryWithTheLatestTitle() {''')
    (testbase/'BridgeDocumentReplyScopeTest.kt').write_bytes((here/'BridgeDocumentReplyScopeTest.kt').read_bytes())
    bar=base/'view/ActionBar.kt'
    update(bar,'    fun isEditingAddress(): Boolean = editing','''    internal fun bridgeAiAddressDraft(): String =
        if(editing)vb.etUrl.text.toString() else BridgeDisplayText.editableAddress(rawAddress)

    internal fun bridgeAiEditAddress(expected: String, start: Int, end: Int, text: String): Int? {
        val before=bridgeAiAddressDraft()
        if(before!=expected||start !in 0..end||end>before.length)return null
        val editingText=before.replaceRange(start,end,text)
        if(editingText.length>BridgeDisplayText.ADDRESS_EDITOR_LIMIT||editingText.any{it.isISOControl()})return null
        if(!editing)startEditing(selectAllLater=false,showKeyboard=false)
        if(vb.etUrl.text.toString()!=before)return null
        suggestions?.quietDraft(editingText)
        suggestionsView?.clearHighlight()
        val completion=inlineCompletion
        if(completion!=null)completion.replaceText(editingText,notifyTyped=false)
        else vb.etUrl.setText(editingText)
        vb.etUrl.setSelection((start+text.length).coerceAtMost(vb.etUrl.length()))
        return if(vb.etUrl.text.toString()==editingText)editingText.length else null
    }

    fun isEditingAddress(): Boolean = editing''')
    update(bar,'    private fun startEditing(selectAllLater: Boolean) {',
        '    private fun startEditing(selectAllLater: Boolean, showKeyboard: Boolean = true) {')
    update(bar,'        imm.showSoftInput(vb.etUrl, InputMethodManager.SHOW_IMPLICIT)',
        '        if(showKeyboard)imm.showSoftInput(vb.etUrl, InputMethodManager.SHOW_IMPLICIT)')
    update(base/'BrowserShell.kt','    fun showPage()','''    fun bridgeAiControl(args: org.json.JSONObject): org.json.JSONObject =
        BrowserAiControl.rejection("interface_unavailable")
    suspend fun bridgeAiAddress(args: org.json.JSONObject): org.json.JSONObject =
        BrowserAiControl.rejection("interface_unavailable")

    fun showPage()''')
    update(base/'TvShell.kt','    override fun bridgeReaderReady(): Boolean =','''    override fun bridgeAiControl(args: org.json.JSONObject): org.json.JSONObject {
        if (!policy.settings) return BrowserAiControl.rejection("settings_unavailable")
        val mode=args.optString("mode")
        if(mode=="state"){
            if(args.keys().asSequence().toSet()!=setOf("mode"))return BrowserAiControl.rejection("invalid_args")
            val panels=org.json.JSONArray()
            for((name,view) in listOf("settings" to vb.vSettingsScreen,"site" to vb.vSitePanel,
                "bookmarks" to vb.vBookmarksPanel,"downloads" to vb.vDownloadsPanel,
                "download_screen" to vb.vDownloadsScreen,"history" to vb.vHistoryScreen,
                "send" to vb.vSendScreen,"videos" to vb.vVideosPanel,"tab_menu" to vb.vTabMenu,
                "popup_menu" to vb.vPopupMenu,"find" to vb.vFindBar,"player" to vb.vPlayerScreen,
                "video_choice" to vb.vVideoChoice,"cursor_menu" to vb.vCursorMenu))
                if(view.isVisible)panels.put(name)
            if(bridgeDrawer?.opened==true)panels.put("tab_drawer")
            return org.json.JSONObject().put("state","completed").put("interface",
                org.json.JSONObject().put("chrome_visible",vb.rlActionBar.isVisible&&!menuOverlayClosing)
                    .put("transitioning",menuOverlayClosing||menuOverlayCapture!=null)
                    .put("media_fullscreen",fullscreen||vb.vPlayerScreen.isOpen)
                    .put("page_visible",vb.flWebViewContainer.isVisible&&!isPageUnderOverlay())
                    .put("panels",panels))
        }
        if(mode=="close"){
            val target=args.optString("target")
            if(args.keys().asSequence().toSet()!=setOf("mode","target")||
                target !in setOf("settings","main"))return BrowserAiControl.rejection("invalid_target")
            if(fullscreen||vb.vPlayerScreen.isOpen||vb.vVideoChoice.isOpen||videoMode.isActive||!BridgeRuntime.readerAllowed(activity))return BrowserAiControl.rejection("local_blocked")
            if(target=="settings"){
                vb.vSettingsScreen.hide()
            }else{
                if(bridgeDrawer?.opened==true)bridgeCloseDrawer(false)
                vb.vSettingsScreen.hide()
                vb.vHistoryScreen.hide()
                vb.vDownloadsScreen.hide()
                vb.vSendScreen.hide()
                findInPage.close()
                if(vb.rlActionBar.isVisible)hideMenuOverlay()
                else focusPage()
            }
            return BrowserAiControl.requested(target)
        }
        if (mode != "open") return vb.vSettingsScreen.browserAiSettings(args)
        if(fullscreen||vb.vPlayerScreen.isOpen||vb.vVideoChoice.isOpen||videoMode.isActive||!BridgeRuntime.readerAllowed(activity))return BrowserAiControl.rejection("local_blocked")
        val target = args.optString("target")
        if (target !in BrowserAiControl.menuTargets) return BrowserAiControl.rejection("invalid_target")
        val keys=args.keys().asSequence().toSet()
        if(keys != (when(target) { "settings" -> setOf("mode","target","group"); "site","site_data" -> setOf("mode","target","expected_url"); else -> setOf("mode","target") }))
            return BrowserAiControl.rejection("invalid_args")
        if(bridgeDrawer?.opened==true)bridgeCloseDrawer(false)
        when(target) {
            "main" -> if (!vb.rlActionBar.isVisible || menuOverlayClosing) showMenuOverlay() else Unit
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

    override suspend fun bridgeAiAddress(args: org.json.JSONObject): org.json.JSONObject {
        if(!policy.settings||fullscreen||vb.vPlayerScreen.isOpen||vb.vVideoChoice.isOpen||videoMode.isActive||!BridgeRuntime.readerAllowed(activity))
            return BrowserAiControl.rejection("local_blocked")
        val tab=controller.currentTab.value ?: return BrowserAiControl.rejection("no_active_tab")
        if(tab.incognito||tab.loading||!activity.hasWindowFocus())return BrowserAiControl.rejection("browser_unavailable")
        val value=vb.vActionBar.bridgeAiAddressDraft()
        val op=args.optString("operation")
        val keys=args.keys().asSequence().toSet()
        if(op=="read"){
            if(keys!=setOf("mode","operation"))return BrowserAiControl.rejection("invalid_args")
            val uri=android.net.Uri.parse(value)
            val redacted=uri.userInfo!=null||uri.host=="accounts.google.com"||
                Regex("(?i)([?&#])(?:code|token|api[_-]?key|access_token|id_token|password|secret|session_state|oauth_token)=").containsMatchIn(value)
            val state=org.json.JSONObject().put("editing",vb.vActionBar.isEditingAddress()).put("redacted",redacted)
            if(!redacted)state.put("text",value)
            return org.json.JSONObject().put("state","completed").put("address",state)
        }
        if(op=="copy"){
            if(keys!=setOf("mode","operation")||value.isEmpty())return BrowserAiControl.rejection("invalid_args")
            host.copyToClipboard(value)
            return org.json.JSONObject().put("state","completed").put("copied_chars",value.length)
        }
        if(op !in setOf("set","replace"))return BrowserAiControl.rejection("invalid_operation")
        val expected=if(op=="set")setOf("mode","operation","expected_address","text") else
            setOf("mode","operation","expected_address","text","start","end")
        if(keys!=expected||args.optString("expected_address")!=value)return BrowserAiControl.rejection("address_changed")
        val start=if(op=="set")0 else args.optInt("start",-1)
        val end=if(op=="set")value.length else args.optInt("end",-1)
        val text=args.getString("text")
        if(start<0||end<start||end>value.length||text.length>2048||text.any{it.isISOControl()})
            return BrowserAiControl.rejection("invalid_args")
        // Do not close a pending settings or local confirmation pane to access the bar.
        if(listOf(vb.vSettingsScreen,vb.vDownloadsScreen,vb.vHistoryScreen,vb.vSendScreen).any{it.isVisible})
            return BrowserAiControl.rejection("close_menu_first")
        if(bridgeDrawer?.opened==true)bridgeCloseDrawer(false)
        if(!vb.rlActionBar.isVisible||menuOverlayClosing||menuOverlayCapture!=null){
            val shown=kotlinx.coroutines.CompletableDeferred<Boolean>()
            showMenuOverlay{shown.complete(true)}
            if(kotlinx.coroutines.withTimeoutOrNull(1800L){shown.await()}!=true)
                return BrowserAiControl.rejection("address_unavailable")
        }
        if(controller.currentTab.value!==tab||!activity.hasWindowFocus()||!BridgeRuntime.readerAllowed(activity))
            return BrowserAiControl.rejection("address_changed")
        vb.vSitePanel.hide()
        vb.vTabMenu.hide()
        vb.vPopupMenu.hide()
        vb.vBookmarksPanel.hide()
        vb.vDownloadsPanel.hide()
        vb.vVideosPanel.hide()
        val length=vb.vActionBar.bridgeAiEditAddress(value,start,end,text)
            ?: return BrowserAiControl.rejection("address_changed")
        return org.json.JSONObject().put("state","completed").put("edited_chars",length).put("navigation_requested",false)
    }

    override fun bridgeReaderReady(): Boolean =''')
