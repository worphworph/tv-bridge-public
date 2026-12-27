"""Apply thumbnail core after tab restore/lifecycle overlays; no engine/UI capture policy edits."""
from pathlib import Path

def replace(path, old, new):
    text=path.read_text()
    if text.count(old)!=1: raise RuntimeError(f'{path}: expected one thumbnail anchor {old[:80]!r}; found {text.count(old)}')
    path.write_text(text.replace(old,new,1))

def apply(root, here=None):
    app=root/'app/src/main/java/com/phlox/tvwebbrowser'
    common=root/'app/common/src/main/java/com/phlox/tvwebbrowser'
    tests=root/'app/src/test/java/com/phlox/tvwebbrowser'
    tab=common/'model/BrowserTab.kt'
    if here is not None:
        (app/'browser/BridgeThumbnailRgb.kt').write_bytes((here/'BridgeThumbnailRgb.kt').read_bytes())
        (tests/'browser/BridgeThumbnailRgbTest.kt').write_bytes((here/'BridgeThumbnailRgbTest.kt').read_bytes())
    replace(tab, '''    /** [thumbnail] was updated and is not saved yet */
    private var thumbnailChanged = false''', '''    data class ThumbnailWrite(val bitmap: Bitmap, val sourceUrl: String, val revision: Long, val epoch: Long, val rgb: Int?)
    private data class SnapshotSample(val sourceUrl: String, val epoch: Long, val rgb: Int)
    private var adaptiveSample: SnapshotSample? = null
    private var thumbnailAdaptiveRgb: Int? = null
    private var thumbnailSourceUrl: String? = null
    private var thumbnailSourceEpoch = -1L
    private var thumbnailRevision = 0L
    private var pendingThumbnail: ThumbnailWrite? = null
    private var thumbnailWriteInFlightRevision: Long? = null
    private var thumbnailPersistedHash: String? = null
    private var thumbnailPersistedSourceUrl: String? = null
    private var thumbnailPersistedEpoch = -1L
    var bridgeThumbnailLastAccess = 0L
    var bridgeThumbnailAttemptEpoch = -1L''')
    replace(tab, '''    fun updateThumbnail(thumbnail: Bitmap) {
        this.thumbnail = thumbnail
        thumbnailChanged = true
    }

    /**
     * @return the thumbnail to save if it was updated since the last call
     */
    fun takeChangedThumbnail(): Bitmap? {
        if (!thumbnailChanged) return null
        thumbnailChanged = false
        return thumbnail
    }''','''    fun updateThumbnail(thumbnail: Bitmap) {
        if (thumbnail.isRecycled || !canReplaceThumbnail(thumbnail, pageUrl ?: url, bridgeAdaptiveCommittedEpoch)) return
        this.thumbnail = thumbnail
        thumbnailSourceUrl = pageUrl ?: url
        thumbnailSourceEpoch = bridgeAdaptiveCommittedEpoch
        thumbnailAdaptiveRgb = adaptiveRgbFor(thumbnailSourceUrl!!, thumbnailSourceEpoch)
        pendingThumbnail = ThumbnailWrite(thumbnail, thumbnailSourceUrl!!, ++thumbnailRevision, thumbnailSourceEpoch, thumbnailAdaptiveRgb)
    }

    /** Never replace a good same-document image with a smaller transient capture. */
    fun canReplaceThumbnail(bitmap: Bitmap, sourceUrl: String, epoch: Long): Boolean {
        if (bitmap.isRecycled) return false
        val old = thumbnail ?: return true
        if (old.isRecycled || thumbnailSourceUrl != sourceUrl || thumbnailSourceEpoch != epoch) return true
        return com.phlox.tvwebbrowser.webengine.BridgeThumbnailPolicy.resolutionDoesNotRegress(
            old.width, old.height, bitmap.width, bitmap.height)
    }

    /** A loaded disk image is only a last-good preview, not proof of this commit. */
    fun hasCurrentDocumentThumbnail(): Boolean =
        thumbnail?.isRecycled == false && !loading && pageUrl == url &&
            thumbnailSourceUrl == url && thumbnailSourceEpoch == bridgeAdaptiveDocumentEpoch &&
            thumbnailSourceEpoch == bridgeAdaptiveCommittedEpoch

    fun matchesCurrentDocumentThumbnail(bitmap: Bitmap): Boolean =
        thumbnail === bitmap && hasCurrentDocumentThumbnail()

    private fun adaptiveThumbnailSource(sourceUrl: String) =
        sourceUrl.startsWith("https://", true) || sourceUrl.startsWith("http://", true) ||
            com.phlox.tvwebbrowser.BridgeGeneratedPreview.isUrl(sourceUrl)

    fun adaptiveRgbFor(sourceUrl: String, epoch: Long): Int? =
        if (incognito || !adaptiveThumbnailSource(sourceUrl) || epoch < 0L) null
        else adaptiveSample?.takeIf { it.sourceUrl == sourceUrl && it.epoch == epoch }?.rgb

    fun recordAdaptiveSample(epoch: Long, rgb: Int): Boolean {
        if (incognito || !adaptiveThumbnailSource(url) || rgb !in 0..0xffffff || epoch < 0L || loading || pageUrl != url ||
            epoch != bridgeAdaptiveDocumentEpoch || epoch != bridgeAdaptiveCommittedEpoch) return false
        adaptiveSample = SnapshotSample(url, epoch, rgb)
        if (hasCurrentDocumentThumbnail()) thumbnailAdaptiveRgb = rgb
        return true
    }

    fun exactPersistedThumbnailName(epoch: Long): String? =
        if (incognito || !adaptiveThumbnailSource(url) || epoch < 0L) null
        else thumbnailPersistedHash?.takeIf { it == thumbnailHash && thumbnailPersistedSourceUrl == url &&
            thumbnailPersistedEpoch == epoch }

    /** The actual displayed last-good bitmap owns its source-verified RGB.
     * A newer live epoch does not change the older exact image. */
    fun bridgeSnapshotAdaptiveRgb(bitmap: Bitmap): Int? {
        if (incognito || !adaptiveThumbnailSource(url) || thumbnail !== bitmap ||
            thumbnailSourceUrl != url || bitmap.isRecycled) return null
        return thumbnailAdaptiveRgb?.takeIf { it in 0..0xffffff }
    }

    fun canEvictCachedThumbnail(): Boolean =
        pendingThumbnail == null && thumbnailWriteInFlightRevision == null

    /** Never reuse a private page's pixels for a different page. Ordinary old previews may survive a load. */
    fun compatibleThumbnail(): Bitmap? {
        val source = thumbnailSourceUrl
        if (source != null && (source.startsWith("data:", true) || url.startsWith("data:", true)) && source != url)
            return null
        return thumbnail?.takeUnless { it.isRecycled }
    }

    fun cacheLoadedThumbnail(bitmap: Bitmap, expectedHash: String, rgb: Int? = null) {
        if (compatibleThumbnail() != null || thumbnailHash != expectedHash) return
        thumbnail = bitmap
        val known = thumbnailPersistedHash == expectedHash
        thumbnailSourceUrl = if (known) thumbnailPersistedSourceUrl else url
        thumbnailSourceEpoch = if (known) thumbnailPersistedEpoch else -1L
        thumbnailAdaptiveRgb = if (!incognito && adaptiveThumbnailSource(url))
            rgb ?: if (known) adaptiveRgbFor(thumbnailSourceUrl ?: url, thumbnailSourceEpoch) else null
            else null
    }

    /** A capture queued for IO retains its own bitmap; an unscheduled dirty one must stay resident. */
    fun clearCachedThumbnailIfClean() {
        if (canEvictCachedThumbnail()) thumbnail = null
    }

    fun takePendingThumbnail(): ThumbnailWrite? =
        pendingThumbnail.also {
            pendingThumbnail = null
            if (it != null) thumbnailWriteInFlightRevision = it.revision
        }

    fun thumbnailWriteSucceeded(write: ThumbnailWrite, persistedHash: String? = null) {
        if (thumbnailWriteInFlightRevision == write.revision) thumbnailWriteInFlightRevision = null
        if (persistedHash != null && !incognito && adaptiveThumbnailSource(write.sourceUrl) && write.epoch >= 0L) {
            thumbnailPersistedHash = persistedHash
            thumbnailPersistedSourceUrl = write.sourceUrl
            thumbnailPersistedEpoch = write.epoch
            if (thumbnail === write.bitmap && thumbnailSourceUrl == write.sourceUrl && thumbnailSourceEpoch == write.epoch)
                thumbnailAdaptiveRgb = adaptiveRgbFor(write.sourceUrl, write.epoch) ?: write.rgb
        }
    }

    /** Failed IO may retry only the same revision, never an older capture over a newer one. */
    fun thumbnailWriteFailed(write: ThumbnailWrite) {
        thumbnailWriteSucceeded(write)
        if (thumbnailRevision != write.revision || pendingThumbnail != null || write.bitmap.isRecycled) return
        if (url != write.sourceUrl && (url.startsWith("data:", true) || write.sourceUrl.startsWith("data:", true))) return
        pendingThumbnail = write
        if (thumbnail == null) {
            thumbnail = write.bitmap
            thumbnailSourceUrl = write.sourceUrl
            thumbnailSourceEpoch = write.epoch
            thumbnailAdaptiveRgb = adaptiveRgbFor(write.sourceUrl, write.epoch) ?: write.rgb
        }
    }

    fun takeChangedThumbnail(): Bitmap? = takePendingThumbnail()?.also { thumbnailWriteSucceeded(it) }?.bitmap''')
    store=app/'browser/TabFilesStore.kt'
    replace(store, '        private const val THUMBNAIL_QUALITY = 80', '''        private const val THUMBNAIL_QUALITY = 30 // WebP lossless encoder effort, not visual quality
        private const val MAX_THUMB_W = com.phlox.tvwebbrowser.webengine.BridgeThumbnailPolicy.MAX_WIDTH
        private const val MAX_THUMB_H = com.phlox.tvwebbrowser.webengine.BridgeThumbnailPolicy.MAX_HEIGHT
        private const val MAX_THUMB_BYTES = com.phlox.tvwebbrowser.webengine.BridgeThumbnailPolicy.MAX_ENCODED_BYTES
        private const val PRIVATE_HOME_PREFIX = "bridgehome-"
        private val HOME_KEY = Regex("[a-f0-9]{64}")
        private val ORDINARY_NAME = Regex("[A-Za-z0-9_-]{1,120}(?:\\\\.(?:webp|png))?")
        private val HOME_NAME = Regex("bridgehome-[a-f0-9]{64}-[a-f0-9-]{36}\\\\.(?:webp|png)")

        fun isPrivateThumbnail(name: String?): Boolean = name?.startsWith(PRIVATE_HOME_PREFIX) == true
        private fun validThumbnailName(name: String): Boolean =
            if (isPrivateThumbnail(name)) HOME_NAME.matches(name) else ORDINARY_NAME.matches(name)
        fun matchesPrivateHome(name: String?, key: String?): Boolean =
            name != null && key != null && HOME_KEY.matches(key) && HOME_NAME.matches(name) &&
                name.startsWith(PRIVATE_HOME_PREFIX + key + "-")''')
    replace(store, '    private val thumbnailsDir = File(cacheDir, THUMBNAILS_DIR)', '''    private val thumbnailsDir = File(filesDir, THUMBNAILS_DIR)
    private val legacyThumbnailsDir = File(cacheDir, THUMBNAILS_DIR)
    // Unlike ordinary channel posters this directory is app-private and never returned to channel publishers.
    private val privateHomeDir = File(filesDir, "bridge-private-tabthumbs")
    private val thumbnailRgbDir = File(filesDir, "bridge-tabthumb-colors")''')
    replace(store, '''    private fun thumbnailFile(name: String) = File(thumbnailsDir, if (name.contains('.')) name else "$name.png")''',
        '''    private fun thumbnailFile(name: String) = File(
        if (isPrivateThumbnail(name)) privateHomeDir else thumbnailsDir,
        if (name.contains('.')) name else "$name.png")

    private fun legacyThumbnailFile(name: String): File? =
        if (!validThumbnailName(name) || isPrivateThumbnail(name)) null
        else File(legacyThumbnailsDir, if (name.contains('.')) name else "$name.png")

    private fun removeThumbnail(name: String) {
        if (!validThumbnailName(name)) return
        thumbnailFile(name).delete()
        legacyThumbnailFile(name)?.delete()
        File(thumbnailRgbDir, name + ".rgb").delete()
    }''')
    replace(store, '''    fun existingThumbnailFile(name: String): File? = thumbnailFile(name).takeIf { it.isFile }''',
        '''    fun existingThumbnailFile(name: String): File? =
        if (isPrivateThumbnail(name) || !validThumbnailName(name)) null
        else thumbnailFile(name).takeIf { it.isFile } ?: legacyThumbnailFile(name)?.takeIf { it.isFile }''')
    replace(store, '''    fun writeThumbnail(thumbnail: Bitmap, oldName: String?): String? {
        if (!thumbnailsDir.exists() && !thumbnailsDir.mkdirs()) return oldName
        val name = UUID.randomUUID().toString() + ".webp"
        val format = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Bitmap.CompressFormat.WEBP_LOSSY
        } else {
            @Suppress("DEPRECATION")
            Bitmap.CompressFormat.WEBP
        }
        try {
            thumbnailFile(name).outputStream().use { thumbnail.compress(format, THUMBNAIL_QUALITY, it) }
        } catch (e: Exception) {
            Log.e(TAG, "writeThumbnail", e)
            thumbnailFile(name).delete()
            return oldName
        }
        oldName?.let { thumbnailFile(it).delete() }
        return name
    }''','''    fun writeThumbnail(thumbnail: Bitmap, oldName: String?, privateHomeKey: String? = null,
                       keepOld: Boolean = false): String? {
        if (thumbnail.isRecycled || thumbnail.width <= 0 || thumbnail.height <= 0) return oldName
        if (privateHomeKey != null && !HOME_KEY.matches(privateHomeKey)) return oldName
        val dir = if (privateHomeKey == null) thumbnailsDir else privateHomeDir
        if (!dir.exists() && !dir.mkdirs()) return oldName
        val webp = Build.VERSION.SDK_INT >= Build.VERSION_CODES.R
        val name = (privateHomeKey?.let { PRIVATE_HOME_PREFIX + it + "-" } ?: "") +
            UUID.randomUUID().toString() + (if (webp) ".webp" else ".png")
        val destination = thumbnailFile(name)
        val temporary = File(dir, name + ".tmp")
        val format = if (webp) Bitmap.CompressFormat.WEBP_LOSSLESS else Bitmap.CompressFormat.PNG
        var bounded: Bitmap? = null
        try {
            val output = boundedThumbnail(thumbnail)
            bounded = output
            val success = temporary.outputStream().use { output.compress(format, THUMBNAIL_QUALITY, it) }
            if (!success || temporary.length() !in 1..MAX_THUMB_BYTES || !temporary.renameTo(destination))
                return oldName
        } catch (e: Exception) {
            Log.e(TAG, "writeThumbnail", e)
            return oldName
        } finally {
            temporary.delete()
            if (bounded != null && bounded !== thumbnail) bounded.recycle()
        }
        if (!keepOld) oldName?.let(::removeThumbnail)
        return name
    }

    private fun boundedThumbnail(bitmap: Bitmap): Bitmap {
        val scale = minOf(1.0, MAX_THUMB_W.toDouble() / bitmap.width, MAX_THUMB_H.toDouble() / bitmap.height)
        if (scale == 1.0) return bitmap
        return Bitmap.createScaledBitmap(bitmap, (bitmap.width * scale).toInt().coerceAtLeast(1),
            (bitmap.height * scale).toInt().coerceAtLeast(1), true)
    }''')
    replace(store, '''    fun loadThumbnail(name: String): Bitmap? {
        val file = thumbnailFile(name)
        if (!file.exists()) return null
        return BitmapFactory.decodeFile(file.absolutePath, BitmapFactory.Options().apply { inMutable = true })
    }''','''    data class LoadedThumbnail(val bitmap: Bitmap, val legacy: Boolean, val rgb: Int? = null)

    fun loadThumbnail(name: String, privateHomeKey: String? = null): Bitmap? =
        loadThumbnailRecord(name, privateHomeKey)?.bitmap

    fun loadThumbnailRecord(name: String, privateHomeKey: String? = null, sourceUrl: String? = null): LoadedThumbnail? {
        if (!validThumbnailName(name) ||
            privateHomeKey != null && !matchesPrivateHome(name, privateHomeKey) ||
            privateHomeKey == null && isPrivateThumbnail(name)) return null
        decodeThumbnail(thumbnailFile(name))?.let {
            return LoadedThumbnail(it, false, sourceUrl?.let { url -> readThumbnailRgb(name, url) })
        }
        val legacy = legacyThumbnailFile(name) ?: return null
        return decodeThumbnail(legacy)?.let { LoadedThumbnail(it, true) }
    }

    private fun readThumbnailRgb(name: String, sourceUrl: String): Int? = runCatching {
        val file = File(thumbnailRgbDir, name + ".rgb")
        if (!file.isFile || file.length() != BridgeThumbnailRgb.SIZE.toLong()) return null
        val sourceHash = BridgeThumbnailRgb.sourceDigest(sourceUrl)
        if (isPrivateThumbnail(name)) {
            val key = sourceHash.joinToString("") { "%02x".format(it.toInt() and 255) }
            if (!sourceUrl.startsWith("data:text/html;charset=utf-8;tvbridge=1;base64,") ||
                !matchesPrivateHome(name, key)) return null
        } else if (!sourceUrl.startsWith("http://", true) && !sourceUrl.startsWith("https://", true)) return null
        val image = BridgeThumbnailRgb.imageDigest(thumbnailFile(name)) ?: return null
        BridgeThumbnailRgb.decode(file.readBytes(), sourceHash, image)
    }.getOrNull()

    fun writeThumbnailRgb(name: String, sourceUrl: String, rgb: Int, privateHomeKey: String? = null) {
        if (!validThumbnailName(name) || rgb !in 0..0xffffff ||
            (privateHomeKey != null && !sourceUrl.startsWith("data:text/html;charset=utf-8;tvbridge=1;base64,")) ||
            (privateHomeKey == null && !sourceUrl.startsWith("http://", true) && !sourceUrl.startsWith("https://", true)) ||
            privateHomeKey != null && !matchesPrivateHome(name, privateHomeKey) ||
            privateHomeKey == null && (isPrivateThumbnail(name) || sourceUrl.startsWith("data:", true))) return
        val image = BridgeThumbnailRgb.imageDigest(thumbnailFile(name)) ?: return
        val sourceHash = BridgeThumbnailRgb.sourceDigest(sourceUrl)
        if (privateHomeKey != null && sourceHash.joinToString("") { "%02x".format(it.toInt() and 255) } != privateHomeKey) return
        val encoded = BridgeThumbnailRgb.encode(rgb, sourceHash, image) ?: return
        if (!thumbnailRgbDir.exists() && !thumbnailRgbDir.mkdirs()) return
        val target = File(thumbnailRgbDir, name + ".rgb")
        val temporary = File(thumbnailRgbDir, UUID.randomUUID().toString() + ".tmp")
        try {
            temporary.writeBytes(encoded)
            temporary.renameTo(target)
        } catch (e: Exception) {
            Log.w(TAG, "writeThumbnailRgb", e)
        } finally { temporary.delete() }
    }

    // Only called on the serial tab-write queue after exact row/hash/source revalidation.
    // Keep the old cache entry if migration fails; no scan or unrelated file deletion.
    fun migrateLegacyThumbnail(name: String) {
        val old = legacyThumbnailFile(name)?.takeIf { it.isFile } ?: return
        if (!thumbnailsDir.exists() && !thumbnailsDir.mkdirs()) return
        val target = thumbnailFile(name)
        if (target.isFile) return
        val temporary = File(thumbnailsDir, UUID.randomUUID().toString() + ".tmp")
        try {
            // Keep the exact legacy encoding and dimensions; never encode a decoded image again.
            val bytes = old.length()
            if (bytes !in 1..MAX_THUMB_BYTES) return
            val copied = old.inputStream().use { input -> temporary.outputStream().use { input.copyTo(it) } }
            if (copied == bytes && temporary.length() == bytes && old.length() == bytes &&
                temporary.renameTo(target)) old.delete()
        } catch (e: Exception) {
            Log.w(TAG, "migrateLegacyThumbnail", e)
        } finally { temporary.delete() }
    }

    private fun decodeThumbnail(file: File): Bitmap? {
        if (!file.isFile || file.length() !in 1..MAX_THUMB_BYTES) return null
        return try {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.absolutePath, bounds)
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
            var sample = 1
            while ((bounds.outWidth.toLong() + sample - 1) / sample > MAX_THUMB_W ||
                (bounds.outHeight.toLong() + sample - 1) / sample > MAX_THUMB_H)
                sample *= 2
            val decoded = BitmapFactory.decodeFile(file.absolutePath, BitmapFactory.Options().apply {
                inSampleSize = sample
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }) ?: return null
            val bounded = boundedThumbnail(decoded)
            if (bounded !== decoded) decoded.recycle()
            bounded
        } catch (e: Exception) {
            Log.w(TAG, "loadThumbnail", e)
            null
        }
    }''')
    replace(store, '        thumbnailName?.let { thumbnailFile(it).delete() }',
        '        thumbnailName?.let(::removeThumbnail)')
    ctrl=app/'browser/BrowserController.kt'
    replace(ctrl, '''    private val tabFiles = TVBro.container.tabFiles''','''    private val tabFiles = TVBro.container.tabFiles
    private var thumbnailAccessSequence = 0L
    private fun touchThumbnail(tab: BrowserTab) {
        if (tab !in tabsStates) return
        tab.bridgeThumbnailLastAccess = ++thumbnailAccessSequence
        trimThumbnailCache(keep = tab)
    }

    /** Avoid an unbounded queue of large dirty frames; existing good previews stay usable. */
    fun canCaptureThumbnail(tab: BrowserTab): Boolean =
        tab in tabsStates && tab.canEvictCachedThumbnail() &&
            tabsStates.count { !it.canEvictCachedThumbnail() } <
                com.phlox.tvwebbrowser.webengine.BridgeThumbnailPolicy.MAX_PENDING_WRITES

    private fun trimThumbnailCache(
        limit: Int = com.phlox.tvwebbrowser.webengine.BridgeThumbnailPolicy.CLEAN_CACHE_COUNT,
        keep: BrowserTab? = null
    ) {
        val cached = tabsStates.filter { it.thumbnail != null }
        com.phlox.tvwebbrowser.webengine.BridgeThumbnailPolicy.evictions(cached, limit,
            { it === currentTab.value || it === keep || !it.canEvictCachedThumbnail() },
            { it.bridgeThumbnailLastAccess }).forEach { it.clearCachedThumbnailIfClean() }
    }

    private var homeThumbnailUrl: String? = null
    private var homeThumbnailKey: String? = null

    /** Hash an exact saved Home only once per changed immutable document, never ordinary browsing URLs. */
    private fun privateHomeThumbnailKey(url: String): String? {
        if (!com.phlox.tvwebbrowser.BridgeGeneratedPreview.isUrl(url)) return null
        if (homeThumbnailUrl != url) {
            homeThumbnailUrl = url
            homeThumbnailKey = java.security.MessageDigest.getInstance("SHA-256")
                .digest(url.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it.toInt() and 255) }
        }
        return homeThumbnailKey
    }

    private fun matchingHomeThumbnailKey(tab: BrowserTab): String? {
        if (tab.incognito || !com.phlox.tvwebbrowser.BridgeGeneratedPreview.isUrl(tab.url)) return null
        val activeHome = HomePageUrl.resolve(Config.HOME_URL_ALIAS, config)
        return if (tab.url == activeHome) privateHomeThumbnailKey(activeHome) else null
    }''')
    replace(ctrl, '''                    thumbnailHash = null
                    wvStateFileName = null''','''                    val key = if (incognito) null else privateHomeThumbnailKey(activeHome)
                    if (!TabFilesStore.matchesPrivateHome(thumbnailHash, key) && !TabFilesStore.isPrivateThumbnail(thumbnailHash)) thumbnailHash = null
                    wvStateFileName = null''')
    replace(ctrl, '''    fun saveTab(tab: BrowserTab, withFiles: Boolean = true): Job {''','''    fun saveTab(tab: BrowserTab, withFiles: Boolean = true, withEngineState: Boolean = true): Job {''')
    replace(ctrl, '''        val snapshot = if (generated) tab.toEntity().copy(
            url = com.phlox.tvwebbrowser.BridgeGeneratedPreview.sessionUrl(tab.url, HomePageUrl.resolve(Config.HOME_URL_ALIAS, config), Config.HOME_URL_ALIAS),
            title = if (tab.url == HomePageUrl.resolve(Config.HOME_URL_ALIAS, config))
                com.phlox.tvwebbrowser.BridgeGeneratedPreview.title(tab.url) ?: "" else "",
            thumbnailHash = null, wvStateFileName = null) else tab.toEntity()
        val files = if (withFiles && !generated) {
            TabFilesSnapshot(
                state = tab.savedState,
                //an engine that was never created has no new state
                enginePrefix = if (tab.isWebEngineCreated) tab.webEngine.stateFilePrefix else null,
                thumbnail = tab.takeChangedThumbnail()
            )
        } else {
            null
        }
        return writes.enqueue { writeTab(tab, snapshot, files, generated) }
    }

    private class TabFilesSnapshot(val state: Any?, val enginePrefix: String?, val thumbnail: Bitmap?)''','''        val activeHome = if (generated) HomePageUrl.resolve(Config.HOME_URL_ALIAS, config) else ""
        val key = if (generated && !tab.incognito && tab.url == activeHome) privateHomeThumbnailKey(activeHome) else null
        val ordinaryThumbnail = !tab.incognito && !tab.url.startsWith("data:", true)
        val snapshot = if (generated) tab.toEntity().copy(
            url = com.phlox.tvwebbrowser.BridgeGeneratedPreview.sessionUrl(tab.url, activeHome, Config.HOME_URL_ALIAS),
            title = if (tab.url == activeHome)
                com.phlox.tvwebbrowser.BridgeGeneratedPreview.title(tab.url) ?: "" else "",
            thumbnailHash = null, wvStateFileName = null) else tab.toEntity()
        val files = if (withFiles) {
            val pending = tab.takePendingThumbnail()
            val eligible = pending?.takeIf {
                if (key != null) it.sourceUrl == tab.url else ordinaryThumbnail && !it.sourceUrl.startsWith("data:", true)
            }
            if (pending != null && eligible == null) tab.thumbnailWriteSucceeded(pending)
            TabFilesSnapshot(
                state = if (withEngineState && !generated) tab.savedState else null,
                enginePrefix = if (withEngineState && !generated && tab.isWebEngineCreated) tab.webEngine.stateFilePrefix else null,
                thumbnail = eligible
            )
        } else null
        return writes.enqueue { writeTab(tab, snapshot, files, generated, ordinaryThumbnail, key) }
    }

    /** Receives a trusted native sample for the same exact committed main document. */
    fun bridgeRecordAdaptiveSample(tab: BrowserTab, epoch: Long, rgb: Int, source: String) {
        if (source.isBlank() || tab !in tabsStates || tab !== currentTab.value || tab.incognito ||
            AppContext.kidsProfile) return
        val sourceUrl = tab.url
        val key = matchingHomeThumbnailKey(tab)
        // An issued generated page can associate RGB with its live bitmap,
        // but only the saved Home may write a persistent RGB sidecar.
        val generated = com.phlox.tvwebbrowser.BridgeGeneratedPreview.isUrl(sourceUrl)
        if (sourceUrl.startsWith("data:", true) && !generated) return
        if (!tab.recordAdaptiveSample(epoch, rgb)) return
        if (tab.hasCurrentDocumentThumbnail()) sendUiEvent(BrowserUiEvent.ThumbnailUpdated(tab))
        if (generated && key == null) return
        val name = tab.exactPersistedThumbnailName(epoch) ?: return
        writes.enqueue {
            if (tab in tabsStates && !tab.incognito && !AppContext.kidsProfile && tab.url == sourceUrl &&
                tab.exactPersistedThumbnailName(epoch) == name) {
                withContext(Dispatchers.IO) { tabFiles.writeThumbnailRgb(name, sourceUrl, rgb, key) }
            }
        }
    }

    /** Only the small preview is queued; capturing a frame need not rewrite mutable engine state. */
    fun saveThumbnail(tab: BrowserTab): Job {
        touchThumbnail(tab)
        return saveTab(tab, withFiles = true, withEngineState = false)
    }

    private class TabFilesSnapshot(val state: Any?, val enginePrefix: String?, val thumbnail: BrowserTab.ThumbnailWrite?)''')
    replace(ctrl, '''    private suspend fun writeTab(tab: BrowserTab, snapshot: TabEntity, files: TabFilesSnapshot?, generatedSnapshot: Boolean) {
        if (files != null) {
            val oldStateFile = tab.wvStateFileName
            val oldThumbnail = tab.thumbnailHash
            val (stateFile, thumbnailName) = withContext(Dispatchers.IO) {
                val stateFile = files.enginePrefix?.let { tabFiles.writeEngineState(files.state, it, oldStateFile) }
                    ?: oldStateFile
                val thumbnailName = files.thumbnail?.let { tabFiles.writeThumbnail(it, oldThumbnail) } ?: oldThumbnail
                stateFile to thumbnailName
            }
            tab.wvStateFileName = stateFile
            tab.thumbnailHash = thumbnailName
        }

        val entity = if (generatedSnapshot) snapshot.copy(id = tab.id)
            else snapshot.copy(id = tab.id, wvStateFileName = tab.wvStateFileName, thumbnailHash = tab.thumbnailHash)
        tab.id = data.tabs.save(entity)
    }''','''    private suspend fun writeTab(tab: BrowserTab, snapshot: TabEntity, files: TabFilesSnapshot?,
                                 generatedSnapshot: Boolean, ordinaryThumbnail: Boolean, homeKey: String?) {
        val oldThumbnail = tab.thumbnailHash
        val compatibleOld = oldThumbnail?.takeIf {
            if (homeKey != null) TabFilesStore.matchesPrivateHome(it, homeKey)
            else ordinaryThumbnail && !TabFilesStore.isPrivateThumbnail(it)
        }
        val pending = files?.thumbnail
        val oldStateFile = tab.wvStateFileName
        val (stateFile, thumbnailName) = if (files?.enginePrefix == null && pending == null) {
            oldStateFile to compatibleOld
        } else withContext(Dispatchers.IO) {
            val stateFile = files?.enginePrefix?.let { tabFiles.writeEngineState(files?.state, it, oldStateFile) }
                ?: oldStateFile
            val thumbnailName = pending?.let {
                tabFiles.writeThumbnail(it.bitmap, compatibleOld, homeKey, keepOld = true)
            } ?: compatibleOld
            stateFile to thumbnailName
        }
        tab.wvStateFileName = stateFile
        val entity = if (generatedSnapshot) snapshot.copy(id = tab.id, thumbnailHash = thumbnailName)
            else snapshot.copy(id = tab.id, wvStateFileName = stateFile, thumbnailHash = thumbnailName)
        try {
            tab.id = data.tabs.save(entity)
            tab.thumbnailHash = thumbnailName
        } catch (e: Exception) {
            // DB never points to an uncommitted replacement; keep its last good compatible file.
            if (thumbnailName != null && thumbnailName != oldThumbnail)
                withContext(Dispatchers.IO) { tabFiles.removeFiles(null, thumbnailName) }
            pending?.let(tab::thumbnailWriteFailed)
            throw e
        }
        if (oldThumbnail != null && oldThumbnail != thumbnailName)
            withContext(Dispatchers.IO) { tabFiles.removeFiles(null, oldThumbnail) }
        if (pending != null) {
            if (thumbnailName == compatibleOld) tab.thumbnailWriteFailed(pending)
            else {
                tab.thumbnailWriteSucceeded(pending, thumbnailName)
                val rgb = tab.adaptiveRgbFor(pending.sourceUrl, pending.epoch) ?: pending.rgb
                if (rgb != null && thumbnailName != null && !tab.incognito && !AppContext.kidsProfile &&
                    (ordinaryThumbnail || homeKey != null)) {
                    withContext(Dispatchers.IO) { tabFiles.writeThumbnailRgb(thumbnailName, pending.sourceUrl, rgb, homeKey) }
                }
                if (tab in tabsStates && tab.url == pending.sourceUrl)
                    sendUiEvent(BrowserUiEvent.ThumbnailUpdated(tab))
            }
            // After acknowledgement a previously protected ordinary preview may become evictable.
            trimThumbnailCache()
        }
    }''')
    replace(ctrl, '''        tab.thumbnail?.let { return it }
        val name = tab.thumbnailHash ?: return null
        val thumbnail = withContext(Dispatchers.IO) { tabFiles.loadThumbnail(name) }
        if (tab.thumbnail == null) {
            tab.thumbnail = thumbnail
        }
        return tab.thumbnail''','''        if (tab !in tabsStates) return null
        val source = tab.url
        fun live(): Bitmap? = tab.compatibleThumbnail()?.also { touchThumbnail(tab) }
        live()?.let { return it }
        if (tab.incognito) return null
        val key = matchingHomeThumbnailKey(tab)
        if (source.startsWith("data:", true) && key == null) return null
        // One competing thumbnail write may replace the name during disk IO.
        // Prefer the live latest capture, or retry the new file once, never install stale bytes.
        repeat(2) {
            val name = tab.thumbnailHash ?: return null
            val loaded = withContext(Dispatchers.IO) {
                tabFiles.loadThumbnailRecord(name, key, source)?.let {
                    if (com.phlox.tvwebbrowser.webengine.BridgeThumbnailBitmap.useful(it.bitmap)) it
                    else { it.bitmap.recycle(); null }
                }
            }
            if (tab !in tabsStates || tab.incognito || tab.url != source) {
                loaded?.bitmap?.recycle()
                return null
            }
            live()?.let { if (it !== loaded?.bitmap) loaded?.bitmap?.recycle(); return it }
            if (tab.thumbnailHash != name) { loaded?.bitmap?.recycle(); return@repeat }
            if (loaded == null) return null
            tab.cacheLoadedThumbnail(loaded.bitmap, name, loaded.rgb)
            if (loaded.legacy && !tab.incognito && key == null) {
                writes.enqueue {
                    if (tab in tabsStates && !tab.incognito && tab.url == source && tab.thumbnailHash == name)
                        withContext(Dispatchers.IO) { tabFiles.migrateLegacyThumbnail(name) }
                }
            }
            return live()
        }
        return if (tab in tabsStates && tab.url == source) live() else null''')
    replace(ctrl, 'WebEngineCallbacks(TabEvents(tab, policies), policies, tabUiHost)', 'WebEngineCallbacks(TabEvents(tab, policies, host), policies, tabUiHost)')
    replace(ctrl, 'private inner class TabEvents(val tab: BrowserTab, val policies: TabPolicies) : TabEngineEvents',
        'private inner class TabEvents(val tab: BrowserTab, val policies: TabPolicies, val host: TabViewHost) : TabEngineEvents')
    replace(ctrl, '''            //keep only the thumbnail of this tab in memory
            tabsStates.onEach { if (it != tab) it.thumbnail = null }
            modelScope.launch {
                val newThumbnail = tab.webEngine.renderThumbnail(tab.thumbnail)
                if (newThumbnail != null) {
                    tab.updateThumbnail(newThumbnail)
                    sendUiEvent(BrowserUiEvent.ThumbnailUpdated(tab))
                }
            }''','''            if (currentTab.value !== tab) return
            // Keep a small LRU of recent previews; preserve dirty/current entries until writes finish.
            trimThumbnailCache()
            val epoch = tab.bridgeAdaptiveCommittedEpoch
            val source = tab.url
            if (currentTab.value !== tab || tab.pageUrl != source || epoch != tab.bridgeAdaptiveDocumentEpoch ||
                !canCaptureThumbnail(tab) || tab.hasCurrentDocumentThumbnail() || tab.bridgeThumbnailAttemptEpoch == epoch) return
            modelScope.launch {
                if (viewHost !== host || currentTab.value !== tab || tab.loading || tab.url != source ||
                    tab.bridgeAdaptiveCommittedEpoch != epoch || tab.bridgeThumbnailAttemptEpoch == epoch ||
                    !canCaptureThumbnail(tab)) return@launch
                val onScreen = host.thumbnailCaptureOnScreen() ?: return@launch
                tab.bridgeThumbnailAttemptEpoch = epoch
                val newThumbnail = tab.webEngine.renderThumbnail(null, onScreen = onScreen) ?: return@launch
                if (viewHost === host && currentTab.value === tab && !tab.loading && tab.url == source && tab.pageUrl == source &&
                    tab.bridgeAdaptiveCommittedEpoch == epoch && tab.bridgeAdaptiveDocumentEpoch == epoch &&
                    canCaptureThumbnail(tab) && tab.canReplaceThumbnail(newThumbnail, source, epoch)) {
                    tab.updateThumbnail(newThumbnail)
                    saveThumbnail(tab)
                    sendUiEvent(BrowserUiEvent.ThumbnailUpdated(tab))
                } else newThumbnail.recycle()
            }''')
    replace(ctrl, '    fun trimMemory() {\n        val openers = openerTabs()',
        '    fun trimMemory() {\n        trimThumbnailCache(1)\n        val openers = openerTabs()')
    test=tests/'browser/TabStateFilesTest.kt'
    replace(test, '    private fun thumbnailFiles() = thumbnailsDir.listFiles()?.map { it.name }?.toSet() ?: emptySet()',
        '    private fun thumbnailFiles() = File(AppContext.get().filesDir, TabFilesStore.THUMBNAILS_DIR).listFiles()?.map { it.name }?.toSet() ?: emptySet()')
    replace(test, '    private fun thumbnail() = Bitmap.createBitmap(32, 18, Bitmap.Config.RGB_565)', '''    private fun thumbnail() = Bitmap.createBitmap(32, 18, Bitmap.Config.RGB_565)

    @Test
    fun ordinaryRgbIsBoundToExactSourceAndStoredImageAndRestoredBitmap() {
        val tab = BrowserTab(url = "https://example.com/")
        val name = store.writeThumbnail(thumbnail(), null)!!
        store.writeThumbnailRgb(name, tab.url, 0x123456)
        val exact = store.loadThumbnailRecord(name, sourceUrl = tab.url)!!
        assertEquals(0x123456, exact.rgb)
        assertNull(store.loadThumbnailRecord(name, sourceUrl = "https://other.example/")!!.rgb)
        tab.thumbnailHash = name
        tab.cacheLoadedThumbnail(exact.bitmap, name, exact.rgb)
        assertFalse(tab.isWebEngineCreated)
        assertNull(tab.pageUrl)
        assertFalse(tab.hasCurrentDocumentThumbnail())
        assertEquals(0x123456, tab.bridgeSnapshotAdaptiveRgb(exact.bitmap))
        tab.url = "https://other.example/"
        assertNull(tab.bridgeSnapshotAdaptiveRgb(exact.bitmap))
        val other = thumbnail()
        assertNull(tab.bridgeSnapshotAdaptiveRgb(other))
        tab.url = "https://example.com/"
        assertEquals(0x123456, tab.bridgeSnapshotAdaptiveRgb(exact.bitmap))
        tab.incognito = true
        assertNull(tab.bridgeSnapshotAdaptiveRgb(exact.bitmap))
        tab.incognito = false
        tab.bridgeAdaptiveDocumentEpoch++
        assertEquals(0x123456, tab.bridgeSnapshotAdaptiveRgb(exact.bitmap))
        store.removeFiles(null,name)
        assertNull(store.loadThumbnailRecord(name,sourceUrl=tab.url))
    }

    @Test
    fun committedOrdinarySampleAndCaptureMustShareExactEpoch() {
        val tab = BrowserTab(url = "https://example.com/")
        tab.pageUrl = tab.url
        tab.bridgeAdaptiveDocumentEpoch = 4
        tab.bridgeAdaptiveCommittedEpoch = 4
        assertFalse(tab.recordAdaptiveSample(3, 0x112233))
        assertTrue(tab.recordAdaptiveSample(4, 0x112233))
        val captured = thumbnail()
        tab.updateThumbnail(captured)
        assertTrue(tab.matchesCurrentDocumentThumbnail(captured))
        assertEquals(0x112233,tab.bridgeSnapshotAdaptiveRgb(captured))
        tab.bridgeAdaptiveDocumentEpoch = 5
        tab.bridgeAdaptiveCommittedEpoch = 5
        assertFalse(tab.matchesCurrentDocumentThumbnail(captured))
        assertFalse(tab.recordAdaptiveSample(4,0x223344))
        assertTrue(tab.recordAdaptiveSample(5,0x223344))
        assertEquals(0x112233,tab.bridgeSnapshotAdaptiveRgb(captured))
        tab.loading = true
        assertFalse(tab.recordAdaptiveSample(5,0x445566))
    }

    @Test
    fun ephemeralGeneratedSampleRequiresExactDocumentAndBitmap() {
        val url = com.phlox.tvwebbrowser.BridgeGeneratedPreview.render("Preview", "<body style='background:#123456'>test</body>")
        val tab = BrowserTab(url = url)
        tab.pageUrl = url
        tab.bridgeAdaptiveDocumentEpoch = 2
        tab.bridgeAdaptiveCommittedEpoch = 2
        val image = thumbnail()
        tab.updateThumbnail(image)
        assertFalse(tab.recordAdaptiveSample(1, 0x345678))
        assertTrue(tab.recordAdaptiveSample(2, 0x123456))
        assertEquals(0x123456, tab.bridgeSnapshotAdaptiveRgb(image))
        assertNull(tab.exactPersistedThumbnailName(2))
        assertNull(tab.bridgeSnapshotAdaptiveRgb(thumbnail()))
        tab.thumbnailWriteSucceeded(tab.takePendingThumbnail()!!)
        assertEquals(0x123456, tab.bridgeSnapshotAdaptiveRgb(image))
        tab.url = com.phlox.tvwebbrowser.BridgeGeneratedPreview.render("Other", "<p>Different</p>")
        assertNull(tab.bridgeSnapshotAdaptiveRgb(image))
        assertFalse(tab.recordAdaptiveSample(2, 0xabcdef))
        tab.url = "data:text/html;charset=utf-8;tvbridge=1;base64,invalid"
        tab.pageUrl = tab.url
        assertFalse(tab.recordAdaptiveSample(2, 0xabcdef))
    }

    @Test
    fun changedEncodedImageRejectsOldSidecarWithoutBlockingBitmap() {
        val name = store.writeThumbnail(thumbnail(),null)!!
        store.writeThumbnailRgb(name,"https://example.com/",0x123456)
        val other = thumbnail().apply { eraseColor(android.graphics.Color.RED) }
        val file = store.existingThumbnailFile(name)!!
        file.outputStream().use { assertTrue(other.compress(Bitmap.CompressFormat.PNG,100,it)) }
        val loaded=store.loadThumbnailRecord(name,sourceUrl="https://example.com/")!!
        assertNull(loaded.rgb)
        store.removeFiles(null,name)
    }

    @Test
    fun savedHomeRgbRestoresOnlyForTheExactPrivateDocumentAndBitmap() {
        val url = com.phlox.tvwebbrowser.BridgeGeneratedPreview.render("Home", "<p>Home</p>")
        val key = BridgeThumbnailRgb.sourceDigest(url).joinToString("") { "%02x".format(it.toInt() and 255) }
        val tab = BrowserTab(url = url)
        tab.pageUrl = url
        tab.bridgeAdaptiveDocumentEpoch = 1
        tab.bridgeAdaptiveCommittedEpoch = 1
        assertTrue(tab.recordAdaptiveSample(1, 0x17354a))
        val image = thumbnail()
        tab.updateThumbnail(image)
        assertEquals(0x17354a, tab.bridgeSnapshotAdaptiveRgb(image))
        val name = store.writeThumbnail(image, null, key)!!
        store.writeThumbnailRgb(name, url, 0x17354a, key)
        val exact = store.loadThumbnailRecord(name,key,url)!!
        assertEquals(0x17354a, exact.rgb)
        assertNull(store.loadThumbnailRecord(name,key,url+"other")!!.rgb)
        assertNull(store.loadThumbnailRecord(name,null,url))
        val restored = BrowserTab(url = url)
        restored.thumbnailHash = name
        restored.cacheLoadedThumbnail(exact.bitmap,name,exact.rgb)
        assertEquals(0x17354a, restored.bridgeSnapshotAdaptiveRgb(exact.bitmap))
        restored.incognito = true
        assertNull(restored.bridgeSnapshotAdaptiveRgb(exact.bitmap))
    }

    @Test
    fun savedHomeNeverGetsOrdinaryRgb() {
        val key = "a".repeat(64)
        val name = store.writeThumbnail(thumbnail(),null,key)!!
        store.writeThumbnailRgb(name, "https://example.com/",0x123456)
        assertNull(store.loadThumbnailRecord(name,key,"https://example.com/")!!.rgb)
    }

    @Test
    fun legacyOrdinaryThumbMigratesToDurableNamespaceUsingSameRowName() {
        thumbnailsDir.mkdirs()
        val name = "legacy-safe"
        File(thumbnailsDir, "$name.png").outputStream().use { thumbnail().compress(Bitmap.CompressFormat.PNG, 100, it) }
        val originalBytes = File(thumbnailsDir, "$name.png").readBytes()
        val old = store.loadThumbnailRecord(name)!!
        assertTrue(old.legacy)
        store.migrateLegacyThumbnail(name)
        val migrated = store.loadThumbnailRecord(name)!!
        assertFalse(migrated.legacy)
        assertFalse(File(thumbnailsDir, "$name.png").exists())
        org.junit.Assert.assertArrayEquals(originalBytes, File(AppContext.get().filesDir, TabFilesStore.THUMBNAILS_DIR + "/$name.png").readBytes())
        assertNotNull(store.loadThumbnail(name))
        assertNull(store.loadThumbnail("../unsafe"))
    }

    @Test
    fun privateHomeThumbIsBoundToExactHomeAndNeverExposedAsChannelPoster() {
        val key = "a".repeat(64)
        val first = store.writeThumbnail(thumbnail(), null, key)!!
        val second = store.writeThumbnail(thumbnail(), null, key)!!
        assertNotEquals(first, second)
        assertTrue(TabFilesStore.matchesPrivateHome(first, key))
        assertNull(store.existingThumbnailFile(first))
        assertNull(store.loadThumbnail(first))
        assertNull(store.loadThumbnail(first, "b".repeat(64)))
        assertNotNull(store.loadThumbnail(first, key))
        store.removeFiles(null, first)
        assertNull(store.loadThumbnail(first, key))
        assertNotNull(store.loadThumbnail(second, key))
    }

    @Test
    fun failedThumbnailWriteKeepsPreviousFileAndPendingCaptureSurvivesEviction() {
        val first = store.writeThumbnail(thumbnail(), null)!!
        assertTrue(File(AppContext.get().filesDir, TabFilesStore.THUMBNAILS_DIR + "/" + first).isFile)
        assertFalse(File(thumbnailsDir, first).exists())
        val invalid = thumbnail().apply { recycle() }
        assertEquals(first, store.writeThumbnail(invalid, first))
        assertNotNull(store.loadThumbnail(first))
        val tab = BrowserTab(url = "https://example.com/")
        val bitmap = thumbnail()
        tab.updateThumbnail(bitmap)
        tab.clearCachedThumbnailIfClean()
        assertSame(bitmap, tab.thumbnail)
        val write = tab.takePendingThumbnail()!!
        tab.clearCachedThumbnailIfClean()
        assertSame(bitmap, tab.thumbnail) // IO not acknowledged yet
        val newer = thumbnail()
        tab.updateThumbnail(newer)
        tab.thumbnailWriteFailed(write)
        assertSame(newer, tab.takePendingThumbnail()?.bitmap)
    }''')

    controller_test=tests/'browser/BrowserControllerTabsTest.kt'
    replace(controller_test, '''    @Test
    fun closingCurrentTabSelectsTheOneTakingItsPlace() {''','''    @Test
    fun generatedNonHomeAdaptiveRgbStaysWithLiveThumbnailOnly() {
        val url = com.phlox.tvwebbrowser.BridgeGeneratedPreview.render("Preview","<body style='background:#123456'>test</body>")
        val (tab) = open(url)
        tab.pageUrl = url
        tab.loading = false
        tab.bridgeAdaptiveDocumentEpoch = 2
        tab.bridgeAdaptiveCommittedEpoch = 2
        val image = android.graphics.Bitmap.createBitmap(32,18,android.graphics.Bitmap.Config.RGB_565)
        tab.updateThumbnail(image)
        controller.bridgeRecordAdaptiveSample(tab,1,0x345678,"body")
        assertNull(tab.bridgeSnapshotAdaptiveRgb(image))
        controller.bridgeRecordAdaptiveSample(tab,2,0x123456,"body")
        assertEquals(0x123456,tab.bridgeSnapshotAdaptiveRgb(image))
        awaitWrite(controller.saveThumbnail(tab))
        awaitWrites()
        assertNull(tab.thumbnailHash)
        assertNull(tab.exactPersistedThumbnailName(2))
        assertEquals(0x123456, tab.bridgeSnapshotAdaptiveRgb(image))
        db.query("SELECT url, thumbnailHash FROM tabs WHERE id = ?",arrayOf(tab.id.toString())).use { c ->
            assertTrue(c.moveToFirst())
            assertEquals("about:blank",c.getString(0))
            assertTrue(c.isNull(1))
        }
    }

    @Test
    fun closingCurrentTabSelectsTheOneTakingItsPlace() {''')
