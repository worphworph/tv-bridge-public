package com.phlox.tvwebbrowser.webengine

import android.util.Log
import java.util.WeakHashMap

/** Optional observation only; process-local frame identity and bounded candidate ordinal, never URL or headers. */
object BridgeMetadataDiagnostics {
    private const val ENABLED = __BRIDGE_DIAGNOSTICS_ENABLED__
    private data class FrameLog(val seen: MutableMap<Int,String> = HashMap(), var events: Int = 0)
    private val frames = WeakHashMap<Any, FrameLog>()

    private var nativeEvents=0
    @Synchronized fun nativeRecord(reason:String,requests:Int,bytes:Int,width:Int?,height:Int?,duration:Double?) {
        if(!ENABLED || nativeEvents++>=64)return
        val stage=if(reason.matches(Regex("[a-z_]{1,32}")))reason else "unknown"
        runCatching { Log.i("BridgeMetadataDiag","native stage="+stage+" requests="+requests.coerceIn(0,9)+
            " bytes="+bytes.coerceIn(0,425984)+" probe="+(width?:-1)+"x"+(height?:-1)+
            " probeDuration="+(duration?.toLong()?:-1)) }
    }

    @Synchronized fun record(frame: Any, before: List<PageVideo>, incoming: List<PageVideo>, displayed: List<PageVideo>) {
        if (!ENABLED) return
        if (incoming.isEmpty()) { frames.remove(frame); return }
        val log=frames.getOrPut(frame) { FrameLog() }
        if(log.events>=32) return
        for ((index,candidate) in incoming.withIndex()) {
            val m = candidate.bridgeMetadata
            val shown = displayed.firstOrNull { it.url == candidate.url && it.pageUrl == candidate.pageUrl }
            if (m == null && candidate.bridgeDrawerVideo != true && shown?.bridgeMetadata == null) continue
            val stage = m?.status ?: shown?.bridgeMetadata?.status ?: if ((candidate.width ?: 0) > 0 && (candidate.height ?: 0) > 0 && candidate.duration != null) "dom_known" else "skip_not_observed"
            val detail = "candidate=${index+1} probeId=${m?.id ?: 0} kind=${candidate.kind} stage=$stage elapsedMs=${m?.ms ?: 0} bytes=${m?.bytes ?: 0} requests=${m?.requests ?: 0} dom=${candidate.width ?: -1}x${candidate.height ?: -1} domDuration=${candidate.duration?.toLong() ?: -1} probe=${m?.width ?: -1}x${m?.height ?: -1} probeDuration=${m?.duration?.toLong() ?: -1} advertised=${m?.advertised ?: false} display=${shown?.bridgeDisplayResolution() ?: "-"} displayDuration=${shown?.bridgeDisplayDuration()?.toLong() ?: -1}"
            if(log.seen[index]==detail) continue
            log.seen[index]=detail
            if(log.events++>=32) return
            runCatching { Log.i("BridgeMetadataDiag", "frame=${Integer.toHexString(System.identityHashCode(frame))} $detail") }
        }
    }
}