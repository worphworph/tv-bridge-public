package com.phlox.tvwebbrowser.browser.adblock

import java.net.URI

/** A custom subscription is identified independently of its URL and enabled state. */
data class BridgeCustomFilterSource(val id: String, val url: String, val enabled: Boolean = true)

object BridgeCustomFilterPolicy {
    const val LEGACY = "custom"
    const val MAX_LISTS = 12
    private val idPattern = Regex("custom-[a-f0-9]{32}")
    fun isCustom(id: String) = id == LEGACY || idPattern.matches(id)
    fun newId(): String = "custom-" + java.util.UUID.randomUUID().toString().replace("-", "")
    fun validUrl(url: String): Boolean = url.length in 1..2048 && runCatching {
        val uri = URI(url)
        uri.scheme == "https" && !uri.host.isNullOrBlank() && uri.userInfo == null && uri.fragment == null
    }.getOrDefault(false)

    /** Keep any old catalog overlap intact; don't allow a newly added duplicate. */
    fun validate(requested: List<BridgeCustomFilterSource>, prior: List<BridgeCustomFilterSource>,
                 catalogUrls: Set<String>): Boolean {
        if (requested.size > MAX_LISTS || requested.any { !isCustom(it.id) || !validUrl(it.url) }) return false
        if (requested.map { it.id }.toSet().size != requested.size ||
            requested.map { it.url }.toSet().size != requested.size) return false
        return requested.none { it.url in catalogUrls && prior.none { old -> old.id == it.id && old.url == it.url } }
    }
}
