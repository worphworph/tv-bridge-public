package com.phlox.tvwebbrowser.webengine.webview

import android.content.Context
import android.content.SharedPreferences
import android.webkit.WebView
import com.phlox.tvwebbrowser.AppContext
import java.net.IDN
import java.net.URI
import java.util.Locale
import java.util.WeakHashMap

/** Host-specific compatibility exceptions; default blocked, no cookie contents inspected. */
object BridgeThirdPartyCookies {
    enum class Choice { INHERIT, ALLOW, BLOCK }
    private const val PREF = "bridge_third_party_cookies"
    private const val GLOBAL = "global"
    private data class Bound(val profile: String?, val isolated: Boolean, var url: String? = null, var applied: Boolean? = null)
    // UI thread only. No strong reference to a WebView or Activity.
    private val views = WeakHashMap<WebView, Bound>()
    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences(PREF, Context.MODE_PRIVATE)
    fun privateMode(): Boolean = AppContext.kidsProfile || runCatching { AppContext.provideConfig().incognitoMode }.getOrDefault(true)
    fun hostKey(host: String?): String? {
        if (host.isNullOrBlank()) return null
        return runCatching {
            if (':' in host) {
                val literal = host.removePrefix("[").removeSuffix("]")
                return URI("http://[$literal]/").host?.lowercase(Locale.ROOT)
            }
            IDN.toASCII(host.trimEnd('.'), IDN.USE_STD3_ASCII_RULES).lowercase(Locale.ROOT)
                .takeIf { it.isNotBlank() && it.length <= 253 }
        }.getOrNull()
    }
    fun urlHost(url: String?): String? = runCatching {
        val uri = URI(url ?: return null)
        if (uri.scheme?.lowercase(Locale.ROOT) !in setOf("http", "https")) null else hostKey(uri.host)
    }.getOrNull()
    fun effective(global: Boolean, choice: Choice, isolated: Boolean, hasHost: Boolean): Boolean =
        !isolated && hasHost && when (choice) {
            Choice.INHERIT -> global
            Choice.ALLOW -> true
            Choice.BLOCK -> false
        }
    fun global(context: Context) = prefs(context).getBoolean(GLOBAL, false)
    fun choice(context: Context, host: String?): Choice = readChoice(prefs(context), host)
    fun readChoice(preferences: SharedPreferences, host: String?): Choice {
        val key = hostKey(host) ?: return Choice.INHERIT
        return runCatching { Choice.valueOf(preferences.getString("site:" + key, Choice.INHERIT.name)!!) }
            .getOrDefault(Choice.INHERIT)
    }
    fun setGlobal(context: Context, allow: Boolean) {
        if (privateMode()) return
        prefs(context).edit().putBoolean(GLOBAL, allow).apply()
        refresh()
    }
    fun writeChoice(preferences: SharedPreferences, host: String, choice: Choice): Boolean {
        val key = hostKey(host) ?: return false
        val editor = preferences.edit()
        if (choice == Choice.INHERIT) editor.remove("site:" + key)
        else editor.putString("site:" + key, choice.name)
        editor.apply() // changes are visible in memory before returning
        return readChoice(preferences, key) == choice
    }
    fun setChoice(context: Context, host: String, choice: Choice): Boolean {
        if (privateMode()) return false
        if (!writeChoice(prefs(context), host, choice)) return false
        refresh()
        return true
    }
    fun bind(view: WebView, profile: String?, isolated: Boolean) {
        views[view] = Bound(profile, isolated || profile != null)
        applyFor(view, null)
    }
    fun applyFor(view: WebView, url: String?) {
        val bound = views[view] ?: return
        bound.url = url
        val host = urlHost(url)
        val allowed = effective(global(view.context), choice(view.context, host), bound.isolated, host != null)
        if (bound.applied == allowed) return
        // The Android API is per actual WebView; never changes the first-party cookie setting.
        runCatching { WebViewProfiles.cookieManager(bound.profile).setAcceptThirdPartyCookies(view, allowed) }
            .onSuccess { bound.applied = allowed }
    }
    private fun refresh() {
        views.entries.toList().forEach { (view, bound) -> applyFor(view, bound.url) }
    }
}
