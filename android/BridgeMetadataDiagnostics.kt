package com.phlox.tvwebbrowser.webengine

import android.util.Log

/** Optional observation only; process-local frame identity, candidate ordinal, no URLs or request headers. */
object BridgeMetadataDiagnostics {
    private const val ENABLED = __BRIDGE_DIAGNOSTICS_ENABLED__
    fun record(frame: Any, before: List<PageVideo>, incoming: List<PageVideo>, displayed: List<PageVideo>) {
        if (!ENABLED) return
        for (candidate in incoming) {
            val m = candidate.bridgeMetadata ?: continue
            val old = before.firstOrNull { it.url == candidate.url && it.pageUrl == candidate.pageUrl }
            if (old?.bridgeMetadata == m && old.width == candidate.width &&
                old.height == candidate.height && old.duration == candidate.duration) continue
            val shown = displayed.firstOrNull { it.url == candidate.url && it.pageUrl == candidate.pageUrl }
            runCatching { Log.i("BridgeMetadataDiag", "frame=${Integer.toHexString(System.identityHashCode(frame))} candidate=${m.id} kind=${candidate.kind} stage=${m.status} elapsedMs=${m.ms} bytes=${m.bytes} requests=${m.requests} dom=${candidate.width ?: -1}x${candidate.height ?: -1} domDuration=${candidate.duration?.toLong() ?: -1} probe=${m.width ?: -1}x${m.height ?: -1} probeDuration=${m.duration?.toLong() ?: -1} advertised=${m.advertised} display=${shown?.bridgeDisplayResolution() ?: "-"} displayDuration=${shown?.bridgeDisplayDuration()?.toLong() ?: -1}") }
        }
    }
}