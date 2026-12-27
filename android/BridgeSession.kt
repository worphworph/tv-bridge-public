package com.phlox.tvwebbrowser.activity.main

import android.content.Context
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.supervisorScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.URI
import java.net.URL
import javax.net.ssl.HttpsURLConnection

/** Opt-in foreground commands, bounded receipts and explicit media-only mode. */
internal class BridgeSession(private val context: Context) {
    companion object {
        @Volatile var lastStatus: String = "Nie wykonano jeszcze próby połączenia"
            private set
        // A cancelled owner must finish cleanup before a replacement can claim work.
        private val transportOwner = Mutex()
        @Volatile private var liveGeneration = 0L
        @Volatile private var liveMode = "inactive"
        @Volatile private var lastLivePoll = 0L
        @Volatile private var operationRunning = false
        fun liveStatus(): String {
            val at = lastLivePoll
            val age = if (at > 0L) (android.os.SystemClock.elapsedRealtime() - at).coerceAtLeast(0L) / 1000L else null
            val suffix = age?.let { " (ostatnia odpowiedź: ${it} s temu)" }.orEmpty()
            return when {
                liveMode == "inactive" -> "Sterowanie nieaktywne — wróć do głównego okna przeglądarki" + suffix
                liveMode == "disabled" -> "Integracja wyłączona"
                liveMode == "unconfigured" -> "Brak konfiguracji"
                operationRunning -> "Wykonywanie polecenia; dostępność może być ograniczona" + suffix
                liveMode == "paused" -> "Sterowanie wstrzymane przez stan przeglądarki" + suffix
                liveMode == "error" -> "Błąd sesji sterowania" + suffix
                age == null || age > 15 -> "Brak świeżego potwierdzenia sesji" + suffix
                liveMode == "local_blocked" -> "Sterowanie wstrzymane przez lokalne okno"
                liveMode == "files_only" -> "Połączenie aktywne — odbiór plików w tle" + suffix
                liveMode == "media" -> "Sesja aktywna — tylko sterowanie multimediami" + suffix
                liveMode == "normal" -> "Sesja sterowania aktywna" + suffix
                else -> "Oczekiwanie na sesję"
            }
        }
    }
    private class HttpFailure(val code: Int) : Exception("HTTP $code")
    private fun describe(e: Exception): String = when (e) {
        is HttpFailure -> when (e.code) {
            401, 403 -> "HTTP ${e.code}: serwer odrzucił token urządzenia"
            404 -> "HTTP 404: nie znaleziono adresu serwera"
            503 -> "HTTP 503: błąd serwera lub magazynu danych"
            else -> "HTTP ${e.code}: błąd serwera"
        }
        is java.net.UnknownHostException -> "Nie można odnaleźć serwera (DNS)"
        is java.net.SocketTimeoutException -> "Przekroczono czas połączenia"
        is javax.net.ssl.SSLException -> "Błąd bezpiecznego połączenia TLS"
        is java.net.ConnectException -> "Nie można połączyć się z serwerem"
        else -> "Błąd połączenia: ${e.javaClass.simpleName}"
    }
    suspend fun test(cfg: BridgeConfig): String = try {
        val result = withContext(Dispatchers.IO) {
            request(cfg, "/device/poll", JSONObject().put("diagnostic", true))
        }
        if (result.optBoolean("diagnostic_ok")) "Test serwera poprawny: token i magazyn danych działają. To nie potwierdza aktywnej sesji sterowania."
        else "Serwer odpowiedział, ale nie potwierdził testu."
    } catch (e: CancellationException) { throw e }
    catch (e: Exception) { describe(e) }
    private var job: Job? = null
    private var uiJob: Job? = null
    private var currentWake: BridgeWake? = null
    fun signalModeChanged() { currentWake?.signal() }
    fun running(): Boolean = job?.isActive == true
    fun cancelUi() { uiJob?.cancel() }
    private var generation = 0L
    private data class PendingAck(val endpoint: String, val token: String, val payload: JSONObject,
                                  val expires: Long)
    // Activity-instance only: no persistent store of screenshots, page text or credentials.
    private var pendingAck: PendingAck? = null
    private suspend fun flushAck(cfg: BridgeConfig): Boolean {
        val pending = pendingAck ?: return true
        if (pending.endpoint != cfg.endpoint || pending.token != cfg.token ||
            android.os.SystemClock.elapsedRealtime() >= pending.expires) {
            pendingAck = null
            return false
        }
        try {
            withContext(Dispatchers.IO) {
                request(cfg, "/device/ack", pending.payload, 15000)
                if (pending.payload.optString("state") == "completed" &&
                    pending.payload.optJSONObject("result")?.optBoolean("saved") == true)
                    BridgeFiles(context).forgetVerifiedReceipt(pending.payload.optString("id"))
            }
            pendingAck = null
            return true
        } catch (e: HttpFailure) {
            // An expired/replaced command is not safe to replay.
            if (e.code == 409 || e.code == 404 || e.code == 401 || e.code == 403) {
                pendingAck = null
                return false
            }
            throw e
        }
    }
    private suspend fun acknowledge(cfg: BridgeConfig, payload: JSONObject): Boolean {
        pendingAck = PendingAck(cfg.endpoint, cfg.token, payload,
            android.os.SystemClock.elapsedRealtime() + 120000L)
        return flushAck(cfg)
    }
    fun start(scope: CoroutineScope, canNavigate: () -> Boolean, navigate: (String) -> Unit,
              execute: suspend (JSONObject) -> JSONObject, afterAck: () -> Unit = {},
              mediaOnly: () -> Boolean = { false }, filesOnly: () -> Boolean = { false },
              normalMode: () -> Boolean = canNavigate,
              localBlocked: () -> Boolean = { false },
              showInstaller: (android.net.Uri) -> Unit = { BridgeFiles(context).showInstaller(it) }) {
        stop()
        generation = ++liveGeneration
        val thisGeneration = generation
        lastLivePoll = 0L
        operationRunning = false
        val cfg = BridgeConfig.read(context) ?: run { pendingAck = null; liveMode = "unconfigured"; lastStatus = "Brak zapisanej konfiguracji"; return }
        if (!cfg.enabled) { pendingAck = null; liveMode = "disabled"; lastStatus = "Integracja wyłączona"; return }
        liveMode = "starting"
        lastStatus = "Oczekiwanie na aktywną przeglądarkę"
        job = scope.launch {
            transportOwner.withLock {
            var idlePolls = 0
            var failures = 0
            var fastUntil = 0L
            val wake = BridgeWake()
            currentWake = wake
            try {
            while (isActive) {
                try {
                    if (normalMode() || mediaOnly() || filesOnly() || localBlocked()) {
                        wake.ensure(cfg)
                        // Retry acknowledgement, not the original UI operation.
                        if (pendingAck != null) {
                            flushAck(cfg)
                            // Do not replay a delayed external launch after activity/focus changed.
                        }
                        // Read Activity/window state on the main dispatcher.
                        val mode = when {
                            normalMode() -> "normal"
                            mediaOnly() -> "media"
                            localBlocked() -> "local_blocked"
                            filesOnly() -> "files_only"
                            else -> { if (liveGeneration == thisGeneration) liveMode = "paused"; delay(1000); continue }
                        }
                        val pollStarted = android.os.SystemClock.elapsedRealtime()
                        val result = withContext(Dispatchers.IO) { request(cfg, "/device/poll",
                            JSONObject().put("protocol", 15).put("publication_recovery", true).put("native_filters", cfg.browserAiControl).put("native_ui", cfg.browserAiControl).put("native_ui_state", cfg.browserAiControl).put("smart_zoom", cfg.browserAiControl).put("semantic_zoom", cfg.browserAiControl).put("native_ui_workflow", cfg.browserAiControl).put("described_zoom", cfg.browserAiControl).put("mode", mode).put("file_progress", true)) }
                        failures = 0
                        if (liveGeneration == thisGeneration) {
                            lastLivePoll = android.os.SystemClock.elapsedRealtime()
                            liveMode = if (normalMode()) "normal" else if (mediaOnly()) "media" else if (localBlocked()) "local_blocked" else if (filesOnly()) "files_only" else "paused"
                            operationRunning = false
                        }
                        lastStatus = "Połączenie z serwerem działa"
                        val command = result.optJSONObject("command")
                        if (command != null) {
                            if (liveGeneration == thisGeneration) operationRunning = true
                            idlePolls = 0
                            val id = command.optString("id")
                            val validity = command.optLong("valid_for_ms")
                            val deadline = pollStarted + validity
                            fun claimValid() = validity in 1..30_000 && android.os.SystemClock.elapsedRealtime() < deadline
                            command.put("local_claim_deadline", deadline)
                            if (command.has("export")) {
                                val result = if (claimValid() && canNavigate()) {
                                    try {
                                        withContext(Dispatchers.IO) {
                                            BridgeFiles(context).exportFile(command.getJSONObject("export"), { payload ->
                                                request(cfg, "/device/export", payload.put("id", id), 45000)
                                            }) { lastStatus = it }
                                        }
                                    } catch (e: CancellationException) { throw e }
                                    catch (_: Exception) { JSONObject().put("error", "export_failed") }
                                } else JSONObject().put("error", "browser_unavailable")
                                val payload = JSONObject().put("id", id)
                                    .put("state", if (result.optBoolean("exported")) "completed" else "rejected")
                                    .put("result", result)
                                acknowledge(cfg, payload)
                                lastStatus = if (result.optBoolean("exported")) "Plik wysłany do prywatnego magazynu" else "Wysyłanie pliku nie powiodło się"
                                delay(2000)
                                continue
                            }
                            if (command.has("file")) {
                                val receiver = BridgeFiles(context)
                                val receipt = if (claimValid() &&
                                    (if (command.getJSONObject("file").optBoolean("install")) canNavigate() else normalMode() || filesOnly())) {
                                    try {
                                        withContext(Dispatchers.IO) {
                                            receiver.receive(cfg, id, command.getJSONObject("file"), reportProgress = { payload ->
                                                bridgeTransferRetry {
                                                    try { request(cfg, "/device/file-progress", payload, 15000) }
                                                    catch (e: HttpFailure) { throw bridgeTransferHttpError(e.code) }
                                                }
                                            }) { lastStatus = it }
                                        }
                                    } catch (e: CancellationException) { throw e }
                                    catch (e: Exception) {
                                        val reason = when (e) {
                                            is BridgeTransferFailure -> e.code
                                            is java.net.SocketTimeoutException -> "network_timeout"
                                            is javax.net.ssl.SSLException -> "tls_failure"
                                            is java.io.IOException -> "io_failure"
                                            else -> e.message?.takeIf { it in setOf(
                                                "profile_unavailable", "android_version_unsupported", "invalid_name",
                                                "invalid_metadata", "checksum_mismatch", "apk_signature_or_package_mismatch",
                                                "storage_unavailable", "publish_failed") } ?: "download_failed"
                                        }
                                        lastStatus = "Odbiór pliku nie powiódł się: " + reason
                                        BridgeFiles.Receipt(JSONObject().put("error", reason).put("retries", receiver.retryCount()), null)
                                    }
                                } else BridgeFiles.Receipt(JSONObject().put("error", "browser_unavailable"), null)
                                val payload = JSONObject().put("id", id)
                                    .put("state", if (receipt.result.optBoolean("saved")) "completed" else "rejected")
                                    .put("result", receipt.result)
                                val acknowledged = acknowledge(cfg, payload)
                                if (receipt.result.optBoolean("saved")) {
                                    lastStatus = "Zapisano: " + receipt.result.optString("name")
                                    if (canNavigate()) android.widget.Toast.makeText(context, lastStatus, android.widget.Toast.LENGTH_LONG).show()
                                }
                                receipt.installer?.let { if (acknowledged && canNavigate()) showInstaller(it) }
                                delay(2000)
                                continue
                            }
                            if (command.has("steps")) {
                                val valid = claimValid() && (normalMode() || mediaOnly())
                                val executionStart = android.os.SystemClock.elapsedRealtime()
                                val outcome = if (valid) {
                                    try {
                                        supervisorScope {
                                            val task = async { execute(command) }
                                            uiJob = task
                                            try { task.await() } finally { if (uiJob === task) uiJob = null }
                                        }
                                    }
                                    catch (e: CancellationException) {
                                        if (!currentCoroutineContext().isActive) throw e
                                        JSONObject().put("error", "ui_interrupted").also { interrupted ->
                                            command.optJSONArray("local_partial_results")?.let { rows ->
                                                interrupted.put("results", rows)
                                                    .put("remaining_steps", command.getJSONArray("steps").length() - rows.length())
                                                    .put("stop_reason", "ui_interrupted")
                                            }
                                        }
                                    }
                                    catch (_: Exception) { JSONObject().put("error", "execution_failed") }
                                } else JSONObject().put("error", "browser_unavailable")
                                outcome.put("timing", JSONObject().put("native_execution_ms", android.os.SystemClock.elapsedRealtime() - executionStart))
                                val payload = JSONObject().put("id", id)
                                    .put("state", if (outcome.has("error")) "rejected" else "completed")
                                    .put("result", outcome)
                                val acknowledged = acknowledge(cfg, payload)
                                if (acknowledged && canNavigate()) {
                                    afterAck()
                                    // A completed UI command often has a dependent follow-up.
                                    // Recheck foreground state at the top of the loop; never replay.
                                    fastUntil = android.os.SystemClock.elapsedRealtime() + 8000L
                                    continue
                                }
                                delay(2000)
                                continue
                            }
                            val url = command.optString("url")
                            val valid = claimValid() && validPage(url)
                            val state = if (valid && canNavigate()) {
                                try { navigate(url); "navigation_requested" } catch (_: Exception) { "rejected" }
                            } else "rejected"
                            acknowledge(cfg, JSONObject().put("id", id).put("state", state))
                        } else idlePolls = (idlePolls + 1).coerceAtMost(3)
                    } else {
                        if (liveGeneration == thisGeneration) { liveMode = "paused"; operationRunning = false }
                        wake.disconnect()
                    }
                    // Keep the 25s server presence lease safe. Wake remains a hint, never a claim.
                    // Fall back to frequent HTTP checks when the socket is unavailable.
                    wake.await(when {
                        idlePolls >= 3 && wake.isConnected() -> 15000L
                        idlePolls >= 3 -> 5000L
                        idlePolls > 0 && android.os.SystemClock.elapsedRealtime() < fastUntil && canNavigate() -> 750L
                        else -> 2000L
                    })
                } catch (e: CancellationException) { throw e }
                catch (e: Exception) {
                    wake.disconnect()
                    if (liveGeneration == thisGeneration) { liveMode = "error"; operationRunning = false }
                    lastStatus = describe(e)
                    android.util.Log.w("TVBridge", lastStatus)
                    fastUntil = 0L
                    failures = (failures + 1).coerceAtMost(4)
                    delay((2000L shl failures).coerceAtMost(30000L))
                }
            }
            } finally {
                wake.disconnect()
                if (currentWake === wake) currentWake = null
                if (liveGeneration == thisGeneration) { liveMode = "inactive"; operationRunning = false }
            }
            }
        }
    }
    fun stop() {
        if (generation != 0L && liveGeneration == generation) {
            liveGeneration++
            liveMode = "inactive"
            operationRunning = false
        }
        cancelUi()
        job?.cancel(); job = null
    }
    private fun request(cfg: BridgeConfig, path: String, body: JSONObject, timeout: Int = 4000): JSONObject {
        val c = URL(cfg.endpoint + path).openConnection() as HttpsURLConnection
        try {
            c.requestMethod = "POST"
            c.instanceFollowRedirects = false
            c.connectTimeout = 4000
            c.readTimeout = timeout
            c.useCaches = false
            c.doOutput = true
            c.setRequestProperty("Authorization", "Bearer " + cfg.token)
            c.setRequestProperty("Content-Type", "application/json")
            val bytes = body.toString().toByteArray(Charsets.UTF_8)
            c.setFixedLengthStreamingMode(bytes.size)
            c.outputStream.use { it.write(bytes) }
            val code = c.responseCode
            if (code != 200) throw HttpFailure(code)
            val response = c.inputStream.use { input ->
                val output = java.io.ByteArrayOutputStream()
                val buffer = ByteArray(2048)
                while (true) {
                    val n = input.read(buffer)
                    if (n < 0) break
                    check(output.size() + n <= if (path == "/device/poll") 550000 else 16384)
                    output.write(buffer, 0, n)
                }
                output.toString("UTF-8")
            }
            return JSONObject(response)
        } finally { c.disconnect() }
    }
    internal fun validPage(s: String): Boolean = runCatching {
        val u = URI(s)
        s.length <= 2048 && u.scheme in listOf("http", "https") && !u.host.isNullOrBlank() && u.userInfo == null
    }.getOrDefault(false)
}
