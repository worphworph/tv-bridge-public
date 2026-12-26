package com.phlox.tvwebbrowser.activity.main

import android.app.Activity
import android.content.Intent
import android.content.Context
import android.content.SharedPreferences
import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import android.net.Uri
import android.os.Build
import android.provider.DocumentsContract
import android.provider.MediaStore
import android.widget.Toast
import android.util.Log
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import com.phlox.tvwebbrowser.AppContext
import com.phlox.tvwebbrowser.browser.DownloadItem
import com.phlox.tvwebbrowser.model.Download
import com.phlox.tvwebbrowser.send.SendRules
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combineTransform
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.Job
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.coroutines.coroutineContext
import java.util.UUID

/** A read-only metadata snapshot and the foreground observer cursor that backs it. */
internal class FolderRead(val rows: List<DownloadItem>, val hasFolder: Boolean = true,
                          val physicalIds: Set<Long> = rows.mapTo(HashSet()) { it.id }, private val dispose: () -> Unit = {}) {
    fun close() = dispose()
}

/** Single foreground watcher; callbacks and state transitions run on the supplied UI scope.
 * Only read work happens on IO. No timer polls storage: the one debounce is event driven.
 */
internal class ForegroundFolderSnapshot(
    private val scope: CoroutineScope,
    private val io: CoroutineDispatcher,
    private val reader: suspend (changed: () -> Unit) -> FolderRead,
    private val onError: () -> Unit = {},
    private val onSnapshot: (FolderRead) -> Unit = {},
    private val debounceMs: Long = 350L,
    private val initialDeadlineMs: Long = 5000L
) {
    val rows = MutableStateFlow<List<DownloadItem>?>(null)
    private var active = false
    private var epoch = 0L
    private var serial = 0L
    private var watchToken = 0L
    private var scanToken = 0L
    private var watch: FolderRead? = null
    private var scan: Job? = null
    private var debounce: Job? = null
    private var deadline: Job? = null
    private var dirty = false

    fun resume(readNow: Boolean = true) {
        if (active) return
        active = true
        epoch++
        if (readNow) refresh()
    }

    fun pause() {
        if (!active) return
        active = false
        reset()
    }

    // Waiting for the system picker is not a failed/empty folder read.
    fun awaitPermission() {
        if (active) reset()
    }

    fun noPermission() {
        if (active) {
            reset()
            rows.value = emptyList()
            onSnapshot(FolderRead(emptyList(), hasFolder = false))
        }
    }

    private fun reset() {
        epoch++
        scan?.cancel()
        scan = null
        scanToken = 0
        debounce?.cancel()
        debounce = null
        deadline?.cancel()
        deadline = null
        dirty = false
        watchToken = 0
        watch?.let { runCatching { it.close() } }
        watch = null
        rows.value = null
    }

    fun refresh() {
        if (!active) return
        debounce?.cancel()
        debounce = null
        if (scan?.isActive == true) {
            dirty = true
            return
        }
        val generation = epoch
        val token = ++serial
        scanToken = token
        dirty = false
        if (rows.value == null && deadline == null) deadline = scope.launch {
            delay(initialDeadlineMs)
            if (active && epoch == generation && rows.value == null) rows.value = emptyList()
        }
        val next = scope.launch(start = CoroutineStart.LAZY) {
            var fresh: FolderRead? = null
            try {
                // Keep a reference even if cancellation happens during the return from IO.
                withContext(io) {
                    fresh = reader {
                        scope.launch {
                            if (active && generation == epoch && (token == watchToken || token == scanToken)) changed()
                        }
                    }
                }
                if (active && generation == epoch) {
                    val result = checkNotNull(fresh)
                    val old = watch
                    watch = result
                    watchToken = token
                    fresh = null
                    rows.value = result.rows
                    onSnapshot(result)
                    old?.let { runCatching { it.close() } }
                    deadline?.cancel()
                    deadline = null
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                if (active && generation == epoch) {
                    if (rows.value == null) rows.value = emptyList()
                    deadline?.cancel()
                    deadline = null
                    onError()
                }
            } finally {
                fresh?.let { runCatching { it.close() } }
                if (active && generation == epoch && scanToken == token) {
                    scan = null
                    scanToken = 0
                    if (dirty) {
                        dirty = false
                        schedule()
                    }
                }
            }
        }
        scan = next
        next.start()
    }

    fun invalidate() { if (active) changed() }

    private fun changed() {
        if (scan?.isActive == true) dirty = true else schedule()
    }

    private fun schedule() {
        if (!active) return
        // A fixed short window coalesces a burst, without starvation during writes.
        if (debounce?.isActive == true) return
        debounce = scope.launch {
            delay(debounceMs)
            debounce = null
            refresh()
        }
    }
}

/** Only stable numeric identities are saved; no file paths, contents or names. Null means
 * a source has never had a successful baseline (distinct from an empty directory). */
internal data class DownloadArrivalState(
    val browser: Set<Long>? = null,
    val external: Set<Long>? = null,
    val externalVisible: Set<Long> = emptySet(),
    val pending: Set<Long> = emptySet(),
)

internal class DownloadArrivalStore(private val prefs: SharedPreferences) {
    private fun readSet(key: String): Set<Long>? =
        prefs.getStringSet(key, null)?.mapNotNull { it.toLongOrNull() }?.toSet()
    fun read() = DownloadArrivalState(readSet("browser"), readSet("external"),
        readSet("external_visible").orEmpty(), readSet("pending").orEmpty())
    private var lastSaved = read()
    fun save(state: DownloadArrivalState) {
        if (lastSaved == state) return
        val edit = prefs.edit()
        fun put(key: String, values: Set<Long>?) {
            if (values == null) edit.remove(key) else edit.putStringSet(key, values.map { it.toString() }.toSet())
        }
        put("browser", state.browser)
        put("external", state.external)
        put("external_visible", state.externalVisible)
        put("pending", state.pending)
        edit.apply()
        lastSaved = state
    }
}

/** The first successful read is a baseline. Subsequent reads compare durable identities,
 * including after process death, and never need background folder access. */
internal class DownloadArrivalIndicator(state: DownloadArrivalState = DownloadArrivalState()) {
    private var browser = state.browser
    private var external = state.external
    private var externalVisible = state.externalVisible
    private var displayed = emptySet<Long>()
    private val pending = HashSet(state.pending)
    fun state() = DownloadArrivalState(browser, external, externalVisible, pending.toSet())
    val unread: Boolean get() = pending.isNotEmpty()

    private fun completed(rows: List<DownloadItem>) =
        rows.filter { it.status == Download.Status.DONE && it.filepath.isNotEmpty() }.mapTo(HashSet()) { it.id }

    private fun update(previous: Set<Long>?, next: Set<Long>) {
        if (previous != null) {
            pending.removeAll(previous - next)
            pending.addAll(next - previous - displayed)
        }
    }
    fun history(rows: List<DownloadItem>) {
        val next = completed(rows)
        update(browser, next)
        browser = next
    }
    fun folder(rows: List<DownloadItem>, granted: Boolean, physicalIds: Set<Long> = completed(rows)) {
        if (!granted) {
            pending.removeAll(externalVisible)
            external = null
            externalVisible = emptySet()
            return
        }
        val nextVisible = completed(rows)
        pending.removeAll(externalVisible - nextVisible)
        // An existing file may reappear when its browser history entry is removed.
        // It isn't a new arrival, even though the merged list now includes it.
        external?.let { previous -> pending.addAll((physicalIds - previous).intersect(nextVisible) - displayed) }
        external = physicalIds
        externalVisible = nextVisible
    }
    fun opened() {
        pending.clear()
        displayed = emptySet()
    }
    fun closed() { displayed = emptySet() }
    fun rendered(rows: List<DownloadItem>) {
        displayed = completed(rows)
        pending.removeAll(displayed)
    }
}

/** Read-only foreground folder metadata. No database mutation, polling, or new service. */
internal class BridgeExternalDownloads(
    private val activity: AppCompatActivity,
    private val history: StateFlow<List<DownloadItem>>,
    private val readyHistory: StateFlow<List<DownloadItem>?>
) {
    private var foreground = false
    private var panelVisible = false
    private var asked = false
    private var pickerPending = false
    private var historyWatch: Job? = null
    // Keep adult and kids history separate. Neither setting nor file metadata is shared.
    private fun store(kids: Boolean) = DownloadArrivalStore(activity.getSharedPreferences(
        if (kids) "bridge_download_arrivals_kids" else "bridge_download_arrivals_adult", Context.MODE_PRIVATE))
    // Upstream replaces the Activity and its models on profile switch. Pin this
    // instance to the profile it was built for so late callbacks cannot write to the new profile.
    private val arrivalKids = AppContext.kidsProfile
    private val arrivalStore = store(arrivalKids)
    private val arrivals = DownloadArrivalIndicator(arrivalStore.read())
    val unread = MutableStateFlow(false)
    private fun updateUnread() {
        if (arrivalKids != AppContext.kidsProfile) return
        arrivalStore.save(arrivals.state())
        unread.value = !panelVisible && arrivals.unread
    }
    private val snapshot = ForegroundFolderSnapshot(activity.lifecycleScope, Dispatchers.IO, ::readForeground,
        onError = { if (foreground && panelVisible) message("Could not read Downloads/TV Bridge.") },
        onSnapshot = { read ->
            if (arrivalKids == AppContext.kidsProfile) {
                arrivals.folder(read.rows, read.hasFolder, read.physicalIds)
                updateUnread()
            }
        })
    val rows get() = snapshot.rows

    private val picker = activity.registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        pickerPending = false
        val data = result.data
        val uri = data?.data
        val flags = data?.flags ?: 0
        if (result.resultCode == Activity.RESULT_OK && uri != null) {
            if (validTree(uri) && (flags and Intent.FLAG_GRANT_READ_URI_PERMISSION) != 0) {
                try {
                    activity.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    if (foreground) snapshot.refresh()
                    return@registerForActivityResult
                } catch (_: SecurityException) { message("Folder access was not granted.") }
            } else message("Choose exactly Downloads/TV Bridge.")
        }
        if (foreground) snapshot.noPermission()
    }

    init {
        activity.lifecycle.addObserver(object : DefaultLifecycleObserver {
            override fun onResume(owner: LifecycleOwner) {
                foreground = true
                snapshot.resume(readNow = !pickerPending)
                // Browser-owned files and history can change independently of
                // filesystem events. Only compare file identities, not progress.
                var prior = historyIdentity(history.value)
                historyWatch = activity.lifecycleScope.launch {
                    readyHistory.collect { value ->
                        if (value == null || arrivalKids != AppContext.kidsProfile) return@collect
                        arrivals.history(value)
                        updateUnread()
                        val current = historyIdentity(value)
                        if (current != prior) {
                            prior = current
                            if (!pickerPending && grant() != null) snapshot.invalidate()
                        }
                    }
                }
                if (panelVisible) maybeAsk()
            }
            override fun onPause(owner: LifecycleOwner) {
                foreground = false
                historyWatch?.cancel()
                historyWatch = null
                snapshot.pause()
            }
            override fun onDestroy(owner: LifecycleOwner) {
                foreground = false
                historyWatch?.cancel()
                historyWatch = null
                snapshot.pause()
            }
        })
    }

    private fun historyIdentity(items: List<DownloadItem>) =
        items.map { Triple(it.id, it.filename, it.filepath) }.toSet()

    private fun grant(): Uri? = if (AppContext.kidsProfile || Build.VERSION.SDK_INT < 21) null else
        activity.contentResolver.persistedUriPermissions.firstOrNull { it.isReadPermission && validTree(it.uri) }?.uri

    // Merely opening/closing Downloads does not query or dispose the foreground cursor.
    fun shown(value: Boolean) {
        if (value && !panelVisible) arrivals.opened()
        if (!value) arrivals.closed()
        panelVisible = value
        updateUnread()
        if (value) maybeAsk()
    }

    fun rendered(items: List<DownloadItem>) {
        if (panelVisible) {
            arrivals.rendered(items)
            updateUnread()
        }
    }

    private fun maybeAsk(explicit: Boolean = false): Boolean {
        if (!foreground || !panelVisible || AppContext.kidsProfile || Build.VERSION.SDK_INT < 21 ||
            pickerPending || grant() != null || (asked && !explicit)) return false
        asked = true
        pickerPending = true
        snapshot.awaitPermission()
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT_TREE)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION)
        if (Build.VERSION.SDK_INT >= 26) intent.putExtra(DocumentsContract.EXTRA_INITIAL_URI, DocumentsContract.buildDocumentUri(AUTHORITY, FOLDER))
        message("Choose Downloads/TV Bridge to show files received outside the browser.")
        try { picker.launch(intent) }
        catch (_: android.content.ActivityNotFoundException) {
            pickerPending = false
            snapshot.noPermission()
            message("No system folder picker is available.")
        }
        return true
    }

    fun refresh(explicit: Boolean = false) {
        if (!foreground || pickerPending) return
        if (!maybeAsk(explicit)) snapshot.refresh()
    }

    private suspend fun readForeground(changed: () -> Unit): FolderRead {
        val tree = grant() ?: return FolderRead(emptyList(), hasFolder = false)
        val currentHistory = history.value
        val resolver = activity.contentResolver
        val columns = arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID, DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE, DocumentsContract.Document.COLUMN_SIZE, DocumentsContract.Document.COLUMN_LAST_MODIFIED)
        val ids = HashSet<Long>()
        val items = ArrayList<DownloadItem>()
        val child = DocumentsContract.buildChildDocumentsUriUsingTree(tree, FOLDER)
        // Android's FileSystemProvider watches the folder while DirectoryCursor is open.
        // Register on that cursor rather than a raw filesystem path (not accessible under SAF).
        val cursor = resolver.query(child, columns, null, null, null) ?: error("Folder unavailable")
        val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) = changed()
        }
        var handedOff = false
        var observing = false
        try {
            observing = runCatching { cursor.registerContentObserver(observer) }.isSuccess
            if (!observing) Log.w("TVBridgeFolder", "Scoped folder observer unavailable; resume and manual refresh still work")
            while (cursor.moveToNext()) {
                coroutineContext.ensureActive()
                val id = cursor.getString(0) ?: continue
                val name = cursor.getString(1) ?: continue
                val mime = cursor.getString(2) ?: "application/octet-stream"
                if (mime == DocumentsContract.Document.MIME_TYPE_DIR || !validName(name) || id != "$FOLDER/$name") continue
                if (name.startsWith(".") || name.endsWith(".part", true) || name.endsWith(".tmp", true)) continue
                val uri = DocumentsContract.buildDocumentUriUsingTree(tree, id)
                val size = cursor.getLong(3).coerceAtLeast(0)
                var rowId = -(UUID.nameUUIDFromBytes(uri.toString().toByteArray(Charsets.UTF_8)).mostSignificantBits and Long.MAX_VALUE).coerceAtLeast(1)
                while (!ids.add(rowId)) rowId = if (rowId == Long.MIN_VALUE) -1 else rowId - 1
                if (currentHistory.any { sameFile(it, name, uri) }) continue
                items += DownloadItem(rowId, cursor.getLong(4), name, uri.toString(), SendRules.sentFileUrl("TV Bridge folder"),
                    size, size, Download.Status.DONE, mime)
                if (items.size >= 2000) break
            }
            if (!observing) return FolderRead(items, physicalIds = ids)
            handedOff = true
            return FolderRead(items, physicalIds = ids) {
                try { cursor.unregisterContentObserver(observer) } finally { cursor.close() }
            }
        } finally {
            if (!handedOff) {
                try { if (observing) runCatching { cursor.unregisterContentObserver(observer) } } finally { cursor.close() }
            }
        }
    }

    /** Name alone is insufficient: prove a history row refers to this exact directory and child. */
    private fun sameFile(item: DownloadItem, name: String, uri: Uri): Boolean {
        if (item.filename != name || item.filepath.isEmpty()) return false
        if (item.filepath == uri.toString()) return true
        if (item.filepath == "/storage/emulated/0/Download/TV Bridge/$name" || item.filepath == "/sdcard/Download/TV Bridge/$name") return true
        val other = Uri.parse(item.filepath)
        if (other.authority == AUTHORITY) return runCatching { DocumentsContract.getDocumentId(other) == "$FOLDER/$name" }.getOrDefault(false)
        if (Build.VERSION.SDK_INT < 29 || other.authority != MediaStore.AUTHORITY) return false
        return runCatching {
            activity.contentResolver.query(other, arrayOf(MediaStore.MediaColumns.RELATIVE_PATH, MediaStore.MediaColumns.DISPLAY_NAME),
                null, null, null)?.use { it.moveToFirst() && it.getString(0)?.trimEnd('/') == "Download/TV Bridge" && it.getString(1) == name } == true
        }.getOrDefault(false)
    }

    private fun message(value: String) = Toast.makeText(activity, value, Toast.LENGTH_LONG).show()

    companion object {
        private const val AUTHORITY = "com.android.externalstorage.documents"
        private const val FOLDER = "primary:Download/TV Bridge"
        fun validTree(uri: Uri): Boolean = uri.scheme == "content" && uri.authority == AUTHORITY &&
            uri.pathSegments.firstOrNull() == "tree" && runCatching { DocumentsContract.getTreeDocumentId(uri) == FOLDER }.getOrDefault(false)
        fun validName(name: String) = name.isNotEmpty() && name != "." && name != ".." && name.none { it == '/' || it == '\\' || it.isISOControl() }
        fun external(item: DownloadItem): Boolean = item.id < 0
        fun mergedRows(history: Flow<List<DownloadItem>>, external: Flow<List<DownloadItem>?>): Flow<List<DownloadItem>> =
            combineTransform(history, external) { current, snapshot ->
                if (snapshot != null) emit(merge(current, snapshot))
            }

        fun merge(history: List<DownloadItem>, external: List<DownloadItem>): List<DownloadItem> {
            val merged = history + external.filterNot { row -> history.any { it.filepath == row.filepath } }
                .distinctBy { it.filepath }
            // The navigator preserves this order before taking the first five rows.
            // Keep existing active download order, then interleave finished local
            // documents by their actual modified time with browser history.
            return merged.filter { it.isActive } + merged.filterNot { it.isActive }.sortedByDescending { it.time }
        }
    }
}
