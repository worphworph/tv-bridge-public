package com.phlox.tvwebbrowser.activity.main

import org.junit.Assert.*
import org.junit.Test

class BridgeDocumentReplyScopeTest {
    @Test fun exactDocumentAndClickFragmentOnly() {
        val url="https://example.org/path?q=1"
        assertTrue(bridgeDocumentReplyUrlMatches("inspect",url,url))
        assertTrue(bridgeDocumentReplyUrlMatches("click",url,url+"#section"))
        assertTrue(bridgeDocumentReplyUrlMatches("click",url+"#a",url+"#b"))
        assertFalse(bridgeDocumentReplyUrlMatches("inspect",url,url+"#section"))
        assertFalse(bridgeDocumentReplyUrlMatches("click",url,"https://example.org/other#section"))
        assertFalse(bridgeDocumentReplyUrlMatches("click",url,"https://example.org/path?q=2#section"))
        assertFalse(bridgeDocumentReplyUrlMatches("click",url,"https://other.org/path?q=1#section"))
        assertFalse(bridgeDocumentReplyUrlMatches("click",url,null))
    }
}
