package com.phlox.tvwebbrowser.activity.main

import android.util.Base64
import com.phlox.tvwebbrowser.BridgeGeneratedPreview
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
@org.robolectric.annotation.GraphicsMode(org.robolectric.annotation.GraphicsMode.Mode.NATIVE)
class BridgeGeneratedPreviewTest {
    @Test fun savedHomeTitleIsAvailableBeforeItsWebViewIsCreated() {
        val page = BridgeGeneratedPreview.render("My Home & bookmarks", "<p>home</p>")
        assertEquals("My Home & bookmarks", BridgeGeneratedPreview.title(page))
        assertNull(BridgeGeneratedPreview.title("https://chatgpt.com/"))
    }

    @Test fun fullMarkupIsInsideAnOpaqueSandboxNotTheOuterDocument() {
        val input = """<!doctype html><style>body{background:linear-gradient(red,blue)}</style><img src="data:image/png;base64,AA=="><script>document.body.dataset.ready='yes'</script><iframe src="https://example.invalid"></iframe>"""
        val url = BridgeGeneratedPreview.render("Preview", input)
        assertTrue(BridgeGeneratedPreview.isUrl(url))
        assertTrue(BridgeGeneratedPage.isPage(url))
        val outer = String(Base64.decode(url.removePrefix(BridgeGeneratedPreview.PREFIX), Base64.DEFAULT), Charsets.UTF_8)
        assertTrue(outer.contains("sandbox=\"allow-scripts allow-forms\""))
        assertFalse(outer.contains("allow-popups"))
        assertFalse(outer.contains("allow-top-navigation"))
        assertFalse(outer.contains("allow-same-origin"))
        assertFalse(outer.contains("<script>"))
        assertTrue(outer.contains("&lt;script&gt;"))
        // Interpret the escaped attribute instead of requiring one spelling of
        // the apostrophe entity. The wrapper must preserve the original markup.
        val encodedSrcdoc = outer.substringAfter("srcdoc=\"").substringBefore("\"")
        val parser = javax.xml.parsers.DocumentBuilderFactory.newInstance().newDocumentBuilder()
        val srcdoc = parser.parse(org.xml.sax.InputSource(
            java.io.StringReader("<preview srcdoc=\"$encodedSrcdoc\"/>")
        )).documentElement.getAttribute("srcdoc")
        assertTrue(srcdoc.contains("connect-src https: http:"))
        assertTrue(srcdoc.contains("form-action https: http:"))
        assertTrue(srcdoc.contains("default-src 'none'"))
        assertTrue(srcdoc.contains("script-src 'unsafe-inline' https: http:"))
        assertTrue(srcdoc.contains("frame-src 'none'"))
        assertTrue(srcdoc.contains("worker-src 'none'"))
        assertTrue(srcdoc.contains("object-src 'none'"))
        assertTrue(srcdoc.contains("if(!e.isTrusted)return"))
        assertTrue(srcdoc.endsWith(input))
        // The inherited outer CSP must allow the same local scripts and HTTP(S)
        // destinations, otherwise a valid inner policy cannot restore behavior.
        val outerHead = outer.substringBefore("<body>")
        assertTrue(outerHead.contains("script-src 'unsafe-inline' https: http:"))
        assertTrue(outerHead.contains("form-action https: http:"))
        assertTrue(outerHead.contains("frame-src 'self' https: http:"))
        assertTrue(outerHead.contains("img-src data: blob: https: http:"))
        assertFalse(BridgeGeneratedPreview.isUrl(BridgeGeneratedPage.render("Simple", "<p>hi</p>")))
    }
    @Test fun savedHomeKeepsExactPreviewAndFaviconUntilExplicitReset() {
        val context = org.robolectric.RuntimeEnvironment.getApplication()
        BridgeGeneratedPreview.resetHome(context)
        val icon = android.graphics.Bitmap.createBitmap(16, 16, android.graphics.Bitmap.Config.ARGB_8888)
        icon.eraseColor(android.graphics.Color.GREEN)
        val png = java.io.ByteArrayOutputStream().use {
            assertTrue(icon.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it))
            Base64.encodeToString(it.toByteArray(), Base64.NO_WRAP)
        }
        icon.recycle()
        try {
            val generated = BridgeGeneratedPreview.render("Home", "<h1>Home</h1>", png)
            assertNull(BridgeGeneratedPreview.homeUrl(context))
            assertTrue(BridgeGeneratedPreview.saveHome(context, generated))
            assertEquals(generated, BridgeGeneratedPreview.homeUrl(context))
            val decoded = BridgeGeneratedPreview.favicon(BridgeGeneratedPreview.homeUrl(context)!!)!!
            assertEquals(android.graphics.Color.GREEN, decoded.getPixel(0,0))
            decoded.recycle()
            val forged = BridgeGeneratedPreview.PREFIX + Base64.encodeToString(
                (BridgeGeneratedPreview.MARKER + "<h1>Forged</h1>").toByteArray(), Base64.NO_WRAP)
            assertFalse(BridgeGeneratedPreview.saveHome(context, forged))
            assertEquals(generated, BridgeGeneratedPreview.homeUrl(context))
            BridgeGeneratedPreview.resetHome(context)
            assertNull(BridgeGeneratedPreview.homeUrl(context))
        } finally { BridgeGeneratedPreview.resetHome(context) }
    }

    @Test fun existingSavedHomePolicyIsUpgradedWithoutChangingAuthoredContent() {
        val body = """<h1>My &amp; Home</h1><script>document.body.dataset.ready='yes'</script>"""
        val legacyOuter = "default-src 'none'; style-src 'unsafe-inline'; frame-src 'self'; img-src data:; form-action 'none'; base-uri 'none'; object-src 'none'"
        val legacyInner = "default-src 'none'; script-src 'unsafe-inline'; style-src 'unsafe-inline'; img-src data: blob:; font-src data:; media-src data: blob:; connect-src 'none'; object-src 'none'; frame-src 'none'; worker-src 'none'; form-action 'none'; base-uri 'none'"
        val child = """<!doctype html><meta charset="utf-8"><meta http-equiv="Content-Security-Policy" content="$legacyInner"><meta name="referrer" content="no-referrer">""" + body
        val escaped = child.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
            .replace("\"", "&quot;").replace("'", "&#39;")
        val old = BridgeGeneratedPreview.MARKER + """<html><head><meta http-equiv="Content-Security-Policy" content="$legacyOuter"><title>Home</title></head><body><iframe title="Preview" sandbox="allow-scripts" referrerpolicy="no-referrer" srcdoc="$escaped"></iframe></body></html>"""
        val oldUrl = BridgeGeneratedPreview.PREFIX + Base64.encodeToString(old.toByteArray(), Base64.NO_WRAP)
        val updated = BridgeGeneratedPreview.upgradeLegacyHome(oldUrl)
        assertNotEquals(oldUrl, updated)
        assertEquals(updated, BridgeGeneratedPreview.upgradeLegacyHome(updated))
        val outer = String(Base64.decode(updated.removePrefix(BridgeGeneratedPreview.PREFIX), Base64.DEFAULT), Charsets.UTF_8)
        assertTrue(outer.contains("sandbox=\"allow-scripts allow-forms\""))
        val encodedSrcdoc = outer.substringAfter("srcdoc=\"").substringBefore("\"")
        val childDoc = javax.xml.parsers.DocumentBuilderFactory.newInstance().newDocumentBuilder()
            .parse(org.xml.sax.InputSource(java.io.StringReader("<preview srcdoc=\"$encodedSrcdoc\"/>")))
            .documentElement.getAttribute("srcdoc")
        assertTrue(childDoc.endsWith(body))
        assertTrue(childDoc.contains("script-src 'unsafe-inline' https: http:"))
        assertTrue(BridgeGeneratedPreview.mainFrameDocument(oldUrl)!!.html.endsWith(body))
        assertTrue(BridgeGeneratedPreview.mainFrameDocument(updated)!!.html.endsWith(body))
    }
    @Test fun topLevelDocumentKeepsAuthoredMarkupMetadataAndNoOuterIframe() {
        val authored = """<html><head><meta content="#aBc" name="theme-color"></head><body><h1>My &amp; Home</h1><script>const text = '" &amp; </iframe>'; document.body.dataset.ready='yes';</script><form action="https://example.org"><button>Search</button></form></body></html>"""
        val url = BridgeGeneratedPreview.render("My & Home", "<!doctype html>" + authored)
        val doc = BridgeGeneratedPreview.mainFrameDocument(url)!!
        assertEquals("My & Home", doc.title)
        assertTrue(doc.html.endsWith(authored))
        assertTrue(doc.html.contains("<title>My &amp; Home</title>"))
        assertFalse(doc.html.contains("<iframe title=\"Preview\""))
        assertTrue(doc.html.contains("if(!e.isTrusted)return"))
        assertTrue(BridgeGeneratedPreview.MAIN_FRAME_CSP.contains("frame-ancestors 'none'"))
        assertTrue(BridgeGeneratedPreview.MAIN_FRAME_CSP.contains("worker-src 'none'"))
        assertEquals(0xAABBCC, BridgeGeneratedPreview.themeColor(url))
        assertNull(BridgeGeneratedPreview.mainFrameDocument("https://example.org"))
        assertNull(BridgeGeneratedPreview.themeColor(BridgeGeneratedPreview.render("No color", "<script>const text='<meta name=theme-color content=#fff>'</script>")))
    }

    @Test fun sessionStoresOnlyHomeAliasAndRecoversLegacySelectedPlaceholder() {
        val home = BridgeGeneratedPreview.render("Home", "<h1>My Home</h1>")
        val temporary = BridgeGeneratedPreview.render("Preview", "<h1>Temporary</h1>")
        val alias = "about:home"
        val blank = "about:blank"
        val oldTitle = "Strona ChatGPT"
        assertEquals(alias, BridgeGeneratedPreview.sessionUrl(home, home, alias))
        assertEquals(blank, BridgeGeneratedPreview.sessionUrl(temporary, home, alias))
        assertEquals(blank, BridgeGeneratedPreview.sessionUrl(home, "https://tvbro.phlox.dev/appcontent/home/", alias))
        assertEquals(alias, BridgeGeneratedPreview.restoreLegacySessionUrl(blank, oldTitle, home, alias))
        assertEquals(blank, BridgeGeneratedPreview.restoreLegacySessionUrl(blank, "", home, alias))
        assertEquals(blank, BridgeGeneratedPreview.restoreLegacySessionUrl(blank, oldTitle, blank, alias))
        assertEquals("https://example.org", BridgeGeneratedPreview.restoreLegacySessionUrl("https://example.org", oldTitle, home, alias))
        assertEquals(alias, BridgeGeneratedPreview.restoreLegacySessionUrl(alias, oldTitle, home, alias))
    }
    @Test fun ordinaryNavigationOnlyAcceptsHttpWithoutCredentialsOrControlCharacters() {
        assertTrue(BridgeGeneratedPreview.isWebUrl("https://search.example/?q=hello%20world"))
        assertTrue(BridgeGeneratedPreview.isWebUrl("http://example.org/path"))
        assertTrue(BridgeGeneratedPreview.isWebUrl("https://example.org/?q="+"a".repeat(3000)))
        assertFalse(BridgeGeneratedPreview.isWebUrl("https://example.org/?q="+"a".repeat(16384)))
        for (bad in listOf("javascript:alert(1)", "file:///private", "content://other/private", "intent://app",
            "https://user:password@example.org/", "https:///missing", "https://example.org/ bad", "https://example.org/\n")) {
            assertFalse(bad, BridgeGeneratedPreview.isWebUrl(bad))
        }
    }
    @Test fun limitCountsUtf8BytesAndRejectsOversizedEscapedWrapper() {
        assertTrue(runCatching {
            BridgeGeneratedPreview.render("Preview", "ą".repeat(BridgeGeneratedPreview.MAX_HTML_BYTES / 2 + 1))
        }.isFailure)
        assertTrue(runCatching {
            BridgeGeneratedPreview.render("Preview", "&".repeat(BridgeGeneratedPreview.MAX_HTML_BYTES))
        }.isFailure)
    }
    @Test fun authoredExportIsExactAndRevisionBindsSourceTitleAndFavicon() {
        val context = org.robolectric.RuntimeEnvironment.getApplication()
        val source = "<!doctype html>\n<html><body><p>Śnieg 😀 &amp; \"quotes\"</p></body></html>\n"
        val url = BridgeGeneratedPreview.render("Home", source)
        val exported = BridgeGeneratedPreview.authorizedAuthored(context, url)!!
        assertEquals(source, exported.html)
        assertEquals(64, exported.revision.length)
        assertEquals(64, exported.sourceSha256.length)
        val titled = BridgeGeneratedPreview.render("Different", source)
        val other = BridgeGeneratedPreview.authorizedAuthored(context, titled)!!
        assertEquals(exported.sourceSha256, other.sourceSha256)
        assertNotEquals(exported.revision, other.revision)
        assertNull(BridgeGeneratedPreview.authorizedAuthored(context, "https://example.org"))
        assertNull(BridgeGeneratedPreview.authorizedAuthored(context, BridgeGeneratedPage.render("Simple", "<p>no</p>")))
    }

}
