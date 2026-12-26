package com.phlox.tvwebbrowser.activity.main

import com.phlox.tvwebbrowser.AppContext
import com.phlox.tvwebbrowser.model.BrowserTab
import java.util.WeakHashMap
import android.net.Uri
import org.json.JSONArray
import org.json.JSONObject

/** Event-driven counts, no request paths, no persistence, bounded per tab. */
internal object BridgeAdStats {
    // Persisted normal-profile switches; temporary tests are never persisted.
    const val NETWORK = 1
    const val COSMETIC = 2
    const val POPUP_FILTERS = 4
    const val NAVIGATION = 8
    const val PROCEDURAL_TEXT = 16
    const val SCRIPTLETS = 32
    const val BASIC = NETWORK or COSMETIC or POPUP_FILTERS or NAVIGATION
    const val ALL = BASIC or PROCEDURAL_TEXT or SCRIPTLETS
    private fun now() = android.os.SystemClock.elapsedRealtime()
    private var prefs: android.content.SharedPreferences? = null
    private val policy = BridgeModulePolicy(::now,ALL,ALL) { global, sites ->
        val json=JSONObject().put("global",global).put("sites",JSONObject(sites))
        prefs?.edit()?.putString("settings",json.toString())?.commit() == true
    }
    @Synchronized fun initialize(context: android.content.Context) {
        if(prefs!=null)return
        val storage=context.applicationContext.getSharedPreferences("tv_bridge_adblock_modules_v1",android.content.Context.MODE_PRIVATE)
        prefs=storage
        val json=runCatching { JSONObject(storage.getString("settings","{}") ?: "{}") }.getOrDefault(JSONObject())
        val sites=json.optJSONObject("sites")
        val values=linkedMapOf<String,Int>()
        if(sites!=null) for(key in sites.keys()) {
            if(values.size>=128)break
            val value=sites.optInt(key,-1)
            if(policy.valid(value))values[key]=value
        }
        policy.load(json.optInt("global",ALL),values)
    }
    fun siteHost(uri: Uri?): String? = policy.host(uri?.host)
    private fun protectedProfile() = AppContext.kidsProfile || AppContext.provideConfig().incognitoMode
    fun moduleEnabled(bit: Int, page: Uri? = null): Boolean = (moduleMask(siteHost(page)) and bit) != 0
    fun moduleMask(host: String? = null): Int = if(protectedProfile()) BASIC
        else policy.effective(policy.snapshot(),host)
    fun configuredMask(host: String? = null): Int = if(protectedProfile()) BASIC
        else policy.configured(policy.snapshot(),host)
    fun revision(): Long = policy.snapshot().revision
    fun configure(expectedRevision: Long, host: String?, value: Int?) {
        require(!protectedProfile())
        policy.configure(expectedRevision,host,value)
    }
    fun setModules(value: Int) = configure(revision(),null,value)
    fun beginTest(expectedRevision: Long, value: Int, seconds: Int, host: String? = null): String {
        require(!protectedProfile())
        val id=java.util.UUID.randomUUID().toString()
        policy.begin(expectedRevision,host,value,seconds,id)
        return id
    }
    fun endTest(id: String, expectedRevision: Long, host: String? = null): Boolean {
        require(!protectedProfile())
        return policy.end(expectedRevision,id,host)
    }
    fun modules(host: String? = null): JSONObject {
        val current=policy.snapshot()
        val protected=protectedProfile()
        val mask=if(protected) BASIC else policy.effective(current,host)
        val trial=current.trial
        val testActive=!protected && policy.active(current,host)
        return JSONObject()
            .put("network", mask and NETWORK != 0)
            .put("cosmetic", mask and COSMETIC != 0)
            .put("popup_filters", mask and POPUP_FILTERS != 0)
            .put("navigation", mask and NAVIGATION != 0)
            .put("procedural_text", mask and PROCEDURAL_TEXT != 0)
            .put("scriptlets", mask and SCRIPTLETS != 0)
            .put("mask",mask).put("revision",current.revision)
            .put("global_mask",if(protected) BASIC else current.global)
            .put("configured_mask",if(protected) BASIC else policy.configured(current,host))
            .put("site_override",if(protected) JSONObject.NULL else host?.let { current.sites[it] } ?: JSONObject.NULL)
            .put("site_host",host ?: JSONObject.NULL)
            .put("test_active",testActive)
            .put("test_scope",if(!testActive) JSONObject.NULL else if(trial?.host==null) "normal_profile_session" else "normal_profile_site")
            .put("test_seconds_remaining",if(testActive && trial!=null) ((trial.until-now()).coerceAtLeast(0)+999)/1000 else 0)
            .put("scope", if(host==null) "normal_profile_session" else "normal_profile_site")
            .put("reload_required", true)
    }
    private const val LIMIT = 24
    private class Counts(val hosts: MutableMap<String, Int> = linkedMapOf(), var other: Int = 0)
    private val pages = WeakHashMap<BrowserTab, Counts>()
    @Synchronized fun reset(tab: BrowserTab) { pages.remove(tab) }
    @Synchronized fun blocked(tab: BrowserTab, uri: String) {
        if (tab.incognito || AppContext.kidsProfile) return
        val host = runCatching { Uri.parse(uri).host }.getOrNull()?.lowercase()?.takeIf { it.length <= 253 } ?: return
        val counts = pages.getOrPut(tab) { Counts() }
        if (host in counts.hosts || counts.hosts.size < LIMIT) {
            counts.hosts[host] = (counts.hosts[host] ?: 0) + 1
        } else counts.other++
    }
    // Reuse the immutable status already maintained by the filter service.
    // Do not expose custom URLs, which may contain private tokens.
    fun filterStatus(): JSONObject {
        val service = com.phlox.tvwebbrowser.TVBro.container.adBlock
        val state = service.status.value
        val lists = JSONArray()
        state.lists.forEach { list ->
            lists.put(JSONObject().put("id", list.id)
                .put("title", if (com.phlox.tvwebbrowser.browser.adblock.BridgeCustomFilterPolicy.isCustom(list.id)) "Custom" else list.title)
                .put("enabled", list.enabled)
                .put("active", list.id in state.activeLists)
                .put("network_filters", JSONObject.NULL)
                .put("skipped", JSONObject.NULL)
                .put("last_update_ms", list.lastUpdate)
                .put("update_failed", list.failed))
        }
        val native = com.phlox.tvwebbrowser.browser.adblock.BridgeRustNative
        val operation = service.listOperation()?.let {
            JSONObject().put("id",it.id).put("state",it.state)
                .put("list_id",it.listId ?: JSONObject.NULL).put("mode",it.mode)
                .put("generation",it.generation).put("error",it.error ?: JSONObject.NULL)
        }
        return JSONObject().put("engine_ready", state.ready)
            .put("backend", "brave-adblock-rust").put("backend_version", "0.13.7")
            .put("initialized", state.loaded).put("updating", state.updating)
            .put("generation", state.generation).put("error", state.error ?: JSONObject.NULL)
            .put("native_available", native.available)
            .put("compiled_network_filters", JSONObject.NULL)
            .put("compiled_cosmetic_selectors", JSONObject.NULL)
            .put("skipped_filters", JSONObject.NULL)
            .put("snapshot", native.snapshotStatus ?: JSONObject.NULL)
            .put("list_operation",operation ?: JSONObject.NULL)
            .put("lists", lists)
    }

    @Synchronized fun snapshot(tab: BrowserTab): JSONObject {
        val c = if (tab.incognito || AppContext.kidsProfile) null else pages[tab]
        val hosts = JSONArray()
        c?.hosts?.entries?.sortedByDescending { it.value }?.forEach {
            hosts.put(JSONObject().put("host", it.key).put("blocked_requests", it.value))
        }
        return JSONObject().put("blocked_hosts", hosts).put("other_blocked_requests", c?.other ?: 0)
            .put("coverage", "observed_blocked_request_callbacks_only")
    }
}
