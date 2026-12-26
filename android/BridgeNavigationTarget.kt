package com.phlox.tvwebbrowser.activity.main

import android.content.SharedPreferences

/** Default preserves upstream/current navigation and generated Home's explicit new-tab links. */
enum class BridgeNavigationTarget {
    DEFAULT, CURRENT, NEW;

    companion object {
        private const val KEY = "bridge_navigation_target"
        fun read(prefs: SharedPreferences): BridgeNavigationTarget =
            entries.firstOrNull { it.name == prefs.getString(KEY, null) } ?: DEFAULT
        fun write(prefs: SharedPreferences, target: BridgeNavigationTarget) {
            prefs.edit().putString(KEY, target.name).apply()
        }
    }
}
