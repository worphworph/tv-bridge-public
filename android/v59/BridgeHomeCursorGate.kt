package com.phlox.tvwebbrowser.activity.main

/** One attempt for each genuine Home activation, never on a same-page reload or scroll. */
internal class BridgeHomeCursorGate<T : Any> {
    private var owner: T? = null
    private var url: String? = null
    private var home = false
    private var pending = false
    private var generation = 0L

    fun observe(newOwner: T?, newUrl: String?, isHome: () -> Boolean) {
        if (owner === newOwner && url == newUrl) return
        owner = newOwner
        url = newUrl
        home = newOwner != null && isHome()
        pending = home
        generation++
    }

    fun rearmActiveHome() {
        if (home) { generation++; pending = true }
    }

    fun waiting(): Boolean = pending
    fun take(owner: T, url: String): Long? {
        if (!pending || this.owner !== owner || this.url != url) return null
        pending = false
        return generation
    }

    fun current(owner: T, url: String, token: Long): Boolean =
        this.owner === owner && this.url == url && home && generation == token

    fun cancel() {
        pending = false
        generation++
    }
}
