"""Synthetic anchors; actual upstream overlay is checked separately."""
def augment(root):
    app = root/'app/src/main/java/com/phlox/tvwebbrowser'
    main = app/'activity/main'
    ctl = app/'browser/BrowserController.kt'
    with ctl.open('a') as f:
        f.write("""
    fun loadState() = modelScope.launch(Dispatchers.Main) {
        tabsStates.replaceAll(data.tabs.load(config.incognitoMode).map(BrowserTab::fromEntity))
        loaded = true
    }
return writes.enqueue { writeTab(tab, snapshot, files) }
private suspend fun writeTab(tab: BrowserTab, snapshot: TabEntity, files: TabFilesSnapshot?)
        val entity = snapshot.copy(id = tab.id, wvStateFileName = tab.wvStateFileName, thumbnailHash = tab.thumbnailHash)
        val tab = BrowserTab(url = url, title = title, incognito = config.incognitoMode)
        override fun onReceivedTitle(title: String) {
            tab.title = title
        override fun onReceivedIcon(icon: Bitmap) {
            //the icon
        override fun onOpenInNewTabRequested(url: String, navigateImmediately: Boolean): WebEngine? {
            val newTab
        override fun onCreateWindow(dialog: Boolean, userGesture: Boolean): View? {
            Log.d
""")
    (ctl.parent/'TabFilesStore.kt').write_text("""val fileName = stateFileName ?: (enginePrefix + (Utils.hashMD5(stateBytes) ?: return null))
        tab.savedState?.let {
            webEngine.restoreState(it)
            return true
        }
            e.printStackTrace()
            false
        }
    }
""")
    with (app/'webengine/webview/WebViewWebEngine.kt').open('a') as f: f.write('\n            webView?.restoreState(savedInstanceState)')
    with (app/'webengine/webview/WebViewEx.kt').open('a') as f:
        f.write("""
                callback.onReceivedIcon(icon)
            }

            override fun onCreateWindow
                if (pendingErrorPage?.url != url) pendingErrorPage = null
                callback.onPageFinished(url)
                evaluateJavascript(getGenericJSInjects(), null)
""")
    with (main/'MainActivity.kt').open('a') as f:
        f.write("""
    private var pendingIntent: Intent? = null
        if (intent.data == null) {
            controller.selectStartTab()
        } else {
            handleIntent(intent)
        }
        tabsLoaded = true
""")
    with (main/'view/tabs/TabsAdapter.kt').open('a') as f: f.write("""
import kotlinx.coroutines.Dispatchers
            vb.ivFavicon.setImageResource(R.mipmap.ic_launcher)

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
            }
""")
    browser_tests=root/'app/src/test/java/com/phlox/tvwebbrowser/browser'
    browser_tests.mkdir(parents=True,exist_ok=True)
    (browser_tests/'TabStateFilesTest.kt').write_text('    @Test\n    fun engineWithoutPrefixRestoresItsState()')
    (browser_tests/'BrowserControllerTabsTest.kt').write_text('    @Test\n    fun selectionIsStoredWhenTheTabChanges()')
    with (root/'app/common/src/main/java/com/phlox/tvwebbrowser/singleton/FaviconsPool.kt').open('a') as f:
        f.write("""
        if (fileName != null) {
            val file = File(favIconsDir(), fileName)
return digest.take(8).joinToString("") { "%02x".format(it) } + ".png"
""")
    with (main/'view/AddressSuggestionsView.kt').open('a') as f:
        f.write("""
import kotlinx.coroutines.launch
        var url: String? = null
            url = null
            ImageViewCompat.setImageTintList(icon, iconTint)
            url = row.url
            ImageViewCompat.setImageTintList(icon, iconTint)
            activity.lifecycleScope.launch {
                val favicon = loadFavicon(row.url) ?: return@launch
                //the row may show another url by now
                if (url != row.url) return@launch
            removeView(holders.removeAt(holders.size - 1).view)
""")
    with (root/'app/src/test/java/com/phlox/tvwebbrowser/singleton/FaviconsPoolTest.kt').open('a') as f:
        f.write("""
val file = File(dir, "old.png")
assertEquals("old.png", hosts["a.com"])
    @Test
    fun pageIconIsFoundAndStored()
""")
