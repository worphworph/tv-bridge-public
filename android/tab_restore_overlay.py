"""Repair tab lifetime/session identity and icon binding without URL deduplication."""
def apply(root, here):
    def edit(path, replacements):
        text = path.read_text()
        for old, new in replacements:
            if text.count(old) != 1:
                raise RuntimeError(f'{path}: expected unique anchor {old[:100]!r}, found {text.count(old)}')
            text = text.replace(old, new, 1)
        path.write_text(text)
    app = root/'app/src/main/java/com/phlox/tvwebbrowser'
    common = root/'app/common/src/main/java/com/phlox/tvwebbrowser'
    tests = root/'app/src/test/java/com/phlox/tvwebbrowser'
    edit(common/'BridgeGeneratedPreview.kt', [
        ('    /** Favicon belongs to the trusted outer wrapper, not a child script. No network or site cache. */',
         '''    /** Read only the bounded transport header, not the authored page itself. */
    fun title(url: String): String? {
        if (!isUrl(url)) return null
        return runCatching {
            val encoded = url.removePrefix(PREFIX)
            val length = minOf(encoded.length, 8192) / 4 * 4
            val head = String(Base64.decode(encoded.substring(0, length), Base64.DEFAULT), Charsets.UTF_8)
            val title = unescape(head.substringAfter("<title>", "").substringBefore("</title>"))
            title.takeIf { it.isNotBlank() && it.length <= 120 && it.none { c -> c.code < 32 || c.code == 127 } }
        }.getOrNull()
    }

    /** Favicon belongs to the trusted outer wrapper, not a child script. No network or site cache. */''')])
    edit(app/'browser/TabFilesStore.kt', [
        ('val fileName = stateFileName ?: (enginePrefix + (Utils.hashMD5(stateBytes) ?: return null))',
         'val fileName = stateFileName ?: (enginePrefix + UUID.randomUUID().toString())')])
    edit(app/'browser/TabFilesStore.kt', [
        ('''        tab.savedState?.let {
            webEngine.restoreState(it)
            return true
        }''',
         '''        tab.savedState?.let {
            try {
                webEngine.restoreState(it)
                return true
            } catch (e: Exception) {
                tab.savedState = null
                return false
            }
        }'''),
        ('''            e.printStackTrace()
            false
        }
    }''',
         '''            tab.savedState = null
            e.printStackTrace()
            false
        }
    }''')])
    edit(app/'browser/BrowserController.kt', [
        ('    fun loadState() = modelScope.launch(Dispatchers.Main) {',
         '''    private val bridgeStateLoadLock = kotlinx.coroutines.sync.Mutex()

    fun loadState() = modelScope.launch(Dispatchers.Main) {
        bridgeStateLoadLock.lock()
        try {'''),
        ('''        tabsStates.replaceAll(data.tabs.load(config.incognitoMode).map(BrowserTab::fromEntity))
        loaded = true
    }''',
         '''        val rows = data.tabs.load(config.incognitoMode)
        // Older releases could give multiple tabs the same mutable engine-state file.
        // Never restore an ambiguous file into any of them. Preserve every row/id/url.
        val sharedStates = rows.mapNotNull { it.wvStateFileName }.groupingBy { it }.eachCount()
        val activeHome = HomePageUrl.resolve(Config.HOME_URL_ALIAS, config)
        tabsStates.replaceAll(rows.map { row ->
            BrowserTab.fromEntity(row).apply {
                if ((wvStateFileName?.let { sharedStates[it] } ?: 0) > 1) wvStateFileName = null
                // Only the old selected placeholder was attributable to the saved home.
                if (selected) url = com.phlox.tvwebbrowser.BridgeGeneratedPreview.restoreLegacySessionUrl(
                    url, title, activeHome, Config.HOME_URL_ALIAS)
                if (url == Config.HOME_URL_ALIAS && com.phlox.tvwebbrowser.BridgeGeneratedPreview.isUrl(activeHome)) {
                    url = activeHome
                    title = com.phlox.tvwebbrowser.BridgeGeneratedPreview.title(activeHome) ?: ""
                    thumbnailHash = null
                    wvStateFileName = null
                }
            }
        })
        loaded = true
        } finally {
            bridgeStateLoadLock.unlock()
        }
    }'''),
        ('''            title = "Strona ChatGPT", thumbnailHash = null, wvStateFileName = null) else tab.toEntity()''',
         '''            title = if (tab.url == HomePageUrl.resolve(Config.HOME_URL_ALIAS, config))
                com.phlox.tvwebbrowser.BridgeGeneratedPreview.title(tab.url) ?: "" else "",
            thumbnailHash = null, wvStateFileName = null) else tab.toEntity()'''),
        ('''return writes.enqueue { writeTab(tab, snapshot, files) }''',
         '''return writes.enqueue { writeTab(tab, snapshot, files, generated) }'''),
        ('''private suspend fun writeTab(tab: BrowserTab, snapshot: TabEntity, files: TabFilesSnapshot?)''',
         '''private suspend fun writeTab(tab: BrowserTab, snapshot: TabEntity, files: TabFilesSnapshot?, generatedSnapshot: Boolean)'''),
        ('''        val entity = snapshot.copy(id = tab.id, wvStateFileName = tab.wvStateFileName, thumbnailHash = tab.thumbnailHash)''',
         '''        val entity = if (generatedSnapshot) snapshot.copy(id = tab.id)
            else snapshot.copy(id = tab.id, wvStateFileName = tab.wvStateFileName, thumbnailHash = tab.thumbnailHash)'''),
        ('''        val start = tabsStates.firstOrNull { it.selected } ?: tabsStates[0]
        start.url = com.phlox.tvwebbrowser.BridgeGeneratedPreview.restoreLegacySessionUrl(
            start.url, start.title, HomePageUrl.resolve(Config.HOME_URL_ALIAS, config), Config.HOME_URL_ALIAS)
        changeTab(start)''',
         '''        val start = currentTab.value?.takeIf { it in tabsStates }
            ?: tabsStates.firstOrNull { it.selected } ?: tabsStates[0]
        changeTab(start)'''),
        ('''        val tab = BrowserTab(url = initialUrl, incognito = config.incognitoMode)''',
         '''        val tab = BrowserTab(url = initialUrl,
            title = com.phlox.tvwebbrowser.BridgeGeneratedPreview.title(initialUrl) ?: "",
            incognito = config.incognitoMode)'''),
        ('''        val tab = BrowserTab(url = url, title = title, incognito = config.incognitoMode)''',
         '''        val resolved = HomePageUrl.resolve(url, config)
        val generated = com.phlox.tvwebbrowser.BridgeGeneratedPreview.isUrl(resolved)
        val tab = BrowserTab(url = if (generated) resolved else url,
            title = if (generated) com.phlox.tvwebbrowser.BridgeGeneratedPreview.title(resolved) ?: "" else title,
            incognito = config.incognitoMode)'''),
        ('''            if (com.phlox.tvwebbrowser.BridgeGeneratedPreview.isUrl(resolved)) newTab.url = resolved''',
         '''            if (com.phlox.tvwebbrowser.BridgeGeneratedPreview.isUrl(resolved)) {
                newTab.url = resolved
                newTab.title = com.phlox.tvwebbrowser.BridgeGeneratedPreview.title(resolved) ?: ""
            }'''),
        ('''            needReloadUrl = !tabFiles.restoreEngineState(newTab)''',
         '''            // An isolated generated Home is restored from its private document,
            // never from a WebView history bundle left by an ordinary tab.
            needReloadUrl = com.phlox.tvwebbrowser.BridgeGeneratedPreview.isUrl(newTab.url) ||
                !tabFiles.restoreEngineState(newTab)'''),
        ('''        override fun onReceivedTitle(title: String) {
            tab.title = title''',
         '''        override fun onReceivedTitle(title: String) {
            if (currentTab.value !== tab || tab !in tabsStates) return
            tab.title = com.phlox.tvwebbrowser.BridgeGeneratedPreview.title(tab.url) ?: title'''),
        ('''        override fun onReceivedIcon(icon: Bitmap) {
            //the icon''',
         '''        override fun onReceivedIcon(icon: Bitmap) {
            if (currentTab.value !== tab || tab !in tabsStates ||
                com.phlox.tvwebbrowser.BridgeGeneratedPreview.isUrl(tab.url)) return
            //the icon'''),
        ('''        override fun onOpenInNewTabRequested(url: String, navigateImmediately: Boolean): WebEngine? {
            val newTab''',
         '''        override fun onOpenInNewTabRequested(url: String, navigateImmediately: Boolean): WebEngine? {
            if (currentTab.value !== tab || tab !in tabsStates) return null
            val newTab'''),
        ('''        override fun onCreateWindow(dialog: Boolean, userGesture: Boolean): View? {
            Log.d''',
         '''        override fun onCreateWindow(dialog: Boolean, userGesture: Boolean): View? {
            if (currentTab.value !== tab || tab !in tabsStates) return null
            Log.d''')])
    edit(app/'webengine/webview/WebViewWebEngine.kt', [
        ('''            webView?.restoreState(savedInstanceState)''',
         '''            val restored = webView?.restoreState(savedInstanceState)
            // A missing or mismatched history is not a successful restore. The
            // controller will load the persisted URL of THIS tab instead.
            val restoredUrl = restored?.currentItem?.url
            if (restoredUrl == null || restoredUrl != tab.url) {
                webView?.stopLoading()
                throw IllegalArgumentException("Saved state does not match tab")
            }''')])
    edit(app/'webengine/webview/WebViewEx.kt', [
        ('''    val generatedLogicalUrl: String? get() = generatedAsset?.logicalUrl''',
         '''    val generatedLogicalUrl: String? get() = generatedAsset?.logicalUrl
    private var bridgeGeneratedNavigationPending = false
    private var bridgeFaviconPageCommitted = false'''),
        ('''                        uiHandler.post { if (generatedAsset === asset) callback.onOpenInNewTabRequested(url) }''',
         '''                        // One user gesture can produce overlapping native
                        // navigation callbacks; only the pending action owns it.
                        if (!bridgeGeneratedNavigationPending) {
                            bridgeGeneratedNavigationPending = true
                            uiHandler.post {
                                try {
                                    if (generatedAsset === asset) callback.onOpenInNewTabRequested(url)
                                } finally { bridgeGeneratedNavigationPending = false }
                            }
                        }'''),
        ('''                callback.onReceivedIcon(icon)
            }

            override fun onCreateWindow''',
         '''                if (bridgeFaviconPageCommitted && view?.url == currentOriginalUrl?.toString())
                    callback.onReceivedIcon(icon)
            }

            override fun onCreateWindow'''),
        ('''                if (pendingErrorPage?.url != url) pendingErrorPage = null''',
         '''                bridgeFaviconPageCommitted = false
                if (pendingErrorPage?.url != url) pendingErrorPage = null'''),
        ('''                callback.onPageFinished(url)
                evaluateJavascript(getGenericJSInjects(), null)''',
         '''                callback.onPageFinished(url)
                // The favicon of a previous page must not be stored under
                // the next site's URL while its navigation is still pending.
                bridgeFaviconPageCommitted = url != null && view.url == url &&
                    currentOriginalUrl?.toString() == url
                if (bridgeFaviconPageCommitted) view.favicon?.let { callback.onReceivedIcon(it) }
                evaluateJavascript(getGenericJSInjects(), null)''')])
    edit(app/'activity/main/MainActivity.kt', [
        ('''    private var pendingIntent: Intent? = null''',
         '''    private var pendingIntent: Intent? = null
    private var bridgeInitialIntentHandled = false'''),
        ('''        super.onCreate(savedInstanceState)
        val bridgeColors''',
         '''        super.onCreate(savedInstanceState)
        bridgeInitialIntentHandled = savedInstanceState?.getBoolean("bridgeInitialIntentHandled") == true
        val bridgeColors'''),
        ('''    override fun onDestroy() {''',
         '''    override fun onSaveInstanceState(outState: Bundle) {
        outState.putBoolean("bridgeInitialIntentHandled", bridgeInitialIntentHandled)
        super.onSaveInstanceState(outState)
    }

    override fun onDestroy() {'''),
        ('''        if (intent.data == null) {
            controller.selectStartTab()
        } else {
            handleIntent(intent)
        }
        tabsLoaded = true''',
         '''        if (intent.data == null || bridgeInitialIntentHandled) {
            controller.selectStartTab()
        } else {
            bridgeInitialIntentHandled = true
            handleIntent(intent)
        }
        tabsLoaded = true''')])
    edit(common/'singleton/FaviconsPool.kt', [
        ('''        if (fileName != null) {
            val file = File(favIconsDir(), fileName)''',
         '''        // Earlier releases sometimes stored an icon under the wrong
        // navigation host. Revalidate old cache entries lazily; no scan,
        // no history/settings deletion and no new background service.
        if (fileName != null && fileName.startsWith("site-v2-")) {
            val file = File(favIconsDir(), fileName)'''),
        ('''return digest.take(8).joinToString("") { "%02x".format(it) } + ".png"''',
         '''return "site-v2-" + digest.take(8).joinToString("") { "%02x".format(it) } + ".png"''')])
    edit(app/'activity/main/view/AddressSuggestionsView.kt', [
        ('''import kotlinx.coroutines.launch''','''import kotlinx.coroutines.launch
import kotlinx.coroutines.Job'''),
        ('''        var url: String? = null''',
         '''        var url: String? = null
        private var iconJob: Job? = null
        private var iconGeneration = 0L

        fun release() {
            iconGeneration++
            iconJob?.cancel()
            iconJob = null
        }'''),
        ('''            url = null
            ImageViewCompat.setImageTintList(icon, iconTint)''',
         '''            release()
            url = null
            ImageViewCompat.setImageTintList(icon, iconTint)'''),
        ('''            url = row.url
            ImageViewCompat.setImageTintList(icon, iconTint)''',
         '''            release()
            val generation = iconGeneration
            url = row.url
            ImageViewCompat.setImageTintList(icon, iconTint)'''),
        ('''            activity.lifecycleScope.launch {
                val favicon = loadFavicon(row.url) ?: return@launch
                //the row may show another url by now
                if (url != row.url) return@launch''',
         '''            iconJob = activity.lifecycleScope.launch {
                val favicon = loadFavicon(row.url) ?: return@launch
                // Even an A->B->A reuse may not apply the old generation.
                if (generation != iconGeneration || url != row.url ||
                    (this@Holder.row as? Row.Page)?.id != row.id) return@launch'''),
        ('''            removeView(holders.removeAt(holders.size - 1).view)''',
         '''            val holder = holders.removeAt(holders.size - 1)
            holder.release()
            removeView(holder.view)''')])
    edit(app/'activity/main/view/tabs/TabsAdapter.kt', [
        ('''import kotlinx.coroutines.Dispatchers''','''import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job'''),
        ('''    override fun getItemCount(): Int {''',
         '''    override fun onViewRecycled(holder: TabViewHolder) {
        holder.clearFavicon()
        super.onViewRecycled(holder)
    }

    override fun getItemCount(): Int {'''),
        ('''        private var appliedBridgePalette: BridgeAdaptivePalette? = null''',
         '''        private var appliedBridgePalette: BridgeAdaptivePalette? = null
        private var iconTab: BrowserTab? = null
        private var iconKey: String? = null
        private var iconGeneration = 0L
        private var iconJob: Job? = null

        fun clearFavicon() {
            iconGeneration++
            iconJob?.cancel()
            iconJob = null
            iconTab = null
            iconKey = null
        }

        private fun bindFavicon(tab: BrowserTab) {
            val url = tab.url
            val builtIn = url == Config.HOME_PAGE_URL || url == Config.HOME_URL_ALIAS
            val generated = com.phlox.tvwebbrowser.BridgeGeneratedPreview.isUrl(url)
            val key = if (builtIn || generated) url else
                android.net.Uri.parse(url).host?.lowercase(java.util.Locale.ROOT) ?: url
            val changed = iconTab !== tab || iconKey != key
            iconJob?.cancel()
            val generation = ++iconGeneration
            iconTab = tab
            iconKey = key
            if (changed) {
                if (generated) {
                    val icon = com.phlox.tvwebbrowser.BridgeGeneratedPreview.favicon(url)
                    if (icon != null) vb.ivFavicon.setImageBitmap(icon)
                    else vb.ivFavicon.setImageResource(R.drawable.ic_globe)
                } else vb.ivFavicon.setImageResource(if (builtIn) R.mipmap.ic_launcher else R.drawable.ic_globe)
            }
            if (builtIn || generated) return
            val scope = (itemView.activity as AppCompatActivity).lifecycleScope
            iconJob = scope.launch(Dispatchers.Main) {
                val favicon = FaviconsPool.get(url)
                // A detached but still bound holder may receive its icon. A
                // recycled holder or an older request may never paint a new tab.
                if (generation != iconGeneration || iconTab !== tab || vb.root.tag !== tab || tab.url != url)
                    return@launch
                if (favicon != null) vb.ivFavicon.setImageBitmap(favicon)
            }
        }'''),
        ('''            vb.ivFavicon.setImageResource(R.mipmap.ic_launcher)

            val url = tabState.url
            if (url != Config.HOME_PAGE_URL && url != Config.HOME_URL_ALIAS) {
                val scope = (itemView.activity as AppCompatActivity).lifecycleScope
                scope.launch(Dispatchers.Main) {
                    val favicon = FaviconsPool.get(url)
                    val ts = vb.root.tag as BrowserTab
                    if (url != ts.url) return@launch //url was changed while loading favicon
                    if (!itemView.isAttachedToWindow) return@launch
                    favicon?.let {
                        vb.ivFavicon.setImageBitmap(it)
                    } ?: run {
                        vb.ivFavicon.setImageResource(R.mipmap.ic_launcher)
                    }
                }
            }''','''            bindFavicon(tabState)''')])
    edit(tests/'singleton/FaviconsPoolTest.kt', [
        ('''val file = File(dir, "old.png")''','''val file = File(dir, "site-v2-old.png")'''),
        ('''hosts["a.com"] != "old.png"''','''hosts["a.com"] != "site-v2-old.png"'''),
        ('''assertEquals("old.png", hosts["a.com"])''','''assertEquals("site-v2-old.png", hosts["a.com"])'''),
        ('''    @Test
    fun pageIconIsFoundAndStored()''',
         '''    @Test
    fun legacyMisassignedIconIsRevalidatedOnlyOnDemand() = runTest {
        val old = storedIcon("google.com", 32, ageMs = 0)
        val legacy = File(old.parentFile, "legacy.png")
        assertTrue(old.renameTo(legacy))
        hosts["google.com"] = legacy.name
        assertTrue(fetches.isEmpty())
        pageIcon = icon(128)
        assertSame(pageIcon, FaviconsPool.get("https://google.com/search?q=test"))
        assertEquals(1, fetches.size)
        assertTrue(hosts["google.com"]!!.startsWith("site-v2-"))
        assertTrue(!legacy.exists())
        assertSame(pageIcon, FaviconsPool.get("https://google.com/search?q=next"))
        assertEquals(1, fetches.size)
    }

    @Test
    fun pageIconIsFoundAndStored()''')])
    edit(tests/'browser/TabStateFilesTest.kt', [
        ('''    @Test
    fun engineWithoutPrefixRestoresItsState()''',
         '''    @Test
    fun identicalInitialStatesUseDifferentFilesAndRemainIndependent() {
        val a = savedTab("")
        val b = savedTab("")
        assertNotEquals(a.wvStateFileName, b.wvStateFileName)
        a.savedState = "changed state of a"
        store.saveEngineState(a)
        val restoredB = reloadedTab(b, "")
        assertTrue(store.restoreEngineState(restoredB))
        assertEquals("state of a", restoredB.savedState)
        store.removeFiles(a)
        assertTrue(store.restoreEngineState(reloadedTab(b, "")))
    }

    @Test
    fun engineWithoutPrefixRestoresItsState()''')])
    edit(tests/'browser/BrowserControllerTabsTest.kt', [
        ('''    @Test
    fun selectionIsStoredWhenTheTabChanges()''',
         '''    @Test
    fun inactiveGeneratedHomeMetadataAndGoogleKeepTheirIdsAcrossStartup() {
        val config = AppContext.provideConfig()
        val originalMode = config.homePageMode
        val originalPage = config.homePage
        val generated = com.phlox.tvwebbrowser.BridgeGeneratedPreview.render("My home", "<p>home</p>")
        try {
            // A custom URL resolves through the same Home alias path without
            // starting a real Chromium provider in this controller test.
            config.homePageMode = Config.HomePageMode.CUSTOM
            config.homePage = generated
            val (home, google) = open(Config.HOME_URL_ALIAS, "https://google.com/search?q=test")
            google.title = "Google Search"
            controller.onActivityPause()
            awaitWrites()
            val ids = listOf(home.id, google.id)
            val restarted = BrowserController()
            restarted.viewHost = FakeTabViewHost(context)
            awaitWrite(restarted.loadState())
            assertEquals(ids, restarted.tabsStates.map { it.id })
            val restoredHome = restarted.tabsStates[0]
            val restoredGoogle = restarted.tabsStates[1]
            assertEquals(generated, restoredHome.url)
            assertEquals("My home", restoredHome.title)
            assertFalse(restoredHome.isWebEngineCreated)
            assertEquals("Google Search", restoredGoogle.title)
            restarted.selectStartTab()
            assertSame(restoredGoogle, restarted.currentTab.value)
            restarted.changeTab(restoredHome)
            assertEquals("My home", restoredHome.title)
            assertEquals(ids, restarted.tabsStates.map { it.id })
            restarted.changeTab(restoredGoogle)
            restarted.navigate("https://google.com/search?q=next")
            assertEquals(ids, restarted.tabsStates.map { it.id })
            assertEquals("https://google.com/search?q=next", restoredGoogle.url)
            restarted.closeTab(restoredGoogle)
            restarted.closeTab(restoredHome)
            awaitWrites()
            assertEquals(1, restarted.tabsStates.size)
            val newHome = restarted.tabsStates.single()
            assertTrue(newHome.id !in ids)
            assertEquals(generated, newHome.url)
            assertEquals("My home", newHome.title)
            assertSame(newHome, restarted.currentTab.value)
            restarted.clear()
        } finally {
            config.homePageMode = originalMode
            config.homePage = originalPage
        }
    }

    @Test
    fun repeatedStartupKeepsEveryTabIdAndIntentionalDuplicateUrl() {
        val tabs = open("https://chatgpt.com/", "https://chatgpt.com/", "https://example.org/")
        awaitWrites()
        val ids = tabs.map { it.id }
        assertEquals(3, ids.toSet().size)
        val restarted = BrowserController()
        restarted.viewHost = FakeTabViewHost(context)
        val firstLoad = restarted.loadState()
        val secondLoad = restarted.loadState()
        awaitWrite(firstLoad)
        awaitWrite(secondLoad)
        restarted.selectStartTab()
        restarted.selectStartTab()
        awaitWrites()
        assertEquals(ids, restarted.tabsStates.map { it.id })
        assertEquals(tabs.map { it.url }, restarted.tabsStates.map { it.url })
        assertEquals(ids.last(), restarted.currentTab.value!!.id)
        restarted.closeTab(restarted.tabsStates[1])
        awaitWrites()
        assertEquals(listOf(ids[0], ids[2]), restarted.tabsStates.map { it.id })
        assertEquals(listOf("https://chatgpt.com/", "https://example.org/"), storedOrder())
        restarted.clear()
    }

    @Test
    fun selectionIsStoredWhenTheTabChanges()''')])
