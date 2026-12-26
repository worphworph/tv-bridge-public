package com.bernaferrari.changedetection.browser

import org.json.JSONArray
import org.json.JSONTokener
import java.net.URI
import java.io.IOException

data class WebViewScreenshot(val contentType: String, val bytes: ByteArray, val width: Int, val height: Int, val title: String? = null, val icon: String? = null)

internal fun validateBrowserSessionState(requestedUrl: String, value: String) {
    val state = JSONArray(JSONTokener(value).nextValue() as String)
    require(state.length() == 2)
    if (state.getBoolean(1) && URI(requestedUrl).normalize() != URI(state.getString(0)).normalize())
        throw IOException("Sign in separately before capturing this page")
}
internal object RenderedCaptureScripts {
    const val SESSION = """JSON.stringify([window.location.href,Array.from(document.querySelectorAll('input[type=password]')).some(function(e){var r=e.getBoundingClientRect(),s=getComputedStyle(e);return r.width>0&&r.height>0&&s.display!=='none'&&s.visibility!=='hidden'})])"""
}
