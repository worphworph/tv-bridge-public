"""Configurable thumbnail quality; applied after all v53 thumbnail/status overlays."""
from pathlib import Path

def apply(root, here):
    app=root/'app/src/main/java/com/phlox/tvwebbrowser'
    common=root/'app/common/src/main/java/com/phlox/tvwebbrowser'
    gecko=root/'app/gecko/src/main/java/com/phlox/tvwebbrowser'
    tests=root/'app/src/test/java/com/phlox/tvwebbrowser'
    Q='com.phlox.tvwebbrowser.webengine.'
    def edit(p, old, new):
        s=p.read_text()
        if s.count(old)!=1: raise RuntimeError(f'{p}: quality anchor {old[:120]!r} count {s.count(old)}')
        p.write_text(s.replace(old,new,1))
    for file in ('BridgeThumbnailProfile.kt','BridgeThumbnailPreferences.kt','BridgeThumbnailLease.kt'):
        (common/'webengine'/file).write_bytes((here/file).read_bytes())
    (root/'app/common/src/test/java/com/phlox/tvwebbrowser/webengine/BridgeThumbnailProfileTest.kt').write_bytes((here/'BridgeThumbnailProfileTest.kt').read_bytes())
    # Settings: same native D-pad rows as loaded tab retention.
    nav=app/'activity/main/SettingsNavigator.kt'; settings=app/'activity/main/AppSettings.kt'
    edit(nav,'        TV_BRIDGE_ENGINE, BRIDGE_LOADED_TAB_LIMIT,','        TV_BRIDGE_ENGINE, BRIDGE_LOADED_TAB_LIMIT, BRIDGE_THUMB_RESOLUTION, BRIDGE_THUMB_DEPTH, BRIDGE_THUMB_LOSSLESS, BRIDGE_THUMB_QUALITY, BRIDGE_THUMB_BUDGET,')
    edit(nav,'        val bridgeTabRetentionAvailable: Boolean get() = false','''        val bridgeThumbnailQualityAvailable: Boolean get() = false
        var bridgeThumbnailProfile: '''+Q+'''BridgeThumbnailProfile
            get() = '''+Q+'''BridgeThumbnailProfile.DEFAULT
            set(value) {}
        val bridgeTabRetentionAvailable: Boolean get() = false''')
    edit(settings,'    override val bridgeTabRetentionAvailable: Boolean get() = controller.bridgeTabRetentionAvailable','''    override val bridgeThumbnailQualityAvailable: Boolean get() = !AppContext.kidsProfile
    override var bridgeThumbnailProfile: '''+Q+'''BridgeThumbnailProfile
        get() = '''+Q+'''BridgeThumbnailPreferences.read(config.prefs)
        set(value) { '''+Q+'''BridgeThumbnailPreferences.write(config.prefs,value) }
    override val bridgeTabRetentionAvailable: Boolean get() = controller.bridgeTabRetentionAvailable''')
    edit(nav,'            Key.BRIDGE_LOADED_TAB_LIMIT -> {','''            Key.BRIDGE_THUMB_RESOLUTION -> {
                if (!tvUi || !store.bridgeThumbnailQualityAvailable) return
                val value = '''+Q+'''BridgeThumbnailResolution.entries.getOrNull(index) ?: return
                store.bridgeThumbnailProfile = store.bridgeThumbnailProfile.copy(resolution = value)
            }
            Key.BRIDGE_THUMB_DEPTH -> {
                if (!tvUi || !store.bridgeThumbnailQualityAvailable) return
                val value = '''+Q+'''BridgeThumbnailDepth.entries.getOrNull(index) ?: return
                store.bridgeThumbnailProfile = store.bridgeThumbnailProfile.copy(depth = value)
            }
            Key.BRIDGE_LOADED_TAB_LIMIT -> {''')
    edit(nav,'            Key.BRIDGE_ADAPTIVE_THEME -> if (tvUi && store.bridgeColorsAvailable) store.bridgeAdaptiveTheme = !store.bridgeAdaptiveTheme','''            Key.BRIDGE_ADAPTIVE_THEME -> if (tvUi && store.bridgeColorsAvailable) store.bridgeAdaptiveTheme = !store.bridgeAdaptiveTheme
            Key.BRIDGE_THUMB_LOSSLESS -> if (tvUi && store.bridgeThumbnailQualityAvailable)
                store.bridgeThumbnailProfile = store.bridgeThumbnailProfile.copy(lossless = !store.bridgeThumbnailProfile.lossless)''')
    edit(nav,'    fun setSlider(key: Key, value: Int) {','''    fun setSlider(key: Key, value: Int) {
        if (key == Key.BRIDGE_THUMB_QUALITY) {
            if (!tvUi || !store.bridgeThumbnailQualityAvailable || store.bridgeThumbnailProfile.lossless) return
            val quality = value.coerceIn(10,100)
            if (quality == store.bridgeThumbnailProfile.quality) return
            store.bridgeThumbnailProfile = store.bridgeThumbnailProfile.copy(quality = quality)
            render()
            return
        }''')
    edit(nav,'        sections += Section(string(R.string.history), listOf(Row.Choice(Key.HISTORY_RETENTION,','''        if (tvUi && store.bridgeThumbnailQualityAvailable) {
            val p = store.bridgeThumbnailProfile
            val rows = arrayListOf<Row>(
                Row.Choice(Key.BRIDGE_THUMB_RESOLUTION, string(R.string.bridge_thumb_resolution), null,
                    listOf("960 × 540", "1280 × 720", "1920 × 1080"), p.resolution.ordinal, segmented = true),
                Row.Choice(Key.BRIDGE_THUMB_DEPTH, string(R.string.bridge_thumb_depth), null,
                    listOf("16 bit", "32 bit"), p.depth.ordinal, segmented = true),
                Row.Toggle(Key.BRIDGE_THUMB_LOSSLESS, string(R.string.bridge_thumb_lossless),
                    string(R.string.bridge_thumb_lossless_summary), p.lossless)
            )
            if (!p.lossless) rows += Row.Slider(Key.BRIDGE_THUMB_QUALITY,
                string(R.string.bridge_thumb_quality), null, p.quality, 10, 100, "${p.quality}%")
            fun mib(bytes: Long) = String.format(java.util.Locale.getDefault(), "%.1f", bytes / 1048576.0)
            rows += Row.Info(Key.BRIDGE_THUMB_BUDGET, string(R.string.bridge_thumb_budget),
                context.getString(R.string.bridge_thumb_budget_summary, mib(p.decodedBytes), mib(p.maxEncodedBytes)))
            sections += Section(string(R.string.bridge_thumb_section), rows)
        }
        sections += Section(string(R.string.history), listOf(Row.Choice(Key.HISTORY_RETENTION,''')
    for lang in ('values','values-pl'):
        (root/'app/src/main/res'/lang).mkdir(parents=True,exist_ok=True)
        (root/'app/src/main/res'/lang/'bridge_thumbnail_quality.xml').write_bytes((here/('bridge_thumbnail_quality_pl.xml' if lang=='values-pl' else 'bridge_thumbnail_quality.xml')).read_bytes())
    # Managed geometry and memory guard.
    policy=common/'webengine/BridgeThumbnailPolicy.kt'
    edit(policy,'    const val MAX_WIDTH = 1280\n    const val MAX_HEIGHT = 720','    const val MAX_WIDTH = 1920\n    const val MAX_HEIGHT = 1080')
    edit(policy,'    const val MAX_ENCODED_BYTES = 4L * 1024L * 1024L','    const val MAX_ENCODED_BYTES = 10L * 1024L * 1024L')
    edit(policy,'''    fun size(width: Int, height: Int): Size? {
        if (width <= 0 || height <= 0) return null
        if (width <= MAX_WIDTH && height <= MAX_HEIGHT) return Size(width, height)
        val scale = minOf(MAX_WIDTH.toDouble() / width, MAX_HEIGHT.toDouble() / height)''','''    fun size(width: Int, height: Int, profile: BridgeThumbnailProfile = BridgeThumbnailProfile.LEGACY_FIXED): Size? {
        if (width <= 0 || height <= 0) return null
        if (width <= profile.width && height <= profile.height) return Size(width, height)
        val scale = minOf(profile.width.toDouble() / width, profile.height.toDouble() / height)''')
    policytest=root/'app/common/src/test/java/com/phlox/tvwebbrowser/webengine/BridgeThumbnailPolicyTest.kt'
    edit(policytest,'assertEquals(3686400, BridgeThumbnailPolicy.MAX_BITMAP_BYTES)','assertEquals(8294400, BridgeThumbnailPolicy.MAX_BITMAP_BYTES)')
    edit(policytest,'assertEquals(7372800, BridgeThumbnailPolicy.MAX_BITMAP_BYTES * BridgeThumbnailPolicy.CLEAN_CACHE_COUNT)','assertEquals(16588800, BridgeThumbnailPolicy.MAX_BITMAP_BYTES * BridgeThumbnailPolicy.CLEAN_CACHE_COUNT)')
    bitmap=common/'webengine/BridgeThumbnailBitmap.kt'
    edit(bitmap,'    fun create(width: Int, height: Int, config: Bitmap.Config): Bitmap? {\n        val size = BridgeThumbnailPolicy.size(width, height) ?: return null','''    fun create(width: Int, height: Int, profile: BridgeThumbnailProfile): Bitmap? =
        create(width,height, if (profile.depth == BridgeThumbnailDepth.RGB16) Bitmap.Config.RGB_565 else Bitmap.Config.ARGB_8888, profile)

    fun create(width: Int, height: Int, config: Bitmap.Config,
               profile: BridgeThumbnailProfile = BridgeThumbnailProfile.LEGACY_FIXED): Bitmap? {
        val size = BridgeThumbnailPolicy.size(width, height,profile) ?: return null''')
    edit(bitmap,'    fun useful(bitmap: Bitmap): Boolean {','''    /** Called before actual rendering, never while navigating/focusing rows or polling. */
    fun memoryAvailable(context: android.content.Context, bytes: Long): Boolean = runCatching {
        val manager = context.getSystemService(android.app.ActivityManager::class.java) ?: return false
        val info = android.app.ActivityManager.MemoryInfo().also(manager::getMemoryInfo)
        !info.lowMemory && info.availMem >= info.threshold + bytes + 16L * 1024L * 1024L
    }.getOrDefault(false)

    fun useful(bitmap: Bitmap): Boolean {''')
    # Preserve old non-thumbnail screenshot API default geometry. Explicit profile from callers below.
    iface=common/'webengine/WebEngine.kt'
    edit(iface,'suspend fun renderThumbnail(bitmap: Bitmap?, onScreen: Boolean = false): Bitmap?', 'suspend fun renderThumbnail(bitmap: Bitmap?, onScreen: Boolean = false, profile: BridgeThumbnailProfile = BridgeThumbnailProfile.LEGACY_FIXED): Bitmap?')
    fake=tests/'browser/FakeWebEngine.kt'
    edit(fake,'override suspend fun renderThumbnail(bitmap: Bitmap?, onScreen: Boolean): Bitmap?','override suspend fun renderThumbnail(bitmap: Bitmap?, onScreen: Boolean, profile: '+Q+'BridgeThumbnailProfile): Bitmap?')
    web=app/'webengine/webview/WebViewWebEngine.kt'
    edit(web,'    override suspend fun renderThumbnail(bitmap: Bitmap?, onScreen: Boolean): Bitmap? {\n        val view = webView ?: return null','''    override suspend fun renderThumbnail(bitmap: Bitmap?, onScreen: Boolean, profile: '''+Q+'''BridgeThumbnailProfile): Bitmap? {
        val view = webView ?: return null
        if (!'''+Q+'''BridgeThumbnailBitmap.memoryAvailable(view.context, profile.decodedBytes)) return null
        val lease = '''+Q+'''BridgeThumbnailLease.tryAcquire() ?: return null
        try {''')
    edit(web,'WebViewScreenCapture.capture(view, cursorLayout, window, null)','WebViewScreenCapture.capture(view, cursorLayout, window, null, profile, lease)')
    edit(web,'        } else view.renderThumbnail(null)','        } else view.renderThumbnail(null, profile)')
    edit(web,'        return image\n    }\n\n    override fun onAttachToWindow','        return image\n        } finally { lease.release() }\n    }\n\n    override fun onAttachToWindow')
    webex=app/'webengine/webview/WebViewEx.kt'
    edit(webex,'    fun renderThumbnail(bitmap: Bitmap?): Bitmap? {','    fun renderThumbnail(bitmap: Bitmap?, profile: '+Q+'BridgeThumbnailProfile): Bitmap? {')
    edit(webex,'.create(width, height, Bitmap.Config.ARGB_8888) ?: return null','.create(width, height, profile) ?: return null')
    pix=app/'webengine/webview/WebViewScreenCapture.kt'
    edit(pix,'window: Window, bitmap: Bitmap?): Bitmap? {\n        if (Build.VERSION.SDK_INT','window: Window, bitmap: Bitmap?, profile: '+Q+'BridgeThumbnailProfile, lease: '+Q+'BridgeThumbnailLease.Token): Bitmap? {\n        if (Build.VERSION.SDK_INT')
    edit(pix,'return copy(view, window, bitmap)','return copy(view, window, bitmap, profile, lease)')
    edit(pix,'private suspend fun copy(view: View, window: Window, bitmap: Bitmap?): Bitmap?','private suspend fun copy(view: View, window: Window, bitmap: Bitmap?, profile: '+Q+'BridgeThumbnailProfile, lease: '+Q+'BridgeThumbnailLease.Token): Bitmap?')
    edit(pix,'.create(view.width, view.height, Bitmap.Config.ARGB_8888) ?: return null','.create(view.width, view.height, profile) ?: return null')
    edit(pix,'''                PixelCopy.request(window, rect, target, { result ->
                    if (continuation.isActive) continuation.resume(result)
                }, Handler(Looper.getMainLooper()))''','''                lease.retain()
                try {
                    PixelCopy.request(window, rect, target, { result ->
                        try {
                            if (continuation.isActive) continuation.resume(result)
                            else target.recycle()
                        } finally { lease.release() }
                    }, Handler(Looper.getMainLooper()))
                } catch (e: Exception) {
                    lease.release()
                    throw e
                }''')
    edit(pix,'            Log.w(TAG, "can not copy the window", e)\n            return null','            Log.w(TAG, "can not copy the window", e)\n            target.recycle()\n            return null')
    edit(pix,'            Log.w(TAG, "copy of the window failed: $result")\n            return null','            Log.w(TAG, "copy of the window failed: $result")\n            target.recycle()\n            return null')
    # Gecko requires ARGB for native screenshot target; only 16-bit mode makes an extra bounded conversion.
    gw=gecko/'webengine/gecko/GeckoWebEngine.kt'
    edit(gw,'override suspend fun renderThumbnail(bitmap: Bitmap?, onScreen: Boolean): Bitmap? {\n        return webView?.renderThumbnail(bitmap)','override suspend fun renderThumbnail(bitmap: Bitmap?, onScreen: Boolean, profile: '+Q+'BridgeThumbnailProfile): Bitmap? {\n        return webView?.renderThumbnail(bitmap,profile)')
    gx=gecko/'webengine/gecko/GeckoViewEx.kt'
    edit(gx,'''    suspend fun renderThumbnail(bitmap: Bitmap?): Bitmap? {
        val screenshotBuilder = screenshot() ?: return null
        val thumbnail = '''+Q+'''BridgeThumbnailBitmap
            .create(width, height, Bitmap.Config.ARGB_8888) ?: return null''','''    suspend fun renderThumbnail(bitmap: Bitmap?, profile: '''+Q+'''BridgeThumbnailProfile): Bitmap? {
        val screenshotBuilder = screenshot() ?: return null
        val nativeProfile = profile.copy(depth = '''+Q+'''BridgeThumbnailDepth.RGB32)
        val convert = profile.depth != nativeProfile.depth
        val bytes = nativeProfile.decodedBytes + if (convert) profile.decodedBytes else 0L
        if (!'''+Q+'''BridgeThumbnailBitmap.memoryAvailable(context,bytes)) return null
        val lease = '''+Q+'''BridgeThumbnailLease.tryAcquire() ?: return null
        try {
        val thumbnail = '''+Q+'''BridgeThumbnailBitmap.create(width,height,nativeProfile) ?: return null''')
    edit(gx,'''        return withTimeoutOrNull(SCREENSHOT_TIMEOUT_MS) { capture(screenshotBuilder, target) }
            ?.takeIf('''+Q+'''BridgeThumbnailBitmap::useful)
    }

    private suspend fun capture(screenshotBuilder: ScreenshotBuilder, thumbnail: Bitmap): Bitmap? =''','''        val captured = withTimeoutOrNull(SCREENSHOT_TIMEOUT_MS) { capture(screenshotBuilder, target, lease) } ?: return null
        if (!'''+Q+'''BridgeThumbnailBitmap.useful(captured)) { captured.recycle(); return null }
        if (!convert) return captured
        return try { captured.copy(Bitmap.Config.RGB_565,false) }
        catch (_: OutOfMemoryError) { null }
        finally { captured.recycle() }
        } finally { lease.release() }
    }

    private suspend fun capture(screenshotBuilder: ScreenshotBuilder, thumbnail: Bitmap, lease: '''+Q+'''BridgeThumbnailLease.Token): Bitmap? =''')
    edit(gx,'''            val screenshotResult = try {
                screenshotBuilder.bitmap(thumbnail).capture()
            } catch (e: Throwable) {
                e.printStackTrace()
                it.resume(null)
                return@suspendCancellableCoroutine
            }
            screenshotResult.then({ bitmap ->
                Log.d(GeckoWebEngine.TAG, "Screenshot captured")
                it.resume(thumbnail)
                GeckoResult.fromValue(bitmap)
            }, { throwable ->
                Log.e(GeckoWebEngine.TAG, "Screenshot failed", throwable)
                it.resume(null)
                GeckoResult.fromValue(null)
            })''','''            lease.retain()
            val screenshotResult = try {
                screenshotBuilder.bitmap(thumbnail).capture()
            } catch (e: Throwable) {
                lease.release()
                thumbnail.recycle()
                e.printStackTrace()
                it.resume(null)
                return@suspendCancellableCoroutine
            }
            screenshotResult.then({ bitmap ->
                try {
                    Log.d(GeckoWebEngine.TAG, "Screenshot captured")
                    if (it.isActive) it.resume(thumbnail) else thumbnail.recycle()
                    GeckoResult.fromValue(bitmap)
                } finally { lease.release() }
            }, { throwable ->
                try {
                    Log.e(GeckoWebEngine.TAG, "Screenshot failed", throwable)
                    thumbnail.recycle()
                    if (it.isActive) it.resume(null)
                    GeckoResult.fromValue(null)
                } finally { lease.release() }
            })''')
    # The true document snapshot carries its immutable profile through the queued write.
    tab=common/'model/BrowserTab.kt'
    edit(tab,'data class ThumbnailWrite(val bitmap: Bitmap, val sourceUrl: String, val revision: Long, val epoch: Long, val rgb: Int?)','data class ThumbnailWrite(val bitmap: Bitmap, val sourceUrl: String, val revision: Long, val epoch: Long, val rgb: Int?, val profile: '+Q+'BridgeThumbnailProfile)')
    edit(tab,'    private var thumbnailSourceEpoch = -1L','    private var thumbnailSourceEpoch = -1L\n    private var thumbnailProfile: '+Q+'BridgeThumbnailProfile? = null')
    edit(tab,'    var bridgeThumbnailAttemptEpoch = -1L','    var bridgeThumbnailAttemptEpoch = -1L\n    var bridgeThumbnailAttemptProfile: String? = null')
    edit(tab,'''    fun updateThumbnail(thumbnail: Bitmap) {
        if (thumbnail.isRecycled || !canReplaceThumbnail(thumbnail, pageUrl ?: url, bridgeAdaptiveCommittedEpoch)) return
        this.thumbnail = thumbnail''','''    fun updateThumbnail(thumbnail: Bitmap, profile: '''+Q+'''BridgeThumbnailProfile = '''+Q+'''BridgeThumbnailProfile.LEGACY_FIXED) {
        if (thumbnail.isRecycled || !canReplaceThumbnail(thumbnail, pageUrl ?: url, bridgeAdaptiveCommittedEpoch,profile)) return
        this.thumbnail = thumbnail
        thumbnailProfile = profile''')
    edit(tab,'pendingThumbnail = ThumbnailWrite(thumbnail, thumbnailSourceUrl!!, ++thumbnailRevision, thumbnailSourceEpoch, thumbnailAdaptiveRgb)','pendingThumbnail = ThumbnailWrite(thumbnail, thumbnailSourceUrl!!, ++thumbnailRevision, thumbnailSourceEpoch, thumbnailAdaptiveRgb,profile)')
    edit(tab,'    fun canReplaceThumbnail(bitmap: Bitmap, sourceUrl: String, epoch: Long): Boolean {','    fun canReplaceThumbnail(bitmap: Bitmap, sourceUrl: String, epoch: Long, profile: '+Q+'BridgeThumbnailProfile = '+Q+'BridgeThumbnailProfile.LEGACY_FIXED): Boolean {')
    edit(tab,'        if (old.isRecycled || thumbnailSourceUrl != sourceUrl || thumbnailSourceEpoch != epoch) return true','        if (old.isRecycled || thumbnailSourceUrl != sourceUrl || thumbnailSourceEpoch != epoch || thumbnailProfile?.tag != profile.tag) return true')
    edit(tab,'    fun matchesCurrentDocumentThumbnail(bitmap: Bitmap): Boolean =','''    fun hasCurrentProfileThumbnail(profile: '''+Q+'''BridgeThumbnailProfile): Boolean =
        hasCurrentDocumentThumbnail() && thumbnailProfile?.tag == profile.tag

    fun matchesCurrentDocumentThumbnail(bitmap: Bitmap): Boolean =''')
    edit(tab,'        val known = thumbnailPersistedHash == expectedHash','        thumbnailProfile = '+Q+'BridgeThumbnailProfile.fromFileName(expectedHash)\n        val known = thumbnailPersistedHash == expectedHash')
    edit(tab,'            thumbnailSourceEpoch = write.epoch\n            thumbnailAdaptiveRgb = adaptiveRgbFor','            thumbnailSourceEpoch = write.epoch\n            thumbnailProfile = write.profile\n            thumbnailAdaptiveRgb = adaptiveRgbFor')
    # Storage keeps old bytes, only newly rendered snapshots receive profile tags/codec.
    store=app/'browser/TabFilesStore.kt'
    edit(store,'[a-f0-9-]{36}\\\\.(?:webp|png)','[a-f0-9-]{36}(?:-p(?:540|720|1080)d(?:16|32)(?:l|q(?:[1-9][0-9]|100)))?\\\\.(?:webp|png)'.replace('\\\\','\\\\'))
    edit(store,'                       keepOld: Boolean = false): String? {','                       keepOld: Boolean = false, profile: '+Q+'BridgeThumbnailProfile = '+Q+'BridgeThumbnailProfile.LEGACY_FIXED): String? {')
    edit(store,'''        val webp = Build.VERSION.SDK_INT >= Build.VERSION_CODES.R
        val name = (privateHomeKey?.let { PRIVATE_HOME_PREFIX + it + "-" } ?: "") +
            UUID.randomUUID().toString() + (if (webp) ".webp" else ".png")
        val destination = thumbnailFile(name)
        val temporary = File(dir, name + ".tmp")
        val format = if (webp) Bitmap.CompressFormat.WEBP_LOSSLESS else Bitmap.CompressFormat.PNG''','''        val modernWebp = Build.VERSION.SDK_INT >= Build.VERSION_CODES.R
        val webp = modernWebp || !profile.lossless
        val name = (privateHomeKey?.let { PRIVATE_HOME_PREFIX + it + "-" } ?: "") +
            UUID.randomUUID().toString() + "-" + profile.tag + (if (webp) ".webp" else ".png")
        val destination = thumbnailFile(name)
        val temporary = File(dir, name + ".tmp")
        @Suppress("DEPRECATION")
        val format = when {
            modernWebp && profile.lossless -> Bitmap.CompressFormat.WEBP_LOSSLESS
            modernWebp -> Bitmap.CompressFormat.WEBP_LOSSY
            profile.lossless -> Bitmap.CompressFormat.PNG
            else -> Bitmap.CompressFormat.WEBP
        }
        val quality = if (profile.lossless) THUMBNAIL_QUALITY else profile.quality''')
    edit(store,'''            val output = boundedThumbnail(thumbnail)
            bounded = output
            val success = temporary.outputStream().use { output.compress(format, THUMBNAIL_QUALITY, it) }
            if (!success || temporary.length() !in 1..MAX_THUMB_BYTES''','''            // Only real new captures reach this function; no existing preview is re-encoded.
            val output = boundedThumbnail(thumbnail,profile.width,profile.height)
            bounded = output
            val success = temporary.outputStream().use { output.compress(format, quality, it) }
            if (!success || temporary.length() !in 1..profile.maxEncodedBytes''')
    edit(store,'            Log.e(TAG, "writeThumbnail", e)\n            return oldName\n        } finally {','            Log.e(TAG, "writeThumbnail", e)\n            return oldName\n        } catch (_: OutOfMemoryError) {\n            return oldName\n        } finally {')
    edit(store,'    private fun boundedThumbnail(bitmap: Bitmap): Bitmap {\n        val scale = minOf(1.0, MAX_THUMB_W.toDouble() / bitmap.width, MAX_THUMB_H.toDouble() / bitmap.height)','    private fun boundedThumbnail(bitmap: Bitmap, maxW: Int = MAX_THUMB_W, maxH: Int = MAX_THUMB_H): Bitmap {\n        val scale = minOf(1.0, maxW.toDouble() / bitmap.width, maxH.toDouble() / bitmap.height)')
    edit(store,'''            var sample = 1
            while ((bounds.outWidth.toLong() + sample - 1) / sample > MAX_THUMB_W ||
                (bounds.outHeight.toLong() + sample - 1) / sample > MAX_THUMB_H)''','''            val profile = '''+Q+'''BridgeThumbnailProfile.fromFileName(file.name)
            val maxW = profile?.width ?: MAX_THUMB_W
            val maxH = profile?.height ?: MAX_THUMB_H
            var sample = 1
            while ((bounds.outWidth.toLong() + sample - 1) / sample > maxW ||
                (bounds.outHeight.toLong() + sample - 1) / sample > maxH)''')
    edit(store,'                inPreferredConfig = Bitmap.Config.ARGB_8888','                inPreferredConfig = if (profile?.depth == '+Q+'BridgeThumbnailDepth.RGB16) Bitmap.Config.RGB_565 else Bitmap.Config.ARGB_8888')
    edit(store,'            val bounded = boundedThumbnail(decoded)','''            val bounded = boundedThumbnail(decoded,maxW,maxH)
            if (bounded !== decoded) decoded.recycle()
            val wanted = if (profile?.depth == '''+Q+'''BridgeThumbnailDepth.RGB16) Bitmap.Config.RGB_565 else Bitmap.Config.ARGB_8888
            if (bounded.config != wanted) {
                try { bounded.copy(wanted,false) } finally { bounded.recycle() }
            } else bounded''')
    edit(store,'\n            if (bounded !== decoded) decoded.recycle()\n            bounded\n        } catch (e: Exception)', '\n        } catch (e: Exception)')
    edit(store,'    private fun decodeThumbnail(file: File): Bitmap? {','    @Synchronized private fun decodeThumbnail(file: File): Bitmap? {')
    edit(store,'            Log.w(TAG, "loadThumbnail", e)\n            null\n        }','            Log.w(TAG, "loadThumbnail", e)\n            null\n        } catch (_: OutOfMemoryError) { null }')
    rgb=app/'browser/BridgeThumbnailRgb.kt'
    edit(rgb,'    private const val MAX_IMAGE_BYTES = 4L * 1024L * 1024L // shared encoded thumbnail ceiling','    private const val MAX_IMAGE_BYTES = 10L * 1024L * 1024L // shared encoded thumbnail ceiling')
    # Controller uses current preferences only to initiate; profile frozen for rendering/storage.
    ctrl=app/'browser/BrowserController.kt'
    edit(ctrl,'''    fun canCaptureThumbnail(tab: BrowserTab): Boolean =
        tab in tabsStates && tab.canEvictCachedThumbnail() &&
            tabsStates.count { !it.canEvictCachedThumbnail() } <
                '''+Q+'''BridgeThumbnailPolicy.MAX_PENDING_WRITES''','''    fun thumbnailProfile(): '''+Q+'''BridgeThumbnailProfile =
        '''+Q+'''BridgeThumbnailPreferences.read(AppContext.provideConfig().prefs)

    fun canCaptureThumbnail(tab: BrowserTab, profile: '''+Q+'''BridgeThumbnailProfile = thumbnailProfile()): Boolean =
        tab in tabsStates && tab.canEvictCachedThumbnail() && profile.tag == thumbnailProfile().tag &&
            tabsStates.count { !it.canEvictCachedThumbnail() } < profile.pendingCount''')
    edit(ctrl,'        limit: Int = '+Q+'BridgeThumbnailPolicy.CLEAN_CACHE_COUNT,','        limit: Int = thumbnailProfile().cacheCount,')
    edit(ctrl,'tabFiles.writeThumbnail(it.bitmap, compatibleOld, homeKey, keepOld = true)','tabFiles.writeThumbnail(it.bitmap, compatibleOld, homeKey, keepOld = true, profile = it.profile)')
    edit(ctrl,'''            val epoch = tab.bridgeAdaptiveCommittedEpoch
            val source = tab.url
            if (currentTab.value !== tab || tab.pageUrl != source || epoch != tab.bridgeAdaptiveDocumentEpoch ||
                !canCaptureThumbnail(tab) || tab.hasCurrentDocumentThumbnail() || tab.bridgeThumbnailAttemptEpoch == epoch) return''','''            val epoch = tab.bridgeAdaptiveCommittedEpoch
            val source = tab.url
            val profile = thumbnailProfile()
            if (currentTab.value !== tab || tab.pageUrl != source || epoch != tab.bridgeAdaptiveDocumentEpoch ||
                !canCaptureThumbnail(tab,profile) || tab.hasCurrentProfileThumbnail(profile) ||
                (tab.bridgeThumbnailAttemptEpoch == epoch && tab.bridgeThumbnailAttemptProfile == profile.tag)) return''')
    edit(ctrl,'''                    tab.bridgeAdaptiveCommittedEpoch != epoch || tab.bridgeThumbnailAttemptEpoch == epoch ||
                    !canCaptureThumbnail(tab)) return@launch
                val onScreen = host.thumbnailCaptureOnScreen() ?: return@launch
                tab.bridgeThumbnailAttemptEpoch = epoch
                val newThumbnail = tab.webEngine.renderThumbnail(null, onScreen = onScreen) ?: return@launch''','''                    tab.bridgeAdaptiveCommittedEpoch != epoch ||
                    (tab.bridgeThumbnailAttemptEpoch == epoch && tab.bridgeThumbnailAttemptProfile == profile.tag) ||
                    !canCaptureThumbnail(tab,profile)) return@launch
                val onScreen = host.thumbnailCaptureOnScreen() ?: return@launch
                tab.bridgeThumbnailAttemptEpoch = epoch
                tab.bridgeThumbnailAttemptProfile = profile.tag
                val newThumbnail = tab.webEngine.renderThumbnail(null, onScreen = onScreen, profile = profile) ?: return@launch''')
    edit(ctrl,'''                    canCaptureThumbnail(tab) && tab.canReplaceThumbnail(newThumbnail, source, epoch)) {
                    tab.updateThumbnail(newThumbnail)''','''                    canCaptureThumbnail(tab,profile) && tab.canReplaceThumbnail(newThumbnail, source, epoch,profile)) {
                    tab.updateThumbnail(newThumbnail,profile)''')
    shell=app/'activity/main/TvShell.kt'
    edit(shell,'''        if (!controller.canCaptureThumbnail(currentTab) || currentTab.hasCurrentDocumentThumbnail() || currentTab.loading ||''','''        val thumbnailProfile = controller.thumbnailProfile()
        if (!controller.canCaptureThumbnail(currentTab,thumbnailProfile) || currentTab.hasCurrentProfileThumbnail(thumbnailProfile) || currentTab.loading ||''')
    edit(shell,'currentTab.webEngine.renderThumbnail(null, onScreen = true)','currentTab.webEngine.renderThumbnail(null, onScreen = true, profile = thumbnailProfile)')
    edit(shell,'''                    controller.canCaptureThumbnail(currentTab) &&
                    currentTab.canReplaceThumbnail(image, captureUrl, captureEpoch)) {
                    currentTab.updateThumbnail(image)''','''                    controller.canCaptureThumbnail(currentTab,thumbnailProfile) &&
                    currentTab.canReplaceThumbnail(image, captureUrl, captureEpoch,thumbnailProfile)) {
                    currentTab.updateThumbnail(image,thumbnailProfile)''')
    # The phone switching surface uses the same budget and source profile.
    phone=app/'activity/main/view/PhoneTabSwitcher.kt'
    edit(phone,'''                current.webEngine.renderThumbnail(current.thumbnail)?.let { current.updateThumbnail(it) }
                adapter.updateThumbnail(current)''','''                val profile = controller.thumbnailProfile()
                if (controller.canCaptureThumbnail(current,profile)) {
                    val source = current.pageUrl ?: current.url
                    val epoch = current.bridgeAdaptiveCommittedEpoch
                    val image = current.webEngine.renderThumbnail(null,profile=profile)
                    if (image != null && controller.currentTab.value === current &&
                        (current.pageUrl ?: current.url) == source && current.bridgeAdaptiveCommittedEpoch == epoch &&
                        controller.canCaptureThumbnail(current,profile) && current.canReplaceThumbnail(image,source,epoch,profile)) {
                        current.updateThumbnail(image,profile)
                        controller.saveThumbnail(current)
                    } else image?.recycle()
                }
                adapter.updateThumbnail(current)''')
    # Keep an independent count of queued captures even if a tab is closed before its file write.
    edit(ctrl,'    private var thumbnailAccessSequence = 0L','    private var thumbnailAccessSequence = 0L\n    private val thumbnailWritesQueued = java.util.concurrent.atomic.AtomicInteger()')
    edit(ctrl,'''        tab in tabsStates && tab.canEvictCachedThumbnail() && profile.tag == thumbnailProfile().tag &&
            tabsStates.count { !it.canEvictCachedThumbnail() } < profile.pendingCount''','''        tab in tabsStates && tab.canEvictCachedThumbnail() && profile.tag == thumbnailProfile().tag &&
            thumbnailWritesQueued.get() < profile.pendingCount &&
            tabsStates.count { !it.canEvictCachedThumbnail() } < profile.pendingCount''')
    edit(ctrl,'''    fun saveThumbnail(tab: BrowserTab): Job {
        touchThumbnail(tab)
        return saveTab(tab, withFiles = true, withEngineState = false)
    }''','''    fun saveThumbnail(tab: BrowserTab): Job {
        touchThumbnail(tab)
        thumbnailWritesQueued.incrementAndGet()
        val job = try { saveTab(tab, withFiles = true, withEngineState = false) }
        catch (e: Throwable) { thumbnailWritesQueued.decrementAndGet(); throw e }
        job.invokeOnCompletion { thumbnailWritesQueued.decrementAndGet() }
        return job
    }''')
