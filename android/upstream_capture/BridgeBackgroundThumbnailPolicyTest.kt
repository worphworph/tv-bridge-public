package com.phlox.tvwebbrowser.webengine.webview
import org.junit.Assert.*
import org.junit.Test

class BridgeBackgroundThumbnailPolicyTest {
    private fun eligible(enabled: Boolean = true, active: Boolean = true, privateProfile: Boolean = false,
        chromium: Boolean = true, loaded: Boolean = false, thumbnail: Boolean = false, playing: Boolean = false,
        url: String = "https://example.com/") =
        BridgeBackgroundThumbnailPolicy.eligible(enabled, active, privateProfile, chromium, loaded, thumbnail, playing, url)

    @Test fun onlyNormalUnloadedHttpTabs() {
        assertTrue(eligible())
        assertFalse(eligible(enabled = false))
        assertFalse(eligible(active = false))
        assertFalse(eligible(privateProfile = true))
        assertFalse(eligible(chromium = false))
        assertFalse(eligible(loaded = true))
        assertFalse(eligible(thumbnail = true))
        assertFalse(eligible(playing = true))
        for (url in listOf("file:///secret", "data:text/html,hello", "about:blank", "https://name:password@example.com", "https://", "intent://x")) {
            assertFalse(eligible(url = url))
        }
    }
}
