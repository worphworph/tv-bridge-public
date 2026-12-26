package com.phlox.tvwebbrowser.activity.main

import android.content.Context
import com.phlox.tvwebbrowser.AppContext

/** Independent opt-in. No cookies, storage values, or page data are collected. */
internal object BridgeConsentPolicy {
    private var prefs: android.content.SharedPreferences? = null
    @Volatile private var enabled = false
    @Synchronized fun initialize(context: Context) {
        if (prefs != null) return
        prefs = context.applicationContext.getSharedPreferences("tvbridge_consent_v1", Context.MODE_PRIVATE)
        enabled = prefs?.getBoolean("reject", false) == true
    }
    fun active(): Boolean = enabled && !AppContext.kidsProfile && !AppContext.provideConfig().incognitoMode
    @Synchronized fun configure(value: Boolean): Boolean {
        if (AppContext.kidsProfile || AppContext.provideConfig().incognitoMode) return false
        if (prefs?.edit()?.putBoolean("reject",value)?.commit() != true) return false
        enabled = value
        return true
    }
}
