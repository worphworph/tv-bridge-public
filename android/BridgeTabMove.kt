package com.phlox.tvwebbrowser.browser

/** A transient visual order. Never changes the browser or persisted positions. */
internal class BridgeTabMove<T : Any>(initial: List<T>, val tab: T) {
    val original: List<T> = initial.toList()
    private val draft = original.toMutableList()
    data class Step(val from: Int, val to: Int)

    fun order(): List<T> = draft.toList()
    fun isCurrent(actual: List<T>) = sameOrder(original, actual)

    fun step(offset: Int): Step? {
        if (offset != -1 && offset != 1) return null
        val from = draft.indexOfFirst { it === tab }
        if (from < 0) return null
        val to = from + offset
        if (to !in draft.indices) return null
        draft.add(to, draft.removeAt(from))
        return Step(from,to)
    }

    companion object {
        fun <T : Any> sameOrder(a: List<T>, b: List<T>): Boolean =
            a.size == b.size && a.indices.all { a[it] === b[it] }

        fun <T : Any> sameMembers(a: List<T>, b: List<T>): Boolean {
            if (a.size != b.size) return false
            // Identity, not a mutable URL/title or a not-yet-written database ID.
            val remaining = a.toMutableList()
            for (item in b) {
                val index = remaining.indexOfFirst { it === item }
                if (index < 0) return false
                remaining.removeAt(index)
            }
            return remaining.isEmpty()
        }
    }
}
