package com.phlox.tvwebbrowser.activity.main

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

/** IDs only, memory bounded. Used for normal downloads lacking a persisted public referrer. */
internal object BridgeBrowserDownloadUi {
    private val mutable = MutableStateFlow<Set<Long>>(emptySet())
    val known = mutable.asStateFlow()
    @Synchronized fun register(id: Long) {
        if (id > 0 && id !in mutable.value) mutable.value = (mutable.value + id).takeLastBounded()
    }
    @Synchronized fun forgetTerminal(ids: Sequence<Long>) {
        val old = mutable.value
        if (old.isEmpty()) return
        val remove = ids.filter { it in old }.toSet()
        if (remove.isNotEmpty()) mutable.value = old - remove
    }
    private fun Set<Long>.takeLastBounded() = if (size <= 256) this else toList().takeLast(256).toSet()
}

/** One real transfer at a time in the existing panel; never invent aggregate progress. */
internal object BridgeBrowserDownloadPresentation {
    data class Row(val id: Long, val time: Long, val filename: String, val total: Long, val written: Long)
    fun select(incoming: BridgeTransferProgress.Snapshot?, rows: List<Row>, external: BridgeTransferProgress.Snapshot? = null): BridgeTransferProgress.Snapshot? {
        val extra = if (external == null) 0 else 1
        if (incoming != null) return incoming.copy(additional = rows.size + extra)
        val primary = rows.minWithOrNull(compareBy<Row> { it.time }.thenBy { it.id }) ?: return external
        return BridgeTransferProgress.Snapshot("download:${primary.id}", primary.filename,
            primary.total.coerceAtLeast(0L), primary.written.coerceAtLeast(0L),
            BridgeTransferProgress.Stage.DOWNLOADING, additional = rows.size - 1 + extra)
    }
}
