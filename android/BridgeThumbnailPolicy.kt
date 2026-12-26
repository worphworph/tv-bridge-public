package com.phlox.tvwebbrowser.webengine

/** Fixed preview budget; sample a handful of pixels, not the full page. */
object BridgeThumbnailPolicy {
    const val MAX_WIDTH = 1280
    const val MAX_HEIGHT = 720
    const val MAX_BITMAP_BYTES = MAX_WIDTH * MAX_HEIGHT * 4 // ARGB_8888
    const val MAX_ENCODED_BYTES = 4L * 1024L * 1024L
    const val CLEAN_CACHE_COUNT = 2
    const val MAX_PENDING_WRITES = 2

    fun resolutionDoesNotRegress(oldWidth: Int, oldHeight: Int, width: Int, height: Int): Boolean =
        width.toLong() * height >= oldWidth.toLong() * oldHeight
    const val SAMPLE_COLUMNS = 8
    const val SAMPLE_ROWS = 6
    data class Size(val width: Int, val height: Int)
    fun size(width: Int, height: Int): Size? {
        if (width <= 0 || height <= 0) return null
        if (width <= MAX_WIDTH && height <= MAX_HEIGHT) return Size(width, height)
        val scale = minOf(MAX_WIDTH.toDouble() / width, MAX_HEIGHT.toDouble() / height)
        return Size((width * scale).toInt().coerceAtLeast(1), (height * scale).toInt().coerceAtLeast(1))
    }

    /** Evict least recently used clean entries; dirty/current entries may temporarily exceed the cap. */
    fun <T> evictions(entries: List<T>, limit: Int, isProtected: (T)->Boolean, accessed: (T)->Long): List<T> =
        entries.filterNot(isProtected).sortedBy(accessed).take((entries.size - limit).coerceAtLeast(0))

    /** Uniform neutral renderer placeholders (gray, black, white) are not good previews. */
    fun useful(pixels: IntArray): Boolean {
        var minimum = 255
        var maximum = 0
        var chroma = 0
        var opaque = 0
        for (pixel in pixels) {
            if (pixel ushr 24 < 224) continue
            opaque++
            val r = pixel ushr 16 and 255
            val g = pixel ushr 8 and 255
            val b = pixel and 255
            val low = minOf(r,g,b)
            val high = maxOf(r,g,b)
            minimum = minOf(minimum,low)
            maximum = maxOf(maximum,high)
            chroma = maxOf(chroma, high - low)
        }
        return opaque >= 2 && (maximum - minimum > 12 || chroma > 12)
    }
}
