package com.phlox.tvwebbrowser.webengine.webview
import org.junit.Assert.*
import org.junit.Test

class BridgeThirdPartyCookiesTest {
    private val c = BridgeThirdPartyCookies
    @Test fun defaultBlockedAndOverridesIndependentOfGlobal() {
        assertFalse(c.effective(false,BridgeThirdPartyCookies.Choice.INHERIT,false,true))
        assertTrue(c.effective(true,BridgeThirdPartyCookies.Choice.INHERIT,false,true))
        assertTrue(c.effective(false,BridgeThirdPartyCookies.Choice.ALLOW,false,true))
        assertFalse(c.effective(true,BridgeThirdPartyCookies.Choice.BLOCK,false,true))
    }
    @Test fun navigationResolvesExactHostAndNeverCarriesPreviousAllowance() {
        val choices = mapOf("first.example" to BridgeThirdPartyCookies.Choice.ALLOW,"second.example" to BridgeThirdPartyCookies.Choice.BLOCK)
        fun allowed(url:String) = c.urlHost(url).let { c.effective(false,choices[it] ?: BridgeThirdPartyCookies.Choice.INHERIT,false,it!=null) }
        assertTrue(allowed("https://FIRST.example/a"))
        assertFalse(allowed("https://second.example/redirect"))
        assertFalse(allowed("https://sub.first.example/"))
        assertFalse(allowed("about:blank"))
        assertTrue(allowed("https://first.example/back"))
    }
    @Test fun isolatedOrUnknownOriginsAlwaysBlock() {
        for(choice in BridgeThirdPartyCookies.Choice.entries) {
            assertFalse(c.effective(true,choice,true,true))
            assertFalse(c.effective(true,choice,false,false))
        }
        assertNull(c.urlHost("file:///sdcard/example.html"))
    }
}
