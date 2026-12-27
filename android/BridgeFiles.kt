package com.phlox.tvwebbrowser.activity.main

import android.content.ContentValues
import android.content.Context
import android.content.ContentUris
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.widget.Toast
import com.phlox.tvwebbrowser.TVBro
import com.phlox.tvwebbrowser.AppContext
import com.phlox.tvwebbrowser.model.Download
import com.phlox.tvwebbrowser.send.SendRules
import com.phlox.tvwebbrowser.utils.DownloadFileActions
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.ConnectException
import java.net.SocketException
import java.net.UnknownHostException
import java.util.concurrent.atomic.AtomicInteger
import java.net.URL
import java.security.MessageDigest
import javax.net.ssl.HttpsURLConnection

/** Bounded concurrent reads with one ordered consumer; no whole-file buffer. */
internal suspend fun bridgeReceiveOrderedChunks(
    count: Int, parallelism: Int, fetch: suspend (Int) -> ByteArray,
    consume: suspend (Int, ByteArray) -> Unit
) = coroutineScope {
    require(count >= 0 && parallelism in 1..3)
    var start = 0
    while (start < count) {
        val end = minOf(start + parallelism, count)
        val pending = (start until end).map { index ->
            async(Dispatchers.IO) { fetch(index) }
        }
        for ((offset, part) in pending.withIndex()) {
            currentCoroutineContext().ensureActive()
            consume(start + offset, part.await())
        }
        start = end
    }
}

/** Retry only explicitly transient transport failures. No retry for auth, cancellation or invalid data. */
internal class BridgeTransferFailure(val code: String, val retryable: Boolean = false) : IOException(code)

internal fun bridgeTransferHttpError(status: Int): BridgeTransferFailure =
    BridgeTransferFailure("http_" + status, status in setOf(408, 429, 500, 502, 503, 504))

internal fun bridgeTransferRetryable(error: Exception): Boolean = when (error) {
    is BridgeTransferFailure -> error.retryable
    is SocketTimeoutException, is ConnectException, is UnknownHostException, is SocketException -> true
    else -> false
}

internal suspend fun <T> bridgeTransferRetry(onRetry: () -> Unit = {}, action: suspend () -> T): T {
    for (attempt in 0..2) {
        currentCoroutineContext().ensureActive()
        try { return action() }
        catch (e: kotlinx.coroutines.CancellationException) { throw e }
        catch (e: Exception) {
            if (attempt == 2 || !bridgeTransferRetryable(e)) throw e
            onRetry()
            kotlinx.coroutines.delay(500L * (attempt + 1))
        }
    }
    error("unreachable")
}

/** Shared public Downloads boundary. Only the root and the exact former bridge
 * folder are eligible; no recursive external-storage search. */
internal object BridgeDownloadLocation {
    val rootRelative = Environment.DIRECTORY_DOWNLOADS + "/"
    val legacyRelative = rootRelative + "TV Bridge/"
    fun permittedRelative(value: String?): Boolean =
        value == rootRelative || value == rootRelative.removeSuffix("/") ||
            value == legacyRelative || value == legacyRelative.removeSuffix("/")
    @Suppress("DEPRECATION")
    fun directory(): File {
        val root = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS).canonicalFile
        val expected = File(Environment.getExternalStorageDirectory().canonicalFile, Environment.DIRECTORY_DOWNLOADS)
        require(root == expected) { "Downloads root redirected" }
        return root
    }
    private val partialSuffixes = listOf(".part", ".partial", ".tmp", ".crdownload", ".download", ".aria2")
    fun visibleName(name: String): Boolean =
        name.isNotEmpty() && name != "." && name != ".." &&
            name.none { it == '/' || it == '\\' || it.isISOControl() } &&
            !name.startsWith(".") && partialSuffixes.none { name.endsWith(it, ignoreCase = true) }
    /** Do not follow symlinks or a redirected legacy directory. */
    fun directFile(root: File, relative: String, file: File): Boolean = runCatching {
        val base = root.canonicalFile
        val folder = if (relative == rootRelative) base
            else if (relative == legacyRelative) File(base, "TV Bridge") else return false
        if (folder.canonicalFile != folder || file.parentFile?.canonicalFile != folder ||
            !visibleName(file.name) || file.canonicalFile != File(folder, file.name)) return false
        file.isFile
    }.getOrDefault(false)
}

/** Explicit binary transfers. Never execute downloaded files. */
internal class BridgeFiles(private val context: Context) {
    data class Receipt(val result: JSONObject, val installer: Uri?)
    private val transferRetries = AtomicInteger(0)
    fun retryCount(): Int = transferRetries.get()
    private fun hex(b: ByteArray) = b.joinToString("") { "%02x".format(it.toInt() and 255) }
    // Private, bounded exact-identity publication proof. No timer, filename or browsing data.
    private val journalDir get() = File(context.noBackupFilesDir, "bridge-publication-v1")
    private fun validJournalId(id: String) = id.matches(Regex("[a-f0-9]{8}-[a-f0-9]{4}-[a-f0-9]{4}-[a-f0-9]{4}-[a-f0-9]{12}"))
    private fun journalFile(id: String): android.util.AtomicFile {
        require(validJournalId(id)) { "invalid_command_id" }
        return android.util.AtomicFile(File(journalDir, "$id.json"))
    }
    private fun journalRead(id: String): JSONObject? {
        val file = journalFile(id)
        if (!file.baseFile.exists() && !File(file.baseFile.path + ".bak").exists()) return null
        return file.openRead().use { input ->
            val bytes = ByteArray(2049)
            var total = 0
            while (total < bytes.size) {
                val count = input.read(bytes, total, bytes.size - total)
                if (count < 0) break
                total += count
            }
            require(total <= 2048) { "journal_invalid" }
            JSONObject(String(bytes, 0, total, Charsets.UTF_8)).also {
                require(it.getString("command_id") == id && validJournalId(it.getString("file_id"))) { "journal_invalid" }
            }
        }
    }
    private fun journalWrite(record: JSONObject, stage: String) {
        val id = record.getString("command_id")
        val file = journalFile(id)
        require(journalDir.isDirectory || journalDir.mkdirs()) { "journal_unavailable" }
        require(file.baseFile.exists() || (journalDir.list()?.size ?: 128) < 64) { "journal_capacity" }
        record.put("stage", stage)
        val bytes = record.toString().toByteArray(Charsets.UTF_8)
        require(bytes.size <= 2048) { "journal_invalid" }
        val stream = file.startWrite()
        try { stream.write(bytes); stream.fd.sync(); file.finishWrite(stream) }
        catch (e: Exception) { file.failWrite(stream); throw e }
    }
    fun forgetVerifiedReceipt(commandId: String): Boolean = validJournalId(commandId) && runCatching {
        val file = journalFile(commandId); file.delete()
        !file.baseFile.exists() && !File(file.baseFile.path + ".bak").exists() && !File(file.baseFile.path + ".new").exists()
    }.getOrDefault(false)
    /** On demand only: inspect the exact app-owned URI, stream-verify its full digest,
     * and optionally register its missing DB row transactionally. Never install or delete. */
    suspend fun recoverPublication(commandId: String, mode: String): JSONObject {
        require(!AppContext.kidsProfile && Build.VERSION.SDK_INT >= 29) { "profile_unavailable" }
        require(mode in setOf("inspect", "reconcile", "forget_verified")) { "invalid_recovery_mode" }
        val result = JSONObject().put("command_id", commandId)
        val record = journalRead(commandId) ?: return result.put("status", "journal_missing")
        val uri = Uri.parse(record.getString("uri"))
        require(uri.scheme == "content" && uri.authority == "media" && uri.pathSegments.size == 3 &&
            uri.pathSegments[1] == "downloads" && uri.lastPathSegment?.toLongOrNull() != null) { "journal_invalid" }
        val size = record.getLong("size")
        val hash = record.getString("sha256")
        require(size in 0L..(512L * 1024 * 1024) && hash.matches(Regex("[a-f0-9]{64}"))) { "journal_invalid" }
        val stage = record.getString("stage")
        require(stage in setOf("pending", "prepared", "published", "registered")) { "journal_invalid" }
        result.put("journal_stage", stage)
        val resolver = context.contentResolver
        val row = resolver.query(uri, arrayOf(MediaStore.MediaColumns.OWNER_PACKAGE_NAME,
            MediaStore.MediaColumns.RELATIVE_PATH, MediaStore.MediaColumns.IS_PENDING, MediaStore.MediaColumns.SIZE,
            MediaStore.MediaColumns.DISPLAY_NAME, MediaStore.MediaColumns.MIME_TYPE), null, null, null)?.use { cursor ->
            if (!cursor.moveToFirst()) return@use null
            if (cursor.getString(0) != context.packageName || !BridgeDownloadLocation.permittedRelative(cursor.getString(1)))
                return result.put("status", "ownership_unverified")
            if (cursor.getInt(2) != 0) return result.put("status", "still_pending")
            if (cursor.getLong(3) != size) return result.put("status", "size_mismatch")
            Pair(cursor.getString(4) ?: return@use null, cursor.getString(5))
        } ?: return result.put("status", "file_unavailable")
        val digest = MessageDigest.getInstance("SHA-256")
        val readSize = resolver.openInputStream(uri)?.use { input ->
            var total = 0L
            val buffer = ByteArray(65536)
            while (true) {
                currentCoroutineContext().ensureActive()
                val n = input.read(buffer)
                if (n < 0) break
                total += n
                if (total > size) return result.put("status", "size_mismatch")
                digest.update(buffer, 0, n)
            }
            total
        } ?: return result.put("status", "file_unavailable")
        if (readSize != size || hex(digest.digest()) != hash) return result.put("status", "digest_mismatch")
        require(!AppContext.kidsProfile) { "profile_unavailable" }
        result.put("size", size).put("sha256", hash).put("file_verified", true)
        val downloads = TVBro.container.mainData.downloads
        var downloadId = downloads.bridgeFindPath(uri.toString())
        if (downloadId == null && mode == "reconcile") {
            val candidate = Download().apply {
                time = System.currentTimeMillis(); filename = row.first; filepath = uri.toString()
                url = SendRules.sentFileUrl("ChatGPT"); this.size = size; bytesReceived = size
                status = Download.Status.DONE; mimeType = row.second; kids = false; resumable = false
            }
            downloadId = downloads.bridgeInsertIfAbsent(candidate)
        }
        val registered = downloadId?.let { downloads.get(it) }
        if (registered == null) return result.put("status", "verified_missing_record")
        if (registered.filepath != uri.toString() || registered.kids || registered.status != Download.Status.DONE ||
            registered.size != size || registered.bytesReceived != size) return result.put("status", "record_conflict")
        result.put("status", "verified_registered").put("download_id", registered.id.toString())
        if (mode == "forget_verified" && forgetVerifiedReceipt(commandId)) result.put("journal_forgotten", true)
        return result
    }
    suspend fun receive(cfg: BridgeConfig, commandId: String, m: JSONObject,
                        reportProgress: suspend (JSONObject) -> Unit = {}, progress: (String) -> Unit): Receipt {
        require(!AppContext.kidsProfile) { "profile_unavailable" }
        require(Build.VERSION.SDK_INT >= 29) { "android_version_unsupported" }
        require(commandId.matches(Regex("[a-f0-9]{8}-[a-f0-9]{4}-[a-f0-9]{4}-[a-f0-9]{4}-[a-f0-9]{12}")))
        val name = m.getString("name")
        require(name.isNotBlank() && name == name.trim() && name != "." && name != ".." &&
            name.toByteArray(Charsets.UTF_8).size <= 180 &&
            name.none { it == '/' || it == '\\' || it.code < 32 || it.code == 127 }) { "invalid_name" }
        val size = m.getLong("size")
        val hash = m.getString("sha256")
        val chunkSize = m.getInt("chunk_size")
        val count = m.getInt("chunks")
        require(size in 0L..(512L * 1024 * 1024) && chunkSize in (256*1024)..(2*1024*1024) &&
            count.toLong() == (size + chunkSize - 1) / chunkSize &&
            hash.matches(Regex("[a-f0-9]{64}"))) { "invalid_metadata" }
        val mime = m.optString("mime", "application/octet-stream").takeIf {
            it.matches(Regex("[a-zA-Z0-9.+_-]+/[a-zA-Z0-9.+_-]+")) && it.length <= 120
        } ?: "application/octet-stream"
        val install = m.optBoolean("install") && m.optString("kind") == "build"
        val reporting = m.optBoolean("progress_reporting")
        val retries = transferRetries.apply { set(0) }
        suspend fun report(saved: Int, commit: Boolean = false) {
            if (!reporting) return
            reportProgress(JSONObject().put("id", commandId).put("saved_chunks", saved)
                .put("retries", retries.get()).also { if (commit) it.put("commit", true) })
        }
        // Normal transfers stream directly to a pending MediaStore item. Only verified self-updates
        // need a temporary APK for PackageManager signature validation.
        val temp = if (install) File.createTempFile("tvbridge-", ".apk", context.cacheDir) else null
        val resolver = context.contentResolver
        var uri: Uri? = null
        var published = false
        var journal: JSONObject? = null
        BridgeTransferUi.progress.begin(commandId, name, size)
        var launcherWritten = 0L
        var launcherLast = android.os.SystemClock.elapsedRealtime()
        var launcherFinished = false
        fun launcherProgress(state: String, actualName: String = name) {
            // Explicit local destination only. No URL, token, content or remote upload.
            if (AppContext.kidsProfile) return
            runCatching {
                context.sendBroadcast(android.content.Intent("org.tvbridge.browser.TERMUX_DOWNLOAD_PROGRESS")
                    .setPackage("com.luncher.launcher.shield")
                    .putExtra("id", commandId).putExtra("name", actualName)
                    .putExtra("written", launcherWritten).putExtra("total", size).putExtra("state", state))
            }
        }
        launcherProgress("progress")
        try {
            val digest = MessageDigest.getInstance("SHA-256")
            var transferMs = 0L
            var verifyMs = 0L
            suspend fun transfer(output: java.io.OutputStream) {
                val started = android.os.SystemClock.elapsedRealtime()
                report(0)
                var written = 0L
                // Only signed self-updates use three concurrent requests (max 6 MiB).
                // Other files retain the proven sequential transport.
                bridgeReceiveOrderedChunks(count, if (install) 3 else 1, fetch = { i ->
                    val expected = minOf(chunkSize.toLong(), size - i.toLong() * chunkSize).toInt()
                    fetchChunk(cfg, commandId, i, expected) { retries.incrementAndGet() }
                }, consume = { i, bytes ->
                    require(!AppContext.kidsProfile) { "profile_unavailable" }
                    output.write(bytes); digest.update(bytes)
                    if (reporting) {
                        output.flush()
                        // MediaStore and the signed-update temporary file both expose FileOutputStream.
                        // Do not claim persisted bytes if the backing descriptor cannot be synchronized.
                        val file = output as? FileOutputStream ?: throw BridgeTransferFailure("storage_sync_unavailable")
                        file.fd.sync()
                    }
                    written += bytes.size.toLong()
                    BridgeTransferUi.progress.written(commandId, written)
                    launcherWritten = written
                    val now = android.os.SystemClock.elapsedRealtime()
                    if (now - launcherLast >= 1000L) {
                        launcherLast = now
                        launcherProgress("progress")
                    }
                    if (reporting) report(i + 1)
                    progress("Odbieranie: " + name + " · " + (i+1) + "/" + count)
                })
                BridgeTransferUi.progress.stage(commandId, BridgeTransferProgress.Stage.VERIFYING)
                require(hex(digest.digest()) == hash) { "checksum_mismatch" }
                transferMs = android.os.SystemClock.elapsedRealtime() - started
            }
            if (temp != null) {
                temp.outputStream().use { transfer(it) }
                val verifying = android.os.SystemClock.elapsedRealtime()
                require(temp.length() == size && isOwnUpdate(temp)) { "apk_signature_or_package_mismatch" }
                verifyMs = android.os.SystemClock.elapsedRealtime() - verifying
            }
            currentCoroutineContext().ensureActive()
            require(!AppContext.kidsProfile) { "profile_unavailable" }
            uri = requireNotNull(resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, name)
                put(MediaStore.MediaColumns.MIME_TYPE, mime)
                put(MediaStore.MediaColumns.RELATIVE_PATH, BridgeDownloadLocation.rootRelative)
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            })) { "storage_unavailable" }
            val destination = requireNotNull(uri)
            val fileId = m.getString("id")
            require(validJournalId(fileId)) { "invalid_metadata" }
            journal = JSONObject().put("command_id", commandId).put("file_id", fileId)
                .put("uri", destination.toString()).put("size", size).put("sha256", hash)
            journalWrite(requireNotNull(journal), "pending")
            requireNotNull(resolver.openOutputStream(destination, "w")).use { out ->
                if (temp == null) transfer(out) else temp.inputStream().use { input ->
                    BridgeTransferUi.progress.stage(commandId, BridgeTransferProgress.Stage.SAVING)
                    val buf = ByteArray(65536)
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val n = input.read(buf); if (n < 0) break
                        out.write(buf, 0, n)
                    }
                }
                if (reporting) {
                    out.flush()
                    val file = out as? FileOutputStream ?: throw BridgeTransferFailure("storage_sync_unavailable")
                    file.fd.sync()
                }
            }
            currentCoroutineContext().ensureActive()
            require(!AppContext.kidsProfile) { "profile_unavailable" }
            // Atomic server publication fence: cancellation is refused once this exact command
            // begins publication. Old relays do not advertise reporting; no unsafe fallback on denial.
            BridgeTransferUi.progress.stage(commandId, BridgeTransferProgress.Stage.SAVING)
            journalWrite(requireNotNull(journal), "prepared")
            report(count, commit = true)
            // Publication and DB registration are one logical completion, even if the Activity pauses.
            val receipt = withContext(NonCancellable) {
            require(resolver.update(destination, ContentValues().apply {
                put(MediaStore.MediaColumns.IS_PENDING, 0)
            }, null, null) == 1) { "publish_failed" }
            published = true
            journalWrite(requireNotNull(journal), "published")
            val actualName = runCatching {
                resolver.query(destination, arrayOf(MediaStore.MediaColumns.DISPLAY_NAME), null, null, null)?.use {
                    if (it.moveToFirst()) it.getString(0) else name
                } ?: name
            }.getOrDefault(name)
                val transferredSize = size
                val row = Download().apply {
                    time = System.currentTimeMillis()
                    filename = actualName
                    filepath = destination.toString()
                    url = SendRules.sentFileUrl("ChatGPT")
                    this.size = transferredSize
                    bytesReceived = transferredSize
                    status = Download.Status.DONE
                    mimeType = mime
                    kids = false
                    resumable = false
                }
                val downloadId = TVBro.container.mainData.downloads.bridgeInsertIfAbsent(row)
                journalWrite(requireNotNull(journal), "registered")
                published = true
                Receipt(JSONObject().put("saved", true).put("name", actualName)
                    .put("folder", "Downloads").put("size", size).put("sha256", hash)
                    .put("download_id", downloadId.toString()).put("installer_ready", install)
                    .put("transfer_ms", transferMs).put("apk_verify_ms", verifyMs)
                    .put("parallelism", if (install) 3 else 1)
                    .put("retries", retries.get()),
                    if (install) destination else null)
            }
            launcherFinished = true
            launcherProgress("finished", receipt.result.optString("name", name).takeIf {
                it.isNotBlank() && it.toByteArray(Charsets.UTF_8).size <= 180 && it.none { ch -> ch == '/' || ch == '\\' || ch.isISOControl() }
            } ?: name)
            return receipt
        } finally {
            try {
                temp?.delete()
                if (!published && (journal == null || journal?.optString("stage") == "pending")) uri?.let { destination ->
                    // Known graceful cleanup only. After LMK or ambiguous publication keep journal.
                    val removed = runCatching { resolver.delete(destination, MediaStore.MediaColumns.IS_PENDING + " = 1", null) == 1 }.getOrDefault(false)
                    if (removed && journal?.optString("stage") == "pending") forgetVerifiedReceipt(commandId)
                }
            } finally {
                BridgeTransferUi.progress.finish(commandId)
                if (!launcherFinished) launcherProgress("failed")
            }
        }
    }
    /** Export only an explicitly selected completed download; never accept arbitrary paths. */
    suspend fun exportFile(selection: JSONObject, upload: suspend (JSONObject) -> JSONObject,
                           progress: (String) -> Unit): JSONObject {
        require(!AppContext.kidsProfile) { "profile_unavailable" }
        val id = selection.getString("download_id").toLong()
        val expected = selection.getString("expected_name")
        val row = requireNotNull(TVBro.container.mainData.downloads.get(id))
        require(!row.kids && row.filename == expected && row.status == Download.Status.DONE) { "download_changed" }
        require(expected.toByteArray(Charsets.UTF_8).size <= 180 && expected.isNotBlank() &&
            expected == expected.trim() && expected !in listOf(".", "..") &&
            expected.none { it == '/' || it == '\\' || it.code < 32 || it.code == 127 }) { "invalid_name" }
        val path = row.filepath
        val size = com.phlox.tvwebbrowser.utils.DownloadFiles.sizeOf(context, path)
        require(size in 0L..(16L*1024*1024) && size == row.size) { "export_size_unsupported" }
        fun open(): java.io.InputStream =
            if (path.startsWith("/")) File(path).inputStream()
            else requireNotNull(context.contentResolver.openInputStream(Uri.parse(path)))
        val digest = MessageDigest.getInstance("SHA-256")
        open().use { input ->
            val buf = ByteArray(65536)
            var total = 0L
            while (true) {
                currentCoroutineContext().ensureActive()
                val n = input.read(buf); if (n < 0) break
                total += n; require(total <= size)
                digest.update(buf, 0, n)
            }
            require(total == size)
        }
        val hash = hex(digest.digest())
        val mime = row.mimeType ?: "application/octet-stream"
        val meta = upload(JSONObject().put("op", "init").put("name", expected)
            .put("size", size).put("sha256", hash).put("mime", mime))
        val chunkSize = meta.getInt("chunk_size")
        require(chunkSize == 2*1024*1024 && meta.getLong("size") == size && meta.getString("sha256") == hash)
        val count = meta.getInt("chunks")
        require(count.toLong() == (size + chunkSize - 1) / chunkSize)
        open().use { input ->
            for (i in 0 until count) {
                currentCoroutineContext().ensureActive()
                require(!AppContext.kidsProfile)
                val n = minOf(chunkSize.toLong(), size - i.toLong()*chunkSize).toInt()
                val bytes = ByteArray(n)
                var at = 0
                while (at < n) {
                    currentCoroutineContext().ensureActive()
                    val read = input.read(bytes, at, n-at); require(read > 0); at += read
                }
                digest.update(bytes)
                val ack = upload(JSONObject().put("op", "chunk").put("index", i)
                    .put("data", android.util.Base64.encodeToString(bytes, android.util.Base64.NO_WRAP)))
                require(ack.optInt("received", -1) == n)
                progress("Wysyłanie: " + expected + " · " + (i+1) + "/" + count)
            }
            require(input.read() == -1 && hex(digest.digest()) == hash) { "source_changed" }
        }
        val finished = upload(JSONObject().put("op", "finish"))
        require(finished.optString("state") == "ready" && finished.optString("sha256") == hash)
        return JSONObject().put("exported", true).put("size", size).put("sha256", hash)
    }
    /** Import exact app-owned root or legacy downloads only on explicit request. */
    suspend fun importExisting(): Int {
        require(!AppContext.kidsProfile && Build.VERSION.SDK_INT >= 29) { "profile_unavailable" }
        val downloads = TVBro.container.mainData.downloads
        val resolver = context.contentResolver
        val collection = MediaStore.Downloads.EXTERNAL_CONTENT_URI
        val columns = arrayOf(MediaStore.MediaColumns._ID, MediaStore.MediaColumns.DISPLAY_NAME,
            MediaStore.MediaColumns.MIME_TYPE, MediaStore.MediaColumns.SIZE, MediaStore.MediaColumns.DATE_ADDED)
        val rows = ArrayList<Download>()
        resolver.query(collection,columns,
            "("+MediaStore.MediaColumns.RELATIVE_PATH+" = ? OR "+MediaStore.MediaColumns.RELATIVE_PATH+" = ?) AND "+
                MediaStore.MediaColumns.IS_PENDING+" = 0 AND "+MediaStore.MediaColumns.OWNER_PACKAGE_NAME+" = ?",
            arrayOf(BridgeDownloadLocation.rootRelative,BridgeDownloadLocation.legacyRelative,context.packageName),null)?.use { cursor ->
            while(cursor.moveToNext() && rows.size < 500) {
                val path=ContentUris.withAppendedId(collection,cursor.getLong(0)).toString()
                val name=cursor.getString(1) ?: continue
                if (!BridgeDownloadLocation.visibleName(name)) continue
                rows.add(Download().apply {
                    time=cursor.getLong(4)*1000
                    filename=name; filepath=path; url=SendRules.sentFileUrl("ChatGPT")
                    mimeType=cursor.getString(2); size=cursor.getLong(3); bytesReceived=size
                    status=Download.Status.DONE; kids=false; resumable=false
                })
            }
        }
        var imported=0
        for (row in rows) {
            currentCoroutineContext().ensureActive()
            if(downloads.bridgeFindPath(row.filepath)==null) {
                downloads.bridgeInsertIfAbsent(row);imported++
            }
        }
        return imported
    }
    private suspend fun fetchChunk(cfg: BridgeConfig, id: String, index: Int, expected: Int,
                                   onRetry: () -> Unit): ByteArray = bridgeTransferRetry(onRetry) {
        val conn = URL(cfg.endpoint + "/device/file/" + id + "/" + index).openConnection() as HttpsURLConnection
        try {
            conn.requestMethod = "GET"; conn.instanceFollowRedirects = false
            conn.connectTimeout = 10000; conn.readTimeout = 15000; conn.useCaches = false
            conn.setRequestProperty("Authorization", "Bearer " + cfg.token)
            val status = conn.responseCode
            if (status != 200) throw bridgeTransferHttpError(status)
            val data = ByteArray(expected)
            conn.inputStream.use { input ->
                var read = 0
                while (read < expected) {
                    currentCoroutineContext().ensureActive()
                    val n = input.read(data, read, expected - read)
                    if (n <= 0) throw BridgeTransferFailure("truncated_chunk", true)
                    read += n
                }
                if (input.read() != -1) throw BridgeTransferFailure("oversize_chunk")
            }
            data
        } finally { conn.disconnect() }
    }
    @Suppress("DEPRECATION")
    private fun isOwnUpdate(file: File): Boolean = runCatching {
        val pm = context.packageManager
        val flags = PackageManager.GET_SIGNING_CERTIFICATES
        val candidate = pm.getPackageArchiveInfo(file.absolutePath, flags) ?: return false
        val installed = pm.getPackageInfo(context.packageName, flags)
        candidate.packageName == context.packageName && candidate.longVersionCode > installed.longVersionCode &&
            candidate.signingInfo?.apkContentsSigners?.map { hex(it.toByteArray()) }?.toSet() ==
            installed.signingInfo?.apkContentsSigners?.map { hex(it.toByteArray()) }?.toSet() &&
            !candidate.signingInfo?.apkContentsSigners.isNullOrEmpty()
    }.getOrDefault(false)
    fun showInstaller(uri: Uri) {
        if (!DownloadFileActions.install(context, Download().apply {
            filepath = uri.toString()
            mimeType = DownloadFileActions.APK_MIME_TYPE
        })) {
            Toast.makeText(context, "APK zapisany w Pobranych. Otwórz instalator ręcznie.", Toast.LENGTH_LONG).show()
        }
    }
}
