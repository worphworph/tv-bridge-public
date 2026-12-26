package com.phlox.tvwebbrowser.activity.main

/** A single immutable snapshot, with exact-value invalidation and no listeners. */
internal class BridgeSettingsMemo<T : Any>(private val decode: (String) -> T) {
    private var raw: String? = null
    private var snapshot: T? = null

    @Synchronized fun get(value: String): T {
        snapshot?.let { if (raw == value) return it }
        val next = decode(value)
        raw = value
        snapshot = next
        return next
    }
}


/** Independent focused rail identity and delayed card target; UI thread confined. */
internal class BridgeSettingsRailPreview<C : Any> {
    private var rendered: C? = null
    private var focused: C? = null
    private var pending: C? = null

    val active: C? get() = focused ?: rendered

    fun render(page: C?) {
        rendered = page
    }

    fun focus(category: C, currentPage: C?): Boolean {
        focused = category
        pending = category.takeUnless { it == currentPage }
        return pending != null
    }

    /** Ignore focus loss from a superseded rail row. */
    fun blur(category: C): Boolean {
        if (focused != category) return false
        focused = null
        pending = null
        return true
    }

    fun takePending(): C? = pending.also { pending = null }

    fun cancelPending() { pending = null }

    fun reset() {
        rendered = null
        focused = null
        pending = null
    }
}
