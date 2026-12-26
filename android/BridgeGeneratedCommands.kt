package com.phlox.tvwebbrowser.activity.main

import android.content.Context
import android.util.Base64
import com.phlox.tvwebbrowser.BridgeGeneratedPreview
import org.json.JSONArray
import org.json.JSONObject

/** This synchronous, bounded native handler does not enter the large suspend dispatcher.
 * Expected rejections return a typed receipt; no throwable path for unavailable UI. */
internal object BridgeGeneratedCommands {
    fun handles(action: String) = action == "generated.info" || action == "generated.read" || action == "generated.replace"

    fun execute(context: Context, action: String, args: JSONObject?, standalone: Boolean,
                allowed: Boolean, currentUrl: String?, chromium: Boolean, denialReason: String? = null,
                openPreview: (String, String) -> JSONObject?): JSONObject {
        fun receipt(out: JSONObject, reason: String) = JSONObject().put("results", JSONArray().put(out))
            .put("remaining_steps", 0).put("stop_reason", reason)
        fun reject(reason: String) = receipt(JSONObject().put("action", action)
            .put("state", "rejected").put("error", reason), "rejected")
        if (!standalone || !handles(action)) return JSONObject().put("error", "generated_target_invalid")
        if (!allowed) return reject(denialReason ?: "browser_unavailable")
        val a = args ?: return reject("generated_target_invalid")
        val target = a.opt("target") as? String ?: return reject("generated_target_invalid")
        if (target != "home" && target != "current") return reject("generated_target_invalid")
        try {
            val source = if (target == "home") BridgeGeneratedPreview.homeUrl(context) else currentUrl
            val document = source?.let { BridgeGeneratedPreview.authorizedAuthored(context, it) }
                ?: return reject("generated_source_unavailable")
            fun metadata(d: BridgeGeneratedPreview.AuthoredDocument, t: String) = JSONObject()
                .put("target", t).put("revision", d.revision).put("source_sha256", d.sourceSha256)
                .put("size", d.html.toByteArray(Charsets.UTF_8).size).put("title", d.title)
            val out = JSONObject().put("action", action).put("state", "completed")
            if (action == "generated.info") return receipt(out.put("generated", metadata(document, target)), "finished")
            if (a.opt("expected_revision") != document.revision) return reject("generated_revision_changed")
            if (action == "generated.read") {
                val bytes = document.html.toByteArray(Charsets.UTF_8)
                val offset = a.optInt("offset", -1)
                val requested = a.optInt("length", -1)
                if (offset !in 0..bytes.size || requested !in 1..16384) return reject("generated_range_invalid")
                val end = minOf(bytes.size, offset + requested)
                val chunk = Base64.encodeToString(bytes.copyOfRange(offset, end), Base64.NO_WRAP)
                return receipt(out.put("generated", metadata(document, target).put("offset", offset)
                    .put("length", end - offset).put("chunk_base64", chunk)
                    .put("next_offset", if (end < bytes.size) end else JSONObject.NULL)), "finished")
            }
            if (!chromium) return reject("interactive_preview_requires_chromium")
            val title = if (a.has("title")) a.opt("title") as? String ?: return reject("generated_target_invalid") else document.title
            val html = a.opt("html") as? String ?: return reject("generated_target_invalid")
            val newUrl = BridgeGeneratedPreview.render(title, html, document.faviconPng)
            val revised = BridgeGeneratedPreview.authorizedAuthored(context, newUrl)
                ?: return reject("generated_source_unavailable")
            val page = openPreview(newUrl, revised.title) ?: return reject("action_failed_or_unavailable")
            return receipt(out.put("state", "navigation_requested").put("page", page)
                .put("generated", metadata(revised, "current").put("previous_revision", document.revision)
                    .put("state", "navigation_requested")), "action_boundary")
        } catch (_: Exception) {
            // No exception details, paths or document bytes escape a failed command.
            return reject("action_failed_or_unavailable")
        }
    }
}
