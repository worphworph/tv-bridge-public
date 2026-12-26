package com.phlox.tvwebbrowser.webengine.webview

import android.app.ActivityManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.view.View
import android.webkit.*
import com.bernaferrari.changedetection.browser.AndroidPageCapture
import com.phlox.tvwebbrowser.webengine.BridgeThumbnailLease
import com.phlox.tvwebbrowser.webengine.BridgeThumbnailProfile
import com.phlox.tvwebbrowser.webengine.BridgeThumbnailDepth
import com.phlox.tvwebbrowser.webengine.WebEngineFactory
import kotlinx.coroutines.*
import java.io.ByteArrayInputStream

/** Opt-in detached viewport capture: Change Detection 3.3 + its pinned KMPwright library.
 * Owns a separate non-login profile; never borrows or attaches a visible tab's view.
 */
internal object BridgeBackgroundThumbnail {
    private val profileName by lazy { "bridge_generated_thumbnail_" + java.util.UUID.randomUUID() }

    fun supported(): Boolean = WebViewProfiles.isSupported

    private fun enoughMemory(context: Context, profile: BridgeThumbnailProfile): Boolean {
        val info = ActivityManager.MemoryInfo()
        val manager = context.getSystemService(ActivityManager::class.java) ?: return false
        manager.getMemoryInfo(info)
        return !info.lowMemory && info.availMem >= info.threshold + 256L * 1024 * 1024 + profile.offscreenBytes
    }

    suspend fun capture(context: Context, url: String, profile: BridgeThumbnailProfile): Bitmap? =
        withContext(Dispatchers.Main.immediate) {
            if (!supported() || !enoughMemory(context, profile) ||
                WebEngineFactory.siteFilter?.active == true) return@withContext null
            val lease = BridgeThumbnailLease.tryAcquire() ?: return@withContext null
            var web: WebView? = null
            var ownedBitmap: Bitmap? = null
            var transferred = false
            try {
                val view = WebViewProfiles.bareView(android.view.ContextThemeWrapper(context, android.R.style.Theme_DeviceDefault_Light_NoActionBar), profileName)
                web = view
                view.setBackgroundColor(android.graphics.Color.WHITE)
                view.settings.apply {
                    javaScriptEnabled = true
                    domStorageEnabled = true
                    allowFileAccess = false
                    allowContentAccess = false
                    loadWithOverviewMode = true
                    useWideViewPort = true
                    mediaPlaybackRequiresUserGesture = true
                    javaScriptCanOpenWindowsAutomatically = false
                    setSupportMultipleWindows(false)
                    setGeolocationEnabled(false)
                }
                // No downloads, permissions, external intents or native JS bridges.
                view.webChromeClient = object : WebChromeClient() {
                    override fun onPermissionRequest(request: PermissionRequest) { request.deny() }
                    override fun onGeolocationPermissionsShowPrompt(origin: String, callback: GeolocationPermissions.Callback) {
                        callback.invoke(origin, false, false)
                    }
                }
                view.setDownloadListener { _, _, _, _, _ -> }
                val width = profile.width
                val height = profile.height
                view.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY))
                view.layout(0, 0, width, height)
                val source = Uri.parse(url)
                val capture = AndroidPageCapture(view, width, height) { request ->
                    val page = if (request.isForMainFrame) request.url else source
                    val headers = request.requestHeaders
                    val destination = headers.entries.firstOrNull { it.key.equals("Sec-Fetch-Dest", true) }?.value
                    val kind = com.phlox.tvwebbrowser.adblock.ResourceType.webExtensionTypeFromDestination(destination, request.isForMainFrame)
                    val accept = headers.entries.firstOrNull { it.key.equals("Accept", true) }?.value
                    val blocked = WebEngineFactory.adBlocker?.shouldBlockWithMethod(request.url, kind, accept, request.isForMainFrame, page, page, request.method) == true
                    if (blocked) WebResourceResponse("text/plain", "UTF-8", ByteArrayInputStream(ByteArray(0))).apply { setStatusCodeAndReasonPhrase(403, "Blocked") }
                    else null
                }
                val shot = withTimeoutOrNull(40_000) { capture.capture(url, 5_000, height).also { capture.captureValidator()() } }
                    ?: return@withContext null
                if (shot.width !in 1..width+1 || shot.height !in 1..height+1 ||
                    shot.bytes.size.toLong() > profile.maxEncodedBytes || !enoughMemory(context, profile)) return@withContext null
                val result = withContext(Dispatchers.Default) {
                    val config = if (profile.depth == BridgeThumbnailDepth.RGB16) Bitmap.Config.RGB_565 else Bitmap.Config.ARGB_8888
                    val options = BitmapFactory.Options().apply { inPreferredConfig = config }
                    var bitmap = BitmapFactory.decodeByteArray(shot.bytes, 0, shot.bytes.size, options)
                        ?: return@withContext null
                    ownedBitmap = bitmap
                    if (bitmap.config != config) {
                        val converted = bitmap.copy(config, false) ?: return@withContext null
                        bitmap.recycle()
                        bitmap = converted
                        ownedBitmap = bitmap
                    }
                    if (bitmap.width > width + 1 || bitmap.height > height + 1) { bitmap.recycle(); return@withContext null }
                    // Reject only a truly uniform sample, unlike the obsolete low-contrast heuristic.
                    val first = bitmap.getPixel(bitmap.width / 16, bitmap.height / 16)
                    val uniform = (0..14).all { y -> (0..14).all { x ->
                        bitmap.getPixel((x+1)*bitmap.width/16, (y+1)*bitmap.height/16) == first
                    } }
                    if (uniform) null else bitmap
                }
                currentCoroutineContext().ensureActive()
                transferred = result != null
                result
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (error: Exception) {
                android.util.Log.w("BridgeBackgroundThumb", "Capture failed: " + error.javaClass.simpleName)
                null
            } catch (_: OutOfMemoryError) {
                android.util.Log.w("BridgeBackgroundThumb", "Memory limit")
                null
            } finally {
                // Same lifecycle as upstream's factory, without clearing shared Chromium cache.
                web?.let { view ->
                    runCatching { view.stopLoading() }
                    runCatching { view.clearHistory() }
                    runCatching { view.webChromeClient = WebChromeClient(); view.webViewClient = WebViewClient() }
                    runCatching { view.removeAllViews() }
                    runCatching { view.destroy() }
                }
                if (!transferred) ownedBitmap?.takeUnless { it.isRecycled }?.recycle()
                lease.release()
            }
        }
}
