package com.phlox.tvwebbrowser.activity.main

import android.graphics.Bitmap
import android.util.Base64
import com.phlox.tvwebbrowser.model.BrowserTab
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.ByteArrayOutputStream

/** Explicit, bounded viewport capture; no background screen sharing. */
internal object BridgePage {
    suspend fun capture(tab: BrowserTab): JSONObject {
        require(!tab.incognito && !tab.loading && tab.isWebEngineCreated) { "document_unavailable" }
        val engine = tab.webEngine
        val view = requireNotNull(engine.getView()) { "document_unavailable" }
        require(view.width > 0 && view.height > 0)
        // The thumbnail engine now captures at higher quality for local previews.
        // Keep the existing remote viewport screenshot size and point mapping bounded.
        val captured = requireNotNull(engine.renderThumbnail(null)) { "screenshot_unavailable" }
        try {
            return withContext(Dispatchers.Default) {
                val factor = minOf(1.0, 960.0 / captured.width, 540.0 / captured.height)
                val scaled = if (factor == 1.0) captured else Bitmap.createScaledBitmap(captured,
                    (captured.width*factor).toInt().coerceAtLeast(1),
                    (captured.height*factor).toInt().coerceAtLeast(1), true)
                try {
                    val buffer = ByteArrayOutputStream()
                    check(scaled.compress(Bitmap.CompressFormat.JPEG, 72, buffer))
                    if (buffer.size() > 256*1024) {
                        buffer.reset()
                        check(scaled.compress(Bitmap.CompressFormat.JPEG, 45, buffer))
                    }
                    require(buffer.size() in 1..(256*1024)) { "screenshot_too_large" }
                    JSONObject().put("width",scaled.width).put("height",scaled.height)
                        .put("mime","image/jpeg").put("image_base64",Base64.encodeToString(buffer.toByteArray(),Base64.NO_WRAP))
                } finally { if (scaled !== captured) scaled.recycle() }
            }
        } finally { captured.recycle() }
    }
}
