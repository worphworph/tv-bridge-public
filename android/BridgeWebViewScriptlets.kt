package com.phlox.tvwebbrowser.webengine.webview

import android.net.Uri
import com.phlox.tvwebbrowser.activity.main.BridgeAdMeasure as Measure
import android.webkit.WebView
import androidx.webkit.ScriptHandler
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import com.phlox.tvwebbrowser.webengine.WebEngineFactory
import org.json.JSONObject

/**
 * Main-frame document-start scripts for known navigations. No JavascriptInterface,
 * no remote executable source, no CSP bypass via eval. Called on the UI thread.
 */
internal class BridgeWebViewScriptlets(
    private val view: WebView, private val normalProfile: Boolean, private val topUrl: () -> Uri?
) {
    private var handler: ScriptHandler? = null
    private val supported = WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)

    private var frameHandler: ScriptHandler? = null
    private var frameWindowStarted = 0L
    private var frameRequests = 0
    init {
        if (supported && normalProfile && WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER)) {
            val bundle = runCatching {
                view.context.assets.open("bridge_frame_scriptlets.js").bufferedReader().use { it.readText() }
            }.getOrDefault("")
            if (bundle.isNotBlank() && bundle.length <= 1024 * 1024) {
                runCatching {
                    // Android supplies sourceOrigin/isMainFrame independently of page content.
                    // Wildcard matches are needed for unknown third-party frames, but the
                    // callback is read-only and refuses non-web origins and protected profiles.
                    WebViewCompat.addWebMessageListener(view,"TVBridgeFrameScriptlets",setOf("*")) { _, message, sourceOrigin, isMainFrame, reply ->
                        if (!isMainFrame && runCatching { message.data }.getOrNull() == "frame-v1" &&
                            sourceOrigin.scheme in setOf("http","https") && !sourceOrigin.host.isNullOrEmpty()) {
                            val now = android.os.SystemClock.elapsedRealtime()
                            if (now - frameWindowStarted >= 1000L) {
                                frameWindowStarted = now
                                frameRequests = 0
                            }
                            val top = topUrl()
                            // Bound request amplification; no page-supplied URL or native command.
                            if (top != null && frameRequests < 24) {
                                frameRequests++
                                val code = runCatching {
                                    WebEngineFactory.adBlocker?.frameScriptlet(sourceOrigin,top).orEmpty()
                                }.getOrDefault("")
                                if (code.isNotBlank() && code.length <= 262144) {
                                    runCatching { reply.postMessage(code) }
                                }
                            }
                        }
                    }
                    frameHandler = WebViewCompat.addDocumentStartJavaScript(view,bundle,setOf("*"))
                }.onFailure {
                    runCatching { WebViewCompat.removeWebMessageListener(view,"TVBridgeFrameScriptlets") }
                }
            }
        }
    }

    fun clear() {
        val previous = handler
        handler = null
        if (previous != null) runCatching { previous.remove() }
    }

    fun prepare(url: String?) {
        clear()
        if (!supported || !normalProfile || url.isNullOrEmpty() || url.length > 16384) return
        val uri = Uri.parse(url)
        val scheme = uri.scheme ?: return
        val host = uri.host ?: return
        if (scheme !in setOf("https", "http") || !host.matches(Regex("[A-Za-z0-9.-]{1,253}"))) return
        val port = uri.port
        val origin = "$scheme://$host" + if (port == -1 || scheme == "https" && port == 443 ||
            scheme == "http" && port == 80) "" else ":$port"
        val script = runCatching { WebEngineFactory.adBlocker?.documentStartScriptlet(uri).orEmpty() }.getOrDefault("")
        if (script.isBlank() || script.length > 262144) return
        // The origin rule and top-frame guard keep redirects and subframes from
        // inheriting another page's script. Limit the lifetime of stale handlers.
        val deadline = System.currentTimeMillis() + 30_000L
        val sampleId = Measure.activeId(uri)
        val report = if(sampleId==null) "" else
            "function __tvbReport(k){try{window.TVBroHiding.bridgeDiagnostics(location.href,true," +
                JSONObject.quote(sampleId) + ",k,1)}catch(e){}};"
        val enter = if(sampleId==null) "" else report + "__tvbReport('scriptlet_enter');"
        val returned = if(sampleId==null) "" else "\n__tvbReport('scriptlet_return');"
        val wrapped = "(function(){if(window!==window.top||location.origin!==" +
            JSONObject.quote(origin) + "||Date.now()>" + deadline + ")return;\n" + enter + "\n" + script + returned + "\n})();"
        handler = runCatching {
            WebViewCompat.addDocumentStartJavaScript(view, wrapped, setOf(origin))
        }.getOrNull()
        Measure.record(uri,if(handler!=null) Measure.WEBVIEW_REGISTERED else Measure.WEBVIEW_REGISTER_FAILED)
    }
}
