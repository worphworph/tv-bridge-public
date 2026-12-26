package com.phlox.tvwebbrowser.activity.main

import android.content.Context
import com.phlox.tvwebbrowser.AppContext
import com.phlox.tvwebbrowser.Config
import com.phlox.tvwebbrowser.BridgeGeneratedPreview

/** Exactly one non-secret preference in the normal user's owned Home slot. */
internal object BridgeOwnedHomePreferencePolicy {
    private val token = Regex("[A-Za-z0-9_-]{1,32}")
    fun value(raw: String?): String? = raw?.takeIf { token.matches(it) }
    fun allowed(owner: String?, saved: String?, main: Boolean, configured: Boolean): Boolean =
        main && configured && owner != null && owner == saved
    fun read(owner: String?, saved: String?, main: Boolean, configured: Boolean,
             load: () -> String?): String? =
        if (allowed(owner,saved,main,configured)) value(load()) else null
    fun write(owner: String?, saved: String?, main: Boolean, configured: Boolean, raw: String?,
              store: (String) -> Unit): Boolean {
        if (!allowed(owner,saved,main,configured)) return false
        val normalized = value(raw) ?: return false
        store(normalized)
        return true
    }
}
internal object BridgeOwnedHomePreference {
    private const val FILE = "bridge_owned_home_preference"
    private const val KEY = "search_engine"
    fun read(context: Context, owner: String): String? {
        if (!BridgeGeneratedPreview.isUrl(owner)) return null
        val config=AppContext.provideConfig()
        return BridgeOwnedHomePreferencePolicy.read(owner,BridgeGeneratedPreview.homeUrl(context),
            !config.incognitoMode && !AppContext.kidsProfile,config.homePageMode == Config.HomePageMode.HOME_PAGE) {
            runCatching { context.getSharedPreferences(FILE,Context.MODE_PRIVATE).getString(KEY,null) }.getOrNull()
        }
    }
    fun save(context: Context, owner: String, raw: String?): Boolean {
        if (!BridgeGeneratedPreview.isUrl(owner)) return false
        val config=AppContext.provideConfig()
        return BridgeOwnedHomePreferencePolicy.write(owner,BridgeGeneratedPreview.homeUrl(context),
            !config.incognitoMode && !AppContext.kidsProfile,config.homePageMode == Config.HomePageMode.HOME_PAGE,raw) { value ->
            val prefs=context.getSharedPreferences(FILE,Context.MODE_PRIVATE)
            if (runCatching { prefs.getString(KEY,null) }.getOrNull() != value)
                prefs.edit().putString(KEY,value).apply()
        }
    }
}
