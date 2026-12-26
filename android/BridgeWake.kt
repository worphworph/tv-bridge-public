package com.phlox.tvwebbrowser.activity.main

import android.os.SystemClock
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import java.util.concurrent.TimeUnit

/** A wake hint never contains a command. Existing authenticated HTTP poll claims it. */
internal class BridgeWake {
    companion object {
        private val client = OkHttpClient.Builder()
            .followRedirects(false).followSslRedirects(false)
            .connectTimeout(4, TimeUnit.SECONDS)
            .pingInterval(15, TimeUnit.SECONDS)
            .build()
    }
    private val hints = Channel<Unit>(Channel.CONFLATED)
    private var socket: WebSocket? = null
    private var generation = 0L
    private var retryAt = 0L
    private var failures = 0
    private var connected = false

    @Synchronized fun ensure(cfg: BridgeConfig) {
        // Only the HTTPS root endpoint explicitly configured and saved on this device.
        // No factory token, redirects, or fallback to a hardcoded host.
        if (!BridgeConfig.valid(cfg.endpoint, cfg.token) || !cfg.enabled || socket != null ||
            SystemClock.elapsedRealtime() < retryAt) return
        val epoch = ++generation
        val endpoint = cfg.endpoint.trimEnd('/')
        val request = Request.Builder().url("wss://" + endpoint.removePrefix("https://") + "/device/wake")
            .header("Authorization", "Bearer " + cfg.token).build()
        socket = client.newWebSocket(request, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                synchronized(this@BridgeWake) {
                    if (epoch != generation) { webSocket.cancel(); return }
                    connected = true
                    failures = 0
                    hints.trySend(Unit)
                }
            }
            override fun onMessage(webSocket: WebSocket, text: String) {
                synchronized(this@BridgeWake) {
                    if (epoch == generation && text == "wake") hints.trySend(Unit)
                }
            }
            override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                webSocket.close(1000, null)
                failed(epoch)
            }
            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) = failed(epoch)
            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) = failed(epoch)
        })
    }
    @Synchronized private fun failed(epoch: Long) {
        if (epoch != generation) return
        generation++
        socket = null
        connected = false
        failures = (failures + 1).coerceAtMost(5)
        retryAt = SystemClock.elapsedRealtime() + (1000L shl failures).coerceAtMost(30000L)
        // Return to ordinary polling; do not replay a claimed command.
        hints.trySend(Unit)
    }
    @Synchronized fun isConnected(): Boolean = connected && socket != null
    fun signal() { hints.trySend(Unit) }

    suspend fun await(timeoutMs: Long) {
        withTimeoutOrNull(timeoutMs) { hints.receive() }
    }
    @Synchronized fun disconnect() {
        generation++
        socket?.cancel()
        socket = null
        connected = false
        while (hints.tryReceive().isSuccess) {}
    }
}
