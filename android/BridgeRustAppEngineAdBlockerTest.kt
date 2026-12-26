package com.phlox.tvwebbrowser.browser.adblock

import android.net.Uri
import androidx.room.Room
import com.phlox.tvwebbrowser.AppContext
import com.phlox.tvwebbrowser.Config
import com.phlox.tvwebbrowser.TVBro
import com.phlox.tvwebbrowser.adblock.ResourceType
import org.json.JSONArray
import org.json.JSONObject
import com.phlox.tvwebbrowser.singleton.AppDatabase
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import java.io.File

@RunWith(RobolectricTestRunner::class)
class AppEngineAdBlockerTest {
    @get:Rule
    val temp = TemporaryFolder()

    private lateinit var db: AppDatabase
    private lateinit var scope: CoroutineScope
    private lateinit var blocker: AppEngineAdBlocker
    private val probe = RequestProbe()
    // Controlled JNI responses test the adapter's request context and policy, not Rust matching.
    // Actual filtering and selector semantics are exercised in the native Rust suite.
    private class RequestProbe : AppEngineAdBlocker.RequestBackend {
        data class Call(val url: String,val source: String,val types: Int,val method: String)
        val calls = mutableListOf<Call>()
        val documentCalls = mutableListOf<Triple<String,String,String>>()
        override fun checkTypesOutcome(url: String,source: String,types: Int,method: String): Int {
            calls += Call(url,source,types,method)
            val host = Uri.parse(url).host
            val sourceHost = Uri.parse(source).host.orEmpty()
            return when {
                host == "ads.example.net" && types and ResourceType.DOCUMENT == 0 -> 1
                host == "img.example.net" && types == ResourceType.IMAGE -> 1
                host == "bad.example" && types == ResourceType.DOCUMENT -> 1
                types == ResourceType.PING && host == "ping.example.org" && sourceHost == "site.com" -> 1
                types == ResourceType.PING && host == "cdn.other.net" -> 1
                else -> 0
            }
        }
        override fun checkOutcome(url: String,source: String,type: String,method: String): Int {
            documentCalls += Triple(url,source,type)
            return if(type=="document" && Uri.parse(url).host=="bad.example") 1 else 0
        }
        override fun explain(url:String,source:String,type:String,method:String) = JSONObject()
        override fun scriptlet(url:String) = ""
        override fun cosmetic(url:String) = JSONObject().put("generichide",false)
            .put("selectors",JSONArray(if(Uri.parse(url).host=="site.com") listOf(".site-ad","[data-ad]") else listOf("[data-ad]")))
        override fun generic(url:String,classes:List<String>,ids:List<String>) =
            JSONObject().put("selectors",JSONArray(if("ad-box" in classes) listOf(".ad-box") else emptyList<String>()))
    }
    private val config get() = AppContext.provideConfig()

    @Before
    fun setUp() {
        db = Room.inMemoryDatabaseBuilder(RuntimeEnvironment.getApplication(), AppDatabase::class.java)
            .allowMainThreadQueries().build()
        AppDatabase.setInstanceForTests(db)
        scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val fetcher = AdBlockServiceTest.FakeFetcher()
        fetcher.lists[FilterListCatalog.find(FilterListCatalog.EASYLIST)!!.url] = listOf(
            "||ads.example.net^", "||img.example.net^\$image", "*\$ping,third-party", "||bad.example^\$document",
            "||pop.example^\$popup,third-party",
            "site.com##.site-ad", "##.ad-box", "##[data-ad]",
        ).joinToString("\n")
        fetcher.lists[FilterListCatalog.find(FilterListCatalog.EASYPRIVACY)!!.url] = "! none\n"
        val dir = File(temp.root, "adblock").apply { mkdirs() }
        File(dir,AdBlockService.LISTS_FILE).writeText(JSONObject()
            .put("enabled",JSONArray(listOf(FilterListCatalog.EASYLIST,FilterListCatalog.EASYPRIVACY)))
            .put("rustProfile",1).put("lists",JSONObject()).toString())
        val service = AdBlockService(dir,scope,config,{ error("Legacy PSL not used") },fetcher,
            { 1_000_000_000_000L },"en",AdBlockServiceTest.SnapshotProbe())
        runBlocking {
            service.initialize()
            assertTrue(service.update(force = false))
        }
        assertTrue(service.status.value.ready)
        blocker = AppEngineAdBlocker(service, { TVBro.container.data.hostConfigs }, config, probe)
        config.adBlockEnabled = true
    }

    @After
    fun tearDown() {
        scope.cancel()
        AppDatabase.setInstanceForTests(null)
        db.close()
    }

    private fun webView(url: String, accept: String? = "*/*", page: String = "https://site.com/", mainFrame: Boolean = false) =
        blocker.shouldBlock(Uri.parse(url), null, accept, mainFrame, Uri.parse(page), Uri.parse(page))

    private fun gecko(url: String, type: String, document: String = "https://site.com/", top: String = document) =
        blocker.shouldBlock(Uri.parse(url), type, null, type == "main_frame", Uri.parse(document), Uri.parse(top))

    @Test
    fun blocksAds() {
        assertTrue(webView("https://ads.example.net/a.js"))
        assertTrue(gecko("https://ads.example.net/a", "script"))
        assertFalse(webView("https://cdn.example.org/a.js"))
        assertEquals(ResourceType.SCRIPT,probe.calls.first().types)
        assertEquals("https://site.com/",probe.calls.first().source)
    }

    @Test
    fun theSiteSettingOfTheTabsPageApplies() {
        runBlocking { TVBro.container.data.hostConfigs.setAdBlock("site.com", false) }
        assertFalse(webView("https://ads.example.net/a.js"))
        //a frame of another site on that page: the page of the tab decides
        assertFalse(gecko("https://ads.example.net/a", "script", document = "https://frame.com/", top = "https://site.com/"))
        assertTrue(gecko("https://ads.example.net/a", "script", document = "https://site.com/", top = "https://other.com/"))
    }

    @Test
    fun framesWithoutAnAddressAreOfTheTabsPage() {
        //an ad frame (about:blank) of site.com loads a third-party script
        assertTrue(gecko("https://ping.example.org/collect", "ping", document = "about:blank", top = "https://site.com/"))
        assertTrue(gecko("https://ping.example.org/collect", "ping", document = "about:srcdoc", top = "https://site.com/"))
        assertEquals(listOf("https://site.com/","https://site.com/"),probe.calls.map { it.source })
        //the same site is not third-party
        assertFalse(gecko("https://cdn.site.com/collect", "ping", document = "about:blank", top = "https://site.com/"))
    }

    @Test
    fun hidingOfThePageAndItsFrames() {
        val page = blocker.hidingStyles(Uri.parse("https://site.com/news"), Uri.parse("https://site.com/news"))
        assertTrue(page.css.contains(".site-ad") && page.css.contains("[data-ad]"))
        assertTrue(page.generic)
        assertTrue(blocker.genericHidingStyles(Uri.parse("https://site.com/"), null, listOf("ad-box"), emptyList())
            .contains(".ad-box"))
        //a frame of another site gets the selectors of its own site
        assertFalse(blocker.hidingStyles(Uri.parse("https://frame.org/"), Uri.parse("https://site.com/")).css.contains(".site-ad"))
        //a frame of about:blank those of the tab's page
        assertTrue(blocker.hidingStyles(Uri.parse("about:blank"), Uri.parse("https://site.com/")).css.contains(".site-ad"))
    }

    @Test
    fun noHidingWhereAdsAreShown() {
        runBlocking { TVBro.container.data.hostConfigs.setAdBlock("site.com", false) }
        assertEquals("", blocker.hidingStyles(Uri.parse("https://site.com/"), Uri.parse("https://site.com/")).css)
        assertEquals("", blocker.genericHidingStyles(Uri.parse("https://site.com/"), Uri.parse("https://site.com/"),
            listOf("ad-box"), emptyList()))
        //a frame on such a page too
        assertEquals("", blocker.hidingStyles(Uri.parse("https://frame.org/"), Uri.parse("https://site.com/")).css)
        assertEquals("", blocker.hidingStyles(Uri.parse(Config.HOME_PAGE_URL), Uri.parse(Config.HOME_PAGE_URL)).css)
    }

    @Test
    fun theGlobalSetting() {
        config.adBlockEnabled = false
        assertFalse(webView("https://ads.example.net/a.js"))
    }

    @Test
    fun nothingIsBlockedOnTheHomePage() {
        assertFalse(webView("https://ads.example.net/a.js", page = Config.HOME_PAGE_URL))
    }

    @Test
    fun webViewTypesComeFromTheAcceptHeader() {
        assertTrue(webView("https://img.example.net/x", accept = "image/avif,image/webp,image/apng,*/*;q=0.8"))
        assertFalse(webView("https://img.example.net/x", accept = "*/*"))
        assertTrue(gecko("https://img.example.net/x", "image"))
        assertFalse(gecko("https://img.example.net/x", "script"))
    }

    @Test
    fun pingFiltersDoNotBlockScriptsWithoutAnExtension() {
        assertFalse(webView("https://cdn.other.net/loader?id=1"))
        assertTrue(gecko("https://cdn.other.net/collect?id=1", "ping"))
        assertEquals(0,probe.calls.first().types and ResourceType.PING)
        assertEquals(ResourceType.PING,probe.calls.last().types)
    }

    @Test
    fun pagesAreBlockedOnlyByDocumentFilters() {
        assertTrue(webView("https://bad.example/", accept = "text/html", page = "https://bad.example/", mainFrame = true))
        assertTrue(gecko("https://bad.example/", "main_frame", document = "https://bad.example/"))
        assertFalse(webView("https://ads.example.net/", accept = "text/html", page = "https://ads.example.net/", mainFrame = true))
        assertTrue(blocker.blocksPages)
    }

    private fun navigation(url: String, page: String? = "https://site.com/") =
        blocker.shouldCancelNavigation(Uri.parse(url), page?.let(Uri::parse))

    @Test
    fun navigationChecksDocumentRulesAndSitePolicy() {
        assertFalse(navigation("https://ads.example.net/?click=1"))
        assertTrue(navigation("https://bad.example/"))
        assertFalse(navigation("https://img.example.net/"))
        assertFalse(navigation("https://cdn.example.org/"))
        //not from the home page, and not where ads are shown
        assertFalse(navigation("https://bad.example/", page = Config.HOME_PAGE_URL))
        runBlocking { TVBro.container.data.hostConfigs.setAdBlock("site.com", false) }
        assertFalse(navigation("https://bad.example/"))
        assertTrue(navigation("https://bad.example/", page = "https://other.com/"))
        assertTrue(probe.documentCalls.all { it.third == "document" })
    }

    private fun popup(url: String, opener: String? = "https://site.com/") =
        blocker.shouldBlockPopup(Uri.parse(url), opener?.let(Uri::parse))

    @Test
    fun popupAdapterUsesSupportedDocumentRulesOnly() {
        assertFalse(popup("https://pop.example/go?id=1"))
        //first-party to the page that opened it
        assertFalse(popup("https://pop.example/next", opener = "https://www.pop.example/"))
        //a window of an ad site too
        assertFalse(popup("https://ads.example.net/?click=1"))
        assertTrue(popup("https://bad.example/"))
        assertFalse(popup("https://img.example.net/"))
        assertFalse(popup("about:blank"))
        //but not a request of the site of popups
        assertFalse(webView("https://pop.example/a.js"))
        assertTrue(probe.documentCalls.all { it.third == "document" })
    }

    @Test
    fun popupsFollowTheSettingOfTheOpener() {
        runBlocking { TVBro.container.data.hostConfigs.setAdBlock("site.com", false) }
        assertFalse(popup("https://bad.example/go"))
        assertTrue(popup("https://bad.example/go", opener = "https://other.com/"))
        assertFalse(popup("https://bad.example/go", opener = Config.HOME_PAGE_URL))
        config.adBlockEnabled = false
        assertFalse(popup("https://bad.example/go", opener = "https://other.com/"))
    }
}
