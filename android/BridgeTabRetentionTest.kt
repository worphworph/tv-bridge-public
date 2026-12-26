package com.phlox.tvwebbrowser.browser

import org.junit.Assert.*
import org.junit.Test

class BridgeTabRetentionTest {
    data class Tab(val name: String, val shown: Long, val protected: Boolean = false)

    @Test fun capIncludesActivePageAndEvictsLeastRecentlyViewedFirst() {
        val resident = listOf(Tab("a", 1), Tab("b", 2), Tab("c", 3), Tab("active",4,true))
        val released = arrayListOf<String>()
        val remaining = BridgeTabRetention.trim(resident, 2, { it.protected }, { it.shown }) {
            released += it.name
            true
        }
        assertEquals(listOf("a","b"), released)
        assertEquals(2, remaining)
    }

    @Test fun protectedOpenersAndMediaStayResidentAndFailedReleaseIsNotCounted() {
        val resident = listOf(Tab("busy",1), Tab("ordinary",2), Tab("opener",3,true),
            Tab("media",4,true), Tab("active",5,true))
        val attempted = arrayListOf<String>()
        val remaining = BridgeTabRetention.trim(resident, 1, { it.protected }, { it.shown }) {
            attempted += it.name
            it.name != "busy"
        }
        assertEquals(listOf("busy","ordinary"), attempted)
        assertEquals(4, remaining)
    }

    @Test fun alreadyWithinBudgetDoesNotCallAnyRelease() {
        val resident = listOf(Tab("active",1,true))
        assertEquals(1, BridgeTabRetention.trim(resident, 1, { it.protected }, { it.shown }) {
            fail("unexpected trim")
            false
        })
    }

    @Test fun preferenceIsBoundedAndPrivateOrKidsAlwaysConservative() {
        assertEquals(1, BridgeTabRetention.clamp(-4))
        assertEquals(4, BridgeTabRetention.clamp(99))
        assertEquals(3, BridgeTabRetention.effective(3,false))
        assertEquals(1, BridgeTabRetention.effective(4,true))
    }
}
