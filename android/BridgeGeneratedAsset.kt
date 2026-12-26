package com.phlox.tvwebbrowser.webengine.webview

import android.net.Uri
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import androidx.webkit.WebViewAssetLoader
import com.phlox.tvwebbrowser.BridgeGeneratedPreview
import java.io.ByteArrayInputStream
import java.util.UUID

/** An in-memory, one-document HTTPS origin. No asset/file directory is exposed.
 * Only WebView's main-frame GET to the exact URL is intercepted. */
internal class BridgeGeneratedAsset(
    val logicalUrl: String,
    val document: BridgeGeneratedPreview.MainFrameDocument
) {
    private val domain = "tvbridge-generated-${UUID.randomUUID()}.invalid"
    val url = "https://$domain/document/index.html"
    private val bytes = document.html.toByteArray(Charsets.UTF_8)
    private val assetLoader = WebViewAssetLoader.Builder().setDomain(domain)
        .addPathHandler("/document/") { path ->
            if (path == "index.html") response() else null
        }.build()

    fun isDocumentUrl(candidate: String?): Boolean = candidate?.substringBefore('#') == url
    fun isLocalOrigin(candidate: Uri): Boolean =
        candidate.host?.lowercase(java.util.Locale.ROOT)?.let { it.endsWith(".invalid") || it == "appassets.androidplatform.net" } == true

    fun intercept(request: WebResourceRequest): WebResourceResponse? =
        if (request.isForMainFrame && request.method == "GET" && isDocumentUrl(request.url.toString()))
            assetLoader.shouldInterceptRequest(request.url) else null

    private fun response() = WebResourceResponse(
        "text/html", "UTF-8", 200, "OK",
        mapOf(
            "Content-Security-Policy" to BridgeGeneratedPreview.MAIN_FRAME_CSP,
            "Cache-Control" to "no-store",
            "Referrer-Policy" to "no-referrer",
            "X-Content-Type-Options" to "nosniff",
            "Permissions-Policy" to "camera=(), microphone=(), geolocation=(), payment=(), usb=()"
        ),
        ByteArrayInputStream(bytes)
    )
}
