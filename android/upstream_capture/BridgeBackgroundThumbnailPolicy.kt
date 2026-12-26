package com.phlox.tvwebbrowser.webengine.webview

import java.net.URI

/** Pure admission policy; doesn't initialize Chromium or perform a network request. */
internal object BridgeBackgroundThumbnailPolicy {
    const val QUEUE_LIMIT = 16

    fun isWebPage(url: String): Boolean = try {
        val uri = URI(url)
        url.length <= 4096 && uri.scheme?.lowercase() in setOf("http", "https") &&
            !uri.host.isNullOrEmpty() && uri.userInfo == null
    } catch (_: Exception) { false }

    fun eligible(enabled: Boolean, active: Boolean, privateProfile: Boolean, chromium: Boolean,
                 alreadyLoaded: Boolean, hasThumbnail: Boolean, playing: Boolean, url: String): Boolean =
        enabled && active && !privateProfile && chromium && !alreadyLoaded && !hasThumbnail && !playing && isWebPage(url)
}
