package com.phlox.tvwebbrowser.browser.adblock

import android.util.Log
import com.phlox.tvwebbrowser.Config
import com.phlox.tvwebbrowser.adblock.psl.PublicSuffixList
import com.phlox.tvwebbrowser.activity.main.BridgeEngineSelection
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File
import java.io.IOException
import java.util.Locale

/** Shared Rust-only active engine. List updates and configuration use one lock. */
class AdBlockService(
    private val dir: File,
    private val scope: CoroutineScope,
    private val config: Config,
    @Suppress("UNUSED_PARAMETER") loadPsl: () -> PublicSuffixList,
    private val fetcher: ListFetcher = HttpListFetcher(),
    private val now: () -> Long = System::currentTimeMillis,
    language: String = Locale.getDefault().language,
) {
    data class ListState(
        val id: String, val title: String, val enabled: Boolean,
        val filters: Int, val skipped: Int, val lastUpdate: Long, val failed: Boolean,
        val sourceLines: Int? = null,
    )
    data class Status(
        val loaded: Boolean = false, val updating: Boolean = false,
        val lists: List<ListState> = emptyList(), val customUrl: String = "",
        val filters: Int = 0, val skipped: Int = 0, val lastUpdate: Long = 0,
        val ready: Boolean = false, val error: String? = null,
        val activeLists: Set<String> = emptySet(), val generation: Long = 0,
        val customSources: List<BridgeCustomFilterSource> = emptyList(),
    ) {
        /** Local UI, derived from the accepted snapshot; no network or extra filtering work. */
        fun customListDisplay(id: String = FilterListCatalog.CUSTOM): Pair<String, String>? {
            val address = customSources.firstOrNull { it.id == id }?.url
                ?: customUrl.takeIf { id == FilterListCatalog.CUSTOM && it.isNotBlank() } ?: return null
            val host = runCatching { java.net.URI(address).host }.getOrNull()
            val title = if (host.isNullOrBlank()) "Własna lista" else "Własna lista — $host"
            val list = lists.firstOrNull { it.id == id }
            val active = ready && id in activeLists
            val detail = when {
                list?.enabled == false && !active -> "Wyłączona"
                updating -> if (active) "Aktywna · aktualizowanie" else "Aktualizowanie"
                active && list?.failed == true -> "Aktywna (poprzednia wersja) · błąd aktualizacji"
                active -> "Aktywna"
                list?.failed == true -> "Błąd aktualizacji · nieaktywna"
                else -> "Nieaktywna · oczekuje na wczytanie"
            }
            val count = list?.sourceLines?.takeIf { active }
            return title to if (count != null) "$detail · pozycje listy: $count" else detail
        }
    }
    // JVM service tests exercise the actual source/transaction layer without loading an Android JNI binary.
    // Production always delegates to the single real Rust engine.
    internal interface SnapshotBackend {
        val ready: Boolean
        val lastError: String?
        fun clear(): Boolean
        fun installSnapshot(root: File, manifest: org.json.JSONObject): Boolean
        fun sourceLineCount(id: String): Int? = null
    }
    private var backend: SnapshotBackend = object : SnapshotBackend {
        override val ready get() = BridgeRustNative.ready
        override val lastError get() = BridgeRustNative.lastError
        override fun clear() = BridgeRustNative.clear()
        override fun installSnapshot(root: File, manifest: org.json.JSONObject) =
            BridgeRustNative.installSnapshot(root, manifest)
        override fun sourceLineCount(id: String): Int? {
            val rows = BridgeRustNative.snapshotStatus?.optJSONArray("lists") ?: return null
            for (index in 0 until rows.length()) {
                val row = rows.optJSONObject(index) ?: continue
                if (row.optString("id") == id && row.has("resolved_lines"))
                    return row.optInt("resolved_lines", -1).takeIf { it >= 0 }
            }
            return null
        }
    }
    internal constructor(dir: File, scope: CoroutineScope, config: Config,
        loadPsl: () -> PublicSuffixList, fetcher: ListFetcher, now: () -> Long,
        language: String, snapshotBackend: SnapshotBackend
    ) : this(dir, scope, config, loadPsl, fetcher, now, language) {
        backend = snapshotBackend
    }
    /** Compatibility readiness token; never constructs the old FilterEngine. */
    data class Ready(val generation: Long)
    @Volatile var engine: Ready? = null
        private set
    private var generation = 0L
    private var activeLists = emptySet<String>()
    private var acceptedSources = emptyList<FilterListInfo>()
    private var lastError: String? = null
    private val statusFlow = MutableStateFlow(Status())
    val status: StateFlow<Status> = statusFlow.asStateFlow()
    private val store = FilterListsStore(File(dir, LISTS_FILE),language)
    private val assets = BridgeRustAssets(dir,fetcher)
    private val lock = Mutex()
    private val loaded = CompletableDeferred<Unit>()
    @Volatile private var started = false
    private var updating = false
    private val updates = ListUpdates()

    @Synchronized fun start(scheduleUpdates: Boolean) {
        if (started) return
        started = true
        scope.launch(Dispatchers.IO) {
            initialize()
            if (!scheduleUpdates) return@launch
            val missing = lock.withLock { store.enabledSources().any { assets.current(it) == null } }
            if (!missing) delay(30_000L)
            while (isActive) {
                update(false)
                delay(6 * ListUpdates.HOUR_MS)
            }
        }
    }
    suspend fun initialize() {
        lock.withLock {
            try {
                // Preserve upstream's narrowly scoped removal of obsolete native-library state.
                dir.parentFile?.let { File(it, OLD_ENGINE_FILE).delete() }
                val prefs = config.prefs
                if (prefs.contains(OLD_LIST_URL_KEY) || prefs.contains(OLD_LAST_UPDATE_KEY)) {
                    prefs.edit().remove(OLD_LIST_URL_KEY).remove(OLD_LAST_UPDATE_KEY).apply()
                }
                store.load()
                store.migrateRustProfile()
                assets.begin()
                for (source in store.enabledSources()) {
                    if (assets.importLegacy(source)) {
                        store.meta(source.id).failures = 0
                    }
                }
                if (!activate()) assets.rollback()
            } finally {
                // Publish the snapshot before releasing the waiting restored tabs.
                try { publish() } finally { loaded.complete(Unit) }
            }
        }
    }
    suspend fun awaitLoaded(timeoutMs: Long) {
        if (started) withTimeoutOrNull(timeoutMs) { loaded.await() }
    }
    suspend fun update(force: Boolean, expectedGeneration: Long? = null): Boolean = withContext(Dispatchers.IO) {
        lock.withLock {
            if (expectedGeneration != null && generation != expectedGeneration) return@withLock false
            updateLocked(force)
        }
    }
    fun setListEnabled(id: String, enabled: Boolean): Job = launchLocked {
        if (BridgeCustomFilterPolicy.isCustom(id)) {
            val before = store.allCustomSources()
            val row = before.firstOrNull { it.id == id } ?: return@launchLocked
            if (row.enabled == enabled) return@launchLocked
            val requested = before.map { if (it.id == id) it.copy(enabled = enabled) else it }
            store.replaceCustomSources(requested)
            if (!updateLocked(false, if (enabled) id else "", configurationChange = true)) {
                store.replaceCustomSources(before)
                store.save(); publish()
            } else store.save()
            return@launchLocked
        }
        if (FilterListCatalog.find(id) == null) return@launchLocked
        val before = store.enabled.toSet()
        if (!(if (enabled) store.enabled.add(id) else store.enabled.remove(id))) return@launchLocked
        if (!updateLocked(false, if (enabled) id else "", configurationChange = true)) {
            store.enabled.clear(); store.enabled.addAll(before); store.save(); publish()
        } else store.save()
    }
    fun setRegionalList(id: String?): Job = launchLocked {
        val regional = FilterListCatalog.regional.map { it.id }.toSet()
        if (id != null && id !in regional) return@launchLocked
        val before = store.enabled.toSet()
        store.enabled.removeAll(regional)
        if (id != null) store.enabled.add(id)
        if (before == store.enabled) return@launchLocked
        if (!updateLocked(false,id ?: "",configurationChange = true)) {
            store.enabled.clear(); store.enabled.addAll(before); store.save(); publish()
        } else store.save()
    }
    fun setCustomUrl(url: String): Job = launchLocked {
        val trimmed = url.trim()
        if (trimmed == store.customUrl || (trimmed.isNotEmpty() && !validCustomUrl(trimmed))) return@launchLocked
        val previous = store.customUrl
        val previousEnabled = store.customEnabled
        store.customUrl = trimmed
        store.customEnabled = true
        if (!updateLocked(true,if (trimmed.isEmpty()) "" else FilterListCatalog.CUSTOM,configurationChange = true)) {
            store.customUrl = previous; store.customEnabled = previousEnabled; store.save(); publish()
        } else store.save()
    }
    // Remote list operations are bounded to one in-flight request. Their receipt
    // is distinct from the actual result; status exposes the latter by operation ID.
    data class ListOperation(val id: String, val state: String, val listId: String?,
        val mode: String, val generation: Long, val error: String? = null)
    @Volatile private var operation: ListOperation? = null
    fun listOperation(): ListOperation? = operation

    @Synchronized fun requestListOperation(expectedGeneration: Long, mode: String,
                                            id: String?, enabled: Boolean?): String {
        require(status.value.loaded && !status.value.updating) { "lists_busy" }
        require(expectedGeneration == status.value.generation) { "generation_changed" }
        require(operation?.state !in setOf("queued","running")) { "operation_active" }
        require(mode in setOf("configure","update"))
        if (mode == "configure") {
            require(id != null && enabled != null && FilterListCatalog.find(id) != null) { "invalid_list" }
        } else {
            require(enabled == null && (id == null || status.value.lists.any { it.id == id && it.enabled })) { "invalid_list" }
        }
        val operationId = java.util.UUID.randomUUID().toString()
        operation = ListOperation(operationId,"queued",id,mode,expectedGeneration)
        scope.launch(Dispatchers.IO) {
            try {
                loaded.await()
                lock.withLock {
                    if (generation != expectedGeneration) {
                        operation = ListOperation(operationId,"rejected",id,mode,generation,"generation_changed")
                        return@withLock
                    }
                    if (com.phlox.tvwebbrowser.AppContext.kidsProfile ||
                        com.phlox.tvwebbrowser.AppContext.provideConfig().incognitoMode) {
                        operation = ListOperation(operationId,"rejected",id,mode,generation,"profile_changed")
                        return@withLock
                    }
                    operation = ListOperation(operationId,"running",id,mode,generation)
                    val ok = if(mode=="configure") {
                        val before = store.enabled.toSet()
                        val changed = if(enabled==true) store.enabled.add(requireNotNull(id))
                                      else store.enabled.remove(requireNotNull(id))
                        if(!changed && (enabled!=true || id in activeLists)) true else {
                            var accepted = false
                            try {
                                accepted = updateLocked(!changed,if(enabled==true) id else "",configurationChange=true)
                                accepted
                            } finally {
                                if(!accepted) {
                                    store.enabled.clear();store.enabled.addAll(before)
                                    assets.rollback()
                                }
                                store.save()
                                publish()
                            }
                        }
                    } else {
                        if(id!=null && store.enabledSources().none { it.id==id }) false
                        else updateLocked(true,id)
                    }
                    operation = ListOperation(operationId,if(ok)"completed" else "failed",id,mode,generation,
                        if(ok)null else lastError ?: "list_operation_failed")
                }
            } catch (e: CancellationException) {
                operation = ListOperation(operationId,"interrupted",id,mode,status.value.generation,"cancelled")
                throw e
            } catch (_: Exception) {
                operation = ListOperation(operationId,"failed",id,mode,status.value.generation,"list_operation_failed")
            }
        }
        return operationId
    }

    // Native filter command is isolated from the existing normal UI/transport.
    // Submit once and report the eventual transaction through the same operation status.
    @Synchronized internal fun requestNativeFilterChange(expectedGeneration: Long,
            targetId: String?, url: String, enabled: Boolean): Pair<String,String> {
        val current = status.value
        require(current.loaded && !current.updating) { "lists_busy" }
        require(current.generation == expectedGeneration) { "generation_changed" }
        require(operation?.state !in setOf("queued","running")) { "operation_active" }
        require(!com.phlox.tvwebbrowser.AppContext.kidsProfile &&
            !com.phlox.tvwebbrowser.AppContext.provideConfig().incognitoMode) { "profile_changed" }
        val plan = requireNotNull(BridgeNativeFilterCommands.plan(current.customSources,
            FilterListCatalog.lists.map { it.url }.toSet(), targetId, url, enabled)) { "invalid_list" }
        val selected = current.lists.filter { it.enabled && FilterListCatalog.find(it.id) != null }.map { it.id }.toSet()
        val operationId = java.util.UUID.randomUUID().toString()
        val mode = "native_upsert"
        operation = ListOperation(operationId,"queued",plan.listId,mode,expectedGeneration)
        scope.launch(Dispatchers.IO) {
            try {
                operation = ListOperation(operationId,"running",plan.listId,mode,status.value.generation)
                val ok = applyMultiListSelection(selected,expectedGeneration,plan.subscriptions,remote = true)
                operation = ListOperation(operationId,if(ok)"completed" else "failed",plan.listId,
                    mode,status.value.generation,if(ok)null else "native_list_not_applied")
            } catch (e: CancellationException) {
                operation = ListOperation(operationId,"interrupted",plan.listId,mode,status.value.generation,"cancelled")
                throw e
            } catch (_: Exception) {
                operation = ListOperation(operationId,"failed",plan.listId,mode,status.value.generation,"list_operation_failed")
            }
        }
        return operationId to plan.listId
    }

    private fun launchLocked(block: suspend () -> Unit): Job = scope.launch(Dispatchers.IO) {
        loaded.await(); lock.withLock { block() }
    }

    private fun updateLocked(force: Boolean, only: String? = null, configurationChange: Boolean = false, forgetIds: Set<String> = emptySet()): Boolean {
        updating = true; publish()
        assets.begin()
        forgetIds.forEach(assets::forget)
        val successes = linkedMapOf<String,ListFetcher.Result>()
        var ok = true
        try {
            for (source in store.enabledSources()) {
                if (only != null && source.id != only) continue
                val meta = store.meta(source.id)
                val exists = assets.current(source) != null
                if (!force && !(configurationChange && !exists) && !updates.isDue(meta,exists,now())) continue
                try {
                    successes[source.id] = assets.refresh(source,meta)
                } catch (e: Exception) {
                    meta.failures++; meta.lastAttempt = now()
                    lastError = "source_update_failed"
                    ok = false
                    Log.w(TAG,"Source update failed: " + source.id + " (" + e.javaClass.simpleName + ")")
                }
            }
            if (configurationChange && !ok) {
                assets.rollback()
                return false
            }
            val changed = configurationChange || engine == null ||
                successes.values.any { it is ListFetcher.Result.Downloaded }
            if (changed && !activate(requireAll = configurationChange)) {
                assets.rollback()
                for (id in successes.keys) {
                    val meta = store.meta(id); meta.failures++; meta.lastAttempt = now()
                }
                return false
            }
            for ((id,result) in successes) {
                val meta = store.meta(id)
                if (result is ListFetcher.Result.Downloaded) {
                    meta.etag = result.etag; meta.lastModified = result.lastModified
                }
                meta.lastSuccess = now(); meta.failures = 0
            }
            return ok
        } finally {
            if (!configurationChange) store.save()
            updating = false; publish()
        }
    }

    private fun activate(requireAll: Boolean = false): Boolean {
        val sources = store.enabledSources()
        val chromium = BridgeEngineSelection.active == BridgeEngineSelection.CHROMIUM
        val manifest = assets.manifest(sources,chromium)
        val rows = manifest.getJSONArray("lists")
        // A failed new source is visible as unavailable, not as a compiled rule count.
        val selected = (0 until rows.length()).map { rows.getJSONObject(it).getString("id") }.toSet()
        if ((rows.length() == 0 && sources.isNotEmpty()) || (requireAll && selected.size != sources.size)) {
            lastError = "no_ready_sources"; return false
        }
        val previous = engine
        val installed = if (rows.length() == 0) backend.clear()
            else backend.installSnapshot(dir,manifest)
        if (!installed) {
            lastError = backend.lastError ?: "native_install_failed"; return false
        }
        try {
            assets.commit()
        } catch (e: IOException) {
            // Reinstall accepted source index; do not pretend a failed disk commit succeeded.
            assets.rollback()
            val old = assets.manifest(acceptedSources,chromium)
            val restored = if (previous != null && old.getJSONArray("lists").length() > 0)
                backend.installSnapshot(dir,old) else backend.clear()
            engine = if (restored && backend.ready) previous else null
            if (engine == null) { backend.clear(); activeLists = emptySet() }
            lastError = "source_commit_failed"; return false
        }
        generation++
        activeLists = selected
        acceptedSources = sources.filter { it.id in selected }
        engine = if (backend.ready) Ready(generation) else null
        lastError = if (selected.size == sources.size) null else "some_sources_unavailable"
        return true
    }

    private fun publish() {
        val enabled = store.enabledSources()
        val lists = FilterListCatalog.lists.map { info ->
            val m = store.meta(info.id)
            ListState(info.id,info.title,info.id in store.enabled,0,0,m.lastSuccess,m.failures>0)
        }.toMutableList()
        val custom = store.allCustomSources()
        for (entry in custom) {
            val m = store.meta(entry.id)
            lists += ListState(entry.id,entry.url,entry.enabled,0,0,m.lastSuccess,m.failures>0,
                if (engine != null && entry.id in activeLists) backend.sourceLineCount(entry.id) else null)
        }
        statusFlow.value = Status(loaded.isCompleted,updating,lists,store.customUrl,
            lastUpdate=enabled.maxOfOrNull { store.meta(it.id).lastSuccess } ?: 0,
            ready=engine != null,error=lastError,activeLists=activeLists,generation=generation,customSources=custom)
    }
    // One snapshot rebuild for an entire list selection, not one per checkbox.
    // Preserve custom URL and module policy; local dialog may explicitly toggle the custom list.
    suspend fun applyListSelection(ids: Set<String>, expectedGeneration: Long? = null, customEnabled: Boolean? = null, customUrl: String? = null): Boolean =
        withContext(Dispatchers.IO) {
            loaded.await()
            lock.withLock {
                if (expectedGeneration != null && generation != expectedGeneration) return@withLock false
                if (ids.any { FilterListCatalog.find(it) == null }) return@withLock false
                val before = store.enabled.toSet()
                val beforeCustom = store.customEnabled
                val beforeUrl = store.customUrl
                val requestedUrl = customUrl?.trim() ?: beforeUrl
                if (requestedUrl.isNotEmpty() && !validCustomUrl(requestedUrl)) return@withLock false
                val requestedCustom = if (requestedUrl.isEmpty()) true else customEnabled ?: beforeCustom
                if (ids == before && requestedCustom == beforeCustom && requestedUrl == beforeUrl &&
                    store.enabledSources().all { it.id in activeLists }) return@withLock true
                store.customUrl = requestedUrl
                store.customEnabled = requestedCustom
                store.enabled.clear()
                store.enabled.addAll(ids)
                var accepted = false
                try {
                    // Only missing or due sources need downloading. Existing assets remain reusable.
                    accepted = updateLocked(false, configurationChange = true)
                    accepted
                } finally {
                    if (!accepted) {
                        store.enabled.clear()
                        store.enabled.addAll(before)
                        store.customEnabled = beforeCustom
                        store.customUrl = beforeUrl
                        assets.rollback()
                    }
                    store.save()
                    publish()
                }
            }
        }

    /** One transaction for all catalog and independently controlled custom sources. */
    suspend fun applyMultiListSelection(ids: Set<String>, expectedGeneration: Long?,
                                       custom: List<BridgeCustomFilterSource>, remote: Boolean = false): Boolean =
        withContext(Dispatchers.IO) {
            loaded.await()
            lock.withLock {
                if (expectedGeneration != null && generation != expectedGeneration) return@withLock false
                if (remote && (com.phlox.tvwebbrowser.AppContext.kidsProfile ||
                    com.phlox.tvwebbrowser.AppContext.provideConfig().incognitoMode)) return@withLock false
                if (ids.any { FilterListCatalog.find(it) == null }) return@withLock false
                val before = store.enabled.toSet()
                val beforeCustom = store.allCustomSources()
                if (!BridgeCustomFilterPolicy.validate(custom,beforeCustom,FilterListCatalog.lists.map { it.url }.toSet())) return@withLock false
                if (ids == before && custom == beforeCustom && store.enabledSources().all { it.id in activeLists }) return@withLock true
                val removed = beforeCustom.filter { old -> custom.none { it.id == old.id } }.map { it.id }.toSet()
                val obsolete = beforeCustom.filter { old -> custom.any { it.id == old.id && it.url != old.url && !it.enabled } }.map { it.id }.toSet()
                store.enabled.clear(); store.enabled.addAll(ids)
                store.replaceCustomSources(custom)
                var accepted = false
                try {
                    accepted = updateLocked(false,configurationChange = true,forgetIds = removed + obsolete)
                    accepted
                } finally {
                    if (!accepted) {
                        store.enabled.clear(); store.enabled.addAll(before)
                        store.replaceCustomSources(beforeCustom)
                        assets.rollback()
                    } else {
                        (removed + obsolete).forEach(store::forget)
                    }
                    store.save()
                    publish()
                }
            }
        }

    companion object {
        fun validCustomUrl(url: String): Boolean = runCatching {
            val uri = java.net.URI(url)
            uri.scheme == "https" && !uri.host.isNullOrBlank() && uri.userInfo == null
        }.getOrDefault(false)
        private const val TAG = "BridgeRustAdBlock"
        const val LISTS_FILE = "lists.json"
        const val ENGINE_FILE = "rust-engine-v1.bin"
        const val LISTS_DIR = "lists"
        const val OLD_ENGINE_FILE = "adblock_ser.dat"
        const val OLD_LIST_URL_KEY = "adblock_list_url"
        const val OLD_LAST_UPDATE_KEY = "adblock_last_update"
    }
}
