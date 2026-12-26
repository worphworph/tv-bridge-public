"""Reject unattributed engine bitmaps; use only site-specific network cache."""
from pathlib import Path
def once(s,a,b):
    if s.count(a)!=1:raise ValueError(f"favicon anchor {a[:100]!r} count={s.count(a)}")
    return s.replace(a,b,1)
def pool(s):
    a=s.index('        val engineIcon = scaleDown(icon)')
    b=s.index('\n    }',a)
    s=s[:a]+'''        // WebChromeClient.onReceivedIcon and WebView.favicon do not identify
        // the document that supplied the bitmap. Never display or persist an
        // unattributable bitmap under this host, even if the page has no icon.
        val verified = cache.get(host)?.bitmap ?: load(host, listOf(pageUrl))
        if (verified != null) onShown()'''+s[b:]
    s=once(s,'fileName.startsWith("site-v2-")','fileName == fileNameOf(host)')
    s=once(s,'    suspend fun onEngineIcon(url: String, icon: Bitmap, onShown: () -> Unit = {}) {','    suspend fun onEngineIcon(url: String, @Suppress("UNUSED_PARAMETER") icon: Bitmap, onShown: () -> Unit = {}) {')
    s=once(s,'return "site-v2-" + digest','return "site-v3-" + digest')
    return s
def extractor(s):
    return once(s,'''        val pageURL = connection.url
        val code =''','''        val pageURL = connection.url
        // A different final document host cannot establish the icon of the
        // requested host. A normal same-host HTTP->HTTPS redirect is allowed;
        // an actual cross-host navigation is looked up by its new host.
        if (!pageURL.host.equals(url.host, ignoreCase = true)) {
            (connection as? HttpURLConnection)?.disconnect()
            return ArrayList()
        }
        val code =''')
def pool_tests(s):
    s=once(s,'val file = File(dir, "site-v2-old.png")','''val digest = java.security.MessageDigest.getInstance("SHA-1").digest(host.toByteArray())
        val file = File(dir, "site-v3-" + digest.take(8).joinToString("") { "%02x".format(it) } + ".png")''')
    s=s.replace('startsWith("site-v2-")','startsWith("site-v3-")')
    s=once(s,'''    fun biggerEngineIconIsKept() = runTest {
        pageIcon = icon(16)
        val engine = icon(64)
        FaviconsPool.onEngineIcon("https://a.com/page", engine)
        assertSame(engine, FaviconsPool.get("https://a.com/"))
        assertEquals("a.com", hosts.keys.single())
    }''','''    fun unattributedLargerEngineIconNeverReplacesVerifiedSiteIcon() = runTest {
        val verified = icon(16)
        pageIcon = verified
        FaviconsPool.onEngineIcon("https://a.com/page", icon(64))
        assertSame(verified, FaviconsPool.get("https://a.com/"))
        assertEquals("a.com", hosts.keys.single())
    }''')
    s=once(s,'''    fun engineIconIsKeptWhenThePageHasNone() = runTest {
        val engine = icon(16)
        FaviconsPool.onEngineIcon("https://a.com/page", engine)
        assertEquals(listOf("set a.com"), writes)
        assertSame(engine, FaviconsPool.get("https://a.com/"))
    }''','''    fun staleIconFromOneHostCannotPolluteAnotherHost() = runTest {
        val alpha = icon(16)
        pageIcon = alpha
        assertSame(alpha, FaviconsPool.get("https://alpha.example/"))
        pageIcon = null
        FaviconsPool.onEngineIcon("https://beta.example/page", alpha)
        assertNull(FaviconsPool.get("https://beta.example/"))
        assertEquals(setOf("alpha.example"), hosts.keys)
    }''')
    s=once(s,'''        waitUntil { hosts["a.com"] != "site-v2-old.png" && !old.exists() }''','''        waitUntil { FaviconsPool.get("https://a.com/")?.width == 128 }''') if False else s
    # The new same-host filename is stable across legitimate upgrades.
    s=once(s,'''        waitUntil { hosts["a.com"] != "site-v2-old.png" && !old.exists() }
        assertEquals(128, FaviconsPool.get("https://a.com/")!!.width)
        assertTrue(!old.exists())''','''        waitUntil { runCatching { ImageIO.read(old)?.width == 128 }.getOrDefault(false) }
        assertEquals(128, FaviconsPool.get("https://a.com/")!!.width)''')
    s=once(s,'assertEquals("site-v2-old.png", hosts["a.com"])','assertEquals(old.name, hosts["a.com"])')
    a=s.index('    fun engineIconIsShownWhileThePageIsLookedAt()')
    b=s.index('\n    @Test',a)
    s=s[:a]+'''    fun engineCallbackUsesVerifiedPageIconOnly() = runTest {
        val page = icon(128)
        pageIcon = page
        val shown = AtomicInteger()
        FaviconsPool.onEngineIcon("https://a.com/page", icon(16)) { shown.incrementAndGet() }
        assertEquals(1, shown.get())
        assertSame(page, FaviconsPool.get("https://a.com/"))
        assertEquals(1, fetches.size)
    }
'''+s[b:]
    s=once(s,'val legacy = File(old.parentFile, "legacy.png")','val legacy = File(old.parentFile, "site-v2-old.png")')
    return s
def controller_tests(s):
    return once(s,'''        //the page has no icon of its own: the one of the engine is kept
        FaviconsPool.fetcher = FaviconsPool.Fetcher { null }''','''        // The bitmap callback is not attributed. A valid network result
        // for the actual displayed host is the only icon stored.
        FaviconsPool.fetcher = FaviconsPool.Fetcher { Bitmap.createBitmap(16, 16, Bitmap.Config.ARGB_8888) }''')
def apply(root,here=None):
    root=Path(root)
    for p,fn in (
        ('app/common/src/main/java/com/phlox/tvwebbrowser/singleton/FaviconsPool.kt',pool),
        ('app/common/src/main/java/com/phlox/tvwebbrowser/utils/FaviconExtractor.kt',extractor),
        ('app/src/test/java/com/phlox/tvwebbrowser/singleton/FaviconsPoolTest.kt',pool_tests),
        ('app/src/test/java/com/phlox/tvwebbrowser/browser/BrowserControllerEventsTest.kt',controller_tests)):
        path=root/p;path.write_text(fn(path.read_text()))
