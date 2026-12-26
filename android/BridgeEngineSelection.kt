package com.phlox.tvwebbrowser.activity.main

import android.app.Activity
import android.content.Context
import android.os.Build
import android.webkit.WebView
import android.widget.Toast

/** Single choice per process; never instantiates WebView to inspect its package. */
internal object BridgeEngineSelection {
    const val GECKO = "gecko"
    const val CHROMIUM = "chromium"
    private const val WEBVIEW_CLASS = "com.phlox.tvwebbrowser.webengine.webview.WebViewWebEngine"
    private const val GECKO_CLASS = "com.phlox.tvwebbrowser.webengine.gecko.GeckoWebEngine"
    private fun prefs(context: Context) = context.getSharedPreferences("tv_bridge_engine_v1", Context.MODE_PRIVATE)
    var active: String = GECKO
        private set
    private var notice: String? = null
    private var dualEnabled = true
    private var diagnosticContext: Context? = null
    private val lifecycleEvents = java.util.ArrayDeque<org.json.JSONObject>()
    private const val MAX_EVENTS = 48
    private fun diagnosticPrefs(context: Context) =
        context.getSharedPreferences("tv_bridge_lifecycle_v1", Context.MODE_PRIVATE)
    @Synchronized private fun initializeDiagnostics(context: Context) {
        if (diagnosticContext != null) return
        diagnosticContext = context.applicationContext
        runCatching {
            val previous = org.json.JSONArray(diagnosticPrefs(context).getString("events", "[]"))
            for (i in maxOf(0, previous.length() - MAX_EVENTS) until previous.length())
                previous.optJSONObject(i)?.let { lifecycleEvents.addLast(it) }
        }
        logLifecycle("process_start")
    }
    private fun eventsJson(): org.json.JSONArray = org.json.JSONArray().apply {
        lifecycleEvents.forEach { put(it) }
    }
    // Fixed names only, no URLs, page contents, input values, or credentials.
    fun logTestAction(action: String, phase: String) {
        if (action in setOf("tabs.open_state", "tabs.open", "tabs.select", "tabs.close",
                "page.current", "page.inspect", "page.state", "page.reload_state",
                "browser.site_settings", "media.status", "page.reload", "page.wait_ready", "video.panel")) logLifecycle("command:$action:$phase")
    }
    // Bounded protobuf reader for Android's native tombstone schema. Only the crashed
    // thread's library basenames, relative PCs and symbol names leave the device.
    // Never emit registers, memory, command lines, logs, abort messages or file paths.
    private data class TraceField(val number: Int, val value: Long = 0, val bytes: ByteArray? = null)
    private fun traceFields(data: ByteArray): List<TraceField> {
        var at = 0
        fun varint(): Long {
            var value = 0L
            for (shift in 0..63 step 7) {
                require(at < data.size)
                val b = data[at++].toInt() and 255
                value = value or ((b and 127).toLong() shl shift)
                if (b and 128 == 0) return value
            }
            error("invalid_varint")
        }
        val fields = ArrayList<TraceField>()
        while (at < data.size) {
            require(fields.size < 30000)
            val tag = varint()
            val number = (tag ushr 3).toInt()
            require(number > 0)
            when ((tag and 7).toInt()) {
                0 -> fields.add(TraceField(number, varint()))
                1, 5 -> {
                    val n = if (tag and 7 == 1L) 8 else 4
                    require(n <= data.size - at); at += n
                }
                2 -> {
                    val n = varint()
                    require(n in 0L..(data.size-at).toLong())
                    val end = at + n.toInt()
                    fields.add(TraceField(number, bytes = data.copyOfRange(at, end)))
                    at = end
                }
                else -> error("unsupported_wire_type")
            }
        }
        return fields
    }
    private fun nativeTrace(info: android.app.ApplicationExitInfo): org.json.JSONObject {
        val result = org.json.JSONObject().put("pid", info.pid)
        if (Build.VERSION.SDK_INT < 31) return result.put("state", "requires_android_12")
        return runCatching {
            val data = info.traceInputStream?.use { input ->
                val output = java.io.ByteArrayOutputStream()
                val buffer = ByteArray(16384)
                while (true) {
                    val n = input.read(buffer)
                    if (n < 0) break
                    require(n > 0 && output.size() + n <= 2*1024*1024)
                    output.write(buffer, 0, n)
                }
                output.toByteArray()
            } ?: return result.put("state", "not_available")
            val top = traceFields(data)
            val tid = top.firstOrNull { it.number == 6 }?.value ?: return result.put("state", "thread_missing")
            val thread = top.asSequence().filter { it.number == 16 }.mapNotNull { it.bytes }
                .map(::traceFields).firstOrNull { fields ->
                    fields.firstOrNull { it.number == 1 }?.value == tid
                }?.firstOrNull { it.number == 2 }?.bytes ?: return result.put("state", "thread_missing")
            val frames = org.json.JSONArray()
            traceFields(thread).filter { it.number == 4 }.take(16).forEach { field ->
                val parts = traceFields(field.bytes ?: return@forEach)
                fun str(id: Int) = parts.firstOrNull { it.number == id }?.bytes?.toString(Charsets.UTF_8).orEmpty()
                val file = str(6).substringAfterLast('/').take(100)
                    .takeIf { it.matches(Regex("[A-Za-z0-9._!+-]+")) }.orEmpty()
                val symbol = str(4).take(100)
                    .takeIf { it.matches(Regex("[A-Za-z0-9_:.$<>(), *&~+-]+")) }.orEmpty()
                val pc = parts.firstOrNull { it.number == 1 }?.value ?: 0L
                frames.put(org.json.JSONObject().put("library", file)
                    .put("relative_pc", java.lang.Long.toHexString(pc)).put("symbol", symbol))
            }
            result.put("state", if (frames.length() > 0) "available" else "no_frames").put("frames", frames)
        }.getOrElse { result.put("state", "unreadable_or_too_large") }
    }
    @Synchronized fun panelCheckpoint(stage: String) {
        // Only fixed internal labels, synchronously retained across native process death.
        if (stage in setOf("offer", "offer_done", "engage", "cursor_cancelled",
                "page_covered", "engage_done", "close", "close_done")) logLifecycle("drawer:$stage")
    }
    suspend fun lifecycleDiagnostics(): org.json.JSONObject =
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            val events = synchronized(this@BridgeEngineSelection) { eventsJson() }
            val exits = org.json.JSONArray()
            var trace: org.json.JSONObject? = null
            val context = diagnosticContext
            if (context != null && Build.VERSION.SDK_INT >= 30) runCatching {
                val manager = context.getSystemService(android.app.ActivityManager::class.java)
                manager?.getHistoricalProcessExitReasons(context.packageName, 0, 12)?.forEach {
                    if (trace == null && it.reason == android.app.ApplicationExitInfo.REASON_CRASH_NATIVE &&
                        it.processName == context.packageName) trace = nativeTrace(it)
                    exits.put(org.json.JSONObject().put("pid", it.pid).put("timestamp_ms", it.timestamp)
                        .put("reason", it.reason).put("status", it.status).put("importance", it.importance))
                }
            }
            org.json.JSONObject().put("pid", android.os.Process.myPid()).put("engine", active)
                .put("events", events).put("recent_process_exits", exits)
                .put("exit_info_supported", Build.VERSION.SDK_INT >= 30)
                .put("native_trace", trace ?: org.json.JSONObject.NULL)
        }
    fun label(engine: String) = if (engine == CHROMIUM) "Chromium (Android System WebView)" else "GeckoView"
    fun providerVersion(): String? {
        if (Build.VERSION.SDK_INT < 26) return null
        return try {
            WebView.getCurrentWebViewPackage()?.let { "${it.packageName}:${it.versionName}" }
        } catch (_: Exception) { null }
    }
    fun choose(context: Context, engine: String): Boolean {
        if (!dualEnabled || (engine != GECKO && engine != CHROMIUM)) return false
        if (engine == CHROMIUM && providerVersion() == null) return false
        return prefs(context).edit().putString("engine", engine).commit()
    }
    fun resolve(requested: String?, providerAvailable: Boolean): String =
        if (requested == CHROMIUM && providerAvailable) CHROMIUM else GECKO
    fun startupClass(context: Context, defaultClass: String): String {
        initializeDiagnostics(context)
        // The Gecko-included private APK is the only dual-engine variant.
        dualEnabled = defaultClass == GECKO_CLASS
        if (!dualEnabled) {
            active = CHROMIUM
            return defaultClass
        }
        val prefs = prefs(context)
        if (prefs.getBoolean("recovered_webview", false)) {
            notice = "Chromium could not initialize. Returned to GeckoView."
            prefs.edit().remove("recovered_webview").apply()
        }
        val requested = prefs.getString("engine", GECKO)
        val version = if (requested == CHROMIUM) providerVersion() else null
        active = resolve(requested, version != null)
        if (requested == CHROMIUM && active == GECKO) {
            prefs.edit().putString("engine", GECKO).apply()
            notice = "Android System WebView unavailable. Using GeckoView."
        } else if (active == CHROMIUM && version != null) {
            val previous = prefs.getString("webview_version", null)
            if (previous != null && previous != version) notice = "Android System WebView updated: $version"
            prefs.edit().putString("webview_version", version).apply()
        }
        logLifecycle("engine_selected")
        return if (active == CHROMIUM) WEBVIEW_CLASS else GECKO_CLASS
    }
    /** Called only on failure to initialize/create a Chromium view, never on a page error. */
    fun recoverFromWebViewFailure(activity: Activity): Boolean {
        if (!dualEnabled || active != CHROMIUM || activity !is MainActivity || activity.isFinishing) return false
        logLifecycle("webview_initialization_recovery")
        if (!prefs(activity).edit().putString("engine", GECKO)
                .putBoolean("recovered_webview", true).commit()) return false
        com.phlox.tvwebbrowser.TVBro.exitProcessAfterMainActivityFinish(restartMainActivity = true)
        activity.finish()
        return true
    }
    fun documentSupportLabel(): String {
        if (active != CHROMIUM) return ""
        val supported = runCatching {
            androidx.webkit.WebViewFeature.isFeatureSupported(
                androidx.webkit.WebViewFeature.JS_INJECTION_IN_FRAME_AND_WORLD)
        }.getOrDefault(false)
        return if (supported) " · Isolated document API available"
            else " · Remote document controls unavailable; update System WebView"
    }
    @Synchronized fun logLifecycle(event: String) {
        android.util.Log.i("TVBridgeLifecycle", "engine=$active event=$event")
        while (lifecycleEvents.size >= MAX_EVENTS) lifecycleEvents.removeFirst()
        lifecycleEvents.addLast(org.json.JSONObject().put("event", event.take(100))
            .put("pid", android.os.Process.myPid()).put("engine", active)
            .put("timestamp_ms", System.currentTimeMillis())
            .put("elapsed_ms", android.os.SystemClock.elapsedRealtime()))
        // Persist only on lifecycle/renderer events. Command trace remains in memory
        // until a lifecycle transition, so normal browsing does not write per request.
        if (!event.startsWith("command:")) diagnosticContext?.let { context ->
            runCatching {
                val edit = diagnosticPrefs(context).edit().putString("events", eventsJson().toString())
                if (event.startsWith("drawer:")) edit.commit() else edit.apply()
            }
        }
    }
    fun showNotice(activity: Activity) {
        val message = notice ?: return
        notice = null
        Toast.makeText(activity, message, Toast.LENGTH_LONG).show()
    }
}
