package com.phlox.tvwebbrowser

import android.content.Context
import android.util.AtomicFile
import java.io.File
import java.security.MessageDigest

/** Native-only private document store. IDs are content-derived, never navigation URLs. */
object BridgeLocalBookmarks {
    const val PREFIX = "tvbridge-local-bookmark:"
    private const val MAX_RECORDS = 32
    private const val MAX_BYTES = 1_049_000
    private val idPattern = Regex("[0-9a-f]{64}")
    fun reserved(url: String?): Boolean = url?.startsWith(PREFIX, ignoreCase = true) == true
    fun privateBookmark(url: String?): Boolean = reserved(url) || BridgeGeneratedPreview.isUrl(url)
    private fun id(url: String): String = MessageDigest.getInstance("SHA-256")
        .digest(url.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }
    private fun key(alias: String): String? = alias.takeIf { it.startsWith(PREFIX) }
        ?.removePrefix(PREFIX)?.takeIf(idPattern::matches)
    private fun directory(context: Context) = File(context.noBackupFilesDir, "bridge-local-bookmarks")
    private fun file(context: Context, key: String) = AtomicFile(File(directory(context), key))
    @Synchronized
    fun read(context: Context, alias: String): String? {
        if (AppContext.kidsProfile) return null
        val k = key(alias) ?: return null
        return runCatching {
            file(context, k).openRead().use { stream ->
                if (stream.channel.size() !in 1..MAX_BYTES.toLong()) return null
                stream.bufferedReader(Charsets.UTF_8).readText().takeIf {
                    it.length <= MAX_BYTES && id(it) == k &&
                        BridgeGeneratedPreview.isStoredDocumentValid(it)
                }
            }
        }.getOrNull()
    }
    fun aliasFor(context: Context, url: String): String? {
        if (AppContext.kidsProfile || url.length > MAX_BYTES || !BridgeGeneratedPreview.isUrl(url)) return null
        val alias = PREFIX + id(url)
        return if (read(context, alias) == url || BridgeGeneratedPreview.authorizedAuthored(context, url) != null) alias else null
    }
    fun isStored(context: Context, url: String): Boolean =
        BridgeGeneratedPreview.isUrl(url) && url.length <= MAX_BYTES &&
            file(context, id(url)).baseFile.exists()
    @Synchronized
    fun save(context: Context, alias: String, url: String, retained: Set<String>): Boolean {
        if (aliasFor(context, url) != alias) return false
        if (read(context, alias) == url) return true
        val k = key(alias) ?: return false
        val dir = directory(context)
        val bytes = url.toByteArray(Charsets.UTF_8)
        if (bytes.size > MAX_BYTES) return false
        return runCatching {
            if (!dir.isDirectory && !dir.mkdirs()) return false
            // Only remove abandoned records during an explicit native save.
            val live = retained.mapNotNull(::key).toSet() + k
            dir.listFiles().orEmpty().filter { idPattern.matches(it.name) && it.name !in live }
                .forEach { file(context, it.name).delete() }
            if (dir.listFiles().orEmpty().count { idPattern.matches(it.name) } >= MAX_RECORDS) return false
            val atomic = file(context, k)
            val out = atomic.startWrite()
            try { out.write(bytes); atomic.finishWrite(out) }
            catch (e: Exception) { atomic.failWrite(out); return false }
            read(context, alias) == url
        }.getOrDefault(false)
    }
}
