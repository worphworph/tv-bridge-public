package com.phlox.tvwebbrowser.webengine

import android.content.SharedPreferences

/** A small immutable process memo; no polling or listener. */
object BridgeThumbnailPreferences {
    private const val KEY = "bridge_thumbnail_profile"
    private const val QUALITY_KEY = "bridge_thumbnail_lossy_quality"
    private data class Cache(val raw: String, val quality: Int, val profile: BridgeThumbnailProfile)
    @Volatile private var cached: Cache? = null
    fun read(prefs: SharedPreferences): BridgeThumbnailProfile {
        val raw = runCatching { prefs.getString(KEY, "") }.getOrNull().orEmpty()
        val quality = runCatching { prefs.getInt(QUALITY_KEY, 85) }.getOrDefault(85).coerceIn(10,100)
        cached?.takeIf { it.raw == raw && it.quality == quality }?.let { return it.profile }
        val parsed = BridgeThumbnailProfile.parse(raw) ?: BridgeThumbnailProfile.DEFAULT
        val profile = if (parsed.lossless) parsed.copy(quality = quality) else parsed
        cached = Cache(raw,quality,profile)
        return profile
    }
    fun write(prefs: SharedPreferences, profile: BridgeThumbnailProfile) {
        if (read(prefs) != profile)
            prefs.edit().putString(KEY, profile.tag).putInt(QUALITY_KEY, profile.quality).apply()
    }
}
