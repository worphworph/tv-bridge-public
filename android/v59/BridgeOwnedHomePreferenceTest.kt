package com.phlox.tvwebbrowser.activity.main

import org.junit.Assert.*
import org.junit.Test

class BridgeOwnedHomePreferenceTest {
    @Test fun scopedOnlyToCurrentOwnedHomeInNormalProfile() {
        val p=BridgeOwnedHomePreferencePolicy
        assertTrue(p.allowed("saved1","saved1",true,true))
        assertTrue(p.allowed("saved2","saved2",true,true))
        assertFalse(p.allowed("saved1","saved2",true,true))
        assertFalse(p.allowed("preview","saved2",true,true))
        assertFalse(p.allowed("saved1","saved1",false,true))
        assertFalse(p.allowed("saved1","saved1",true,false))
        assertFalse(p.allowed(null,null,true,true))
    }
    @Test fun savedSlotPersistsAcrossReloadAndNewRevisionWithoutPrivateReads() {
        val p=BridgeOwnedHomePreferencePolicy
        var disk:String?=null
        var reads=0; var writes=0
        assertTrue(p.write("home1","home1",true,true,"engine_b") { disk=it; writes++ })
        assertEquals("engine_b",p.read("home1","home1",true,true) { reads++;disk })
        assertEquals("engine_b",p.read("home2","home2",true,true) { reads++;disk })
        assertNull(p.read("preview","home2",true,true) { reads++;disk })
        assertNull(p.read("home2","home2",false,true) { reads++;disk })
        assertFalse(p.write("home2","home2",false,true,"engine_c") { disk=it; writes++ })
        assertEquals("engine_b",disk)
        assertEquals(2,reads)
        assertEquals(1,writes)
    }
    @Test fun boundedTokenNotQuery() {
        val p=BridgeOwnedHomePreferencePolicy
        assertEquals("my_engine-2",p.value("my_engine-2"))
        assertNull(p.value("a".repeat(33)))
        assertNull(p.value("search query"))
        assertNull(p.value("https://example.test/"))
        assertNull(p.value(""))
        assertNull(p.value(null))
    }
}
