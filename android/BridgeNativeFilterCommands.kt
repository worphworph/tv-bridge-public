package com.phlox.tvwebbrowser.browser.adblock

import java.net.URI

/**
 * Experimental native command adapter for ONE scenario: custom subscription
 * add/replace. No Android views, polling, raw UI traversal or transport here.
 * Existing list policy and atomic service transaction remain authoritative.
 */
internal object BridgeNativeFilterCommands {
    const val ACTION = "native.filters"
    data class Plan(val listId: String, val subscriptions: List<BridgeCustomFilterSource>)

    // Remote commands must not carry URL credentials, query tokens or fragments.
    fun validRemoteUrl(url: String): Boolean = BridgeCustomFilterPolicy.validUrl(url) &&
        runCatching {
            val uri = URI(url)
            uri.rawQuery == null && uri.host.contains('.') &&
                !uri.host.endsWith(".local", true) && !uri.host.endsWith(".localhost", true) &&
                uri.host.any { it.isLetter() } && !uri.host.contains(':')
        }.getOrDefault(false)

    fun plan(current: List<BridgeCustomFilterSource>, catalogUrls: Set<String>,
             targetId: String?, url: String, enabled: Boolean,
             freshId: () -> String = BridgeCustomFilterPolicy::newId): Plan? {
        if (!validRemoteUrl(url)) return null
        val id = targetId ?: freshId()
        if (!BridgeCustomFilterPolicy.isCustom(id)) return null
        if (targetId != null && current.none { it.id == id }) return null
        if (targetId == null && current.any { it.id == id }) return null
        val updated = BridgeCustomFilterSource(id, url, enabled)
        val proposed = if (targetId == null) current + updated
            else current.map { if (it.id == id) updated else it }
        if (!BridgeCustomFilterPolicy.validate(proposed, current, catalogUrls)) return null
        return Plan(id, proposed)
    }
}
