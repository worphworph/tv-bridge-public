"""Source fixture anchors for owned callback disposal; real upstream separately verified."""
def augment(root):
    app=root/'app/src/main/java/com/phlox/tvwebbrowser'
    web=app/'webengine/webview'
    def supply(path, *anchors):
        s=path.read_text() if path.exists() else ''
        for anchor in anchors:
            if anchor not in s: s+='\n'+anchor
        path.write_text(s)
    supply(web/'WebViewMediaControls.kt',
        '    private var state: MediaState? = null',
        '                onState(message.data, replyProxy)',
        '            WebViewCompat.addDocumentStartJavaScript(webView, script(webView.context), setOf("*"))',
        '        onVideosChanged(videos.videos())\n        updateMediaVideo()',
        '    private fun send(command: String) {','    fun onPageStarted() {','    fun onPageFinished() {',
        '    fun close() = scope.cancel()')
    for name in ('WebViewElementHiding.kt','WebViewPageZoom.kt'):
        path=web/name
        s=path.read_text()
        stub='        if (documentStart) WebViewCompat.addDocumentStartJavaScript'
        assert s.count(stub)==1
        path.write_text(s.replace(stub,stub+'(webView, script(webView.context), setOf("*"))',1))
        supply(path,'    private val documentStart = WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)',
            '    /** Without document start scripts the script runs at both (it starts once per document) */')
    supply(web/'WebViewPageZoom.kt',
        '    fun apply(zoom: Int) {','    fun visualZoom(callback: (Double?) -> Unit) {',
        '            webView.postDelayed({ webView.zoomBy(MIN_ZOOM_BY) }, FIT_DELAY_MS)',
        '''        webView.postDelayed({
            webView.evaluateJavascript("window.tvBroPageZoomApi ? window.tvBroPageZoomApi.visualZoom() : null") {
                callback(it?.toDoubleOrNull())
            }
        }, ZOOM_SETTLE_MS)''')
    supply(web/'WebViewVisitedLinks.kt',
        '''        val destroy = Runnable {
            if (!destroyed) {
                destroyed = true
                view.destroy()
            }
        }''','                handler.post(destroy)',
        '''        view.loadUrl("about:blank")
        handler.postDelayed(destroy, ASK_TIMEOUT_MS)''')
    supply(web/'WebViewEx.kt',
        '    private val uiHandler = Handler(Looper.getMainLooper())',
        'uiHandler.post { loadUrl(url) }',
        '                    uiHandler.post {\n                        callback.switchSiteView(url)',
        'uiHandler.post { callback.onPopupPageBlocked() }',
        'uiHandler.post { callback.onBlockedAd(request.url) }',
        '    fun releaseMediaControls() = mediaControls.close()')
    supply(web/'WebViewWebEngine.kt',
        '''        webView?.let {
            it.releaseMediaControls()
            it.destroy()
        }
        webView = null
        cursorLayout = null''',
        '''            dropView()
            //a background tab gets a new view, restored from its saved state, when it is shown;''')
    supply(web/'WebViewPagePermissions.kt',
        '    private var dismissDialog: (() -> Unit)? = null',
        '    fun onRequest(request: PermissionRequest) {\n        if (grantIfRemembered')
    supply(app/'activity/main/MainActivity.kt', '        if (BackgroundTabs.unloadAllAt(level)) controller.trimMemory()')
    supply(app/'browser/BackgroundTabs.kt','    fun unloadAllAt(level: Int): Boolean =')
    supply(app/'browser/BrowserController.kt',
        '    /** The system is short of memory: all background tabs drop their pages, as far as they may ([mayUnload]) */')

def verify(root):
    app=root/'app/src/main/java/com/phlox/tvwebbrowser'
    web=app/'webengine/webview'
    def content(path):return (app/path).read_text()
    engine=content('webengine/webview/WebViewWebEngine.kt')
    assert engine.index('bridgeDocumentPort?.close(nativeAllowed = !rendererGone)') < engine.index('it.releaseMediaControls(nativeAllowed = !rendererGone)') < engine.index('it.destroy()')
    assert 'dropView(rendererGone = true)' in engine
    assert 'webView = null' in engine and 'val retired = webView' in engine
    ex=content('webengine/webview/WebViewEx.kt')
    for action in ('uiHandler.removeCallbacksAndMessages(null)','stopLoading()','bridgeScriptlets.close(nativeAllowed)','pageZoom.close(nativeAllowed)','elementHiding.close(nativeAllowed)','pagePermissions.close(nativeAllowed)'):
        assert action in ex
    assert 'if (!released) uiHandler.post { if (!released) action() }' in ex
    document=content('activity/main/BridgeWebViewDocument.kt')
    assert 'removeWebMessageListener(view, world, "TVBridgeDocumentPort")' in document
    assert 'if (!disposed && sender === view' in document
    assert 'fun invalidate()' in document and 'fun close(nativeAllowed: Boolean = true)' in document
    visited=content('webengine/webview/WebViewVisitedLinks.kt')
    assert 'handler.removeCallbacks(destroy)' in visited
    assert 'handler.postDelayed(destroy, ASK_TIMEOUT_MS)' in visited
    main=content('activity/main/MainActivity.kt')
    assert 'else if (BackgroundTabs.moderateAt(level))' in main and 'controller.trimOneIdleEngine()' in main
    core=content('browser/BrowserController.kt')
    assert 'mayUnload(it, openers) && it.webEngine.hasRetainedPage' in core
    assert '.minByOrNull { it.lastShown }?.webEngine?.trimMemory()' in core
    # No global GC, renderer kill, auth/profile/cache deletion actions in teardown.
    section=ex[ex.index('    fun releaseMediaControls(nativeAllowed: Boolean = true) {'):]
    section=section[:section.index('\n    }')]
    for forbidden in ('System.gc','clearCache','removeAllCookies','deleteBrowsingData','terminate()'):
        assert forbidden not in section
