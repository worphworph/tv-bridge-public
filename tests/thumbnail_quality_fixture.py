"""Synthetic anchor augmentation for configurable quality, before normal overlays."""
from pathlib import Path
from thumbnail_capture_fixture import ANCHORS

def augment(root):
    app=root/'app/src/main/java/com/phlox/tvwebbrowser'
    common=root/'app/common/src/main/java/com/phlox/tvwebbrowser'
    gecko=root/'app/gecko/src/main/java/com/phlox/tvwebbrowser'
    tests=root/'app/src/test/java/com/phlox/tvwebbrowser'
    def append(p,s):
        p.parent.mkdir(parents=True,exist_ok=True)
        text=p.read_text() if p.exists() else ''
        if s not in text:p.write_text(text+'\n'+s+'\n')
    def decorate(p,anchor,prefix='',suffix=''):
        text=p.read_text()
        if text.count(anchor)!=1:raise RuntimeError((p,anchor[:100],text.count(anchor)))
        p.write_text(text.replace(anchor,prefix+anchor+suffix,1))
    append(app/'activity/main/SettingsNavigator.kt','    fun setSlider(key: Key, value: Int) {')
    append(common/'webengine/WebEngine.kt','    suspend fun renderThumbnail(bitmap: Bitmap?, onScreen: Boolean = false): Bitmap?')
    append(tests/'browser/FakeWebEngine.kt','    override suspend fun renderThumbnail(bitmap: Bitmap?, onScreen: Boolean): Bitmap? = null')
    append(gecko/'webengine/gecko/GeckoWebEngine.kt','    override suspend fun renderThumbnail(bitmap: Bitmap?, onScreen: Boolean): Bitmap? {\n        return webView?.renderThumbnail(bitmap)\n    }')
    append(app/'webengine/webview/WebViewEx.kt','    fun renderThumbnail(bitmap: Bitmap?): Bitmap? {')
    web=app/'webengine/webview/WebViewWebEngine.kt'
    body=next(xs[0] for base,rel,xs in ANCHORS if rel=='webengine/webview/WebViewWebEngine.kt')
    decorate(web,body,'    override suspend fun renderThumbnail(bitmap: Bitmap?, onScreen: Boolean): Bitmap? {\n','\n    }\n\n    override fun onAttachToWindow')
    pix=app/'webengine/webview/WebViewScreenCapture.kt'
    append(pix,'''    suspend fun capture(view: WebViewEx, cursorLayout: CursorLayout?, window: Window, bitmap: Bitmap?): Bitmap? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return null
            return copy(view, window, bitmap)
    private suspend fun copy(view: View, window: Window, bitmap: Bitmap?): Bitmap? {
                PixelCopy.request(window, rect, target, { result ->
                    if (continuation.isActive) continuation.resume(result)
                }, Handler(Looper.getMainLooper()))
            Log.w(TAG, "can not copy the window", e)
            return null
            Log.w(TAG, "copy of the window failed: $result")
            return null''')
    gx=gecko/'webengine/gecko/GeckoViewEx.kt'
    gxs=next(xs for base,rel,xs in ANCHORS if rel=='webengine/gecko/GeckoViewEx.kt')
    decorate(gx,gxs[0],'''    suspend fun renderThumbnail(bitmap: Bitmap?): Bitmap? {
        val screenshotBuilder = screenshot() ?: return null
''')
    decorate(gx,gxs[1],suffix='''\n    }

    private suspend fun capture(screenshotBuilder: ScreenshotBuilder, thumbnail: Bitmap): Bitmap? =
        suspendCancellableCoroutine {
            val screenshotResult = try {
                screenshotBuilder.bitmap(thumbnail).capture()
            } catch (e: Throwable) {
                e.printStackTrace()
                it.resume(null)
                return@suspendCancellableCoroutine
            }
            screenshotResult.then({ bitmap ->
                Log.d(GeckoWebEngine.TAG, "Screenshot captured")
                it.resume(thumbnail)
                GeckoResult.fromValue(bitmap)
            }, { throwable ->
                Log.e(GeckoWebEngine.TAG, "Screenshot failed", throwable)
                it.resume(null)
                GeckoResult.fromValue(null)
            })''')
    append(app/'activity/main/view/PhoneTabSwitcher.kt','''                current.webEngine.renderThumbnail(current.thumbnail)?.let { current.updateThumbnail(it) }
                adapter.updateThumbnail(current)''')

def verify(root):
    app=root/'app/src/main/java/com/phlox/tvwebbrowser'
    common=root/'app/common/src/main/java/com/phlox/tvwebbrowser'
    nav=(app/'activity/main/SettingsNavigator.kt').read_text()
    assert 'BRIDGE_THUMB_RESOLUTION' in nav and 'BRIDGE_THUMB_DEPTH' in nav and 'BRIDGE_THUMB_QUALITY' in nav
    assert 'p.maxEncodedBytes' in nav and 'p.decodedBytes' in nav
    store=(app/'browser/TabFilesStore.kt').read_text()
    assert 'profile.tag' in store and 'profile.maxEncodedBytes' in store and 'BridgeThumbnailProfile.fromFileName' in store
    assert 'WEBP_LOSSLESS' in store and 'WEBP_LOSSY' in store and 'input.copyTo(it)' in store
    tab=(common/'model/BrowserTab.kt').read_text()
    assert 'hasCurrentProfileThumbnail' in tab and 'thumbnailProfile?.tag != profile.tag' in tab
