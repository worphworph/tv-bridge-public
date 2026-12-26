package com.phlox.tvwebbrowser.webengine

/** Immutable settings captured together with a real rendered image. */
enum class BridgeThumbnailResolution(val w: Int, val h: Int) {
    P540(960, 540), P720(1280, 720), P1080(1920, 1080)
}
enum class BridgeThumbnailDepth(val bits: Int) { RGB16(16), RGB32(32) }

data class BridgeThumbnailProfile(
    val resolution: BridgeThumbnailResolution = BridgeThumbnailResolution.P1080,
    val depth: BridgeThumbnailDepth = BridgeThumbnailDepth.RGB32,
    val lossless: Boolean = true,
    val quality: Int = 85
) {
    init { require(quality in 10..100) }
    val width get() = resolution.w
    val height get() = resolution.h
    val decodedBytes get() = width.toLong() * height * (depth.bits / 8)
    val offscreenBytes get() = width.toLong() * height * 4 * 2 + decodedBytes
    // Conservative encoded ceiling, not a prediction; codec output depends on page detail.
    val maxEncodedBytes get() = width.toLong() * height * 4 + 1024L * 1024L
    val cacheCount get() = if (resolution == BridgeThumbnailResolution.P1080 && depth == BridgeThumbnailDepth.RGB32) 1 else 2
    val pendingCount get() = if (resolution == BridgeThumbnailResolution.P1080) 1 else 2
    val tag get() = "p${height}d${depth.bits}" + if (lossless) "l" else "q$quality"
    companion object {
        val DEFAULT = BridgeThumbnailProfile()
        // Existing remote screenshot API stays at the previous fixed geometry.
        val LEGACY_FIXED = BridgeThumbnailProfile(BridgeThumbnailResolution.P720)
        private val TAG = Regex("p(540|720|1080)d(16|32)(l|q(?:[1-9][0-9]|100))")
        private val FILE = Regex("-(p(?:540|720|1080)d(?:16|32)(?:l|q(?:[1-9][0-9]|100)))\\.(?:webp|png)$")
        fun parse(value: String): BridgeThumbnailProfile? {
            val m = TAG.matchEntire(value) ?: return null
            val r = BridgeThumbnailResolution.entries.firstOrNull { it.h == m.groupValues[1].toInt() } ?: return null
            val d = BridgeThumbnailDepth.entries.firstOrNull { it.bits == m.groupValues[2].toInt() } ?: return null
            val codec = m.groupValues[3]
            return BridgeThumbnailProfile(r,d,codec == "l",codec.removePrefix("q").toIntOrNull() ?: 85)
        }
        fun fromFileName(name: String): BridgeThumbnailProfile? =
            FILE.find(name)?.groupValues?.getOrNull(1)?.let(::parse)
    }
}
