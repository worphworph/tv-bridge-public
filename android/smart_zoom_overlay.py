"""Explicit one-shot smart fit for Chromium; no changes to manual zoom steps."""
from pathlib import Path
def once(s,old,new):
    assert s.count(old)==1,(old[:100],s.count(old))
    return s.replace(old,new)

def apply(root,here):
    pkg=root/'app/src/main/java/com/phlox/tvwebbrowser'
    for name in ('BridgeSmartZoomPolicy.kt','BridgeSmartZoom.kt'):
        (pkg/'activity/main'/name).write_text((here/name).read_text())
    test=root/'app/src/test/java/com/phlox/tvwebbrowser/activity/main/BridgeSmartZoomPolicyTest.kt'
    test.write_text((here/'BridgeSmartZoomPolicyTest.kt').read_text())
    engine=pkg/'webengine/webview/WebViewWebEngine.kt'
    engine.write_text(once(engine.read_text(),
        '    override suspend fun bridgeDocument(request: org.json.JSONObject): org.json.JSONObject {',
        '''    internal suspend fun bridgeZoomFit(expectedUrl:String,target:String,selection:org.json.JSONObject?,stillAllowed:()->Boolean):org.json.JSONObject {
        val view=webView ?: return org.json.JSONObject().put("state","rejected").put("error","document_unavailable")
        val epoch=bridgeContextEpoch
        val logical=tab.url
        val physical=view.url
        val width=view.width
        val height=view.height
        fun valid()=stillAllowed() && webView===view && view.isAttachedToWindow && view.isShown &&
            view.width==width && view.height==height && width>0 && height>0 &&
            view.url==physical && tab.url==logical && tab.selected && !tab.incognito && !tab.loading &&
            bridgeContextEpoch==epoch && androidx.core.view.ViewCompat.getRootWindowInsets(view)?.isVisible(
                androidx.core.view.WindowInsetsCompat.Type.ime()) != true
        return com.phlox.tvwebbrowser.activity.main.BridgeSmartZoom.fit(view,expectedUrl,target,selection,::valid,::bridgeDocument)
    }

    override suspend fun bridgeDocument(request: org.json.JSONObject): org.json.JSONObject {'''))
    # Hostless generated tabs previously took the native zoomIn/out branch
    # which never invoked the observer callback. Use the same pinch and report
    # its measured visual ratio, without adding a stored host zoom.
    controller=pkg/'browser/BrowserController.kt'
    s=controller.read_text()
    for method,zoom_in in (('zoomIn','true'),('zoomOut','false')):
        old='    fun '+method+'(tab: BrowserTab, onZoom: (Int) -> Unit) {\n        val engine = tab.webEngine'
        new=old+'''
        if (engine is com.phlox.tvwebbrowser.webengine.webview.WebViewWebEngine &&
            com.phlox.tvwebbrowser.BridgeGeneratedPreview.isUrl(tab.url)) {
            engine.zoomVisually(zoomIn = '''+zoom_in+''') { measured ->
                if (measured != null) onZoom((100 * measured).roundToInt())
            }
            return
        }'''
        s=once(s,old,new)
    controller.write_text(s)
    # Generated documents deliberately do not expose the page-world TVBroZoom
    # bridge. Preserve manual pinch zoom, but observe its real scale locally.
    zoom=pkg/'webengine/webview/WebViewPageZoom.kt'
    zoom.write_text(once(zoom.read_text(),
        'if (!disposed) webView.evaluateJavascript("window.tvBroPageZoomApi ? window.tvBroPageZoomApi.visualZoom() : null") {',
        '''if (!disposed) webView.evaluateJavascript(if (enableBridges)
                "window.tvBroPageZoomApi ? window.tvBroPageZoomApi.visualZoom() : null"
                else "(function(){var v=window.visualViewport,d=document.documentElement;return window===window.top&&v&&d&&v.width>0&&d.clientWidth>0?d.clientWidth/v.width:null})()") {'''))
