package com.phlox.tvwebbrowser

import android.util.Base64
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.AtomicFile
import java.io.File
import java.security.MessageDigest

/** Shared marker: existing generated-page redaction recognizes the same data URL prefix. */
object BridgeGeneratedPreview {
    const val PREFIX = "data:text/html;charset=utf-8;tvbridge=1;base64,"
    const val MARKER = "<!doctype html><!--TVB-PREVIEW-->"
    const val MAX_HTML_BYTES = 256 * 1024
    const val MAX_WRAPPER_BYTES = 768 * 1024
    private const val LEGACY_INNER_CSP = "default-src 'none'; script-src 'unsafe-inline'; style-src 'unsafe-inline'; img-src data: blob:; font-src data:; media-src data: blob:; connect-src 'none'; object-src 'none'; frame-src 'none'; worker-src 'none'; form-action 'none'; base-uri 'none'"
    private const val LEGACY_OUTER_CSP = "default-src 'none'; style-src 'unsafe-inline'; frame-src 'self'; img-src data:; form-action 'none'; base-uri 'none'; object-src 'none'"
    // srcdoc inherits its parent's CSP. Specify compatible resource rules in
    // BOTH documents; the sandboxed child keeps its unique opaque origin.
    private const val RESOURCE_CSP = "default-src 'none'; script-src 'unsafe-inline' https: http:; style-src 'unsafe-inline' https: http:; img-src data: blob: https: http:; font-src data: https: http:; media-src data: blob: https: http:; connect-src https: http:; object-src 'none'; worker-src 'none'; form-action https: http:; base-uri 'none'"
    private const val INNER_CSP = RESOURCE_CSP + "; frame-src 'none'"
    private const val OUTER_CSP = RESOURCE_CSP + "; frame-src 'self' https: http:"
    private const val LEGACY_SANDBOX = "allow-scripts"
    private const val SANDBOX = "allow-scripts allow-forms"
    // Real clicked anchors and GET forms should stay in the child until Android
    // can route the explicit navigation to an ordinary tab. This is not a
    // native API: the sandbox, no-popup and WebView client remain the boundary.
    private const val NAVIGATION_BOOTSTRAP = """<script>(function(){
document.addEventListener('click',function(e){
 if(!e.isTrusted)return;
 var a=e.target&&e.target.closest&&e.target.closest('a[href],area[href]');
 if(a)a.target='_self';
},true);
document.addEventListener('submit',function(e){
 if(!e.isTrusted)return;
 var f=e.target;
 if(f&&f.tagName==='FORM')f.target='_self';
 if(e.submitter&&e.submitter.hasAttribute('formtarget'))e.submitter.setAttribute('formtarget','_self');
},true);
})();</script>"""
    private fun childPrefix(csp: String) =
        """<!doctype html><meta charset="utf-8"><meta http-equiv="Content-Security-Policy" content="$csp"><meta name="referrer" content="no-referrer">"""
    private val encodedMarker = Base64.encodeToString(MARKER.toByteArray(Charsets.UTF_8), Base64.NO_WRAP)
    fun isUrl(url: String?): Boolean = url?.startsWith(PREFIX + encodedMarker) == true
    /** Only browser HTTP(S) destinations; never local files, app schemes or credentials. */
    fun isWebUrl(url: String): Boolean {
        if (url.length !in 1..16384 || url.any { it.code <= 32 || it.code == 127 }) return false
        return runCatching {
            val uri = java.net.URI(url)
            uri.scheme?.lowercase(java.util.Locale.ROOT) in setOf("http", "https") &&
                !uri.host.isNullOrEmpty() && uri.userInfo == null
        }.getOrDefault(false)
    }
    private fun escape(value: String) = value.replace("&", "&amp;").replace("<", "&lt;")
        .replace(">", "&gt;").replace("\"", "&quot;").replace("'", "&#39;")

    private fun hash(url: String) = MessageDigest.getInstance("SHA-256")
        .digest(url.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it.toInt() and 255) }
    private val issued = LinkedHashSet<String>()
    private const val MAX_FAVICON_BYTES = 64 * 1024
    private const val FAVICON_PREFIX = "<link rel=\"icon\" href=\"data:image/png;base64,"
    private fun checkedFavicon(encoded: String?): String? {
        if (encoded == null) return null
        require(encoded.length <= 87384 && encoded.matches(Regex("[A-Za-z0-9+/]+={0,2}"))) { "generated_favicon_invalid" }
        val bytes = Base64.decode(encoded, Base64.DEFAULT)
        require(bytes.size in 8..MAX_FAVICON_BYTES) { "generated_favicon_invalid" }
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        require(bounds.outMimeType == "image/png" && bounds.outWidth in 1..256 && bounds.outHeight in 1..256) { "generated_favicon_invalid" }
        return Base64.encodeToString(bytes, Base64.NO_WRAP)
    }

    fun render(title: String, html: String, faviconPng: String? = null): String {
        require(title.isNotBlank() && title.length <= 120 && title.none { it.code < 32 || it.code == 127 }) { "generated_title_invalid" }
        require(html.isNotBlank() && html.toByteArray(Charsets.UTF_8).size <= MAX_HTML_BYTES &&
            !html.contains('\u0000')) { "generated_markup_invalid" }
        // The user HTML is inside an opaque sandboxed srcdoc, not in the trusted outer document.
        // CSP applies before any authored content. Even another CSP cannot relax these directives.
        val favicon = checkedFavicon(faviconPng)
        val inner = childPrefix(INNER_CSP) + NAVIGATION_BOOTSTRAP + html
        val outer = MARKER + """<html><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1"><meta http-equiv="Content-Security-Policy" content="$OUTER_CSP"><title>""" +
            escape(title) + "</title>" + (favicon?.let { FAVICON_PREFIX + it + "\">" } ?: "") + """<style>html,body,iframe{margin:0;padding:0;width:100%;height:100%;border:0;display:block;background:#151923}</style></head><body><iframe title="Preview" sandbox="$SANDBOX" referrerpolicy="no-referrer" """ + "srcdoc=\"" +
            escape(inner) + "\"></iframe></body></html>"
        val bytes = outer.toByteArray(Charsets.UTF_8)
        require(bytes.size <= MAX_WRAPPER_BYTES) { "generated_output_limit" }
        val url = PREFIX + Base64.encodeToString(bytes, Base64.NO_WRAP)
        synchronized(issued) {
            issued.add(hash(url))
            while (issued.size > 128) issued.remove(issued.first())
        }
        return url
    }

    /** A trusted wrapper remains only a private storage/transport format. The renderer
     * receives the original markup in its own isolated top-level WebView, not an iframe. */
    data class MainFrameDocument(val html: String, val title: String)
    const val MAIN_FRAME_CSP = RESOURCE_CSP + "; frame-src 'none'; frame-ancestors 'none'; child-src 'none'"

    private fun unescape(value: String): String =
        value.replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"")
            .replace("&#39;", "'").replace("&amp;", "&")

    /** Exact authored UTF-8 source, not the renderer's rewritten main-frame HTML. */
    class AuthoredDocument internal constructor(val html: String, val title: String, val faviconPng: String?,
                                                private val transportUrl: String) {
        // Ordinary rendering/adaptive sampling need no additional hashing.
        val revision: String by lazy { BridgeGeneratedPreview.hash(transportUrl) }
        val sourceSha256: String by lazy { BridgeGeneratedPreview.hash(html) }
    }

    private fun decodeAuthored(url: String): AuthoredDocument? {
        if (!isUrl(url) || url.length > MAX_URL) return null
        return runCatching {
            val outer = String(Base64.decode(upgradeLegacyHome(url).removePrefix(PREFIX), Base64.DEFAULT), Charsets.UTF_8)
            if (!outer.startsWith(MARKER)) return null
            val shellPrefix = "<iframe title=\"Preview\" sandbox=\"$SANDBOX\" referrerpolicy=\"no-referrer\" srcdoc=\""
            val shell = outer.indexOf(shellPrefix)
            if (shell < 0 || !outer.endsWith("\"></iframe></body></html>")) return null
            val encoded = outer.substring(shell + shellPrefix.length, outer.length - "\"></iframe></body></html>".length)
            // The app escaped every quote and ampersand before placing markup in the envelope.
            // Do not use a general HTML parser to interpret attacker-controlled outer elements.
            if (encoded.contains('"')) return null
            val child = unescape(encoded)
            val prefix = childPrefix(INNER_CSP) + NAVIGATION_BOOTSTRAP
            if (!child.startsWith(prefix)) return null
            val authored = child.removePrefix(prefix)
            if (authored.toByteArray(Charsets.UTF_8).size > MAX_HTML_BYTES) return null
            val head = outer.substring(0, shell)
            val title = unescape(head.substringAfter("<title>", "").substringBefore("</title>"))
            if (title.isBlank() || title.length > 120 || title.any { it.code < 32 || it.code == 127 }) return null
            val favicon = head.substringAfter(FAVICON_PREFIX, "").substringBefore("\"").takeIf { it.isNotEmpty() }
            AuthoredDocument(authored, title, checkedFavicon(favicon), url)
        }.getOrNull()
    }

    /** A generated page is exportable only if issued in this process or explicitly saved by the user. */
    fun authorizedAuthored(context: Context, url: String): AuthoredDocument? {
        if (!isUrl(url) || (homeUrl(context) != url && !synchronized(issued) { hash(url) in issued })) return null
        return decodeAuthored(url)
    }

    fun mainFrameDocument(url: String): MainFrameDocument? {
        val document = decodeAuthored(url) ?: return null
        return runCatching {
            val authored = document.html
            val title = document.title
            val icon = document.faviconPng?.let { FAVICON_PREFIX + it + "\">" }.orEmpty()
            // Begin with one document type and the transport title/favicon. Header CSP is
            // enforced by WebViewAssetLoader even if the authored page supplies its own meta CSP.
            val original = authored.replaceFirst(Regex("^\\s*<!doctype\\s+html\\s*>", RegexOption.IGNORE_CASE), "")
            val html = "<!doctype html><meta charset=\"utf-8\"><meta name=\"viewport\" content=\"width=device-width,initial-scale=1\"><title>" +
                escape(title) + "</title>" + icon + NAVIGATION_BOOTSTRAP + original
            MainFrameDocument(html, title)
        }.getOrNull()
    }

    /** Only explicit, static hex theme-color metadata; no JS bridge or DOM evaluation. */
    fun themeColor(url: String): Int? {
        val markup = mainFrameDocument(url)?.html ?: return null
        val head = markup.substringBefore("</head>", markup).take(32768)
        val safe = head.replace(Regex("<!--.*?-->|<script\\b[^>]*>.*?</script\\s*>|<style\\b[^>]*>.*?</style\\s*>",
            setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)), "")
        val attribute = Regex("""([a-zA-Z][a-zA-Z0-9:_-]*)\s*=\s*(?:"([^"]*)"|'([^']*)'|([^\s>]+))""")
        for (tag in Regex("<meta\\b[^>]*>", RegexOption.IGNORE_CASE).findAll(safe)) {
            val attributes = attribute.findAll(tag.value).associate { attr ->
                attr.groupValues[1].lowercase(java.util.Locale.ROOT) to
                    (attr.groups[2]?.value ?: attr.groups[3]?.value ?: attr.groups[4]?.value ?: "")
            }
            if (attributes["name"]?.lowercase(java.util.Locale.ROOT) != "theme-color" ||
                !attributes["media"].isNullOrBlank()) continue
            val raw = attributes["content"]?.trim() ?: continue
            val hex = raw.removePrefix("#")
            if (!raw.startsWith("#") || !hex.matches(Regex("[0-9a-fA-F]{3}|[0-9a-fA-F]{6}"))) continue
            return (if (hex.length == 3) hex.map { "$it$it" }.joinToString("") else hex).toInt(16)
        }
        return null
    }

    /** The session database stores an alias, never the privately saved HTML or engine state.
     * Unsaved generated previews remain redacted as before. */
    fun sessionUrl(url: String, activeHomeUrl: String, homeAlias: String): String =
        if (isUrl(activeHomeUrl) && url == activeHomeUrl) homeAlias else "about:blank"

    /** Recover the selected update-47 placeholder on cold startup, but only when custom
     * Home is active. A normal blank tab, other pages and all other restored tabs are untouched. */
    fun restoreLegacySessionUrl(url: String, title: String, activeHomeUrl: String, homeAlias: String): String =
        if (url == "about:blank" && title == "Strona ChatGPT" && isUrl(activeHomeUrl)) homeAlias else url

    private const val MAX_URL = MAX_WRAPPER_BYTES * 4 / 3 + 128
    /** Existing user-approved Home previews from update 47 retain their content.
     * The old wrapper policy is upgraded in memory; never rewrite authored HTML. */
    fun upgradeLegacyHome(url: String): String {
        if (!isUrl(url) || url.length > MAX_URL) return url
        return runCatching {
            val html = String(Base64.decode(url.removePrefix(PREFIX), Base64.DEFAULT), Charsets.UTF_8)
            val marker = """<iframe title="Preview" sandbox="$LEGACY_SANDBOX" referrerpolicy="no-referrer" srcdoc=""" + "\""
            val legacyChild = escape(childPrefix(LEGACY_INNER_CSP))
            val prefix = marker + legacyChild
            if (!html.startsWith(MARKER) || !html.contains("content=\"$LEGACY_OUTER_CSP\"") || !html.contains(prefix)) return url
            val updated = html.replaceFirst("content=\"$LEGACY_OUTER_CSP\"", "content=\"$OUTER_CSP\"")
                .replaceFirst(prefix, marker.replace("sandbox=\"$LEGACY_SANDBOX\"", "sandbox=\"$SANDBOX\"") +
                    escape(childPrefix(INNER_CSP) + NAVIGATION_BOOTSTRAP))
            val bytes = updated.toByteArray(Charsets.UTF_8)
            if (bytes.size > MAX_WRAPPER_BYTES) return url
            PREFIX + Base64.encodeToString(bytes, Base64.NO_WRAP)
        }.getOrDefault(url)
    }


    private fun homeFile(context: Context) = AtomicFile(File(context.filesDir, "bridge_generated_home.url"))
    private var homeLoaded = false
    private var cachedHome: String? = null
    @Synchronized fun homeUrl(context: Context): String? {
        if (!homeLoaded) {
            cachedHome = runCatching { homeFile(context).openRead().use {
                if (it.channel.size() !in 1..MAX_URL.toLong()) null else
                    it.bufferedReader(Charsets.UTF_8).readText().takeIf { url -> isUrl(url) && url.length <= MAX_URL }?.let(::upgradeLegacyHome)
            } }.getOrNull()
            homeLoaded = true
        }
        return cachedHome
    }

    /** Invoked only by the native tab menu, never by preview content or the relay. */
    @Synchronized fun saveHome(context: Context, url: String): Boolean {
        if (!isUrl(url) || url.length > MAX_URL ||
            (homeUrl(context) != url && !synchronized(issued) { hash(url) in issued })) return false
        val target = homeFile(context)
        val output = runCatching { target.startWrite() }.getOrNull() ?: return false
        return try {
            output.write(url.toByteArray(Charsets.UTF_8))
            target.finishWrite(output)
            cachedHome = url
            homeLoaded = true
            true
        } catch (_: Exception) {
            target.failWrite(output); false
        }
    }
    @Synchronized fun resetHome(context: Context) {
        homeFile(context).delete()
        cachedHome = null
        homeLoaded = true
    }

    /** Favicon belongs to the trusted outer wrapper, not a child script. No network or site cache. */
    fun favicon(url: String): Bitmap? {
        if (!isUrl(url)) return null
        return runCatching {
            val encoded = url.removePrefix(PREFIX)
            val length = minOf(encoded.length, 122880) / 4 * 4
            val head = String(Base64.decode(encoded.substring(0, length), Base64.DEFAULT), Charsets.UTF_8)
            val start = head.indexOf(FAVICON_PREFIX)
            if (start < 0) return null
            val png = head.substring(start + FAVICON_PREFIX.length).substringBefore('"')
            val verified = checkedFavicon(png) ?: return null
            val bytes = Base64.decode(verified, Base64.DEFAULT)
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
        }.getOrNull()
    }
}
