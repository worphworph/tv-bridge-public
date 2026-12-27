    // Request/reply bound to the top-frame port of the current document.
    private var bridgePort: WebExtension.Port? = null
    private var bridgeContextEpoch = 0L
    private data class BridgePending(val id: String, val port: WebExtension.Port,
        val reply: kotlinx.coroutines.CompletableDeferred<JSONObject>)
    private var bridgePending: BridgePending? = null

    fun onBridgeReady(port: WebExtension.Port) {
        bridgePending?.reply?.complete(JSONObject().put("error", "page_changed")
            .put("error_stage", if (bridgePort == port) "document_ready_again" else "document_port_replaced")
            .put("delivery", "unknown"))
        bridgePending = null
        bridgePort = port
    }

    fun onBridgeReply(port: WebExtension.Port, message: JSONObject) {
        val pending = bridgePending ?: return
        if (pending.port != port || message.optString("tvBridgeReply") != pending.id) return
        val result = message.optJSONObject("result") ?: return
        if (result.toString().toByteArray(Charsets.UTF_8).size <= 28000) pending.reply.complete(result)
        else pending.reply.complete(JSONObject().put("error", "response_too_large")
            .put("error_stage", "reply_too_large").put("delivery", "unknown"))
    }

    private fun clearBridgeDocument(port: WebExtension.Port? = null) {
        if (port != null && port != bridgePort) return
        bridgePending?.reply?.complete(JSONObject().put("error", "page_changed")
            .put("error_stage", if (port != null) "document_port_disconnected" else "navigation_started")
            .put("delivery", "unknown"))
        bridgePending = null
        bridgePort = null
    }

    override suspend fun bridgeDocument(request: JSONObject): JSONObject {
        val privateKeyAction=request.optString("action") in listOf("prepare_api_key","local_api_key","prepare_api_keys","local_api_keys")
        if (tab.incognito != privateKeyAction || tab.loading || webView?.session != session)
            return JSONObject().put("error", "document_unavailable")
        val port = bridgePort ?: return JSONObject().put("error", "document_unavailable")
        if (bridgePending != null) return JSONObject().put("error", "document_busy")
        val id = java.util.UUID.randomUUID().toString()
        val pending = BridgePending(id, port, kotlinx.coroutines.CompletableDeferred())
        bridgePending = pending
        return try {
            request.put("request_id", id)
            port.postMessage(JSONObject().put("tvBridgeRequest", request))
            kotlinx.coroutines.withTimeoutOrNull(2500) { pending.reply.await() }
                ?: JSONObject().put("error", "document_timeout").put("error_stage", "reply_timeout").put("delivery", "unknown")
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (_: Exception) {
            JSONObject().put("error", "document_dispatch_failed")
                .put("error_stage", "post_message_failed").put("delivery", "unknown")
        } finally {
            if (bridgePending === pending) bridgePending = null
        }
    }

