package com.phlox.tvwebbrowser.browser.adblock

import org.junit.Assert.*
import org.junit.Test

class BridgeCustomFilterPolicyTest {
    private val one = BridgeCustomFilterSource("custom", "https://example.com/one.txt", false)
    private val two = BridgeCustomFilterSource("custom-aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa", "https://example.com/two.txt")

    @Test fun distinctSubscriptionsHaveIndependentStableIds() {
        assertTrue(BridgeCustomFilterPolicy.validate(listOf(one,two),listOf(one),emptySet()))
        assertFalse(BridgeCustomFilterPolicy.validate(listOf(one,two.copy(url=one.url)),listOf(one),emptySet()))
        assertFalse(BridgeCustomFilterPolicy.validate(listOf(one,two.copy(id=one.id)),listOf(one),emptySet()))
        assertFalse(BridgeCustomFilterPolicy.validate(listOf(one,two.copy(id="../untrusted")),listOf(one),emptySet()))
        assertTrue(BridgeCustomFilterPolicy.isCustom(BridgeCustomFilterPolicy.newId()))
    }
    @Test fun newCatalogDuplicatesAndUnsafeUrlsRejectedWithoutChangingLegacySelection() {
        assertTrue(BridgeCustomFilterPolicy.validate(listOf(one),listOf(one),setOf(one.url)))
        assertFalse(BridgeCustomFilterPolicy.validate(listOf(two),listOf(one),setOf(two.url)))
        for (url in listOf("http://example.com/list","file:///x","https://user:pass@example.com/a","https://example.com/a#x")) {
            assertFalse(BridgeCustomFilterPolicy.validate(listOf(two.copy(url=url)),listOf(one),emptySet()))
        }
    }
}
