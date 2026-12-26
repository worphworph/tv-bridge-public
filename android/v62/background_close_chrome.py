"""Close exact nonselected remote tabs without opening/hiding native chrome."""
from pathlib import Path

def once(s,old,new):
    assert s.count(old)==1,(old[:140],s.count(old))
    return s.replace(old,new,1)

def plan(s):
    s=once(s,'    /** Close background targets in descending original index, selected target last.',
        '''    companion object {
        /** Only an existing selected tab outside the exact close set can retain chrome. */
        fun <T:Any> preservesSelection(selected:T?, targets:List<T>):Boolean =
            selected!=null && targets.isNotEmpty() && targets.none { it===selected }
    }

    fun backgroundOnly():Boolean {
        check(planned)
        return preservesSelection(selected,targets.map{it.tab})
    }

    /** Close background targets in descending original index, selected target last.''')
    return s

def activity(s):
    s=once(s,'''        // Prepare chrome once, not once per tab. This is the only suspension before mutations.
        val ready = kotlinx.coroutines.withTimeoutOrNull(1200L) {''','''        // If every exact target is nonselected, no page navigation/input is
        // involved. Leave already visible chrome, page and focus alone.
        val preserveChrome = shell is TvShell && snapshot.backgroundOnly()
        val ready = if (preserveChrome) shell.bridgeBackgroundCloseAllowed()
        else kotlinx.coroutines.withTimeoutOrNull(1200L) {''')
    s=once(s,'''        shell.showPage()
        for (target in snapshot.ordered()) {''','''        if (!preserveChrome) shell.showPage()
        for (target in snapshot.ordered()) {''')
    s=once(s,'''            var home: com.phlox.tvwebbrowser.model.BrowserTab? = null
            var failed = false''','''            val previewState=if(preserveChrome) shell.bridgeBackgroundClosePreview(target.tab) else 0
            var home: com.phlox.tvwebbrowser.model.BrowserTab? = null
            var failed = false''')
    s=once(s,'''            val gone = live.none { it === target.tab }
            val verified = gone && snapshot.closed''','''            val gone = live.none { it === target.tab }
            if(gone&&preserveChrome&&previewState!=0) shell.bridgeBackgroundClosePreviewRemoved(previewState)
            val verified = gone && snapshot.closed''')
    s=once(s,'''                val backgroundTab = action == "tabs.open" && a.optBoolean("background", false)
                if (!backgroundTab && action in setOf''','''                val backgroundTab = action == "tabs.open" && a.optBoolean("background", false)
                // Resolve the exact close guard before any page-preparation UI action.
                val guardedClose=if(action=="tabs.close"){
                    val target=controller.tabsStates.getOrNull(a.getInt("index")) ?: error("tab_not_found")
                    require(BridgeGeneratedPage.publicUrl(target.url)==a.getString("tab_url")) {"tab_changed"}
                    require(!target.incognito) {"profile_unavailable"}
                    target
                } else null
                val preserveCloseChrome=guardedClose!=null && shell is TvShell &&
                    BridgeCloseBatch.preservesSelection(controller.currentTab.value,listOf(guardedClose))
                if(preserveCloseChrome && guardedClose?.pinned!=true)
                    require(shell.bridgeBackgroundCloseAllowed()) {"browser_overlay_blocks_input"}
                if (!backgroundTab && !preserveCloseChrome && guardedClose?.pinned!=true && action in setOf''')
    s=once(s,'''                        } else {
                            shell.showPage()
                            if (action == "tabs.select") controller.changeTab(tab) else controller.closeTab(tab)
                        }''','''                        } else if (action=="tabs.close" && preserveCloseChrome) {
                            require(tab===guardedClose && tab!==controller.currentTab.value) {"tab_changed"}
                            val previewState=shell.bridgeBackgroundClosePreview(tab)
                            controller.closeTab(tab)
                            if(tab !in controller.tabsStates && previewState!=0)
                                shell.bridgeBackgroundClosePreviewRemoved(previewState)
                        } else {
                            shell.showPage()
                            if (action == "tabs.select") controller.changeTab(tab) else controller.closeTab(tab)
                        }''')
    return s

def interface(s):
    return once(s,'    fun bridgePreparePageInput(): String = "ready"','''    fun bridgePreparePageInput(): String = "ready"
    fun bridgeBackgroundCloseAllowed():Boolean=false
    fun bridgeBackgroundClosePreview(tab:BrowserTab):Int=0
    fun bridgeBackgroundClosePreviewRemoved(state:Int) {}''')

def shell(s):
    return once(s,'    override fun bridgePreparePageInput(): String {','''    /** Read-only guard: ordinary page or unobstructed chrome only.
     * Never dismiss protected UI or access/change page input for a background close. */
    override fun bridgeBackgroundCloseAllowed():Boolean =
        bridgeCaptureReady() && BridgeRuntime.readerAllowed(activity) &&
            !vb.vTabs.isMovingTab && !homeImeVisible() && !bridgeDrawerOffered &&
            !vb.vBarLayoutEditor.isVisible && !vb.vAddressSuggestions.isVisible

    override fun bridgeBackgroundClosePreview(tab:BrowserTab):Int {
        if(!vb.rlActionBar.isVisible || tabByTitleIndex(vb.vTabs.current)!==tab)return 0
        return if(vb.vTabs.hasFocus()) 2 else 1
    }

    override fun bridgeBackgroundClosePreviewRemoved(state:Int) {
        // Only the disappearing preview is repaired. A surviving focused
        // chrome control/tab is never disturbed. The active engine is unchanged.
        val selected=controller.currentTab.value ?: return
        if(!vb.rlActionBar.isVisible||menuOverlayClosing)return
        vb.vTabs.resetPreview()
        if(state==2)vb.vTabs.focusTab(selected)
        uiHandler.removeCallbacks(displayThumbnailRunnable)
        vb.vActionBar.setAddressBoxText(controller.currentTabState.value.url)
        if(menuOverlayCapture==null)showPreview(selected)
    }

    override fun bridgePreparePageInput(): String {''')

def test(s):
    pos=s.rfind('}')
    return s[:pos]+'''    @Test fun onlyExactNonselectedCloseKeepsChrome() {
        val a=Tab("same");val b=Tab("same");val c=Tab("another")
        val p=plan(listOf(a,b,c),a)
        assertNull(p.plan(listOf(guard(1,b),guard(2,c))))
        assertTrue(p.backgroundOnly())
        val order=p.ordered()
        assertTrue(p.closed(order[0],listOf(a,b),a))
        assertTrue(p.closed(order[1],listOf(a),a))
        val mixed=plan(listOf(a,b,c),a)
        assertNull(mixed.plan(listOf(guard(0,a),guard(2,c))))
        assertFalse(mixed.backgroundOnly())
        assertTrue(BridgeCloseBatch.preservesSelection(a,listOf(b)))
        assertFalse(BridgeCloseBatch.preservesSelection(a,listOf(a)))
        assertFalse(BridgeCloseBatch.preservesSelection(a,listOf(a,b)))
        assertFalse(BridgeCloseBatch.preservesSelection<Tab>(null,listOf(a)))
        assertFalse(BridgeCloseBatch.preservesSelection(a,emptyList()))
    }
'''+s[pos:]

def apply(root):
    root=Path(root)
    main=root/'app/src/main/java/com/phlox/tvwebbrowser/activity/main'
    tests=root/'app/src/test/java/com/phlox/tvwebbrowser/activity/main'
    for p,fn in ((main/'BridgeCloseBatch.kt',plan),(main/'MainActivity.kt',activity),(main/'BrowserShell.kt',interface),
                 (main/'TvShell.kt',shell),(tests/'BridgeCloseBatchTest.kt',test)):
        p.write_text(fn(p.read_text()))
