package com.phlox.tvwebbrowser.browser

/** A limit on actual resident page engines, including the selected page. */
internal object BridgeTabRetention {
    const val PREF_KEY = "bridge_loaded_tab_limit"
    const val DEFAULT = 1
    const val MAX = 4

    fun clamp(requested: Int): Int = requested.coerceIn(DEFAULT, MAX)

    fun effective(requested: Int, privateOrKids: Boolean): Int =
        if (privateOrKids) DEFAULT else clamp(requested)

    /**
     * A renderer may refuse trimming (e.g. a Gecko session with media not yet paused).
     * Count only confirmed releases; protected pages are allowed to exceed the limit.
     */
    fun <T> trim(
        resident: List<T>,
        limit: Int,
        protected: (T) -> Boolean,
        lastShown: (T) -> Long,
        release: (T) -> Boolean
    ): Int {
        var remaining = resident.size
        if (remaining <= limit) return remaining
        for (tab in resident.filterNot(protected).sortedBy(lastShown)) {
            if (remaining <= limit) break
            if (release(tab)) remaining--
        }
        return remaining
    }
}
