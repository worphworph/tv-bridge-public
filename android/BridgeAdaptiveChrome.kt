package com.phlox.tvwebbrowser.activity.main

import android.content.SharedPreferences
import android.graphics.Bitmap
import android.os.Build
import android.util.Log
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.lifecycleScope
import com.phlox.tvwebbrowser.AppContext
import com.phlox.tvwebbrowser.BridgeGeneratedPreview
import com.phlox.tvwebbrowser.browser.BrowserController
import com.phlox.tvwebbrowser.browser.CurrentTabState
import com.phlox.tvwebbrowser.model.BrowserTab
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject

/**
 * Only a committed active document can request a sample. This mirrors the
 * active-tab theme provider lifecycle, rather than treating UI renders as
 * requests to recolour the browser.
 */
internal class BridgeAdaptiveChrome(
    private val activity: AppCompatActivity,
    private val controller: BrowserController,
    private val prefs: SharedPreferences,
    private val applyPalette: (BridgeAdaptivePalette?) -> Unit,
) : DefaultLifecycleObserver, SharedPreferences.OnSharedPreferenceChangeListener {
    companion object {
        const val PREF_KEY = "bridge_adaptive_chrome_enabled_v1"
        private const val TAG = "TVBridgeAdaptive"
        private const val SETTLE_MS = 120L
        private const val RETRY_MS = 350L
        fun enabled(prefs: SharedPreferences) = Build.VERSION.SDK_INT >= 30 &&
            prefs.getBoolean(PREF_KEY, false)
    }

    private data class Sample(val rgb: Int?, val source: String, val status: String)
    private val pages = BridgeAdaptivePageState<BrowserTab>()
    private val presentation = BridgeAdaptivePresentation<BrowserTab>()
    private var visible = false
    private var active = false
    private var activeTab: BrowserTab? = null
    private var activeEpoch = Long.MIN_VALUE
    private var sampleJob: Job? = null
    private val paletteGate = BridgeAdaptivePaletteGate<BridgeAdaptivePalette>(
        { BridgeAdaptivePalette.fromRgb(it) }, applyPalette)

    override fun onStart(owner: LifecycleOwner) {
        visible = true
        syncPreference()
    }

    override fun onStop(owner: LifecycleOwner) {
        visible = false
        cancelRead()
        pages.pause()
        presentation.clear()
        activeTab = null
        activeEpoch = Long.MIN_VALUE
    }

    override fun onDestroy(owner: LifecycleOwner) {
        prefs.unregisterOnSharedPreferenceChangeListener(this)
        cancelRead()
        pages.clear()
        presentation.reset()
        activeTab = null
        // Owner views are leaving; no last global repaint of the old activity.
    }

    override fun onSharedPreferenceChanged(sharedPreferences: SharedPreferences, key: String?) {
        if (key == PREF_KEY) syncPreference()
    }

    private fun cancelRead() {
        sampleJob?.cancel()
        sampleJob = null
    }

    private fun syncPreference() {
        active = enabled(prefs) && !AppContext.kidsProfile
        if (!active) {
            cancelRead()
            pages.clear()
            activeTab = null
            activeEpoch = Long.MIN_VALUE
            applyResult(presentation.reset())
        } else if (visible) {
            activeTab = null
            activeEpoch = Long.MIN_VALUE
            // Reconcile after a background stop before beginning any new read.
            applyResult(presentation.clear())
            onState(controller.currentTabState.value)
        }
    }

    fun onState(state: CurrentTabState) {
        if (!visible || !active) return
        val selected = controller.currentTab.value
        // Flow may briefly deliver an older tab's state during a switch.
        // Never interpret it as a missing active tab and repaint to manual.
        if (selected != null && (!state.hasTab || System.identityHashCode(selected) != state.tabIdentity)) return
        val tab = selected?.takeUnless { it.incognito }
        val epoch = committedEpoch(tab)
        // Progress/title/cursor/focus/counter state with identical document
        // identity is free: no cache pruning, job, Palette, logging or view bind.
        if (activeTab === tab && activeEpoch == epoch) return
        val switchedTab = activeTab !== tab
        activeTab = tab
        activeEpoch = epoch
        cancelRead()
        if (tab == null) {
            pages.select(null,-1L)
            applyResult(presentation.active(BridgeAdaptivePageState.Result(null, "manual")))
            return
        }
        when (val decision = pages.select(tab, epoch)) {
            BridgeAdaptivePageState.Decision.None -> {
                if (switchedTab) applyResult(presentation.active(cachedSnapshot(tab, tab.thumbnail) ?: BridgeAdaptivePageState.Result(null,"manual")))
            }
            is BridgeAdaptivePageState.Decision.Use -> applyResult(presentation.active(decision.result))
            is BridgeAdaptivePageState.Decision.Read -> {
                val snapshot = cachedSnapshot(tab, tab.thumbnail)
                if (snapshot != null) applyResult(presentation.active(snapshot))
                else if (switchedTab) applyResult(presentation.active(BridgeAdaptivePageState.Result(null,"manual")))
                read(decision.ticket, tab.pageUrl ?: tab.url)
            }
        }
    }

    private fun committedEpoch(tab: BrowserTab?): Long =
        tab?.let { candidate ->
            candidate.bridgeAdaptiveCommittedEpoch.takeIf { it == candidate.bridgeAdaptiveDocumentEpoch }
        } ?: -1L

    private fun cachedSnapshot(tab: BrowserTab, bitmap: Bitmap?): BridgeAdaptivePageState.Result? {
        if (bitmap == null || bitmap.isRecycled || tab.incognito || tab !in controller.tabsStates) return null
        val exactLive = tab.matchesCurrentDocumentThumbnail(bitmap)
        val epoch = committedEpoch(tab)
        val memory = if (exactLive) pages.cached(tab, epoch) else null
        // Accessor validates persisted filename, source fingerprint and exact
        // displayed bitmap; it never reads disk or starts a sample here.
        return bridgePreviewSnapshotResult(exactLive, memory, tab.bridgeSnapshotAdaptiveRgb(bitmap))
    }

    private fun cachedCommitted(tab: BrowserTab): BridgeAdaptivePageState.Result? {
        if (tab.incognito || tab !in controller.tabsStates) return null
        val epoch = committedEpoch(tab)
        return pages.cached(tab, epoch) ?: cachedSnapshot(tab, tab.thumbnail)
    }

    /** A different preview was selected, but its disk image may not be ready.
     * Hold the current colour until exact matching pixels and RGB are published.
     * A private target always uses manual, never another document's palette. */
    fun awaitPreview(tab: BrowserTab) {
        if (!visible || !active) return
        if (tab.incognito || (tab.compatibleThumbnail() == null && tab.thumbnailHash == null))
            showMissingPreview(tab)
        else presentation.await(tab)
    }

    /** The highlighted tab has no image or trustworthy RGB. Never use the active tab's colour. */
    fun showMissingPreview(tab: BrowserTab) {
        if (!visible || !active || tab !in controller.tabsStates) return
        if (tab === controller.currentTab.value) clearPreview()
        else applyResult(presentation.missing(tab))
    }

    /** Called only when the matching thumbnail is shown, never on a raw focus event. */
    fun showPreview(tab: BrowserTab, thumbnail: Bitmap) {
        if (!visible || !active) return
        if (tab === controller.currentTab.value) {
            clearPreview()
            return
        }
        applyResult(presentation.show(tab, cachedSnapshot(tab, thumbnail)))
    }

    /** Ordinary thumbnail event; only the exact displayed bitmap may contribute. */
    fun refreshPreview(tab: BrowserTab, thumbnail: Bitmap) {
        if (!visible || !active || !presentation.isPreviewing(tab)) return
        applyResult(presentation.refresh(tab, cachedSnapshot(tab, thumbnail)))
    }

    /** Back (or commit) immediately restores the actual tab's last known palette. */
    fun clearPreview() {
        if (!visible || !active) return
        // changeTab updates currentTab before its async state publication.
        // On OK, promote the committed target's known result atomically,
        // avoiding a repaint to the old active tab between preview and page.
        val selected = controller.currentTab.value
        if (selected == null || selected.incognito) {
            presentation.active(BridgeAdaptivePageState.Result(null, "manual"))
        } else if (selected !== activeTab) {
            presentation.active(cachedCommitted(selected) ?: BridgeAdaptivePageState.Result(null,"manual"))
        }
        applyResult(presentation.clear())
    }

    private fun applyResult(result: BridgeAdaptivePageState.Result) =
        applyRgb(result.rgb, result.source)

    private fun stillCurrent(ticket: BridgeAdaptivePageState.Ticket<BrowserTab>): Boolean =
        visible && active && !AppContext.kidsProfile && pages.isCurrent(ticket) &&
            controller.currentTab.value === ticket.tab &&
            ticket.tab.bridgeAdaptiveCommittedEpoch == ticket.epoch &&
            ticket.tab.bridgeAdaptiveDocumentEpoch == ticket.epoch

    private fun read(ticket: BridgeAdaptivePageState.Ticket<BrowserTab>, url: String) {
        sampleJob = activity.lifecycleScope.launch {
            delay(SETTLE_MS)
            if (!stillCurrent(ticket)) return@launch
            val tab = ticket.tab
            val generated = BridgeGeneratedPreview.isUrl(url)
            // Preserve the exact saved Home palette policy. Other owned generated
            // pages use the same visible-surface heuristic as websites.
            val savedHome = generated && withContext(Dispatchers.Default) { BridgeGeneratedPreview.homeUrl(activity) == url }
            if (!stillCurrent(ticket)) return@launch
            if (savedHome) {
                val local = withContext(Dispatchers.Default) { BridgeGeneratedPreview.themeColor(url) }
                if (!stillCurrent(ticket)) return@launch
                finish(ticket, local, if (local != null) "generated" else "manual")
                return@launch
            }
            var document = readDocument(tab,url)
            // One retry only when document transport is not ready; never for
            // a valid neutral colour, absence of meta, or ordinary focus.
            if (document.rgb == null && document.status in setOf("not_ready","document_unavailable","document_busy","page_changed")) {
                delay(RETRY_MS)
                if (!stillCurrent(ticket)) return@launch
                document = readDocument(tab,url)
            }
            if (!stillCurrent(ticket)) return@launch
            // Unsupported providers may still honor explicit generated metadata,
            // never infer a stale or guessed colour from another page.
            if (generated && document.rgb == null && document.status != "no_color") {
                val local = withContext(Dispatchers.Default) { BridgeGeneratedPreview.themeColor(url) }
                if (!stillCurrent(ticket)) return@launch
                if (local != null) document = Sample(local,"generated","ok")
            }
            // A page's visible surface (or explicit metadata only when the
            // surface is unavailable) owns the chrome. Logos and favicons
            // are never a theme source, especially on neutral dark pages.
            finish(ticket, document.rgb, if (document.rgb != null) document.source else "manual")
        }
    }

    private fun finish(ticket: BridgeAdaptivePageState.Ticket<BrowserTab>, rgb: Int?, source: String) {
        if (!stillCurrent(ticket)) return
        val result = BridgeAdaptivePageState.Result(rgb,source)
        if (pages.finish(ticket,result)) {
            // Exact active sample only; core binds its RGB to the matching
            // snapshot (or queues association for the next valid capture).
            if (rgb != null) controller.bridgeRecordAdaptiveSample(ticket.tab, ticket.epoch, rgb, source)
            applyResult(presentation.active(result))
        }
    }

    private suspend fun readDocument(tab: BrowserTab, url: String): Sample {
        if ((!BridgeGeneratedPreview.isWebUrl(url) && !BridgeGeneratedPreview.isUrl(url)) || !tab.isWebEngineCreated)
            return Sample(null, "none", "unsupported_document")
        val result = try {
            tab.webEngine.bridgeDocument(JSONObject().put("action", "theme_color").put("expected_url", url))
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            return Sample(null, "none", "document_exception")
        }
        val rawSource = result.optString("source")
        val source = rawSource.takeIf { it in setOf("meta","header","body","root","background") } ?: "none"
        val known = setOf("not_ready","hidden","unavailable","no_color","document_unavailable",
            "document_busy","document_timeout","page_changed","unsupported_engine",
            "document_dispatch_failed","document_exception")
        val status = result.optString("status").takeIf { it in known }
            ?: result.optString("error").takeIf { it in known } ?: "unavailable"
        val rgb = (result.opt("rgb") as? Number)?.let { number ->
            number.toInt().takeIf { source != "none" && it in 0..0xFFFFFF &&
                it.toDouble() == number.toDouble() }
        }
        return Sample(rgb, source, if (rgb == null) status else "ok")
    }

    private fun applyRgb(rgb: Int?, source: String) {
        // Source changes with the same actual colour do not even derive a palette.
        if (!paletteGate.apply(rgb)) return
        val hex = rgb?.let { "#%06X".format(java.util.Locale.ROOT,it) } ?: "none"
        Log.d(TAG, "source=$source rgb=$hex action=applied")
    }

    init {
        applyPalette(null) // establish explicit consumers before dynamic view inflation
        prefs.registerOnSharedPreferenceChangeListener(this)
        activity.lifecycle.addObserver(this)
    }
}
