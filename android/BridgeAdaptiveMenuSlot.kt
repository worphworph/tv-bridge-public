package com.phlox.tvwebbrowser.activity.main

/** Pure per-property state; a renderer write takes precedence over a previous adaptive value. */
internal class BridgeAdaptiveMenuSlot(initial: Any?) {
    enum class Decision { NONE, UPDATE, RESTORE }

    var original: Any? = initial
        private set
    var applied: Any? = null
        private set
    var hasApplied = false
        private set
    private var revision = Long.MIN_VALUE
    private var suppressed = false
    val isSuppressed: Boolean get() = suppressed

    private fun same(a: Any?, b: Any?) = a === b || a == b

    fun decide(observed: Any?, nextRevision: Long, enabled: Boolean): Decision {
        if (suppressed) return Decision.NONE
        // A recycled row, renderer, or favicon setter can overwrite the previous value.
        val expected = if (hasApplied) applied else original
        if (!same(observed, expected)) {
            original = observed
            applied = null
            hasApplied = false
            revision = Long.MIN_VALUE
        }
        if (revision == nextRevision) return Decision.NONE
        if (!enabled) {
            if (hasApplied) return Decision.RESTORE
            revision = nextRevision
            return Decision.NONE
        }
        return Decision.UPDATE
    }

    fun commit(value: Any?, nextRevision: Long) {
        applied = value
        hasApplied = true
        revision = nextRevision
    }

    fun evaluated(nextRevision: Long) { revision = nextRevision }

    fun restored(nextRevision: Long) {
        applied = null
        hasApplied = false
        revision = nextRevision
    }

    fun invalidate() { revision = Long.MIN_VALUE }

    /** Busy labels have a renderer-owned transparent value; never restore or tint while busy. */
    fun setSuppressed(value: Boolean) {
        if (suppressed == value) return
        suppressed = value
        applied = null
        hasApplied = false
        invalidate()
    }
}
