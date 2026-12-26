"""Opt-in new renderer importing the Android v3.3 Change Detection capture path and KMPwright 0.0.2."""
from pathlib import Path
import shutil

def apply(root, here):
    app = root/'app/src/main/java/com/phlox/tvwebbrowser'
    src = here/'upstream_capture'
    def edit(p, before, after):
        data = p.read_text()
        if data.count(before) != 1:
            raise RuntimeError(f'{p}: background thumbnail anchor {before[:100]!r}: {data.count(before)}')
        p.write_text(data.replace(before, after))
    # Keep the new code in its own package/files, not the existing live-tab renderer.
    for file in src.glob('*.kt'):
        if file.name.endswith('Test.kt'):
            destination = root/'app/src/test/java/com/phlox/tvwebbrowser/webengine/webview'/file.name
        elif file.name.startswith('Bridge'):
            destination = app/'webengine/webview'/file.name
        else:
            package = file.read_text().splitlines()[0].removeprefix('package ').replace('.','/')
            destination = root/'app/src/main/java'/package/file.name
        destination.parent.mkdir(parents=True, exist_ok=True)
        shutil.copyfile(file, destination)
    assets = root/'app/src/main/assets/third-party'
    assets.mkdir(parents=True,exist_ok=True)
    shutil.copyfile(src/'LICENSE', assets/'ChangeDetection-Apache-2.0.txt')
    shutil.copyfile(src/'KMPwright-LICENSE', assets/'KMPwright-MIT.txt')
    shutil.copyfile(src/'NOTICE.txt', assets/'BackgroundThumbnail-NOTICE.txt')
    edit(root/'app/build.gradle.kts', 'dependencies {\n    implementation("com.squareup.okhttp3:okhttp:4.12.0")',
         'dependencies {\n    implementation("io.github.bernaferrari:kmpwright-core:0.0.2")\n    implementation("com.squareup.okhttp3:okhttp:4.12.0")')
    edit(root/'app/build.gradle.kts', '    defaultConfig {\n        applicationId =', '    defaultConfig {\n        minSdk = 26 // KMPwright Android requires API 26; Shield dual-engine already requires it.\n        applicationId =')
    nav = app/'activity/main/SettingsNavigator.kt'
    edit(nav, 'BRIDGE_THUMB_QUALITY, BRIDGE_THUMB_BUDGET,', 'BRIDGE_THUMB_QUALITY, BRIDGE_THUMB_BUDGET, BRIDGE_BACKGROUND_THUMBNAIL,')
    edit(nav, '        val bridgeThumbnailQualityAvailable: Boolean get() = false', '''        val bridgeBackgroundThumbnailAvailable: Boolean get() = false
        var bridgeBackgroundThumbnailEnabled: Boolean
            get() = false
            set(value) {}
        val bridgeThumbnailQualityAvailable: Boolean get() = false''')
    edit(nav, '            Key.BRIDGE_THUMB_LOSSLESS -> if (tvUi && store.bridgeThumbnailQualityAvailable)', '''            Key.BRIDGE_BACKGROUND_THUMBNAIL -> if (tvUi && store.bridgeBackgroundThumbnailAvailable)
                store.bridgeBackgroundThumbnailEnabled = !store.bridgeBackgroundThumbnailEnabled
            Key.BRIDGE_THUMB_LOSSLESS -> if (tvUi && store.bridgeThumbnailQualityAvailable)''')
    edit(nav, '            sections += Section(string(R.string.bridge_thumb_section), rows)', '''            if (store.bridgeBackgroundThumbnailAvailable)
                rows += Row.Toggle(Key.BRIDGE_BACKGROUND_THUMBNAIL, string(R.string.bridge_background_thumb),
                    string(R.string.bridge_background_thumb_summary), store.bridgeBackgroundThumbnailEnabled)
            sections += Section(string(R.string.bridge_thumb_section), rows)''')
    settings = app/'activity/main/AppSettings.kt'
    edit(settings, '    override val bridgeThumbnailQualityAvailable: Boolean get() = !AppContext.kidsProfile', '''    override val bridgeBackgroundThumbnailAvailable: Boolean get() = controller.bridgeBackgroundThumbnailAvailable()
    override var bridgeBackgroundThumbnailEnabled: Boolean
        get() = controller.bridgeBackgroundThumbnailEnabled
        set(value) { controller.setBridgeBackgroundThumbnailEnabled(value) }
    override val bridgeThumbnailQualityAvailable: Boolean get() = !AppContext.kidsProfile''')
    for lang, title, desc in (
        ('values','Previews of unloaded tabs (experimental)','Chromium only. Generates one preview at a time; stops when disabled or memory is low.'),
        ('values-pl','Miniatury niewczytanych kart (eksperymentalne)','Tylko Chromium. Generuje jedną miniaturę naraz; zatrzymuje pracę po wyłączeniu lub przy małej ilości RAM.')):
        dest=root/'app/src/main/res'/lang/'bridge_background_thumbnail.xml'
        dest.write_text(f'<resources>\n    <string name="bridge_background_thumb">{title}</string>\n    <string name="bridge_background_thumb_summary">{desc}</string>\n</resources>\n')
    ctrl=app/'browser/BrowserController.kt'
    edit(ctrl,'    private var thumbnailAccessSequence = 0L','''    private var bridgeBackgroundThumbForeground = false
    private val bridgeBackgroundThumbPending = ArrayDeque<BrowserTab>()
    private var bridgeBackgroundThumbJob: Job? = null
    val bridgeBackgroundThumbnailEnabled: Boolean
        get() = config.prefs.getBoolean("bridge_background_thumbnail_enabled", false)
    fun bridgeBackgroundThumbnailAvailable(): Boolean =
        !AppContext.kidsProfile && !config.incognitoMode &&
            currentTab.value?.takeIf { it.isWebEngineCreated }?.webEngine?.getWebEngineName() == "WebView" &&
            com.phlox.tvwebbrowser.webengine.webview.BridgeBackgroundThumbnail.supported()
    fun setBridgeBackgroundThumbnailEnabled(enabled: Boolean) {
        config.prefs.edit().putBoolean("bridge_background_thumbnail_enabled", enabled).apply()
        if (!enabled) stopBridgeBackgroundThumbnails()
        else if (bridgeBackgroundThumbnailAvailable()) tabsStates.forEach(::queueBridgeBackgroundThumbnail)
    }
    private fun backgroundThumbnailEligible(tab: BrowserTab): Boolean =
        bridgeBackgroundThumbnailEnabled && tab in tabsStates && tab !== currentTab.value &&
            com.phlox.tvwebbrowser.webengine.webview.BridgeBackgroundThumbnailPolicy.eligible(
                bridgeBackgroundThumbnailEnabled, bridgeBackgroundThumbForeground && viewHost != null,
                tab.incognito || AppContext.kidsProfile || config.incognitoMode,
                bridgeBackgroundThumbnailAvailable(), tab.isWebEngineCreated || tab.pageUrl != null,
                tab.thumbnailHash != null || tab.thumbnail != null,
                tabsStates.any { it.isWebEngineCreated && protectedPlayback(it) }, tab.url) &&
            WebEngineFactory.siteFilter?.active != true
    private fun stopBridgeBackgroundThumbnails() {
        bridgeBackgroundThumbPending.clear()
        bridgeBackgroundThumbJob?.cancel()
    }
    private fun queueBridgeBackgroundThumbnail(tab: BrowserTab) {
        if (!backgroundThumbnailEligible(tab)) return
        if (bridgeBackgroundThumbPending.size >= com.phlox.tvwebbrowser.webengine.webview.BridgeBackgroundThumbnailPolicy.QUEUE_LIMIT ||
            bridgeBackgroundThumbPending.contains(tab)) return
        bridgeBackgroundThumbPending.addLast(tab)
        if (bridgeBackgroundThumbJob?.isCompleted == false) return
        val job = modelScope.launch(start = kotlinx.coroutines.CoroutineStart.LAZY) {
            try {
                while (bridgeBackgroundThumbPending.isNotEmpty()) {
                    val next = bridgeBackgroundThumbPending.removeFirst()
                    val source = next.url
                    val profile = thumbnailProfile()
                    if (!backgroundThumbnailEligible(next) || !canCaptureThumbnail(next,profile)) continue
                    val bitmap = com.phlox.tvwebbrowser.webengine.webview.BridgeBackgroundThumbnail.capture(
                        AppContext.get(), source, profile) ?: continue
                    if (backgroundThumbnailEligible(next) && next.url == source && canCaptureThumbnail(next,profile)) {
                        next.updateThumbnail(bitmap,profile)
                        saveThumbnail(next).join()
                    } else bitmap.recycle()
                    kotlinx.coroutines.delay(150)
                }
            } finally {
                bridgeBackgroundThumbPending.clear()
                bridgeBackgroundThumbJob = null
            }
        }
        bridgeBackgroundThumbJob = job
        job.start()
    }
    private var thumbnailAccessSequence = 0L''')
    edit(ctrl,'        saveTab(tab, withFiles = false)\n        return tab\n    }','        saveTab(tab, withFiles = false)\n        queueBridgeBackgroundThumbnail(tab)\n        return tab\n    }')
    edit(ctrl,'    override fun onClear() {','    override fun onClear() {\n        bridgeBackgroundThumbForeground = false\n        stopBridgeBackgroundThumbnails()')
    edit(ctrl,'    fun onDetachActivity(host: TabViewHost) {','    fun onDetachActivity(host: TabViewHost) {\n        bridgeBackgroundThumbForeground = false\n        stopBridgeBackgroundThumbnails()')
    edit(ctrl,'    fun onActivityResume() {','    fun onActivityResume() {\n        bridgeBackgroundThumbForeground = true')
    edit(ctrl,'    fun onActivityPause() {','    fun onActivityPause() {\n        bridgeBackgroundThumbForeground = false\n        stopBridgeBackgroundThumbnails()')
    edit(ctrl,'    fun changeTab(newTab: BrowserTab) {','    fun changeTab(newTab: BrowserTab) {\n        stopBridgeBackgroundThumbnails()')
