package com.phlox.tvwebbrowser.activity.main

import java.util.WeakHashMap

/**
 * Single active-document state machine; no Android objects, timers or view traversal.
 * Per-tab results die with their tab. The previous colour stays until the next
 * committed document has a result. A navigation ticket cannot update a newer tab.
 */
internal class BridgeAdaptivePageState<T : Any> {
    data class Ticket<T>(val tab: T, val epoch: Long, val sequence: Long)
    data class Result(val rgb: Int?, val source: String)
    sealed interface Decision<out T> {
        data object None : Decision<Nothing>
        data class Read<T>(val ticket: Ticket<T>) : Decision<T>
        data class Use(val result: Result) : Decision<Nothing>
    }
    private data class Cached(val epoch: Long, val result: Result)
    private val cache = WeakHashMap<T, Cached>()
    private var tab: T? = null
    private var epoch = -1L
    private var sequence = 0L
    private var reading: Ticket<T>? = null
    private var resolved = false

    /** Return work only for a new committed document; loading is not a commit. */
    fun select(active: T?, committedEpoch: Long): Decision<T> {
        if (tab !== active || epoch != committedEpoch) {
            tab = active
            epoch = committedEpoch
            sequence++
            reading = null
            resolved = false
        }
        if (active == null || committedEpoch < 0 || resolved || reading != null) return Decision.None
        cache[active]?.takeIf { it.epoch == committedEpoch }?.let {
            resolved = true
            return Decision.Use(it.result)
        }
        val ticket = Ticket(active, committedEpoch, sequence)
        reading = ticket
        return Decision.Read(ticket)
    }

    fun isCurrent(ticket: Ticket<T>): Boolean = reading == ticket &&
        tab === ticket.tab && epoch == ticket.epoch && sequence == ticket.sequence

    fun finish(ticket: Ticket<T>, result: Result): Boolean {
        if (!isCurrent(ticket)) return false
        cache[ticket.tab] = Cached(ticket.epoch, result)
        reading = null
        resolved = true
        return true
    }

    /** Preview never starts, cancels or changes an active document's read. */
    fun cached(candidate: T, committedEpoch: Long): Result? =
        cache[candidate]?.takeIf { committedEpoch >= 0L && it.epoch == committedEpoch }?.result

    /** Cancel work while hidden; retain completed RGB values of open tabs. */
    fun pause() {
        sequence++
        reading = null
    }

    fun clear() {
        pause()
        tab = null
        epoch = -1L
        resolved = false
        cache.clear()
    }

    fun remove(closed: T) {
        cache.remove(closed)
        if (tab === closed) select(null,-1L)
    }
}

/** Derive at most once per new source RGB, paint only changed semantic values. */
internal class BridgeAdaptivePaletteGate<P : Any>(
    private val derive: (Int) -> P,
    private val paint: (P?) -> Unit
) {
    private var rgb: Int? = null
    private var palette: P? = null
    fun apply(nextRgb: Int?): Boolean {
        if (rgb == nextRgb) return false
        rgb = nextRgb
        val nextPalette = nextRgb?.let(derive)
        if (palette == nextPalette) return false
        palette = nextPalette
        paint(nextPalette)
        return true
    }
}


/** The actual tab remains independently sampled while an existing thumbnail is previewed. */
internal class BridgeAdaptivePresentation<T : Any> {
    private val manual = BridgeAdaptivePageState.Result(null, "manual")
    private var active = manual
    private var preview: T? = null
    private var previewResult: BridgeAdaptivePageState.Result? = null
    private var pendingResult: BridgeAdaptivePageState.Result? = null

    // A shown thumbnail with no verified color uses the configured manual
    // theme, not the unrelated live tab's color. Only returning to the
    // active tab or closing preview mode restores the active palette.
    fun effective(): BridgeAdaptivePageState.Result =
        pendingResult ?: if (preview != null) previewResult ?: manual else active

    /** During a new disk read retain the presently displayed theme, including
     * across unrelated active-page sample results. No new palette is derived. */
    fun await(tab: T): BridgeAdaptivePageState.Result {
        val previous = effective()
        preview = tab
        previewResult = null
        pendingResult = previous
        return previous
    }
    fun active(result: BridgeAdaptivePageState.Result): BridgeAdaptivePageState.Result {
        active = result
        return effective()
    }
    fun show(tab: T?, result: BridgeAdaptivePageState.Result?): BridgeAdaptivePageState.Result {
        pendingResult = null
        preview = tab
        previewResult = if (tab != null) result else null
        return effective()
    }
    /** Missing/unloaded target is a real preview selection with no palette. */
    fun missing(tab: T): BridgeAdaptivePageState.Result = show(tab,null)

    fun refresh(tab: T, result: BridgeAdaptivePageState.Result?): BridgeAdaptivePageState.Result {
        if (preview === tab && pendingResult == null) previewResult = result
        return effective()
    }
    fun isPreviewing(tab: T): Boolean = preview === tab && pendingResult == null
    fun clear(): BridgeAdaptivePageState.Result = show(null, null)
    fun reset(): BridgeAdaptivePageState.Result {
        active = manual
        return clear()
    }
}

/** One render-generation token, invalidated even on A→B→A or close/reopen. */
internal class BridgeThumbnailPreviewRequest<T : Any> {
    class Ticket<T>(val tab: T)
    private var displayed: Ticket<T>? = null
    fun begin(tab: T): Ticket<T> = Ticket(tab).also { displayed = it }
    fun invalidate() { displayed = null }
    fun isCurrent(ticket: Ticket<T>): Boolean = displayed === ticket
    fun isShowing(tab: T): Boolean = displayed?.tab === tab
}


/** A live result is valid only for the matching bitmap's current document.
 * Durable RGB has already passed the core's exact bitmap/source verification.
 * Null means this preview has no verified RGB; use the configured manual theme.
 */
internal fun bridgePreviewSnapshotResult(
    exactLive: Boolean,
    live: BridgeAdaptivePageState.Result?,
    verifiedSnapshotRgb: Int?,
): BridgeAdaptivePageState.Result? =
    (if (exactLive) live?.takeIf { it.rgb != null } else null)
        ?: verifiedSnapshotRgb?.takeIf { it in 0..0xFFFFFF }
            ?.let { BridgeAdaptivePageState.Result(it, "snapshot") }
        ?: (if (exactLive) live else null)
