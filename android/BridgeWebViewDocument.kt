package com.phlox.tvwebbrowser.activity.main

import android.net.Uri
import android.webkit.WebView
import androidx.webkit.JavaScriptReplyProxy
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject

/** An isolated click reply may survive a hash-only navigation in the exact same document.
 * No cross-origin, path, query, read, login or other action relaxation.
 */
internal fun bridgeDocumentReplyUrlMatches(action:String, expected:String, current:String?):Boolean =
    current == expected || (action == "click" && current != null &&
        expected.substringBefore('#') == current.substringBefore('#'))

/** Only the engine-specific transport differs. Never expose a native bridge in the page world. */
internal class BridgeWebViewDocument(private val view: WebView, private val privateDocument:Boolean=false) {
    companion object {
        // UI-thread only; loaded once, and only when Chromium creates its first document adapter.
        private var documentSource: String? = null
    }
    private var port: JavaScriptReplyProxy? = null
    private var pending: Pending? = null
    private data class Pending(val id: String, val port: JavaScriptReplyProxy,
        val url: String, val action:String, val reply: CompletableDeferred<JSONObject>)
    private var supported = false
    private var disposed = false
    private var listenerWorld: androidx.webkit.JavaScriptExecutionWorld? = null
    private var documentScript: androidx.webkit.ScriptHandler? = null
    private fun error(code: String, delivery: String = "not_dispatched") =
        JSONObject().put("error", code).put("delivery", delivery)
    private fun origin(uri: Uri): String? {
        val scheme = uri.scheme?.lowercase() ?: return null
        if (scheme != "https" && scheme != "http") return null
        val host = uri.host?.lowercase() ?: return null
        val port = if (uri.port == -1) (if (scheme == "https") 443 else 80) else uri.port
        return "$scheme://$host:$port"
    }
    init {
        // No page-world fallback on providers without isolated execution.
        if (WebViewFeature.isFeatureSupported(WebViewFeature.JS_INJECTION_IN_FRAME_AND_WORLD)) {
            try {
                val source = documentSource ?: view.context.assets.open("tvbridge/document.js").bufferedReader().use { it.readText() }.also { documentSource = it }
                val world = WebViewCompat.getExecutionWorld(view, "TVBridgeIsolated")
                val origins = setOf("*")
                listenerWorld = world
                WebViewCompat.addWebMessageListener(view, "TVBridgeDocumentPort", origins, world) {
                        sender, message, sourceOrigin, isMainFrame, replyProxy ->
                    if (!disposed && sender === view && isMainFrame && origin(sourceOrigin) != null &&
                        origin(sourceOrigin) == view.url?.let { origin(Uri.parse(it)) }) {
                        val raw = try { message.data } catch (_: Exception) { null }
                        if (raw != null && raw.toByteArray(Charsets.UTF_8).size <= 32000) {
                            val json = try { JSONObject(raw) } catch (_: Exception) { null }
                            if (json != null) {
                                if (json.optBoolean("tvBridgeReady")) {
                                    invalidate()
                                    port = replyProxy
                                } else {
                                    val p = pending
                                    if (p != null && p.port == replyProxy && bridgeDocumentReplyUrlMatches(p.action,p.url,view.url) &&
                                        p.id == json.optString("tvBridgeReply")) {
                                        val result = json.optJSONObject("result")
                                        if (result != null && result.toString().toByteArray(Charsets.UTF_8).size <= 28000)
                                            p.reply.complete(result)
                                        else p.reply.complete(error("response_too_large", "unknown"))
                                    }
                                }
                            }
                        }
                    }
                }
                documentScript = WebViewCompat.addJavaScriptOnEvent(view, source, WebViewCompat.INJECTION_EVENT_DOCUMENT_END, origins, world)
                supported = true
            } catch (_: Exception) {
                // Unsupported/broken provider must never fall back to untrusted page JS.
                close()
            }
        }
    }
    fun close(nativeAllowed: Boolean = true) {
        if (disposed) return
        disposed = true
        supported = false
        invalidate()
        if (nativeAllowed) documentScript?.let { runCatching { it.remove() } }
        documentScript = null
        if (nativeAllowed) listenerWorld?.let { world ->
            runCatching { WebViewCompat.removeWebMessageListener(view, world, "TVBridgeDocumentPort") }
        }
        listenerWorld = null
    }
    fun invalidate() {
        pending?.reply?.complete(error("page_changed", "unknown"))
        pending = null
        port = null
    }
    suspend fun request(request: JSONObject): JSONObject {
        if (!supported) return error("unsupported_engine")
        // Same mode boundary as Gecko. The adapter is available only in the
        // isolated execution world; there is never a page-world credential fallback.
        val action=request.optString("action")
        val privateKeyAction=action in setOf("prepare_api_key","local_api_key","prepare_api_keys","local_api_keys")
        if(privateDocument!=privateKeyAction)return error("document_unavailable")
        if((privateKeyAction||action in setOf("prepare_login","local_login")) &&
            !request.optString("expected_url").startsWith("https://",ignoreCase=true))return error("document_unavailable")
        val url = view.url ?: return error("document_unavailable")
        if (request.optString("expected_url") != url || origin(Uri.parse(url)) == null)
            return error("page_changed")
        val currentPort = port ?: return error("document_unavailable")
        if (pending != null) return error("document_busy")
        val p = Pending(java.util.UUID.randomUUID().toString(), currentPort, url, action, CompletableDeferred())
        pending = p
        return try {
            request.put("request_id", p.id)
            currentPort.postMessage(JSONObject().put("tvBridgeRequest", request).toString())
            withTimeoutOrNull(2500) { p.reply.await() } ?: error("document_timeout", "unknown")
        } catch (e: CancellationException) { throw e }
        catch (_: Exception) { error("document_dispatch_failed", "unknown") }
        finally { if (pending === p) pending = null }
    }
}
