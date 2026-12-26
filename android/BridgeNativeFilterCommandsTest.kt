package com.phlox.tvwebbrowser.browser.adblock

import org.junit.Assert.*
import org.junit.Test

class BridgeNativeFilterCommandsTest {
    private val first = BridgeCustomFilterPolicy.LEGACY
    private val other = "custom-" + "1".repeat(32)
    private val fresh = "custom-" + "2".repeat(32)
    private val sources = listOf(BridgeCustomFilterSource(first,"https://first.example/list.txt",false),
        BridgeCustomFilterSource(other,"https://other.example/list.txt",true))

    @Test fun replaceIsTargetedAndExplicitlyDisabled() {
        val p = BridgeNativeFilterCommands.plan(sources,emptySet(),first,"https://new.example/filters",false)!!
        assertEquals(first,p.listId)
        assertFalse(p.subscriptions.first().enabled)
        assertEquals(sources[1],p.subscriptions[1])
        assertEquals("https://new.example/filters",p.subscriptions.first().url)
    }
    @Test fun addPreservesExistingAndRejectsUnknownIdOrDuplicate() {
        val added = BridgeNativeFilterCommands.plan(sources,emptySet(),null,"https://new.example/a",false){fresh}!!
        assertEquals(sources,added.subscriptions.take(2))
        assertEquals(fresh,added.listId)
        assertNull(BridgeNativeFilterCommands.plan(sources,emptySet(),fresh,"https://new.example/a",true))
        assertNull(BridgeNativeFilterCommands.plan(sources,emptySet(),null,sources[0].url,true){fresh})
        assertNull(BridgeNativeFilterCommands.plan(sources,setOf("https://new.example/a"),null,"https://new.example/a",true){fresh})
    }
    @Test fun rejectsUnsafeOrSecretBearingRemoteUrls() {
        for (url in listOf("http://example.com/a","https://localhost/a","https://127.0.0.1/a",
            "https://a.local/a","https://user:pass@example.com/a","https://example.com/a?token=x",
            "https://example.com/a#fragment")) {
            assertNull(url,BridgeNativeFilterCommands.plan(sources,emptySet(),null,url,false){fresh})
        }
    }
}
