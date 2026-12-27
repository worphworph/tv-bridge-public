package com.phlox.tvwebbrowser.activity.main
import org.junit.Assert.*
import org.junit.Test

class BridgeNativeAddressPolicyTest {
    @Test fun exactGuardAndUtf16Ranges() {
        assertEquals("https://example.org/path",BridgeNativeAddressPolicy.draft("https://example.org/old","https://example.org/old","replace","path",20,23))
        assertNull(BridgeNativeAddressPolicy.draft("changed","old","set","https://example.org"))
        assertNull(BridgeNativeAddressPolicy.draft("a😀b","a😀b","replace","x",2,3))
        assertNull(BridgeNativeAddressPolicy.draft("a","a","go","not allowed"))
        assertNull(BridgeNativeAddressPolicy.draft("","", "go"))
        assertNull(BridgeNativeAddressPolicy.draft("a","a","set","\n"))
        assertEquals("hello world",BridgeNativeAddressPolicy.draft("old","old","set","hello world"))
    }
    @Test fun exactCurrentPageGuardRejectsUnknownDraftOrTruncatedPublicUrl() {
        val url="https://example.org/path"
        assertTrue(BridgeNativeAddressPolicy.currentGuard(url,url,null))
        assertFalse(BridgeNativeAddressPolicy.currentGuard(url,url+"/",null))
        assertFalse(BridgeNativeAddressPolicy.currentGuard("https://u:p@example.org/","https://u:p@example.org/",null))
        assertTrue(BridgeNativeAddressPolicy.currentGuard("about:blank","about:blank",null))
        val alias="about:blank#tvbridge-"+"a".repeat(24)
        assertTrue(BridgeNativeAddressPolicy.currentGuard(alias,"data:text/html,private",alias))
        assertFalse(BridgeNativeAddressPolicy.currentGuard(alias,"data:text/html,private",null))
        assertFalse(BridgeNativeAddressPolicy.currentGuard(alias,"data:text/html,other","about:blank#tvbridge-"+"b".repeat(24)))
    }
    @Test fun urlObservationAllowsOnlyBrowserNormalizationNotOtherDestinations() {
        assertTrue(BridgeNativeAddressPolicy.sameUrl("https://EXAMPLE.org","https://example.org/"))
        assertTrue(BridgeNativeAddressPolicy.sameUrl("https://example.org:443/a","https://example.org/a"))
        assertFalse(BridgeNativeAddressPolicy.sameUrl("https://example.org/a","https://example.org/b"))
        assertFalse(BridgeNativeAddressPolicy.sameUrl("https://example.org/#one","https://example.org/#two"))
        assertFalse(BridgeNativeAddressPolicy.sameUrl("https://example.org/?x=1","https://example.org/?x=2"))
        assertFalse(BridgeNativeAddressPolicy.sameUrl("https://u:p@example.org/","https://u:p@example.org/"))
        assertFalse(BridgeNativeAddressPolicy.sameUrl("data:text/html,a","data:text/html,a"))
    }
}
