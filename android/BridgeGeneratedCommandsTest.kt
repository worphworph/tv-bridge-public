package com.phlox.tvwebbrowser.activity.main

import android.util.Base64
import com.phlox.tvwebbrowser.BridgeGeneratedPreview
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [30])
class BridgeGeneratedCommandsTest {
    private val context = RuntimeEnvironment.getApplication()
    private fun row(result: JSONObject) = result.getJSONArray("results").getJSONObject(0)
    private fun args(target: String) = JSONObject().put("target", target)
    private fun run(action: String, args: JSONObject, allowed: Boolean = true, url: String? = null) =
        BridgeGeneratedCommands.execute(context, action, args, true, allowed, url, true) { _, _ ->
            fail("Unexpected preview/navigation from read-only command"); null
        }
    @Test fun unavailableReadIsTypedDenialWithoutSourceAccess() {
        val result = run("generated.info", args("home"), allowed = false)
        assertEquals("browser_unavailable", row(result).getString("error"))
        assertEquals("rejected", row(result).getString("state"))
        assertEquals(0, result.getInt("remaining_steps"))
        assertFalse(row(result).has("generated"))
        for (reason in listOf("no_active_tab", "profile_unavailable", "browser_overlay_blocks_input", "local_blocked")) {
            val denied = BridgeGeneratedCommands.execute(context, "generated.info", args("home"),
                true, false, null, true, reason) { _, _ -> fail("Denied request must not navigate"); null }
            assertEquals(reason, row(denied).getString("error"))
            assertFalse(row(denied).has("generated"))
        }
    }
    @Test fun privateBlankAndBadRevisionReturnTypedDenials() {
        val missing = run("generated.info", args("current"), url = "https://example.org/")
        assertEquals("generated_source_unavailable", row(missing).getString("error"))
        val source = BridgeGeneratedPreview.render("Preview", "<p>ż 🏠</p>")
        val stale = run("generated.read", args("current").put("expected_revision", "0".repeat(64)), url = source)
        assertEquals("generated_revision_changed", row(stale).getString("error"))
    }
    @Test fun savedHomeMetadataAndExactBytesDoNotOpenAnyPage() {
        BridgeGeneratedPreview.resetHome(context)
        val authored = "<style>p{color:red}</style><p>ż 🏠</p>"
        val source = BridgeGeneratedPreview.render("Home", authored)
        assertTrue(BridgeGeneratedPreview.saveHome(context, source))
        try {
            val info = row(run("generated.info", args("home"))).getJSONObject("generated")
            assertEquals(authored.toByteArray(Charsets.UTF_8).size, info.getInt("size"))
            val result = row(run("generated.read",args("home").put("expected_revision", info.getString("revision"))
                .put("offset", 0).put("length", 16384))).getJSONObject("generated")
            assertEquals(authored,String(Base64.decode(result.getString("chunk_base64"),Base64.DEFAULT),Charsets.UTF_8))
            assertTrue(result.isNull("next_offset"))
        } finally { BridgeGeneratedPreview.resetHome(context) }
    }
}
