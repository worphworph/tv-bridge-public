package com.phlox.tvwebbrowser.activity.main

/** Plans independent close requests against one immutable snapshot of the original tab strip.
 * Tab references, not mutable indices or URLs, are the identity after planning. */
internal class BridgeCloseBatch<T : Any>(
    tabs: List<T>,
    private val selected: T?,
    private val rawUrl: (T) -> String,
    private val publicUrl: (T) -> String,
    private val pinned: (T) -> Boolean,
    private val privateTab: (T) -> Boolean
) {
    data class Guard(val index: Int, val url: String)
    data class Target<T : Any>(val request: Int, val originalIndex: Int, val tab: T)
    data class Rejection(val request: Int, val code: String)
    private data class Entry<T : Any>(val tab: T, val rawUrl: String, val pinned: Boolean, val privateTab: Boolean)

    private var entries = tabs.map { Entry(it, rawUrl(it), pinned(it), privateTab(it)) }
    private var expectedSelected = selected
    private val original = entries
    private val targets = ArrayList<Target<T>>()
    private var planned = false

    /** Nothing is eligible for mutation until all guards have passed. */
    fun plan(guards: List<Guard>): Rejection? {
        check(!planned)
        if (guards.size !in 2..8) return Rejection(0, "invalid_batch")
        val seen = HashSet<Int>()
        for ((request, guard) in guards.withIndex()) {
            if (!seen.add(guard.index)) return Rejection(request, "duplicate_tab_index")
            val entry = entries.getOrNull(guard.index) ?: return Rejection(request, "tab_not_found")
            if (publicUrl(entry.tab) != guard.url) return Rejection(request, "tab_changed")
            if (entry.privateTab) return Rejection(request, "profile_unavailable")
            if (entry.pinned) return Rejection(request, "tab_pinned_unpin_first")
            targets += Target(request, guard.index, entry.tab)
        }
        if (selected == null || entries.none { it.tab === selected }) return Rejection(0, "no_tab")
        planned = true
        return null
    }

    /** Close background targets in descending original index, selected target last.
     * This never activates a tab that is itself about to be closed. */
    fun ordered(): List<Target<T>> {
        check(planned)
        return targets.sortedWith(compareBy<Target<T>> { it.tab === selected }.thenByDescending { it.originalIndex })
    }

    fun matches(tabs: List<T>, current: T?): Boolean =
        planned && current === expectedSelected && tabs.size == entries.size &&
            tabs.indices.all { index ->
                val e = entries[index]; val t = tabs[index]
                e.tab === t && rawUrl(t) == e.rawUrl && pinned(t) == e.pinned && privateTab(t) == e.privateTab
            }

    fun targetUnchanged(target: Target<T>): Boolean =
        entries.firstOrNull { it.tab === target.tab }?.let {
            rawUrl(target.tab) == it.rawUrl && pinned(target.tab) == it.pinned &&
                privateTab(target.tab) == it.privateTab
        } == true

    fun isLast(target: Target<T>): Boolean = entries.size == 1 && entries[0].tab === target.tab

    /** Verify the precise expected surviving objects and selection after each close.
     * A final Home tab is the only permitted newly created object. */
    fun closed(target: Target<T>, tabs: List<T>, current: T?, home: T? = null): Boolean {
        val index = entries.indexOfFirst { it.tab === target.tab }
        if (index < 0 || tabs.any { it === target.tab }) return false
        val survivors = entries.filterNot { it.tab === target.tab }
        val next = if (expectedSelected !== target.tab) expectedSelected
            else entries.getOrNull(index + 1)?.tab ?: entries.getOrNull(index - 1)?.tab
        if (survivors.isEmpty()) {
            if (home == null || current !== home || tabs.size != 1 || tabs[0] !== home ||
                original.any { it.tab === home } || privateTab(home)) return false
            entries = listOf(Entry(home, rawUrl(home), pinned(home), privateTab(home)))
            expectedSelected = home
        } else {
            if (home != null || current !== next) return false
            entries = survivors
            expectedSelected = next
        }
        return matches(tabs, current)
    }
}
