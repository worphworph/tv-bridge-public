"""TV-only retention setting; actual page/session residency, no periodic checks."""
def apply(root, here):
    main = root/'app/src/main/java/com/phlox/tvwebbrowser'
    common = root/'app/common/src/main/java/com/phlox/tvwebbrowser'
    gecko = root/'app/gecko/src/main/java/com/phlox/tvwebbrowser'
    tests = root/'app/src/test/java/com/phlox/tvwebbrowser'
    def edit(path, pairs):
        text = path.read_text()
        for old, new in pairs:
            assert text.count(old) == 1, (str(path), old[:150], text.count(old))
            text = text.replace(old, new, 1)
        path.write_text(text)

    edit(common/'webengine/WebEngine.kt', [
        ('    fun getView(): View?', '''    /** A real page engine is resident, not merely an initialized wrapper. */
    val hasRetainedPage: Boolean get() = getView() != null
    fun getView(): View?'''),
    ])
    edit(gecko/'webengine/gecko/GeckoWebEngine.kt', [
        ('    override fun getView(): View? {', '''    // Gecko's shared view can remain referenced after its tab session closes.
    override val hasRetainedPage: Boolean get() = session.isOpen

    override fun getView(): View? {'''),
    ])
    edit(main/'browser/BrowserController.kt', [
        ('''    /** How many background tabs keep their pages loaded ([unloadIdleTabs]) */
    var loadedBackgroundTabs = BackgroundTabs.limitOf(AppContext.get())''',
         '''    // Requested total page engines, including the current one. Keep the
    // upstream background-count accessor for existing callers/tests.
    private var requestedRetainedTabs = BridgeTabRetention.clamp(
        config.prefs.getInt(BridgeTabRetention.PREF_KEY, BridgeTabRetention.DEFAULT))
    var loadedBackgroundTabs: Int
        get() = requestedRetainedTabs - 1
        set(value) { requestedRetainedTabs = BridgeTabRetention.clamp(value.coerceIn(0, 3) + 1) }
    val bridgeTabRetentionAvailable: Boolean get() = !AppContext.kidsProfile && !config.incognitoMode
    var bridgeLoadedTabLimit: Int
        get() = BridgeTabRetention.effective(requestedRetainedTabs, !bridgeTabRetentionAvailable)
        set(value) {
            if (!bridgeTabRetentionAvailable) return
            val limit = BridgeTabRetention.clamp(value)
            if (requestedRetainedTabs == limit) return
            requestedRetainedTabs = limit
            config.prefs.edit().putInt(BridgeTabRetention.PREF_KEY, limit).apply()
            scheduleIdleUnload()
        }
    private val retainedMediaWatches = HashMap<BrowserTab, Job>()'''),
        ('''        for (tab in tabsStates) {
            if (tab.openerTab in removed) tab.openerTab = null
        }
        writes.enqueue {''',
         '''        for (tab in tabsStates) {
            if (tab.openerTab in removed) tab.openerTab = null
        }
        for (tab in removed) retainedMediaWatches.remove(tab)?.cancel()
        scheduleIdleUnload()
        writes.enqueue {'''),
        ('''        tabsStates.clear()
        return writes.enqueue { deleteTabs(tabsClone, incognito) }''',
         '''        tabsStates.clear()
        retainedMediaWatches.values.forEach { it.cancel() }
        retainedMediaWatches.clear()
        return writes.enqueue { deleteTabs(tabsClone, incognito) }'''),
        ('''        mainHandler.removeCallbacks(unloadIdleTabsTask)
        currentTab.value = null''',
         '''        mainHandler.removeCallbacks(unloadIdleTabsTask)
        retainedMediaWatches.values.forEach { it.cancel() }
        retainedMediaWatches.clear()
        currentTab.value = null'''),
        ('''    /**
     * The background tabs shown least recently past [loadedBackgroundTabs] drop their pages: the engine keeps what
     * restores them (the state saved when the tab was left stays in memory, as its file may not be written yet).
     * Run after each switch of the tab, once the switch is done (a tab being closed counts no more).
     */
    fun unloadIdleTabs() {
        val openers = openerTabs()
        tabsStates.filter { mayUnload(it, openers) }
            .sortedByDescending { it.lastShown }
            .drop(loadedBackgroundTabs)
            .forEach { it.webEngine.trimMemory() }
    }''',
         '''    private fun scheduleIdleUnload() {
        mainHandler.removeCallbacks(unloadIdleTabsTask)
        mainHandler.post(unloadIdleTabsTask)
    }

    /**
     * Invoked only on a switch, close, settings change or the end of protected
     * media. A wrapper without its page/session does not consume an engine slot.
     * Keep the current page, needed openers and playback. A normal eviction
     * preserves the saved navigation state, including writes not yet on disk.
     */
    fun unloadIdleTabs() {
        val resident = tabsStates.filter { it.isWebEngineCreated && it.webEngine.hasRetainedPage }
        val openers = openerTabs()
        val limit = bridgeLoadedTabLimit
        val remaining = BridgeTabRetention.trim(resident, limit,
            { !mayUnload(it, openers) }, { it.lastShown }) {
            it.webEngine.trimMemory()
            !it.webEngine.hasRetainedPage
        }
        // Subscribe ONLY to protected background playback while it is blocking
        // reclamation. A StateFlow event, never a timer or scan in the background.
        val blocked = if (remaining > limit)
            resident.filter { it != currentTab.value && !it.selected &&
                it.webEngine.hasRetainedPage && protectedPlayback(it) }.toSet()
            else emptySet()
        for (tab in retainedMediaWatches.keys.toList()) {
            if (tab !in blocked) retainedMediaWatches.remove(tab)?.cancel()
        }
        for (tab in blocked) {
            if (retainedMediaWatches.containsKey(tab)) continue
            val media = tab.webEngine.mediaPlayback?.mediaState ?: continue
            val watch = modelScope.launch(start = kotlinx.coroutines.CoroutineStart.LAZY) {
                media.first { it?.playing != true && it?.fullscreen != true }
                retainedMediaWatches.remove(tab)
                scheduleIdleUnload()
            }
            retainedMediaWatches[tab] = watch
            watch.start()
        }
    }'''),
        ('''    private fun mayUnload(tab: BrowserTab, openers: Set<BrowserTab>): Boolean =
        !tab.selected && tab != currentTab.value && tab.isWebEngineCreated && tab !in openers &&
            tab.webEngine.mediaPlayback?.mediaState?.value?.playing != true''',
         '''    private fun protectedPlayback(tab: BrowserTab): Boolean {
        val media = tab.webEngine.mediaPlayback?.mediaState?.value
        return media?.playing == true || media?.fullscreen == true
    }

    private fun mayUnload(tab: BrowserTab, openers: Set<BrowserTab>): Boolean =
        !tab.selected && tab != currentTab.value && tab.isWebEngineCreated && tab !in openers &&
            !protectedPlayback(tab)'''),
        ('''            mainHandler.removeCallbacks(unloadIdleTabsTask)
            mainHandler.post(unloadIdleTabsTask)''',
         '''            scheduleIdleUnload()'''),
        ('''                incognitoMode = config.incognitoMode
                loaded = false''',
         '''                incognitoMode = config.incognitoMode
                retainedMediaWatches.values.forEach { it.cancel() }
                retainedMediaWatches.clear()
                loaded = false'''),
        ('''        newTab.webEngine.setNetworkAvailable(Utils.isNetworkConnected(AppContext.get()))
        if (switched) {''',
         '''        newTab.webEngine.setNetworkAvailable(Utils.isNetworkConnected(AppContext.get()))
        if (!switched && needsRestore) scheduleIdleUnload()
        if (switched) {'''),
        ('import kotlinx.coroutines.flow.receiveAsFlow', 'import kotlinx.coroutines.flow.receiveAsFlow\nimport kotlinx.coroutines.flow.first'),
    ])
    edit(main/'activity/main/SettingsNavigator.kt', [
        ('        TV_BRIDGE_ENGINE,', '        TV_BRIDGE_ENGINE, BRIDGE_LOADED_TAB_LIMIT,'),
        ('        val bridgeColorsAvailable: Boolean get() = false',
         '''        val bridgeTabRetentionAvailable: Boolean get() = false
        var bridgeLoadedTabLimit: Int
            get() = 1
            set(value) {}
        val bridgeColorsAvailable: Boolean get() = false'''),
        ('            Key.HISTORY_RETENTION -> store.historyRetention = Config.HistoryRetention.entries[index]',
         '''            Key.BRIDGE_LOADED_TAB_LIMIT -> {
                if (!tvUi || !store.bridgeTabRetentionAvailable || index !in 0..3) return
                store.bridgeLoadedTabLimit = index + 1
            }
            Key.HISTORY_RETENTION -> store.historyRetention = Config.HistoryRetention.entries[index]'''),
        ('        sections += Section(string(R.string.history), listOf(Row.Choice(Key.HISTORY_RETENTION,',
         '''        if (tvUi && store.bridgeTabRetentionAvailable)
            sections += Section(null, listOf(Row.Choice(Key.BRIDGE_LOADED_TAB_LIMIT,
                string(R.string.bridge_loaded_tabs), string(R.string.bridge_loaded_tabs_summary),
                listOf("1", "2", "3", "4"), store.bridgeLoadedTabLimit - 1, segmented = true)))
        sections += Section(string(R.string.history), listOf(Row.Choice(Key.HISTORY_RETENTION,'''),
    ])
    edit(main/'activity/main/AppSettings.kt', [
        ('    override var historyRetention: Config.HistoryRetention',
         '''    override val bridgeTabRetentionAvailable: Boolean get() = controller.bridgeTabRetentionAvailable
    override var bridgeLoadedTabLimit: Int
        get() = controller.bridgeLoadedTabLimit
        set(value) { controller.bridgeLoadedTabLimit = value }

    override var historyRetention: Config.HistoryRetention'''),
    ])
    # The fake engine now models actual eviction rather than simply counting trim requests.
    edit(tests/'browser/FakeWebEngine.kt', [
        ('    override fun trimMemory() { log += "trimMemory" }',
         '    override fun trimMemory() { if (engineView != null) { log += "trimMemory"; engineView = null } }'),
    ])
    edit(tests/'browser/BrowserControllerTabsTest.kt', [
        ('''    @Test
    fun backgroundTabsShownLeastRecentlyPastTheLimitDropTheirPages() {''',
         '''    @Test
    fun actualResidentLimitShrinksImmediatelyWithoutClosingTabs() {
        val prefs = AppContext.provideConfig().prefs
        val previous = prefs.getInt(BridgeTabRetention.PREF_KEY, BridgeTabRetention.DEFAULT)
        val wasStored = prefs.contains(BridgeTabRetention.PREF_KEY)
        try {
            controller.bridgeLoadedTabLimit = 4
            val (a,b,c,d) = open("https://a.com/", "https://b.com/", "https://c.com/", "https://d.com/")
            idle()
            assertEquals(4, controller.tabsStates.count { it.isWebEngineCreated && it.webEngine.hasRetainedPage })
            controller.bridgeLoadedTabLimit = 2
            idle()
            assertEquals(4, controller.tabsStates.size)
            assertFalse(a.fakeEngine.hasRetainedPage)
            assertFalse(b.fakeEngine.hasRetainedPage)
            assertTrue(c.fakeEngine.hasRetainedPage)
            assertTrue(d.fakeEngine.hasRetainedPage)
            controller.changeTab(a)
            idle()
            assertSame(a,current)
            assertTrue(a.fakeEngine.hasRetainedPage)
            assertTrue(d.fakeEngine.hasRetainedPage)
            assertFalse(c.fakeEngine.hasRetainedPage)
            assertEquals(2, prefs.getInt(BridgeTabRetention.PREF_KEY,0))
        } finally {
            val editor = prefs.edit()
            if (wasStored) editor.putInt(BridgeTabRetention.PREF_KEY, previous)
            else editor.remove(BridgeTabRetention.PREF_KEY)
            editor.apply()
        }
    }

    @Test
    fun backgroundTabsShownLeastRecentlyPastTheLimitDropTheirPages() {'''),
    ])
    (main/'browser/BridgeTabRetention.kt').write_bytes((here/'BridgeTabRetention.kt').read_bytes())
    (tests/'browser/BridgeTabRetentionTest.kt').write_bytes((here/'BridgeTabRetentionTest.kt').read_bytes())
    for locale, filename in [('values','bridge_tab_retention.xml'),('values-pl','bridge_tab_retention_pl.xml')]:
        target=root/'app/src/main/res'/locale/'bridge_tab_retention.xml'
        target.parent.mkdir(parents=True,exist_ok=True)
        target.write_bytes((here/filename).read_bytes())
