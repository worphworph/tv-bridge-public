package com.phlox.tvwebbrowser.browser.adblock

import org.json.JSONArray
import org.json.JSONObject

/** JNI boundary shared by both rendering engines. No Android WebView references. */
internal object BridgeRustNative {
    val available: Boolean = runCatching { System.loadLibrary("tvbridge_adblock") }.isSuccess
    @Volatile var ready: Boolean = false
        private set
    @Volatile var lastError: String? = if (available) null else "native_library_unavailable"
        private set

    // Only resolved, bounded filter-list text from trusted list loader.
    @Synchronized fun install(lists: JSONArray): Boolean {
        if (!available) return false
        val result = call { nativeInstall(lists.toString()) }
        val success = result.optBoolean("ready")
        if (success) ready = true // failed refresh keeps last good generation
        lastError = if (success) null else result.optString("error", "install_failed")
        return success
    }
    @Volatile var snapshotStatus: JSONObject? = null
        private set
    @Synchronized fun installSnapshot(root: java.io.File, manifest: JSONObject): Boolean {
        if (!available) return false
        val result = call { nativeInstallSnapshot(root.canonicalPath, manifest.toString()) }
        val success = result.optBoolean("ready")
        if (success) {
            ready = true
            snapshotStatus = result
        }
        lastError = if (success) null else result.optString("error", "snapshot_failed")
        return success
    }
    @Synchronized fun clear(): Boolean {
        if (!available) return false
        val success = runCatching { nativeClear() }.getOrDefault(false)
        if (success) {
            ready = false
            snapshotStatus = null
            lastError = null
        } else lastError = "native_clear_failed"
        return success
    }
    fun check(url: String, source: String, type: String, method: String): Boolean =
        ready && runCatching { nativeCheck(url, source, type, method) }.getOrDefault(false)
    fun checkTypes(url: String, source: String, types: Int, method: String): Boolean =
        ready && runCatching { nativeCheckTypes(url, source, types, method) }.getOrDefault(false)
    fun checkOutcome(url: String, source: String, type: String, method: String): Int =
        if(ready) runCatching { nativeCheckOutcome(url,source,type,method) }.getOrDefault(-1) else -1
    fun checkTypesOutcome(url: String, source: String, types: Int, method: String): Int =
        if(ready) runCatching { nativeCheckTypesOutcome(url,source,types,method) }.getOrDefault(-1) else -1
    fun explain(url: String, source: String, type: String, method: String): JSONObject =
        call { nativeExplain(url, source, type, method) }
    // Only the renderer's navigation adapter calls this. Never expose generated
    // code to TV Bridge remote actions, logs or page-accessible native interfaces.
    fun scriptlet(url: String): String =
        if (ready) call { nativeScriptlet(url) }.optString("script").takeIf { it.length <= 262144 }.orEmpty() else ""
    fun cosmetic(url: String): JSONObject = call { nativeCosmetic(url) }
    fun generic(url: String, classes: List<String>, ids: List<String>): JSONObject =
        call { nativeGeneric(url, JSONObject().put("classes", JSONArray(classes))
            .put("ids", JSONArray(ids)).toString()) }
    private inline fun call(block: () -> String?): JSONObject {
        if (!available) return JSONObject().put("error", "native_library_unavailable")
        return runCatching { JSONObject(block() ?: error("empty_result")) }
            .getOrElse { JSONObject().put("error", "native_call_failed") }
    }

    @JvmStatic private external fun nativeInstallSnapshot(root: String, input: String): String?
    @JvmStatic private external fun nativeClear(): Boolean
    @JvmStatic private external fun nativeInstall(input: String): String?
    @JvmStatic private external fun nativeCheck(url: String, source: String, type: String, method: String): Boolean
    @JvmStatic private external fun nativeCheckTypes(url: String, source: String, types: Int, method: String): Boolean
    @JvmStatic private external fun nativeCheckOutcome(url: String, source: String, type: String, method: String): Int
    @JvmStatic private external fun nativeCheckTypesOutcome(url: String, source: String, types: Int, method: String): Int
    @JvmStatic private external fun nativeExplain(url: String, source: String, type: String, method: String): String?
    @JvmStatic private external fun nativeScriptlet(url: String): String?
    @JvmStatic private external fun nativeCosmetic(url: String): String?
    @JvmStatic private external fun nativeGeneric(url: String, input: String): String?
}
