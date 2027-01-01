#!/usr/bin/env python3
"""Apply a small, fail-closed overlay to TV Bro. Run against an unmodified checkout."""
from pathlib import Path
import sys, os, re
import bridge_safe_observation as safe_observation
root = Path(sys.argv[1]).resolve()
here = Path(__file__).resolve().parent
pkg = root/'app/src/main/java/com/phlox/tvwebbrowser/activity/main'
main = pkg/'MainActivity.kt'
manifest = root/'app/src/main/AndroidManifest.xml'
gradle = root/'app/build.gradle.kts'
settings = pkg/'SettingsNavigator.kt'
tv_shell = pkg/'TvShell.kt'
browser_shell = pkg/'BrowserShell.kt'
def replace(s, old, new):
    if s.count(old) != 1: raise SystemExit(f'Upstream changed or patch already applied: {old[:100]!r}')
    return s.replace(old,new,1)
a = main.read_text()
a = replace(a, '        WebEngineFactory.initialize(this@MainActivity, shell.tabsContainer)', '''        try {
            WebEngineFactory.initialize(this@MainActivity, shell.tabsContainer)
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            if (BridgeEngineSelection.recoverFromWebViewFailure(this@MainActivity)) return@launch
            throw e
        }''')
a = replace(a, '    private lateinit var uiMode: UiMode', '    private val tvBridge by lazy { BridgeRuntime.session(this) }\n    private val bridgeSpeech = lazy { BridgeTts(this) }\n    private val bridgeTts by bridgeSpeech\n    private var bridgeAfterAck: (() -> Unit)? = null\n    private lateinit var uiMode: UiMode')
a = replace(a, '        controller.onActivityResume()\n        askWhoIsWatching()', '''        controller.onActivityResume()
        askWhoIsWatching()
        BridgeRuntime.attach(this, {
            space == BrowserSpace.MAIN && !switchingSpace && !isFullscreen && !isFinishing &&
                !com.phlox.tvwebbrowser.AppContext.kidsProfile
        }, {
            tabsLoaded && space == BrowserSpace.MAIN && !switchingSpace &&
                !isFullscreen && !(shell.bridgeNativeMediaActive() && BridgeRuntime.browserAiControlEnabled()) && hasWindowFocus() && !isFinishing &&\n                !com.phlox.tvwebbrowser.AppContext.kidsProfile
        }, { url -> navigate(url) }, { command -> executeBridge(command) }, {\n            val action = bridgeAfterAck\n            bridgeAfterAck = null\n            action?.invoke()\n        }, mediaOnly = {
            tabsLoaded && space == BrowserSpace.MAIN && !switchingSpace &&
                (isFullscreen || (shell.bridgeNativeMediaActive() && BridgeRuntime.browserAiControlEnabled())) && hasWindowFocus() && !isFinishing &&
                !com.phlox.tvwebbrowser.AppContext.kidsProfile
        })''')
a = replace(a, '            if (shell.performAction(action, origin)) return', '''            if (!isFullscreen && space == BrowserSpace.MAIN &&
                !com.phlox.tvwebbrowser.AppContext.kidsProfile &&
                bridgeSpeech.isInitialized() && bridgeTts.hasPlayback()) {
                when (action) {
                    BrowserAction.PLAY_PAUSE -> { bridgeTts.toggle(); return }
                    BrowserAction.MEDIA_STOP -> { bridgeTts.stop(); return }
                    BrowserAction.MEDIA_REWIND -> { bridgeTts.step("previous"); return }
                    BrowserAction.MEDIA_FAST_FORWARD -> { bridgeTts.step("next"); return }
                    else -> {}
                }
            }
            if (shell.performAction(action, origin)) return
            // Explicit local Refresh, like remote Refresh, dismisses ordinary
            // browser chrome. Never dismiss an address editor or protected UI.
            if (action == BrowserAction.REFRESH_PAGE && space == BrowserSpace.MAIN &&
                !isFullscreen && !switchingSpace) shell.bridgePreparePageInput()''')
a = replace(a, '    override fun navigate(url: String) {', safe_observation.actions((here/'BridgeActions.inc.kt').read_text()) + '    override fun navigate(url: String) {')
a = replace(a, '        shell.onTabsLoaded()\n', '        shell.onTabsLoaded()\n        bridgeRunProtectedApiKey()\n')
a = replace(a, '    override fun onPause() {\n', '    override fun onPause() {\n        BridgeEngineSelection.logLifecycle("pause finishing=$isFinishing changing=$isChangingConfigurations")\n        BridgeRuntime.detach(this)\n        if (bridgeSpeech.isInitialized()) bridgeTts.close()\n        bridgeAfterAck = null\n        bridgeReaderJob?.cancel()\n        bridgePointShot = null\n')
a = replace(a, '    override fun onPause() {', '''    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        BridgeEngineSelection.logLifecycle("focus=$hasFocus")
        if (hasFocus) BridgeRuntime.mainFocused(this)
        tvBridge.signalModeChanged()
    }

    override fun onPause() {''')
a = replace(a, '    override fun onTrimMemory(level: Int) {', '    override fun onTrimMemory(level: Int) {\n        BridgeEngineSelection.logLifecycle("trimMemory=$level")')
a = replace(a, '    override fun onStop() {', '    override fun onStop() {\n        BridgeEngineSelection.logLifecycle("stop finishing=$isFinishing changing=$isChangingConfigurations")')
a = replace(a, '    override fun onDestroy() {', '    override fun onDestroy() {\n        BridgeEngineSelection.logLifecycle("destroy finishing=$isFinishing changing=$isChangingConfigurations")')
a = replace(a, '    override fun onResume() {', '    override fun onResume() {\n        BridgeEngineSelection.logLifecycle("resume")')
# Local reader lives in the existing TV overflow menu, independent of the relay.
ts = tv_shell.read_text()
ts = replace(ts, '        vb.vPopupMenu.show(vb.vActionBar.moreButton, items, alignEnd = true, endAlignTo = vb.vActionBar.functionsGroup,', '''        val readerItems = if (!policy.kids) {
            if (host.bridgeReaderPlaying()) listOf(
                PopupMenuView.Item(BrowserAction.PLAY_PAUSE.icon, "Lektor: pauza / wznów") { host.bridgeReaderToggle() },
                PopupMenuView.Item(BrowserAction.MEDIA_REWIND.icon, "Lektor: wolniej −10%") { host.bridgeReaderRate(-10) },
                PopupMenuView.Item(BrowserAction.MEDIA_FAST_FORWARD.icon, "Lektor: szybciej +10%") { host.bridgeReaderRate(10) },
                PopupMenuView.Item(BrowserAction.MEDIA_STOP.icon, "Zatrzymaj lektora") { host.bridgeReaderStop() }
            ) else listOf(
                PopupMenuView.Item(BrowserAction.PLAY_PAUSE.icon, "Czytaj stronę") {
                    bridgeStartReader()
                }
            )
        } else emptyList()
        vb.vPopupMenu.show(vb.vActionBar.moreButton, items + readerItems, alignEnd = true, endAlignTo = vb.vActionBar.functionsGroup,''')
# Candidate: context-sensitive long OK and paired animated toolbars.
# Native focus: retain upstream coverPage(true), which hides the page cursor.
ts = replace(ts, '        vb.vCursorMenu.show(tab, uiHost, cursorDrawer, baseUri, linkUri, srcUri, title, altText, textContent, x, y)', (here/'BridgeContextRoute.inc.kt').read_text().rstrip())
ts = replace(ts, '    private var renderedTabIdentity: Int? = null', safe_observation.page_tools((here/'BridgePageTools.inc.kt').read_text()) + '    private var renderedTabIdentity: Int? = null')
ts = replace(ts, '    private fun revealMenuOverlay(onShown: (() -> Unit)?) {', '    private fun revealMenuOverlay(onShown: (() -> Unit)?) {\n        bridgeRevealPageTools()')
ts = replace(ts, '        menuOverlayClosing = true\n        uiHandler.removeCallbacks(displayThumbnailRunnable)', '        menuOverlayClosing = true\n        bridgeHidePageTools()\n        uiHandler.removeCallbacks(displayThumbnailRunnable)')
ts = replace(ts, '    override fun dispatchKeyEvent(event: KeyEvent): Boolean {', '    override fun dispatchKeyEvent(event: KeyEvent): Boolean {\n        if (bridgeBarKey(event)) return true')
ts = replace(ts, '        updatePageCovered()\n        true', '        updatePageCovered()\n        bridgeDrawerReconcile()\n        bridgeDrawerSync()\n        val drawerOpening = bridgeDrawerHover()\n        if (!drawerOpening) bridgeEmbeddedSync()\n        !drawerOpening')
ts = replace(ts, '    private var renderedTabIdentity: Int? = null', (here/'BridgeVideoDrawer.inc.kt').read_text() + '    private var renderedTabIdentity: Int? = null')
ts = replace(ts, '        pageVideoHint.setPage(page)', '        pageVideoHint.setPage(page)\n        bridgeDrawerVisit(page, state.host, state.loading)')
ts = replace(ts, '        vb.vVideosPanel.render(videos)', '        vb.vVideosPanel.render(videos)\n        bridgeDrawerUpdate(videos)')
ts = replace(ts, '        if (bridgeBarKey(event)) return true', '        if (bridgeDrawerKey(event)) return true\n        if (bridgeBarKey(event)) return true')
ts = replace(ts, '        add(pageVideoHint.backCallback)', '        add(pageVideoHint.backCallback)\n        add(bridgeDrawerBack)')
ts = replace(ts, 'private fun updatePageCovered() = pageVideoHint.setBlocked(isPageCovered())', 'private fun updatePageCovered() = pageVideoHint.setBlocked(isPageCovered() || bridgeDrawer?.opened == true || bridgeDrawerOffered)')
ts = replace(ts, 'override fun takesDpad(): Boolean = vb.vPlayerScreen.isOpen || vb.vVideoChoice.isOpen || videoMode.isActive', 'override fun takesDpad(): Boolean = vb.vPlayerScreen.isOpen || vb.vVideoChoice.isOpen || videoMode.isActive || bridgeDrawer?.interactive == true')
ts = replace(ts, '    override fun showPage() {', '    override fun showPage() {\n        bridgeCloseDrawer(false)')
# Restored browsing launches with chrome hidden, including the blank home page.
ts = replace(ts, '''        val currentTab = controller.currentTab.value
        //a restored tab has the url the alias loaded
        if (currentTab == null || HomePageUrl.isHomePage(currentTab.url, AppContext.provideConfig())) {
            //a blank home page has nothing to do on it but the address, as a new tab
            if (settingsModel.homePageMode == Config.HomePageMode.BLANK) {
                showMenuOverlay { vb.vActionBar.catchFocus() }
            } else {
                showMenuOverlay()
            }
        }
        val texts = pendingTexts.toList()''', '''        if (vb.rlActionBar.visibility == View.VISIBLE) hideMenuOverlay()
        val texts = pendingTexts.toList()''')
# Reconcile the current engine's StateFlow when the active document becomes ready.
ts = replace(ts, '            vb.vActionBar.setAddressBoxText(state.url)\n        }\n    }', '            vb.vActionBar.setAddressBoxText(state.url)\n        }\n        bridgeDrawerReconcile()\n    }')
# Reuse the upstream detector and bounded locally decoded video frame previews.
cursor_renderer = root/'app/common/src/main/java/com/phlox/tvwebbrowser/widgets/cursor/CursorRenderer.kt'
if 'class CursorRenderer(context: Context)' not in cursor_renderer.read_text():
    raise SystemExit('Upstream cursor renderer changed')
page_videos = root/'app/common/src/main/java/com/phlox/tvwebbrowser/webengine/PageVideos.kt'
page_video_script = root/'app/src/main/assets/page_videos.js'
pv = replace(page_videos.read_text(), '    val subtitles: List<PageSubtitle> = emptyList(),', '    val subtitles: List<PageSubtitle> = emptyList(),\n    val bridgePreview: String? = null,\n    val bridgeDrawerVideo: Boolean? = null,')
pv = replace(pv, '        subtitles = a.subtitles.ifEmpty { b.subtitles })', '        subtitles = a.subtitles.ifEmpty { b.subtitles }, bridgePreview = a.bridgePreview ?: b.bridgePreview,\n        bridgeDrawerVideo = if (a.bridgeDrawerVideo == true || b.bridgeDrawerVideo == true) true else a.bridgeDrawerVideo ?: b.bridgeDrawerVideo)')
pv = replace(pv, '                subtitles = subtitles)', '''                subtitles = subtitles,
                bridgePreview = item.optString("bridgePreview").takeIf {
                    it.startsWith("data:image/jpeg;base64,") && it.length <= 32768
                }, bridgeDrawerVideo = if (item.isNull("bridgeDrawerVideo")) null else item.optBoolean("bridgeDrawerVideo"))''')
pvs = replace(page_video_script.read_text(), '    function add(url, element, info, type) {', (here/'BridgeVideoPreview.js').read_text() + '\n    function add(url, element, info, type) {')
pvs = replace(pvs, '        var type = entry.contentType;', "        var type = (entry.contentType || '').split(';')[0].trim();")
pv = replace(pv, '"audio/x-mpegurl")', '"audio/x-mpegurl", "application/mpegurl", "audio/vnd.apple.mpegurl")')
pvs = replace(pvs, '        if (changed) schedule();', '''        if (info && info.bridgePreview && !known.bridgePreview) {
            known.bridgePreview = info.bridgePreview;
            changed = true;
        }
        if (changed) schedule();''')
pvs = replace(pvs, '            var info = {width: v.videoWidth, height: v.videoHeight, duration: v.duration};', '''            var source = bridgeVideoSource(v);
            var evidence = bridgeDrawerEvidence(v);
            var info = {width: v.videoWidth, height: v.videoHeight, duration: v.duration,
                bridgePreview: evidence === true ? bridgeVideoPreview(v, source) : null};''')
pvs = replace(pvs, '            add(v.currentSrc || v.src, true, info);', '''            var actual = source || v.currentSrc || v.src;
            add(actual, true, info, bridgeVideoSourceType(v, actual));
            if (actual && evidence !== null && (drawerEvidence[actual] !== true))
                drawerEvidence[actual] = evidence;''')
pvs = replace(pvs, '        var videos = all(\'video\');', '        var videos = all(\'video\');\n        var drawerEvidence = Object.create(null);')
pvs = replace(pvs, '        trackSubtitles = tracks;', '''        // Recompute drawer eligibility from current video elements; retain the
        // upstream resource inventory unchanged for the toolbar Videos panel.
        for (var k = 0; k < order.length; k++) {
            var item = found[order[k]];
            var next = Object.prototype.hasOwnProperty.call(drawerEvidence, item.url) ? drawerEvidence[item.url] : null;
            if (item.bridgeDrawerVideo !== next) {
                item.bridgeDrawerVideo = next;
                schedule();
            }
        }
        trackSubtitles = tracks;''')
# Re-evaluate uniquely matched MSE manifests as media metadata becomes available.
ts = replace(ts, '        pageVideoHint.setMediaVideo(video)\n        updatePlayingVideo()', '        pageVideoHint.setMediaVideo(video)\n        updatePlayingVideo()\n        bridgeDrawerReconcileNeeded = true\n        bridgeDrawerReconcile()')
ts = replace(ts, '        pageVideoHint.setMedia(media)\n        updatePlayingVideo()', '        pageVideoHint.setMedia(media)\n        updatePlayingVideo()\n        bridgeDrawerReconcileNeeded = true\n        bridgeDrawerReconcile()')
pvs = replace(pvs, "        if (e.target && e.target.tagName == 'VIDEO') scanElements();", """        if (e.target && e.target.tagName == 'VIDEO' &&
            (e.type != 'timeupdate' || bridgePreviewRetryDue(e.target))) scanElements();""")
pvs = replace(pvs, "['loadedmetadata', 'durationchange', 'play', 'emptied']", "['loadedmetadata', 'loadeddata', 'durationchange', 'play', 'playing', 'seeked', 'resize', 'emptied', 'timeupdate']")
pvs = replace(pvs, "        if (e.persisted) {\n            lastSent = '';\n            schedule();", "        if (e.persisted) {\n            lastSent = '';\n            scanElements();\n            schedule();")
# Reuse existing media reports; no additional server or page polling.
media_script = root/'app/src/main/assets/media_controls.js'
media_state = root/'app/common/src/main/java/com/phlox/tvwebbrowser/webengine/MediaPlaybackSupport.kt'
media_frames = media_state.parent/'MediaFrames.kt'
ms = replace(media_script.read_text(), '    function report() {', (here/'BridgeVideoGeometry.js').read_text() + '\n    var bridgeLastMedia = null;\n    function report() {')
ms = replace(ms, '        var m = target();\n        if (!m) {\n            post(JSON.stringify({media: false}));', '        var m = target();\n        bridgeLastMedia = m;\n        if (!m) {\n            post(JSON.stringify({media: false}));')
ms = replace(ms, '            media: true,\n            playing:', '            media: true,\n            bridgeVideoRect: bridgeVideoRect(m),\n            bridgeVideoContent: bridgeVideoContent(m),\n            playing:')
ms = replace(ms, "    window.addEventListener('resize', report, true);", """    window.addEventListener('resize', report, true);
    var bridgeScrollPending = false;
    window.addEventListener('scroll', function() {
        if (window !== window.top || bridgeScrollPending || !bridgeLastMedia || bridgeLastMedia.tagName !== 'VIDEO') return;
        bridgeScrollPending = true;
        window.requestAnimationFrame(function() {
            bridgeScrollPending = false;
            if (bridgeLastMedia && bridgeLastMedia.isConnected) report();
        });
    }, true);""")
mstate = replace(media_state.read_text(), '    val buffered: Double? = null,', '    val buffered: Double? = null,\n    val bridgeVideoRect: List<Double>? = null,\n    val bridgeVideoContent: Boolean = false,')
mframes = replace(media_frames.read_text(), '            drm = json.optBoolean("drm"),', """            drm = json.optBoolean("drm"),
            bridgeVideoContent = json.optBoolean("bridgeVideoContent"),
            bridgeVideoRect = json.optJSONArray("bridgeVideoRect")?.takeIf { it.length() == 4 }
                ?.let { r -> (0..3).map { r.optDouble(it) } }
                ?.takeIf { r -> r.all { it.isFinite() && it in 0.0..1.0 } && r[2] > r[0] && r[3] > r[1] },""")
bs = browser_shell.read_text()
bs = replace(bs, '    fun showPage()', '    fun bridgePreparePageInput(): String = "ready"\n    fun bridgeReaderReady(): Boolean = true\n    fun bridgeVideoPanel(args: org.json.JSONObject): org.json.JSONObject = error("panel_unsupported")\n\n    fun showPage()')
bs = safe_observation.shell_interface(bs)
bs = replace(bs, '    interface Host {', '''    interface Host {
        fun bridgeReadPage() {}
        fun bridgeReaderPlaying(): Boolean = false
        fun bridgeReaderToggle() {}
        fun bridgeReaderStop() {}
        fun bridgeReaderRate(delta: Int) {}
''')
b = manifest.read_text()
if 'android.permission.INTERNET' not in b:
    b = replace(b, '    <uses-permission android:name="android.permission.POST_NOTIFICATIONS" />', '    <uses-permission android:name="android.permission.INTERNET" />\n    <uses-permission android:name="android.permission.POST_NOTIFICATIONS" />')
b = replace(b, '    <uses-permission android:name="android.permission.POST_NOTIFICATIONS" />', '    <uses-permission android:name="android.permission.FOREGROUND_SERVICE" />\n    <uses-permission android:name="android.permission.FOREGROUND_SERVICE_DATA_SYNC" />\n    <uses-permission android:name="android.permission.MANAGE_EXTERNAL_STORAGE" />\n    <uses-permission android:name="android.permission.POST_NOTIFICATIONS" />')
b = replace(b, '        <!-- the built-in player in a picture-in-picture window', '''        <service android:name=".activity.main.BridgeFileService"
            android:exported="false" android:foregroundServiceType="dataSync" />
        <activity android:name=".activity.main.BridgeSetupActivity"
            android:exported="false" android:label="TV Bridge Setup" />
        <activity android:name=".activity.main.BridgeSnippetsActivity"
            android:exported="false" android:label="TV Bridge Clipboard" />
        <activity android:name=".activity.main.BridgeTtsActivity"
            android:exported="false" android:label="TV Bridge TTS" />
        <activity android:name=".activity.main.BridgeVaultActivity"
            android:exported="false" android:label="TV Bridge Vault" />
        <!-- the built-in player in a picture-in-picture window''')
# ApplicationInfo is used by the Android package installer; MainActivity has its own label.
b = replace(b, 'android:label="@string/app_name"', 'android:label="TV Bridge"')
b = replace(b, 'android:label="@string/app_name_short"', 'android:label="TV Bridge"')
# Use the owner's original PNG; keep the separate television banner untouched.
if b.count('android:icon="@mipmap/ic_launcher"') != 2:
    raise SystemExit('Unexpected application/activity icon references')
b = b.replace('android:icon="@mipmap/ic_launcher"', 'android:icon="@mipmap/ic_tv_bridge"')
b = replace(b, 'android:icon="@mipmap/ic_tv_bridge"\n        android:label="TV Bridge"',
            'android:icon="@mipmap/ic_tv_bridge"\n        android:roundIcon="@mipmap/ic_tv_bridge"\n        android:label="TV Bridge"')

b = replace(b, '    <queries>\n', '    <queries>\n        <intent><action android:name="android.intent.action.TTS_SERVICE" /></intent>\n')
# Pin the stable GeckoView release independently of the upstream TV Bro tag.
catalog = root/'gradle/libs.versions.toml'
catalog_text = replace(catalog.read_text(), 'geckoview = "157.0.20261005135250"',
                       'geckoview = "162.0.20261204170453"')
# Gecko 162 AAR declares minimum compile SDK 37.2; target/min SDK stay unchanged.
catalog_text = replace(catalog_text, 'android-compileSdkMinor = "1"', 'android-compileSdkMinor = "2"')
g = gradle.read_text()
g = replace(g, 'dependencies {', 'dependencies {\n    implementation("com.squareup.okhttp3:okhttp:4.12.0")')
g = replace(g, 'applicationId = "com.phlox.tvwebbrowser"', 'applicationId = "org.tvbridge.browser"')
g = replace(g, 'buildConfigField("Boolean", "BUILT_IN_AUTO_UPDATE", "true")', 'buildConfigField("Boolean", "BUILT_IN_AUTO_UPDATE", "false")')
# Select only one provider before the original factory initializes.
application = pkg.parent.parent/'TVBro.kt'
app = replace(application.read_text(), 'Class.forName(BuildConfig.WEB_ENGINE_CLASS)',
    'Class.forName(com.phlox.tvwebbrowser.activity.main.BridgeEngineSelection.startupClass(this, BuildConfig.WEB_ENGINE_CLASS).also { com.phlox.tvwebbrowser.activity.main.BridgeAdStats.initialize(this); com.phlox.tvwebbrowser.activity.main.BridgeUserFilters.initialize(this); com.phlox.tvwebbrowser.activity.main.BridgeConsentPolicy.initialize(this) })')
app = replace(app, '    override fun onActivityResumed(activity: Activity) {}', '''    override fun onActivityResumed(activity: Activity) {
        if (activity is MainActivity) com.phlox.tvwebbrowser.activity.main.BridgeEngineSelection.showNotice(activity)
    }''')
s = settings.read_text()
# Keep the release number visible at the top of About. V87 production = Android versionCode 162.
# The offset preserves the existing sequential TV Bridge release numbering.
s = replace(s, 'Row.Info(Key.INFO, string(R.string.web_browser_optimized_for_tvs),',
    'Row.Info(Key.INFO, "TV Bridge V${com.phlox.tvwebbrowser.BuildConfig.VERSION_CODE - 75}",')
# Retain TV Bro's required visible attribution in About.
s = replace(s, 'Row.Link(Key.LINK_SOURCE, string(R.string.settings_source_code), URL_SOURCE)',
    'Row.Link(Key.LINK_SOURCE, "TV Bridge uses TV Bro source code", URL_SOURCE)')
s = replace(s, '    enum class Key {\n', '    enum class Key {\n        TV_BRIDGE_SETUP,\n        TV_BRIDGE_ENGINE,\n')
s = replace(s, '            else -> when (row.key) {\n', '''            else -> when (row.key) {
                Key.TV_BRIDGE_ENGINE -> {
                    if (com.phlox.tvwebbrowser.profile.ProfilePolicy.current.settings &&
                        !com.phlox.tvwebbrowser.AppContext.kidsProfile &&
                        !com.phlox.tvwebbrowser.AppContext.provideConfig().incognitoMode &&
                        store.kidsProfile?.enabled != true) {
                        val engines = listOf(BridgeEngineSelection.GECKO, BridgeEngineSelection.CHROMIUM)
                        host.pickFromList("Browser engine", engines.map { BridgeEngineSelection.label(it) },
                            engines.indexOf(BridgeEngineSelection.active)) { index ->
                            val engine = engines.getOrNull(index)
                            if (engine != null && engine != BridgeEngineSelection.active) {
                                host.confirm("Switch browser engine",
                                    "Restart the browser? Website logins and caches are separate. Tab URLs are kept, but tab back/forward state may be lost.",
                                    "Restart") { accepted ->
                                    if (accepted) {
                                        if (BridgeEngineSelection.choose(context, engine)) host.restart()
                                        else host.showMessage(R.drawable.ic_warning, "Engine unavailable or setting not saved.")
                                    }
                                }
                            }
                        }
                    } else {
                        host.showMessage(R.drawable.ic_warning, "Switch engines from the normal profile with the kids lock disabled.")
                    }
                }
                Key.TV_BRIDGE_SETUP -> {
                    if (com.phlox.tvwebbrowser.profile.ProfilePolicy.current.settings) {
                        context.startActivity(android.content.Intent(context, BridgeSetupActivity::class.java)
                            .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
                    }
                }
''')
s = replace(s, '    private fun advancedSections(): List<Section> {\n        val sections = arrayListOf(Section(null, listOf(\n', '''    private fun advancedSections(): List<Section> {
        val sections = arrayListOf(Section(null, listOf(
            Row.Action(Key.TV_BRIDGE_ENGINE, "Browser engine",
                BridgeEngineSelection.label(BridgeEngineSelection.active) + " · " + store.engineVersion + BridgeEngineSelection.documentSupportLabel(),
                "Change"),
            Row.Action(Key.TV_BRIDGE_SETUP, "ChatGPT / TV Bridge",
                "Configure the private connection to ChatGPT.", "Configure"),
''')
g = replace(g, '    signingConfigs {', '    packaging { jniLibs { useLegacyPackaging = true } }\n\n    signingConfigs {')
g = replace(g, 'getByName("debug") {', 'getByName("debug") {\n            signingConfig = null // Public CI builds unsigned; sign separately in a private environment.')
# Production APK must be an in-place update of the historically debug-suffixed package.
# Keep the upstream optimized release variant and its packaging/permission behavior.
g = replace(g, 'getByName("release") {', 'getByName("release") {\n            applicationIdSuffix = ".dev" // Preserve installed TV Bridge package and data.')
proguard = root/'app/proguard-rules.pro'
proguard_text = proguard.read_text() + """
# TV Bridge dual-engine selection uses literal fully qualified names.
-keep class com.phlox.tvwebbrowser.webengine.webview.WebViewWebEngine { *; }
-keep class com.phlox.tvwebbrowser.webengine.gecko.GeckoWebEngine { *; }
# Rust JNI exports use the Java class and method names.
-keep class com.phlox.tvwebbrowser.browser.adblock.BridgeRustNative { *; }
-keepclassmembers class * {
    @android.webkit.JavascriptInterface <methods>;
}
"""

g = replace(g, 'versionName = "3.2.0"', 'versionName = "3.2.0-tvbridge.65"')
g = replace(g, 'versionCode = 88', 'versionCode = 162')
# Use the trusted existing Gecko content-script port, not arbitrary page JS.
common = root/'app/common/src/main/java/com/phlox/tvwebbrowser/webengine/WebEngine.kt'
gecko = root/'app/gecko/src/main/java/com/phlox/tvwebbrowser/webengine/gecko/GeckoWebEngine.kt'
delegate = gecko.parent/'delegates/AppContentScriptPortDelegate.kt'
script = root/'app/gecko/src/main/assets/extensions/generic/content.js'
w = replace(common.read_text(), '    fun evaluateJavascript(script: String)', '    suspend fun bridgeDocument(request: org.json.JSONObject): org.json.JSONObject =\n        org.json.JSONObject().put("error", "unsupported_engine")\n    fun evaluateJavascript(script: String)')
k = replace(gecko.read_text(), '    private var topFramePort: WebExtension.Port? = null', '    private var topFramePort: WebExtension.Port? = null\n'+(here/'BridgeGecko.inc.kt').read_text())
k = replace(k, '    fun onFrameGone(port: WebExtension.Port) {\n', '    fun onFrameGone(port: WebExtension.Port) {\n        clearBridgeDocument(port)\n')
k = replace(k, '    fun onPageStartedForFrames() {\n', '    fun onPageStartedForFrames() {\n        bridgeContextEpoch++\n        clearBridgeDocument()\n')
k = replace(k, "    override fun onLongPress(x: Int, y: Int) {\n        // There is a small delay so that if MyContentDelegate.onContextMenu (with more contextual data) is triggered first,\n        // this \"second\" call will be ignored by the CursorMenuView.\n        uiHandler.postDelayed(\n            {\n                callback?.onContextMenu(webView!!.cursorDrawerDelegate, navigationDelegate.locationURL,\n                    null, null, null, null, null, x, y)\n            }, 100\n        )\n    }", "    override fun onLongPress(x: Int, y: Int) {\n        val view = webView ?: return\n        val url = navigationDelegate.locationURL\n        val epoch = bridgeContextEpoch\n        uiHandler.postDelayed({\n            val cursor = view.cursorDrawerDelegate\n            if (webView === view && view.isAttachedToWindow && tab.selected && !tab.loading &&\n                bridgeContextEpoch == epoch && navigationDelegate.locationURL == url &&\n                view.virtualCursorMode && cursor.cursorPosition.x.toInt() == x &&\n                cursor.cursorPosition.y.toInt() == y) {\n                callback?.onContextMenu(cursor, url, null, null, null, null, null, x, y)\n            }\n        }, 100)\n    }")
d = replace(delegate.read_text(), '        when {\n', '        when {\n            json.has("tvBridgeReady") -> webEngine.onBridgeReady(port)\n            json.has("tvBridgeReply") -> webEngine.onBridgeReply(port, json)\n')
js = script.read_text() + '\n' + safe_observation.document((here/'BridgeDocument.js').read_text())
webview_engine = pkg.parent.parent/'webengine/webview/WebViewWebEngine.kt'
webview_scripts = webview_engine.parent/'Scripts.kt'
wv = replace(webview_engine.read_text(), '    private var webView: WebViewEx? = null', '    private var webView: WebViewEx? = null\n    private var bridgeContextEpoch = 0L')
w = replace(w, '    fun restoreState(savedInstanceState: Any)', '    fun bridgePrepareRestoredPage(url: String) {}\n    fun restoreState(savedInstanceState: Any)')
wv = replace(wv, '    override fun restoreState(savedInstanceState: Any) {', '''    override fun bridgePrepareRestoredPage(url: String) {
        webView?.bridgePrepareRestoredPage(url)
    }

    override fun restoreState(savedInstanceState: Any) {''')
wv = replace(wv, '        override fun onPageStarted(url: String?) {', '        override fun onPageStarted(url: String?) {\n            bridgeContextEpoch++')
wv = replace(wv, "    override fun onLongPress(x: Int, y: Int) {\n        webView?.let {\n            it.evaluateJavascript(Scripts.LONG_PRESS_SCRIPT) { href ->\n                val linkUrl = if (href == \"null\") null else href\n                webViewCallback.onContextMenu(\n                    it.currentOriginalUrl.toString(),\n                    linkUrl, x, y\n                )\n            }\n        }\n    }", "    override fun onLongPress(x: Int, y: Int) {\n        val view = webView ?: return\n        val cursor = cursorLayout?.cursorDrawerDelegate ?: return\n        val url = view.currentOriginalUrl.toString()\n        val epoch = bridgeContextEpoch\n        view.evaluateJavascript(Scripts.LONG_PRESS_SCRIPT) { href ->\n            if (webView !== view || !view.isAttachedToWindow || !tab.selected || tab.loading ||\n                bridgeContextEpoch != epoch || view.currentOriginalUrl.toString() != url ||\n                cursorLayout?.cursorDrawerDelegate !== cursor || !isVirtualCursorMode() ||\n                cursor.cursorPosition.x.toInt() != x || cursor.cursorPosition.y.toInt() != y ||\n                href == \"\\\"__tvbridge_editable__\\\"\") return@evaluateJavascript\n            val linkUrl = if (href == \"null\") null else href\n            webViewCallback.onContextMenu(url, linkUrl, x, y)\n        }\n    }")
wv = replace(wv, '        override fun onRenderProcessGone(didCrash: Boolean) {', '        override fun onRenderProcessGone(didCrash: Boolean) {\n            com.phlox.tvwebbrowser.activity.main.BridgeEngineSelection.logLifecycle("renderer_gone crash=$didCrash")')
ws = replace(webview_scripts.read_text(), "var element = window.TVBRO_activeElement;\nif (element != null) {\n  if ('A' == element.tagName) {\n    element.protocol+'//'+element.host+element.pathname+element.search+element.hash;\n  } else if (element.src != null) {\n    element.src;\n  }\n}", "(function () {\n  var element = window.TVBRO_activeElement;\n  if (!element || !element.isConnected) return null;\n  if (element.isContentEditable || element.closest('input,textarea,select,[contenteditable]:not([contenteditable=\"false\"])'))\n    return '__tvbridge_editable__';\n  var link = element.closest('a[href]');\n  if (link) return link.href;\n  var media = element.closest('img,video,audio,source');\n  return media ? (media.currentSrc || media.src || null) : null;\n})()")
# Reuse the exact same document action implementation in an isolated Chromium world.
wv = replace(wv, '    private var bridgeContextEpoch = 0L', '''    private var bridgeContextEpoch = 0L
    private var bridgeDocumentPort: com.phlox.tvwebbrowser.activity.main.BridgeWebViewDocument? = null

    override suspend fun bridgeDocument(request: org.json.JSONObject): org.json.JSONObject {
        if (tab.incognito || tab.loading || !tab.selected || com.phlox.tvwebbrowser.AppContext.kidsProfile)
            return org.json.JSONObject().put("error", "document_unavailable")
        val view = webView ?: return org.json.JSONObject().put("error", "document_unavailable")
        // The same isolated-world DOM adapter serves the currently owned local document.
        // Its external identity remains the logical URL; only the engine knows the asset URL.
        if (isolatedGenerated) {
            val logical = tab.url
            val themeSample = request.optString("action") == "theme_color"
            if ((!themeSample && com.phlox.tvwebbrowser.activity.main.BridgeConfig.read(view.context)?.browserAiControl != true) ||
                !view.isCurrentGeneratedDocument(logical))
                return org.json.JSONObject().put("error", "document_unavailable")
            val expected = request.optString("expected_url")
            if (expected != logical && expected != com.phlox.tvwebbrowser.activity.main.BridgeGeneratedPage.publicUrl(logical))
                return org.json.JSONObject().put("error", "page_changed")
            if (request.optString("action") !in setOf("state", "ready", "inspect", "controls", "read", "locate",
                    "click", "fill", "select", "check", "form", "copy_fragment", "probe_observation", "zoom_fit_probe", "theme_color"))
                return org.json.JSONObject().put("error", "document_action_unavailable")
            if (bridgeDocumentPort == null) {
                bridgeDocumentPort = com.phlox.tvwebbrowser.activity.main.BridgeWebViewDocument(view)
                return org.json.JSONObject().put("error", "document_reload_required")
            }
            val physical = view.url ?: return org.json.JSONObject().put("error", "document_unavailable")
            val translated = org.json.JSONObject(request.toString()).put("expected_url", physical)
            return bridgeDocumentPort?.request(translated)
                ?: org.json.JSONObject().put("error", "document_unavailable")
        }
        return bridgeDocumentPort?.request(request)
            ?: org.json.JSONObject().put("error", "document_unavailable")
    }''')
wv = replace(wv, '            this.webView = webView', '''            this.webView = webView
            if (!tab.incognito && !com.phlox.tvwebbrowser.AppContext.kidsProfile)
                bridgeDocumentPort = com.phlox.tvwebbrowser.activity.main.BridgeWebViewDocument(webView)''')
wv = replace(wv, '    private fun dropView() {', '''    private fun dropView() {
        bridgeDocumentPort?.invalidate()
        bridgeDocumentPort = null''')
wv = replace(wv, '        override fun onPageStarted(url: String?) {\n            bridgeContextEpoch++', '''        override fun onPageStarted(url: String?) {
            bridgeContextEpoch++
            bridgeDocumentPort?.invalidate()''')
wv = replace(wv, '                    showWebViewNotAvailableDialog(activity)', '''                    if (!com.phlox.tvwebbrowser.activity.main.BridgeEngineSelection.recoverFromWebViewFailure(activity))
                        showWebViewNotAvailableDialog(activity)''')
# Bounded database reads; reuse native repositories and Room instead of duplicating storage.
history_dao = root/'app/src/main/java/com/phlox/tvwebbrowser/model/dao/HistoryDao.kt'
history_repo = root/'app/src/main/java/com/phlox/tvwebbrowser/data/HistoryRepository.kt'
download_dao = root/'app/src/main/java/com/phlox/tvwebbrowser/model/dao/DownloadDao.kt'
download_repo = root/'app/src/main/java/com/phlox/tvwebbrowser/data/DownloadsRepository.kt'
hd = replace(history_dao.read_text(), 'interface HistoryDao {', '''interface HistoryDao {
    @Query("SELECT * FROM history ORDER BY time DESC, id DESC LIMIT :limit OFFSET :offset")
    suspend fun bridgePage(offset: Int, limit: Int): List<HistoryItem>
    @Query("SELECT * FROM history WHERE id = :id")
    suspend fun bridgeGet(id: Long): HistoryItem?
    @Query("SELECT * FROM history WHERE time >= :from AND time < :until AND (:query = '' OR instr(lower(title), lower(:query)) > 0 OR instr(lower(url), lower(:query)) > 0) ORDER BY time DESC, id DESC LIMIT :limit OFFSET :offset")
    suspend fun bridgeSearch(query: String, from: Long, until: Long, offset: Int, limit: Int): List<HistoryItem>
''')
hr = replace(history_repo.read_text(), '    suspend fun last(limit: Int)', '''    suspend fun bridgePage(offset: Int, limit: Int) = dao.bridgePage(offset, limit)
    suspend fun bridgeGet(id: Long) = dao.bridgeGet(id)
    suspend fun bridgeSearch(query: String, from: Long, until: Long, offset: Int, limit: Int) =
        dao.bridgeSearch(query, from, until, offset, limit)
    suspend fun last(limit: Int)''')
dd = replace(download_dao.read_text(), 'interface DownloadDao {', '''interface DownloadDao {
    @Query("SELECT * FROM downloads WHERE kids = 0 ORDER BY time DESC, id DESC LIMIT :limit OFFSET :offset")
    suspend fun bridgePage(offset: Int, limit: Int): List<Download>
    @Query("SELECT id FROM downloads WHERE filepath = :path LIMIT 1")
    suspend fun bridgeFindPath(path: String): Long?
    @Transaction
    suspend fun bridgeInsertIfAbsent(download: Download): Long = bridgeFindPath(download.filepath) ?: insert(download)
''')
dr = replace(download_repo.read_text(), '    suspend fun get(id: Long)', '''    suspend fun bridgePage(offset: Int, limit: Int) = dao.bridgePage(offset, limit)
    suspend fun bridgeFindPath(path: String) = dao.bridgeFindPath(path)
    suspend fun bridgeInsertIfAbsent(download: Download): Long = dao.bridgeInsertIfAbsent(download)
    suspend fun get(id: Long)''')
# Temporary exceptions are in-memory only; persistent setters cancel the corresponding lease.
browser_controller = pkg.parent.parent/'browser/BrowserController.kt'
tab_policies = browser_controller.parent/'TabPolicies.kt'
bc = replace(browser_controller.read_text(), '    fun isAdBlockEnabled(tab: BrowserTab): Boolean {', '''    fun bridgeRefreshSitePolicy() { publishState() }
    fun isAdBlockEnabled(tab: BrowserTab): Boolean {
        if (com.phlox.tvwebbrowser.activity.main.BridgeSiteLeases.remaining(tab,"adblock") > 0) return false''')
# Suspend before loading saved tabs; do not block the UI or wait for a network update.
bc = replace(bc, 'TVBro.container.adBlock.awaitLoaded(AD_BLOCK_LOAD_TIMEOUT_MS)', 'TVBro.container.adBlock.awaitLoaded(10_000L)')
bc = replace(bc, '            needReloadUrl = !tabFiles.restoreEngineState(newTab)', '''            newTab.webEngine.bridgePrepareRestoredPage(newTab.url)
            needReloadUrl = !tabFiles.restoreEngineState(newTab)''')
bc = replace(bc, '    fun setSiteAdBlock(tab: BrowserTab, enabled: Boolean): Job? {', '''    fun setSiteAdBlock(tab: BrowserTab, enabled: Boolean): Job? {
        com.phlox.tvwebbrowser.activity.main.BridgeSiteLeases.clear(tab,"adblock")''')
bc = replace(bc, '    suspend fun changePopupBlockingLevel(newLevel: Int, tab: BrowserTab) {', '''    suspend fun changePopupBlockingLevel(newLevel: Int, tab: BrowserTab) {
        com.phlox.tvwebbrowser.activity.main.BridgeSiteLeases.clear(tab,"popups")''')
tp = replace(tab_policies.read_text(), '    override fun shouldBlockNewWindow(dialog: Boolean, userGesture: Boolean): Boolean {', '''    override fun shouldBlockNewWindow(dialog: Boolean, userGesture: Boolean): Boolean {
        if (!dialog && com.phlox.tvwebbrowser.activity.main.BridgeSiteLeases.remaining(tab,"popups") > 0) return false''')
# Separate a browser window (including WebView's isDialog flag) from a JS dialog.
# Preserve the existing permanent policy and only permit explicit, origin-bound leases.
browser_state = browser_controller.parent/'BrowserState.kt'
bridge_browser_state = replace(browser_state.read_text(), 'data class PopupBlocked(val newTab: Boolean) : BrowserUiEvent',
    'data class PopupBlocked(val newTab: Boolean, val tab: BrowserTab? = null, val pageUrl: String? = null, val windowRequest: Boolean = false) : BrowserUiEvent')
bc = replace(bc, 'sendUiEvent(BrowserUiEvent.PopupBlocked(newTab))',
    'sendUiEvent(BrowserUiEvent.PopupBlocked(newTab, tab, tab.url, newTab))')
bc = replace(bc, '''            if (policies.shouldBlockNewWindow(dialog, userGesture)) {
                onBlockedDialog(!dialog)
                return null
            }''', '''            val permitted = com.phlox.tvwebbrowser.activity.main.BridgeSiteLeases.remaining(tab,"popups") > 0
            if (!permitted && policies.shouldBlockNewWindow(dialog, userGesture)) {
                tab.blockedPopups++
                publishState()
                sendUiEvent(BrowserUiEvent.PopupBlocked(!dialog, tab, tab.url, true))
                return null
            }''')
# The later URL filter remains independent; do not bypass malware/advertising rules.
# Actual alert/confirm/prompt permissions are a distinct local-only temporary lease.
tp = replace(tp, '        if (tab.url == Config.HOME_PAGE_URL) return false',
    '        if (tab.url == Config.HOME_PAGE_URL || com.phlox.tvwebbrowser.activity.main.BridgeSiteLeases.remaining(tab,"dialogs") > 0) return false')
bc = replace(bc, '        com.phlox.tvwebbrowser.activity.main.BridgeSiteLeases.clear(tab,"popups")',
    '        com.phlox.tvwebbrowser.activity.main.BridgeSiteLeases.clear(tab,"popups")\n        com.phlox.tvwebbrowser.activity.main.BridgeSiteLeases.clear(tab,"dialogs")')
ts = replace(ts, '                NotificationView.show(vb.rlRoot, R.drawable.ic_block_popups, msg)',
    '                if (!bridgeOfferPopupPermission(event)) NotificationView.show(vb.rlRoot, R.drawable.ic_block_popups, msg)')
a = replace(a, '''                .setSingleChoiceItems(R.array.popup_blocking_level, currentBlockPopupsLevelValue) { dialog, itemId ->''', '''                .setNeutralButton(if (BridgeSiteLeases.remaining(tab,"popups") > 0 ||
                    BridgeSiteLeases.remaining(tab,"dialogs") > 0) "Zakończ wyjątek" else "Zezwól na 5 min") { _, _ ->
                    if (controller.currentTab.value === tab && !tab.incognito && !com.phlox.tvwebbrowser.AppContext.kidsProfile) {
                        if (BridgeSiteLeases.remaining(tab,"popups") > 0 || BridgeSiteLeases.remaining(tab,"dialogs") > 0) {
                            BridgeSiteLeases.clear(tab,"popups")
                            BridgeSiteLeases.clear(tab,"dialogs")
                            controller.bridgeRefreshSitePolicy()
                        } else {
                            val origin = runCatching { BridgeVault.pageOrigin(tab.url) }.getOrNull()
                            if (origin != null) {
                                BridgeSiteLeases.grant(tab,origin,"popups",300)
                                controller.bridgeRefreshSitePolicy()
                                lifecycleScope.launch {
                                    kotlinx.coroutines.delay(300100L)
                                    controller.bridgeRefreshSitePolicy()
                                }
                            }
                        }
                    }
                }
                .setSingleChoiceItems(R.array.popup_blocking_level, currentBlockPopupsLevelValue) { dialog, itemId ->''')
# Upstream favicon upgrade updates the DB before asynchronously deleting the old file.
# Wait for both observable effects, without removing any assertions or changing runtime code.
favicon_test = root/'app/src/test/java/com/phlox/tvwebbrowser/singleton/FaviconsPoolTest.kt'
ft = replace(favicon_test.read_text(), 'waitUntil { hosts["a.com"] != "old.png" }', 'waitUntil { hosts["a.com"] != "old.png" && !old.exists() }')

# Generated local tabs: don't persist their payload/state or print it in the normal core logs.
generated_prefix = 'data:text/html;charset=utf-8;tvbridge=1;base64,'
bc = replace(bc, '        val snapshot = tab.toEntity()\n        val files = if (withFiles) {',
    '        val generated = tab.url.startsWith("' + generated_prefix + '")\n        val snapshot = if (generated) tab.toEntity().copy(url = "about:blank", title = "Strona ChatGPT", thumbnailHash = null, wvStateFileName = null) else tab.toEntity()\n        val files = if (withFiles && !generated) {')
bc = replace(bc, 'Log.d(TAG, "openInNewTab: url: $url, index: $index, navigateImmediately: $navigateImmediately")',
    'Log.d(TAG, "openInNewTab: index: $index, navigateImmediately: $navigateImmediately")')
bc = replace(bc, 'Log.d(TAG, "navigate: $url")', 'Log.d(TAG, "navigate")')
k = replace(k, 'Log.d(TAG, "loadUrl($url)")', 'Log.d(TAG, "loadUrl")')
nav_delegate = gecko.parent/'delegates/MyNavigationDelegate.kt'
nd = nav_delegate.read_text()
nd = replace(nd, 'Log.d(TAG, "onLocationChange: $url")', 'Log.d(TAG, "onLocationChange")')
request_log = '+ request.uri\n                    + " triggerUri="\n                    + request.triggerUri'
if nd.count(request_log) != 2:
    raise SystemExit('Upstream changed: expected two navigation request logs')
nd = nd.replace(request_log, '+ (if(request.uri.startsWith("' + generated_prefix + '")) "generated page" else request.uri)\n                    + " triggerUri="\n                    + (if(request.triggerUri?.startsWith("' + generated_prefix + '")==true) "generated page" else request.triggerUri)')
url_router = browser_controller.parent/'UrlRouter.kt'
ur = replace(url_router.read_text(), 'Log.d(TAG, "route: network url: $url")', 'Log.d(TAG, "route: network url")')
history_logger = browser_controller.parent/'VisitedHistoryLogger.kt'
hl = replace(history_logger.read_text(), 'Log.d(TAG, "logVisited: $url")', 'Log.d(TAG, "logVisited")')

bc = replace(bc, '            tab.blockedAds = 0', '''            com.phlox.tvwebbrowser.activity.main.BridgeAdStats.reset(tab)
            tab.blockedAds = 0''')
bc = replace(bc, '            tab.blockedAds++', '''            com.phlox.tvwebbrowser.activity.main.BridgeAdStats.blocked(tab, uri)
            tab.blockedAds++''')

# Independent switches at the actual common filter entry points, for both engines.
ad_app = root/'app/src/main/java/com/phlox/tvwebbrowser/browser/adblock/AppEngineAdBlocker.kt'
ad_app_text = ad_app.read_text()
for signature, bit, fallback in [
    ('topUrl: Uri?): Boolean {', 'NETWORK', 'false'),
    ('override fun shouldBlockPopup(url: Uri, openerUrl: Uri?): Boolean {', 'POPUP_FILTERS', 'false'),
    ('override fun shouldCancelNavigation(url: Uri, pageUrl: Uri?): Boolean {', 'NAVIGATION', 'false'),
    ('override fun hidingStyles(documentUrl: Uri, topUrl: Uri?): PageHidingStyles {', 'COSMETIC', 'PageHidingStyles.NONE'),
    ('override fun genericHidingStyles(documentUrl: Uri, topUrl: Uri?, classes: List<String>, ids: List<String>): String {', 'COSMETIC', '""'),
]:
    fq = 'com.phlox.tvwebbrowser.activity.main.BridgeAdStats'
    ad_app_text = replace(ad_app_text, signature, signature + '\n        if (!' + fq + '.moduleEnabled(' + fq + '.' + bit + ')) return ' + fallback)

# Prefer browser-reported resource destination when WebView exposes it.
# Missing/ambiguous hints keep the original conservative Accept/path fallback.
ad_resource = root/'adblock/src/main/java/com/phlox/tvwebbrowser/adblock/ResourceType.kt'
ad_resource_test = root/'adblock/src/test/java/com/phlox/tvwebbrowser/adblock/ResourceTypeTest.kt'
ad_webview = root/'app/src/main/java/com/phlox/tvwebbrowser/webengine/webview/WebViewEx.kt'
ar = replace(ad_resource.read_text(), '    fun fromWebExtension(type: String?): Int = when (type) {', '''    fun webExtensionTypeFromDestination(destination: String?, isMainFrame: Boolean): String? {
        if (isMainFrame) return "main_frame"
        return when (destination?.trim()?.lowercase(java.util.Locale.ROOT)) {
            "script", "worker", "sharedworker", "serviceworker", "audioworklet", "paintworklet" -> "script"
            "image" -> "image"
            "style" -> "stylesheet"
            "font" -> "font"
            "iframe", "frame", "document" -> "sub_frame"
            "audio", "video", "track" -> "media"
            "object", "embed" -> "object"
            else -> null
        }
    }

    fun fromWebExtension(type: String?): Int = when (type) {''')
art = replace(ad_resource_test.read_text(), 'class ResourceTypeTest {', '''class ResourceTypeTest {
    @org.junit.Test
    fun webViewDestinationHintsAreSpecificAndConservative() {
        val type = ResourceType::webExtensionTypeFromDestination
        org.junit.Assert.assertEquals("main_frame", type("image", true))
        org.junit.Assert.assertEquals("script", type(" SCRIPT ", false))
        org.junit.Assert.assertEquals("sub_frame", type("iframe", false))
        org.junit.Assert.assertEquals("media", type("video", false))
        org.junit.Assert.assertEquals("font", type("font", false))
        org.junit.Assert.assertNull(type("empty", false))
        org.junit.Assert.assertNull(type(null, false))
        org.junit.Assert.assertNull(type("unknown", false))
    }''')
aw = replace(ad_webview.read_text(), '                val ad = blocker.shouldBlock(request.url, null, request.requestHeaders["Accept"], isMainFrame, page, page)', '''                val headers = request.requestHeaders
                val destination = headers.entries.firstOrNull { it.key.equals("Sec-Fetch-Dest", ignoreCase = true) }?.value
                val resourceType = com.phlox.tvwebbrowser.adblock.ResourceType.webExtensionTypeFromDestination(destination, isMainFrame)
                val accept = headers.entries.firstOrNull { it.key.equals("Accept", ignoreCase = true) }?.value
                val ad = blocker.shouldBlock(request.url, resourceType, accept, isMainFrame, page, page)''')

# AdBlock experiment: native CSS :has() on named sites, not procedural JS.
# Isolate new selectors so older engines discard only the unsupported rule.
adbase = root/'adblock/src/main/java/com/phlox/tvwebbrowser/adblock'
adtest = root/'adblock/src/test/java/com/phlox/tvwebbrowser/adblock'
ad_parser = adbase/'parser/FilterParser.kt'
ad_engine = adbase/'FilterEngine.kt'
ad_compiler = adbase/'FilterCompiler.kt'
ad_parser_test = adtest/'parser/FilterParserTest.kt'
ad_hiding_test = adtest/'HidingTest.kt'
ap = replace(ad_parser.read_text(), '            ":has(", ":has-text(",', '            ":has-text(",')
ap = replace(ap, '        return CosmeticFilter(selector, marker.exception, domains, text)', '''        // Native relational selectors are deliberately restricted to named sites.
        // Global exceptions must still cancel a matching domain-specific rule.
        if (lower.contains(":has(") && !marker.exception && domains?.include.isNullOrEmpty()) {
            throw SkipException(SkipReason.PROCEDURAL)
        }
        return CosmeticFilter(selector, marker.exception, domains, text)''')
ap = replace(ap, 'Pseudo-classes only ad blockers understand (' + chr(96) + ':has()' + chr(96) + ' too: old WebViews do not know it)', 'Procedural pseudo-classes not supported by native CSS')
ae = replace(ad_engine.read_text(), '''            if (inRule > 0) sb.append(',')
            sb.append(cosmetics.selector(selector))''', '''            val value = cosmetics.selector(selector)
            if (value.contains(":has(", ignoreCase = true)) {
                if (inRule > 0) sb.append(HIDE_DECLARATION)
                inRule = 0
                sb.append(value).append(HIDE_DECLARATION)
                continue
            }
            if (inRule > 0) sb.append(',')
            sb.append(value)''')
ac = replace(ad_compiler.read_text(), 'const val VERSION = 6', 'const val VERSION = 8')
at = replace(ad_parser_test.read_text(), '        assertEquals(SkipReason.PROCEDURAL, skipReason("example.com##div:has(> a[href*=\\"ads\\"])"))', '''        assertEquals(SkipReason.PROCEDURAL, skipReason("##div:has(> .ad)"))
        assertEquals(SkipReason.PROCEDURAL, skipReason("~example.com##div:has(> .ad)"))
        assertEquals(SkipReason.PROCEDURAL, skipReason("example.com##div:has(> .ad):has-text(Ad)"))''')
at = replace(at, '    fun selectorsThatWouldBreakTheStylesheetAreSkipped() {', '''    fun nativeRelationalSelectorsAreSiteScoped() {
        assertEquals("div:has(> .ad)", cosmetic("example.com##div:has(> .ad)").selector)
        assertTrue(cosmetic("example.com#@#div:has(> .ad)").isException)
        assertTrue(cosmetic("#@#div:has(> .ad)").isException)
    }

    @Test
    fun selectorsThatWouldBreakTheStylesheetAreSkipped() {''')
ah = replace(ad_hiding_test.read_text(), '    fun nonAsciiSelectorsAndDomains() {', '''    fun nativeHasRulesAreIsolatedAndRespectExceptions() {
        val selector = "div:has(> .ad)"
        val e = compile("example.com##.banner", "example.com##$selector",
            "example.com##.footer", "news.example.com#@#$selector")
        val css = e.page("example.com").css
        assertTrue(css.lines().contains("$selector{display:none!important}"))
        assertTrue(css.contains(".banner"))
        assertTrue(css.contains(".footer"))
        assertFalse(e.page("news.example.com").css.contains(selector))
        assertFalse(e.page("other.org").css.contains(selector))
        assertFalse(compile("example.com##$selector", "#@#$selector").page("example.com").css.contains(selector))
        assertFalse(compile("example.com##$selector", "@@||example.com^\\$elemhide").page("example.com").css.contains(selector))
    }

    @Test
    fun nonAsciiSelectorsAndDomains() {''')

# ABP procedural :has alias that is expressible entirely in native CSS.
# Do not interpret text matching, XPath, or arbitrary scripts.
ap = replace(ap, '''        marker.skipReason?.let { throw SkipException(it) }
        val selector = text.substring(marker.end).trim()''', '''        val original = text.substring(marker.end).trim()
        val native = normalizeAbpHas(original)
        marker.skipReason?.let {
            if (it != SkipReason.PROCEDURAL || native == null) throw SkipException(it)
        }
        val selector = native ?: original''')
ap = replace(ap, '    // --- Requests ---', r'''    /** Translate only the ABP :has alias outside strings, escapes and attribute selectors. */
    private fun normalizeAbpHas(selector: String): String? {
        val token = ":-abp-has("
        if (!selector.contains(token, ignoreCase = true)) return null
        val result = StringBuilder(selector.length)
        var quote: Char? = null
        var brackets = 0
        var changed = false
        var i = 0
        while (i < selector.length) {
            val ch = selector[i]
            if (ch == '\\') {
                result.append(ch)
                i++
                if (i < selector.length) result.append(selector[i++])
                continue
            }
            if (quote != null) {
                result.append(ch)
                if (quote == ch) quote = null
                i++
                continue
            }
            if (ch == '"' || ch == '\'') quote = ch
            if (ch == '[') brackets++
            if (ch == ']') brackets--
            if (brackets == 0 && quote == null &&
                selector.regionMatches(i, token, 0, token.length, ignoreCase = true)) {
                result.append(":has(")
                i += token.length
                changed = true
            } else {
                result.append(ch)
                i++
            }
        }
        return if (changed && brackets == 0 && quote == null) result.toString() else null
    }

    // --- Requests ---''')
at = replace(at, '        assertEquals(SkipReason.PROCEDURAL, skipReason("example.com#?#div:-abp-has(> .ad)"))', '''        assertEquals(SkipReason.PROCEDURAL, skipReason("example.com#?#div:-abp-has(> .ad:-abp-contains(Ad))"))
        assertEquals(SkipReason.PROCEDURAL, skipReason("example.com#?#div:has-text(Ad)"))''')
at = replace(at, '        assertEquals("div:has(> .ad)", cosmetic("example.com##div:has(> .ad)").selector)', r'''        assertEquals("div:has(> .ad)", cosmetic("example.com##div:has(> .ad)").selector)
        assertEquals("div:has(> .ad)", cosmetic("example.com#?#div:-abp-has(> .ad)").selector)
        assertEquals("div:has(> .ad)", cosmetic("example.com#@?#div:-abp-has(> .ad)").selector)
        assertTrue(cosmetic("example.com#@?#div:-abp-has(> .ad)").isException)
        assertEquals(SkipReason.PROCEDURAL, skipReason("#?#div:-abp-has(> .ad)"))
        assertEquals(SkipReason.PROCEDURAL, skipReason("example.com#?#div[data-x=\":-abp-has(\"]"))''')


# AB-05: typed terminal literal text predicates; keep domain/exception index and CSS separate.
ap = replace(ap, '        val original = text.substring(marker.end).trim()', r'''        val original = text.substring(marker.end).trim()
        if (original.any { it.code < 32 }) throw SkipException(SkipReason.INVALID_SELECTOR)
        if (!original.startsWith("^") && (marker.skipReason == null || marker.skipReason == SkipReason.PROCEDURAL)) {
            val procedural = com.phlox.tvwebbrowser.adblock.BridgeProceduralText.parse(original)
            if (procedural != null) {
                val domains = parseDomains(text.substring(0, marker.start), ',')
                if (domains?.include.isNullOrEmpty() && (!marker.exception || domains != null))
                    throw SkipException(SkipReason.PROCEDURAL)
                // The existing index handles positive and negative domains and canonical exceptions.
                if (marker.exception && !domains?.exclude.isNullOrEmpty()) throw SkipException(SkipReason.PROCEDURAL)
                return CosmeticFilter(procedural, marker.exception, domains, text)
            }
        }''')
ac = replace(ac, 'const val VERSION = 8', 'const val VERSION = 9')
at = replace(at, '        assertEquals(SkipReason.PROCEDURAL, skipReason("example.com#?#div:has-text(Ad)"))', r'''        assertEquals(SkipReason.PROCEDURAL, skipReason("example.com#?#div:has-text(/Ad/i)"))
        assertEquals(SkipReason.PROCEDURAL, skipReason("##div:has-text(Ad)"))
        assertEquals(SkipReason.PROCEDURAL, skipReason("example.com##body:has-text(Ad)"))
        assertEquals(SkipReason.PROCEDURAL, skipReason("example.com##.ad,.article:has-text(Ad)"))
        assertEquals(cosmetic("example.com##div:has-text(Ad)").selector,
            cosmetic("example.com#?#div:-abp-contains(Ad)").selector)''')
at = replace(at, '        assertEquals(SkipReason.PROCEDURAL, skipReason("example.com##.post:has-text(Sponsored)"))',
    '        assertTrue(com.phlox.tvwebbrowser.adblock.BridgeProceduralText.encoded(cosmetic("example.com##.post:has-text(Sponsored)").selector))')
ad_index = adbase/'engine/CosmeticIndex.kt'
ai = replace(ad_index.read_text(), '    val hasGeneric: Boolean get() = genericKeys.isNotEmpty()', '''    val hasGeneric: Boolean get() = genericKeys.isNotEmpty()
    fun isProcedural(id: Int): Boolean = selectorOffsets[id] < selectorOffsets[id + 1] &&
        selectorPool[selectorOffsets[id]].toInt() == 31''')
ae = replace(ae, 'fun hidingStyles(pageUrl: String, pageHost: String): HidingStyles = try {',
    'fun hidingStyles(pageUrl: String, pageHost: String, includeCss: Boolean = true, includeProcedural: Boolean = true): HidingStyles = try {')
ae = replace(ae, '        hiding(pageUrl, pageHost)', '        hiding(pageUrl, pageHost, includeCss, includeProcedural)')
ae = replace(ae, 'private fun hiding(pageUrl: String, pageHost: String): HidingStyles {',
    'private fun hiding(pageUrl: String, pageHost: String, includeCss: Boolean, includeProcedural: Boolean): HidingStyles {')
ae = replace(ae, '        if (!generic) return HidingStyles(css(selectors), false)', '''        val procedural = if (includeProcedural) selectors.asSequence().filter(c::isProcedural)
            .take(32).map(c::selector).toList() else emptyList()
        if (!includeCss) return HidingStyles("", false, procedural)
        if (!generic) return HidingStyles(css(selectors), false, procedural)''')
ae = replace(ae, 'return HidingStyles(common + css(selectors), c.hasGeneric)', 'return HidingStyles(common + css(selectors), c.hasGeneric, procedural)')
ae = replace(ae, 'return HidingStyles(css(selectors), c.hasGeneric)', 'return HidingStyles(css(selectors), c.hasGeneric, procedural)')
ae = replace(ae, '            val value = cosmetics.selector(selector)', '''            if (cosmetics.isProcedural(selector)) continue
            val value = cosmetics.selector(selector)''')
ae = replace(ae, 'class HidingStyles(val css: String, val generic: Boolean) {',
    'class HidingStyles(val css: String, val generic: Boolean, val procedural: List<String> = emptyList()) {')
ah = replace(ah, '    fun nonAsciiSelectorsAndDomains() {', r'''    fun proceduralTextUsesExistingDomainAndExceptionIndex() {
        val text = ".ad:has-text(Sponsored)"
        val e = compile("example.com##.ordinary", "example.com##$text",
            "news.example.com#@?#.ad:-abp-contains(Sponsored)")
        val page = e.page("example.com")
        assertEquals(1, page.procedural.size)
        assertTrue(page.css.contains(".ordinary"))
        assertFalse(page.css.contains("has-text"))
        assertFalse(page.css.contains('\u001f'))
        assertTrue(e.page("news.example.com").procedural.isEmpty())
        assertTrue(e.page("other.org").procedural.isEmpty())
        assertTrue(compile("example.com##$text", "#@#$text").page("example.com").procedural.isEmpty())
        assertTrue(compile("example.com##$text", "@@||example.com^\$elemhide").page("example.com").procedural.isEmpty())
        assertEquals(1, compile("example.com##$text", "@@||example.com^\$generichide").page("example.com").procedural.size)
        val onlyText = e.hidingStyles("https://example.com/", "example.com", includeCss = false)
        assertEquals("", onlyText.css)
        assertFalse(onlyText.generic)
        assertEquals(page.procedural, onlyText.procedural)
        val onlyCss = e.hidingStyles("https://example.com/", "example.com", includeProcedural = false)
        assertTrue(onlyCss.procedural.isEmpty())
        assertEquals(page.css, onlyCss.css)
        val file = File(temp.root, "procedural-engine.bin")
        e.writeTo(file)
        assertEquals(page.procedural, FilterEngine.load(file, psl).page("example.com").procedural)
    }

    @Test
    fun nonAsciiSelectorsAndDomains() {''')
# Independent feature flag; ordinary CSS can be disabled without disabling procedural rules.
ad_app_text = replace(ad_app_text, 'override fun hidingStyles(documentUrl: Uri, topUrl: Uri?): PageHidingStyles {\n        if (!' + fq + '.moduleEnabled(' + fq + '.COSMETIC)) return PageHidingStyles.NONE',
    'override fun hidingStyles(documentUrl: Uri, topUrl: Uri?): PageHidingStyles {\n        val css = ' + fq + '.moduleEnabled(' + fq + '.COSMETIC)\n        val procedural = ' + fq + '.moduleEnabled(' + fq + '.PROCEDURAL_TEXT)\n        if (!css && !procedural) return PageHidingStyles.NONE')
ad_app_text = replace(ad_app_text, 'val styles = engine.hidingStyles(page.toString(), page.host!!)', 'val styles = engine.hidingStyles(page.toString(), page.host!!, css, procedural)')
ad_app_text = replace(ad_app_text, 'return PageHidingStyles(styles.css, styles.generic)', 'return PageHidingStyles(styles.css, styles.generic, styles.procedural)')
ad_interface = root/'app/common/src/main/java/com/phlox/tvwebbrowser/webengine/EngineAdBlocker.kt'
ainterface = replace(ad_interface.read_text(), 'data class PageHidingStyles(val css: String, val generic: Boolean) {',
    'data class PageHidingStyles(val css: String, val generic: Boolean, val procedural: List<String> = emptyList()) {')
ad_wv_hiding = ad_webview.parent/'WebViewElementHiding.kt'
awh = replace(ad_wv_hiding.read_text(), 'put("generic", styles?.generic ?: false).toString()',
    'put("generic", styles?.generic ?: false).put("procedural", org.json.JSONArray(styles?.procedural.orEmpty())).put("ready", blocker?.bridgeCosmeticReady() != false).put("diagnostic_id", com.phlox.tvwebbrowser.activity.main.BridgeAdMeasure.activeId(if (url != null) page(Uri.parse(url), top) else null)).toString()')
awh = replace(awh, '        @JavascriptInterface\n        fun generic(', '''        @JavascriptInterface
        fun bridgeConsentAllowed(url: String?, top: Boolean): Boolean {
            if (url.isNullOrEmpty() || url.length > 16384) return false
            val scope = page(Uri.parse(url),top) ?: return false
            return WebEngineFactory.adBlocker?.bridgeConsentOptOut(scope) == true
        }

        @JavascriptInterface
        fun bridgeDiagnostics(url: String?, top: Boolean, id: String?, kind: String?, count: Int) {
            if (url.isNullOrEmpty() || url.length > 16384 || id == null || kind == null) return
            val actual = topUrl() ?: return
            val reported = Uri.parse(url)
            if (top && reported.host != actual.host) return
            com.phlox.tvwebbrowser.activity.main.BridgeAdMeasure.rendererReport(actual,id,kind,count)
        }

        @JavascriptInterface
        fun bridgeDocumentDiagnostics(url: String?, top: Boolean, id: String?, token: String?, frame: String?, kind: String?, count: Int) {
            if (url.isNullOrEmpty() || url.length > 16384 || id == null || token == null || frame == null || kind == null) return
            val actual = topUrl() ?: return
            if (top && Uri.parse(url).host != actual.host) return
            com.phlox.tvwebbrowser.activity.main.BridgeAdMeasure.rendererDocumentReport(actual,id,token,frame,kind,count)
        }

        @JavascriptInterface
        fun generic(''')
awh = replace(awh, "                    //WebView runs no document start script", "                    report: (id, kind, count) => bridge.bridgeDiagnostics(location.href, top, id, kind, count),\n                    documentReport: (id, token, frame, kind, count) => bridge.bridgeDocumentDiagnostics(location.href, top, id, token, frame, kind, count),\n                    consentAllowed: () => bridge.bridgeConsentAllowed(location.href, top),\n                    //WebView runs no document start script")
d = replace(d, 'reply.put("css", styles.css).put("generic", styles.generic)',
    'reply.put("css", styles.css).put("generic", styles.generic).put("procedural", org.json.JSONArray(styles.procedural)).put("ready", WebEngineFactory.adBlocker?.bridgeCosmeticReady() != false)')
ad_hiding_js = root/'app/src/main/assets/element_hiding.js'

# Chromium-first native stylesheet path; same algorithm for both engines with capability fallback.
hiding_source = ad_hiding_js.read_text()
hiding_source = replace(hiding_source, '''    const style = doc.createElement('style');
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
    }''', '''    const sink = tvBridgeCosmeticStyles(doc);
    const attach = sink.attach;
    const add = sink.add;''')
hiding_source = replace(hiding_source, "root.querySelectorAll(api.frames ? '[id],[class],iframe,frame' : '[id],[class]')",
    "root.querySelectorAll(generic ? (api.frames ? '[id],[class],iframe,frame' : '[id],[class]') : 'iframe,frame')")
# Retry empty early readiness responses without installing duplicate observers.
hiding_source = replace(hiding_source, '    api.styles(result => {\n        if (!result) return;', '''    let readinessRetries = 0;
    if (api.consentAllowed && api.consentAllowed()) tvBridgeAutoConsent(doc,api.consentAllowed);
    function requestStyles() {
        api.styles(result => {
        if (!result) return;
        if (result.ready === false) {
            if (++readinessRetries <= 40) setTimeout(requestStyles, 250);
            return;
        }''')
hiding_source = replace(hiding_source, '            later();\n        }\n    });\n}', '            later();\n        }\n        });\n    }\n    requestStyles();\n}')
hiding_source = replace(hiding_source, '        const generic = result.generic;', '''        const generic = result.generic;
        if (!result.css && !generic && !(result.procedural && result.procedural.length) && !api.frames) return;''')
hiding_source = replace(hiding_source, "observer.observe(doc, { childList: true, subtree: true, attributes: true, attributeFilter: ['class', 'id'] });",
    "observer.observe(doc, generic ? { childList: true, subtree: true, attributes: true, attributeFilter: ['class', 'id'] } : { childList: true, subtree: true });")
# Renderer diagnostics are opt-in and use the existing CSS bridge; no DOM text or URL is uploaded.
hiding_source = replace(hiding_source, '    const add = sink.add;', '''    let diagnostic = null;
    let report = null;
    const add = css => { sink.add(css); if (diagnostic) diagnostic.offer(css); };''')
ahjs = (here/'BridgeAutoConsent.js').read_text() + '\n' + (here/'BridgeAdDiagnostics.js').read_text() + '\n' + (here/'BridgeCosmeticStyles.js').read_text() + '\n' + (here/'BridgeRustProcedural.js').read_text() + '\n' + replace(hiding_source, '        add(result.css);',
    '''        if (result.diagnostic_id && api.report) {
            let token = null, frame = "other_frame";
            try {
                const win = doc.defaultView;
                const bytes = new Uint8Array(16);
                win.crypto.getRandomValues(bytes);
                token = Array.from(bytes,b=>b.toString(16).padStart(2,'0')).join('');
                frame = win===win.top ? "main" : doc.URL.startsWith("about:") ? "about_frame" :
                    /^https?:/.test(doc.URL) ? "http_frame" : "other_frame";
            } catch (_) {}
            report = token && api.documentReport ?
                (kind,count) => api.documentReport(result.diagnostic_id,token,frame,kind,count) :
                (kind,count) => api.report(result.diagnostic_id,kind,count);
            report("doc_ready",1);
            if (readinessRetries) report("doc_retry",readinessRetries);
            if (result.css) report("doc_css_offered",Math.min(5000,result.css.split('\\n').filter(Boolean).length));
            if (result.procedural?.length) report("doc_proc_offered",result.procedural.length);
            diagnostic = tvBridgeAdDiagnostics(doc,report);
            sink.setReport(report);
        }
        add(result.css);
        if (result.procedural && result.procedural.length) tvBridgeRustProcedural(doc, result.procedural, report);''')

# Optional Polish root list and unconditional supplement. uBO-only conditional include stays audit-only.
ad_catalog = ad_app.parent/'FilterListCatalog.kt'
ad_catalog_text = replace(ad_catalog.read_text(), '        FilterListInfo(EASYPRIVACY, "EasyPrivacy", "https://easylist.to/easylist/easyprivacy.txt"),', '''        FilterListInfo(EASYPRIVACY, "EasyPrivacy", "https://easylist.to/easylist/easyprivacy.txt"),
        FilterListInfo("pol0-base", "Polskie Filtry — główna lista (POL-0)",
            "https://raw.githubusercontent.com/MajkiIT/polish-ads-filter/master/polish-adblock-filters/adblock.txt"),
        FilterListInfo("pol0-supplement", "Polskie Filtry — suplement podstawowy",
            "https://raw.githubusercontent.com/MajkiIT/polish-ads-filter/master/polish-adblock-filters/adblock_suplement.txt"),''')
s = replace(s, '        val regional = regionalLists()', '''        for (list in state.lists.filter { !it.regional && it.id !in setOf(FilterListCatalog.EASYLIST, FilterListCatalog.EASYPRIVACY) }) {
            rows += Row.Toggle(Key.FILTER_LIST, list.title, listSummary("Dodatkowa lista filtrów", list), list.enabled, item = list.id)
        }
        val regional = regionalLists()''')

# Keep upstream coverage acceptance on ordinary supported lists. The explicitly
# experimental uBO-only conditional supplement has its own report, not a pass claim.
ad_real_test = adtest/'parser/RealListsParseTest.kt'
artest = replace(ad_real_test.read_text(), '            assertTrue("${list.name}: skipped ${stats.skippedTotal} of ${filters + stats.skippedTotal}",', '            if (list.name != "ubo-pol-conditional.txt") assertTrue("${list.name}: skipped ${stats.skippedTotal} of ${filters + stats.skippedTotal}",')
artest = replace(artest, '            //most of a list of this syntax is supported', '''            if (list.name == "ubo-pol-conditional.txt")
                println("AUDIT ONLY: unsupported conditional/scriptlet/CSS rules are not accepted for activation")
            //most of a list of this syntax is supported''')

# Shared Rust backend: replace app service and adapter, preserve separate kids site filter.
ad_service = ad_app.parent/'AdBlockService.kt'
if 'private fun loadEngine(): Boolean' not in ad_service.read_text():
    raise SystemExit('Upstream AdBlockService changed')
ad_service_test = root/'app/src/test/java/com/phlox/tvwebbrowser/browser/adblock/AdBlockServiceTest.kt'
if 'aRestartLoadsTheEngineFileWithoutTheNetwork' not in ad_service_test.read_text():
    raise SystemExit('Upstream AdBlockServiceTest changed')
ad_adapter_test = root/'app/src/test/java/com/phlox/tvwebbrowser/browser/adblock/AppEngineAdBlockerTest.kt'
if 'popupsAreBlockedByPopupFiltersAndThoseOfAdSites' not in ad_adapter_test.read_text():
    raise SystemExit('Upstream AppEngineAdBlockerTest changed')
ad_app_text = (here/'BridgeRustAppEngineAdBlocker.kt').read_text()
ainterface = replace(ainterface, '    /**\n     * Whether to block a window (tab)', '''    fun shouldBlockWithMethod(url: Uri, type: String?, acceptHeader: String?, isMainFrame: Boolean,
                              documentUrl: Uri?, topUrl: Uri?, method: String): Boolean =
        shouldBlock(url, type, acceptHeader, isMainFrame, documentUrl, topUrl)

    /**
     * Whether to block a window (tab)''')
aw = replace(aw, 'blocker.shouldBlock(request.url, resourceType, accept, isMainFrame, page, page)',
    'blocker.shouldBlockWithMethod(request.url, resourceType, accept, isMainFrame, page, page, request.method)')
ad_bg = root/'app/gecko/src/main/assets/extensions/generic/background.js'
ad_bg_text = replace(ad_bg.read_text(), '                    type: details.type,',
    '                    type: details.type,\n                    method: details.method,')
ad_bg_delegate = root/'app/gecko/src/main/java/com/phlox/tvwebbrowser/webengine/gecko/delegates/AppWebExtensionBackgroundPortDelegate.kt'
ad_bg_delegate_text = replace(ad_bg_delegate.read_text(), '''        return blocker.shouldBlock(Uri.parse(url), type, null, type == "main_frame", document?.let(Uri::parse),
            top?.let(Uri::parse))''', '''        return blocker.shouldBlockWithMethod(Uri.parse(url), type, null, type == "main_frame", document?.let(Uri::parse),
            top?.let(Uri::parse), details.optString("method"))''')
ad_fetcher = ad_app.parent/'ListFetcher.kt'
ad_fetcher_text = replace(ad_fetcher.read_text(), 'connection.inputStream.use { input -> destination.outputStream().use { input.copyTo(it) } }', '''connection.inputStream.use { input ->
                destination.outputStream().use { out ->
                    val buffer = ByteArray(32768)
                    var total = 0L
                    while (true) {
                        val count = input.read(buffer)
                        if (count < 0) break
                        total += count
                        if (total > 16L * 1024 * 1024) throw IOException("filter_list_size_limit")
                        out.write(buffer, 0, count)
                    }
                }
            }''')
# Allow list options individually; no fictitious filter count until native parser exposes one.
s = replace(s, 'else -> context.resources.getQuantityString(R.plurals.settings_filter_count, list.filters, list.filters)',
    'else -> "Lista pobrana"')

# One-time migration of legacy selected sources, not a reset of later preferences.
rust_store = ad_app.parent/'FilterListsStore.kt'
rust_store_text = replace(rust_store.read_text(), '    var customUrl = ""', '''    var customUrl = ""
    private var rustProfile = 0''')
rust_store_text = replace(rust_store_text, '        customUrl = ""\n        val json', '        customUrl = ""\n        rustProfile = 0\n        val json')
rust_store_text = replace(rust_store_text, '            customUrl = json.optString("customUrl")', '            customUrl = json.optString("customUrl")\n            rustProfile = json.optInt("rustProfile")')
rust_store_text = replace(rust_store_text, '    fun save() {', '''    fun migrateRustProfile() {
        if (rustProfile >= 1) return
        // Extend enabled standard sources with corresponding uBO sources.
        // A user who deliberately disabled both standard sources retains that choice.
        if (FilterListCatalog.EASYLIST in enabled) {
            enabled += setOf("ubo-filters", "ubo-unbreak", "ubo-quick-fixes", "ubo-badware", "pol0-base", "peter-lowe")
        }
        if (FilterListCatalog.EASYPRIVACY in enabled) enabled += "ubo-privacy"
        // POL-0 already imports the unconditional supplement.
        if ("pol0-base" in enabled) enabled.remove("pol0-supplement")
        rustProfile = 1
        save()
    }

    fun save() {''')
rust_store_text = replace(rust_store_text, '.put("customUrl", customUrl).put("lists", lists)', '.put("customUrl", customUrl).put("lists", lists).put("rustProfile", rustProfile)')
# Old configs with an address were always enabled: preserve that on migration.
rust_store_text = replace(rust_store_text, '    var customUrl = ""',
    '    var customUrl = ""\n    var customEnabled = true')
rust_store_text = replace(rust_store_text, '        customUrl = ""\n        rustProfile = 0',
    '        customUrl = ""\n        customEnabled = true\n        rustProfile = 0')
rust_store_text = replace(rust_store_text, '            customUrl = json.optString("customUrl")',
    '            customUrl = json.optString("customUrl")\n            customEnabled = json.optBoolean("customEnabled", true)')
rust_store_text = replace(rust_store_text, '        if (customUrl.isNotEmpty()) sources +=',
    '        if (customEnabled && customUrl.isNotEmpty()) sources +=')
rust_store_text = replace(rust_store_text, '.put("customUrl", customUrl).put("lists", lists)',
    '.put("customUrl", customUrl).put("customEnabled", customEnabled).put("lists", lists)')


# Multiple custom subscriptions. Keep the original custom slot and cached ID as legacy-compatible first source.
rust_store_text = replace(rust_store_text, '    var customEnabled = true', '''    var customEnabled = true
    private val extraCustom = LinkedHashMap<String, BridgeCustomFilterSource>()
    fun allCustomSources(): List<BridgeCustomFilterSource> = buildList {
        if (customUrl.isNotBlank()) add(BridgeCustomFilterSource(FilterListCatalog.CUSTOM, customUrl, customEnabled))
        addAll(extraCustom.values)
    }
    fun replaceCustomSources(sources: List<BridgeCustomFilterSource>) {
        val legacy = sources.firstOrNull { it.id == FilterListCatalog.CUSTOM }
        customUrl = legacy?.url.orEmpty()
        customEnabled = legacy?.enabled ?: true
        extraCustom.clear()
        sources.filter { it.id != FilterListCatalog.CUSTOM }.forEach { extraCustom[it.id] = it }
    }''')
rust_store_text = replace(rust_store_text,
    '        if (customEnabled && customUrl.isNotEmpty()) sources += FilterListInfo(FilterListCatalog.CUSTOM, "", customUrl)',
    '        allCustomSources().filter { it.enabled }.forEach { sources += FilterListInfo(it.id, "", it.url) }')
rust_store_text = replace(rust_store_text, '        customEnabled = true\n        rustProfile = 0',
    '        customEnabled = true\n        extraCustom.clear()\n        rustProfile = 0')
rust_store_text = replace(rust_store_text, '            customEnabled = json.optBoolean("customEnabled", true)', '''            customEnabled = json.optBoolean("customEnabled", true)
            val customEntries = json.optJSONArray("customSources")
            if (customEntries != null) {
                val loaded = (0 until minOf(customEntries.length(),BridgeCustomFilterPolicy.MAX_LISTS)).mapNotNull { index ->
                    val item = customEntries.optJSONObject(index) ?: return@mapNotNull null
                    val id = item.optString("id")
                    val url = item.optString("url")
                    if (!BridgeCustomFilterPolicy.isCustom(id) || !BridgeCustomFilterPolicy.validUrl(url)) null
                    else BridgeCustomFilterSource(id,url,item.optBoolean("enabled", false))
                }
                if (loaded.map { it.id }.toSet().size == loaded.size && loaded.map { it.url }.toSet().size == loaded.size) replaceCustomSources(loaded)
            }''')
rust_store_text = replace(rust_store_text, '.put("customEnabled", customEnabled).put("lists", lists)',
    '.put("customEnabled", customEnabled).put("customSources", JSONArray(allCustomSources().map { JSONObject().put("id",it.id).put("url",it.url).put("enabled",it.enabled) })).put("lists", lists)')


# Scriptlets: native-generated code in renderer main world only; no new page bridge.
ainterface = replace(ainterface, '    fun shouldBlockWithMethod(', '''    fun bridgeCosmeticReady(): Boolean = true
    fun bridgeConsentOptOut(page: Uri): Boolean = false
    fun documentStartScriptlet(documentUrl: Uri): String = ""
    fun frameScriptlet(frameOrigin: Uri, topUrl: Uri): String = ""
    fun noteGeckoScriptletPayload(documentUrl: Uri) {}

    fun shouldBlockWithMethod(''')
aw = replace(aw, '    private val elementHiding = WebViewElementHiding(this) { requestPageUrl ?: currentOriginalUrl }',
    '    private val elementHiding = WebViewElementHiding(this) { requestPageUrl ?: currentOriginalUrl }\n    private val bridgeScriptlets = BridgeWebViewScriptlets(this, profile == null) { requestPageUrl ?: currentOriginalUrl }')
aw = replace(aw, '    override fun loadUrl(url: String) {\n        when {', '''    fun bridgePrepareRestoredPage(url: String) {
        val restored = Uri.parse(url)
        if (restored.scheme in setOf("http", "https") && !restored.host.isNullOrEmpty()) {
            requestPageUrl = restored
            bridgeScriptlets.prepare(url)
        } else bridgeScriptlets.clear()
    }

    override fun reload() {
        bridgeScriptlets.prepare(url)
        super.reload()
    }

    override fun goBack() {
        val history = copyBackForwardList()
        bridgeScriptlets.prepare(if (history.currentIndex > 0) history.getItemAtIndex(history.currentIndex - 1)?.url else null)
        super.goBack()
    }

    override fun goForward() {
        val history = copyBackForwardList()
        bridgeScriptlets.prepare(if (history.currentIndex + 1 < history.size) history.getItemAtIndex(history.currentIndex + 1)?.url else null)
        super.goForward()
    }

    override fun loadUrl(url: String) {
        bridgeScriptlets.prepare(url)
        when {''')
aw = replace(aw, '                return false\n            }\n\n            override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {',
    '                if (request.isForMainFrame) bridgeScriptlets.prepare(url)\n                return false\n            }\n\n            override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {')
aw = replace(aw, '                elementHiding.onPageFinished()\n                pageZoom.onPageFinished()',
    '                elementHiding.onPageFinished()\n                bridgeScriptlets.clear()\n                pageZoom.onPageFinished()')
ad_bg_text = (here/'BridgeGeckoScriptlets.js').read_text() + '\n' + ad_bg_text
ad_bg_text = replace(ad_bg_text, 'tvBroPort.onMessage.addListener(response => {', 'tvBroPort.onMessage.addListener(async response => {')
ad_bg_text = replace(ad_bg_text, '        checkPages = !!response.checkPages;', '        bridgeScriptlets.clear();\n        checkPages = !!response.checkPages;')
ad_bg_text = replace(ad_bg_text, '    request.resolve({ cancel: response.data.block });',
    '    if (!response.data.block && response.data.scriptlet) await bridgeScriptlets.prepare(request,response.data.scriptlet,id);\n    request.resolve({ cancel: response.data.block });')
ad_bg_text = replace(ad_bg_text, '                url: details.url });',
    '                url: details.url, type:details.type, incognito:details.incognito === true });')
ad_bg_text = replace(ad_bg_text, '                    method: details.method,', '                    method: details.method,\n                    incognito: details.incognito === true,')
ad_bg_text += '\nfor(const event of [browser.webRequest.onCompleted,browser.webRequest.onErrorOccurred,browser.webRequest.onBeforeRedirect]) event.addListener(details=>bridgeScriptlets.remove(String(details.requestId)),{urls:["<all_urls>"]});\ntvBroPort.onDisconnect.addListener(()=>bridgeScriptlets.clear());\n'
ad_bg_delegate_text = replace(ad_bg_delegate_text, '            val data = JSONObject().put("requestId", requestId).put("block", block)', '''            val data = JSONObject().put("requestId", requestId).put("block", block)
            if (!block && details.optString("type") == "main_frame" && !details.optBoolean("incognito")) {
                val code = runCatching { WebEngineFactory.adBlocker?.documentStartScriptlet(Uri.parse(details.optString("url"))).orEmpty() }.getOrDefault("")
                if (code.isNotBlank()) {
                    data.put("scriptlet", code)
                    runCatching { WebEngineFactory.adBlocker?.noteGeckoScriptletPayload(Uri.parse(details.optString("url"))) }
                }
            }''')

# Removeparam: Gecko native redirect, Chromium explicit app-owned GET loads only.
ainterface = replace(ainterface, '    fun documentStartScriptlet(documentUrl: Uri): String = ""', '''    fun cleanTrackingUrl(url: Uri, type: String, method: String, documentUrl: Uri?, topUrl: Uri?): String? = null
    fun documentStartScriptlet(documentUrl: Uri): String = ""''')
aw = replace(aw, '    override fun loadUrl(url: String) {\n        bridgeScriptlets.prepare(url)', '''    override fun loadUrl(url: String) {
        val cleaned = if (profile == null && popupOpener == null && WebEngineFactory.siteFilter?.active != true)
            runCatching { WebEngineFactory.adBlocker?.cleanTrackingUrl(Uri.parse(url),"document","GET",null,null) }.getOrNull()
            else null
        loadBridgeUrl(cleaned ?: url)
    }

    private fun loadBridgeUrl(url: String) {
        bridgeScriptlets.prepare(url)''')
ad_bg_delegate_text = replace(ad_bg_delegate_text, '        var block = false\n        try {', '        var block = false\n        var evaluated = false\n        try {')
ad_bg_delegate_text = replace(ad_bg_delegate_text, '            block = isBlockedSite(details) || isAd(details)', '            block = isBlockedSite(details) || isAd(details)\n            evaluated = true')
ad_bg_delegate_text = replace(ad_bg_delegate_text, '            if (!block && details.optString("type") == "main_frame" && !details.optBoolean("incognito")) {', '''            val rewrite = if (evaluated && !block && !details.optBoolean("incognito") &&
                WebEngineFactory.siteFilter?.active != true) runCatching {
                    val type = details.optString("type")
                    val document = details.optString("documentUrl").ifEmpty { details.optString("originUrl") }.ifEmpty { null }?.let(Uri::parse)
                    val top = details.optString("topUrl").ifEmpty { null }?.let(Uri::parse) ?: document
                    WebEngineFactory.adBlocker?.cleanTrackingUrl(Uri.parse(details.optString("url")),type,details.optString("method"),document,top)
                }.getOrNull() else null
            if (rewrite != null) data.put("rewrite",rewrite)
            if (rewrite == null && !block && details.optString("type") == "main_frame" && !details.optBoolean("incognito")) {''')
ad_bg_text = replace(ad_bg_text, '    if (!response.data.block && response.data.scriptlet) await bridgeScriptlets.prepare(request,response.data.scriptlet,id);', '''    if (!response.data.block && !request.incognito && typeof response.data.rewrite === 'string' &&
        response.data.rewrite.length < request.url.length) {
        bridgeScriptlets.remove(id);
        request.resolve({redirectUrl:response.data.rewrite});
        return;
    }
    if (!response.data.block && response.data.scriptlet) await bridgeScriptlets.prepare(request,response.data.scriptlet,id);''')

# Inert replacement resources: direct local WebView response, Gecko data redirect.
ainterface = replace(ainterface, '    fun cleanTrackingUrl(', '''    fun replacementResource(url: Uri, type: String, method: String, documentUrl: Uri?, topUrl: Uri?): String? = null
    fun cleanTrackingUrl(''')
aw = replace(aw, '                val ad = blocker.shouldBlockWithMethod(request.url, resourceType, accept, isMainFrame, page, page, request.method)', '''                val ad = blocker.shouldBlockWithMethod(request.url, resourceType, accept, isMainFrame, page, page, request.method)
                if (ad && !isMainFrame && profile == null && resourceType != null &&
                    siteFilter?.active != true && headers.keys.none { it.equals("Range",ignoreCase=true) }) {
                    val replacement = runCatching {
                        blocker.replacementResource(request.url,resourceType,request.method,page,page)
                    }.getOrNull()
                    if (replacement != null) {
                        val response = runCatching {
                            val mime = replacement.substringAfter("data:").substringBefore(";base64,")
                            val bytes = android.util.Base64.decode(replacement.substringAfter(";base64,"),android.util.Base64.DEFAULT)
                            WebResourceResponse(mime,"UTF-8",java.io.ByteArrayInputStream(bytes))
                        }.getOrNull()
                        if (response != null) return response
                    }
                }''')
ad_bg_delegate_text = replace(ad_bg_delegate_text, '            if (rewrite != null) data.put("rewrite",rewrite)', '''            if (rewrite != null) data.put("rewrite",rewrite)
            if (evaluated && block && !details.optBoolean("incognito") && WebEngineFactory.siteFilter?.active != true) {
                val substitute = runCatching {
                    val document=details.optString("documentUrl").ifEmpty { details.optString("originUrl") }.ifEmpty { null }?.let(Uri::parse)
                    val top=details.optString("topUrl").ifEmpty { null }?.let(Uri::parse) ?: document
                    WebEngineFactory.adBlocker?.replacementResource(Uri.parse(details.optString("url")),
                        details.optString("type"),details.optString("method"),document,top)
                }.getOrNull()
                if (substitute != null) data.put("replacement",substitute)
            }''')
ad_bg_text = replace(ad_bg_text, '    if (!response.data.block && !request.incognito && typeof response.data.rewrite', '''    if (response.data.block && !request.incognito && request.type !== 'main_frame' &&
        typeof response.data.replacement === 'string' && response.data.replacement.length <= 512 &&
        /^data:(application\/javascript|text\/css|application\/json|text\/plain);base64,[A-Za-z0-9+/=]+$/.test(response.data.replacement)) {
        request.resolve({redirectUrl:response.data.replacement});
        return;
    }
    if (!response.data.block && !request.incognito && typeof response.data.rewrite''')

# Add verified uBO core sources and independent optional annoyance lists.
rust_lists = [
    ('ubo-filters', 'uBlock — reklamy', 'https://raw.githubusercontent.com/uBlockOrigin/uAssets/master/filters/filters.txt'),
    ('ubo-privacy', 'uBlock — prywatność', 'https://raw.githubusercontent.com/uBlockOrigin/uAssets/master/filters/privacy.txt'),
    ('ubo-unbreak', 'uBlock — zgodność stron', 'https://raw.githubusercontent.com/uBlockOrigin/uAssets/master/filters/unbreak.txt'),
    ('ubo-quick-fixes', 'uBlock — szybkie poprawki', 'https://raw.githubusercontent.com/uBlockOrigin/uAssets/master/filters/quick-fixes.txt'),
    ('ubo-badware', 'uBlock — szkodliwe strony', 'https://raw.githubusercontent.com/uBlockOrigin/uAssets/master/filters/badware.txt'),
    ('peter-lowe', 'Peter Lowe — reklamy i śledzenie', 'https://pgl.yoyo.org/adservers/serverlist.php?hostformat=hosts&showintro=1&mimetype=plaintext'),
    ('ubo-cookies', 'uBlock — komunikaty cookies', 'https://raw.githubusercontent.com/uBlockOrigin/uAssets/master/filters/annoyances-cookies.txt'),
    ('ubo-annoyances', 'uBlock — uciążliwe elementy', 'https://raw.githubusercontent.com/uBlockOrigin/uAssets/master/filters/annoyances.txt'),
    ('easylist-cookies', 'EasyList — komunikaty cookies', 'https://ublockorigin.github.io/uAssets/thirdparties/easylist-cookies.txt'),
    ('easylist-newsletters', 'EasyList — newslettery', 'https://ublockorigin.github.io/uAssets/thirdparties/easylist-newsletters.txt'),
    ('easylist-notifications', 'EasyList — powiadomienia', 'https://ublockorigin.github.io/uAssets/thirdparties/easylist-notifications.txt'),
    ('easylist-social', 'EasyList — elementy społecznościowe', 'https://ublockorigin.github.io/uAssets/thirdparties/easylist-social.txt'),
    ('easylist-annoyances', 'EasyList — pozostałe nakładki', 'https://ublockorigin.github.io/uAssets/thirdparties/easylist-annoyances.txt'),
    ('adguard-cookies', 'AdGuard — komunikaty cookies', 'https://filters.adtidy.org/extension/ublock/filters/18.txt'),
    ('adguard-overlays', 'AdGuard — nakładki i elementy pływające', 'https://filters.adtidy.org/extension/ublock/filters/19.txt'),
]
rust_rows = '\n'.join('        FilterListInfo("%s", "%s", "%s"),' % row for row in rust_lists)
ad_catalog_text = replace(ad_catalog_text, '        FilterListInfo(EASYPRIVACY, "EasyPrivacy", "https://easylist.to/easylist/easyprivacy.txt"),',
    '        FilterListInfo(EASYPRIVACY, "EasyPrivacy", "https://easylist.to/easylist/easyprivacy.txt"),\n' + rust_rows)

# Private PL/EN browser: keep the Polish regional list and all general sources.
# Existing enabled choices among retained sources are preserved.
ad_catalog_text = replace(ad_catalog_text, '    )\n\n    val regional:', '    ).filter { !it.isRegional || it.id == "easylistpolish" }\n\n    val regional:')
ad_catalog_text = replace(ad_catalog_text,
    'setOfNotNull(EASYLIST, EASYPRIVACY, regional.firstOrNull { language in it.languages }?.id)',
    'recommended()')
ad_catalog_text = replace(ad_catalog_text, '    fun defaults(language: String): Set<String> =',
    '''    fun recommended(): Set<String> = setOf("easylist", "easyprivacy", "ubo-filters", "ubo-privacy", "ubo-unbreak", "ubo-quick-fixes", "ubo-badware", "peter-lowe", "ubo-cookies", "ubo-annoyances", "easylist-cookies", "easylist-newsletters", "easylist-notifications", "easylist-social", "easylist-annoyances", "pol0-base", "easylistpolish")

    fun defaults(language: String): Set<String> =''')
# Remove obsolete regional IDs from stored selections, without enabling new choices
# or clearing a custom source. The recommended button is an explicit user action.
rust_store_text = replace(rust_store_text, '        if (rustProfile >= 1) return', '''        val retained = enabled.filter { FilterListCatalog.find(it) != null }.toSet()
        if (retained != enabled) {
            enabled.retainAll(retained)
            save()
        }
        if (rustProfile >= 1) return''')

# Public builds are deliberately unpaired. A local saved configuration survives
# an Android update with the same application ID and private signing certificate.
# Do not accept secrets in a public build, even accidentally.
if os.environ.get('TV_BRIDGE_DEVICE_TOKEN') or os.environ.get('TV_BRIDGE_RELEASE_ENDPOINT'):
    raise SystemExit('Public build must not receive a private device configuration')
token = ''
endpoint = ''
legacy_endpoint = ''
# P0 telemetry is independent of VPN and the functional engine recovery path.
from foreground_overlay import select as select_foreground
foreground_flag = os.environ.get('TV_BRIDGE_FOREGROUND_DIAGNOSTICS', '1')
engine_source, a, wv = select_foreground(foreground_flag, (here/'BridgeEngineSelection.kt').read_text(), a, wv)
# Restore the upstream native video OSD and direct remote-control keys.
# Keep the existing user-customizable video theme; do not alter stream lists.
# Preserve the SOCKS shutdown assertion while allowing bounded kernel socket teardown.
socks_test = root/'app/src/test/java/com/phlox/tvwebbrowser/net/dns/LocalSocksRelayTest.kt'
socks_test_text = replace(socks_test.read_text(), '        assertTrue(runCatching { Socket("127.0.0.1", port).close() }.isFailure)', '''        fun refused(): Boolean = try {
            Socket().use { it.connect(java.net.InetSocketAddress("127.0.0.1", port), 50) }
            false
        } catch (_: java.net.ConnectException) { true }
        val deadline = System.nanoTime() + 500_000_000L
        while (!refused() && System.nanoTime() < deadline) Thread.sleep(5)
        repeat(3) {
            assertTrue("Relay port still accepts connections after stop", refused())
            Thread.sleep(5)
        }''')
# Read-only local files in TV Bridge's downloads surface; never import them into Room history.
ts = replace(ts, '    private val downloadsModel = ActiveModelsRepository.get(DownloadsModel::class, activity)', '''    private val downloadsModel = ActiveModelsRepository.get(DownloadsModel::class, activity)
    private val bridgeExternal = BridgeExternalDownloads(activity, downloadsModel.downloads, downloadsModel.readyHistory)''')
ts = replace(ts, '        override val downloads get() = downloadsModel.downloads\n        override val downloadCommands get() = host.downloadCommands', '''        override val downloads get() = BridgeExternalDownloads.mergedRows(downloadsModel.downloads, bridgeExternal.rows)
        override val downloadCommands = object : DownloadsNavigator.Commands by host.downloadCommands {
            override fun onScreenShown(shown: Boolean) {
                host.downloadCommands.onScreenShown(shown)
                bridgeExternal.shown(shown)
            }
            override fun onRowsShown(items: List<com.phlox.tvwebbrowser.browser.DownloadItem>) {
                bridgeExternal.rendered(items)
            }
        }''')
ts = replace(ts, '    override fun performAction(action: BrowserAction, origin: ActionOrigin): Boolean {', '''    override fun performAction(action: BrowserAction, origin: ActionOrigin): Boolean {
        if (action == BrowserAction.REFRESH_PAGE && (vb.vDownloadsPanel.isOpen || vb.vDownloadsScreen.isOpen)) {
            bridgeExternal.refresh(explicit = true)
            return true
        }''')
ts = replace(ts, '        lifecycleScope.launch { downloadsModel.events.collect(::onDownloadEvent) }', '''        lifecycleScope.launch { downloadsModel.events.collect(::onDownloadEvent) }
        lifecycleScope.launch { bridgeExternal.unread.collect(vb.vActionBar::setNewDownloadReady) }''')
downloads_model = root/'app/src/main/java/com/phlox/tvwebbrowser/browser/DownloadsModel.kt'
downloads_model_text = replace(downloads_model.read_text(), '    val downloads: StateFlow<List<DownloadItem>> = _downloads.asStateFlow()', '''    val downloads: StateFlow<List<DownloadItem>> = _downloads.asStateFlow()
    private val _readyHistory = MutableStateFlow<List<DownloadItem>?>(null)
    val readyHistory: StateFlow<List<DownloadItem>?> = _readyHistory.asStateFlow()''')
downloads_model_text = replace(downloads_model_text, '                _downloads.value = items', '''                _downloads.value = items
                _readyHistory.value = items''')
action_bar = pkg/'view/ActionBar.kt'
action_bar_text = replace(action_bar.read_text(), '    private var activeDownloads = 0', '''    private var activeDownloads = 0
    private var newDownloadReady = false

    fun setNewDownloadReady(value: Boolean) {
        if (newDownloadReady == value) return
        newDownloadReady = value
        showState()
    }''')
action_bar_text = replace(action_bar_text, '            showCount(it, activeDownloads)', '''            showCount(it, activeDownloads)
            applyDimmedIcon(it.button, newDownloadReady)''')
action_bar_text = replace(action_bar_text, 'buttons[BrowserAction.NAVIGATE_BACK]?.button?.imageAlpha = if (canGoBack) OPAQUE else DIMMED', 'buttons[BrowserAction.NAVIGATE_BACK]?.button?.let { applyDimmedIcon(it, canGoBack) }')
action_bar_text = replace(action_bar_text, 'buttons[BrowserAction.NAVIGATE_FORWARD]?.button?.imageAlpha = if (canGoForward) OPAQUE else DIMMED', 'buttons[BrowserAction.NAVIGATE_FORWARD]?.button?.let { applyDimmedIcon(it, canGoForward) }')
action_bar_text = replace(action_bar_text, 'it.button.imageAlpha = if (pageVideoCount > 0) OPAQUE else DIMMED', 'applyDimmedIcon(it.button, pageVideoCount > 0)')
action_bar_text = replace(action_bar_text, '    private fun showState() {', '''    private fun applyDimmedIcon(button: android.widget.ImageButton, active: Boolean) {
        val custom = if (active) null else com.phlox.tvwebbrowser.activity.main.BridgeNativeColors.customDimmedIcon(context)
        if (custom == null) {
            button.clearColorFilter()
            button.imageAlpha = if (active) OPAQUE else DIMMED
        } else {
            button.setColorFilter(custom, android.graphics.PorterDuff.Mode.SRC_IN)
            button.imageAlpha = OPAQUE
        }
    }

    private fun showState() {''')
action_bar_text = replace(action_bar_text, '                context.getString(R.string.downloads)\n            }\n        }', '''                context.getString(R.string.downloads)
            }
            if (newDownloadReady) it.button.contentDescription = "${it.button.contentDescription} • ${context.getString(R.string.download_complete)}"
        }''')
# Full native color profiles, deliberately independent of page/web engine settings.
a = replace(a, '        super.onCreate(savedInstanceState)', '''        super.onCreate(savedInstanceState)
        val bridgeColors = BridgeColorProfiles(config.prefs).state().working
        if (bridgeColors.isNotEmpty() && BridgeNativeColors.available() && !BridgeNativeColors.apply(this, bridgeColors)) {
            android.widget.Toast.makeText(this, R.string.bridge_colors_loader_failed, android.widget.Toast.LENGTH_LONG).show()
        } else if (bridgeColors.isEmpty()) BridgeNativeColors.apply(this, bridgeColors)''')
s = replace(s, '        APPEARANCE(R.string.settings_appearance, R.drawable.ic_appearance),', '''        APPEARANCE(R.string.settings_appearance, R.drawable.ic_appearance),
        COLORS(R.string.bridge_colors_title, R.drawable.ic_bridge_palette),''')
s = replace(s, '    enum class Key {\n', '''    enum class Key {
        BRIDGE_COLOR_ROLE, BRIDGE_COLOR_PROFILES, BRIDGE_COLOR_RESET,\n''')
s = replace(s, '        val webEngineDebug: Boolean\n    )', '''        val webEngineDebug: Boolean,
        val bridgeColorFingerprint: String = ""
    )''')
s = replace(s, '        var theme: Config.Theme\n', '''        var theme: Config.Theme
        val bridgeColorsAvailable: Boolean get() = false
        val bridgeColorFingerprint: String get() = ""
        val bridgeColorProfileName: String? get() = null
        fun bridgeColorValue(role: String): String? = null
''')
s = replace(s, '        fun restart()\n        /** Lets the user choose a PIN', '''        fun restart()
        fun editBridgeColor(role: String, onDone: () -> Unit) {}
        fun manageBridgeColorProfiles(onDone: () -> Unit) {}
        fun resetBridgeColors(onDone: () -> Unit) {}
        /** Lets the user choose a PIN''')
s = replace(s, '        fun restart()\n        fun choosePin', '''        fun restart()
        fun editBridgeColor(role: String, onDone: () -> Unit) {}
        fun manageBridgeColorProfiles(onDone: () -> Unit) {}
        fun resetBridgeColors(onDone: () -> Unit) {}
        fun choosePin''')
s = replace(s, '                Key.BAR_LAYOUT -> host.editBarLayout()', '''                Key.BAR_LAYOUT -> host.editBarLayout()
                Key.BRIDGE_COLOR_ROLE -> if (store.bridgeColorsAvailable && row is Row.Action) row.item?.let { host.editBridgeColor(it) { render() } }
                Key.BRIDGE_COLOR_PROFILES -> if (store.bridgeColorsAvailable) host.manageBridgeColorProfiles { render() }
                Key.BRIDGE_COLOR_RESET -> if (store.bridgeColorsAvailable) host.resetBridgeColors { render() }''')
s = replace(s, '        return store.interfaceMode != startup.interfaceMode || store.theme != startup.theme ||', '''        return store.interfaceMode != startup.interfaceMode || store.theme != startup.theme ||
                store.bridgeColorFingerprint != startup.bridgeColorFingerprint ||''')
s = replace(s, '        Category.REMOTE -> string(R.string.settings_summary_remote)', '''        Category.COLORS -> store.bridgeColorProfileName ?: string(R.string.bridge_colors_summary)
        Category.REMOTE -> string(R.string.settings_summary_remote)''')
s = replace(s, '        Category.APPEARANCE -> appearanceSections()', '''        Category.APPEARANCE -> appearanceSections()
        Category.COLORS -> bridgeColorSections()''')
s = replace(s, '    private fun appearanceSections(): List<Section> {', '''    private fun bridgeColorSections(): List<Section> {
        if (!store.bridgeColorsAvailable) return listOf(Section(null, listOf(
            Row.Info(Key.BRIDGE_COLOR_PROFILES, string(R.string.bridge_colors_title), string(R.string.bridge_colors_unsupported)))))
        val profiles = Section(null, listOf(
            Row.Action(Key.BRIDGE_COLOR_PROFILES, string(R.string.bridge_colors_profiles),
                store.bridgeColorProfileName ?: string(R.string.bridge_colors_profile_summary), string(R.string.bridge_colors_edit)),
            Row.Action(Key.BRIDGE_COLOR_RESET, string(R.string.bridge_colors_reset_all),
                string(R.string.bridge_colors_restart), string(R.string.bridge_colors_edit))))
        return listOf(profiles) + BridgeColorRole.Group.entries.map { group ->
            Section(string(group.label), BridgeColorRole.entries.filter { it.group == group }.map { role ->
                Row.Action(Key.BRIDGE_COLOR_ROLE, string(role.label),
                    store.bridgeColorValue(role.name) ?: string(R.string.bridge_colors_default),
                    string(R.string.bridge_colors_edit), role.name)
            })
        }
    }

    private fun appearanceSections(): List<Section> {''')
app_settings = pkg/'AppSettings.kt'
app_settings_text = replace(app_settings.read_text(), '            config.interfaceMode, config.theme.value, config.webviewUseAlgorithmicDarkeningWithDarkUiMode, config.webEngineDebug)', '''            config.interfaceMode, config.theme.value, config.webviewUseAlgorithmicDarkeningWithDarkUiMode, config.webEngineDebug,
            BridgeColorProfiles(config.prefs).state().fingerprint)''')
app_settings_text = replace(app_settings_text, '    override val supportsDarkening: Boolean', '''    override val bridgeColorsAvailable: Boolean get() = BridgeNativeColors.available()
    override val bridgeColorFingerprint: String get() = BridgeColorProfiles(config.prefs).state().fingerprint
    override val bridgeColorProfileName: String? get() = BridgeColorProfiles(config.prefs).state().name
    override fun bridgeColorValue(role: String): String? =
        BridgeColorRole.entries.firstOrNull { it.name == role }?.let { BridgeColorProfiles(config.prefs).state().working[it] }
            ?.let { BridgeColorProfiles.hex(it) }
    override val supportsDarkening: Boolean''')
app_settings_text = replace(app_settings_text, '    override fun choosePin(onChosen: (String?) -> Unit) = PinDialog.choose(activity, onChosen)', '''    override fun editBridgeColor(role: String, onDone: () -> Unit) =
        BridgeColorsDialog.edit(activity, AppContext.provideConfig().prefs, role, onDone)
    override fun manageBridgeColorProfiles(onDone: () -> Unit) =
        BridgeColorsDialog.profiles(activity, AppContext.provideConfig().prefs, onDone)
    override fun resetBridgeColors(onDone: () -> Unit) =
        BridgeColorsDialog.reset(activity, AppContext.provideConfig().prefs, onDone)
    override fun choosePin(onChosen: (String?) -> Unit) = PinDialog.choose(activity, onChosen)''')
settings_screen = pkg/'view/SettingsScreenView.kt'
phone_settings = pkg/'view/PhoneSettingsView.kt'
def bridge_color_callbacks(text):
    return replace(text, '        override fun restart() = callback.restart()', '''        override fun editBridgeColor(role: String, onDone: () -> Unit) = callback.editBridgeColor(role, onDone)
        override fun manageBridgeColorProfiles(onDone: () -> Unit) = callback.manageBridgeColorProfiles(onDone)
        override fun resetBridgeColors(onDone: () -> Unit) = callback.resetBridgeColors(onDone)
        override fun restart() = callback.restart()''')
settings_screen_text = bridge_color_callbacks(settings_screen.read_text())
settings_screen_text = replace(settings_screen_text, '            row.findViewById<TextView>(R.id.tvTitle).setText(category.title)', '''            row.findViewById<TextView>(R.id.tvTitle).setText(category.title)
            // Keep the color-recovery action; use the same tint, focus and background as every category.
            if (category == Category.COLORS) {
                row.contentDescription = context.getString(R.string.bridge_colors_recovery_hint)
                row.setOnLongClickListener { callback.resetBridgeColors { callback.restart() }; true }
            }''')
phone_settings_text = bridge_color_callbacks(phone_settings.read_text())
appearance_themes = root/'app/src/main/res/values/themes.xml'
appearance_themes_text = appearance_themes.read_text()
appearance_themes_text = replace(appearance_themes_text, '        <item name="tbColorDsAccent">@color/ds_accent</item>', '''        <item name="tbColorDsAccent">@color/ds_accent</item>
        <item name="bridgeTabCurrent">@color/ds_surface</item>
        <item name="bridgeTabFocused">@color/ds_surface_focused</item>
        <item name="bridgeAddressField">@color/ds_surface</item>
        <item name="bridgeAddressFocused">@color/ds_surface_focused</item>
        <item name="bridgeVideoColorDsBgPage">@color/ds_dark_bg_page</item>
        <item name="bridgeVideoColorDsBgChrome">@color/ds_dark_bg_chrome</item>
        <item name="bridgeVideoColorDsSurface">@color/ds_dark_surface</item>
        <item name="bridgeVideoColorDsSurfaceFocused">@color/ds_dark_surface_focused</item>
        <item name="bridgeVideoColorDsTab">@color/ds_dark_tab</item>
        <item name="bridgeVideoColorDsMenu">@color/ds_dark_menu</item>
        <item name="bridgeVideoColorDsControl">@color/ds_dark_control</item>
        <item name="bridgeVideoColorDsControlFocused">@color/ds_dark_control_focused</item>
        <item name="bridgeVideoColorDsControlSelected">@color/ds_dark_control_selected</item>
        <item name="bridgeVideoColorDsLine">@color/ds_dark_line</item>
        <item name="bridgeVideoColorDsLineStrong">@color/ds_dark_line_strong</item>
        <item name="bridgeVideoColorDsDivider">@color/ds_dark_divider</item>
        <item name="bridgeVideoColorDsInk">@color/ds_dark_ink</item>
        <item name="bridgeVideoColorDsInkFaint">@color/ds_dark_ink_faint</item>
        <item name="bridgeVideoColorDsIcon">@color/ds_dark_icon</item>''')
appearance_themes_text = replace(appearance_themes_text, '        <item name="tbColorDsBgPage">@color/ds_dark_bg_page</item>', '        <item name="tbColorDsBgPage">?attr/bridgeVideoColorDsBgPage</item>')
appearance_themes_text = replace(appearance_themes_text, '        <item name="tbColorDsBgChrome">@color/ds_dark_bg_chrome</item>', '        <item name="tbColorDsBgChrome">?attr/bridgeVideoColorDsBgChrome</item>')
appearance_themes_text = replace(appearance_themes_text, '        <item name="tbColorDsSurface">@color/ds_dark_surface</item>', '        <item name="tbColorDsSurface">?attr/bridgeVideoColorDsSurface</item>')
appearance_themes_text = replace(appearance_themes_text, '        <item name="tbColorDsSurfaceFocused">@color/ds_dark_surface_focused</item>', '        <item name="tbColorDsSurfaceFocused">?attr/bridgeVideoColorDsSurfaceFocused</item>')
appearance_themes_text = replace(appearance_themes_text, '        <item name="tbColorDsTab">@color/ds_dark_tab</item>', '        <item name="tbColorDsTab">?attr/bridgeVideoColorDsTab</item>')
appearance_themes_text = replace(appearance_themes_text, '        <item name="tbColorDsMenu">@color/ds_dark_menu</item>', '        <item name="tbColorDsMenu">?attr/bridgeVideoColorDsMenu</item>')
appearance_themes_text = replace(appearance_themes_text, '        <item name="tbColorDsControl">@color/ds_dark_control</item>', '        <item name="tbColorDsControl">?attr/bridgeVideoColorDsControl</item>')
appearance_themes_text = replace(appearance_themes_text, '        <item name="tbColorDsControlFocused">@color/ds_dark_control_focused</item>', '        <item name="tbColorDsControlFocused">?attr/bridgeVideoColorDsControlFocused</item>')
appearance_themes_text = replace(appearance_themes_text, '        <item name="tbColorDsControlSelected">@color/ds_dark_control_selected</item>', '        <item name="tbColorDsControlSelected">?attr/bridgeVideoColorDsControlSelected</item>')
appearance_themes_text = replace(appearance_themes_text, '        <item name="tbColorDsLine">@color/ds_dark_line</item>', '        <item name="tbColorDsLine">?attr/bridgeVideoColorDsLine</item>')
appearance_themes_text = replace(appearance_themes_text, '        <item name="tbColorDsLineStrong">@color/ds_dark_line_strong</item>', '        <item name="tbColorDsLineStrong">?attr/bridgeVideoColorDsLineStrong</item>')
appearance_themes_text = replace(appearance_themes_text, '        <item name="tbColorDsDivider">@color/ds_dark_divider</item>', '        <item name="tbColorDsDivider">?attr/bridgeVideoColorDsDivider</item>')
appearance_themes_text = replace(appearance_themes_text, '        <item name="tbColorDsInk">@color/ds_dark_ink</item>', '        <item name="tbColorDsInk">?attr/bridgeVideoColorDsInk</item>')
appearance_themes_text = replace(appearance_themes_text, '        <item name="tbColorDsInkFaint">@color/ds_dark_ink_faint</item>', '        <item name="tbColorDsInkFaint">?attr/bridgeVideoColorDsInkFaint</item>')
appearance_themes_text = replace(appearance_themes_text, '        <item name="tbColorDsIcon">@color/ds_dark_icon</item>', '        <item name="tbColorDsIcon">?attr/bridgeVideoColorDsIcon</item>')
# Address field fills are independent of individual toolbar buttons and panel surfaces.
address_field = root/'app/src/main/res/drawable/ds_address_field_bg.xml'
address_field_text = address_field.read_text()
assert address_field_text.count('?attr/tbColorDsSurface"') == 3
assert address_field_text.count('?attr/tbColorDsSurfaceFocused"') == 2
address_field_text = address_field_text.replace('?attr/tbColorDsSurface"', '?attr/bridgeAddressField"').replace('?attr/tbColorDsSurfaceFocused"', '?attr/bridgeAddressFocused"')
# Current/focused tab fills are independent of address-field and panel fills.
tab_background = root/'app/src/main/res/drawable/ds_tab_bg.xml'
tab_background_text = tab_background.read_text()
assert tab_background_text.count('?attr/tbColorDsSurface"') == 2
assert tab_background_text.count('?attr/tbColorDsSurfaceFocused"') == 2
tab_background_text = tab_background_text.replace('?attr/tbColorDsSurface"', '?attr/bridgeTabCurrent"').replace('?attr/tbColorDsSurfaceFocused"', '?attr/bridgeTabFocused"')
# Phone tab cards have the same current vs ordinary distinction, but no custom focus fill.
tab_card_background = root/'app/src/main/res/drawable/ds_tab_card_bg.xml'
tab_card_text = tab_card_background.read_text()
tab_card_text = replace(tab_card_text, '            <solid android:color="?attr/tbColorDsSurface" />\n            <stroke android:color="?attr/tbColorDsSelected"', '            <solid android:color="?attr/bridgeTabCurrent" />\n            <stroke android:color="?attr/tbColorDsSelected"')
# Warning/error glyphs keep their original semantic/default tint even when ordinary icons are customized.
semantic_drawables = []
for name in ('ic_warning.xml','ic_error.xml'):
    target = root/'app/src/main/res/drawable'/name
    semantic_drawables.append((target, replace(target.read_text(), 'android:tint="@color/icon_tint"', 'android:tint="@color/bridge_semantic_icon_tint"')))
downloads_nav = pkg/'DownloadsNavigator.kt'
downloads_nav_text = replace(downloads_nav.read_text(), '        fun onScreenShown(shown: Boolean) {}', '''        fun onScreenShown(shown: Boolean) {}
        fun onRowsShown(items: List<DownloadItem>) {}''')
downloads_nav_text = replace(downloads_nav_text, '        host.render(Screen(shown, filters, filter, freeSpace), focus)', '''        host.render(Screen(shown, filters, filter, freeSpace), focus)
        commands.onRowsShown(shown)''')
downloads_nav_text = replace(downloads_nav_text, '    fun actionsOf(item: DownloadItem): List<Action> {', '''    fun actionsOf(item: DownloadItem): List<Action> {
        if (BridgeExternalDownloads.external(item)) return buildList {
            add(if (isApk(item)) Action.INSTALL else Action.OPEN)
            if (deviceFiles) add(Action.SHARE)
            if (look == Look.PANEL) add(Action.SHOW_IN_ALL)
        }''')
downloads_nav_text = replace(downloads_nav_text, '    fun perform(item: DownloadItem, action: Action) {', '''    fun perform(item: DownloadItem, action: Action) {
        if (BridgeExternalDownloads.external(item) && action !in actionsOf(item)) return''')
downloads_nav_text = replace(downloads_nav_text, '        val finished = all.filter { !it.isActive }', '        val finished = all.filter { !it.isActive && !BridgeExternalDownloads.external(it) }')
downloads_nav_text = replace(downloads_nav_text, 'ClearAllRequest(finished.size, all.size - finished.size, filesSize)', 'ClearAllRequest(finished.size, all.count { it.isActive }, filesSize)')
device_downloads = pkg/'DeviceDownloads.kt'
device_downloads_text = replace(device_downloads.read_text(), '        DownloadFileActions.deleteFile(activity, item.toDownload())', '''        if (!BridgeExternalDownloads.external(item)) DownloadFileActions.deleteFile(activity, item.toDownload())''')
device_downloads_text = replace(device_downloads_text, '    override fun fileExists(item: DownloadItem): Boolean = DownloadFiles.exists(activity, item.filepath)', '''    override fun fileExists(item: DownloadItem): Boolean =
        BridgeExternalDownloads.safeExternalRow(item) && DownloadFiles.exists(activity, item.filepath)''')

action_bar_test = root/'app/src/test/java/com/phlox/tvwebbrowser/activity/main/view/ActionBarLayoutTest.kt'
action_bar_test_text = replace(action_bar_test.read_text(), '    fun stateSurvivesARebuild() {', '''    fun downloadsMirrorVideoIconDimmingWithoutDisablingTheButton() {
        bar.setLayout(BarLayout.DEFAULT) { true }
        val downloads = bar.buttonOf(BrowserAction.DOWNLOADS) as android.widget.ImageButton
        val videos = bar.buttonOf(BrowserAction.PAGE_VIDEOS) as android.widget.ImageButton
        val badge = (downloads.parent as ViewGroup).findViewById<View>(R.id.tvBadge)
        val badgeVisibility = badge.visibility
        val back = bar.buttonOf(BrowserAction.NAVIGATE_BACK) as android.widget.ImageButton
        val forward = bar.buttonOf(BrowserAction.NAVIGATE_FORWARD) as android.widget.ImageButton
        bar.setNavigationState(false, false, false)
        bar.setPageVideoCount(0)
        assertEquals(102, back.imageAlpha)
        assertEquals(102, forward.imageAlpha)
        assertTrue(back.isFocusable && forward.isFocusable)
        assertEquals(videos.imageAlpha, downloads.imageAlpha)
        assertEquals(102, downloads.imageAlpha)
        assertTrue(downloads.isClickable && downloads.isEnabled && downloads.isFocusable)
        bar.setPageVideoCount(1)
        bar.setNewDownloadReady(true)
        assertEquals(videos.imageAlpha, downloads.imageAlpha)
        assertEquals(255, downloads.imageAlpha)
        assertEquals(badgeVisibility, badge.visibility)
        bar.setNewDownloadReady(false)
        assertEquals(102, downloads.imageAlpha)
        assertTrue(downloads.isClickable && downloads.isEnabled && downloads.isFocusable)
        assertEquals(badgeVisibility, badge.visibility)
    }

    @Test
    fun stateSurvivesARebuild() {''')
downloads_nav_test = root/'app/src/test/java/com/phlox/tvwebbrowser/activity/main/DownloadsNavigatorTest.kt'
downloads_nav_test_text = replace(downloads_nav_test.read_text(), '    private fun navigator(look: Look, deviceFiles: Boolean = true) = DownloadsNavigator(context, downloads, commands, device,', '''    private fun navigator(look: Look, deviceFiles: Boolean = true,
                          source: kotlinx.coroutines.flow.Flow<List<DownloadItem>> = downloads) =
        DownloadsNavigator(context, source, commands, device,''')
downloads_nav_test_text = replace(downloads_nav_test_text, '    private fun shownIds() = screen.items.map { it.id }', '''    private fun shownIds() = screen.items.map { it.id }

    @Test
    fun externalFilesAreNeverDeletedByRowOrClearAll() {
        val external = item(-1, name = "received.apk", url = "sent:folder")
        downloads.value = listOf(item(2), external)
        val navigator = navigator(Look.SCREEN)
        navigator.start()
        assertTrue(Action.INSTALL in navigator.actionsOf(external))
        assertFalse(Action.DELETE_FILE in navigator.actionsOf(external))
        assertFalse(Action.REMOVE_FROM_LIST in navigator.actionsOf(external))
        navigator.perform(external, Action.DELETE_FILE)
        assertTrue(deletedFiles.isEmpty())
        clearAllAnswer = true
        navigator.clearAll()
        assertEquals(listOf(2L), deletedFiles)
        assertEquals(listOf(-1L), shownIds())
    }

    @Test
    fun newlyScannedDocumentAppearsInLatestFiveAndFullListWithoutLosingHistory() {
        val active = item(8, Download.Status.IN_PROGRESS)
        val paused = item(7, Download.Status.PAUSED)
        val history = listOf(active, paused) + (6L downTo 1L).map { item(it) }
        val incoming = item(-10, name = "received.apk", time = 9000L, url = "sent:folder")
        val duplicate = history.last().copy(id = -11L)
        downloads.value = BridgeExternalDownloads.merge(history, emptyList())
        val panel = navigator(Look.PANEL)
        panel.start()
        assertEquals(listOf(8L, 7L, 6L, 5L, 4L), shownIds())
        // Same live-flow update as when the scoped folder scan completes.
        downloads.value = BridgeExternalDownloads.merge(history, listOf(incoming, duplicate))
        assertEquals(listOf(8L, 7L, -10L, 6L, 5L), shownIds())
        panel.stop()
        val full = navigator(Look.SCREEN)
        full.start()
        assertEquals(listOf(8L, 7L, -10L, 6L, 5L, 4L, 3L, 2L, 1L), shownIds())
        full.stop()
    }

    @Test
    fun prewarmedListFocusesNewestAndLiveUpdatesNeverStealFocus() {
        downloads.value = listOf(item(2), item(1))
        val external = MutableStateFlow<List<DownloadItem>?>(null)
        val list = BridgeExternalDownloads.mergedRows(downloads, external)
        external.value = listOf(item(-1, name = "received.apk", time = 3000L))
        val panel = navigator(Look.PANEL, source = list)
        panel.start()
        assertEquals(listOf(-1L, 2L, 1L), shownIds())
        assertEquals(0, focus!!.index)
        assertNull(focus!!.key)
        focus = null
        external.value = listOf(item(-2, name = "another.apk", time = 4000L))
        assertEquals(listOf(-2L, 2L, 1L), shownIds())
        assertNull(focus)
        panel.stop()

        // An immediate cold entry doesn't consume the first focus on partial history.
        external.value = null
        val full = navigator(Look.SCREEN, source = list)
        full.start()
        assertNull(focus)
        external.value = emptyList()
        assertEquals(listOf(2L, 1L), shownIds())
        assertEquals(0, focus!!.index)
        full.stop()
    }''')

# The PL/EN catalog intentionally has one regional list. Test the real valid
# selection, None, and stored state instead of an impossible second index.
settings_nav_test = root/'app/src/test/java/com/phlox/tvwebbrowser/activity/main/SettingsNavigatorTest.kt'
settings_nav_test_text = replace(settings_nav_test.read_text(), '        override var theme = Config.Theme.SYSTEM', '''        override var theme = Config.Theme.SYSTEM
        override val bridgeColorsAvailable: Boolean = true
        override var bridgeColorFingerprint = ""''')
settings_nav_test_text = replace(settings_nav_test_text, '        override fun restart() { log += "restart" }', '''        override fun restart() { log += "restart" }
        override fun editBridgeColor(role: String, onDone: () -> Unit) { log += "color:$role"; onDone() }
        override fun manageBridgeColorProfiles(onDone: () -> Unit) { log += "profiles"; onDone() }
        override fun resetBridgeColors(onDone: () -> Unit) { log += "resetColors"; onDone() }''')
settings_nav_test_text = replace(settings_nav_test_text, '    fun restartIsOfferedWhileASettingDiffersFromTheStart() {', '''    fun nativeColorsCategoryRoutesEveryRoleAndTracksRestart() {
        val navigator = navigator(tvUi = true)
        navigator.show(Category.COLORS)
        val categories = screen.categories.map { it.category }
        assertEquals(Category.COLORS, categories[categories.indexOf(Category.APPEARANCE) + 1])
        val rows = screen.sections.flatMap { it.rows }.filterIsInstance<Row.Action>()
        val colorRows = rows.filter { it.key == Key.BRIDGE_COLOR_ROLE }
        assertEquals(BridgeColorRole.entries.map { it.name }.toSet(), colorRows.map { it.item }.toSet())
        colorRows.forEach { row -> navigator.act(row); assertEquals("color:${row.item}", log.last()) }
        navigator.act(rows.first { it.key == Key.BRIDGE_COLOR_PROFILES })
        assertEquals("profiles", log.last())
        navigator.act(rows.first { it.key == Key.BRIDGE_COLOR_RESET })
        assertEquals("resetColors", log.last())
        assertFalse(screen.restartPending)
        store.bridgeColorFingerprint = "ACCENT:#01020304"
        navigator.open(Category.APPEARANCE)
        assertTrue(screen.restartPending)
        store.bridgeColorFingerprint = ""
        navigator.open(Category.COLORS)
        assertFalse(screen.restartPending)
    }

    @Test
    fun restartIsOfferedWhileASettingDiffersFromTheStart() {''')
settings_nav_test_text = replace(settings_nav_test_text, '''        val regional = FilterListCatalog.regional
        assertEquals(0, row<Row.Choice>(Key.REGIONAL_LIST).selected)
        navigator.choose(Key.REGIONAL_LIST, 2)
        assertTrue(regional[1].id in store.enabledLists)
        assertEquals(2, row<Row.Choice>(Key.REGIONAL_LIST).selected)''', '''        val regional = FilterListCatalog.regional
        assertEquals(listOf("easylistpolish"), regional.map { it.id })
        assertEquals(2, row<Row.Choice>(Key.REGIONAL_LIST).options.size)
        assertEquals(0, row<Row.Choice>(Key.REGIONAL_LIST).selected)
        navigator.choose(Key.REGIONAL_LIST, 1)
        assertTrue("easylistpolish" in store.enabledLists)
        assertEquals(1, row<Row.Choice>(Key.REGIONAL_LIST).selected)''')
# Keep exact event equality: the source tab, page and request kind are now part
# of the production PopupBlocked contract; counting/blocking assertions remain.
browser_events_test = root/'app/src/test/java/com/phlox/tvwebbrowser/browser/BrowserControllerEventsTest.kt'
browser_events_test_text = replace(browser_events_test.read_text(),
    'assertEquals(listOf(BrowserUiEvent.PopupBlocked(false)), events)',
    'assertEquals(listOf(BrowserUiEvent.PopupBlocked(false, tab, "https://a.com/", false)), events)')
browser_events_test_text = replace(browser_events_test_text,
    'assertEquals(listOf<BrowserUiEvent>(BrowserUiEvent.PopupBlocked(true)), events)',
    'assertEquals(listOf<BrowserUiEvent>(BrowserUiEvent.PopupBlocked(true, tab, "https://a.com/", true)), events)')

branding_res = here/'branding/res'
branding_assets = tuple(sorted(p for p in branding_res.rglob('*') if p.is_file()))
if len(branding_assets) != 8:
    raise SystemExit('Missing original TV Bridge branding resources')

# Check the exact upstream source before reading private signing material.
if '--check' in sys.argv[2:]:
    print('Exact upstream overlay anchors verified; no files modified.')
    raise SystemExit(0)
for path,content in [(application,app),(catalog,catalog_text),(nav_delegate,nd),(url_router,ur),(history_logger,hl),(favicon_test,ft),(browser_controller,bc),(tab_policies,tp),(main,a),(manifest,b),(gradle,g),(settings,s),(common,w),(gecko,k),(delegate,d),(script,js),(webview_engine,wv),(webview_scripts,ws),(history_dao,hd),(history_repo,hr),(download_dao,dd),(download_repo,dr)]: path.write_text(content)
proguard.write_text(proguard_text)
for asset in branding_assets:
    target = root/'app/src/main/res'/asset.relative_to(branding_res)
    target.parent.mkdir(parents=True,exist_ok=True)
    target.write_bytes(asset.read_bytes())
(pkg/'BridgeDefaults.kt').write_text(
    'package com.phlox.tvwebbrowser.activity.main\n'
    'internal object BridgeDefaults {\n'
    f'    const val endpoint = "{endpoint}"\n'
    f'    const val legacyEndpoint = "{legacy_endpoint}"\n'
    f'    const val token = "{token}"\n'
    '}\n'
)
for path, value in [(ad_real_test, artest), (ad_catalog, ad_catalog_text), (ad_index, ai), (ad_interface, ainterface), (ad_wv_hiding, awh), (ad_hiding_js, ahjs), (ad_app, ad_app_text), (ad_resource, ar), (ad_resource_test, art), (ad_webview, aw), (ad_parser, ap), (ad_engine, ae), (ad_compiler, ac), (ad_parser_test, at), (ad_hiding_test, ah)]: path.write_text(value)
for path, content in [(rust_store,rust_store_text), (ad_service,(here/'BridgeRustAdBlockService.kt').read_text()), (ad_bg,ad_bg_text), (ad_bg_delegate,ad_bg_delegate_text), (ad_fetcher,ad_fetcher_text)]:
    path.write_text(content)
(ad_service_test).write_bytes((here/'BridgeRustAdBlockServiceTest.kt').read_bytes())
(ad_service_test.parent/'BridgeCustomFilterPolicyTest.kt').write_bytes((here/'BridgeCustomFilterPolicyTest.kt').read_bytes())
(ad_service_test.parent/'BridgeNativeFilterCommandsTest.kt').write_bytes((here/'BridgeNativeFilterCommandsTest.kt').read_bytes())
(ad_adapter_test).write_bytes((here/'BridgeRustAppEngineAdBlockerTest.kt').read_bytes())
(ad_webview.parent/'BridgeWebViewScriptlets.kt').write_bytes((here/'BridgeWebViewScriptlets.kt').read_bytes())
for name in ('BridgeRustNative.kt','BridgeRustAssets.kt','BridgeQueryRewrite.kt','BridgeCustomFilterSource.kt','BridgeNativeFilterCommands.kt'):
    (ad_app.parent/name).write_bytes((here/name).read_bytes())
(adbase/'BridgeProceduralText.kt').write_bytes((here/'BridgeProceduralText.kt').read_bytes())
browser_state.write_text(bridge_browser_state)
tv_shell.write_text(ts)
downloads_nav.write_text(downloads_nav_text)
downloads_model.write_text(downloads_model_text)
tab_background.write_text(tab_background_text)
tab_card_background.write_text(tab_card_text)
address_field.write_text(address_field_text)
action_bar.write_text(action_bar_text)
action_bar_test.write_text(action_bar_test_text)
app_settings.write_text(app_settings_text)
settings_screen.write_text(settings_screen_text)
phone_settings.write_text(phone_settings_text)
appearance_themes.write_text(appearance_themes_text)
for target, content in semantic_drawables: target.write_text(content)
downloads_nav_test.write_text(downloads_nav_test_text)
settings_nav_test.write_text(settings_nav_test_text)
browser_events_test.write_text(browser_events_test_text)
device_downloads.write_text(device_downloads_text)
(pkg/'BridgeExternalDownloads.kt').write_bytes((here/'BridgeExternalDownloads.kt').read_bytes())
for name in ('BridgeNativeColors.kt','BridgeColorsDialog.kt','BridgeColorHue.kt'):
    (pkg/name).write_bytes((here/name).read_bytes())
color_package = pkg/'colors'
color_package.mkdir(parents=True, exist_ok=True)
for name in ('ColorResourcesLoaderCreator.java','ColorResourcesTableCreator.java'):
    (color_package/name).write_bytes((here/name).read_bytes())
for name in ('ColorResourcesLoader-LICENSE.txt','ColorResourcesLoader-NOTICE.txt'):
    (root/'app/src/main/assets'/name).write_bytes((here/name).read_bytes())
# Ship original license texts and expose upstream sources in the existing About -> third-party notices.
import json
notices_dir = root/'app/src/main/assets/notices'
license_dir = notices_dir/'licenses'
license_dir.mkdir(parents=True, exist_ok=True)
for name in ('TV-Bro-LICENSE.md','uBlock-Origin-LICENSE.txt','Brave-adblock-rust-MPL-2.0.txt'):
    (license_dir/name).write_bytes((here.parent/'LICENSES'/name).read_bytes())
(license_dir/'TV-Bridge-GPL-3.0.txt').write_bytes((here.parent/'LICENSE').read_bytes())
(notices_dir/'tvbridge-public.json').write_text(json.dumps([
    {'id':'tvbridge-source','name':'TV Bridge','license':'GPL-3.0-or-later','licenseFile':'TV-Bridge-GPL-3.0.txt',
     'url':'https://github.com/worphworph/tv-bridge-public','note':'Corresponding source and build instructions; third-party notices retain their original terms.'},
    {'id':'tvbridge-tvbro','name':'TV Bro','license':'TV Bro license','licenseFile':'TV-Bro-LICENSE.md',
     'copyright':'Copyright (c) 2019, Fedir Tsapana','url':'https://github.com/truefedex/tv-bro/tree/c432d0453da605a25fc23dc3ba5c41f789b8100c',
     'note':'TV Bridge uses TV Bro source code.'},
    {'id':'tvbridge-ubo','name':'uBlock Origin','license':'GPL-3.0-or-later','licenseFile':'uBlock-Origin-LICENSE.txt',
     'copyright':'Copyright (C) 2019-present Raymond Hill','url':'https://github.com/gorhill/uBlock/tree/0bfe527faaf1a204d893c1431ee18e915055c173',
     'includes':'Selected 19 scriptlets and their required helpers.'},
    {'id':'tvbridge-brave','name':'Brave adblock-rust','license':'MPL-2.0','licenseFile':'Brave-adblock-rust-MPL-2.0.txt',
     'url':'https://crates.io/crates/adblock/0.13.7','includes':'Native ad-blocking engine, version 0.13.7.'}
], ensure_ascii=False, indent=2)+'\n', encoding='utf-8')

for variant, name in [('values','bridge_native_colors.xml'), ('values-pl','bridge_native_colors_pl.xml')]:
    target = root/'app/src/main/res'/variant/'bridge_native_colors.xml'
    target.parent.mkdir(parents=True, exist_ok=True)
    target.write_bytes((here/name).read_bytes())
socks_test.write_text(socks_test_text)
media_script.write_text(ms)
media_state.write_text(mstate)
media_frames.write_text(mframes)
cursor_renderer.write_text((here/'BridgeCursorRenderer.kt').read_text())
cursor_delegate = cursor_renderer.with_name('CursorDrawerDelegate.kt')
if 'class CursorDrawerDelegate(val context: Context, val surface: View, private val target: PointerTarget)' not in cursor_delegate.read_text():
    raise SystemExit('Unexpected upstream cursor delegate')
cursor_delegate.write_text((here/'BridgeSelectionCursor.kt').read_text())
page_videos.write_text(pv)
page_video_script.write_text(pvs)
(pkg/'BridgeVideoDrawer.kt').write_bytes((here/'BridgeVideoDrawer.kt').read_bytes())
(root/'app/src/main/res/drawable/ic_bridge_edge_chevron.xml').write_bytes((here/'ic_bridge_edge_chevron.xml').read_bytes())
(root/'app/src/main/res/drawable/ic_bridge_reader.xml').write_bytes((here/'ic_bridge_reader.xml').read_bytes())
(root/'app/src/main/res/drawable/ic_bridge_palette.xml').write_bytes((here/'ic_bridge_palette.xml').read_bytes())
(root/'app/src/main/res/drawable/ic_bridge_select_text.xml').write_bytes((here/'ic_bridge_select_text.xml').read_bytes())
(root/'app/src/main/res/drawable/ic_bridge_adblock.xml').write_text(replace((here/'ic_bridge_adblock.xml').read_text(), 'android:tint="@color/icon_tint"', 'android:tint="@color/bridge_semantic_icon_tint"'))
semantic_tint = root/'app/src/main/res/color/bridge_semantic_icon_tint.xml'
semantic_tint.parent.mkdir(parents=True, exist_ok=True)
semantic_tint.write_bytes((here/'bridge_semantic_icon_tint.xml').read_bytes())
(root/'app/src/main/res/drawable/ic_bridge_filter_lists.xml').write_bytes((here/'ic_bridge_filter_lists.xml').read_bytes())
browser_shell.write_text(bs)
for name in ('BridgeAdStats.kt','BridgeConsentPolicy.kt','BridgeUserFilters.kt','BridgeAdMeasure.kt','BridgeModulePolicy.kt','BridgeWebViewDocument.kt','BridgeSession.kt','BridgeFileService.kt','BridgeWake.kt','BridgeSetupActivity.kt','BridgeFiles.kt','BridgePage.kt','BridgeSessions.kt','BridgeSnippets.kt','BridgeTts.kt','BridgeChirp.kt','BridgeGeneratedPage.kt','BridgeTtsActivity.kt','BridgeVault.kt','BridgeVaultActivity.kt','BridgeSiteLeases.kt','BridgeVaultImport.kt','BridgeProtectedKey.kt','BridgeSafeObservation.kt'):
    (pkg/name).write_bytes((here/name).read_bytes())
(pkg/'BridgeEngineSelection.kt').write_text(engine_source)
# Adapter shim is only loaded by WebView; original document source stays shared.
bridge_asset = root/'app/src/main/assets/tvbridge/document.js'
bridge_asset.parent.mkdir(parents=True, exist_ok=True)
bridge_asset.write_text('(function () {\nif (window !== window.top || !/^https?:$/.test(location.protocol)) return;\n' +
    'const send = message => TVBridgeDocumentPort.postMessage(message);\n' +
    'const communicatePort = {onMessage:{addListener: callback => {TVBridgeDocumentPort.onmessage = event => {try {callback(JSON.parse(event.data));} catch (_) {}};}}};\n' +
    safe_observation.document((here/'BridgeDocument.js').read_text()) + '\n})();\n')
test_dir = root/'app/src/test/java/com/phlox/tvwebbrowser/activity/main'
test_dir.mkdir(parents=True, exist_ok=True)
(test_dir/'BridgeGeneratedAndChirpTest.kt').write_bytes((here/'BridgeGeneratedAndChirpTest.kt').read_bytes())
(test_dir/'BridgeExternalDownloadsTest.kt').write_bytes((here/'BridgeExternalDownloadsTest.kt').read_bytes())
(test_dir/'BridgeNativeColorsTest.kt').write_bytes((here/'BridgeNativeColorsTest.kt').read_bytes())
for name in ('BridgeColorHueTest.kt','BridgeColorHueDialogTest.kt'):
    (test_dir/name).write_bytes((here/name).read_bytes())
# Interactive preview tabs run in a fresh, permanently unprivileged Chromium WebView.
preview_common = root/'app/common/src/main/java/com/phlox/tvwebbrowser/BridgeGeneratedPreview.kt'
preview_common.write_bytes((here/'BridgeGeneratedPreview.kt').read_bytes())
preview_webview = ad_webview.read_text()
preview_webview = replace(preview_webview, 'val profile: String? = null) : WebView(context) {', 'val profile: String? = null, val isolatedGenerated: Boolean = false) : WebView(context) {')
preview_webview = replace(preview_webview, 'BridgeWebViewScriptlets(this, profile == null)', 'BridgeWebViewScriptlets(this, profile == null && !isolatedGenerated)')
preview_webview = replace(preview_webview, 'private val pageZoom = WebViewPageZoom(this)', 'private val pageZoom = WebViewPageZoom(this, !isolatedGenerated)')
preview_webview = replace(preview_webview, 'private val elementHiding = WebViewElementHiding(this) {', 'private val elementHiding = WebViewElementHiding(this, !isolatedGenerated) {')
preview_webview = replace(preview_webview, '{ callback.onPageVideosChanged(it) }, { callback.onMediaVideoChanged(it) })', '{ callback.onPageVideosChanged(it) }, { callback.onMediaVideoChanged(it) }, !isolatedGenerated)')
preview_webview = replace(preview_webview, '        setOnLongClickListener { v ->', '''        setOnLongClickListener { v ->
            if (isolatedGenerated) return@setOnLongClickListener true''')
preview_webview = replace(preview_webview, '        WebViewWidevine.install(this)', '        if (!isolatedGenerated) WebViewWidevine.install(this)')
preview_webview = replace(preview_webview, '        WebViewBlobDownloads.install(this)', '        if (!isolatedGenerated) WebViewBlobDownloads.install(this)')
for name, old, new in [
    ('WebViewElementHiding.kt', 'private val webView: WebView, private val topUrl:', 'private val webView: WebView, private val enableBridges: Boolean = true, private val topUrl:'),
    ('WebViewPageZoom.kt', 'internal class WebViewPageZoom(private val webView: WebView) {', 'internal class WebViewPageZoom(private val webView: WebView, private val enableBridges: Boolean = true) {'),
]:
    target = ad_webview.parent/name
    value = replace(target.read_text(), old, new)
    value = replace(value, '        webView.addJavascriptInterface(Bridge(), BRIDGE)', '        if (enableBridges) webView.addJavascriptInterface(Bridge(), BRIDGE)')
    value = replace(value, '        if (documentStart) WebViewCompat.addDocumentStartJavaScript', '        if (enableBridges && documentStart) WebViewCompat.addDocumentStartJavaScript')
    target.write_text(value)
preview_media = ad_webview.parent/'WebViewMediaControls.kt'
preview_media_text = replace(preview_media.read_text(), 'private val onMediaVideoChanged: (PageVideoMatch) -> Unit) {', 'private val onMediaVideoChanged: (PageVideoMatch) -> Unit, private val enableBridges: Boolean = true) {')
preview_media_text = replace(preview_media_text, '    init {\n        if (allFrames) {', '    init {\n        if (enableBridges && allFrames) {')
preview_media.write_text(preview_media_text)
preview_webview = replace(preview_webview, '        addJavascriptInterface(jsInterface, "TVBro")', '''        if (isolatedGenerated) {
            // No JavascriptInterface, document or frame port is installed for this view.
            // External resources are allowed only with a separately isolated
            // WebView profile. Old providers retain the embedded-only fallback.
            settings.blockNetworkLoads = profile == null
            settings.allowFileAccess = false
            settings.allowContentAccess = false
            settings.domStorageEnabled = false
            settings.allowFileAccessFromFileURLs = false
            settings.allowUniversalAccessFromFileURLs = false
            if (profile != null) {
                val cookies = WebViewProfiles.cookieManager(profile)
                cookies.setAcceptCookie(false)
                cookies.setAcceptThirdPartyCookies(this, false)
            }
            settings.setGeolocationEnabled(false)
            settings.javaScriptCanOpenWindowsAutomatically = false
            settings.setSupportMultipleWindows(false)
            setDownloadListener(null)
            webChromeClient_ = object : WebChromeClient() {
                override fun onProgressChanged(view: WebView, newProgress: Int) = callback.onProgressChanged(newProgress)
                override fun onReceivedTitle(view: WebView, title: String) = callback.onReceivedTitle(title)
                override fun onPermissionRequest(request: PermissionRequest) = request.deny()
                override fun onGeolocationPermissionsShowPrompt(origin: String, callback: GeolocationPermissions.Callback) =
                    callback.invoke(origin, false, false)
                override fun onJsAlert(view: WebView, url: String, message: String, result: JsResult): Boolean {
                    result.cancel(); return true
                }
                override fun onJsConfirm(view: WebView, url: String, message: String, result: JsResult): Boolean {
                    result.cancel(); return true
                }
                override fun onJsPrompt(view: WebView, url: String, message: String, defaultValue: String, result: JsPromptResult): Boolean {
                    result.cancel(); return true
                }
            }
            webChromeClient = webChromeClient_
            webViewClient = object : WebViewClient() {
                // The app alone loads a generated wrapper. No page-triggered navigation to network,
                // external apps, files or another privileged document is accepted.
                override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                    if (request.url.toString() == "about:srcdoc") return false
                    val url = request.url.toString()
                    val web = com.phlox.tvwebbrowser.BridgeGeneratedPreview.isWebUrl(url)
                    if (web && request.method == "GET" && request.hasGesture() && !request.isRedirect) {
                        // A genuine link/search gesture opens an independent ordinary tab;
                        // no URL is loaded in a privileged view by preview scripts.
                        uiHandler.post { callback.onOpenInNewTabRequested(url) }
                        return true
                    }
                    // An HTTP redirect following a form POST may finish only inside
                    // the opaque child of a separately profiled preview.
                    if (web && profile != null && !request.isForMainFrame && request.isRedirect) return false
                    return true
                }
                override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
                    val url = request.url.toString()
                    if (url == "about:srcdoc" || url == "about:blank" ||
                        com.phlox.tvwebbrowser.BridgeGeneratedPreview.isUrl(url) ||
                        (!request.isForMainFrame && (url.startsWith("data:") || url.startsWith("blob:")))) return null
                    // CSS/images/scripts/fonts/XHR and form POST in the child may
                    // use HTTP(S), with WebView's ordinary CSP/CORS/TLS enforcement.
                    // The real browser's profile, cookies and native APIs stay unavailable.
                    if (profile != null && !request.isForMainFrame &&
                        com.phlox.tvwebbrowser.BridgeGeneratedPreview.isWebUrl(url)) return null
                    return blockedResponse()
                }
                override fun onPageStarted(view: WebView, url: String, favicon: Bitmap?) {
                    if (com.phlox.tvwebbrowser.BridgeGeneratedPreview.isUrl(url)) {
                        currentOriginalUrl = Uri.parse(url)
                        requestPageUrl = currentOriginalUrl
                        callback.onPageStarted(url)
                    } else view.stopLoading()
                }
                override fun onPageFinished(view: WebView, url: String?) {
                    if (com.phlox.tvwebbrowser.BridgeGeneratedPreview.isUrl(url)) callback.onPageFinished(url)
                }
                @RequiresApi(Build.VERSION_CODES.O)
                override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
                    callback.onRenderProcessGone(detail.didCrash()); return true
                }
            }
        } else addJavascriptInterface(jsInterface, "TVBro")''')
preview_webview = replace(preview_webview, '                val url = request.url.toString()\n                //Ask a parent', '''                val url = request.url.toString()
                if (com.phlox.tvwebbrowser.BridgeGeneratedPreview.isUrl(url)) return true
                //Ask a parent''')
preview_webview = replace(preview_webview, '    override fun loadUrl(url: String) {', '''    override fun loadUrl(url: String) {
        if (isolatedGenerated) {
            if (com.phlox.tvwebbrowser.BridgeGeneratedPreview.isUrl(url)) super.loadUrl(url)
            return
        }
        if (com.phlox.tvwebbrowser.BridgeGeneratedPreview.isUrl(url)) return''')
preview_webview = replace(preview_webview, '    override fun restoreState(inState: Bundle): WebBackForwardList? {', '''    override fun restoreState(inState: Bundle): WebBackForwardList? {
        if (isolatedGenerated) return null''')
ad_webview.write_text(preview_webview)
preview_engine = webview_engine.read_text()
preview_engine = replace(preview_engine, '    private var webView: WebViewEx? = null', '''    private var isolatedGenerated = false
    private var webView: WebViewEx? = null''')
preview_engine = replace(preview_engine, '    override fun getCookies(url: String): String? = WebViewProfiles.cookieManager(profile).getCookie(url)', '''    override fun getCookies(url: String): String? =
        if (isolatedGenerated || com.phlox.tvwebbrowser.BridgeGeneratedPreview.isUrl(tab.url)) null
        else WebViewProfiles.cookieManager(profile).getCookie(url)''')
preview_engine = replace(preview_engine, '            val webView = WebViewEx(activityContext, webViewCallback, jsInterface, profile)', '''            isolatedGenerated = com.phlox.tvwebbrowser.BridgeGeneratedPreview.isUrl(tab.url)
            val webView = WebViewEx(activityContext, webViewCallback, jsInterface,
                if (isolatedGenerated) WebViewProfiles.generatedPreview() else profile, isolatedGenerated)''')
preview_engine = replace(preview_engine, '            WebViewVisitedLinks.onViewCreated(activityContext, profile)', '            if (!isolatedGenerated) WebViewVisitedLinks.onViewCreated(activityContext, profile)')
preview_engine = replace(preview_engine, '            if (!tab.incognito && !com.phlox.tvwebbrowser.AppContext.kidsProfile)\n                bridgeDocumentPort', '            if (!tab.incognito && !com.phlox.tvwebbrowser.AppContext.kidsProfile &&\n                (!isolatedGenerated || com.phlox.tvwebbrowser.activity.main.BridgeConfig.read(activityContext)?.browserAiControl == true))\n                bridgeDocumentPort')
preview_engine = replace(preview_engine, '    private fun applySiteView(url: String?): Boolean {', '''    private fun applySiteView(url: String?): Boolean {
        if (isolatedGenerated) return false''')
preview_engine = replace(preview_engine, '    override fun onLongPress(x: Int, y: Int) {', '''    override fun onLongPress(x: Int, y: Int) {
        if (isolatedGenerated) return''')
preview_engine = replace(preview_engine, '    override fun loadUrl(url: String) {', '''    override fun loadUrl(url: String) {
        if (isolatedGenerated) {
            if (com.phlox.tvwebbrowser.BridgeGeneratedPreview.isUrl(url)) webView?.loadUrl(url)
            return
        }
        if (com.phlox.tvwebbrowser.BridgeGeneratedPreview.isUrl(url)) return''')
webview_engine.write_text(preview_engine)
preview_profiles = ad_webview.parent/'WebViewProfiles.kt'
preview_profiles_text = replace(preview_profiles.read_text(), '    const val INCOGNITO = "incognito"', '''    const val INCOGNITO = "incognito"
    private const val GENERATED_PREFIX = "bridge_generated_"
    private val generatedProfile by lazy { GENERATED_PREFIX + java.util.UUID.randomUUID().toString() }
    fun generatedPreview(): String? = if (isSupported) generatedProfile else null''')
preview_profiles_text = replace(preview_profiles_text, '            if ((name == INCOGNITO && !incognito) || (name == KIDS && !kidsData)) {', '''            if ((name == INCOGNITO && !incognito) || (name == KIDS && !kidsData) ||
                (name.startsWith(GENERATED_PREFIX) && name != generatedProfile)) {''')
preview_profiles.write_text(preview_profiles_text)
preview_controller = browser_controller.read_text()
preview_controller = replace(preview_controller, '        if (tab != null) {\n            tab.certificateErrorHost = null', '''        val resolvedPreview = HomePageUrl.resolve(url, config)
        if (tab != null && com.phlox.tvwebbrowser.BridgeGeneratedPreview.isUrl(tab.url) !=
            com.phlox.tvwebbrowser.BridgeGeneratedPreview.isUrl(resolvedPreview)) {
            // Cross the boundary only by constructing a new view with immutable permissions.
            openInNewTab(resolvedPreview, tabsStates.size, navigateImmediately = true)
            return
        }
        if (tab != null) {
            tab.certificateErrorHost = null''')
preview_controller = replace(preview_controller, '        val tab = BrowserTab(url = url, incognito = config.incognitoMode)', '''        val resolvedHome = HomePageUrl.resolve(url, config)
        val initialUrl = if (com.phlox.tvwebbrowser.BridgeGeneratedPreview.isUrl(resolvedHome)) resolvedHome else url
        val tab = BrowserTab(url = initialUrl, incognito = config.incognitoMode)''')
preview_controller = replace(preview_controller, '        if (navigateImmediately) {\n            navigate(url)', '''        if (navigateImmediately) {
            navigate(initialUrl)''')
preview_controller = replace(preview_controller, '        if (wv == null) {\n            wv = host.createTabView(newTab)', '''        if (wv == null) {
            val resolved = HomePageUrl.resolve(newTab.url, config)
            if (com.phlox.tvwebbrowser.BridgeGeneratedPreview.isUrl(resolved)) newTab.url = resolved
            wv = host.createTabView(newTab)''')
# Persist the explicitly saved custom Home as a private document alias, never its HTML.
preview_controller = replace(preview_controller, '        val snapshot = if (generated) tab.toEntity().copy(url = "about:blank", title = "Strona ChatGPT", thumbnailHash = null, wvStateFileName = null) else tab.toEntity()', '''        val snapshot = if (generated) tab.toEntity().copy(
            url = com.phlox.tvwebbrowser.BridgeGeneratedPreview.sessionUrl(tab.url, HomePageUrl.resolve(Config.HOME_URL_ALIAS, config), Config.HOME_URL_ALIAS),
            title = "Strona ChatGPT", thumbnailHash = null, wvStateFileName = null) else tab.toEntity()''')
preview_controller = replace(preview_controller, '        changeTab(tabsStates.firstOrNull { it.selected } ?: tabsStates[0])', '''        val start = tabsStates.firstOrNull { it.selected } ?: tabsStates[0]
        start.url = com.phlox.tvwebbrowser.BridgeGeneratedPreview.restoreLegacySessionUrl(
            start.url, start.title, HomePageUrl.resolve(Config.HOME_URL_ALIAS, config), Config.HOME_URL_ALIAS)
        changeTab(start)''')
browser_controller.write_text(preview_controller)
(test_dir/'BridgeGeneratedPreviewTest.kt').write_bytes((here/'BridgeGeneratedPreviewTest.kt').read_bytes())
(pkg/'BridgeGeneratedCommands.kt').write_bytes((here/'BridgeGeneratedCommands.kt').read_bytes())
(test_dir/'BridgeGeneratedCommandsTest.kt').write_bytes((here/'BridgeGeneratedCommandsTest.kt').read_bytes())
(test_dir/'BridgeSafeObservationTest.kt').write_bytes((here/'BridgeSafeObservationTest.kt').read_bytes())

# Insertion point: after the existing update48 interactive preview overlay and before Home settings.
# Execute this body in apply_patch.py; the parent integrates it with adaptive changes.
preview_webview = ad_webview.read_text()
preview_webview = replace(preview_webview,
    '    private val pageZoom = WebViewPageZoom(this, !isolatedGenerated)',
    '''    @Volatile private var generatedAsset: BridgeGeneratedAsset? = null
    val generatedLogicalUrl: String? get() = generatedAsset?.logicalUrl
    private val pageZoom = WebViewPageZoom(this, !isolatedGenerated)''')
preview_webview = replace(preview_webview,
    '            settings.blockNetworkLoads = profile == null',
    '''            settings.blockNetworkLoads = profile == null
            settings.mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW''')
preview_webview = replace(preview_webview,
    '                override fun onReceivedTitle(view: WebView, title: String) = callback.onReceivedTitle(title)',
    '''                override fun onReceivedTitle(view: WebView, title: String) {
                    generatedAsset?.let { if (it.isDocumentUrl(view.url)) callback.onReceivedTitle(it.document.title) }
                }''')
start = preview_webview.index('                // The app alone loads a generated wrapper.')
end = preview_webview.index('                @RequiresApi(Build.VERSION_CODES.O)', start)
preview_webview = preview_webview[:start] + '''                // Only the exact private document is permitted in this top-level view.
                override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                    val asset = generatedAsset ?: return true
                    val url = request.url.toString()
                    if (request.isForMainFrame && request.method == "GET" && asset.isDocumentUrl(url)) return false
                    if (request.isForMainFrame && !asset.isLocalOrigin(request.url) &&
                        com.phlox.tvwebbrowser.BridgeGeneratedPreview.isWebUrl(url) &&
                        request.method == "GET" && request.hasGesture() && !request.isRedirect) {
                        uiHandler.post { if (generatedAsset === asset) callback.onOpenInNewTabRequested(url) }
                    }
                    // No automatic external navigation, POST, file, content, intent or popup.
                    return true
                }
                override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
                    val asset = generatedAsset ?: return blockedResponse()
                    if (asset.isDocumentUrl(request.url.toString()))
                        return asset.intercept(request) ?: blockedResponse()
                    if (request.isForMainFrame || asset.isLocalOrigin(request.url)) return blockedResponse()
                    val url = request.url.toString()
                    if ((url.startsWith("data:") || url.startsWith("blob:")) &&
                        request.method == "GET") return null
                    if (profile != null && !request.isForMainFrame &&
                        com.phlox.tvwebbrowser.BridgeGeneratedPreview.isWebUrl(url)) return null
                    return blockedResponse()
                }
                override fun onPageStarted(view: WebView, url: String, favicon: Bitmap?) {
                    val asset = generatedAsset
                    if (asset != null && asset.isDocumentUrl(url)) {
                        currentOriginalUrl = Uri.parse(asset.logicalUrl)
                        requestPageUrl = currentOriginalUrl
                        callback.onPageStarted(asset.logicalUrl)
                        callback.onReceivedTitle(asset.document.title)
                    } else view.stopLoading()
                }
                override fun onPageFinished(view: WebView, url: String?) {
                    generatedAsset?.let { if (it.isDocumentUrl(url)) callback.onPageFinished(it.logicalUrl) }
                }
''' + preview_webview[end:]
preview_webview = replace(preview_webview,
    '            if (com.phlox.tvwebbrowser.BridgeGeneratedPreview.isUrl(url)) super.loadUrl(url)',
    '''            if (com.phlox.tvwebbrowser.BridgeGeneratedPreview.isUrl(url)) {
                val existing = generatedAsset
                val asset = if (existing?.logicalUrl == url) existing else
                    com.phlox.tvwebbrowser.BridgeGeneratedPreview.mainFrameDocument(url)?.let { BridgeGeneratedAsset(url, it) }
                if (asset != null) {
                    generatedAsset = asset
                    super.loadUrl(asset.url)
                }
            }''')
# Reject synthetic origins in ordinary WebViews as well, even if someone manually types a synthetic URL.
preview_webview = replace(preview_webview,
    '                if (com.phlox.tvwebbrowser.BridgeGeneratedPreview.isUrl(url)) return true',
    '''                if (com.phlox.tvwebbrowser.BridgeGeneratedPreview.isUrl(url) ||
                    request.url.host?.startsWith("tvbridge-generated-") == true &&
                        request.url.host?.endsWith(".invalid") == true) return true''')
ad_webview.write_text(preview_webview)
preview_engine = webview_engine.read_text()
preview_engine = replace(preview_engine, '        get() = webView?.url',
    '        get() = if (isolatedGenerated) webView?.generatedLogicalUrl ?: tab.url else webView?.url')
preview_engine = replace(preview_engine, '            val url = webView.url ?: tab.url',
    '            val url = if (isolatedGenerated) webView.generatedLogicalUrl ?: tab.url else webView.url ?: tab.url')
webview_engine.write_text(preview_engine)
(ad_webview.parent/'BridgeGeneratedAsset.kt').write_bytes((here/'BridgeGeneratedAsset.kt').read_bytes())

# Explicit native Save as Home / Restore default. Never callable from generated content.
home_page_url = browser_controller.parent/'HomePageUrl.kt'
home_page_url_text = replace(home_page_url.read_text(), '            Config.HomePageMode.HOME_PAGE -> Config.HOME_PAGE_URL', '''            Config.HomePageMode.HOME_PAGE -> {
                if (!com.phlox.tvwebbrowser.AppContext.kidsProfile && !config.incognitoMode &&
                    com.phlox.tvwebbrowser.activity.main.BridgeEngineSelection.active ==
                    com.phlox.tvwebbrowser.activity.main.BridgeEngineSelection.CHROMIUM)
                    runCatching { com.phlox.tvwebbrowser.BridgeGeneratedPreview.homeUrl(com.phlox.tvwebbrowser.AppContext.get()) }
                        .getOrNull() ?: Config.HOME_PAGE_URL
                else Config.HOME_PAGE_URL
            }''')
home_page_url.write_text(home_page_url_text)
preview_favicons = root/'app/common/src/main/java/com/phlox/tvwebbrowser/singleton/FaviconsPool.kt'
preview_favicons.write_text(replace(preview_favicons.read_text(), '    suspend fun get(urlOrHost: String): Bitmap? {', '''    suspend fun get(urlOrHost: String): Bitmap? {
        if (com.phlox.tvwebbrowser.BridgeGeneratedPreview.isUrl(urlOrHost))
            return withContext(Dispatchers.IO) { com.phlox.tvwebbrowser.BridgeGeneratedPreview.favicon(urlOrHost) }'''))
home_tab_menu = pkg/'view/TabMenuView.kt'
home_menu_text = replace(home_tab_menu.read_text(), '        fun moveTab(tab: BrowserTab, offset: Int)', '''        fun moveTab(tab: BrowserTab, offset: Int)
        fun saveGeneratedHome(tab: BrowserTab) {}''')
home_menu_text = replace(home_menu_text, '        onRow(vb.llMoveRight) { callback?.moveTab(it, 1) }', '''        onRow(vb.llMoveRight) { callback?.moveTab(it, 1) }
        onRow(vb.llSaveGeneratedHome) { callback?.saveGeneratedHome(it) }''')
home_menu_text = replace(home_menu_text, '        setUsable(vb.llMoveRight, index < count - 1)', '''        setUsable(vb.llMoveRight, index < count - 1)
        val preview = com.phlox.tvwebbrowser.BridgeGeneratedPreview.isUrl(tab.url) &&
            !tab.incognito && !com.phlox.tvwebbrowser.AppContext.kidsProfile
        vb.llSaveGeneratedHome.visibility = if (preview) View.VISIBLE else View.GONE
        vb.llMoveRight.nextFocusDownId = if (preview) R.id.llSaveGeneratedHome else R.id.llMoveRight''')
home_tab_menu.write_text(home_menu_text)
home_menu_layout = root/'app/src/main/res/layout/view_tab_menu.xml'
home_menu_layout.write_text(replace(home_menu_layout.read_text(), '  </LinearLayout>\n</merge>', '''    <LinearLayout
        style="@style/Widget.TVBro.MenuRow"
        android:id="@+id/llSaveGeneratedHome"
        android:visibility="gone"
        android:nextFocusUp="@id/llMoveRight"
        android:nextFocusDown="@id/llSaveGeneratedHome"
        android:nextFocusLeft="@id/llSaveGeneratedHome"
        android:nextFocusRight="@id/llSaveGeneratedHome">
      <ImageView style="@style/Widget.TVBro.MenuIcon" android:src="@drawable/ic_home" />
      <TextView style="@style/Widget.TVBro.Text.MenuItem.Row" android:text="@string/bridge_preview_save_home" />
    </LinearLayout>
  </LinearLayout>
</merge>'''))
home_tv_shell = tv_shell.read_text()
home_tv_shell = replace(home_tv_shell, '        override fun closeTab(tab: BrowserTab) = closeTabInPlace(tab)', '''        override fun closeTab(tab: BrowserTab) = closeTabInPlace(tab)

        override fun saveGeneratedHome(tab: BrowserTab) {
            val url = tab.url
            if (!com.phlox.tvwebbrowser.BridgeGeneratedPreview.isUrl(url) || tab.incognito || AppContext.kidsProfile) return
            AlertDialog.Builder(activity).setTitle(R.string.bridge_preview_save_home)
                .setMessage(R.string.bridge_preview_save_home_confirm)
                .setNegativeButton(R.string.cancel, null)
                .setPositiveButton(R.string.ok) { _, _ ->
                    activity.lifecycleScope.launch {
                        val saved = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                            com.phlox.tvwebbrowser.BridgeGeneratedPreview.saveHome(activity, url)
                        }
                        if (saved) {
                            settingsModel.setHomePageProperties(Config.HomePageMode.HOME_PAGE, null, settingsModel.homePageLinksMode)
                            if (tab in controller.tabsStates && tab.url == url) controller.saveTab(tab, withFiles = false)
                        }
                        android.widget.Toast.makeText(activity, if (saved) R.string.bridge_preview_saved else R.string.bridge_preview_save_failed,
                            android.widget.Toast.LENGTH_LONG).show()
                    }
                }.show()
        }''')
tv_shell.write_text(home_tv_shell)
home_settings_text = settings.read_text()
home_settings_text = replace(home_settings_text, '        BRIDGE_COLOR_ROLE, BRIDGE_COLOR_PROFILES, BRIDGE_COLOR_RESET,', '        BRIDGE_COLOR_ROLE, BRIDGE_COLOR_PROFILES, BRIDGE_COLOR_RESET, BRIDGE_RESET_GENERATED_HOME,')
home_settings_text = replace(home_settings_text, '        val bridgeColorsAvailable: Boolean get() = false', '''        val generatedHomeSaved: Boolean get() = false
        fun resetGeneratedHome() {}
        val bridgeColorsAvailable: Boolean get() = false''')
home_settings_text = replace(home_settings_text, '                Key.BRIDGE_COLOR_ROLE ->', '''                Key.BRIDGE_RESET_GENERATED_HOME -> host.confirm(string(R.string.bridge_preview_reset_home), string(R.string.bridge_preview_reset_confirm),
                    string(R.string.ok)) { yes -> if (yes) { store.resetGeneratedHome(); render() } }
                Key.BRIDGE_COLOR_ROLE ->''')
home_settings_text = replace(home_settings_text, '        val sections = arrayListOf(Section(string(R.string.settings_group_search), search),', '''        if (store.generatedHomeSaved) home += Row.Action(Key.BRIDGE_RESET_GENERATED_HOME,
            string(R.string.bridge_preview_reset_home), string(R.string.bridge_preview_reset_summary), string(R.string.edit))
        val sections = arrayListOf(Section(string(R.string.settings_group_search), search),''')
settings.write_text(home_settings_text)
home_app_settings = app_settings.read_text()
home_app_settings = replace(home_app_settings, '    override val bridgeColorsAvailable: Boolean', '''    override val generatedHomeSaved: Boolean get() = com.phlox.tvwebbrowser.BridgeGeneratedPreview.homeUrl(activity) != null
    override fun resetGeneratedHome() = com.phlox.tvwebbrowser.BridgeGeneratedPreview.resetHome(activity)
    override val bridgeColorsAvailable: Boolean''')
app_settings.write_text(home_app_settings)
for variant, name in [('values','bridge_generated_home.xml'), ('values-pl','bridge_generated_home_pl.xml')]:
    target = root/'app/src/main/res'/variant/'bridge_generated_home.xml'
    target.parent.mkdir(parents=True, exist_ok=True)
    target.write_bytes((here/name).read_bytes())

# Optional, local adaptive TV chrome. Native document reads return one RGB,
# existing manual color profiles and player theme remain untouched.
adaptive_shell = tv_shell.read_text()
adaptive_shell = replace(adaptive_shell, '    private var renderedTabIdentity: Int? = null', '''    private val bridgeAdaptiveChrome by lazy {
        BridgeAdaptiveChrome(activity, controller, AppContext.provideConfig().prefs) { palette ->
            applyBridgeTopBottomPalette(palette)
            applyBridgeMenusPalette(palette)
            applyBridgeDrawerPalette(palette)
        }
    }
    private var renderedTabIdentity: Int? = null''')
adaptive_shell = replace(adaptive_shell, '    override fun render(state: CurrentTabState) {', '''    override fun render(state: CurrentTabState) {
        bridgeAdaptiveChrome.onState(state)''')
adaptive_shell = replace(adaptive_shell, '    override fun onUiEvent(event: BrowserUiEvent) {', '''    override fun onUiEvent(event: BrowserUiEvent) {
        if (event is BrowserUiEvent.ThumbnailUpdated) bridgeAdaptiveChrome.onThumbnail(event.tab)''')
tv_shell.write_text(adaptive_shell)
adaptive_settings = settings.read_text()
adaptive_settings = replace(adaptive_settings, '        BRIDGE_COLOR_ROLE, BRIDGE_COLOR_PROFILES, BRIDGE_COLOR_RESET, BRIDGE_RESET_GENERATED_HOME,', '        BRIDGE_COLOR_ROLE, BRIDGE_COLOR_PROFILES, BRIDGE_COLOR_RESET, BRIDGE_RESET_GENERATED_HOME, BRIDGE_ADAPTIVE_THEME,')
adaptive_settings = replace(adaptive_settings, '        val bridgeColorsAvailable: Boolean get() = false', '''        var bridgeAdaptiveTheme: Boolean
            get() = false
            set(value) {}
        val bridgeColorsAvailable: Boolean get() = false''')
adaptive_settings = replace(adaptive_settings, '            Key.DARKENING -> store.darkening = !store.darkening', '''            Key.DARKENING -> store.darkening = !store.darkening
            Key.BRIDGE_ADAPTIVE_THEME -> if (tvUi && store.bridgeColorsAvailable) store.bridgeAdaptiveTheme = !store.bridgeAdaptiveTheme''')
adaptive_settings = replace(adaptive_settings, '        return listOf(profiles) + BridgeColorRole.Group.entries.map { group ->', '''        val adaptive = if (tvUi) listOf(Section(null, listOf(
            Row.Toggle(Key.BRIDGE_ADAPTIVE_THEME, string(R.string.bridge_adaptive_theme),
                string(R.string.bridge_adaptive_theme_summary), store.bridgeAdaptiveTheme)))) else emptyList()
        return adaptive + listOf(profiles) + BridgeColorRole.Group.entries.map { group ->''')
settings.write_text(adaptive_settings)
adaptive_app_settings = app_settings.read_text()
adaptive_app_settings = replace(adaptive_app_settings, '    override val bridgeColorsAvailable: Boolean', '''    override var bridgeAdaptiveTheme: Boolean
        get() = BridgeAdaptiveChrome.enabled(config.prefs)
        set(value) { config.prefs.edit().putBoolean(BridgeAdaptiveChrome.PREF_KEY,value).apply() }
    override val bridgeColorsAvailable: Boolean''')
app_settings.write_text(adaptive_app_settings)
# Własna lista: expose accepted source status separately from the editable HTTPS field.
custom_settings = settings.read_text()
custom_settings = replace(custom_settings,
    '        if (store.adBlockEnabled) sections += Section(string(R.string.settings_group_filter_lists), filterListRows())',
    '        if (!tvUi && store.adBlockEnabled) sections += Section(string(R.string.settings_group_filter_lists), filterListRows())')
custom_settings = replace(custom_settings,
    '        val lastUpdate: Long, val skipped: Int\n    )',
    '        val lastUpdate: Long, val skipped: Int, val customDisplay: Pair<String, String>? = null\n    )')
custom_settings = replace(custom_settings,
    '        rows += Row.Field(Key.CUSTOM_LIST, string(R.string.settings_custom_filter_list),\n            state.custom?.let { listState(it) }, state.customUrl, string(R.string.settings_custom_filter_list_hint))',
    '''        state.customDisplay?.let { (title, detail) ->
            rows += Row.Toggle(Key.FILTER_LIST, title, detail, state.custom?.enabled == true, item = FilterListCatalog.CUSTOM)
        }
        rows += Row.Field(Key.CUSTOM_LIST, string(R.string.settings_custom_filter_list),
            null, state.customUrl, string(R.string.settings_custom_filter_list_hint))''')
settings.write_text(custom_settings)
custom_app_settings = replace(app_settings.read_text(),
    '            updating = status.updating, lastUpdate = status.lastUpdate, skipped = status.skipped,',
    '            updating = status.updating, lastUpdate = status.lastUpdate, skipped = status.skipped,\n            customDisplay = status.customListDisplay(),')
app_settings.write_text(custom_app_settings)
adaptive_nav_test = settings_nav_test.read_text()
adaptive_nav_test = replace(adaptive_nav_test, '        override val bridgeColorsAvailable: Boolean = true', '''        override var bridgeAdaptiveTheme = false
        override val bridgeColorsAvailable: Boolean = true''')
adaptive_nav_test = replace(adaptive_nav_test, '    fun nativeColorsCategoryRoutesEveryRoleAndTracksRestart() {', '''    fun adaptiveThemeToggleDoesNotModifyManualProfileOrRequireRestart() {
        val navigator = navigator(tvUi = true)
        navigator.show(Category.COLORS)
        assertFalse(store.bridgeAdaptiveTheme)
        assertFalse(row<Row.Toggle>(Key.BRIDGE_ADAPTIVE_THEME).restart)
        val manual = store.bridgeColorFingerprint
        navigator.toggle(Key.BRIDGE_ADAPTIVE_THEME)
        assertTrue(store.bridgeAdaptiveTheme)
        assertTrue(row<Row.Toggle>(Key.BRIDGE_ADAPTIVE_THEME).checked)
        assertFalse(screen.restartPending)
        assertEquals(manual, store.bridgeColorFingerprint)
        navigator.toggle(Key.BRIDGE_ADAPTIVE_THEME)
        assertFalse(store.bridgeAdaptiveTheme)
        assertFalse(screen.restartPending)
        assertEquals(manual, store.bridgeColorFingerprint)
    }

    @Test
    fun nativeColorsCategoryRoutesEveryRoleAndTracksRestart() {''')
adaptive_nav_test = replace(adaptive_nav_test,
    '    fun filterListsOnlyWhileAdsAreBlocked() {\n        val navigator = navigator(tvUi = true)',
    '''    fun tvSitesSettingsDoNotDuplicateBottomAdblockLists() {
        val navigator = navigator(tvUi = true)
        navigator.show(Category.SITES)
        assertTrue(Key.AD_BLOCK in keys())
        assertFalse(Key.FILTER_LIST in keys())
        assertFalse(Key.REGIONAL_LIST in keys())
        assertFalse(Key.CUSTOM_LIST in keys())
        assertFalse(Key.UPDATE_LISTS in keys())
    }

    @Test
    fun filterListsOnlyWhileAdsAreBlocked() {
        val navigator = navigator(tvUi = false)''')
settings_nav_test.write_text(adaptive_nav_test)
for name in ('BridgeAdaptiveChrome.kt','BridgeAdaptivePalette.kt'):
    (pkg/name).write_bytes((here/name).read_bytes())
(test_dir/'BridgeAdaptivePaletteTest.kt').write_bytes((here/'BridgeAdaptivePaletteTest.kt').read_bytes())
(test_dir/'BridgeVideoDrawerPaletteTest.kt').write_bytes((here/'BridgeVideoDrawerPaletteTest.kt').read_bytes())
(test_dir/'BridgeDrawerEdgeGateTest.kt').write_bytes((here/'BridgeDrawerEdgeGateTest.kt').read_bytes())
for variant, name in [('values','bridge_adaptive_theme.xml'), ('values-pl','bridge_adaptive_theme_pl.xml')]:
    target = root/'app/src/main/res'/variant/'bridge_adaptive_theme.xml'
    target.parent.mkdir(parents=True, exist_ok=True)
    target.write_bytes((here/name).read_bytes())


import adaptive_top_bottom_overlay
adaptive_top_bottom_overlay.apply(root, here)

import adaptive_menu_overlay
adaptive_menu_overlay.apply(root, here)

import tab_restore_overlay
tab_restore_overlay.apply(root, here)

import adaptive_lifecycle_overlay
adaptive_lifecycle_overlay.apply(root, here)

# Display-only redaction for large private/generated page addresses and names.
import runpy
runpy.run_path(str(here / "adaptive_anr_overlay.py"), run_name="__main__")

import settings_performance_overlay
settings_performance_overlay.apply(root, here)

import tabs_open_overlay
tabs_open_overlay.apply(root, here)

import thumbnail_capture_overlay
thumbnail_capture_overlay.apply(root, here)

import thumbnail_core_overlay
thumbnail_core_overlay.apply(root, here)

import adaptive_preview_overlay
adaptive_preview_overlay.apply(root, here)

import tab_preview_status_overlay
tab_preview_status_overlay.apply(root, here)

import engine_retention_overlay
engine_retention_overlay.apply(root, here)

vpn_flag = os.environ.get('TV_BRIDGE_EXPERIMENTAL_VPN', '0')
if vpn_flag not in ('0','1'):
    raise SystemExit('Invalid TV_BRIDGE_EXPERIMENTAL_VPN flag')
if vpn_flag == '1':
    import vpn_overlay
    vpn_overlay.apply(root, here)
import navigation_target_overlay
navigation_target_overlay.apply(root, here)

import tab_move_overlay
tab_move_overlay.apply(root, here)

import tab_move_focus_overlay
tab_move_focus_overlay.apply(root, here)

import tab_pin_overlay
tab_pin_overlay.apply(root, here)
import thumbnail_quality_overlay
thumbnail_quality_overlay.apply(root, here)

import webview_lifecycle_cleanup_overlay
webview_lifecycle_cleanup_overlay.apply(root, here)
import blocked_request_overlay
blocked_request_overlay.apply(root, here)
import bridge_selection
bridge_selection.apply(root, here)
import bridge_notice_placement
bridge_notice_placement.apply(root, here)
import sectigo_tls_overlay
sectigo_tls_overlay.apply(root, here)
import public_tls_compat_overlay
public_tls_compat_overlay.apply(root, here)
# Synthetic fixtures cover the earlier overlays; V58 is checked on the exact pinned upstream.
if '--synthetic-v57-fixture' not in sys.argv[2:]:
    import runpy, shutil
    for section in ('bookmarks','close'):
        runpy.run_path(str(here/'v58'/section/'apply.py'))
    shutil.copyfile(here/'v58/close/BridgeCloseBatchTest.kt',
        root/'app/src/test/java/com/phlox/tvwebbrowser/activity/main/BridgeCloseBatchTest.kt')
import bridge_transfer_progress
bridge_transfer_progress.apply(root, here)
if '--synthetic-v57-fixture' not in sys.argv[2:]:
    for name in ('cursor_lifecycle','favicon_guard'):
        runpy.run_path(str(here/'v59'/f'{name}.py'))['apply'](root)
    runpy.run_path(str(here/'v59/home_focus_base.py'))
    shutil.copyfile(here/'v59/BridgeHomeCursorGateTest.kt',
        root/'app/src/test/java/com/phlox/tvwebbrowser/activity/main/BridgeHomeCursorGateTest.kt')
    runpy.run_path(str(here/'v59/home_focus.py'))['apply'](root,here/'v59')
    runpy.run_path(str(here/'v59/browser_download_progress.py'))['apply'](root,here/'v59')
    runpy.run_path(str(here/'v59/generated_chrome.py'))['apply'](root,here/'v59')
    runpy.run_path(str(here/'v59/generated_background.py'))['apply'](root,here/'v59')
    runpy.run_path(str(here/'v62/background_close_chrome.py'))['apply'](root)
    import background_thumbnail_overlay
    background_thumbnail_overlay.apply(root, here)
    import browser_ai_control_overlay
    browser_ai_control_overlay.apply(root, here)
    import browser_ai_media_overlay
    browser_ai_media_overlay.apply(root, here)
    import browser_ai_site_overlay
    browser_ai_site_overlay.apply(root, here)
    import smart_zoom_overlay
    smart_zoom_overlay.apply(root, here)
    import downloads_availability_overlay
    downloads_availability_overlay.apply(root)
    import native_ui_workflow_overlay
    native_ui_workflow_overlay.apply(root, here)
    import site_view_identity_overlay
    site_view_identity_overlay.apply(root, here)
    import hls_selection_overlay
    hls_selection_overlay.apply(root, here)
    import v79_metadata_overlay
    v79_metadata_overlay.apply(root, here)
    import v79_diagnostics_overlay
    v79_diagnostics_overlay.apply(root, here)
    import v80_cookies_overlay
    v80_cookies_overlay.apply(root, here)
    import v81_native_metadata_overlay
    v81_native_metadata_overlay.apply(root, here)
    import audio_mute_overlay
    audio_mute_overlay.apply(root, here)
print('TV Bridge overlay applied. Original update channel disabled.')
