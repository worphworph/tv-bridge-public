package com.phlox.tvwebbrowser.browser.adblock

import com.phlox.tvwebbrowser.AppContext
import com.phlox.tvwebbrowser.adblock.psl.PublicSuffixList
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import java.io.File
import java.io.IOException

@RunWith(RobolectricTestRunner::class)
class AdBlockServiceTest {
    @get:Rule
    val temp = TemporaryFolder()

    /** A server of lists: the content of each url, or a failure */
    class FakeFetcher : ListFetcher {
        val lists = HashMap<String, String>()
        val failing = HashSet<String>()
        val fetched = ArrayList<String>()

        override fun fetch(url: String, etag: String?, lastModified: String?, destination: File): ListFetcher.Result {
            fetched += url
            if (url in failing) throw IOException("offline")
            val content = lists[url] ?: throw IOException("404")
            val tag = content.hashCode().toString()
            if (etag == tag) return ListFetcher.Result.NotModified
            destination.writeText(content)
            return ListFetcher.Result.Downloaded(tag, null)
        }
    }

    // This fake is a transaction probe, NOT a filter matcher or a native cache.
    // Real rule matching, corruption recovery and snapshot caching are covered by Rust tests.
    internal class SnapshotProbe : AdBlockService.SnapshotBackend {
        override var ready = false
            private set
        override var lastError: String? = null
            private set
        var reject = false
        var installs = 0
        var active = emptyMap<String, String>()
            private set
        override fun sourceLineCount(id: String): Int? = active[id]?.lineSequence()?.count { it.isNotBlank() }
        override fun clear(): Boolean {
            ready = false
            active = emptyMap()
            lastError = null
            return true
        }
        override fun installSnapshot(root: File, manifest: org.json.JSONObject): Boolean {
            if (reject) { lastError = "synthetic_install_failure"; return false }
            val rows = manifest.getJSONArray("lists")
            val next = linkedMapOf<String, String>()
            for (i in 0 until rows.length()) {
                val row = rows.getJSONObject(i)
                val assets = row.getJSONObject("assets")
                val entry = row.getString("root")
                next[row.getString("id")] = File(root, assets.getString(entry)).readText()
            }
            active = next
            installs++
            ready = true
            lastError = null
            return true
        }
    }

    private val easyList = FilterListCatalog.find(FilterListCatalog.EASYLIST)!!.url
    private val easyPrivacy = FilterListCatalog.find(FilterListCatalog.EASYPRIVACY)!!.url
    private val fetcher = FakeFetcher()
    private val probe = SnapshotProbe()
    private var time = 1_000_000_000_000L
    private lateinit var dir: File
    private lateinit var scope: CoroutineScope

    @Before
    fun setUp() {
        dir = File(temp.root, "adblock").apply { mkdirs() }
        scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        fetcher.lists[easyList] = "[Adblock Plus 2.0]\n! Title: EasyList\n! Expires: 4 days\n||ads.example.net^\n##.ad\n"
        fetcher.lists[easyPrivacy] = "! Title: EasyPrivacy\n||tracker.example.org^\$third-party\n"
        // Use an explicitly configured profile for update tests; test the real default migration separately.
        File(dir, AdBlockService.LISTS_FILE).writeText(org.json.JSONObject()
            .put("enabled", org.json.JSONArray(listOf(FilterListCatalog.EASYLIST,FilterListCatalog.EASYPRIVACY)))
            .put("rustProfile",1).put("lists",org.json.JSONObject()).toString())
    }
    @After fun tearDown() { scope.cancel() }
    private fun service(language: String = "en", backend: SnapshotProbe = probe) =
        AdBlockService(dir,scope,AppContext.provideConfig(), { error("Legacy PSL must not be loaded") },
            fetcher,{time},language,backend)
    private fun started(language: String = "en", backend: SnapshotProbe = probe) =
        service(language,backend).also { runBlocking { it.initialize() } }

    @Test fun explicitRefreshChecksGenerationAndDoesNotChangeSelection() = runBlocking {
        val s = started()
        assertTrue(s.update(false))
        val generation = s.status.value.generation
        val selected = s.status.value.lists.filter { it.enabled }.map { it.id }.toSet()
        fetcher.fetched.clear()
        assertFalse(s.update(force = true, expectedGeneration = generation - 1))
        assertTrue(fetcher.fetched.isEmpty())
        assertTrue(s.update(force = true, expectedGeneration = generation))
        assertTrue(easyList in fetcher.fetched)
        assertTrue(easyPrivacy in fetcher.fetched)
        assertEquals(selected, s.status.value.lists.filter { it.enabled }.map { it.id }.toSet())
    }

    @Test fun firstStartDownloadsAndPublishesConfiguredSources() = runBlocking {
        val s=started()
        assertNull(s.engine)
        assertTrue(s.update(false))
        assertEquals(setOf(easyList,easyPrivacy),fetcher.fetched.toSet())
        assertEquals(fetcher.lists[easyList],probe.active[FilterListCatalog.EASYLIST])
        assertEquals(fetcher.lists[easyPrivacy],probe.active[FilterListCatalog.EASYPRIVACY])
        assertTrue(File(dir,"rust-sources/accepted.json").isFile)
        assertTrue(s.status.value.ready)
        assertEquals(time,s.status.value.lastUpdate)
        assertFalse(s.status.value.updating)
    }
    @Test fun freshProfileMigratesDefaultsAndRetainsRegionalChoice() = runBlocking {
        val profile = File(dir, AdBlockService.LISTS_FILE)
        val expected = setOf("easylist", "easyprivacy", "ubo-filters", "ubo-privacy", "ubo-unbreak",
            "ubo-quick-fixes", "ubo-badware", "peter-lowe", "ubo-cookies", "ubo-annoyances",
            "easylist-cookies", "easylist-newsletters", "easylist-notifications", "easylist-social",
            "easylist-annoyances", "pol0-base", "easylistpolish")
        assertEquals(expected, FilterListCatalog.recommended())
        assertEquals(listOf("easylistpolish"), FilterListCatalog.regional.map { it.id })
        for (language in listOf("pl", "en", "ru")) {
            profile.delete()
            val enabled = started(language).status.value.lists.filter { it.enabled }.map { it.id }.toSet()
            assertEquals("fixed PL/EN profile for $language", expected, enabled)
        }
        // The migration removes unsupported regional IDs, but must not turn on
        // extra recommended lists or clear the user's retained choices/custom source.
        val custom = "https://my.example/list.txt"
        profile.writeText(org.json.JSONObject()
            .put("enabled", org.json.JSONArray(listOf("easylistpolish", "ruadlist", "peter-lowe")))
            .put("customUrl", custom).put("rustProfile", 1).put("lists", org.json.JSONObject()).toString())
        val status = started("en").status.value
        assertEquals(setOf("easylistpolish", "peter-lowe", FilterListCatalog.CUSTOM),
            status.lists.filter { it.enabled }.map { it.id }.toSet())
        assertEquals(custom, status.customUrl)
        assertFalse(status.lists.any { it.id == "ruadlist" })
    }
    @Test fun failedUpdateKeepsAcceptedSourcesAndListDate() = runBlocking {
        val s=started();assertTrue(s.update(false))
        val engine=s.engine;val before=probe.active;val date=s.status.value.lastUpdate
        time+=5*24*3600_000L;fetcher.failing+=easyList
        assertFalse(s.update(false))
        assertSame(engine,s.engine);assertEquals(before,probe.active)
        val list=s.status.value.lists.first { it.id==FilterListCatalog.EASYLIST }
        assertEquals(date,list.lastUpdate);assertTrue(list.failed)
    }
    @Test fun failedDownloadRetriesAfterBackoff() = runBlocking {
        fetcher.failing+=easyList
        val s=started();assertFalse(s.update(false));fetcher.fetched.clear()
        s.update(false);assertFalse(easyList in fetcher.fetched)
        time+=3600_000L;fetcher.failing.clear()
        assertTrue(s.update(false));assertTrue(easyList in fetcher.fetched)
        assertTrue(FilterListCatalog.EASYLIST in probe.active)
    }
    @Test fun listsAreNotDownloadedBeforeExpiry() = runBlocking {
        val s=started();assertTrue(s.update(false));fetcher.fetched.clear()
        time+=24*3600_000L;assertTrue(s.update(false));assertTrue(fetcher.fetched.isEmpty())
        time+=3*24*3600_000L;s.update(false);assertTrue(easyList in fetcher.fetched)
    }
    @Test fun unchangedListKeepsGeneration() = runBlocking {
        val s=started();assertTrue(s.update(false));val engine=s.engine
        val count=probe.installs;time+=1000
        assertTrue(s.update(true));assertSame(engine,s.engine)
        assertEquals(count,probe.installs);assertEquals(time,s.status.value.lastUpdate)
    }
    @Test fun restartReinstallsAcceptedSourceManifestWithoutNetwork() = runBlocking {
        assertTrue(started().update(false));val before=probe.active
        fetcher.fetched.clear();val other=SnapshotProbe();val s=started(backend=other)
        assertNotNull(s.engine);assertEquals(before,other.active);assertTrue(fetcher.fetched.isEmpty())
    }
    @Test fun failedNativeInstallRollsBackNewSourceBundle() = runBlocking {
        val s=started();assertTrue(s.update(false));val engine=s.engine;val before=probe.active
        val accepted=File(dir,"rust-sources/accepted.json").readText()
        fetcher.lists[easyList]="||changed.example.net^\n";probe.reject=true
        assertFalse(s.update(true));assertSame(engine,s.engine);assertEquals(before,probe.active)
        assertEquals(accepted,File(dir,"rust-sources/accepted.json").readText())
        probe.reject=false
        assertTrue(s.update(true))
        assertEquals(fetcher.lists[easyList],probe.active[FilterListCatalog.EASYLIST])
    }
    @Test fun changingEnabledListChangesActiveManifest() = runBlocking {
        val s=started();assertTrue(s.update(false))
        s.setListEnabled(FilterListCatalog.EASYPRIVACY,false).join()
        assertFalse(FilterListCatalog.EASYPRIVACY in probe.active)
        assertTrue(FilterListCatalog.EASYLIST in probe.active)
        s.setListEnabled(FilterListCatalog.EASYPRIVACY,true).join()
        assertTrue(FilterListCatalog.EASYPRIVACY in probe.active)
    }
    @Test fun usersOwnListCanBeAddedAndRemoved() = runBlocking {
        val s=started();assertTrue(s.update(false))
        val url="https://my.example/list.txt";fetcher.lists[url]="||mine.example.com^\n"
        s.setCustomUrl(" "+url+" ").join()
        assertEquals(fetcher.lists[url],probe.active[FilterListCatalog.CUSTOM])
        assertEquals(url,s.status.value.customUrl)
        assertEquals("Własna lista — my.example" to "Aktywna · pozycje listy: 1",s.status.value.customListDisplay())
        fetcher.failing += url
        assertFalse(s.update(true))
        assertEquals("Własna lista — my.example" to "Aktywna (poprzednia wersja) · błąd aktualizacji · pozycje listy: 1",
            s.status.value.customListDisplay())
        assertEquals(fetcher.lists[url],probe.active[FilterListCatalog.CUSTOM])
        fetcher.failing -= url
        s.setListEnabled(FilterListCatalog.CUSTOM, false).join()
        assertEquals(url,s.status.value.customUrl)
        assertEquals("Własna lista — my.example" to "Wyłączona",s.status.value.customListDisplay())
        assertFalse(FilterListCatalog.CUSTOM in probe.active)
        assertFalse(org.json.JSONObject(File(dir, AdBlockService.LISTS_FILE).readText()).optBoolean("customEnabled", true))
        val standard = s.status.value.lists.filter { it.enabled && it.id != FilterListCatalog.CUSTOM }.map { it.id }.toSet()
        assertTrue(s.applyListSelection(standard, s.status.value.generation, true, url))
        assertTrue(FilterListCatalog.CUSTOM in probe.active)
        val before = s.status.value.generation
        assertFalse(s.applyListSelection(standard, before, true, "https://unavailable.example/list.txt"))
        assertEquals(url,s.status.value.customUrl)
        assertTrue(FilterListCatalog.CUSTOM in probe.active)
        assertFalse(s.applyListSelection(standard, before, true, "http://my.example/list.txt"))
        s.setCustomUrl("").join();assertFalse(FilterListCatalog.CUSTOM in probe.active)
        assertNull(s.status.value.customListDisplay())
    }
    @Test fun multipleCustomListsMigrateToggleEditAndRemoveAtomically() = runBlocking {
        val s=started();assertTrue(s.update(false))
        val url1="https://my.example/first.txt";val url2="https://other.example/second.txt"
        fetcher.lists[url1]="||first.example^\n";fetcher.lists[url2]="||second.example^\n"
        s.setCustomUrl(url1).join()
        s.setListEnabled(FilterListCatalog.CUSTOM,false).join()
        val first=s.status.value.customSources.single()
        assertEquals(FilterListCatalog.CUSTOM,first.id);assertFalse(first.enabled)
        val second=BridgeCustomFilterSource("custom-aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa",url2,true)
        val standard=s.status.value.lists.filter { it.enabled && FilterListCatalog.find(it.id)!=null }.map{it.id}.toSet()
        assertTrue(s.applyMultiListSelection(standard,s.status.value.generation,listOf(first,second)))
        assertFalse(first.id in probe.active);assertTrue(second.id in probe.active)
        val persisted=org.json.JSONObject(File(dir,AdBlockService.LISTS_FILE).readText()).getJSONArray("customSources")
        assertEquals(2,persisted.length())
        val restored=FilterListsStore(File(dir,AdBlockService.LISTS_FILE),"en").apply { load() }
        assertEquals(listOf(first,second),restored.allCustomSources())
        val prior=probe.active.toMap()
        val invalid=second.copy(url="https://missing.example/list.txt")
        assertFalse(s.applyMultiListSelection(standard,s.status.value.generation,listOf(first,invalid)))
        assertEquals(listOf(first,second),s.status.value.customSources);assertEquals(prior,probe.active)
        assertTrue(s.applyMultiListSelection(standard,s.status.value.generation,listOf(first.copy(enabled=true))))
        assertTrue(first.id in probe.active);assertFalse(second.id in probe.active)
        assertEquals(listOf(first.copy(enabled=true)),s.status.value.customSources)
        val sourceIndex=org.json.JSONObject(File(dir,"rust-sources/accepted.json").readText())
        assertFalse(sourceIndex.has(second.id))
    }
    @Test fun htmlPageIsNotAcceptedAsList() = runBlocking {
        fetcher.lists[easyList]="<!DOCTYPE html><html>Sign in</html>"
        val s=started();assertFalse(s.update(false))
        assertFalse(FilterListCatalog.EASYLIST in probe.active)
        assertTrue(FilterListCatalog.EASYPRIVACY in probe.active)
    }
    @Test fun oldNativeFilesAndKeysAreRemoved() = runBlocking {
        val old=File(temp.root,AdBlockService.OLD_ENGINE_FILE).apply { writeText("x") }
        val prefs=AppContext.provideConfig().prefs
        prefs.edit().putString(AdBlockService.OLD_LIST_URL_KEY,"https://x/list.txt")
            .putLong(AdBlockService.OLD_LAST_UPDATE_KEY,1).commit()
        started()
        assertFalse(old.exists())
        assertFalse(prefs.contains(AdBlockService.OLD_LIST_URL_KEY))
        assertFalse(prefs.contains(AdBlockService.OLD_LAST_UPDATE_KEY))
    }
}
