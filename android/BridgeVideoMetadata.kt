package com.phlox.tvwebbrowser.webengine

import org.json.JSONObject

/** Presentation-only metadata, never supplied to source matching or a player. */
data class BridgeVideoMetadata(val id: Int, val status: String, val ms: Int, val bytes: Int, val requests: Int,
                               val width: Int?, val height: Int?, val duration: Double?, val advertised: Boolean) {
    companion object {
        private val statuses = setOf("started","complete","unavailable","budget","stream_unavailable","http",
            "too_large","range_refused","range_unverified","cancelled","timeout","denied")
        private val skipStatuses = setOf("skip_not_actual","skip_drm","skip_disconnected","skip_hidden","skip_unsupported",
            "skip_dom_known","skip_no_window","skip_frame_budget","skip_scheme","skip_mixed_content","skip_no_page_fetch",
            "skip_invalid_source","skip_inactive","skip_attempted","skip_budget","skip_queued")
        private val resolution = Regex("""(?:^|,)RESOLUTION=(\d+)x(\d+)(?:,|$)""")
        fun masterResolution(text: String): Pair<Int, Int>? = text.lineSequence()
            .map { it.trim() }.filter { it.startsWith("#EXT-X-STREAM-INF:") }
            .mapNotNull { line ->
                val m = resolution.find(line.substringAfter(':')) ?: return@mapNotNull null
                val w = m.groupValues[1].toIntOrNull()?.takeIf { it in 1..16384 } ?: return@mapNotNull null
                val h = m.groupValues[2].toIntOrNull()?.takeIf { it in 1..16384 } ?: return@mapNotNull null
                w to h
            }.maxByOrNull { it.first.toLong() * it.second }
        fun parse(value: JSONObject?): BridgeVideoMetadata? {
            value ?: return null
            val status = value.optString("status").takeIf { it in statuses || it in skipStatuses } ?: return null
            val id = value.optInt("id",0).takeIf { if (status in skipStatuses) it == 0 else it in 1..6 } ?: return null
            val w = value.optInt("width",0).takeIf { it in 1..16384 }
            val h = value.optInt("height",0).takeIf { it in 1..16384 }
            val d = value.optDouble("duration").takeIf { it.isFinite() && it > 0 && it <= 604800 }
            return BridgeVideoMetadata(id,status,value.optInt("ms").coerceIn(0,10000),value.optInt("bytes").coerceIn(0,524288),
                value.optInt("requests").coerceIn(0,2),w,h,d,value.optBoolean("advertised"))
        }
    }
}
fun PageVideo.bridgeDisplayResolution(): String? {
    if ((width ?: 0) > 0 && (height ?: 0) > 0) return "${width}×${height}"
    val m = bridgeMetadata ?: return null
    if (m.status != "complete" || m.width == null || m.height == null) return null
    return (if (m.advertised) "≤" else "") + "${m.width}×${m.height}"
}
fun PageVideo.bridgeDisplayDuration(): Double? = duration?.takeIf { it.isFinite() && it > 0 }
    ?: bridgeMetadata?.takeIf { it.status == "complete" }?.duration
