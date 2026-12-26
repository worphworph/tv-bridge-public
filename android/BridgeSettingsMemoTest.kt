package com.phlox.tvwebbrowser.activity.main

import org.junit.Assert.*
import org.junit.Test

class BridgeSettingsMemoTest {
    @Test fun repeatedReadsDecodeOnceAndExactChangesInvalidate() {
        var calls = 0
        val cache = BridgeSettingsMemo { raw -> calls++; listOf(raw) }
        val a = cache.get("profileA")
        repeat(1000) { assertSame(a, cache.get(String("profileA".toCharArray()))) }
        assertEquals(1, calls)
        val b = cache.get("profileB")
        assertNotSame(a, b)
        assertEquals(listOf("profileB"), b)
        assertEquals(2, calls)
        assertSame(b, cache.get("profileB"))
        assertEquals(2, calls)
    }

    @Test fun failedDecodeDoesNotReplaceLastGoodSnapshot() {
        val cache = BridgeSettingsMemo { raw ->
            require(raw != "bad")
            listOf(raw)
        }
        val a = cache.get("ok")
        runCatching { cache.get("bad") }.onSuccess { fail("expected exception") }
        assertSame(a, cache.get("ok"))
    }
}


class BridgeSettingsRailPreviewTest {
    @Test fun rapidFocusActivatesOnlyNewestAndCoalescesCardWork() {
        val rail = BridgeSettingsRailPreview<String>()
        rail.render("appearance")
        assertEquals("appearance", rail.active)
        assertTrue(rail.focus("colors", "appearance"))
        assertEquals("colors", rail.active)
        assertTrue(rail.focus("privacy", "appearance"))
        assertFalse(rail.blur("colors")) // late old focus callback
        assertEquals("privacy", rail.active)
        rail.render("appearance") // unrelated store observer renders old card
        assertEquals("privacy", rail.active)
        assertEquals("privacy", rail.takePending())
        assertNull(rail.takePending())
        rail.render("privacy")
        assertEquals("privacy", rail.active)
    }

    @Test fun okOrRightFlushCancelsDelayButKeepsNewRailUntilCardGetsFocus() {
        val rail = BridgeSettingsRailPreview<String>()
        rail.render("appearance")
        assertTrue(rail.focus("colors", "appearance"))
        rail.cancelPending()
        assertNull(rail.takePending())
        rail.render("appearance") // stale observer before the immediate open
        assertEquals("colors", rail.active)
        rail.render("colors")
        assertTrue(rail.blur("colors"))
        assertEquals("colors", rail.active)
    }

    @Test fun backHideResetsAndNonRailFocusRestoresRenderedPage() {
        val rail = BridgeSettingsRailPreview<String>()
        rail.render("appearance")
        assertTrue(rail.focus("colors", "appearance"))
        assertTrue(rail.blur("colors"))
        assertEquals("appearance", rail.active)
        assertNull(rail.takePending())
        assertTrue(rail.focus("privacy", "appearance"))
        rail.reset()
        assertNull(rail.active)
        assertNull(rail.takePending())
        rail.render("appearance")
        assertFalse(rail.focus("appearance", "appearance"))
        assertEquals("appearance", rail.active)
    }
}
