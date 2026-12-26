"""Create a lazy authored preview without disturbing a known benign native UI."""
from pathlib import Path

def once(s,a,b):
    assert s.count(a)==1,(a[:90],s.count(a))
    return s.replace(a,b,1)

def interface(s):
    return once(s,'    fun bridgeReaderReady(): Boolean = true','''    fun bridgeGeneratedPreviewRoute(ownedHome: Boolean): BridgeGeneratedPreviewUiPolicy.Route =
        if (bridgeReaderReady()) BridgeGeneratedPreviewUiPolicy.Route.FOREGROUND
        else BridgeGeneratedPreviewUiPolicy.Route.BLOCKED
    fun bridgeReaderReady(): Boolean = true''')

def shell(s):
    return once(s,'    override fun bridgeReaderReady(): Boolean =','''    internal fun bridgeGeneratedHomeInteraction(): Boolean =
        homeImeReturn.hasPending() || homeImeRestoreOwner != null || homeLogicalDetailsOpen || homeLogicalDetailsPending

    override fun bridgeGeneratedPreviewRoute(ownedHome: Boolean): BridgeGeneratedPreviewUiPolicy.Route {
        val addressEditing = vb.vActionBar.isEditingAddress()
        val ordinaryMoreMenu = vb.vPopupMenu.isActivatedAnchor(vb.vActionBar.moreButton)
        val blocked = policy.kids || fullscreen || takesDpad() || vb.vTabs.isMovingTab ||
            bridgeDrawer?.opened == true || bridgeDrawerOffered ||
            (vb.vPopupMenu.isVisible && !ordinaryMoreMenu) ||
            listOf(vb.vFindBar, vb.vSitePanel, vb.vBookmarksPanel, vb.vDownloadsPanel,
                vb.vVideosPanel, vb.vDownloadsScreen, vb.vHistoryScreen, vb.vSendScreen,
                vb.vSettingsScreen, vb.vBarLayoutEditor, vb.vPlayerScreen, vb.vVideoChoice,
                vb.vCursorMenu, vb.progressBarGeneric).any { it.isVisible } ||
            (vb.vAddressSuggestions.isVisible && !addressEditing)
        return BridgeGeneratedPreviewUiPolicy.route(BridgeGeneratedPreviewUiPolicy.Surface(
            foreground = activity.hasWindowFocus() && BridgeRuntime.readerAllowed(activity),
            protectedUi = blocked,
            ordinaryChrome = vb.rlActionBar.isVisible || vb.vTabMenu.isVisible || ordinaryMoreMenu || menuOverlayClosing,
            addressEditing = addressEditing,
            imeVisible = homeImeVisible(),
            ownedHome = ownedHome,
            ownedHomeInteraction = ownedHome && bridgeGeneratedHomeInteraction(),
            readerReady = bridgeReaderReady()))
    }

    override fun bridgeReaderReady(): Boolean =''')

def main(s):
    a=s.index('    private suspend fun executeGeneratedBridge(')
    b=s.index('    // Publicly safe, bounded reasons;',a)
    old=s[a:b]
    assert 'bridgePreparePageInput()' in old and 'BridgeGeneratedCommands.execute' in old
    new='''    private suspend fun executeGeneratedBridge(step: org.json.JSONObject, standalone: Boolean): org.json.JSONObject {
        bridgeAfterAck = null
        val tab = controller.currentTab.value
        val action = step.optString("action")
        val originalUrl = tab?.url
        val ownedHome = originalUrl != null && com.phlox.tvwebbrowser.BridgeGeneratedPreview.isUrl(originalUrl) &&
            com.phlox.tvwebbrowser.BridgeGeneratedPreview.homeUrl(this@MainActivity) == originalUrl &&
            config.homePageMode == Config.HomePageMode.HOME_PAGE
        val baseDenial = bridgeProtocol15ReaderDenial(tab, baseOnly = true)
            ?: if (!lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED)) "browser_unavailable" else null
        val route = if (baseDenial == null)
            shell.bridgeGeneratedPreviewRoute(ownedHome) else BridgeGeneratedPreviewUiPolicy.Route.BLOCKED
        val denial = baseDenial ?: if (route == BridgeGeneratedPreviewUiPolicy.Route.BLOCKED)
            "browser_overlay_blocks_input" else null
        val background = route == BridgeGeneratedPreviewUiPolicy.Route.BACKGROUND && action == "generated.replace"
        var created: com.phlox.tvwebbrowser.model.BrowserTab? = null
        var selectedUnchanged = false
        // The store handler checks ownership, exact revision, native isolated render and bounds before callback.
        val result = BridgeGeneratedCommands.execute(this@MainActivity, action,
            step.optJSONObject("args"), standalone, denial == null, tab?.url?.takeUnless {
                com.phlox.tvwebbrowser.BridgeLocalBookmarks.isStored(this@MainActivity, it)
            }, BridgeEngineSelection.active == BridgeEngineSelection.CHROMIUM, denial) { newUrl, title ->
            if (background) {
                // Re-check exact current owner and route immediately before creation, synchronously.
                if (controller.currentTab.value !== tab || tab?.url != originalUrl ||
                    bridgeProtocol15ReaderDenial(tab, baseOnly = true) != null ||
                    shell.bridgeGeneratedPreviewRoute(ownedHome) == BridgeGeneratedPreviewUiPolicy.Route.BLOCKED)
                    null
                else {
                    val opened = controller.addBackgroundTab(newUrl, title, controller.tabsStates.size)
                    created = opened
                    selectedUnchanged = controller.currentTab.value === tab && !opened.isWebEngineCreated
                    org.json.JSONObject().put("id", opened.id.toString()).put("url", BridgeGeneratedPage.publicUrl(newUrl))
                        .put("title", title).put("loading", false)
                }
            } else {
                // Foreground only when unobstructed; never close an occupied menu or IME automatically.
                if (controller.currentTab.value !== tab || tab?.url != originalUrl ||
                    bridgeProtocol15ReaderDenial(tab) != null) null
                else {
                    bridgeTts.stop()
                    val opened = openInNewTab(newUrl, controller.tabsStates.size)
                    opened?.let { org.json.JSONObject().put("id", it.id.toString())
                        .put("url", BridgeGeneratedPage.publicUrl(newUrl)).put("title", title).put("loading", it.loading) }
                }
            }
        }
        val opened = created ?: return result
        // No page execution or preloader offer. Existing DB writer supplies exact ID.
        val persisted = try {
            kotlinx.coroutines.withTimeoutOrNull(2000L) {
                controller.awaitBridgeTabPersistence()
                opened.id > 0L
            } == true
        } catch (e: kotlinx.coroutines.CancellationException) { throw e }
        catch (_: Exception) { false }
        if (!persisted || !selectedUnchanged) {
            // A tab may already exist: never invite replay or fake a zero ID.
            val rejected = org.json.JSONObject().put("action", action).put("state", "rejected")
                .put("error", if (!persisted) "preview_id_pending" else "preview_selection_changed")
                .put("delivery", "dispatched")
            return org.json.JSONObject().put("results", org.json.JSONArray().put(rejected))
                .put("remaining_steps", 0).put("stop_reason", "rejected")
        }
        val row = result.optJSONArray("results")?.optJSONObject(0) ?: return result
        val page = row.optJSONObject("page") ?: return result
        val generated = row.optJSONObject("generated") ?: return result
        row.put("state","completed").put("background",true).put("selected_unchanged",true)
        page.put("id",opened.id.toString()).put("loading",false).put("lazy",true)
        generated.put("target","preview").put("state","preview_created")
        return result.put("stop_reason","finished")
    }

'''
    s=s[:a]+new+s[b:]
    s=once(s,'        harmlessChrome: Boolean = false): String? = when {','        harmlessChrome: Boolean = false, baseOnly: Boolean = false): String? = when {')
    return once(s,'        !BridgeRuntime.readerAllowed(this@MainActivity) -> "local_blocked"\n        shell.takesDpad()', '        !BridgeRuntime.readerAllowed(this@MainActivity) -> "local_blocked"\n        baseOnly -> null\n        shell.takesDpad()')

def popup(s):
    return once(s,'    private var activatedAnchor: View? = null','''    private var activatedAnchor: View? = null

    /** Only the exact existing activated anchor, not arbitrary popup contents. */
    internal fun isActivatedAnchor(anchor: View): Boolean = visibility == VISIBLE && activatedAnchor === anchor''')

def command_test(s):
    return once(s,'    @Test fun savedHomeMetadataAndExactBytesDoNotOpenAnyPage() {', '''    @Test fun staleReplaceNeverCreatesPreviewAndValidReplaceDoesNotSaveHome() {
        BridgeGeneratedPreview.resetHome(context)
        val original=BridgeGeneratedPreview.render("Home","<p>Neutral original</p>")
        assertTrue(BridgeGeneratedPreview.saveHome(context,original))
        try {
            val info=row(run("generated.info",args("home"))).getJSONObject("generated")
            val revision=info.getString("revision")
            val stale=run("generated.replace",args("home").put("expected_revision","0".repeat(64))
                .put("html","<p>New preview</p>"))
            assertEquals("generated_revision_changed",row(stale).getString("error"))
            var opened=0
            val valid=BridgeGeneratedCommands.execute(context,"generated.replace",
                args("home").put("expected_revision",revision).put("html","<p>New preview</p>"),
                true,true,original,true) { url,title ->
                    opened++
                    assertNotEquals(original,url)
                    JSONObject().put("id","17").put("title",title)
                }
            assertEquals(1,opened)
            assertEquals("navigation_requested",row(valid).getString("state"))
            assertEquals(original,BridgeGeneratedPreview.homeUrl(context))
        } finally { BridgeGeneratedPreview.resetHome(context) }
    }
    @Test fun savedHomeMetadataAndExactBytesDoNotOpenAnyPage() {''')

def controller_test(s):
    return once(s,'    @Test\n    fun closingCurrentTabSelectsTheOneTakingItsPlace() {', '''    @Test
    fun generatedBackgroundPreviewKeepsCurrentAndDoesNotCreateEngine() {
        val (active)=open("https://example.org/")
        active.fakeEngine.log.clear()
        val url=com.phlox.tvwebbrowser.BridgeGeneratedPreview.render("Preview","<p>Neutral</p>")
        val created=controller.addBackgroundTab(url,"Preview",controller.tabsStates.size)
        assertSame(active,current)
        assertTrue(active.selected)
        assertFalse(created.selected)
        assertFalse(created.isWebEngineCreated)
        assertEquals(url,created.url)
        assertTrue(active.fakeEngine.log.isEmpty())
    }

    @Test
    fun closingCurrentTabSelectsTheOneTakingItsPlace() {''')

def apply(root,here=None):
    root=Path(root); here=Path(here) if here else Path(__file__).parent
    src=root/'app/src/main/java/com/phlox/tvwebbrowser/activity/main'
    for name,fn in [('MainActivity.kt',main),('BrowserShell.kt',interface),('TvShell.kt',shell)]:
        p=src/name;p.write_text(fn(p.read_text()))
    p=src/'view/PopupMenuView.kt'; p.write_text(popup(p.read_text()))
    (src/'BridgeGeneratedPreviewUiPolicy.kt').write_text((here/'BridgeGeneratedPreviewUiPolicy.kt').read_text())
    p=root/'app/src/test/java/com/phlox/tvwebbrowser/activity/main/BridgeGeneratedPreviewUiPolicyTest.kt'
    p.write_text((here/'BridgeGeneratedPreviewUiPolicyTest.kt').read_text())
    p=root/'app/src/test/java/com/phlox/tvwebbrowser/activity/main/BridgeGeneratedCommandsTest.kt'
    p.write_text(command_test(p.read_text()))
    p=root/'app/src/test/java/com/phlox/tvwebbrowser/browser/BrowserControllerTabsTest.kt'
    p.write_text(controller_test(p.read_text()))
