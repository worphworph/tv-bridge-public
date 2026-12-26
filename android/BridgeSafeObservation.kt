package com.phlox.tvwebbrowser.activity.main

import android.app.Activity
import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper
import android.util.Base64
import android.view.PixelCopy
import android.view.WindowManager
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import java.io.ByteArrayOutputStream

/** One explicit native window copy, never MediaProjection, OS capture or another app. */
internal object BridgeSafeObservation {
    fun publicUrl(url: String, screenshot: Boolean): Boolean {
        val uri = runCatching { android.net.Uri.parse(url) }.getOrNull() ?: return false
        if (uri.scheme !in setOf("http", "https") || uri.host.isNullOrBlank() ||
            !uri.userInfo.isNullOrEmpty() || url.length > 2048) return false
        if (screenshot && (!uri.encodedQuery.isNullOrEmpty() || !uri.encodedFragment.isNullOrEmpty())) return false
        val pathAndHost = uri.host.orEmpty() + "/" + uri.encodedPath.orEmpty()
        val privatePath = Regex("(?i)(^|[./_-])(login|logout|signin|sign-in|oauth|auth|account|settings|billing|payment|checkout|password|private|admin)([./_-]|$)")
        if (privatePath.containsMatchIn(pathAndHost)) return false
        return !Regex("(?i)(^|&)(code|token|access_token|id_token|state|session_state|oauth_token|password|secret|api_key)=")
            .containsMatchIn(uri.encodedQuery.orEmpty())
    }

    fun safeTabTitle(title: String): Boolean =
        title.length <= 300 && !Regex("(?i)(password|passcode|credential|secret|api[ _-]*key|access[ _-]*token|oauth|session[ _-]*id|bearer|authorization|cookie|private[ _-]*key|billing|payment|https?://|[\\w.+-]+@[\\w.-]+\\.[a-z]{2,}|[A-Za-z0-9_-]{24,}|\\d{8,})")
            .containsMatchIn(title)

    // Rebuild metadata from typed allowlisted fields rather than returning page objects.
    private val styleTags = setOf("main", "article", "section", "header", "footer", "nav", "aside",
        "h1", "h2", "h3", "h4", "h5", "h6", "p", "div", "span", "ul", "ol", "li", "dl", "dt", "dd",
        "table", "tr", "th", "td", "blockquote", "pre", "code", "a", "button", "img", "figure", "figcaption")
    private val styleDisplays = setOf("none", "block", "inline", "inline-block", "flex", "inline-flex",
        "grid", "inline-grid", "table", "table-row", "table-cell", "list-item", "contents")
    private val styleColor = Regex("#[0-9A-F]{8}")

    fun cssMetadata(source: JSONObject): JSONObject {
        val input = source.getJSONArray("samples")
        require(input.length() <= 8) { "invalid_css_metadata" }
        val output = org.json.JSONArray()
        val seen = mutableSetOf<Int>()
        val positions = setOf("static", "relative", "absolute", "fixed", "sticky")
        for (i in 0 until input.length()) {
            val item = input.getJSONObject(i)
            val ordinal = item.getInt("ordinal")
            val tag = item.getString("tag")
            val display = item.getString("display")
            val color = item.getString("color")
            val background = item.getString("background")
            val size = item.getDouble("font_size_px")
            val weight = item.getInt("font_weight")
            require(ordinal in 1..4000 && seen.add(ordinal) && tag in styleTags && display in styleDisplays &&
                styleColor.matches(color) && styleColor.matches(background) && size.isFinite() &&
                size in 0.0..256.0 && weight in 100..900) { "invalid_css_metadata" }
            val position = item.getString("position")
            require(position in positions) { "invalid_css_metadata" }
            val sample = JSONObject().put("ordinal", ordinal).put("tag", tag).put("display", display)
                .put("color", color).put("background", background).put("font_size_px", size).put("font_weight", weight)
                .put("position", position)
            for (name in listOf("width_px", "height_px", "margin_top_px", "padding_top_px", "gap_px")) {
                require(item.has(name)) { "invalid_css_metadata" }
                if (item.isNull(name)) sample.put(name, JSONObject.NULL)
                else {
                    val value = item.getDouble(name)
                    val min = if (name == "margin_top_px") -8192.0 else 0.0
                    require(value.isFinite() && value in min..8192.0) { "invalid_css_metadata" }
                    sample.put(name, value)
                }
            }
            output.put(sample)
        }
        val sheets = source.getInt("stylesheets")
        require(sheets in 0..4000) { "invalid_css_metadata" }
        return JSONObject().put("samples", output).put("stylesheets", sheets)
            .put("truncated", source.getBoolean("truncated"))
    }

    fun scriptMetadata(source: JSONObject): JSONObject {
        val scanned = source.getInt("scanned")
        val output = JSONObject().put("scanned", scanned)
        require(scanned in 0..256) { "invalid_script_metadata" }
        for (name in listOf("inline", "external", "module", "async", "defer", "same_origin")) {
            val count = source.getInt(name)
            require(count in 0..scanned) { "invalid_script_metadata" }
            output.put(name, count)
        }
        require(output.getInt("inline") + output.getInt("external") == scanned &&
            output.getInt("same_origin") <= output.getInt("external")) { "invalid_script_metadata" }
        return output.put("truncated", source.getBoolean("truncated"))
    }

    suspend fun captureWindow(activity: Activity): JSONObject {
        fun safeWindow() = activity.hasWindowFocus() && !activity.isFinishing && !activity.isDestroyed &&
            activity.window.attributes.flags and WindowManager.LayoutParams.FLAG_SECURE == 0 &&
            (android.os.Build.VERSION.SDK_INT < 30 ||
                activity.window.decorView.rootWindowInsets?.isVisible(android.view.WindowInsets.Type.ime()) == false)
        require(android.os.Build.VERSION.SDK_INT >= 26 && safeWindow()) { "capture_unavailable" }
        val root = activity.window.decorView
        require(root.isAttachedToWindow && root.isShown && root.width > 0 && root.height > 0) { "capture_unavailable" }
        val factor = minOf(1.0, 960.0 / root.width, 540.0 / root.height)
        val bitmap = Bitmap.createBitmap((root.width * factor).toInt().coerceAtLeast(1),
            (root.height * factor).toInt().coerceAtLeast(1), Bitmap.Config.ARGB_8888)
        val completed = CompletableDeferred<Int>()
        try {
            PixelCopy.request(activity.window, bitmap, { code -> completed.complete(code) }, Handler(Looper.getMainLooper()))
            val code = withTimeoutOrNull(1500L) { completed.await() }
            require(code == PixelCopy.SUCCESS && safeWindow() && root.isShown) { "capture_unavailable" }
            val result = withContext(Dispatchers.Default) {
                val bytes = ByteArrayOutputStream()
                check(bitmap.compress(Bitmap.CompressFormat.JPEG, 72, bytes))
                if (bytes.size() > 256 * 1024) {
                    bytes.reset(); check(bitmap.compress(Bitmap.CompressFormat.JPEG, 45, bytes))
                }
                require(bytes.size() in 1..256 * 1024) { "screenshot_too_large" }
                JSONObject().put("width", bitmap.width).put("height", bitmap.height)
                    .put("mime", "image/jpeg").put("image_base64", Base64.encodeToString(bytes.toByteArray(), Base64.NO_WRAP))
            }
            require(safeWindow() && root.isShown) { "capture_unavailable" }
            return result
        } finally {
            // PixelCopy writes asynchronously. Never recycle its target while a timed-out callback
            // may still own it; the bounded bitmap becomes collectable when that callback returns.
            if (completed.isCompleted) bitmap.recycle()
        }
    }
}
