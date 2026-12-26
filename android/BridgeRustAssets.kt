package com.phlox.tvwebbrowser.browser.adblock

import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.URI
import java.util.UUID

/**
 * Immutable source bundles in the app-private adblock directory. Each refresh
 * publishes the root and all includes together, or retains the old bundle.
 * No arbitrary URL includes, no caller-provided filesystem paths.
 */
internal class BridgeRustAssets(private val root: File, private val fetcher: ListFetcher) {
    private val bundles = File(root, "rust-sources")
    private val safeId = Regex("[a-z0-9-]{1,80}")
    private val component = Regex("[A-Za-z0-9_.-]+")
    private val include = Regex("^\\s*!#include\\s+(\\S+)\\s*$")
    private val limit = 16L * 1024 * 1024
    private val totalLimit = 64L * 1024 * 1024

    private fun idOf(source: FilterListInfo): String =
        source.id.takeIf { safeId.matches(it) } ?: throw IOException("invalid_source_id")
    private fun safePath(path: String): Boolean =
        path.length in 1..512 && path.split('/').all { it != "." && it != ".." && component.matches(it) }
    private fun approvedTree(source: FilterListInfo): URI? {
        val url = try { URI(source.url) } catch (e: java.net.URISyntaxException) { throw IOException("invalid_source",e) }
        if (url.scheme != "https" || url.host != "raw.githubusercontent.com" ||
            url.rawQuery != null || url.rawFragment != null || url.userInfo != null) return null
        val path = url.path
        val approved = (source.id.startsWith("ubo-") &&
            path.startsWith("/uBlockOrigin/uAssets/master/filters/")) ||
            (source.id == "pol0-base" &&
                path == "/MajkiIT/polish-ads-filter/master/polish-adblock-filters/adblock.txt")
        return if (approved) url.resolve(".") else null
    }
    // One atomic index for the complete accepted source set. Staged files are
    // immutable and never replace a good generation before native validation.
    private val index = File(bundles, "accepted.json")
    private fun readIndex(): JSONObject = if (index.isFile && index.length() <= 1024 * 1024)
        runCatching { JSONObject(index.readText()) }.getOrDefault(JSONObject()) else JSONObject()
    private var accepted = readIndex()
    private var pending = JSONObject(accepted.toString())
    fun begin() { pending = JSONObject(accepted.toString()) }
    fun rollback() { pending = JSONObject(accepted.toString()); cleanup() }
    fun commit() {
        bundles.mkdirs()
        val temp = File(bundles,"accepted.tmp")
        FileOutputStream(temp).use { out ->
            out.write(pending.toString().toByteArray(Charsets.UTF_8)); out.fd.sync()
        }
        if (!temp.renameTo(index)) throw IOException("index_publish_failed")
        accepted = JSONObject(pending.toString())
        cleanup()
    }
    private fun cleanup() {
        val keep = HashSet<File>()
        val keys = accepted.keys()
        while (keys.hasNext()) {
            val obj = accepted.optJSONObject(keys.next()) ?: continue
            val files = obj.optJSONObject("assets") ?: continue
            val paths = files.keys()
            while (paths.hasNext()) {
                val relative = files.optString(paths.next()).split('/')
                if (relative.size >= 4 && relative[0] == "rust-sources" &&
                    safeId.matches(relative[1]) && relative[2].startsWith("gen-"))
                    keep += File(bundles,relative[1] + "/" + relative[2])
            }
        }
        bundles.listFiles()?.filter { it.isDirectory && safeId.matches(it.name) }?.forEach { dir ->
            dir.listFiles()?.filter { it.isDirectory && it.name.startsWith("gen-") && it !in keep }
                ?.forEach { it.deleteRecursively() }
        }
    }
    fun current(source: FilterListInfo): JSONObject? = runCatching {
        val id = idOf(source)
        val obj = pending.optJSONObject(id) ?: return@runCatching null
        // A changed custom URL must not silently reuse its previous contents.
        if (obj.optString("source_url") != source.url) return@runCatching null
        val assets = obj.getJSONObject("assets")
        val keys = assets.keys()
        while (keys.hasNext()) {
            val path = assets.getString(keys.next())
            val f = File(root,path)
            if (!f.isFile || f.length() !in 1..limit) return@runCatching null
        }
        obj
    }.getOrNull()

    // Reuse existing verified-source plain lists immediately after upgrade.
    // Old tree roots are incomplete without their includes; fetch them afresh.
    // Custom list URL provenance is not present in the old file itself.
    fun importLegacy(source: FilterListInfo): Boolean {
        if (current(source) != null || BridgeCustomFilterPolicy.isCustom(source.id) ||
            approvedTree(source) != null || source.id.startsWith("ubo-") ||
            source.id.startsWith("pol0-")) return false
        val id = idOf(source)
        val old = File(File(root,"lists"),"$id.txt")
        if (!old.isFile || old.length() !in 1..limit) return false
        val stage = File(File(bundles,id),"gen-" + UUID.randomUUID())
        var keep = false
        try {
            ListUpdates.checkList(old)
            if (old.bufferedReader().useLines { rows ->
                    rows.any { it.trimStart().removePrefix("\uFEFF").startsWith("!#") } }) return false
            stage.mkdirs()
            val target = File(stage,"root.txt")
            old.copyTo(target)
            pending.put(id,JSONObject().put("id",id).put("source_url",source.url)
                .put("root","root.txt").put("format",if(id=="peter-lowe") "hosts" else "standard")
                .put("assets",JSONObject().put("root.txt",target.relativeTo(root).invariantSeparatorsPath)))
            keep = true
            return true
        } catch (_: IOException) { return false }
        finally { if (!keep) stage.deleteRecursively() }
    }

    fun refresh(source: FilterListInfo, meta: ListMeta): ListFetcher.Result {
        val id = idOf(source)
        val prior = current(source)
        val tree = approvedTree(source)
        val dir = File(bundles,id).apply { mkdirs() }
        val stage = File(dir, "gen-" + UUID.randomUUID()).apply { mkdirs() }
        var committed = false
        try {
            val assets = JSONObject()
            val seen = HashSet<String>()
            var bytes = 0L
            var rootResult: ListFetcher.Result? = null
            fun walk(name: String, url: String, depth: Int) {
                if (depth > 12 || !safePath(name)) throw IOException("include_limit_or_path")
                if (name in seen) return
                if (seen.size >= 128) throw IOException("include_limit")
                seen.add(name)
                val file = File(stage,name)
                file.parentFile?.mkdirs()
                // Includes may change without the root changing. Tree refreshes
                // deliberately fetch the entire approved tree, not just its root.
                val result = fetcher.fetch(url,
                    if (depth == 0 && tree == null && prior != null) meta.etag else null,
                    if (depth == 0 && tree == null && prior != null) meta.lastModified else null,
                    file)
                if (depth == 0) rootResult = result
                if (result is ListFetcher.Result.NotModified) {
                    if (depth != 0 || prior == null || tree != null) throw IOException("unexpected_304")
                    return
                }
                ListUpdates.checkList(file)
                if (file.length() > limit) throw IOException("asset_limit")
                bytes += file.length()
                if (bytes > totalLimit) throw IOException("bundle_limit")
                assets.put(name,file.relativeTo(root).invariantSeparatorsPath)
                file.bufferedReader().useLines { lines ->
                    lines.forEach { line ->
                        val child = include.matchEntire(line.removePrefix("\uFEFF"))?.groupValues?.get(1) ?: return@forEach
                        if (tree == null || !safePath(child)) throw IOException("unapproved_include")
                        val prefix = name.substringBeforeLast('/',"")
                        val relative = if (prefix.isEmpty()) child else "$prefix/$child"
                        if (!safePath(relative)) throw IOException("unsafe_include")
                        walk(relative,tree.resolve(relative).toString(),depth+1)
                    }
                }
            }
            val name = if (tree != null) URI(source.url).path.substringAfterLast('/') else "root.txt"
            walk(name,source.url,0)
            val result = rootResult ?: throw IOException("missing_root")
            if (result is ListFetcher.Result.NotModified) return result
            val manifest = JSONObject().put("id",id).put("source_url",source.url)
                .put("root",name).put("format",if (id == "peter-lowe") "hosts" else "standard")
                .put("assets",assets)
            pending.put(id,manifest)
            committed = true
            return result
        } catch (e: IllegalArgumentException) {
            throw IOException("invalid_source",e)
        } finally {
            if (!committed) stage.deleteRecursively()
        }
    }

    fun manifest(sources: List<FilterListInfo>, chromium: Boolean): JSONObject {
        val caps = JSONObject()
            .put("env_chromium",chromium).put("env_firefox",!chromium)
            .put("env_mobile",true).put("env_safari",false).put("env_mv3",false)
            .put("ext_ubol",false).put("ext_ublock",false).put("ext_devbuild",false)
            .put("cap_html_filtering",false).put("cap_user_stylesheet",false)
            .put("cap_ipaddress",false).put("adguard",false)
        val lists = JSONArray()
        sources.forEach { source ->
            current(source)?.let { obj ->
                // Never pass source URLs to native reports (custom may contain tokens).
                lists.put(JSONObject(obj.toString()).apply { remove("source_url") })
            }
        }
        return JSONObject().put("capabilities",caps).put("lists",lists)
    }
    fun forget(id: String) {
        if (safeId.matches(id)) pending.remove(id)
    }
}
