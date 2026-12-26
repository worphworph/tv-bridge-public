"""Dispose only instance-owned WebView registrations/callbacks and trim idle engines on Android signals."""
def apply(root, here):
    app=root/'app/src/main/java/com/phlox/tvwebbrowser'
    web=app/'webengine/webview'
    def edit(path,pairs):
        s=path.read_text()
        for old,new in pairs:
            if s.count(old)!=1: raise RuntimeError((str(path),old[:120],s.count(old)))
            s=s.replace(old,new,1)
        path.write_text(s)
    edit(web/'WebViewMediaControls.kt',[
        ('    private var state: MediaState? = null','''    private var state: MediaState? = null
    private var disposed = false
    private var registered = false
    private var documentScript: androidx.webkit.ScriptHandler? = null'''),
        ('                onState(message.data, replyProxy)','                if (!disposed) onState(message.data, replyProxy)'),
        ('            WebViewCompat.addDocumentStartJavaScript(webView, script(webView.context), setOf("*"))','''            registered = true
            documentScript = WebViewCompat.addDocumentStartJavaScript(webView, script(webView.context), setOf("*"))'''),
        ('        onVideosChanged(videos.videos())\n        updateMediaVideo()', '        if (!disposed) { onVideosChanged(videos.videos()); updateMediaVideo() }'),
        ('    private fun send(command: String) {', '    private fun send(command: String) {\n        if (disposed) return'),
        ('    fun onPageStarted() {', '    fun onPageStarted() {\n        if (disposed) return'),
        ('    fun onPageFinished() {', '    fun onPageFinished() {\n        if (disposed) return'),
        ('    fun close() = scope.cancel()','''    fun close(nativeAllowed: Boolean = true) {
        if (disposed) return
        disposed = true
        scope.cancel()
        playlists.clear()
        frames.clear()
        sources.clear()
        videos.clear()
        state = null
        mediaVideo = PageVideoMatch.NONE
        if (nativeAllowed) documentScript?.let { runCatching { it.remove() } }
        documentScript = null
        if (nativeAllowed && registered) runCatching { WebViewCompat.removeWebMessageListener(webView, CHANNEL) }
        registered = false
    }'''),
    ])
    edit(web/'BridgeWebViewScriptlets.kt',[
        ('    private var frameHandler: ScriptHandler? = null','''    private var frameHandler: ScriptHandler? = null
    private var frameListenerRegistered = false
    private var disposed = false'''),
        ('                        if (!isMainFrame && runCatching { message.data }.getOrNull() == "frame-v1" &&','                        if (!disposed && !isMainFrame && runCatching { message.data }.getOrNull() == "frame-v1" &&'),
        ('                    frameHandler = WebViewCompat.addDocumentStartJavaScript(view,bundle,setOf("*"))','''                    frameListenerRegistered = true
                    frameHandler = WebViewCompat.addDocumentStartJavaScript(view,bundle,setOf("*"))'''),
        ('                    runCatching { WebViewCompat.removeWebMessageListener(view,"TVBridgeFrameScriptlets") }','''                    runCatching { WebViewCompat.removeWebMessageListener(view,"TVBridgeFrameScriptlets") }
                    frameListenerRegistered = false'''),
        ('    fun prepare(url: String?) {\n        clear()','''    fun close(nativeAllowed: Boolean = true) {
        if (disposed) return
        disposed = true
        if (nativeAllowed) clear() else handler = null
        if (nativeAllowed) frameHandler?.let { runCatching { it.remove() } }
        frameHandler = null
        if (nativeAllowed && frameListenerRegistered) runCatching {
            WebViewCompat.removeWebMessageListener(view,"TVBridgeFrameScriptlets")
        }
        frameListenerRegistered = false
    }

    fun prepare(url: String?) {
        if (disposed) return
        clear()'''),
    ])
    for name in ('WebViewElementHiding.kt','WebViewPageZoom.kt'):
        edit(web/name,[
            ('    private val documentStart = WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)','''    private val documentStart = WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)
    private var documentScript: androidx.webkit.ScriptHandler? = null
    private var disposed = false'''),
            ('        if (enableBridges && documentStart) WebViewCompat.addDocumentStartJavaScript(webView, script(webView.context), setOf("*"))','''        if (enableBridges && documentStart)
            documentScript = WebViewCompat.addDocumentStartJavaScript(webView, script(webView.context), setOf("*"))'''),
            ('    /** Without document start scripts the script runs at both (it starts once per document) */','''    fun close(nativeAllowed: Boolean = true) {
        if (disposed) return
        disposed = true
        if (nativeAllowed) documentScript?.let { runCatching { it.remove() } }
        documentScript = null
        if (nativeAllowed && enableBridges) runCatching { webView.removeJavascriptInterface(BRIDGE) }
    }

    /** Without document start scripts the script runs at both (it starts once per document) */'''),
        ])
    edit(web/'WebViewPageZoom.kt',[
        ('    private var disposed = false','''    private var disposed = false
    private val callbacks = android.os.Handler(android.os.Looper.getMainLooper())'''),
        ('        disposed = true\n        if (nativeAllowed) documentScript','        disposed = true\n        callbacks.removeCallbacksAndMessages(null)\n        if (nativeAllowed) documentScript'),
        ('    fun apply(zoom: Int) {','    fun apply(zoom: Int) {\n        if (disposed) return'),
        ('    fun visualZoom(callback: (Double?) -> Unit) {','    fun visualZoom(callback: (Double?) -> Unit) {\n        if (disposed) return'),
        ('            webView.postDelayed({ webView.zoomBy(MIN_ZOOM_BY) }, FIT_DELAY_MS)','            if (!disposed) callbacks.postDelayed({ if (!disposed) webView.zoomBy(MIN_ZOOM_BY) }, FIT_DELAY_MS)'),
        ('''        webView.postDelayed({
            webView.evaluateJavascript("window.tvBroPageZoomApi ? window.tvBroPageZoomApi.visualZoom() : null") {
                callback(it?.toDoubleOrNull())
            }
        }, ZOOM_SETTLE_MS)''','''        callbacks.postDelayed({
            if (!disposed) webView.evaluateJavascript("window.tvBroPageZoomApi ? window.tvBroPageZoomApi.visualZoom() : null") {
                if (!disposed) callback(it?.toDoubleOrNull())
            }
        }, ZOOM_SETTLE_MS)'''),
    ])
    edit(web/'WebViewVisitedLinks.kt',[
        ('''        val destroy = Runnable {
            if (!destroyed) {
                destroyed = true
                view.destroy()
            }
        }''','''        lateinit var destroy: Runnable
        destroy = Runnable {
            if (!destroyed) {
                destroyed = true
                // The normal callback may arrive immediately. Do not retain
                // its destroyed WebView in the timeout queue for ten seconds.
                handler.removeCallbacks(destroy)
                runCatching { view.webChromeClient = null }
                view.destroy()
            }
        }'''),
        ('''                handler.post(destroy)''','''                handler.removeCallbacks(destroy)
                if (!destroyed) handler.post(destroy)'''),
        ('''        view.loadUrl("about:blank")
        handler.postDelayed(destroy, ASK_TIMEOUT_MS)''','''        handler.postDelayed(destroy, ASK_TIMEOUT_MS)
        try { view.loadUrl("about:blank") }
        catch (_: Exception) { destroy.run() }'''),
    ])
    # A disposed page must not queue fresh owned callbacks from a resource
    # callback or a delayed redirect after its view has been destroyed.
    edit(web/'WebViewEx.kt',[
        ('    private val uiHandler = Handler(Looper.getMainLooper())','''    private val uiHandler = Handler(Looper.getMainLooper())
    @Volatile private var released = false
    private fun postWhileOwned(action: () -> Unit) {
        if (!released) uiHandler.post { if (!released) action() }
    }'''),
        ('uiHandler.post { loadUrl(url) }','postWhileOwned { loadUrl(url) }'),
        ('                    uiHandler.post {\n                        callback.switchSiteView(url)','                    postWhileOwned {\n                        callback.switchSiteView(url)'),
        ('uiHandler.post { callback.onPopupPageBlocked() }','postWhileOwned { callback.onPopupPageBlocked() }'),
        ('uiHandler.post { callback.onBlockedAd(request.url) }','postWhileOwned { callback.onBlockedAd(request.url) }'),
        ('                            uiHandler.post {\n                                try {\n                                    if (generatedAsset === asset)','                            postWhileOwned {\n                                try {\n                                    if (generatedAsset === asset)'),
        ('    fun releaseMediaControls() = mediaControls.close()','''    /** Called exactly once, after detaching from its real parent and before destroy. */
    fun releaseMediaControls(nativeAllowed: Boolean = true) {
        if (released) return
        released = true
        uiHandler.removeCallbacksAndMessages(null)
        if (nativeAllowed) runCatching { stopLoading() }
        runCatching { mediaControls.close(nativeAllowed) }
        runCatching { bridgeScriptlets.close(nativeAllowed) }
        runCatching { pageZoom.close(nativeAllowed) }
        runCatching { elementHiding.close(nativeAllowed) }
        if (nativeAllowed && !isolatedGenerated) runCatching { removeJavascriptInterface("TVBro") }
        if (nativeAllowed) runCatching { pickFileCallback?.onReceiveValue(null) }
        pickFileCallback = null
        if (nativeAllowed) runCatching { geoPermissionsCallback?.invoke(geoPermissionOrigin, false, false) }
        geoPermissionsCallback = null
        geoPermissionOrigin = null
        runCatching { pagePermissions.close(nativeAllowed) }
        runCatching { permRequestDialog?.dismiss() }
        permRequestDialog = null
        if (nativeAllowed) runCatching { fullscreenViewCallback?.onCustomViewHidden() }
        fullscreenViewCallback = null
        if (nativeAllowed) {
            runCatching { setDownloadListener(null) }
            runCatching { setFindListener(null) }
        }
    }'''),
    ])
    edit(web/'WebViewWebEngine.kt',[
        ('''    private fun dropView() {
        bridgeDocumentPort?.invalidate()''','''    private fun dropView(rendererGone: Boolean = false) {
        bridgeDocumentPort?.close(nativeAllowed = !rendererGone)'''),
        ('''        webView?.let {
            it.releaseMediaControls()
            it.destroy()
        }
        webView = null
        cursorLayout = null''','''        val retired = webView
        webView = null
        cursorLayout = null
        retired?.let {
            runCatching { it.releaseMediaControls(nativeAllowed = !rendererGone) }
            // A renderer may already have died. Still try the final destroy
            // rather than leaving a dead view in the engine slot.
            runCatching { it.destroy() }.onFailure { error ->
                android.util.Log.w("WebViewWebEngine", "WebView destroy failed", error)
            }
        }'''),
    ])
    edit(web/'WebViewWebEngine.kt',[
        ("""            dropView()
            //a background tab gets a new view, restored from its saved state, when it is shown;""",
         """            dropView(rendererGone = true)
            //a background tab gets a new view, restored from its saved state, when it is shown;"""),
    ])
    edit(app/'browser/BackgroundTabs.kt',[
        ('    fun unloadAllAt(level: Int): Boolean =','''    fun moderateAt(level: Int): Boolean =
        level == ComponentCallbacks2.TRIM_MEMORY_RUNNING_MODERATE

    @Suppress("DEPRECATION")
    fun unloadAllAt(level: Int): Boolean ='''),
    ])
    edit(app/'browser/BrowserController.kt',[
        ('    /** The system is short of memory: all background tabs drop their pages, as far as they may ([mayUnload]) */','''    /** A moderate foreground Android trim releases at most the oldest idle
     * resident page, using the same active/opener/playback guard as the LRU. */
    fun trimOneIdleEngine() {
        trimThumbnailCache(1)
        val openers = openerTabs()
        tabsStates.asSequence().filter { mayUnload(it, openers) && it.webEngine.hasRetainedPage }
            .minByOrNull { it.lastShown }?.webEngine?.trimMemory()
    }

    /** The system is short of memory: all background tabs drop their pages, as far as they may ([mayUnload]) */'''),
    ])
    edit(app/'activity/main/MainActivity.kt',[
        ('        if (BackgroundTabs.unloadAllAt(level)) controller.trimMemory()', '''        // Memory-pressure callbacks, not a new poller.
        if (BackgroundTabs.unloadAllAt(level)) {
            controller.trimMemory()
        } else if (BackgroundTabs.moderateAt(level)) {
            controller.trimOneIdleEngine()
        }'''),
    ])

    edit(web/'WebViewPagePermissions.kt', [
        ('''    private var dismissDialog: (() -> Unit)? = null''',
         '''    private var dismissDialog: (() -> Unit)? = null
    private var disposed = false
    private var mayAnswerDisposed = false

    fun close(nativeAllowed: Boolean = true) {
        if (disposed) return
        disposed = true
        mayAnswerDisposed = nativeAllowed
        val request = current
        val dismiss = dismissDialog
        current = null
        dismissDialog = null
        runCatching { dismiss?.invoke() }
        if (nativeAllowed) {
            runCatching { request?.deny() }
            queue.forEach { runCatching { it.deny() } }
        }
        queue.clear()
    }'''),
        ('''    fun onRequest(request: PermissionRequest) {
        if (grantIfRemembered''',
         '''    fun onRequest(request: PermissionRequest) {
        if (disposed) { if (mayAnswerDisposed) runCatching { request.deny() }; return }
        if (grantIfRemembered'''),
    ])

    test= root/'app/src/test/java/com/phlox/tvwebbrowser/browser/BrowserControllerTabsTest.kt'
    edit(test, [
        ('''    @Test
    fun actualResidentLimitShrinksImmediatelyWithoutClosingTabs() {''',
         '''    @Test
    fun moderatePressureEvictsOnlyOldestUnprotectedResidentPage() {
        controller.loadedBackgroundTabs = 3
        val (a,b,c,d) = open("https://a.com/", "https://b.com/", "https://c.com/", "https://d.com/")
        idle()
        a.fakeEngine.mediaState.value = MediaState(playing = true, position = 0.0, duration = 10.0, fullscreen = false, at = 0)
        controller.trimOneIdleEngine()
        assertTrue(a.fakeEngine.hasRetainedPage)
        assertFalse(b.fakeEngine.hasRetainedPage)
        assertTrue(c.fakeEngine.hasRetainedPage)
        assertTrue(d.fakeEngine.hasRetainedPage)
        assertSame(d,current)
        assertEquals(4,controller.tabsStates.size)
        @Suppress("DEPRECATION")
        assertTrue(BackgroundTabs.moderateAt(ComponentCallbacks2.TRIM_MEMORY_RUNNING_MODERATE))
    }

    @Test
    fun actualResidentLimitShrinksImmediatelyWithoutClosingTabs() {'''),
    ])
