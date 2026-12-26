package com.phlox.tvwebbrowser.webengine

import android.graphics.Bitmap

object BridgeThumbnailBitmap {
    /** Always a fresh small target: a failed renderer must never mutate its previous good image. */
    fun create(width: Int, height: Int, config: Bitmap.Config): Bitmap? {
        val size = BridgeThumbnailPolicy.size(width, height) ?: return null
        return try { Bitmap.createBitmap(size.width, size.height, config) }
        catch (_: OutOfMemoryError) { null }
        catch (_: IllegalArgumentException) { null }
    }

    fun useful(bitmap: Bitmap): Boolean {
        if (bitmap.isRecycled || bitmap.width <= 0 || bitmap.height <= 0) return false
        val columns = BridgeThumbnailPolicy.SAMPLE_COLUMNS
        val rows = BridgeThumbnailPolicy.SAMPLE_ROWS
        val pixels = IntArray(columns * rows)
        return runCatching {
            for (y in 0 until rows) for (x in 0 until columns) {
                pixels[y * columns + x] = bitmap.getPixel(
                    ((x + 1).toLong() * bitmap.width / (columns + 1)).toInt().coerceAtMost(bitmap.width - 1),
                    ((y + 1).toLong() * bitmap.height / (rows + 1)).toInt().coerceAtMost(bitmap.height - 1))
            }
            BridgeThumbnailPolicy.useful(pixels)
        }.getOrDefault(false)
    }
}
