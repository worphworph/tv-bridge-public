import json, os, subprocess, tempfile, unittest
from pathlib import Path
import adaptive_top_bottom_fixture
import tab_restore_fixture
import adaptive_lifecycle_fixture
import anr_fixture
import settings_performance_fixture
import tabs_open_fixture
import thumbnail_capture_fixture
import thumbnail_core_fixture
import adaptive_preview_fixture
import tab_preview_status_fixture
import engine_retention_fixture
import navigation_target_fixture
import tab_move_fixture
import tab_move_focus_fixture
import thumbnail_quality_fixture
import webview_lifecycle_cleanup_fixture
import blocked_request_fixture
import bridge_selection_fixture
import bridge_notice_fixture
import bridge_transfer_progress_fixture
PATCH=Path(__file__).resolve().parents[1]/'android/apply_patch.py'
import sys
sys.path.insert(0, str(PATCH.parent))
import adaptive_menu_fixture
class OverlayTests(unittest.TestCase):
    def fixture(self, root):
        a=root/'app/src/main/java/com/phlox/tvwebbrowser/activity/main/MainActivity.kt'
        b=root/'app/src/main/AndroidManifest.xml'; g=root/'app/build.gradle.kts'
        a.parent.mkdir(parents=True); g.parent.mkdir(exist_ok=True)
        (root/'gradle').mkdir()
        (root/'gradle/libs.versions.toml').write_text('geckoview = "157.0.20261005135250"\nandroid-compileSdkMinor = "1"\n')
        a.write_text('    private lateinit var uiMode: UiMode\n        controller.onActivityResume()\n        askWhoIsWatching()\n            if (shell.performAction(action, origin)) return\n    override fun onPause() {\n')
        with a.open('a') as out: out.write('    override fun navigate(url: String) {\n        shell.onTabsLoaded()\n')
        b.write_text('    <queries>\n    </queries>\n    <uses-permission android:name="android.permission.POST_NOTIFICATIONS" />\nandroid:icon="@mipmap/ic_launcher"\n        android:label="@string/app_name"\nandroid:icon="@mipmap/ic_launcher"\nandroid:label="@string/app_name_short"\nandroid:banner="@mipmap/banner"\n        <!-- the built-in player in a picture-in-picture window\n')
        g.write_text('applicationId = "com.phlox.tvwebbrowser"\nbuildConfigField("Boolean", "BUILT_IN_AUTO_UPDATE", "true")\n')
        with g.open('a') as f:
            f.write('versionName = "3.2.0"\nversionCode = 88\n    signingConfigs {\ngetByName("debug") {\ngetByName("release") {\ndependencies {\n}\n')
        (root/'app/proguard-rules.pro').write_text('# upstream rules\n')
        (a.parent/'TvShell.kt').write_text('        vb.vPopupMenu.show(vb.vActionBar.moreButton, items, alignEnd = true, endAlignTo = vb.vActionBar.functionsGroup,')
        with (a.parent/'TvShell.kt').open('a') as f:
            f.write('\n        vb.vCursorMenu.show(tab, uiHost, cursorDrawer, baseUri, linkUri, srcUri, title, altText, textContent, x, y)')
        with (a.parent/'TvShell.kt').open('a') as f:
            f.write('\n    private var renderedTabIdentity: Int? = null\n    private fun revealMenuOverlay(onShown: (() -> Unit)?) {\n        menuOverlayClosing = true\n        uiHandler.removeCallbacks(displayThumbnailRunnable)')
        with (a.parent/'TvShell.kt').open('a') as f:
            f.write('\n    override fun dispatchKeyEvent(event: KeyEvent): Boolean {\n        updatePageCovered()\n        true')
        with (a.parent/'TvShell.kt').open('a') as f:
            f.write('\n        vb.vActionBar.tracksFocus = true\n        coverPage(true)\n\n        val currentTab = controller.currentTab.value')
        (root/'app/src/main/res/drawable').mkdir(parents=True)
        for name in ('ic_warning.xml','ic_error.xml'):
            (root/'app/src/main/res/drawable'/name).write_text('android:tint="@color/icon_tint"')
        with (a.parent/'TvShell.kt').open('a') as f:
            f.write('\n        pageVideoHint.setPage(page)\n        vb.vVideosPanel.render(videos)\n        pageVideoHint.setMediaVideo(video)\n        updatePlayingVideo()\n        pageVideoHint.setMedia(media)\n        updatePlayingVideo()\n        add(pageVideoHint.backCallback)\nprivate fun updatePageCovered() = pageVideoHint.setBlocked(isPageCovered())\noverride fun takesDpad(): Boolean = vb.vPlayerScreen.isOpen || vb.vVideoChoice.isOpen || videoMode.isActive')
        with (a.parent/'TvShell.kt').open('a') as f:
            f.write('\n    override fun showPage() {')
        with (a.parent/'TvShell.kt').open('a') as f:
            f.write('''\n        val currentTab = controller.currentTab.value
        //a restored tab has the url the alias loaded
        if (currentTab == null || HomePageUrl.isHomePage(currentTab.url, AppContext.provideConfig())) {
            //a blank home page has nothing to do on it but the address, as a new tab
            if (settingsModel.homePageMode == Config.HomePageMode.BLANK) {
                showMenuOverlay { vb.vActionBar.catchFocus() }
            } else {
                showMenuOverlay()
            }
        }
        val texts = pendingTexts.toList()
            vb.vActionBar.setAddressBoxText(state.url)
        }
    }''')
        # Synthetic anchor fixtures for the Sofa-style overlay; real pinned sources
        # are checked independently by the release's exact-upstream overlay check.
        import runpy
        specs=runpy.run_path(str(PATCH.parent/'sofa_video_overlay.py'))['PATCHES']
        for rel, changes in specs.items():
            path=a.parent/rel
            path.parent.mkdir(parents=True,exist_ok=True)
            path.write_text('\n'.join(old for old,_ in changes))
        with (a.parent/'TvShell.kt').open('a') as f:
            f.write('\n    }).apply { upHint = activity.getString(R.string.video_osd_cursor) }')
        socks=root/'app/src/test/java/com/phlox/tvwebbrowser/net/dns/LocalSocksRelayTest.kt'
        socks.parent.mkdir(parents=True,exist_ok=True)
        socks.write_text('        assertTrue(runCatching { Socket("127.0.0.1", port).close() }.isFailure)')
        media=root/'app/src/main/assets/media_controls.js'
        media.parent.mkdir(parents=True,exist_ok=True)
        media.write_text('    function report() {\n        var m = target();\n        if (!m) {\n            post(JSON.stringify({media: false}));\n            media: true,\n            playing:\n    window.addEventListener(\'resize\', report, true);')
        common=root/'app/common/src/main/java/com/phlox/tvwebbrowser/webengine'
        common.mkdir(parents=True,exist_ok=True)
        (common/'MediaPlaybackSupport.kt').write_text('    val buffered: Double? = null,')
        (common/'MediaFrames.kt').write_text('            drm = json.optBoolean("drm"),')
        renderer=common.parent/'widgets/cursor/CursorRenderer.kt'
        renderer.parent.mkdir(parents=True,exist_ok=True)
        renderer.write_text('class CursorRenderer(context: Context)')
        (common/'PageVideos.kt').write_text('''    val subtitles: List<PageSubtitle> = emptyList(),
        subtitles = a.subtitles.ifEmpty { b.subtitles })
        "audio/x-mpegurl")
                subtitles = subtitles)''')
        (media.parent/'page_videos.js').write_text('''    function add(url, element, info, type) {
        var type = entry.contentType;
        var videos = all('video');
        trackSubtitles = tracks;
        if (changed) schedule();
            var info = {width: v.videoWidth, height: v.videoHeight, duration: v.duration};
            add(v.currentSrc || v.src, true, info);
        if (e.target && e.target.tagName == 'VIDEO') scanElements();
        ['loadedmetadata', 'durationchange', 'play', 'emptied']
        if (e.persisted) {
            lastSent = '';
            schedule();''')
        cursor=a.parent/'view/CursorMenuView.kt'
        cursor.parent.mkdir(exist_ok=True)
        cursor.write_text('    /** Closes the menu on Back while it is shown */\n    init {\n vb.btnZoomIn.hasFocus() || vb.btnZoomOut.hasFocus())){\n        // the grab mode of a mouse scrolls, that of a finger drags\nval buttons = arrayOf(vb.btnContextMenu, vb.btnZoomOut, vb.btnZoomIn, vb.btnDPADMode)')
        layout=root/'app/src/main/res/layout/view_cursor_menu.xml'
        layout.parent.mkdir(parents=True)
        layout.write_text('''<ImageView xmlns:android="http://schemas.android.com/apk/res/android" xmlns:app="http://schemas.android.com/apk/res-auto" android:layout_width="@dimen/ds_cursor_menu_size"
    android:layout_height="@dimen/ds_cursor_menu_size"
        android:id="@+id/btnDPADMode"
        android:layout_marginBottom="@dimen/ds_cursor_menu_inset"
        android:src="@drawable/ic_dpad_mode"
        app:layout_constraintBottom_toBottomOf="parent"
        app:layout_constraintEnd_toEndOf="parent"
        app:layout_constraintStart_toStartOf="parent" />''')
        (a.parent/'BrowserShell.kt').write_text('    interface Host {\n    fun showPage()')
        settings=a.parent/'SettingsNavigator.kt'
        settings.write_text('Row.Info(Key.INFO, string(R.string.web_browser_optimized_for_tvs),\nRow.Link(Key.LINK_SOURCE, string(R.string.settings_source_code), URL_SOURCE)\n    enum class Key {\n            else -> when (row.key) {\n    private fun advancedSections(): List<Section> {\n        val sections = arrayListOf(Section(null, listOf(\n')
        engine=root/'app/common/src/main/java/com/phlox/tvwebbrowser/webengine/WebEngine.kt'
        engine.parent.mkdir(parents=True,exist_ok=True)
        engine.write_text('    fun evaluateJavascript(script: String)\n    fun restoreState(savedInstanceState: Any)')
        gecko=root/'app/gecko/src/main/java/com/phlox/tvwebbrowser/webengine/gecko/GeckoWebEngine.kt'
        gecko.parent.mkdir(parents=True)
        gecko.write_text('    private var topFramePort: WebExtension.Port? = null\n    fun onFrameGone(port: WebExtension.Port) {\n    fun onPageStartedForFrames() {\n')
        with gecko.open('a') as f: f.write('\n' + "    override fun onLongPress(x: Int, y: Int) {\n        // There is a small delay so that if MyContentDelegate.onContextMenu (with more contextual data) is triggered first,\n        // this \"second\" call will be ignored by the CursorMenuView.\n        uiHandler.postDelayed(\n            {\n                callback?.onContextMenu(webView!!.cursorDrawerDelegate, navigationDelegate.locationURL,\n                    null, null, null, null, null, x, y)\n            }, 100\n        )\n    }")
        webview=a.parent.parent.parent/'webengine/webview'
        webview.mkdir(parents=True)
        (webview/'WebViewWebEngine.kt').write_text('    private var webView: WebViewEx? = null\n        override fun onPageStarted(url: String?) {\n' + "    override fun onLongPress(x: Int, y: Int) {\n        webView?.let {\n            it.evaluateJavascript(Scripts.LONG_PRESS_SCRIPT) { href ->\n                val linkUrl = if (href == \"null\") null else href\n                webViewCallback.onContextMenu(\n                    it.currentOriginalUrl.toString(),\n                    linkUrl, x, y\n                )\n            }\n        }\n    }")
        with (webview/'WebViewWebEngine.kt').open('a') as f: f.write('\n            this.webView = webView\n    private fun dropView() {\n')
        with (webview/'WebViewWebEngine.kt').open('a') as f: f.write('\n        override fun onRenderProcessGone(didCrash: Boolean) {\n            val url = webView.url ?: tab.url\n        get() = webView?.url')
        with (webview/'WebViewWebEngine.kt').open('a') as f: f.write('\n    override fun restoreState(savedInstanceState: Any) {')
        (webview/'Scripts.kt').write_text("var element = window.TVBRO_activeElement;\nif (element != null) {\n  if ('A' == element.tagName) {\n    element.protocol+'//'+element.host+element.pathname+element.search+element.hash;\n  } else if (element.src != null) {\n    element.src;\n  }\n}")
        delegate=gecko.parent/'delegates/AppContentScriptPortDelegate.kt'
        delegate.parent.mkdir()
        delegate.write_text('        when {\n')
        js=root/'app/gecko/src/main/assets/extensions/generic/content.js'
        js.parent.mkdir(parents=True)
        js.write_text('// fixture')
        for rel,body in [
            ('browser/BrowserController.kt','    fun isAdBlockEnabled(tab: BrowserTab): Boolean {\n    fun setSiteAdBlock(tab: BrowserTab, enabled: Boolean): Job? {\n    suspend fun changePopupBlockingLevel(newLevel: Int, tab: BrowserTab) {'),
            ('browser/TabPolicies.kt','    override fun shouldBlockNewWindow(dialog: Boolean, userGesture: Boolean): Boolean {'),
            ('model/dao/HistoryDao.kt','interface HistoryDao {'),
            ('data/HistoryRepository.kt','    suspend fun last(limit: Int)'),
            ('model/dao/DownloadDao.kt','interface DownloadDao {'),
            ('data/DownloadsRepository.kt','    suspend fun get(id: Long)')]:
            p=a.parent.parent.parent/rel
            p.parent.mkdir(parents=True,exist_ok=True)
            p.write_text(body)
        favicon=root/'app/src/test/java/com/phlox/tvwebbrowser/singleton/FaviconsPoolTest.kt'
        favicon.parent.mkdir(parents=True)
        favicon.write_text('waitUntil { hosts["a.com"] != "old.png" }')
        with gecko.open('a') as f: f.write('\nLog.d(TAG, "loadUrl($url)")')
        (gecko.parent/'delegates/MyNavigationDelegate.kt').write_text('Log.d(TAG, "onLocationChange: $url")\n' + ('+ request.uri\n                    + " triggerUri="\n                    + request.triggerUri\n') * 2)
        controller=a.parent.parent.parent/'browser/BrowserController.kt'
        with controller.open('a') as f:
            f.write('\n        changeTab(tabsStates.firstOrNull { it.selected } ?: tabsStates[0])\n        val snapshot = tab.toEntity()\n        val files = if (withFiles) {\nLog.d(TAG, "openInNewTab: url: $url, index: $index, navigateImmediately: $navigateImmediately")\nLog.d(TAG, "navigate: $url")')
        with controller.open('a') as f: f.write('\n        TVBro.container.adBlock.awaitLoaded(AD_BLOCK_LOAD_TIMEOUT_MS)\n            needReloadUrl = !tabFiles.restoreEngineState(newTab)')
        (controller.parent/'UrlRouter.kt').write_text('Log.d(TAG, "route: network url: $url")')
        (controller.parent/'VisitedHistoryLogger.kt').write_text('Log.d(TAG, "logVisited: $url")')
        (a.parent.parent.parent/'TVBro.kt').write_text('Class.forName(BuildConfig.WEB_ENGINE_CLASS)\n    override fun onActivityResumed(activity: Activity) {}\n')
        with a.open('a') as f: f.write('\n        WebEngineFactory.initialize(this@MainActivity, shell.tabsContainer)\n')
        with (webview/'WebViewWebEngine.kt').open('a') as f: f.write('\n                    showWebViewNotAvailableDialog(activity)\n')
        with a.open('a') as f: f.write('\n    override fun onTrimMemory(level: Int) {\n    override fun onStop() {\n    override fun onResume() {\n    override fun onDestroy() {\n')
        for rel, body in [["src/main/java/com/phlox/tvwebbrowser/adblock/parser/FilterParser.kt","            \":has(\", \":has-text(\",\n        return CosmeticFilter(selector, marker.exception, domains, text)\nPseudo-classes only ad blockers understand (`:has()` too: old WebViews do not know it)"],["src/main/java/com/phlox/tvwebbrowser/adblock/FilterEngine.kt","            if (inRule > 0) sb.append(',')\n            sb.append(cosmetics.selector(selector))"],["src/main/java/com/phlox/tvwebbrowser/adblock/FilterCompiler.kt","const val VERSION = 6"],["src/test/java/com/phlox/tvwebbrowser/adblock/parser/FilterParserTest.kt","        assertEquals(SkipReason.PROCEDURAL, skipReason(\"example.com##div:has(> a[href*=\\\"ads\\\"])\"))\n    fun selectorsThatWouldBreakTheStylesheetAreSkipped() {"],["src/test/java/com/phlox/tvwebbrowser/adblock/HidingTest.kt","    fun nonAsciiSelectorsAndDomains() {"]]:
            f=root/'adblock'/rel
            f.parent.mkdir(parents=True,exist_ok=True)
            f.write_text(body)
        parser=root/'adblock/src/main/java/com/phlox/tvwebbrowser/adblock/parser/FilterParser.kt'
        with parser.open('a') as f:
            f.write('\n        marker.skipReason?.let { throw SkipException(it) }\n        val selector = text.substring(marker.end).trim()\n    // --- Requests ---')
        parser_test=root/'adblock/src/test/java/com/phlox/tvwebbrowser/adblock/parser/FilterParserTest.kt'
        with parser_test.open('a') as f:
            f.write('\n        assertEquals(SkipReason.PROCEDURAL, skipReason("example.com#?#div:-abp-has(> .ad)"))')
        with controller.open('a') as f:
            f.write('\n            tab.blockedAds = 0\n            tab.blockedAds++')
        for rel, body in [["src/main/java/com/phlox/tvwebbrowser/adblock/ResourceType.kt","    fun fromWebExtension(type: String?): Int = when (type) {"],["src/test/java/com/phlox/tvwebbrowser/adblock/ResourceTypeTest.kt","class ResourceTypeTest {"]]:
            file=root/'adblock'/rel
            file.parent.mkdir(parents=True,exist_ok=True)
            file.write_text(body)
        ad_app=root/'app/src/main/java/com/phlox/tvwebbrowser/browser/adblock/AppEngineAdBlocker.kt'
        ad_app.parent.mkdir(parents=True,exist_ok=True)
        ad_app.write_text("""topUrl: Uri?): Boolean {
override fun shouldBlockPopup(url: Uri, openerUrl: Uri?): Boolean {
override fun shouldCancelNavigation(url: Uri, pageUrl: Uri?): Boolean {
override fun hidingStyles(documentUrl: Uri, topUrl: Uri?): PageHidingStyles {
override fun genericHidingStyles(documentUrl: Uri, topUrl: Uri?, classes: List<String>, ids: List<String>): String {""")
        (webview/'WebViewEx.kt').write_text('                val ad = blocker.shouldBlock(request.url, null, request.requestHeaders["Accept"], isMainFrame, page, page)')
        with (webview/'WebViewEx.kt').open('a') as f:
            f.write("""
    private val elementHiding = WebViewElementHiding(this) { requestPageUrl ?: currentOriginalUrl }
    override fun loadUrl(url: String) {
        when {
                return false
            }

            override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
                elementHiding.onPageFinished()
                pageZoom.onPageFinished()
""")
        adbase=root/'adblock/src/main/java/com/phlox/tvwebbrowser/adblock'
        with (adbase/'FilterEngine.kt').open('a') as f:
            f.write('''
fun hidingStyles(pageUrl: String, pageHost: String): HidingStyles = try {
        hiding(pageUrl, pageHost)
private fun hiding(pageUrl: String, pageHost: String): HidingStyles {
        if (!generic) return HidingStyles(css(selectors), false)
return HidingStyles(common + css(selectors), c.hasGeneric)
return HidingStyles(css(selectors), c.hasGeneric)
class HidingStyles(val css: String, val generic: Boolean) {''')
        (adbase/'engine').mkdir(exist_ok=True)
        (adbase/'engine/CosmeticIndex.kt').write_text('    val hasGeneric: Boolean get() = genericKeys.isNotEmpty()')
        with parser_test.open('a') as f:
            f.write('\n        assertEquals(SkipReason.PROCEDURAL, skipReason("example.com##.post:has-text(Sponsored)"))')
        with ad_app.open('a') as f:
            f.write('\nval styles = engine.hidingStyles(page.toString(), page.host!!)\nreturn PageHidingStyles(styles.css, styles.generic)')
        (common/'EngineAdBlocker.kt').write_text('    /**\n     * Whether to block a window (tab)\ndata class PageHidingStyles(val css: String, val generic: Boolean) {')
        (ad_app.parent/'AdBlockService.kt').write_text('private fun loadEngine(): Boolean')
        ad_service_test=root/'app/src/test/java/com/phlox/tvwebbrowser/browser/adblock/AdBlockServiceTest.kt'
        ad_service_test.parent.mkdir(parents=True,exist_ok=True)
        ad_service_test.write_text('aRestartLoadsTheEngineFileWithoutTheNetwork')
        (ad_service_test.parent/'AppEngineAdBlockerTest.kt').write_text('popupsAreBlockedByPopupFiltersAndThoseOfAdSites')
        (ad_app.parent/'FilterListsStore.kt').write_text('''    var customUrl = ""
        customUrl = ""
        val json
            customUrl = json.optString("customUrl")
        if (customUrl.isNotEmpty()) sources += FilterListInfo(FilterListCatalog.CUSTOM, "", customUrl)
    fun save() {
.put("customUrl", customUrl).put("lists", lists)''')
        (ad_app.parent/'ListFetcher.kt').write_text('connection.inputStream.use { input -> destination.outputStream().use { input.copyTo(it) } }')
        (delegate.parent/'AppWebExtensionBackgroundPortDelegate.kt').write_text('''        return blocker.shouldBlock(Uri.parse(url), type, null, type == "main_frame", document?.let(Uri::parse),
            top?.let(Uri::parse))''')
        (root/'app/gecko/src/main/assets/extensions/generic/background.js').write_text('''                    type: details.type,
tvBroPort.onMessage.addListener(response => {
        checkPages = !!response.checkPages;
    request.resolve({ cancel: response.data.block });
                url: details.url });''')
        with (delegate.parent/'AppWebExtensionBackgroundPortDelegate.kt').open('a') as f:
            f.write('''\n        var block = false
        try {
            block = isBlockedSite(details) || isAd(details)
            val data = JSONObject().put("requestId", requestId).put("block", block)''')
        (webview/'WebViewElementHiding.kt').write_text('put("generic", styles?.generic ?: false).toString()\n        @JavascriptInterface\n        fun generic(\n                    //WebView runs no document start script')
        with delegate.open('a') as f:
            f.write('\nreply.put("css", styles.css).put("generic", styles.generic)')
        (media.parent/'element_hiding.js').write_text('''    const style = doc.createElement('style');
    style.setAttribute('data-tvbro-hiding', '');

    // the head may not exist yet at the start of the document, and pages may remove the element
    function attach() {
        const parent = doc.head || doc.documentElement;
        if (parent && style.parentNode !== parent) parent.appendChild(style);
    }

    function add(css) {
        if (!css) return;
        style.appendChild(doc.createTextNode(css));
        attach();
    }
root.querySelectorAll(api.frames ? '[id],[class],iframe,frame' : '[id],[class]')
    api.styles(result => {
        if (!result) return;
        add(result.css);
        const generic = result.generic;
observer.observe(doc, { childList: true, subtree: true, attributes: true, attributeFilter: ['class', 'id'] });
            later();
        }
    });
}''')
        (ad_app.parent/'FilterListCatalog.kt').write_text('        FilterListInfo(EASYPRIVACY, "EasyPrivacy", "https://easylist.to/easylist/easyprivacy.txt"),')
        with settings.open('a') as f:
            f.write('\n        val regional = regionalLists()\nelse -> context.resources.getQuantityString(R.plurals.settings_filter_count, list.filters, list.filters)')
            f.write('\n        if (store.adBlockEnabled) sections += Section(string(R.string.settings_group_filter_lists), filterListRows())\n        val lastUpdate: Long, val skipped: Int\n    )\n        rows += Row.Field(Key.CUSTOM_LIST, string(R.string.settings_custom_filter_list),\n            state.custom?.let { listState(it) }, state.customUrl, string(R.string.settings_custom_filter_list_hint))')
        (parser_test.parent/'RealListsParseTest.kt').write_text('''            //most of a list of this syntax is supported
            assertTrue("${list.name}: skipped ${stats.skippedTotal} of ${filters + stats.skippedTotal}",''')
        # Update 43: model, controller, UI and catalog anchors added to the overlay.
        (controller.parent/'BrowserState.kt').write_text('    data class PopupBlocked(val newTab: Boolean) : BrowserUiEvent')
        with controller.open('a') as f:
            f.write('''
            sendUiEvent(BrowserUiEvent.PopupBlocked(newTab))
            if (policies.shouldBlockNewWindow(dialog, userGesture)) {
                onBlockedDialog(!dialog)
                return null
            }''')
        with (controller.parent/'TabPolicies.kt').open('a') as f:
            f.write('\n        if (tab.url == Config.HOME_PAGE_URL) return false')
        with (a.parent/'TvShell.kt').open('a') as f:
            f.write('\n                NotificationView.show(vb.rlRoot, R.drawable.ic_block_popups, msg)')
        with a.open('a') as f:
            f.write('\n                .setSingleChoiceItems(R.array.popup_blocking_level, currentBlockPopupsLevelValue) { dialog, itemId ->')
        with (ad_app.parent/'FilterListCatalog.kt').open('a') as f:
            f.write('''
    )

    val regional: List<FilterListInfo>
    fun defaults(language: String): Set<String> =
        setOfNotNull(EASYLIST, EASYPRIVACY, regional.firstOrNull { language in it.languages }?.id)''')
        (renderer.parent/'CursorDrawerDelegate.kt').write_text('class CursorDrawerDelegate(val context: Context, val surface: View, private val target: PointerTarget)')
        # Full native profile editor anchors.
        with a.open('a') as f:
            f.write("\n        super.onCreate(savedInstanceState)")
        with settings.open('a') as f:
            f.write("\n        APPEARANCE(R.string.settings_appearance, R.drawable.ic_appearance),\n        val webEngineDebug: Boolean\n    )\n        var theme: Config.Theme\n\n        fun restart()\n        /** Lets the user choose a PIN\n        fun restart()\n        fun choosePin\n                Key.BAR_LAYOUT -> host.editBarLayout()\n        return store.interfaceMode != startup.interfaceMode || store.theme != startup.theme ||\n        Category.REMOTE -> string(R.string.settings_summary_remote)\n        Category.APPEARANCE -> appearanceSections()\n    private fun appearanceSections(): List<Section> {")
        (a.parent/'AppSettings.kt').write_text("            config.interfaceMode, config.theme.value, config.webviewUseAlgorithmicDarkeningWithDarkUiMode, config.webEngineDebug)\n    override val supportsDarkening: Boolean\n    override fun choosePin(onChosen: (String?) -> Unit) = PinDialog.choose(activity, onChosen)")
        with (a.parent/'AppSettings.kt').open('a') as f: f.write('\n            updating = status.updating, lastUpdate = status.lastUpdate, skipped = status.skipped,')
        appearance_view = a.parent/'view'
        appearance_view.mkdir(parents=True, exist_ok=True)
        (appearance_view/'SettingsScreenView.kt').write_text('        override fun restart() = callback.restart()\n            row.findViewById<TextView>(R.id.tvTitle).setText(category.title)')
        (appearance_view/'PhoneSettingsView.kt').write_text('        override fun restart() = callback.restart()')
        address_field = root/'app/src/main/res/drawable/ds_address_field_bg.xml'
        address_field.parent.mkdir(parents=True, exist_ok=True)
        address_field.write_text(('?attr/tbColorDsSurface"\n' * 3) + ('?attr/tbColorDsSurfaceFocused"\n' * 2))
        tab_background = root/'app/src/main/res/drawable/ds_tab_bg.xml'
        tab_background.write_text(('?attr/tbColorDsSurface"\n' * 2) + ('?attr/tbColorDsSurfaceFocused"\n' * 2))
        (tab_background.parent/'ds_tab_card_bg.xml').write_text('            <solid android:color="?attr/tbColorDsSurface" />\n            <stroke android:color="?attr/tbColorDsSelected"')
        theme_file = root/'app/src/main/res/values/themes.xml'
        theme_file.parent.mkdir(parents=True, exist_ok=True)
        theme_file.write_text("        <item name=\"tbColorDsAccent\">@color/ds_accent</item>\n        <item name=\"tbColorDsBgPage\">@color/ds_dark_bg_page</item>\n        <item name=\"tbColorDsBgChrome\">@color/ds_dark_bg_chrome</item>\n        <item name=\"tbColorDsSurface\">@color/ds_dark_surface</item>\n        <item name=\"tbColorDsSurfaceFocused\">@color/ds_dark_surface_focused</item>\n        <item name=\"tbColorDsTab\">@color/ds_dark_tab</item>\n        <item name=\"tbColorDsMenu\">@color/ds_dark_menu</item>\n        <item name=\"tbColorDsControl\">@color/ds_dark_control</item>\n        <item name=\"tbColorDsControlFocused\">@color/ds_dark_control_focused</item>\n        <item name=\"tbColorDsControlSelected\">@color/ds_dark_control_selected</item>\n        <item name=\"tbColorDsLine\">@color/ds_dark_line</item>\n        <item name=\"tbColorDsLineStrong\">@color/ds_dark_line_strong</item>\n        <item name=\"tbColorDsDivider\">@color/ds_dark_divider</item>\n        <item name=\"tbColorDsInk\">@color/ds_dark_ink</item>\n        <item name=\"tbColorDsInkFaint\">@color/ds_dark_ink_faint</item>\n        <item name=\"tbColorDsIcon\">@color/ds_dark_icon</item>")
        # Actual DownloadsNavigator/TvShell anchors, verified separately against pinned upstream.
        with (a.parent/'TvShell.kt').open('a') as f:
            f.write('\n    private val downloadsModel = ActiveModelsRepository.get(DownloadsModel::class, activity)\n        override val downloads get() = downloadsModel.downloads\n        override val downloadCommands get() = host.downloadCommands\n    override fun performAction(action: BrowserAction, origin: ActionOrigin): Boolean {\n        lifecycleScope.launch { downloadsModel.events.collect(::onDownloadEvent) }')
        (a.parent/'DownloadsNavigator.kt').write_text('        fun onScreenShown(shown: Boolean) {}\n        host.render(Screen(shown, filters, filter, freeSpace), focus)\n    fun actionsOf(item: DownloadItem): List<Action> {\n    fun perform(item: DownloadItem, action: Action) {\n        val finished = all.filter { !it.isActive }\nClearAllRequest(finished.size, all.size - finished.size, filesSize)')
        (a.parent/'DeviceDownloads.kt').write_text('    override fun fileExists(item: DownloadItem): Boolean = DownloadFiles.exists(activity, item.filepath)\n        DownloadFileActions.deleteFile(activity, item.toDownload())')
        (a.parent.parent.parent/'browser'/'DownloadsModel.kt').write_text('    val downloads: StateFlow<List<DownloadItem>> = _downloads.asStateFlow()\n                _downloads.value = items')
        action_bar = a.parent/'view'/'ActionBar.kt'
        action_bar.parent.mkdir(parents=True, exist_ok=True)
        action_bar.write_text('    private fun showState() {\nbuttons[BrowserAction.NAVIGATE_BACK]?.button?.imageAlpha = if (canGoBack) OPAQUE else DIMMED\nbuttons[BrowserAction.NAVIGATE_FORWARD]?.button?.imageAlpha = if (canGoForward) OPAQUE else DIMMED\nit.button.imageAlpha = if (pageVideoCount > 0) OPAQUE else DIMMED\nimport com.phlox.tvwebbrowser.utils.Utils\n    private var activeDownloads = 0\n            showCount(it, activeDownloads)\n                context.getString(R.string.downloads)\n            }\n        }')
        action_bar_test = root/'app/src/test/java/com/phlox/tvwebbrowser/activity/main/view/ActionBarLayoutTest.kt'
        action_bar_test.parent.mkdir(parents=True, exist_ok=True)
        action_bar_test.write_text('    fun stateSurvivesARebuild() {')
        nav_test=root/'app/src/test/java/com/phlox/tvwebbrowser/activity/main/DownloadsNavigatorTest.kt'
        nav_test.parent.mkdir(parents=True,exist_ok=True)
        nav_test.write_text('    private fun navigator(look: Look, deviceFiles: Boolean = true) = DownloadsNavigator(context, downloads, commands, device,\n    private fun shownIds() = screen.items.map { it.id }')
        settings_test=root/'app/src/test/java/com/phlox/tvwebbrowser/activity/main/SettingsNavigatorTest.kt'
        settings_test.write_text('''        override var theme = Config.Theme.SYSTEM
        override fun restart() { log += "restart" }
    fun restartIsOfferedWhileASettingDiffersFromTheStart() {
    fun filterListsOnlyWhileAdsAreBlocked() {
        val navigator = navigator(tvUi = true)
        val regional = FilterListCatalog.regional
        assertEquals(0, row<Row.Choice>(Key.REGIONAL_LIST).selected)
        navigator.choose(Key.REGIONAL_LIST, 2)
        assertTrue(regional[1].id in store.enabledLists)
        assertEquals(2, row<Row.Choice>(Key.REGIONAL_LIST).selected)''')
        events_test=root/'app/src/test/java/com/phlox/tvwebbrowser/browser/BrowserControllerEventsTest.kt'
        events_test.parent.mkdir(parents=True,exist_ok=True)
        events_test.write_text('assertEquals(listOf(BrowserUiEvent.PopupBlocked(false)), events)\nassertEquals(listOf<BrowserUiEvent>(BrowserUiEvent.PopupBlocked(true)), events)')
        # Real page-zoom teardown recovery anchors (synthetic source only).
        with events_test.open('a') as f:
            f.write('\n    private val eventsScope = CoroutineScope(Dispatchers.Unconfined)\n')
            f.write('        controller.clear()\n        AppDatabase.setInstanceForTests(null)\n        db.close()\n')
            f.write('        controller.zoomOut(tab) { told += it }\n' * 8)
            f.write('        controller.zoomIn(tab) { told += it }\n' * 3)
            f.write('        controller.zoomOut(tab) { fail("the home page has no page zoom") }\n')


        # Isolated generated Chromium preview: explicit anchors, with independent
        # exact-upstream validation of the real Kotlin sources.
        with (webview/'WebViewEx.kt').open('a') as f:
            f.write('''
                     val profile: String? = null) : WebView(context) {
    private val pageZoom = WebViewPageZoom(this)
        { callback.onPageVideosChanged(it) }, { callback.onMediaVideoChanged(it) })
        setOnLongClickListener { v ->
        WebViewWidevine.install(this)
        WebViewBlobDownloads.install(this)
        addJavascriptInterface(jsInterface, "TVBro")
                val url = request.url.toString()
                //Ask a parent
    override fun restoreState(inState: Bundle): WebBackForwardList? {
''')
        with (webview/'WebViewElementHiding.kt').open('a') as f:
            f.write('\nprivate val webView: WebView, private val topUrl:\n        webView.addJavascriptInterface(Bridge(), BRIDGE)\n        if (documentStart) WebViewCompat.addDocumentStartJavaScript')
        (webview/'WebViewPageZoom.kt').write_text('internal class WebViewPageZoom(private val webView: WebView) {\n        webView.addJavascriptInterface(Bridge(), BRIDGE)\n        if (documentStart) WebViewCompat.addDocumentStartJavaScript')
        (webview/'WebViewMediaControls.kt').write_text('private val onMediaVideoChanged: (PageVideoMatch) -> Unit) {\n    init {\n        if (allFrames) {')
        with (webview/'WebViewWebEngine.kt').open('a') as f:
            f.write('''
            val webView = WebViewEx(activityContext, webViewCallback, jsInterface, profile)
            WebViewVisitedLinks.onViewCreated(activityContext, profile)
    override fun getCookies(url: String): String? = WebViewProfiles.cookieManager(profile).getCookie(url)
    private fun applySiteView(url: String?): Boolean {
    override fun loadUrl(url: String) {
''')
        (webview/'WebViewProfiles.kt').write_text('''    const val INCOGNITO = "incognito"
            if ((name == INCOGNITO && !incognito) || (name == KIDS && !kidsData)) {''')
        with controller.open('a') as f:
            f.write('''
        if (tab != null) {
            tab.certificateErrorHost = null
        val tab = BrowserTab(url = url, incognito = config.incognitoMode)
        if (navigateImmediately) {
            navigate(url)
        if (wv == null) {
            wv = host.createTabView(newTab)
''')
        (controller.parent/'HomePageUrl.kt').write_text('            Config.HomePageMode.HOME_PAGE -> Config.HOME_PAGE_URL')
        favicon_pool=common.parent/'singleton/FaviconsPool.kt'
        favicon_pool.parent.mkdir(parents=True,exist_ok=True)
        favicon_pool.write_text('    suspend fun get(urlOrHost: String): Bitmap? {')
        (a.parent/'view/TabMenuView.kt').write_text('''        fun moveTab(tab: BrowserTab, offset: Int)
        onRow(vb.llMoveRight) { callback?.moveTab(it, 1) }
        setUsable(vb.llMoveRight, index < count - 1)''')
        (layout.parent/'view_tab_menu.xml').write_text('<merge xmlns:android="http://schemas.android.com/apk/res/android">\n<LinearLayout>\n  </LinearLayout>\n</merge>')
        with (a.parent/'TvShell.kt').open('a') as f:
            f.write('\n        override fun closeTab(tab: BrowserTab) = closeTabInPlace(tab)')
        with settings.open('a') as f:
            f.write('\n        val sections = arrayListOf(Section(string(R.string.settings_group_search), search),')
        # Local adaptive theme hooks; originals remain untouched when disabled.
        with (a.parent/'TvShell.kt').open('a') as f:
            f.write('\n    override fun render(state: CurrentTabState) {\n    override fun onUiEvent(event: BrowserUiEvent) {')
        with settings.open('a') as f:
            f.write('\n            Key.DARKENING -> store.darkening = !store.darkening')
        adaptive_top_bottom_fixture.augment(root)
        adaptive_menu_fixture.augment(root)
        tab_restore_fixture.augment(root)
        adaptive_lifecycle_fixture.augment(root)
        anr_fixture.augment(root)
        settings_performance_fixture.augment(root)
        tabs_open_fixture.augment(root)
        thumbnail_capture_fixture.augment(root)
        thumbnail_core_fixture.augment(root)
        adaptive_preview_fixture.augment(root)
        tab_preview_status_fixture.augment(root)
        engine_retention_fixture.augment(root)
        navigation_target_fixture.augment(root)
        tab_move_fixture.augment(root)
        tab_move_focus_fixture.augment(root)
        thumbnail_quality_fixture.augment(root)
        webview_lifecycle_cleanup_fixture.augment(root)
        blocked_request_fixture.augment(root)
        tls = root/'app/src/main/res/xml/network_security_config.xml'
        tls.parent.mkdir(parents=True,exist_ok=True)
        tls.write_text('<network-security-config>\n    <base-config cleartextTrafficPermitted="true">\n        <trust-anchors>\n            <certificates src="system" />\n            <certificates src="@raw/isrg_root_x1" />\n            <certificates src="@raw/isrg_root_x2" />\n        </trust-anchors>\n    </base-config>\n</network-security-config>\n')

        bridge_selection_fixture.augment(root)
        bridge_notice_fixture.augment(root)
        bridge_transfer_progress_fixture.augment(root)
        return a,b,g
    def test_optional_foreground_and_vpn_combinations(self):
        for diagnostics in ('0','1'):
            for vpn in ('0','1'):
                with self.subTest(diagnostics=diagnostics,vpn=vpn), tempfile.TemporaryDirectory() as tmp:
                    root=Path(tmp);a,b,g=self.fixture(root)
                    env={k:v for k,v in os.environ.items() if k not in ('TV_BRIDGE_RELEASE_ENDPOINT','TV_BRIDGE_DEVICE_TOKEN')}
                    env.update(TV_BRIDGE_FOREGROUND_DIAGNOSTICS=diagnostics,TV_BRIDGE_EXPERIMENTAL_VPN=vpn)
                    result=subprocess.run(['python3',str(PATCH),str(root),'--synthetic-v57-fixture'],capture_output=True,env=env)
                    self.assertEqual(result.returncode,0,result.stderr)
                    engine=(a.parent/'BridgeEngineSelection.kt').read_text()
                    activity=a.read_text()
                    self.assertEqual('tv_bridge_lifecycle_v1' in engine,diagnostics=='1')
                    self.assertEqual('getHistoricalProcessExitReasons' in engine,diagnostics=='1')
                    self.assertEqual('traceInputStream' in engine,diagnostics=='1')
                    self.assertIn('fun panelCheckpoint(stage: String)', engine)
                    self.assertEqual('lifecycle_diagnostics' in activity,diagnostics=='1')
                    self.assertEqual('logTestAction(' in activity,diagnostics=='1')
                    self.assertIn('fun recoverFromWebViewFailure',engine)
                    self.assertIn('exitProcessAfterMainActivityFinish(restartMainActivity = true)',engine)
                    self.assertIn('BridgeRuntime.detach(this)',activity)
                    self.assertIn('BridgeRuntime.mainFocused(this)',activity)
                    self.assertEqual('BridgeVpnActivity' in b.read_text(),vpn=='1')
                    self.assertEqual('com.wireguard.android:tunnel' in g.read_text(),vpn=='1')
    def test_branding_installer_and_activity_labels(self):
        with tempfile.TemporaryDirectory() as tmp:
            root=Path(tmp);a,b,g=self.fixture(root)
            result=subprocess.run(['python3',str(PATCH),str(root),'--synthetic-v57-fixture'],capture_output=True)
            self.assertEqual(result.returncode,0,result.stderr)
            manifest=b.read_text()
            self.assertEqual(manifest.count('android:label="TV Bridge"'),2)
            self.assertNotIn('android:label="@string/app_name"',manifest)
            self.assertNotIn('android:label="@string/app_name_short"',manifest)
            self.assertEqual(manifest.count('android:icon="@mipmap/ic_tv_bridge"'),2)
            self.assertIn('android:roundIcon="@mipmap/ic_tv_bridge"',manifest)
            self.assertIn('android:banner="@mipmap/banner"',manifest)
            res=root/'app/src/main/res'
            self.assertEqual((res/'drawable-nodpi/ic_tv_bridge_art.png').read_bytes(),
                             (PATCH.parent/'branding/res/drawable-nodpi/ic_tv_bridge_art.png').read_bytes())
            self.assertTrue((res/'mipmap-anydpi-v26/ic_tv_bridge.xml').is_file())
            for density in ('mdpi','hdpi','xhdpi','xxhdpi','xxxhdpi'):
                self.assertTrue((res/f'mipmap-{density}/ic_tv_bridge.png').is_file())
            self.assertIn('applicationId = "org.tvbridge.browser"',g.read_text())
    def test_overlay(self):
        with tempfile.TemporaryDirectory() as tmp:
            root=Path(tmp);a,b,g=self.fixture(root)
            env={k:v for k,v in os.environ.items() if k not in ('TV_BRIDGE_RELEASE_ENDPOINT','TV_BRIDGE_DEVICE_TOKEN')}
            result=subprocess.run(['python3',str(PATCH),str(root),'--synthetic-v57-fixture'],capture_output=True,env=env)
            self.assertEqual(result.returncode,0,result.stderr)
            self.assertIn('BridgeRuntime.attach(this',a.read_text());self.assertIn('BridgeRuntime.detach(this)',a.read_text())
            self.assertIn('BridgeSetupActivity',b.read_text());self.assertIn('org.tvbridge.browser',g.read_text())
            self.assertIn('"BUILT_IN_AUTO_UPDATE", "false"',g.read_text());self.assertTrue((a.parent/'BridgeSession.kt').exists())
            self.assertTrue((a.parent/'BridgeWake.kt').exists())
            self.assertIn('com.squareup.okhttp3:okhttp:4.12.0',g.read_text())
            self.assertIn('BridgeEngineSelection.startupClass', (a.parent.parent.parent/'TVBro.kt').read_text())
            self.assertIn('Key.TV_BRIDGE_ENGINE', (a.parent/'SettingsNavigator.kt').read_text())
            self.assertTrue((a.parent/'BridgeEngineSelection.kt').exists())
            self.assertTrue((a.parent/'BridgeWebViewDocument.kt').exists())
            self.assertIn('TVBridgeDocumentPort', (root/'app/src/main/assets/tvbridge/document.js').read_text())
            if __import__('shutil').which('node'):
                subprocess.run(['node','--check',str(root/'app/src/main/assets/tvbridge/document.js')],check=True,capture_output=True)
            self.assertIn('Key.TV_BRIDGE_SETUP', (a.parent/'SettingsNavigator.kt').read_text())
            self.assertIn('TV Bridge uses TV Bro source code', (a.parent/'SettingsNavigator.kt').read_text())
            notices=root/'app/src/main/assets/notices'
            for name in ('TV-Bro-LICENSE.md','uBlock-Origin-LICENSE.txt','Brave-adblock-rust-MPL-2.0.txt','TV-Bridge-GPL-3.0.txt'):
                self.assertTrue((notices/'licenses'/name).is_file(), name)
            self.assertIn('uBlock Origin', (notices/'tvbridge-public.json').read_text())

            self.assertIn('BridgeSetupActivity::class.java', (a.parent/'SettingsNavigator.kt').read_text())
            self.assertIn('android:exported="false" android:label="TV Bridge Setup"',b.read_text())
            self.assertIn('BridgeRuntime.attach(this',a.read_text())
            self.assertIn('BridgeRuntime.detach(this)',a.read_text())
            self.assertIn('android:foregroundServiceType="dataSync"',b.read_text())
            self.assertIn('android.permission.FOREGROUND_SERVICE_DATA_SYNC',b.read_text())
            self.assertTrue((a.parent/'BridgeFileService.kt').exists())
            runtime=(a.parent/'BridgeFileService.kt').read_text()
            self.assertIn('localBlocked = { localVisible()',runtime)
            self.assertIn('filesOnly = { !localVisible()',runtime)
            for filename in ('BridgeSetupActivity.kt','BridgeVaultActivity.kt','BridgeSnippets.kt','BridgeTtsActivity.kt'):
                self.assertIn(': BridgeLocalActivity()', (a.parent/filename).read_text())
            self.assertIn('&& !old.exists()', (root/'app/src/test/java/com/phlox/tvwebbrowser/singleton/FaviconsPoolTest.kt').read_text())
            self.assertTrue((a.parent/'BridgeSiteLeases.kt').exists())
            self.assertIn('BridgeSiteLeases.remaining', (a.parent.parent.parent/'browser/TabPolicies.kt').read_text())
            self.assertIn('BridgeAdStats.blocked(tab, uri)',(a.parent.parent.parent/'browser/BrowserController.kt').read_text())
            controller_source = (a.parent.parent.parent/'browser/BrowserController.kt').read_text()
            self.assertIn('BridgeGeneratedPreview.sessionUrl(tab.url, activeHome, Config.HOME_URL_ALIAS)', controller_source)
            self.assertIn('BridgeGeneratedPreview.restoreLegacySessionUrl(', controller_source)
            self.assertIn('controller.saveTab(tab, withFiles = false)', (a.parent/'TvShell.kt').read_text())
            self.assertTrue((a.parent/'BridgeAdStats.kt').exists())
            ad_app=(root/'app/src/main/java/com/phlox/tvwebbrowser/browser/adblock/AppEngineAdBlocker.kt').read_text()
            for bit in ('NETWORK','COSMETIC','POPUP_FILTERS','NAVIGATION'):
                self.assertIn('BridgeAdStats.moduleEnabled(BridgeAdStats.'+bit+',',ad_app)
            service=root/'app/src/main/java/com/phlox/tvwebbrowser/browser/adblock/AdBlockService.kt'
            self.assertIn('BridgeRustNative.installSnapshot',service.read_text())
            self.assertNotIn('FilterCompiler()',service.read_text())
            self.assertIn('BridgeRustNative.checkTypes',ad_app)
            self.assertIn('BridgeQueryRewrite.validate',ad_app)
            self.assertIn('replacementResource',ad_app)
            self.assertIn('override fun noteGeckoScriptletPayload',ad_app)
            gecko_bg=(root/'app/gecko/src/main/java/com/phlox/tvwebbrowser/webengine/gecko/delegates/AppWebExtensionBackgroundPortDelegate.kt').read_text()
            self.assertIn('noteGeckoScriptletPayload',gecko_bg)
            self.assertNotIn('com.phlox.tvwebbrowser.activity.main.BridgeAdMeasure',gecko_bg)
            self.assertIn('request.method',(root/'app/src/main/java/com/phlox/tvwebbrowser/webengine/webview/WebViewEx.kt').read_text())
            self.assertIn('bridgeScriptlets.prepare(url)',(root/'app/src/main/java/com/phlox/tvwebbrowser/webengine/webview/WebViewEx.kt').read_text())
            self.assertIn('val checks = labels.map', (a.parent/'TvShell.kt').read_text())
            self.assertIn('Zakres: globalnie', (a.parent/'TvShell.kt').read_text())
            self.assertIn('Zapisz i odśwież', (a.parent/'TvShell.kt').read_text())
            filter_dialog = (a.parent/'TvShell.kt').read_text().split('private fun bridgeShowFilterLists()', 1)[1].split('// Local-only panel:', 1)[0]
            self.assertIn('.setNeutralButton("Aktualizuj zapisane",null)', filter_dialog)
            self.assertIn('state.customListDisplay(entry.id)', filter_dialog)
            self.assertIn('selected.size + custom.count { it.enabled }', filter_dialog)
            self.assertIn('if (!tvUi && store.adBlockEnabled) sections += Section', (a.parent/'SettingsNavigator.kt').read_text())
            self.assertIn('customDisplay = status.customListDisplay()', (a.parent/'AppSettings.kt').read_text())
            self.assertIn('selected != savedSelection', filter_dialog)
            self.assertIn('service.update(force=true,expectedGeneration=state.generation)', filter_dialog)
            self.assertIn('service.applyMultiListSelection(ids,state.generation,subscriptions)', filter_dialog)
            self.assertIn('input.requestFocus()', filter_dialog)
            self.assertIn('input.nextFocusDownId = enabled.id', filter_dialog)
            self.assertIn('state.customSources',filter_dialog)
            self.assertIn('Dodaj własną listę', filter_dialog)
            self.assertIn('Usuń listę', filter_dialog)
            self.assertIn('sectionTitle("Własne listy")', filter_dialog)
            self.assertIn('sectionTitle("Listy domyślne")', filter_dialog)
            self.assertIn('bottomMargin = dp(6)', filter_dialog)
            self.assertIn('marginStart = dp(8)', filter_dialog)
            self.assertIn('addSpacedRow(row,64)', filter_dialog)
            self.assertIn('addSpacedRow(this,56)', filter_dialog)
            self.assertIn('fileName.ifBlank', filter_dialog)
            self.assertIn('maxLines = 2', filter_dialog)
            self.assertNotIn('address?.host.orEmpty() +', filter_dialog)

            self.assertNotIn('Wybierz listy filtrów', (a.parent/'TvShell.kt').read_text())
            self.assertIn('BridgeCustomFilterPolicy.isCustom(list.id)', (a.parent/'BridgeAdStats.kt').read_text())
            self.assertIn('ic_bridge_adblock', (a.parent/'TvShell.kt').read_text())
            self.assertIn('webExtensionTypeFromDestination',(root/'adblock/src/main/java/com/phlox/tvwebbrowser/adblock/ResourceType.kt').read_text())
            self.assertIn('const val VERSION = 9',(root/'adblock/src/main/java/com/phlox/tvwebbrowser/adblock/FilterCompiler.kt').read_text())
            self.assertIn('nativeHasRulesAreIsolatedAndRespectExceptions',(root/'adblock/src/test/java/com/phlox/tvwebbrowser/adblock/HidingTest.kt').read_text())
            request = json.loads((PATCH.parents[1]/'.github/build-request.json').read_text())
            version = request['version_code']
            self.assertEqual(request['release'], f'V{version - 75}')
            self.assertIn(f'versionCode = {version}',g.read_text())
            about = (a.parent/'SettingsNavigator.kt').read_text()
            self.assertIn('Row.Info(Key.INFO, "TV Bridge V${com.phlox.tvwebbrowser.BuildConfig.VERSION_CODE - 75}",', about)
            self.assertNotIn('Row.Info(Key.INFO, string(R.string.web_browser_optimized_for_tvs),', about)
            self.assertIn('versionName = "3.2.0-tvbridge.65"',g.read_text())
            self.assertIn('geckoview = "162.0.20261204170453"',(root/'gradle/libs.versions.toml').read_text())
            self.assertIn('android-compileSdkMinor = "2"',(root/'gradle/libs.versions.toml').read_text())
            defaults=(a.parent/'BridgeDefaults.kt').read_text()
            self.assertIn('const val endpoint = ""',defaults)
            self.assertIn('const val legacyEndpoint = ""',defaults)
            self.assertIn('const val token = ""',defaults)
            self.assertIn('executeBridge(command)',a.read_text())
            self.assertIn('bookmarks.list',a.read_text())
            self.assertIn('BridgeSnippetsActivity',b.read_text())
            self.assertTrue((a.parent/'BridgeSnippets.kt').exists())
            self.assertIn('page.fill_snippet',a.read_text())
            self.assertIn('android.intent.action.TTS_SERVICE',b.read_text())
            self.assertIn('BridgeTtsActivity',b.read_text())
            self.assertTrue((a.parent/'BridgeTts.kt').exists())
            self.assertTrue((a.parent/'BridgeGeneratedPage.kt').exists())
            self.assertIn('page.open_html',a.read_text())
            self.assertTrue((a.parent/'BridgeTtsActivity.kt').exists())
            self.assertIn('bridgeTts.close()',a.read_text())
            self.assertIn('override fun bridgeReadPage()',a.read_text())
            self.assertIn('bridgeReadArticle(a, false)',a.read_text())
            self.assertIn('Czytaj stronę',(a.parent/'TvShell.kt').read_text())
            self.assertIn('host.bridgeReadPage()', (a.parent/'TvShell.kt').read_text())
            shell=(a.parent/'TvShell.kt').read_text()
            self.assertIn('uiHost.suggestActionsForLink(baseUri, link, source',shell)
            self.assertIn('cursorDrawer.goToGrabMode()',shell)
            self.assertIn('bridgeContextEpoch == epoch', (root/'app/gecko/src/main/java/com/phlox/tvwebbrowser/webengine/gecko/GeckoWebEngine.kt').read_text())
            self.assertIn('__tvbridge_editable__', (a.parent.parent.parent/'webengine/webview/Scripts.kt').read_text())
            self.assertIn('bridgeRevealPageTools()',shell)
            zoom_controls = shell.split('button(R.drawable.ic_zoom_in, "Powiększ")', 1)[1].split('button(R.drawable.ic_dpad_mode', 1)[0]
            self.assertIn('controller.zoomIn(tab)', zoom_controls)
            self.assertIn('controller.zoomOut(tab)', zoom_controls)
            self.assertNotIn('showPage()', zoom_controls)
            self.assertNotIn('hideMenuOverlay()', zoom_controls)
            self.assertIn('bridgeHidePageTools()',shell)
            self.assertIn('setDuration(300)',shell)
            self.assertNotIn('vb.vCursorMenu.show(tab, uiHost',shell)
            self.assertIn('if (bridgeBarKey(event)) return true',shell)
            self.assertFalse((a.parent/'BridgeBarPointer.kt').exists())
            self.assertNotIn('bridgeShowBarPointer()',shell)
            self.assertIn('bridgeDrawerHover()',shell)
            self.assertIn('bridgeShowFilterLists()',shell)
            self.assertIn('R.drawable.ic_bridge_filter_lists',shell)
            self.assertIn('bridgeShowZoomNotice(zoom)',shell)
            self.assertIn('RelativeLayout.ABOVE, tools.id',shell)
            self.assertIn('media?.bridgeVideoContent == true',shell)
            controller_source = (a.parent.parent.parent/'browser/BrowserController.kt').read_text()
            self.assertIn('adBlock.awaitLoaded(10_000L)',controller_source)
            self.assertLess(controller_source.index('newTab.webEngine.bridgePrepareRestoredPage(newTab.url)'), controller_source.index('!tabFiles.restoreEngineState(newTab)'))
            restore = (a.parent.parent.parent/'webengine/webview/WebViewEx.kt').read_text().split('fun bridgePrepareRestoredPage(url: String)',1)[1].split('override fun reload()',1)[0]
            self.assertIn('requestPageUrl = restored',restore)
            self.assertIn('bridgeScriptlets.prepare(url)',restore)
            self.assertIn('renderer_procedural_unsupported', (a.parent/'BridgeAdMeasure.kt').read_text())
            self.assertIn('bridgeDiagnostics', (a.parent.parent.parent/'webengine/webview/WebViewElementHiding.kt').read_text())
            self.assertIn('bridgeDrawerReconcile()',shell)
            auto_open = shell.split('private val bridgeAutoOpen = Runnable', 1)[1].split('private fun bridgeCancelAuto()', 1)[0]
            hover_open = shell.split('private val bridgeHoverOpen = Runnable', 1)[1].split('private fun bridgeCancelHover()', 1)[0]
            engage = shell.split('private fun bridgeOpenDrawer()', 1)[1].split('private fun bridgeCloseDrawer(', 1)[0]
            self.assertIn('bridgeOpenDrawer()', auto_open)
            self.assertIn('bridgeOpenDrawer()', hover_open)
            self.assertIn('drawer.engage()', engage)
            self.assertIn('bridgeDrawerBack.isEnabled = drawer.opened', engage)
            self.assertNotIn('bridgeDrawerGlobalAuto()',shell)
            self.assertIn('"set_global_auto" -> error("global_auto_removed")',shell)
            # Both native OSD implementations and key controller stay byte-for-byte (except the two bounded OSD text assignments)
            # upstream; the legacy Sofa patch is no longer applied.
            import runpy
            stock_specs=runpy.run_path(str(PATCH.parent/'sofa_video_overlay.py'))['PATCHES']
            for rel, changes in stock_specs.items():
                self.assertEqual(anr_fixture.stock_expected(rel, '\n'.join(old for old,_ in changes)), (a.parent/rel).read_text())
            self.assertNotIn('bridgeSofaControls = true',shell)
            self.assertIn('upHint = activity.getString(R.string.video_osd_cursor)',shell)
            ywv=root/'app/src/main/java/com/phlox/tvwebbrowser/webengine/webview'
            preview_view=(ywv/'WebViewEx.kt').read_text()
            preview_engine=(ywv/'WebViewWebEngine.kt').read_text()
            profiles=(ywv/'WebViewProfiles.kt').read_text()
            self.assertIn('if (!isolatedGenerated) WebViewBlobDownloads.install(this)',preview_view)
            self.assertIn('if (!isolatedGenerated) WebViewWidevine.install(this)',preview_view)
            self.assertIn('settings.blockNetworkLoads = profile == null',preview_view)
            self.assertIn('settings.allowContentAccess = false',preview_view)
            self.assertIn('settings.domStorageEnabled = false',preview_view)
            self.assertIn('cookies.setAcceptCookie(false)',preview_view)
            self.assertIn('request.method == "GET" && request.hasGesture()',preview_view)
            self.assertIn('profile != null && !request.isForMainFrame',preview_view)
            self.assertIn('BridgeGeneratedPreview.mainFrameDocument(url)', preview_view)
            self.assertIn('super.loadUrl(asset.url)', preview_view)
            self.assertIn('callback.onPageStarted(asset.logicalUrl)', preview_view)
            self.assertIn('request.isForMainFrame || asset.isLocalOrigin(request.url)', preview_view)
            asset_source = (ywv/'BridgeGeneratedAsset.kt').read_text()
            self.assertIn('WebViewAssetLoader.Builder().setDomain(domain)', asset_source)
            self.assertIn('request.isForMainFrame && request.method == "GET" && isDocumentUrl', asset_source)
            self.assertNotIn('AssetsPathHandler', asset_source)
            self.assertNotIn('InternalStoragePathHandler', asset_source)
            self.assertIn('if (isolatedGenerated) WebViewProfiles.generatedPreview() else profile',preview_engine)
            self.assertIn('if (isolatedGenerated || com.phlox.tvwebbrowser.BridgeGeneratedPreview.isUrl(tab.url)) null',preview_engine)
            self.assertIn('if (isSupported) generatedProfile else null',profiles)
            self.assertIn('name.startsWith(GENERATED_PREFIX) && name != generatedProfile',profiles)
            self.assertIn('!isolatedGenerated || com.phlox.tvwebbrowser.activity.main.BridgeConfig.read(activityContext)?.browserAiControl == true',preview_engine)
            adaptive=(a.parent/'BridgeAdaptiveChrome.kt').read_text()
            self.assertIn('prefs.getBoolean(PREF_KEY, false)',adaptive)
            self.assertIn('bridgeDocument(JSONObject().put("action", "theme_color")',adaptive)
            self.assertIn('pages.isCurrent(ticket)',adaptive)
            self.assertNotIn('FaviconsPool.peekForAdaptive(url)',adaptive)
            self.assertNotIn('androidx.palette.graphics.Palette',adaptive)
            self.assertNotIn('dominantThumbnail(',adaptive)
            self.assertNotIn('tabsStates.toSet()',adaptive)
            self.assertIn('activeTab === tab && activeEpoch == epoch',adaptive)
            self.assertNotIn('BridgeNativeColors.apply(',adaptive)
            editor=(a.parent/'BridgeColorsDialog.kt').read_text()
            self.assertIn('val state = BridgeColorHue(initial)', editor)
            self.assertIn('max = 359', editor)
            self.assertIn('setUseLevel(false)', editor)
            self.assertLess(editor.index('body.addView(hueBar'),editor.index('for (i in labels.indices)'))
            self.assertIn('if (updating) return', editor)
            self.assertIn('result.setOnShowListener { hueBar.requestFocus() }', editor)
            self.assertIn('store.set(role, state.argb)', editor)
            self.assertTrue((a.parent/'BridgeColorHue.kt').exists())
            for name in ('BridgeColorHueTest.kt','BridgeColorHueDialogTest.kt'):
                self.assertTrue((root/'app/src/test/java/com/phlox/tvwebbrowser/activity/main'/name).exists())
            for variant in ('values','values-pl'):
                self.assertIn('name="bridge_colors_hue"', (root/'app/src/main/res'/variant/'bridge_native_colors.xml').read_text())

            self.assertNotIn('recreate()',adaptive)
            self.assertNotIn('R.id.flWebViewContainer',adaptive)
            self.assertNotIn('R.id.vPlayerScreen',adaptive)
            self.assertIn('paletteGate.apply(rgb)',adaptive)
            self.assertIn('if (rgb == nextRgb) return false', (a.parent/'BridgeAdaptivePageState.kt').read_text())
            self.assertIn('delay(RETRY_MS)',adaptive)
            self.assertIn('BridgeGeneratedPreview.themeColor(url)',adaptive)
            self.assertIn('applyBridgeTopBottomPalette(palette)',shell)
            self.assertIn('applyBridgeMenusPalette(palette)',shell)
            adaptive_top_bottom_fixture.verify(root)
            adaptive_menu_fixture.verify(root)
            anr_fixture.verify(root)
            settings_performance_fixture.verify(root)
            tabs_open_fixture.verify(root)
            thumbnail_capture_fixture.verify(root)
            thumbnail_core_fixture.verify(root)
            adaptive_preview_fixture.verify(root)
            tab_preview_status_fixture.verify(root)
            engine_retention_fixture.verify(root)
            navigation_target_fixture.verify(root)
            tab_move_fixture.verify(root)
            tab_move_focus_fixture.verify(root)
            thumbnail_quality_fixture.verify(root)
            webview_lifecycle_cleanup_fixture.verify(root)
            blocked_request_fixture.verify(root)
            import xml.etree.ElementTree as ET
            res=root/'app/src/main/res'
            trust=ET.parse(res/'xml/network_security_config.xml').getroot()
            self.assertEqual([e.get('src') for e in trust.findall('./base-config/trust-anchors/certificates')],
                ['system','@raw/isrg_root_x1','@raw/isrg_root_x2','@raw/sectigo_root_r46','@raw/sectigo_root_e46','@raw/public_tls_roots_compat'])
            self.assertEqual(len(list(trust)),1)
            for name in ('sectigo_root_r46.pem','sectigo_root_e46.pem','public_tls_roots_compat.pem'):
                self.assertEqual((res/'raw'/name).read_bytes(), (PATCH.parent/name).read_bytes())

            bridge_selection_fixture.verify(root)
            bridge_notice_fixture.verify(root)
            bridge_transfer_progress_fixture.verify(root)
            # V53 p15 uses the approved minimal V54 standalone dispatcher prerequisite.
            activity=a.read_text()
            self.assertIn('private suspend fun executeBridgeLegacy(',activity)
            wrapper=activity.split('private suspend fun executeBridge(command:',1)[1].split('private fun executeGeneratedBridge(',1)[0]
            self.assertIn('steps.length() > 1',wrapper)
            self.assertIn('invalid_standalone_action',wrapper)
            self.assertIn('executeGeneratedBridge(first',wrapper)
            self.assertIn('executeAppearanceBridge(first',wrapper)
            self.assertIn('executeSafeObservationBridge(first',wrapper)
            legacy=activity.split('private suspend fun executeBridgeLegacy(',1)[1]
            self.assertNotIn('"generated.info", "generated.read", "generated.replace" ->',legacy)
            self.assertNotIn('"browser.screenshot", "page.dom_read" ->',legacy)
            self.assertNotIn('"appearance.read", "appearance.patch" ->',legacy)
            self.assertIn('bridgeProtocol15ReaderDenial',activity)
            self.assertIn('BridgeRuntime.showProtected(this@MainActivity, dialog)',activity)
            self.assertIn('previous_revision', (a.parent/'BridgeGeneratedCommands.kt').read_text())
            self.assertIn('BridgeGeneratedCommands.execute',activity)
            self.assertIn('safe_capture', (root/'app/src/main/assets/tvbridge/document.js').read_text())
            self.assertIn('safe_dom', (root/'app/src/main/assets/tvbridge/document.js').read_text())
            self.assertIn('.put("protocol", 15)',(a.parent/'BridgeSession.kt').read_text())

            self.assertNotIn('OnGlobalLayoutListener',adaptive)
            self.assertIn('bridgeAdaptiveChrome.onState(state)',shell)
            self.assertNotIn('bridgeAdaptiveChrome.onThumbnail(event.tab)',shell)
            self.assertIn('Key.BRIDGE_ADAPTIVE_THEME',(a.parent/'SettingsNavigator.kt').read_text())
            self.assertIn('adaptiveThemeToggleDoesNotModifyManualProfileOrRequireRestart',
                (root/'app/src/test/java/com/phlox/tvwebbrowser/activity/main/SettingsNavigatorTest.kt').read_text())
            self.assertIn('coverPage(true)', engage)
            self.assertIn('cancelActiveGestures()', engage)
            self.assertIn('bridgeEdgeGate.latch()', engage)
            self.assertIn('drawer.edgeVisible(!drawer.opened && !bridgeDrawerOpening)',shell)
            drawer = (a.parent/'BridgeVideoDrawer.kt').read_text()
            passive_ui = drawer.split('fun showPassive()', 1)[1].split('fun engage()', 1)[0]
            self.assertNotIn('requestFocus()', passive_ui)
            self.assertIn('FOCUS_BLOCK_DESCENDANTS', passive_ui)
            self.assertIn('edgeVisible(false)',passive_ui)
            self.assertIn('if (show && !opened)',drawer)
            self.assertIn('first.requestFocus()',drawer)
            self.assertIn('panel.animate().alpha(1f).setDuration(160L).start()',passive_ui)
            self.assertNotIn('translationX',passive_ui)
            self.assertNotIn('layoutParams =',passive_ui)
            self.assertNotIn('globalAuto',drawer)
            panel_action=a.read_text().split('"video.panel" -> {',1)[1].split('"media.status"',1)[0]
            self.assertNotIn('usable(tab)',panel_action)
            self.assertIn('bridgeDrawer?.interactive == true', shell)
            self.assertIn('bridgePreparePageInput()',shell)
            self.assertIn('if (menuOverlayClosing) return "closing"',shell)
            self.assertIn('isPageUnderOverlay() || takesDpad()',shell)
            self.assertIn('if (action == BrowserAction.REFRESH_PAGE && space == BrowserSpace.MAIN',a.read_text())
            self.assertIn('bridgeReaderReady()',shell)
            self.assertIn('bridgeStartReader()',shell)
            self.assertIn('BridgeGeneratedPage.localReaderText(url)',a.read_text())
            self.assertIn('bridgeReaderMessage(reason)',a.read_text())
            self.assertIn('failureListener = onFailure',(a.parent/'BridgeTts.kt').read_text())
            self.assertIn('R.drawable.ds_control_group_bg',shell)
            self.assertIn('R.dimen.ds_size_chrome_control',shell)
            self.assertIn('R.dimen.ds_size_toolbar_segment',shell)
            self.assertIn('(videoLeft+videoRight)/2-size',shell)
            self.assertIn('bridgeEmbeddedCursorRenderer.draw',shell)
            self.assertIn('localReadingLanguage(detectedLanguage)',a.read_text())
            self.assertIn('R.drawable.ds_menu_bg',(a.parent/'BridgeVideoDrawer.kt').read_text())
            self.assertIn('R.dimen.ds_radius_control',(a.parent/'BridgeVideoDrawer.kt').read_text())
            self.assertIn('updateSavedLabels()', (a.parent/'BridgeTtsActivity.kt').read_text())
            self.assertNotIn('0xff405c79',shell)
            self.assertIn('normalMode = { normalMode() }',runtime)
            self.assertIn('BridgeRuntime.mainFocused(this)',a.read_text())
            self.assertIn('BridgeRuntime.showProtected',a.read_text())
            self.assertIn('bridgeVideoPreview(v, source)',(root/'app/src/main/assets/page_videos.js').read_text())
            self.assertIn('bridgePreview', (root/'app/common/src/main/java/com/phlox/tvwebbrowser/webengine/PageVideos.kt').read_text())
            self.assertIn('24f * density',(root/'app/common/src/main/java/com/phlox/tvwebbrowser/widgets/cursor/CursorRenderer.kt').read_text())
            self.assertTrue((a.parent/'BridgeVideoDrawer.kt').exists())
            self.assertIn('bridgeDrawerUpdate(videos)',shell)
            self.assertTrue((root/'app/src/main/res/drawable/ic_bridge_reader.xml').exists())
            self.assertIn('fun bridgeReadPage()', (a.parent/'BrowserShell.kt').read_text())
            self.assertIn('SeekBar', (a.parent/'BridgeTtsActivity.kt').read_text())
            self.assertIn('loadPreferences()', (a.parent/'BridgeTtsActivity.kt').read_text())
            self.assertIn('putInt("rate_"+language,rate)', (a.parent/'BridgeTts.kt').read_text())
            self.assertIn('android:exported="false" android:label="TV Bridge Vault"',b.read_text())
            self.assertTrue((a.parent/'BridgeVault.kt').exists())
            self.assertTrue((a.parent/'BridgeVaultActivity.kt').exists())
            self.assertIn('BridgeVaultActivity::class.java',(a.parent/'BridgeSetupActivity.kt').read_text())
            self.assertIn('BridgeSnippetsActivity::class.java',(a.parent/'BridgeSetupActivity.kt').read_text())
            self.assertTrue((a.parent/'BridgeFiles.kt').exists())
            self.assertIn('MediaStore.Downloads',(a.parent/'BridgeFiles.kt').read_text())
            self.assertIn('Test połączenia',(a.parent/'BridgeSetupActivity.kt').read_text())
            self.assertNotEqual(subprocess.run(['python3',str(PATCH),str(root),'--synthetic-v57-fixture'],capture_output=True).returncode,0)
    def test_public_build_is_unpaired_and_rejects_credentials(self):
        with tempfile.TemporaryDirectory() as tmp:
            root=Path(tmp);a,b,g=self.fixture(root)
            env={k:v for k,v in os.environ.items() if k not in ('TV_BRIDGE_RELEASE_ENDPOINT','TV_BRIDGE_DEVICE_TOKEN')}
            for key,value in [('TV_BRIDGE_RELEASE_ENDPOINT','https://example.invalid'),('TV_BRIDGE_DEVICE_TOKEN','a'*40)]:
                self.assertNotEqual(subprocess.run(['python3',str(PATCH),str(root),'--synthetic-v57-fixture'],capture_output=True,env=dict(env,**{key:value})).returncode,0)
            result=subprocess.run(['python3',str(PATCH),str(root),'--synthetic-v57-fixture'],capture_output=True,env=env)
            self.assertEqual(result.returncode,0,result.stderr)
            defaults=(a.parent/'BridgeDefaults.kt').read_text()
            self.assertIn('const val endpoint = ""',defaults)
            self.assertIn('const val legacyEndpoint = ""',defaults)
            self.assertIn('const val token = ""',defaults)
            self.assertIn('signingConfig = null',g.read_text())
            setup=(a.parent/'BridgeSetupActivity.kt').read_text()
            self.assertIn('saved.token == BridgeDefaults.token',setup)
            self.assertIn('j.optString("migration_target") != BridgeDefaults.endpoint',setup)
            self.assertIn('saved.copy(endpoint = BridgeDefaults.endpoint)',setup)
            wake=(a.parent/'BridgeWake.kt').read_text()
            self.assertIn('BridgeConfig.valid(cfg.endpoint, cfg.token)',wake)
            self.assertIn('followRedirects(false)',wake)
    def test_changed_anchor_does_not_write(self):
        with tempfile.TemporaryDirectory() as tmp:
            root=Path(tmp);a,b,g=self.fixture(root);g.write_text('new upstream format')
            original=[p.read_bytes() for p in (a,b,g)]
            self.assertNotEqual(subprocess.run(['python3',str(PATCH),str(root),'--synthetic-v57-fixture'],capture_output=True).returncode,0)
            self.assertEqual(original,[p.read_bytes() for p in (a,b,g)])
if __name__=='__main__':unittest.main()
